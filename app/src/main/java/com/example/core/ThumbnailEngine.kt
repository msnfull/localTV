package com.example.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

data class LoadedThumb(
    val bitmap: Bitmap?,
    val meta: ThumbMeta,
)

/**
 * 优化版高帧率缩略图引擎：
 * 1. 并发解码线程池（按 CPU 核心自适应 2~3 线程）
 * 2. 内存（32MB 卡片 + 16MB 进度预览）+ 磁盘（150MB LRU 自动淘汰）两级缓存
 * 3. 远程策略保护：夸克网盘优先直接下载列表接口返回的 thumbnail_url 轻量图片，严禁自动抽视频帧；
 *    WebDAV/Alist 默认关闭自动远程抽帧（可在设置切为仅局域网/全部开启）
 * 4. 最近观看/手动刷新的缩略图始终直接从内存/磁盘显示，支持播放画面实时截图持久化
 * 5. CompletableDeferred 合并并发请求 + 5 分钟失败冷却，杜绝前台加载与后台预抓重复请求
 */
class ThumbnailEngine(private val context: Context) {

    private val appContext = context.applicationContext
    @Volatile
    var authHeaderProvider: ((String) -> String?)? = null
    @Volatile
    var streamResolver: ((String) -> ResolvedStream?)? = null
    @Volatile
    var alistServerUrlProvider: ((String) -> String?)? = null
    @Volatile
    var remoteThumbPolicy: RemoteThumbPolicy = RemoteThumbPolicy.OFF

    private val cacheDir = File(appContext.cacheDir, "thumbs_v2").apply { mkdirs() }
    private val metaPrefs = appContext.getSharedPreferences("localtv_thumb_meta", Context.MODE_PRIVATE)

    private val memoryCache = object : LruCache<String, LoadedThumb>(32 * 1024) {
        override fun sizeOf(key: String, value: LoadedThumb): Int =
            ((value.bitmap?.byteCount ?: 0) / 1024).coerceAtLeast(1)
    }

