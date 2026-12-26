package com.example.core

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

val VIDEO_EXT = setOf(
    "mp4", "mkv", "avi", "mov", "ts", "m2ts", "webm", "flv", "m4v", "3gp", "mpg", "mpeg", "wmv", "rmvb",
)

val SUB_EXT = setOf("srt", "ass", "ssa", "vtt")

private val TOKEN_REGEX = Regex("\\d+|\\D+")
private val TIME_REGEX = Regex("(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{1,3})")
private val ASS_DRAW_REGEX = Regex("\\{[^}]*\\\\p[1-9]")
private val ASS_TAG_REGEX = Regex("\\{[^}]*\\}")
private val HTML_TAG_REGEX = Regex("<[^>]+>|\\{\\\\[^}]*\\}")
private val BLANK_LINE_REGEX = Regex("\n[ \t]*\n+")

private val CHINESE_SUB_TAGS = listOf("zh", "chs", "cht", "sc", "tc", "cn", "gb", "big5", "hans", "hant")

fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

fun baseNameOf(name: String): String = name.substringBeforeLast('.', name)

fun isVideoName(name: String): Boolean = extensionOf(name) in VIDEO_EXT

fun isSubtitleName(name: String): Boolean = extensionOf(name) in SUB_EXT

/** 自然排序：第2集排在第10集前面（缓存正则并安全处理超长数字串） */
val naturalOrder = Comparator<String> { a, b ->
    val x = TOKEN_REGEX.findAll(a.lowercase()).map { it.value }.toList()
    val y = TOKEN_REGEX.findAll(b.lowercase()).map { it.value }.toList()
    var r = 0
    var i = 0
    val limit = minOf(x.size, y.size)
    while (r == 0 && i < limit) {
        val xi = x[i]
        val yi = y[i]
        r = if (xi[0].isDigit() && yi[0].isDigit()) {
            xi.toBigInteger().compareTo(yi.toBigInteger())
        } else {
            xi.compareTo(yi)
        }
        i++
    }
    if (r != 0) r else x.size - y.size
}

/** 同名字幕优先匹配（且中文后缀优先于其他语言），其余字幕按自然排序排列 */
fun <T> matchSubtitles(
    videoName: String,
    candidates: List<T>,
    nameOf: (T) -> String,
): Pair<List<T>, Boolean> {
    val base = baseNameOf(videoName).lowercase()
    val validSubs = candidates
        .filter { isSubtitleName(nameOf(it)) }
        .sortedWith { a, b -> naturalOrder.compare(nameOf(a), nameOf(b)) }

    val (matched, others) = validSubs.partition {
        val n = baseNameOf(nameOf(it)).lowercase()
        n == base || n.startsWith("$base.") || n.startsWith("$base-") || n.startsWith("${base}_")
    }

    val prioritizedMatch = matched.sortedBy { item ->
        val suffix = baseNameOf(nameOf(item)).lowercase().removePrefix(base)
        when {
            suffix.isEmpty() -> 0
            CHINESE_SUB_TAGS.any { tag -> suffix.contains(tag) } -> 1
            else -> 2
        }
    }

    return (prioritizedMatch + others) to prioritizedMatch.isNotEmpty()
}

/** 按住快进/快退时间越久（repeat 越大），步长平滑放大 */
fun seekStep(repeat: Int, durationMs: Long): Long = when {
    repeat < 4 -> 10_000L
    repeat < 12 -> 30_000L
    repeat < 24 -> 60_000L
    else -> max(60_000L, durationMs / 50L)
}

/** 开头 10 秒内或接近片尾（>95% 或剩余 <30秒）不续播 */
fun resumePosition(savedMs: Long, durationMs: Long): Long {
    if (savedMs < 10_000L) return 0L
    if (durationMs > 0L && (savedMs > durationMs * 95L / 100L || durationMs - savedMs < 30_000L)) {
        return 0L
    }
    return savedMs
}

fun formatTime(ms: Long): String {
    val s = ms.coerceAtLeast(0L) / 1000L
    return if (s >= 3600L) {
        "%d:%02d:%02d".format(s / 3600L, (s / 60L) % 60L, s % 60L)
    } else {
        "%02d:%02d".format(s / 60L, s % 60L)
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> "%.1f GB".format(bytes / gb)
        bytes >= mb -> "%.0f MB".format(bytes / mb)
        bytes >= kb -> "%.0f KB".format(bytes / kb)
        else -> "$bytes B"
    }
}

