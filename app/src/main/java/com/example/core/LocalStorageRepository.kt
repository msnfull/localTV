package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 零权限本地媒体仓库：
 * - 通过 SAF (OpenDocumentTree) 持久化授权浏览本地文件夹 / U 盘
 * - 自动扫描应用私有内置及外接存储视频目录（getExternalFilesDirs）
 * - 本地保存播放进度、继续观看列表与播放器偏好设置
 * - 纯离线设计，不依赖网络
 */
class LocalStorageRepository(private val context: Context) {

    private val sourcesPrefs = context.getSharedPreferences("localtv_sources", Context.MODE_PRIVATE)
    private val progressPrefs = context.getSharedPreferences("localtv_progress", Context.MODE_PRIVATE)
    private val settingsPrefs = context.getSharedPreferences("localtv_settings", Context.MODE_PRIVATE)

    // ---------------- 来源管理（SAF 文件夹 + 应用私有目录） ----------------

    fun loadSavedSources(): List<SavedSource> {
        val raw = sourcesPrefs.getString("sources_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val uriStr = obj.optString("uri")
                    if (uriStr.isBlank()) continue
                    add(
                        SavedSource(
                            uriString = uriStr,
                            displayName = obj.optString("name", "视频文件夹"),
                            isSafTree = obj.optBoolean("isSafTree", true),
                            addedAt = obj.optLong("addedAt", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addSafSource(uri: Uri): SavedSource {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val doc = DocumentFile.fromTreeUri(context, uri)
        val name = doc?.name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?: "本地视频"
        val current = loadSavedSources().filterNot { it.uriString == uri.toString() }.toMutableList()
        val added = SavedSource(uri.toString(), name, isSafTree = true)
        current.add(0, added)
        persistSources(current)
        return added
    }

    fun removeSafSource(uriString: String) {
        val current = loadSavedSources().filterNot { it.uriString == uriString }
        persistSources(current)
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    private fun persistSources(list: List<SavedSource>) {
        val arr = JSONArray()
        list.forEach { src ->
            arr.put(
                JSONObject()
                    .put("uri", src.uriString)
                    .put("name", src.displayName)
                    .put("isSafTree", src.isSafTree)
                    .put("addedAt", src.addedAt)
            )
        }
        sourcesPrefs.edit().putString("sources_json", arr.toString()).apply()
    }

    /** 应用专属视频目录（内置 + 外接 U 盘 / SD 卡），零权限即可读取 */
    fun appVideoDirectories(): List<SavedSource> {
        val dirs = context.getExternalFilesDirs(null).filterNotNull()
        return dirs.mapIndexed { index, dir ->
            val moviesDir = File(dir, "Videos").apply { if (!exists()) mkdirs() }
            SavedSource(
                uriString = Uri.fromFile(moviesDir).toString(),
                displayName = if (index == 0) "应用内置视频" else "外接存储 ${index + 1}",
                isSafTree = false,
                addedAt = 0L,
            )
        }
    }

    fun hasVideosInAppStorage(): Boolean {
        return appVideoDirectories().any { src ->
            val dir = src.uri.path?.let(::File) ?: return@any false
            dir.listFiles()?.any { !it.name.startsWith(".") && (it.isDirectory || isVideoName(it.name)) } == true
        }
    }

    // ---------------- 目录扫描 ----------------

    suspend fun listDirectory(uriString: String, sortMode: SortMode): List<MediaEntry> = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val rawEntries = when (uri.scheme) {
            "content" -> listSafDirectory(uri)
            "file" -> listFileDirectory(File(uri.path ?: return@withContext emptyList()))
            else -> emptyList()
        }
        sortEntries(rawEntries, sortMode)
    }

    data class FolderPreview(
        val coverVideo: MediaEntry? = null,
        val summary: String,
        val dirCount: Int = 0,
        val videoCount: Int = 0,
    )

    /** 轻量扫描来源目录首层统计，并在首层无视频时最多向下探测 2 层获取一张封面视频 */
    suspend fun scanFolderPreview(
        source: SavedSource,
        preferredProgress: PlaybackProgress? = null,
    ): FolderPreview = withContext(Dispatchers.IO) {
        val topEntries = runCatching { listDirectory(source.uriString, SortMode.NATURAL) }
            .getOrDefault(emptyList())
        val dirs = topEntries.filter { it.isDirectory }
        val videos = topEntries.filter { !it.isDirectory }

        val summary = when {
            dirs.isEmpty() && videos.isEmpty() -> if (source.isSafTree) "空目录" else "暂无视频"
            dirs.isNotEmpty() && videos.isNotEmpty() -> "${dirs.size} 目录 · ${videos.size} 视频"
            dirs.isNotEmpty() -> "${dirs.size} 个子目录"
            else -> "${videos.size} 个视频"
        }

        val progressCover = preferredProgress?.let { p ->
            MediaEntry(
                key = p.key,
                name = p.title,
                uriString = p.uriString,
                isDirectory = false,
                sizeBytes = p.sizeBytes,
                lastModified = p.lastModified,
                extension = extensionOf(p.title).uppercase(),
            )
        }

        val cover = progressCover
            ?: videos.firstOrNull()
            ?: findFirstVideoNested(dirs, maxDepth = 2)

        FolderPreview(
            coverVideo = cover,
            summary = summary,
            dirCount = dirs.size,
            videoCount = videos.size,
        )
    }

    private suspend fun findFirstVideoNested(dirs: List<MediaEntry>, maxDepth: Int): MediaEntry? {
        if (maxDepth <= 0 || dirs.isEmpty()) return null
        val queue = ArrayDeque<Pair<String, Int>>()
        dirs.take(6).forEach { queue.addLast(it.uriString to 1) }
        var visited = 0
        while (queue.isNotEmpty() && visited < 12) {
            val (dirUri, depth) = queue.removeFirst()
            visited++
            val entries = runCatching { listDirectory(dirUri, SortMode.NATURAL) }
                .getOrDefault(emptyList())
            entries.firstOrNull { !it.isDirectory }?.let { return it }
            if (depth < maxDepth) {
                entries.filter { it.isDirectory }.take(4).forEach { sub ->
                    queue.addLast(sub.uriString to (depth + 1))
                }
            }
        }
        return null
    }

    private fun listFileDirectory(dir: File): List<MediaEntry> {
        val children = dir.listFiles()?.filter { !it.name.startsWith(".") } ?: return emptyList()
        val subtitleFiles = children.filter { it.isFile && isSubtitleName(it.name) }
            .map { sub ->
                val uriStr = Uri.fromFile(sub).toString()
                SubtitleEntry(
                    key = uriStr,
                    name = sub.name,
                    uriString = uriStr,
                    extension = extensionOf(sub.name),
                )
            }

        return children.mapNotNull { f ->
            when {
                f.isDirectory -> {
                    val uriStr = Uri.fromFile(f).toString()
                    MediaEntry(
                        key = uriStr,
                        name = f.name,
                        uriString = uriStr,
                        isDirectory = true,
                        lastModified = f.lastModified(),
                    )
                }
                f.isFile && isVideoName(f.name) -> {
                    val uriStr = Uri.fromFile(f).toString()
                    val (matchedList, hasMatch) = matchSubtitles(f.name, subtitleFiles) { it.name }
                    MediaEntry(
                        key = uriStr,
                        name = f.name,
                        uriString = uriStr,
                        isDirectory = false,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        extension = extensionOf(f.name).uppercase(),
                        subtitleUris = matchedList,
                        matchedSubtitleKey = if (hasMatch) matchedList.firstOrNull()?.key else null,
                    )
                }
                else -> null
            }
        }
    }

    private fun listSafDirectory(treeOrDirUri: Uri): List<MediaEntry> {
        val children = querySafChildren(treeOrDirUri)
        val subs = children
            .filter { !it.isDirectory && isSubtitleName(it.name) }
            .map { child ->
                SubtitleEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    extension = extensionOf(child.name),
                )
            }

        return children.mapNotNull { child ->
            if (child.name.startsWith(".")) return@mapNotNull null
            when {
                child.isDirectory -> MediaEntry(
                    key = child.uriString,
                    name = child.name,
                    uriString = child.uriString,
                    isDirectory = true,
                    lastModified = child.lastModified,
                )
                isVideoName(child.name) -> {
                    val (matchedList, hasMatch) = matchSubtitles(child.name, subs) { it.name }
                    MediaEntry(
                        key = child.uriString,
                        name = child.name,
                        uriString = child.uriString,
                        isDirectory = false,
                        sizeBytes = child.sizeBytes,
                        lastModified = child.lastModified,
                        extension = extensionOf(child.name).uppercase(),
                        subtitleUris = matchedList,
                        matchedSubtitleKey = if (hasMatch) matchedList.firstOrNull()?.key else null,
                    )
                }
                else -> null
            }
        }
    }

    private data class SafChild(
        val uriString: String,
        val name: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val lastModified: Long,
    )

    /**
     * 使用 DocumentsContract.buildChildDocumentsUriUsingTree 批量查询，
     * 速度比 DocumentFile.listFiles() 快 5~10 倍（避免逐文件 IPC）。
     */
    private fun querySafChildren(dirUri: Uri): List<SafChild> {
        val results = mutableListOf<SafChild>()
        val parentDocId = runCatching {
            if (DocumentsContract.isDocumentUri(context, dirUri)) {
                DocumentsContract.getDocumentId(dirUri)
            } else {
                DocumentsContract.getTreeDocumentId(dirUri)
            }
        }.getOrNull() ?: return fallbackDocumentFileList(dirUri)

        val childrenUri = runCatching {
            DocumentsContract.buildChildDocumentsUriUsingTree(dirUri, parentDocId)
        }.getOrNull() ?: return fallbackDocumentFileList(dirUri)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        val queried = runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                    if (name.isEmpty()) continue
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                    val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                    val mod = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(dirUri, docId)
                    results += SafChild(
                        uriString = childUri.toString(),
                        name = name,
                        isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        sizeBytes = size,
                        lastModified = mod,
                    )
                }
            }
            true
        }.getOrDefault(false)

        return if (queried) results else fallbackDocumentFileList(dirUri)
    }

    private fun fallbackDocumentFileList(uri: Uri): List<SafChild> {
        val doc = DocumentFile.fromTreeUri(context, uri)
            ?: DocumentFile.fromSingleUri(context, uri)
            ?: return emptyList()
        return doc.listFiles().mapNotNull { f ->
            val name = f.name ?: return@mapNotNull null
            SafChild(
                uriString = f.uri.toString(),
                name = name,
                isDirectory = f.isDirectory,
                sizeBytes = f.length(),
                lastModified = f.lastModified(),
            )
        }
    }

    fun sortEntries(entries: List<MediaEntry>, sortMode: SortMode): List<MediaEntry> {
        val progressMap = if (sortMode == SortMode.PROGRESS) loadAllProgressMap() else emptyMap()
        return entries.sortedWith { a, b ->
            if (a.isDirectory != b.isDirectory) {
                if (a.isDirectory) -1 else 1
            } else {
                when (sortMode) {
                    SortMode.NATURAL -> naturalOrder.compare(a.name, b.name)
                    SortMode.NAME -> a.name.lowercase().compareTo(b.name.lowercase())
                    SortMode.RECENT -> b.lastModified.compareTo(a.lastModified)
                    SortMode.PROGRESS -> {
                        val pa = progressMap[a.key]?.lastPlayedAt ?: 0L
                        val pb = progressMap[b.key]?.lastPlayedAt ?: 0L
                        if (pa != pb) pb.compareTo(pa) else naturalOrder.compare(a.name, b.name)
                    }
                }
            }
        }
    }

    suspend fun readSubtitleBytes(sub: SubtitleEntry): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = sub.uri
            if (uri.scheme == "file") {
                val f = File(uri.path ?: return@runCatching null)
                if (f.length() > 10_000_000L) return@runCatching null
                f.readBytes()
            } else {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val data = input.readBytes()
                    if (data.size > 10_000_000) null else data
                }
            }
        }.getOrNull()
    }

    /** 解析单个外部/PhotoPicker视频 URI 的展示名与大小 */
    fun resolveSingleVideo(uri: Uri): MediaEntry {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "本地视频"
        var sizeBytes = 0L
        var lastModified = 0L
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        android.provider.OpenableColumns.DISPLAY_NAME,
                        android.provider.OpenableColumns.SIZE,
                    ),
                    null, null, null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        } else if (uri.scheme == "file") {
            val f = uri.path?.let(::File)
            if (f != null && f.exists()) {
                displayName = f.name
                sizeBytes = f.length()
                lastModified = f.lastModified()
            }
        }
        return MediaEntry(
            key = uri.toString(),
            name = displayName,
            uriString = uri.toString(),
            isDirectory = false,
            sizeBytes = sizeBytes,
            lastModified = lastModified,
            extension = extensionOf(displayName).uppercase().ifEmpty { "VIDEO" },
        )
    }

    // ---------------- 播放进度 ----------------

    fun saveProgress(item: PlaybackProgress) {
        val obj = JSONObject()
            .put("key", item.key)
            .put("uri", item.uriString)
            .put("title", item.title)
            .put("pos", item.positionMs)
            .put("dur", item.durationMs)
            .put("pct", item.percent)
            .put("at", item.lastPlayedAt)
            .put("parent", item.parentUriString ?: "")
            .put("size", item.sizeBytes)
            .put("mod", item.lastModified)
        progressPrefs.edit().putString("p:${item.key}", obj.toString()).apply()
    }

    fun getProgress(key: String): PlaybackProgress? {
        val raw = progressPrefs.getString("p:$key", null) ?: return null
        return parseProgressJson(raw)
    }

    fun getSubtitleOffset(key: String): Long =
        progressPrefs.getLong("offset:$key", 0L)

    fun saveSubtitleOffset(key: String, offsetMs: Long) {
        progressPrefs.edit().putLong("offset:$key", offsetMs).apply()
    }

    fun loadAllProgressMap(): Map<String, PlaybackProgress> {
        val result = mutableMapOf<String, PlaybackProgress>()
        for ((k, v) in progressPrefs.all) {
            if (!k.startsWith("p:") || v !is String) continue
            parseProgressJson(v)?.let { result[it.key] = it }
        }
        return result
    }

    fun loadContinueWatching(
        perFolderOnly: Boolean = loadSettings().continueWatchingPerFolderOnly,
        limit: Int = Int.MAX_VALUE,
    ): List<PlaybackProgress> = filterContinueWatching(
        items = loadAllProgressMap().values,
        perFolderOnly = perFolderOnly,
        limit = limit,
    )

    fun removeProgress(key: String) {
        progressPrefs.edit().remove("p:$key").apply()
    }

    private fun parseProgressJson(raw: String): PlaybackProgress? = runCatching {
        val obj = JSONObject(raw)
        PlaybackProgress(
            key = obj.getString("key"),
            uriString = obj.getString("uri"),
            title = obj.getString("title"),
            positionMs = obj.optLong("pos", 0L),
            durationMs = obj.optLong("dur", 0L),
            percent = obj.optInt("pct", 0),
            lastPlayedAt = obj.optLong("at", 0L),
            parentUriString = obj.optString("parent").takeIf { it.isNotBlank() },
            sizeBytes = obj.optLong("size", 0L),
            lastModified = obj.optLong("mod", 0L),
        )
    }.getOrNull()

    // ---------------- 设置 ----------------

    fun loadSettings(): PlayerSettings = PlayerSettings(
        speed = settingsPrefs.getFloat("speed", 1f).coerceIn(0.5f, 3f),
        aspectMode = AspectMode.entries.getOrElse(settingsPrefs.getInt("aspect", 0)) { AspectMode.FIT },
        autoPlayNext = settingsPrefs.getBoolean("auto_next", true),
        subSizeSp = settingsPrefs.getInt("sub_size", 22).coerceIn(14, 48),
        subBottomPercent = settingsPrefs.getInt("sub_bottom", 8).coerceIn(2, 50),
        subBackdrop = settingsPrefs.getBoolean("sub_backdrop", true),
        thumbMode = ThumbMode.entries.getOrElse(settingsPrefs.getInt("thumb_mode", 0)) { ThumbMode.SMART },
        viewMode = ViewMode.entries.getOrElse(settingsPrefs.getInt("view_mode", 0)) { ViewMode.GRID },
        sortMode = SortMode.entries.getOrElse(settingsPrefs.getInt("sort_mode", 0)) { SortMode.NATURAL },
        continueWatchingPerFolderOnly = settingsPrefs.getBoolean("cw_per_folder", true),
    )

    fun saveSettings(s: PlayerSettings) {
        settingsPrefs.edit()
            .putFloat("speed", s.speed)
            .putInt("aspect", s.aspectMode.ordinal)
            .putBoolean("auto_next", s.autoPlayNext)
            .putInt("sub_size", s.subSizeSp)
            .putInt("sub_bottom", s.subBottomPercent)
            .putBoolean("sub_backdrop", s.subBackdrop)
            .putInt("thumb_mode", s.thumbMode.ordinal)
            .putInt("view_mode", s.viewMode.ordinal)
            .putInt("sort_mode", s.sortMode.ordinal)
            .putBoolean("cw_per_folder", s.continueWatchingPerFolderOnly)
            .apply()
    }
}