    private val scrubCache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    private val decodeThreads = max(2, minOf(3, Runtime.getRuntime().availableProcessors() - 1))
    private val executor = Executors.newFixedThreadPool(decodeThreads) { r ->
        Thread(r, "localtv-thumb").apply { priority = Thread.NORM_PRIORITY - 1 }
    }
    private val decodeDispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()
    private val scrubDispatcher: CoroutineDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "localtv-scrub").apply { priority = Thread.NORM_PRIORITY }
    }.asCoroutineDispatcher()
    private val prefetchScope = CoroutineScope(SupervisorJob() + decodeDispatcher)

    private val inFlightDeferreds = ConcurrentHashMap<String, CompletableDeferred<LoadedThumb>>()
    private val failedUntilMs = ConcurrentHashMap<String, Long>()

    fun canAutoExtract(uriString: String): Boolean {
        val alistUrl = if (uriString.startsWith("alist://", ignoreCase = true)) {
            alistServerUrlProvider?.invoke(uriString)
        } else null
        return shouldAutoExtractVideoFrame(uriString, remoteThumbPolicy, alistUrl)
    }

    fun peekMemory(entry: MediaEntry): LoadedThumb? {
        val key = stableThumbKey(entry.uriString, entry.sizeBytes, entry.lastModified)
        return memoryCache.get(key)
    }

    fun hasCachedThumb(entry: MediaEntry): Boolean {
        val key = stableThumbKey(entry.uriString, entry.sizeBytes, entry.lastModified)
        if (memoryCache.get(key)?.bitmap != null) return true
        return thumbFile(key).exists()
    }

    fun clearFailureCache() {
        failedUntilMs.clear()
    }

    /**
     * 加载缩略图：
     * 1) 始终优先读取内存 / 磁盘缓存（确保最近观看的播放器截图或历史封面永远立即可见）
     * 2) 若存在 remoteThumbUrl（如夸克官方 thumbnail_url），直接下载轻量图片
     * 3) 仅在 allowExtract（本地文件 / 设置开启的远程源 / 用户手动强制刷新）时才调用 MediaMetadataRetriever
     */
    suspend fun loadThumb(
        entry: MediaEntry,
        thumbMode: ThumbMode,
        forceRefresh: Boolean = false,
        allowNetworkIfCachedMissing: Boolean = true,
    ): LoadedThumb {
        val key = stableThumbKey(entry.uriString, entry.sizeBytes, entry.lastModified)
        if (!forceRefresh) {
            memoryCache.get(key)?.takeIf { it.bitmap != null }?.let { return it }
        }
        return withContext(decodeDispatcher) {
            if (!forceRefresh) {
                memoryCache.get(key)?.takeIf { it.bitmap != null }?.let { return@withContext it }
                fromDisk(key)?.let { loaded ->
                    if (loaded.bitmap != null) {
                        memoryCache.put(key, loaded)
                        return@withContext loaded
                    }
                }
                val failUntil = failedUntilMs[key]
                if (failUntil != null && System.currentTimeMillis() < failUntil) {
                    return@withContext LoadedThumb(null, readMeta(key))
                }
            }

            if (!allowNetworkIfCachedMissing) {
                return@withContext LoadedThumb(null, readMeta(key))
            }

            val allowExtract = forceRefresh || canAutoExtract(entry.uriString)
            val hasRemoteCover = !entry.remoteThumbUrl.isNullOrBlank()
            if (!hasRemoteCover && !allowExtract) {
                return@withContext LoadedThumb(null, readMeta(key))
            }

            // 合并并发请求：同一张缩略图同一时刻只发起一次下载/解码
            if (!forceRefresh) {
                inFlightDeferreds[key]?.let { existing ->
                    return@withContext existing.await()
                }
            }
            val mine = CompletableDeferred<LoadedThumb>()
            val racer = if (!forceRefresh) inFlightDeferreds.putIfAbsent(key, mine) else null
            if (racer != null) {
                return@withContext racer.await()
            }
            if (forceRefresh) {
                inFlightDeferreds[key] = mine
                failedUntilMs.remove(key)
            }

            val result = try {
                val existingMeta = readMeta(key)
                var loaded: LoadedThumb? = null

                // 优先级 1：轻量封面图片（夸克官方 thumbnail_url / Alist thumb）
                if (hasRemoteCover) {
                    val bmp = fetchRemoteImageBitmap(entry.remoteThumbUrl!!, entry.uriString)
                    if (bmp != null) {
                        loaded = LoadedThumb(bmp, existingMeta)
                    }
                }

                // 优先级 2：视频帧抽取（仅本地 / 设置允许的远程源 / 用户手动刷新单条）
                if (loaded == null && allowExtract) {
                    val decoded = decodeBestThumb(entry.uri, thumbMode)
                    loaded = if (decoded.bitmap != null || decoded.meta.durationMs > 0L) {
                        decoded
                    } else {
                        LoadedThumb(null, existingMeta)
                    }
                }

                val finalLoaded = loaded ?: LoadedThumb(null, existingMeta)
                if (finalLoaded.bitmap != null) {
                    failedUntilMs.remove(key)
                    memoryCache.put(key, finalLoaded)
                    saveToDisk(key, finalLoaded)
                    if (Math.random() < 0.05) pruneDiskCacheIfNeeded()
                } else {
                    if (finalLoaded.meta.durationMs > 0L) {
                        saveToDisk(key, finalLoaded)
                    }
                    // 仅记录真实发起过的失败请求，避免滚动/重组反复重试拖垮网络
                    failedUntilMs[key] = System.currentTimeMillis() + FAILURE_COOLDOWN_MS
                }
                finalLoaded
            } finally {
                inFlightDeferreds.remove(key, mine)
            }
            mine.complete(result)
            result
        }
    }

    /** 后台预热邻近剧集缩略图；跳过禁用自动抽帧且无官方封面的远程视频 */
    fun prefetchEpisodes(entries: List<MediaEntry>, centerIndex: Int, thumbMode: ThumbMode) {
        if (entries.isEmpty()) return
        val from = (centerIndex - 3).coerceAtLeast(0)
        val to = (centerIndex + 4).coerceAtMost(entries.lastIndex)
        for (i in from..to) {
            val item = entries[i]
            val key = stableThumbKey(item.uriString, item.sizeBytes, item.lastModified)
            if (memoryCache.get(key)?.bitmap != null) continue
            if (inFlightDeferreds.containsKey(key)) continue
            val failUntil = failedUntilMs[key]
            if (failUntil != null && System.currentTimeMillis() < failUntil) continue
            val hasDisk = thumbFile(key).exists()
            val canFetch = !item.remoteThumbUrl.isNullOrBlank() || canAutoExtract(item.uriString)
            if (!hasDisk && !canFetch) continue

            prefetchScope.launch {
                loadThumb(
                    entry = item,
                    thumbMode = thumbMode,
                    forceRefresh = false,
                    allowNetworkIfCachedMissing = canFetch,
                )
            }
        }
    }

    /**
     * 持久化播放器当前画面作为缩略图：
     * - 即使远程自动抽帧已关闭，用户看过的视频也能在「继续观看」和目录列表中显示真实画面
     * - 自动过滤纯黑帧，避免覆盖已有清晰封面
     */
    fun savePlayerSnapshotAsync(
        entry: MediaEntry,
        rawBitmap: Bitmap,
        durationMs: Long,
        width: Int,
        height: Int,
        onSaved: (() -> Unit)? = null,
    ) {
        val key = stableThumbKey(entry.uriString, entry.sizeBytes, entry.lastModified)
        prefetchScope.launch {
            var saved = false
            var scaled: Bitmap? = null
            try {
                scaled = scaleBitmapMax(rawBitmap, TARGET_THUMB_W, TARGET_THUMB_H)
                if (scaled !== rawBitmap) rawBitmap.recycle()
                val score = scoreBitmap(scaled)
                val alreadyHasThumb = memoryCache.get(key)?.bitmap != null || thumbFile(key).exists()
                val acceptable = if (alreadyHasThumb) score >= 4.0 else score >= 2.0
                if (!acceptable) {
                    scaled.recycle()
                    return@launch
                }
                val prevMeta = readMeta(key)
                val mergedMeta = ThumbMeta(
                    durationMs = if (durationMs > 0L) durationMs else prevMeta.durationMs,
                    width = if (width > 0) width else prevMeta.width,
                    height = if (height > 0) height else prevMeta.height,
                )
                val loaded = LoadedThumb(scaled, mergedMeta)
                failedUntilMs.remove(key)
                memoryCache.put(key, loaded)
                saveToDisk(key, loaded)
                scaled = null // 已交给缓存管理，勿在此 recycle
                saved = true
                if (Math.random() < 0.05) pruneDiskCacheIfNeeded()
            } catch (_: Throwable) {
                scaled?.let { if (!it.isRecycled) it.recycle() }
                if (!rawBitmap.isRecycled) rawBitmap.recycle()
            }
            if (saved && onSaved != null) {
                withContext(Dispatchers.Main) { onSaved() }
            }
        }
    }

    /** 进度条拖拽/快进实时预览帧（5秒分桶缓存；禁用自动抽帧的远程源直接跳过避免限流） */
    suspend fun loadScrubFrame(uriString: String, posMs: Long): Bitmap? {
        if (!canAutoExtract(uriString)) return null
        val bucket = scrubBucketMs(posMs, 5_000L)
        val cacheKey = "${stableThumbKey(uriString, 0L, 0L)}_$bucket"
        scrubCache.get(cacheKey)?.let { return it }

        return withContext(scrubDispatcher) {
            scrubCache.get(cacheKey)?.let { return@withContext it }
            val retriever = MediaMetadataRetriever()
            val bmp = try {
                setRetrieverSource(retriever, Uri.parse(uriString))
                extractScaledFrame(retriever, bucket * 1000L, 384, 216)
            } catch (_: Throwable) {
                null
            } finally {
                safeRelease(retriever)
            }
            if (bmp != null) {
                scrubCache.put(cacheKey, bmp)
            }
            bmp
        }
    }

    /** 提取 4 帧关键画面条（用户手动打开预览弹窗时执行） */
    suspend fun loadKeyframeStrip(uriString: String, durationMsHint: Long): List<Pair<Long, Bitmap>> =
        withContext(decodeDispatcher) {
            val results = mutableListOf<Pair<Long, Bitmap>>()
            val retriever = MediaMetadataRetriever()
            try {
                setRetrieverSource(retriever, Uri.parse(uriString))
                val duration = if (durationMsHint > 0L) durationMsHint
                else retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (duration <= 0L) return@withContext results
                for (point in KEYFRAME_STRIP_POINTS) {
                    val targetMs = (duration * point).toLong()
                    val frame = extractScaledFrame(retriever, targetMs * 1000L, 384, 216) ?: continue
                    results += targetMs to frame
                }
            } catch (_: Throwable) {
                // 跳过不支持提取的视频
            } finally {
                safeRelease(retriever)
            }
            results
        }

    fun getDiskCacheSizeBytes(): Long {
        if (!cacheDir.exists()) return 0L
        return cacheDir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun clearAllCache() {
        memoryCache.evictAll()
        scrubCache.evictAll()
        failedUntilMs.clear()
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        metaPrefs.edit().clear().apply()
    }

    private fun fetchRemoteImageBitmap(imageUrl: String, sourceUriString: String): Bitmap? {
        return try {
            val isQuark = sourceUriString.startsWith("quark://", ignoreCase = true)
            val isCloud189 = sourceUriString.startsWith("cloud189://", ignoreCase = true)
            val reqBuilder = Request.Builder()
                .url(imageUrl)
                .get()
                .header(
                    "User-Agent",
                    when {
                        isQuark -> QuarkTvClient.USER_AGENT
                        isCloud189 -> Cloud189TvClient.USER_AGENT
                        else -> "LocalTV-Android/4.0"
                    },
                )
            if (isQuark) {
                reqBuilder.header("Referer", "https://pan.quark.cn/")
            } else if (isCloud189) {
                reqBuilder.header("Referer", "https://cloud.189.cn/")
            } else if (WebDavClient.isSameOrigin(imageUrl, sourceUriString)) {
                authHeaderProvider?.invoke(sourceUriString)?.let { reqBuilder.header("Authorization", it) }
            }
            WebDavClient.httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bodyBytes = resp.body?.bytes() ?: return null
                if (bodyBytes.isEmpty() || bodyBytes.size > 4 * 1024 * 1024) return null
                decodeSampledBitmap(bodyBytes, TARGET_THUMB_W, TARGET_THUMB_H)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray, reqW: Int, reqH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val scaled = scaleBitmapMax(decoded, reqW, reqH)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun scaleBitmapMax(src: Bitmap, maxW: Int, maxH: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return src
        if (w <= maxW && h <= maxH) return src
        val ratio = minOf(maxW.toFloat() / w.toFloat(), maxH.toFloat() / h.toFloat())
        val outW = (w * ratio).roundToInt().coerceAtLeast(1)
        val outH = (h * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, outW, outH, true)
    }

    private fun decodeBestThumb(uri: Uri, mode: ThumbMode): LoadedThumb {
        val retriever = MediaMetadataRetriever()
        var duration = 0L
        var width = 0
        var height = 0
        var best: Bitmap? = null
        try {
            setRetrieverSource(retriever, uri)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0

            val points = if (mode == ThumbMode.FAST) FAST_THUMB_POINTS else THUMB_POINTS
            if (duration > 0L) {
                var bestScore = -1.0
                for (point in points) {
                    val candidate = extractScaledFrame(
                        retriever,
                        (duration * point * 1000.0).toLong(),
                        TARGET_THUMB_W,
                        TARGET_THUMB_H,
                    ) ?: continue
                    if (points.size == 1) {
                        best = candidate
                        break
                    }
                    val score = scoreBitmap(candidate)
                    if (score > bestScore) {
                        if (best != null && best !== candidate) best.recycle()
                        best = candidate
                        bestScore = score
                    } else {
                        candidate.recycle()
                    }
                    if (score >= GOOD_FRAME_SCORE) break
                }
            }
            if (best == null) {
                best = extractScaledFrame(retriever, 0L, TARGET_THUMB_W, TARGET_THUMB_H)
            }
        } catch (_: Throwable) {
            // 损坏或不支持解码的容器保留占位图
        } finally {
            safeRelease(retriever)
        }
        return LoadedThumb(best, ThumbMeta(durationMs = duration, width = width, height = height))
    }

    private fun scoreBitmap(bitmap: Bitmap): Double {
        val w = 32
        val h = 18
        val tiny = Bitmap.createScaledBitmap(bitmap, w, h, true)
        return try {
            val pixels = IntArray(w * h)
            tiny.getPixels(pixels, 0, w, 0, 0, w, h)
            frameScore(pixels)
        } finally {
            if (tiny !== bitmap) tiny.recycle()
        }
    }

    private fun setRetrieverSource(retriever: MediaMetadataRetriever, uri: Uri) {
        val scheme = uri.scheme?.lowercase()
        when {
            scheme == "file" && !uri.path.isNullOrEmpty() -> {
                retriever.setDataSource(uri.path)
            }
            scheme == "quark" || scheme == "alist" || scheme == "http" || scheme == "https" -> {
                val urlStr = uri.toString()
                val resolved = streamResolver?.invoke(urlStr)
                if (resolved != null &&
                    (resolved.url.startsWith("http://", true) || resolved.url.startsWith("https://", true))
                ) {
                    retriever.setDataSource(resolved.url, resolved.headers)
                } else if (scheme == "http" || scheme == "https") {
                    val headers = authHeaderProvider?.invoke(urlStr)
                        ?.let { mapOf("Authorization" to it) }
                        ?: emptyMap()
                    retriever.setDataSource(urlStr, headers)
                } else {
                    throw IllegalStateException("无法解析远程缩略图地址：$urlStr")
                }
            }
            else -> {
                retriever.setDataSource(appContext, uri)
            }
        }
    }

    private fun extractScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        targetW: Int,
        targetH: Int,
    ): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                targetW,
                targetH,
            )
        } else {
            val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return null
            if (raw.width <= 0 || raw.height <= 0) {
                raw.recycle()
                return null
            }
            val scaled = scaleBitmapMax(raw, targetW, targetH)
            if (scaled !== raw) raw.recycle()
            scaled
        }
    }

    private fun thumbFile(key: String): File = File(cacheDir, "$key.jpg")

    private fun readMeta(key: String): ThumbMeta {
        val metaRaw = metaPrefs.getString(key, null) ?: return ThumbMeta()
        val parts = metaRaw.split("|")
        return ThumbMeta(
            durationMs = parts.getOrNull(0)?.toLongOrNull() ?: 0L,
            width = parts.getOrNull(1)?.toIntOrNull() ?: 0,
            height = parts.getOrNull(2)?.toIntOrNull() ?: 0,
        )
    }

    private fun fromDisk(key: String): LoadedThumb? {
        val f = thumbFile(key)
        if (!f.exists()) return null
        val bitmap = BitmapFactory.decodeFile(f.path) ?: return null
        runCatching { f.setLastModified(System.currentTimeMillis()) }
        return LoadedThumb(bitmap, readMeta(key))
    }

    private fun saveToDisk(key: String, loaded: LoadedThumb) {
        val meta = loaded.meta
        metaPrefs.edit().putString(key, "${meta.durationMs}|${meta.width}|${meta.height}").apply()
        val bitmap = loaded.bitmap ?: return
        runCatching {
            val f = thumbFile(key)
            f.parentFile?.mkdirs()
            f.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
            }
        }
    }

    private fun pruneDiskCacheIfNeeded() {
        val maxBytes = 150L * 1024L * 1024L
        val maxFiles = 1200
        val files = cacheDir.listFiles() ?: return
        var totalBytes = files.sumOf { it.length() }
        if (totalBytes <= maxBytes && files.size <= maxFiles) return

        val sorted = files.sortedBy { it.lastModified() }
        var remainingFiles = sorted.size
        for (f in sorted) {
            if (totalBytes <= maxBytes * 0.8 && remainingFiles <= maxFiles * 0.8) break
            val len = f.length()
            val key = f.nameWithoutExtension
            if (f.delete()) {
                totalBytes -= len
                remainingFiles--
                metaPrefs.edit().remove(key).apply()
            }
        }
    }

    private fun safeRelease(retriever: MediaMetadataRetriever) {
        runCatching { retriever.release() }
    }

    companion object {
        private const val TARGET_THUMB_W = 480
        private const val TARGET_THUMB_H = 270
        private const val FAILURE_COOLDOWN_MS = 5 * 60_000L
    }
}