fun resolutionBadge(width: Int, height: Int): String? {
    val maxSide = maxOf(width, height)
    return when {
        maxSide >= 3600 -> "4K"
        maxSide >= 2400 -> "2K"
        maxSide >= 1700 -> "1080P"
        maxSide >= 1150 -> "720P"
        maxSide >= 700 -> "480P"
        else -> null
    }
}

/** 自动检测 BOM、严格 UTF-8 与 GB18030（中文老字幕） */
fun decodeText(bytes: ByteArray): String {
    fun hasHead(vararg v: Int) =
        bytes.size >= v.size && v.indices.all { bytes[it] == v[it].toByte() }
    if (hasHead(0xEF, 0xBB, 0xBF)) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    if (hasHead(0xFF, 0xFE)) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    if (hasHead(0xFE, 0xFF)) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    return try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        runCatching { String(bytes, Charset.forName("GB18030")) }
            .getOrElse { String(bytes, Charsets.UTF_8) }
    }
}

data class SubtitleCue(val start: Long, val end: Long, val text: String)

private fun parseTimestamp(s: String): Long? {
    val m = TIME_REGEX.find(s) ?: return null
    val (h, min, sec, frac) = m.destructured
    return (h.ifEmpty { "0" }.toLong() * 3600L + min.toLong() * 60L + sec.toLong()) * 1000L +
        frac.padEnd(3, '0').take(3).toLong()
}

private fun decodeHtmlEntities(s: String): String = s
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")

