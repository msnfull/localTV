package com.example.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
 * 优化版高帧率缩略图引擎（应用核心亮点）：
 * 1. 并发解码线程池（按 CPU 核心自适应 2~3 线程），解决原版单线程排队慢的问题
 * 2. 内存（32MB 卡片 + 16MB 进度预览）+ 磁盘（150MB LRU 自动淘汰）两级缓存
 * 3. 抗碰撞 SHA-256 缓存键，兼容本地 File 与 SAF content:// URI
 * 4. 升级 480x270 高清缩略图 + 亮度与曝光加权避黑帧评分 + 分辨率/时长元信息缓存
 * 5. 支持进度条 5 秒桶预览缓存与 4 帧关键画面条提取（Keyframe Strip）
 * 6. 严格回收临时 Bitmap 与安全释放 MediaMetadataRetriever，杜绝 OOM 与 TV 盒子崩溃
 */
class ThumbnailEngine(private val context: Context) {

    private val appContext = context.applicationContext
    @Volatile
    var authHeaderProvider: ((String) -> String?)? = null
    @Volatile
    var streamResolver: ((String) -> ResolvedStream?)? = null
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

    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()

    fun peekMemory(entry: MediaEntry): LoadedThumb? {
        val key = stableThumbKey(entry.uriString, entry.sizeBytes, entry.lastModified)
        return memoryCache.get(key)
    }

    suspend fun loadThumb(
        entry: MediaEntry,
        thumbMode: ThumbMode,
        forceRefresh: Boolean = false,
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
            }
            val decoded = decodeBestThumb(entry.uri, thumbMode)
            if (decoded.bitmap != null) {
                memoryCache.put(key, decoded)
                saveToDisk(key, decoded)
                if (Math.random() < 0.05) pruneDiskCacheIfNeeded()
            } else if (decoded.meta.durationMs > 0L) {
                saveToDisk(key, decoded)
            }
            decoded
        }
    }

    /** 后台预热邻近剧集缩略图，按下键弹出选集抽屉瞬间显示 */
    fun prefetchEpisodes(entries: List<MediaEntry>, centerIndex: Int, thumbMode: ThumbMode) {
        if (entries.isEmpty()) return
        val from = (centerIndex - 3).coerceAtLeast(0)
        val to = (centerIndex + 4).coerceAtMost(entries.lastIndex)
        for (i in from..to) {
            val item = entries[i]
            val key = stableThumbKey(item.uriString, item.sizeBytes, item.lastModified)
            if (memoryCache.get(key) != null || !inFlightKeys.add(key)) continue
            prefetchScope.launch {
                try {
                    val loaded = fromDisk(key) ?: decodeBestThumb(item.uri, thumbMode).also {
                        if (it.bitmap != null) saveToDisk(key, it)
                    }
                    memoryCache.put(key, loaded)
                } finally {
                    inFlightKeys.remove(key)
                }
            }
        }
    }

    /** 进度条拖拽/快进实时预览帧（5秒分桶缓存，往返拖动零延迟） */
    suspend fun loadScrubFrame(uriString: String, posMs: Long): Bitmap? {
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

    /** 提取 4 帧关键画面条（用于影片帧预览弹窗与一键跳转指定场景） */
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
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        metaPrefs.edit().clear().apply()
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
                    val candidate = extractScaledFrame(retriever, (duration * point * 1000.0).toLong(), 480, 270)
                        ?: continue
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
            // 兜底：若按时长取帧失败，尝试提取首个关键帧
            if (best == null) {
                best = extractScaledFrame(retriever, 0L, 480, 270)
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
            val ratio = raw.height.toFloat() / raw.width.toFloat()
            val outH = (targetW * ratio).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(raw, targetW, outH, true)
            if (scaled !== raw) raw.recycle()
            scaled
        }
    }

    private fun thumbFile(key: String): File = File(cacheDir, "$key.jpg")

    private fun fromDisk(key: String): LoadedThumb? {
        val f = thumbFile(key)
        if (!f.exists()) return null
        val bitmap = BitmapFactory.decodeFile(f.path) ?: return null
        runCatching { f.setLastModified(System.currentTimeMillis()) }
        val metaRaw = metaPrefs.getString(key, null)
        val meta = if (metaRaw != null) {
            val parts = metaRaw.split("|")
            ThumbMeta(
                durationMs = parts.getOrNull(0)?.toLongOrNull() ?: 0L,
                width = parts.getOrNull(1)?.toIntOrNull() ?: 0,
                height = parts.getOrNull(2)?.toIntOrNull() ?: 0,
            )
        } else ThumbMeta()
        return LoadedThumb(bitmap, meta)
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
}