/** 支持 SRT / VTT / ASS(SSA)，修复畸形 ASS 表头越界风险 */
fun parseSubtitles(content: String, ext: String): List<SubtitleCue> {
    val text = content.replace("\r\n", "\n").replace('\r', '\n')
    val cues = mutableListOf<SubtitleCue>()
    val cleanExt = ext.lowercase()

    if (cleanExt == "ass" || cleanExt == "ssa") {
        var inEvents = false
        var fields = listOf("layer", "start", "end", "style", "name", "marginl", "marginr", "marginv", "effect", "text")
        var startIdx = 1
        var endIdx = 2
        for (line in text.lineSequence()) {
            val l = line.trim()
            if (l.startsWith("[")) {
                inEvents = l.equals("[Events]", ignoreCase = true)
                continue
            }
            if (!inEvents) continue
            if (l.startsWith("Format:", ignoreCase = true)) {
                fields = l.substring(7).split(",").map { it.trim().lowercase() }
                startIdx = fields.indexOf("start")
                endIdx = fields.indexOf("end")
                continue
            }
            if (!l.startsWith("Dialogue:", ignoreCase = true)) continue
            if (startIdx < 0 || endIdx < 0 || fields.isEmpty()) continue
            val p = l.substring(9).split(",", limit = fields.size)
            if (p.size <= maxOf(startIdx, endIdx) || p.size < fields.size) continue
            val start = parseTimestamp(p[startIdx]) ?: continue
            val end = parseTimestamp(p[endIdx]) ?: continue
            if (end <= start) continue
            val raw = p.last()
            if (ASS_DRAW_REGEX.containsMatchIn(raw)) continue
            val cleaned = raw
                .replace(ASS_TAG_REGEX, "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace("\\h", " ")
                .trim()
            if (cleaned.isNotEmpty()) cues += SubtitleCue(start, end, cleaned)
        }
    } else {
        for (block in text.split(BLANK_LINE_REGEX)) {
            val lines = block.trim().lines()
            val timeLineIdx = lines.indexOfFirst { "-->" in it }
            if (timeLineIdx < 0) continue
            val start = parseTimestamp(lines[timeLineIdx].substringBefore("-->")) ?: continue
            val end = parseTimestamp(lines[timeLineIdx].substringAfter("-->")) ?: continue
            if (end <= start) continue
            val body = lines.drop(timeLineIdx + 1)
                .joinToString("\n")
                .replace(HTML_TAG_REGEX, "")
                .let(::decodeHtmlEntities)
                .trim()
            if (body.isNotEmpty()) cues += SubtitleCue(start, end, body)
        }
    }

    return cues.sortedBy { it.start }
}

/**
 * O(log n) 二分查找当前时间点字幕，比原版线性扫描在长电影（2000+条字幕）下快百倍。
 * 要求 cues 已按 start 升序排列。
 */
fun cueTextAt(cues: List<SubtitleCue>, posMs: Long): String {
    if (cues.isEmpty()) return ""
    var low = 0
    var high = cues.lastIndex
    var lastCandidate = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (cues[mid].start <= posMs) {
            lastCandidate = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    if (lastCandidate < 0) return ""
    // 向前回溯最多 24 条以兼容重叠字幕（双语/注释轨道）
    val hits = ArrayList<String>(2)
    val startBack = (lastCandidate - 24).coerceAtLeast(0)
    for (i in startBack..lastCandidate) {
        val cue = cues[i]
        if (posMs >= cue.start && posMs < cue.end) {
            hits.add(cue.text)
        }
    }
    return hits.joinToString("\n")
}

/** 避开片头片尾雷同画面：智能采样时间点（占时长比例） */
val THUMB_POINTS = listOf(0.38, 0.55, 0.72, 0.22)
val FAST_THUMB_POINTS = listOf(0.25)
val KEYFRAME_STRIP_POINTS = listOf(0.18, 0.40, 0.62, 0.84)

/**
 * 增强版画面信息量评分：亮度标准差 + 过暗/过亮曝光惩罚。
 * 纯黑、纯白、纯色转场接近 0；清晰明亮且有层次的剧照得分最高。
 */
fun frameScore(pixels: IntArray): Double {
    if (pixels.isEmpty()) return 0.0
    var sum = 0.0
    var square = 0.0
    for (p in pixels) {
        val r = (p shr 16) and 255
        val g = (p shr 8) and 255
        val b = p and 255
        val y = 0.299 * r + 0.587 * g + 0.114 * b
        sum += y
        square += y * y
    }
    val mean = sum / pixels.size
    val stdDev = sqrt((square / pixels.size - mean * mean).coerceAtLeast(0.0))
    val exposurePenalty = when {
        mean < 18.0 -> 0.25
        mean < 32.0 -> 0.65
        mean > 240.0 -> 0.25
        mean > 220.0 -> 0.65
        else -> 1.0
    }
    return stdDev * exposurePenalty
}

const val GOOD_FRAME_SCORE = 32.0

/** 抗碰撞稳定哈希键（兼容 file:// 与 SAF content:// URI） */
fun stableThumbKey(id: String, sizeBytes: Long, lastModified: Long): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest("$id|$sizeBytes|$lastModified".toByteArray(Charsets.UTF_8))
    val sb = StringBuilder(24)
    for (i in 0 until 10) {
        sb.append("%02x".format(digest[i]))
    }
    return sb.toString()
}

/** 进度条拖拽/快进缩略图桶键（每 5 秒对齐） */
fun scrubBucketMs(posMs: Long, bucketMs: Long = 5_000L): Long =
    (posMs.coerceAtLeast(0L) / bucketMs) * bucketMs

/** 计算距离目标位置的差值文案，如 +01:20 / -00:30 */
fun formatSeekDelta(targetMs: Long, originMs: Long): String {
    val diff = targetMs - originMs
    return (if (diff >= 0L) "+" else "-") + formatTime(abs(diff))
}

/** 过滤「继续观看」记录；默认每个文件夹只保留最后播放的那一个视频，不限总数 */
fun filterContinueWatching(
    items: Collection<PlaybackProgress>,
    perFolderOnly: Boolean,
    limit: Int = Int.MAX_VALUE,
): List<PlaybackProgress> {
    val sorted = items
        .filter { it.positionMs >= 5_000L || it.percent > 0 }
        .sortedByDescending { it.lastPlayedAt }
    if (!perFolderOnly) return sorted.take(limit)

    val seenFolders = mutableSetOf<String>()
    val result = mutableListOf<PlaybackProgress>()
    for (item in sorted) {
        val folderKey = item.parentUriString?.takeIf { it.isNotBlank() }
            ?: item.uriString.substringBeforeLast('/', item.key)
        if (seenFolders.add(folderKey)) {
            result += item
            if (result.size >= limit) break
        }
    }
    return result
}

private fun decodeUriSafe(raw: String): String =
    runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

/**
 * 提取 SAF tree/document URI 或 file:// URI 的规范化路径，便于计算子文件夹相对路径。
 * 例如：
 * - SAF tree: content://.../tree/primary%3AMovies%2FBBC -> "primary:Movies/BBC"
 * - SAF doc:  content://.../tree/.../document/primary%3AMovies%2FBBC%2FSub -> "primary:Movies/BBC/Sub"
 * - file:     file:///storage/emulated/0/Videos/Sub -> "/storage/emulated/0/Videos/Sub"
 */
fun extractUriPath(uriString: String?): String? {
    if (uriString.isNullOrBlank()) return null
    val decoded = decodeUriSafe(uriString)
    val docMarker = "/document/"
    val treeMarker = "/tree/"
    val rawPath = when {
        decoded.startsWith("cloud189://", ignoreCase = true) ||
            decoded.startsWith("quark://", ignoreCase = true) ||
            decoded.startsWith("alist://", ignoreCase = true) -> {
            val noQuery = decoded.substringBefore('?')
            val schemeEnd = noQuery.indexOf("://") + 3
            val pathStart = noQuery.indexOf('/', startIndex = schemeEnd)
            if (pathStart >= 0) {
                noQuery.substring(0, pathStart).lowercase() + noQuery.substring(pathStart)
            } else {
                noQuery.lowercase()
            }
        }
        decoded.startsWith("http://", ignoreCase = true) ||
            decoded.startsWith("https://", ignoreCase = true) -> {
            val noQuery = decoded.substringBefore('?')
            val schemeEnd = noQuery.indexOf("://") + 3
            val pathStart = noQuery.indexOf('/', startIndex = schemeEnd)
            if (pathStart >= 0) {
                noQuery.substring(0, pathStart).lowercase() + noQuery.substring(pathStart)
            } else {
                noQuery.lowercase()
            }
        }
        decoded.startsWith("file://") -> decoded.removePrefix("file://")
        docMarker in decoded -> decoded.substringAfterLast(docMarker)
        treeMarker in decoded -> decoded.substringAfterLast(treeMarker)
        else -> decoded
    }
    return rawPath.substringBefore('?').trimEnd('/').takeIf { it.isNotBlank() }
}

/** 判断某个目录/视频 URI 是否位于指定来源根目录之下（包含自身） */
fun isUriUnderSource(targetUriString: String?, source: SavedSource): Boolean {
    if (targetUriString.isNullOrBlank()) return false
    if (targetUriString == source.uriString) return true
    if (source.isQuark && targetUriString.startsWith("quark://", ignoreCase = true)) {
        val srcId = source.accountId ?: source.uriString.removePrefix("quark://").substringBefore('/')
        val tgtId = targetUriString.removePrefix("quark://").substringBefore('/')
        if (srcId.isNotBlank() && srcId.equals(tgtId, ignoreCase = true) && source.uriString.endsWith("/0")) {
            return true
        }
    }
    if (source.isCloud189 && targetUriString.startsWith("cloud189://", ignoreCase = true)) {
        val srcId = source.accountId ?: source.uriString.removePrefix("cloud189://").substringBefore('/')
        val tgtId = targetUriString.removePrefix("cloud189://").substringBefore('/')
        if (srcId.isNotBlank() && srcId.equals(tgtId, ignoreCase = true) &&
            source.uriString.endsWith("/${Cloud189TvClient.NODE_ROOT}", ignoreCase = true)
        ) {
            return true
        }
    }
    val targetPath = extractUriPath(targetUriString) ?: return false
    val rootPath = extractUriPath(source.uriString) ?: return false
    return targetPath == rootPath || targetPath.startsWith("$rootPath/")
}

/**
 * 解析「继续观看」卡片显示的文件夹路径：以用户添加的根文件夹为起点；
 * 若视频位于子文件夹中，返回完整相对路径（如 `根文件夹 / 子目录A / 子目录B`）。
 */
fun resolveFolderDisplayPath(
    parentUriString: String?,
    sources: List<SavedSource>,
    fallbackVideoUri: String? = null,
): String? {
    val candidate = parentUriString?.takeIf { it.isNotBlank() }
        ?: fallbackVideoUri?.takeIf { it.isNotBlank() }?.substringBeforeLast('/')
        ?: return null

    // 精确匹配根目录
    sources.firstOrNull { it.uriString == candidate }?.let { return it.displayName }

    // 天翼云盘 目录 URI 形如 cloud189://<id>/<nodeId>/<encodedFolderName>
    if (candidate.startsWith("cloud189://", ignoreCase = true)) {
        val rest = candidate.substring("cloud189://".length).substringBefore('?')
        val parts = rest.split('/').filter { it.isNotBlank() }
        val accountId = parts.getOrNull(0)
        val rootSrc = sources.firstOrNull { src ->
            src.isCloud189 && (src.accountId == accountId || src.uriString.startsWith("cloud189://$accountId/", true))
        }
        val folderName = parts.getOrNull(2)?.let { decodeUriSafe(it.replace("+", "%2B")) }
        return when {
            rootSrc != null && !folderName.isNullOrBlank() -> "${rootSrc.displayName} / $folderName"
            rootSrc != null -> rootSrc.displayName
            !folderName.isNullOrBlank() -> folderName
            else -> "天翼云盘"
        }
    }

    // 夸克TV 目录 URI 形如 quark://<id>/<fid>/<encodedFolderName>
    if (candidate.startsWith("quark://", ignoreCase = true)) {
        val rest = candidate.substring("quark://".length).substringBefore('?')
        val parts = rest.split('/').filter { it.isNotBlank() }
        val accountId = parts.getOrNull(0)
        val rootSrc = sources.firstOrNull { src ->
            src.isQuark && (src.accountId == accountId || src.uriString.startsWith("quark://$accountId/", true))
        }
        val folderName = parts.getOrNull(2)?.let { decodeUriSafe(it.replace("+", "%2B")) }
        return when {
            rootSrc != null && !folderName.isNullOrBlank() -> "${rootSrc.displayName} / $folderName"
            rootSrc != null -> rootSrc.displayName
            !folderName.isNullOrBlank() -> folderName
            else -> "夸克网盘"
        }
    }

    val candidatePath = extractUriPath(candidate)
    if (candidatePath != null) {
        // 优先匹配路径最长的根来源（防止嵌套添加的文件夹匹配到外层）
        val bestRoot = sources
            .mapNotNull { src ->
                val rootPath = extractUriPath(src.uriString) ?: return@mapNotNull null
                if (candidatePath == rootPath || candidatePath.startsWith("$rootPath/")) {
                    src to rootPath
                } else {
                    null
                }
            }
            .maxByOrNull { (_, rootPath) -> rootPath.length }

        if (bestRoot != null) {
            val (source, rootPath) = bestRoot
            val relative = if (candidatePath == rootPath) {
                ""
            } else {
                candidatePath.removePrefix("$rootPath/").trim('/')
            }
            return if (relative.isEmpty()) {
                source.displayName
            } else {
                val formattedRel = relative.split('/').filter { it.isNotBlank() }.joinToString(" / ")
                "${source.displayName} / $formattedRel"
            }
        }
    }

    // 兜底：无法匹配已添加来源时展示可读目录名
    val decoded = decodeUriSafe(candidate)
    val cleaned = decoded.substringAfterLast(':').trimEnd('/').substringAfterLast('/')
    return cleaned.takeIf { it.isNotBlank() }
}

/** 判断是否为需要走网络拉取的远程媒体 URI */
fun isRemoteMediaUri(uriString: String): Boolean =
    uriString.startsWith("http://", ignoreCase = true) ||
        uriString.startsWith("https://", ignoreCase = true) ||
        uriString.startsWith("alist://", ignoreCase = true) ||
        uriString.startsWith("quark://", ignoreCase = true) ||
        uriString.startsWith("cloud189://", ignoreCase = true)

/** 判断 HTTP/HTTPS 地址是否指向局域网 / 本机（用于「仅局域网」自动抽帧策略） */
fun isLanHttpUrl(url: String): Boolean {
    if (!url.startsWith("http://", ignoreCase = true) &&
        !url.startsWith("https://", ignoreCase = true)
    ) {
        return false
    }
    val host = runCatching {
        java.net.URI(url.trim()).host?.lowercase()?.trim('[', ']')
    }.getOrNull() ?: return false
    if (host.isEmpty()) return false
    if (host == "localhost" || host == "::1" || host.endsWith(".local") || host.endsWith(".lan")) {
        return true
    }
    if (host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80:")) {
        return true
    }
    val parts = host.split('.')
    if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
        val a = parts[0].toInt()
        val b = parts[1].toInt()
        return a == 10 ||
            a == 127 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 169 && b == 254)
    }
    return false
}

/** 判断给定视频是否允许自动调用 MediaMetadataRetriever 抽取视频帧 */
fun shouldAutoExtractVideoFrame(
    uriString: String,
    policy: RemoteThumbPolicy,
    alistServerUrl: String? = null,
): Boolean {
    if (!isRemoteMediaUri(uriString)) return true
    // 夸克网盘 / 天翼云盘禁止自动抽视频帧（容易触发限流/403），改为优先使用 thumbnail_url 与最近观看截图
    if (uriString.startsWith("quark://", ignoreCase = true) ||
        uriString.startsWith("cloud189://", ignoreCase = true)
    ) return false
    return when (policy) {
        RemoteThumbPolicy.OFF -> false
        RemoteThumbPolicy.ALL -> true
        RemoteThumbPolicy.LAN_ONLY -> {
            if (uriString.startsWith("alist://", ignoreCase = true)) {
                isLanHttpUrl(alistServerUrl.orEmpty())
            } else {
                isLanHttpUrl(uriString)
            }
        }
    }
}

