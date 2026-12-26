package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.BreadcrumbItem
import com.example.core.LocalStorageRepository
import com.example.core.MediaEntry
import com.example.core.PlaybackProgress
import com.example.core.PlayerSession
import com.example.core.PlayerSettings
import com.example.core.SavedSource
import com.example.core.SortMode
import com.example.core.StorageAccount
import com.example.core.StorageProtocol
import com.example.core.SubtitleEntry
import com.example.core.ThumbnailEngine
import com.example.core.ViewMode
import com.example.core.WebDavClient
import com.example.core.WebDavConfig
import com.example.core.extensionOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface ContextDialogTarget {
    data class VideoItem(val entry: MediaEntry) : ContextDialogTarget
    data class FolderSource(val source: SavedSource) : ContextDialogTarget
}

data class BrowserUiState(
    val savedSources: List<SavedSource> = emptyList(),
    val appSources: List<SavedSource> = emptyList(),
    val storageAccounts: List<StorageAccount> = emptyList(),
    val breadcrumbs: List<BreadcrumbItem> = emptyList(),
    val currentEntries: List<MediaEntry> = emptyList(),
    val folderError: String? = null,
    val lastFocusedKey: String? = null,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val isLoading: Boolean = false,
    val progressMap: Map<String, PlaybackProgress> = emptyMap(),
    val continueWatching: List<PlaybackProgress> = emptyList(),
    val folderPreviews: Map<String, LocalStorageRepository.FolderPreview> = emptyMap(),
    val settings: PlayerSettings = PlayerSettings(),
    val cacheSizeBytes: Long = 0L,
    val thumbRefreshVersion: Int = 0,
    val snapshotVersions: Map<String, Int> = emptyMap(),
    val folderCoverRefreshVersions: Map<String, Int> = emptyMap(),
    val activePlayerSession: PlayerSession? = null,
    val keyframePreviewEntry: MediaEntry? = null,
    val contextDialogTarget: ContextDialogTarget? = null,
    val showSortDialog: Boolean = false,
    val showSettings: Boolean = false,
    val pendingCloudLoginsImport: LocalStorageRepository.CloudLoginsPreview? = null,
    val statusToast: String? = null,
    val hasAppStorageVideos: Boolean = false,
) {
    val isAtRoot: Boolean get() = breadcrumbs.isEmpty()

    val currentDirUri: String? get() = breadcrumbs.lastOrNull()?.uriString

    val filteredEntries: List<MediaEntry>
        get() = if (searchQuery.isBlank()) currentEntries
        else currentEntries.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }

    val folderCount: Int get() = filteredEntries.count { it.isDirectory }
    val videoCount: Int get() = filteredEntries.count { !it.isDirectory }
}

class LocalTvViewModel(application: Application) : AndroidViewModel(application) {

    val repository = LocalStorageRepository(application)
    val thumbEngine = ThumbnailEngine(application)

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()
    private var folderPreviewJob: Job? = null
    private var folderCoverRefreshJob: Job? = null

    init {
        thumbEngine.authHeaderProvider = repository::authHeaderForUrl
        thumbEngine.streamResolver = repository::resolvePlayableStreamBlocking
        thumbEngine.alistServerUrlProvider = repository::alistServerUrlForUri
        refreshHome()
    }

    fun refreshHome() {
        val saved = repository.loadSavedSources()
        val appDirs = repository.appVideoDirectories()
        val accounts = repository.loadStorageAccounts()
        val progressMap = repository.loadAllProgressMap()
        val settings = repository.loadSettings()
        thumbEngine.remoteThumbPolicy = settings.remoteThumbPolicy
        val continueList = repository.loadContinueWatching(settings.continueWatchingPerFolderOnly)
        val hasAppVideos = repository.hasVideosInAppStorage()
        val cacheBytes = thumbEngine.getDiskCacheSizeBytes()
        val allSources = saved + appDirs
        val keptPreviews = buildMap<String, LocalStorageRepository.FolderPreview> {
            val prev = _uiState.value.folderPreviews
            for (src in allSources) {
                prev[src.uriString]?.let { put(src.uriString, it) }
            }
        }
        _uiState.update {
            it.copy(
                savedSources = saved,
                appSources = appDirs,
                storageAccounts = accounts,
                progressMap = progressMap,
                continueWatching = continueList,
                folderPreviews = keptPreviews,
                settings = settings,
                cacheSizeBytes = cacheBytes,
                hasAppStorageVideos = hasAppVideos,
            )
        }
        loadFolderPreviews(allSources)
    }

    private fun loadFolderPreviews(sources: List<SavedSource>) {
        folderPreviewJob?.cancel()
        folderPreviewJob = viewModelScope.launch {
            for (src in sources) {
                val preview = repository.scanFolderPreview(src)
                _uiState.update { state ->
                    state.copy(folderPreviews = state.folderPreviews + (src.uriString to preview))
                }
            }
        }
    }

    fun addSafFolder(uri: Uri, autoAddSubfolders: Boolean = false) {
        viewModelScope.launch {
            val source = repository.addSafSource(uri, addToHome = !autoAddSubfolders)
            val result = if (autoAddSubfolders) {
                repository.pinDirectSubfolders(source.uriString, isSafTree = true)
            } else null
            if (autoAddSubfolders && result != null && result.totalSubfolders == 0) {
                repository.addPinnedFolderSource(source.uriString, source.displayName, isSafTree = true)
            }
            refreshHome()
            showToast(
                when {
                    result != null && result.addedCount > 0 -> "已添加 ${result.addedCount} 个子文件夹"
                    result != null && result.totalSubfolders > 0 -> "所有子文件夹已在首页（共 ${result.totalSubfolders} 个）"
                    result != null -> "未发现子文件夹，已仅添加：${source.displayName}"
                    else -> "已添加文件夹：${source.displayName}"
                }
            )
            if (!autoAddSubfolders || (result != null && result.totalSubfolders == 0)) {
                openRootSource(source)
            }
        }
    }

    suspend fun testWebDavConnection(config: WebDavConfig): Result<Int> =
        WebDavClient.testConnection(config.url, config.username, config.password)

    suspend fun testStorageAccount(account: StorageAccount): Result<Pair<StorageProtocol, Int>> =
        repository.testStorageAccount(account)

    fun saveStorageAccount(
        account: StorageAccount,
        openAfterSave: Boolean = false,
        autoAddSubfolders: Boolean = false,
    ) {
        val isUpdate = _uiState.value.storageAccounts.any { it.id == account.id }
        val skipParent = !isUpdate && autoAddSubfolders
        val source = repository.saveStorageAccount(account, addToHome = !skipParent)
        if (skipParent) {
            viewModelScope.launch {
                val result = repository.pinDirectSubfolders(
                    parentUriString = source.uriString,
                    isSafTree = false,
                    accountId = source.accountId,
                )
                if (result.totalSubfolders == 0) {
                    repository.addPinnedFolderSource(
                        uriString = source.uriString,
                        displayName = source.displayName,
                        isSafTree = false,
                        accountId = source.accountId,
                    )
                }
                refreshHome()
                showToast(
                    when {
                        result.addedCount > 0 -> "已添加 ${result.addedCount} 个子文件夹"
                        result.totalSubfolders > 0 -> "所有子文件夹已在首页（共 ${result.totalSubfolders} 个）"
                        else -> "未发现子文件夹，已仅添加：${source.displayName}"
                    }
                )
                if (openAfterSave && result.totalSubfolders == 0) openRootSource(source)
            }
        } else {
            refreshHome()
            showToast(if (isUpdate) "已保存账号修改：${source.displayName}" else "已添加存储空间：${source.displayName}")
            if (openAfterSave) openRootSource(source)
        }
    }

    fun deleteStorageAccount(account: StorageAccount) {
        repository.deleteStorageAccount(account.id)
        val state = _uiState.value
        val firstCrumb = state.breadcrumbs.firstOrNull()?.uriString
        val resetToRoot = firstCrumb != null &&
            (firstCrumb == account.rootUriString ||
                firstCrumb.startsWith("alist://${account.id}") ||
                firstCrumb.startsWith("quark://${account.id}") ||
                firstCrumb.startsWith("cloud189://${account.id}"))
        refreshHome()
        if (resetToRoot) {
            _uiState.update {
                it.copy(
                    breadcrumbs = emptyList(),
                    currentEntries = emptyList(),
                    folderError = null,
                    searchQuery = "",
                    isSearchActive = false,
                    contextDialogTarget = null,
                )
            }
        } else {
            _uiState.update { it.copy(contextDialogTarget = null) }
        }
        showToast("已删除存储空间：${account.name}")
    }

    fun openStorageAccount(account: StorageAccount) {
        val source = _uiState.value.savedSources.firstOrNull { it.accountId == account.id }
            ?: SavedSource(
                uriString = account.rootUriString,
                displayName = account.name,
                isSafTree = false,
                addedAt = account.addedAt,
                accountId = account.id,
            )
        openRootSource(source)
    }

    fun addWebDavFolder(config: WebDavConfig, autoAddSubfolders: Boolean = false) {
        viewModelScope.launch {
            val source = repository.addWebDavSource(config, addToHome = !autoAddSubfolders)
            val result = if (autoAddSubfolders) {
                repository.pinDirectSubfolders(
                    parentUriString = source.uriString,
                    isSafTree = false,
                    accountId = source.accountId,
                )
            } else null
            if (autoAddSubfolders && result != null && result.totalSubfolders == 0) {
                repository.addPinnedFolderSource(
                    uriString = source.uriString,
                    displayName = source.displayName,
                    isSafTree = false,
                    accountId = source.accountId,
                )
            }
            refreshHome()
            showToast(
                when {
                    result != null && result.addedCount > 0 -> "已挂载 ${result.addedCount} 个子文件夹"
                    result != null && result.totalSubfolders > 0 -> "所有子文件夹已在首页（共 ${result.totalSubfolders} 个）"
                    result != null -> "未发现子文件夹，已仅挂载：${source.displayName}"
                    else -> "已挂载 WebDAV：${source.displayName}"
                }
            )
            if (!autoAddSubfolders || (result != null && result.totalSubfolders == 0)) {
                openRootSource(source)
            }
        }
    }

    fun pinFolderSource(
        uriString: String,
        displayName: String,
        isSafTree: Boolean,
        autoAddSubfolders: Boolean = false,
    ) {
        viewModelScope.launch {
            if (autoAddSubfolders) {
                val result = repository.pinDirectSubfolders(
                    parentUriString = uriString,
                    isSafTree = isSafTree,
                )
                if (result.totalSubfolders == 0) {
                    repository.addPinnedFolderSource(uriString, displayName, isSafTree)
                }
                refreshHome()
                showToast(
                    when {
                        result.addedCount > 0 -> "已固定 ${result.addedCount} 个子文件夹"
                        result.totalSubfolders > 0 -> "所有子文件夹已在首页（共 ${result.totalSubfolders} 个）"
                        else -> "未发现子文件夹，已仅固定：$displayName"
                    }
                )
            } else {
                val source = repository.addPinnedFolderSource(uriString, displayName, isSafTree)
                refreshHome()
                showToast("已固定到首页：${source.displayName}")
            }
        }
    }

    fun removeSafFolder(uriString: String) {
        val wasWebDav = _uiState.value.savedSources.firstOrNull { it.uriString == uriString }?.isWebDav == true
        repository.removeSafSource(uriString)
        val state = _uiState.value
        val resetToRoot = state.breadcrumbs.firstOrNull()?.uriString == uriString
        refreshHome()
        if (resetToRoot) {
            _uiState.update {
                it.copy(
                    breadcrumbs = emptyList(),
                    currentEntries = emptyList(),
                    searchQuery = "",
                    isSearchActive = false,
                    contextDialogTarget = null,
                )
            }
        } else {
            _uiState.update { it.copy(contextDialogTarget = null) }
        }
        showToast(if (wasWebDav) "已移除 WebDAV 挂载" else "已移除文件夹")
    }

    fun openRootSource(source: SavedSource) {
        val crumb = BreadcrumbItem(label = source.displayName, uriString = source.uriString)
        _uiState.update {
            it.copy(
                breadcrumbs = listOf(crumb),
                lastFocusedKey = source.uriString,
                searchQuery = "",
                isSearchActive = false,
                contextDialogTarget = null,
            )
        }
        loadCurrentFolder(source.uriString)
    }

    fun openDirectory(entry: MediaEntry) {
        val newCrumbs = _uiState.value.breadcrumbs + BreadcrumbItem(entry.name, entry.uriString)
        _uiState.update {
            it.copy(
                breadcrumbs = newCrumbs,
                lastFocusedKey = null,
                searchQuery = "",
                isSearchActive = false,
            )
        }
        loadCurrentFolder(entry.uriString)
    }

    fun navigateToBreadcrumb(index: Int) {
        if (index < 0) {
            goHome()
            return
        }
        val crumbs = _uiState.value.breadcrumbs
        if (index >= crumbs.size) return
        val target = crumbs.take(index + 1)
        _uiState.update { it.copy(breadcrumbs = target, searchQuery = "", isSearchActive = false) }
        target.last().uriString?.let(::loadCurrentFolder)
    }

    fun navigateUp(): Boolean {
        val crumbs = _uiState.value.breadcrumbs
        if (crumbs.isEmpty()) return false
        val returningKey = crumbs.last().uriString
        if (crumbs.size == 1) {
            goHome(restoreFocusKey = returningKey)
        } else {
            val parent = crumbs.dropLast(1)
            _uiState.update {
                it.copy(
                    breadcrumbs = parent,
                    lastFocusedKey = returningKey,
                    searchQuery = "",
                    isSearchActive = false,
                )
            }
            parent.last().uriString?.let(::loadCurrentFolder)
        }
        return true
    }

    fun goHome(restoreFocusKey: String? = null) {
        refreshHome()
        _uiState.update {
            it.copy(
                breadcrumbs = emptyList(),
                currentEntries = emptyList(),
                lastFocusedKey = restoreFocusKey ?: it.lastFocusedKey,
                searchQuery = "",
                isSearchActive = false,
            )
        }
    }

    private fun loadCurrentFolder(uriString: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, folderError = null) }
            val sort = _uiState.value.settings.sortMode
            val entries = repository.listDirectory(uriString, sort)
            val err = if (entries.isEmpty()) repository.getLastDirectoryError(uriString) else null
            _uiState.update {
                it.copy(
                    currentEntries = entries,
                    folderError = err,
                    progressMap = repository.loadAllProgressMap(),
                    isLoading = false,
                )
            }
            val videos = entries.filter { !it.isDirectory }
            thumbEngine.prefetchEpisodes(videos, 0, _uiState.value.settings.thumbMode)
        }
    }

    fun playEntry(entry: MediaEntry, initialSeekMs: Long? = null) {
        val videos = _uiState.value.currentEntries.filter { !it.isDirectory }
        val playlist = if (videos.any { it.key == entry.key }) videos else listOf(entry)
        val index = playlist.indexOfFirst { it.key == entry.key }.coerceAtLeast(0)
        _uiState.update {
            it.copy(
                lastFocusedKey = entry.key,
                keyframePreviewEntry = null,
                contextDialogTarget = null,
                activePlayerSession = PlayerSession(
                    playlist = playlist,
                    startIndex = index,
                    initialSeekMs = initialSeekMs,
                    parentUriString = it.currentDirUri,
                ),
            )
        }
    }

    fun playSingleUri(uri: Uri) {
        val entry = repository.resolveSingleVideo(uri)
        _uiState.update {
            it.copy(
                keyframePreviewEntry = null,
                contextDialogTarget = null,
                activePlayerSession = PlayerSession(
                    playlist = listOf(entry),
                    startIndex = 0,
                ),
            )
        }
    }

    fun playFromContinueWatching(progress: PlaybackProgress) {
        viewModelScope.launch {
            val parent = progress.parentUriString
            if (parent != null) {
                val list = repository.listDirectory(parent, _uiState.value.settings.sortMode)
                    .filter { !it.isDirectory }
                val idx = list.indexOfFirst { it.key == progress.key }
                if (idx >= 0) {
                    _uiState.update {
                        it.copy(
                            lastFocusedKey = progress.key,
                            activePlayerSession = PlayerSession(
                                playlist = list,
                                startIndex = idx,
                                initialSeekMs = progress.positionMs,
                                parentUriString = parent,
                            ),
                        )
                    }
                    return@launch
                }
            }
            val single = MediaEntry(
                key = progress.key,
                name = progress.title,
                uriString = progress.uriString,
                isDirectory = false,
                sizeBytes = progress.sizeBytes,
                lastModified = progress.lastModified,
                extension = extensionOf(progress.title).uppercase().ifEmpty { "VIDEO" },
                remoteThumbUrl = progress.remoteThumbUrl,
            )
            _uiState.update {
                it.copy(
                    lastFocusedKey = progress.key,
                    activePlayerSession = PlayerSession(
                        playlist = listOf(single),
                        startIndex = 0,
                        initialSeekMs = progress.positionMs,
                    ),
                )
            }
        }
    }

    fun removeContinueWatching(key: String) {
        repository.removeProgress(key)
        refreshHome()
        _uiState.update { it.copy(contextDialogTarget = null) }
        showToast("已清除观看进度")
    }

    fun closePlayer() {
        _uiState.update { it.copy(activePlayerSession = null) }
        refreshHome()
        _uiState.value.currentDirUri?.let(::loadCurrentFolder)
    }

    fun onProgressSaved(progress: PlaybackProgress) {
        repository.saveProgress(progress)
        _uiState.update { state ->
            val newMap = state.progressMap.toMutableMap().apply { put(progress.key, progress) }
            state.copy(
                lastFocusedKey = progress.key,
                progressMap = newMap,
                continueWatching = repository.loadContinueWatching(state.settings.continueWatchingPerFolderOnly),
            )
        }
    }

    fun updateSearchActive(active: Boolean) {
        _uiState.update {
            it.copy(
                isSearchActive = active,
                searchQuery = if (!active) "" else it.searchQuery,
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleViewMode() {
        val next = if (_uiState.value.settings.viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID
        updateSettings { it.copy(viewMode = next) }
        showToast("已切换为${next.label}视图")
    }

    fun setShowSortDialog(show: Boolean) {
        _uiState.update { it.copy(showSortDialog = show) }
    }

    fun setSortMode(mode: SortMode) {
        updateSettings { it.copy(sortMode = mode) }
        val sorted = repository.sortEntries(_uiState.value.currentEntries, mode)
        _uiState.update { it.copy(currentEntries = sorted, showSortDialog = false) }
        showToast("排序方式：${mode.label}")
    }

    fun updateSettings(transform: (PlayerSettings) -> PlayerSettings) {
        val updated = transform(_uiState.value.settings)
        repository.saveSettings(updated)
        val policyChanged = updated.remoteThumbPolicy != _uiState.value.settings.remoteThumbPolicy
        thumbEngine.remoteThumbPolicy = updated.remoteThumbPolicy
        if (policyChanged) thumbEngine.clearFailureCache()
        _uiState.update { state ->
            val modeChanged = updated.continueWatchingPerFolderOnly != state.settings.continueWatchingPerFolderOnly
            state.copy(
                settings = updated,
                continueWatching = if (modeChanged) {
                    repository.loadContinueWatching(updated.continueWatchingPerFolderOnly)
                } else {
                    state.continueWatching
                },
                thumbRefreshVersion = if (policyChanged) state.thumbRefreshVersion + 1 else state.thumbRefreshVersion,
            )
        }
    }

    fun setShowSettings(show: Boolean) {
        _uiState.update {
            it.copy(
                showSettings = show,
                cacheSizeBytes = if (show) thumbEngine.getDiskCacheSizeBytes() else it.cacheSizeBytes,
            )
        }
    }

    fun openContextMenu(target: ContextDialogTarget) {
        _uiState.update { it.copy(contextDialogTarget = target) }
    }

    fun dismissContextMenu() {
        _uiState.update { it.copy(contextDialogTarget = null) }
    }

    fun clearThumbnailCache() {
        thumbEngine.clearAllCache()
        _uiState.update {
            it.copy(
                cacheSizeBytes = 0L,
                thumbRefreshVersion = it.thumbRefreshVersion + 1,
                snapshotVersions = emptyMap(),
                folderCoverRefreshVersions = emptyMap(),
            )
        }
        showToast("缩略图缓存已清理")
    }

    fun refreshThumbnails() {
        thumbEngine.clearFailureCache()
        val atRoot = _uiState.value.isAtRoot
        _uiState.update {
            it.copy(
                thumbRefreshVersion = it.thumbRefreshVersion + 1,
                contextDialogTarget = null,
            )
        }
        if (atRoot) {
            refreshAllFolderCovers(showProgressToast = false)
        }
        showToast("正在刷新缩略图与封面")
    }

    fun refreshAllFolderCovers(showProgressToast: Boolean = true) {
        val sources = _uiState.value.savedSources + _uiState.value.appSources
        if (sources.isEmpty()) return
        thumbEngine.clearFailureCache()
        _uiState.update { it.copy(contextDialogTarget = null) }
        if (showProgressToast) {
            showToast("正在刷新本地片库封面…")
        }
        folderPreviewJob?.cancel()
        folderCoverRefreshJob?.cancel()
        folderCoverRefreshJob = viewModelScope.launch {
            val mode = _uiState.value.settings.thumbMode
            for (src in sources) {
                val preview = repository.scanFolderPreview(src)
                val cover = preview.coverVideo
                if (cover != null) {
                    thumbEngine.loadThumb(
                        entry = cover,
                        thumbMode = mode,
                        forceRefresh = true,
                    )
                }
                _uiState.update { state ->
                    val nextVer = (state.folderCoverRefreshVersions[src.uriString] ?: 0) + 1
                    state.copy(
                        folderPreviews = state.folderPreviews + (src.uriString to preview),
                        folderCoverRefreshVersions = state.folderCoverRefreshVersions + (src.uriString to nextVer),
                        cacheSizeBytes = thumbEngine.getDiskCacheSizeBytes(),
                    )
                }
            }
            if (showProgressToast) {
                showToast("本地片库封面已刷新")
            }
        }
    }

    fun refreshFolderCover(source: SavedSource) {
        _uiState.update { it.copy(contextDialogTarget = null) }
        showToast("正在刷新「${source.displayName}」封面…")
        viewModelScope.launch {
            val preview = repository.scanFolderPreview(source)
            val cover = preview.coverVideo
            val loaded = if (cover != null) {
                thumbEngine.loadThumb(
                    entry = cover,
                    thumbMode = _uiState.value.settings.thumbMode,
                    forceRefresh = true,
                )
            } else null
            _uiState.update { state ->
                val nextVer = (state.folderCoverRefreshVersions[source.uriString] ?: 0) + 1
                state.copy(
                    folderPreviews = state.folderPreviews + (source.uriString to preview),
                    folderCoverRefreshVersions = state.folderCoverRefreshVersions + (source.uriString to nextVer),
                    cacheSizeBytes = thumbEngine.getDiskCacheSizeBytes(),
                )
            }
            when {
                cover == null -> showToast("未在「${source.displayName}」中找到可用视频封面")
                loaded?.bitmap != null -> showToast("已刷新「${source.displayName}」封面")
                else -> showToast("刷新封面失败：${source.displayName}")
            }
        }
    }

    fun refreshSingleThumb(entry: MediaEntry) {
        _uiState.update { it.copy(contextDialogTarget = null) }
        showToast("正在重新提取该视频缩略图")
        viewModelScope.launch {
            val loaded = thumbEngine.loadThumb(
                entry = entry,
                thumbMode = _uiState.value.settings.thumbMode,
                forceRefresh = true,
            )
            onThumbSnapshotSaved(entry.key)
            if (loaded.bitmap == null) {
                showToast("提取缩略图失败：${entry.name}")
            }
        }
    }

    fun onThumbSnapshotSaved(entryKey: String) {
        _uiState.update { state ->
            val next = (state.snapshotVersions[entryKey] ?: 0) + 1
            state.copy(
                snapshotVersions = state.snapshotVersions + (entryKey to next),
                cacheSizeBytes = thumbEngine.getDiskCacheSizeBytes(),
            )
        }
    }

    fun openKeyframePreview(entry: MediaEntry) {
        _uiState.update { it.copy(keyframePreviewEntry = entry, contextDialogTarget = null) }
    }

    fun dismissKeyframePreview() {
        _uiState.update { it.copy(keyframePreviewEntry = null) }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(statusToast = message) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(statusToast = null) }
    }

    suspend fun loadSubtitleBytes(sub: SubtitleEntry): ByteArray? = repository.readSubtitleBytes(sub)

    fun buildBackupFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        return "localtv-backup-$stamp.json"
    }

    fun exportSettingsToUri(uri: Uri, includeCredentials: Boolean) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = repository.exportBackupJson(includeCredentials)
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: error("无法写入目标文件")
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
            }
            result.onSuccess {
                val hint = if (includeCredentials) "（已含全部账号密码、夸克与天翼登录信息）"
                else "（已含夸克与天翼登录信息）"
                showToast("设置已导出$hint")
            }.onFailure { err ->
                showToast("导出设置失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun exportSettingsToAppStorage(includeCredentials: Boolean) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "backups")
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, buildBackupFileName())
                    file.writeText(repository.exportBackupJson(includeCredentials), Charsets.UTF_8)
                    file.absolutePath
                }
            }
            result.onSuccess { path ->
                showToast("系统无文件选择器，已导出至：$path")
            }.onFailure { err ->
                showToast("导出设置失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun importSettingsFromUri(uri: Uri) {
        viewModelScope.launch {
            val maxBytes = 5 * 1024 * 1024
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: error("无法读取备份文件")
                    val bytes = stream.use { input ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) error("备份文件过大（超过 5 MB）")
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    }
                    repository.importBackupJson(bytes.toString(Charsets.UTF_8)).getOrThrow()
                }
            }
            result.onSuccess { info ->
                val newSettings = repository.loadSettings()
                thumbEngine.remoteThumbPolicy = newSettings.remoteThumbPolicy
                thumbEngine.clearFailureCache()
                _uiState.update { state ->
                    state.copy(
                        settings = newSettings,
                        thumbRefreshVersion = state.thumbRefreshVersion + 1,
                    )
                }
                refreshHome()
                showToast(
                    "已导入设置：${info.accountsImported} 个账号、${info.sourcesImported} 个新片源、${info.progressImported} 条进度"
                )
            }.onFailure { err ->
                showToast("导入设置失败：${err.message ?: "文件格式错误"}")
            }
        }
    }

    fun buildCloudLoginsFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        return "localtv-cloud-logins-$stamp.json"
    }

    fun countQrLoggedInCloudAccounts(): Int = repository.countQrLoggedInCloudAccounts()

    fun exportCloudLoginsToUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = repository.exportCloudLoginsJson()
                    val count = repository.countQrLoggedInCloudAccounts()
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: error("无法写入目标文件")
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    count
                }
            }
            result.onSuccess { count ->
                showToast("已导出 $count 个已登录网盘（切设备导入免扫码）")
            }.onFailure { err ->
                showToast("导出网盘登录失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun exportCloudLoginsToAppStorage() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "backups")
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, buildCloudLoginsFileName())
                    file.writeText(repository.exportCloudLoginsJson(), Charsets.UTF_8)
                    file.absolutePath
                }
            }
            result.onSuccess { path ->
                showToast("系统无文件选择器，已导出至：$path")
            }.onFailure { err ->
                showToast("导出网盘登录失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun importCloudLoginsFromUri(uri: Uri) {
        viewModelScope.launch {
            val maxBytes = 5 * 1024 * 1024
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: error("无法读取备份文件")
                    val bytes = stream.use { input ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) error("备份文件过大（超过 5 MB）")
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    }
                    repository.previewCloudLoginsImport(bytes.toString(Charsets.UTF_8)).getOrThrow()
                }
            }
            result.onSuccess { preview ->
                when {
                    preview.conflicts.isNotEmpty() -> {
                        _uiState.update { it.copy(pendingCloudLoginsImport = preview) }
                    }
                    preview.newAccounts.isEmpty() -> {
                        showToast("文件中未找到可导入的夸克或天翼网盘登录信息")
                    }
                    else -> {
                        executeCloudLoginsImport(preview.rawJson, overwriteExisting = false)
                    }
                }
            }.onFailure { err ->
                showToast("导入网盘登录失败：${err.message ?: "文件格式错误"}")
            }
        }
    }

    fun confirmPendingCloudLoginsImport(overwriteExisting: Boolean) {
        val pending = _uiState.value.pendingCloudLoginsImport ?: return
        _uiState.update { it.copy(pendingCloudLoginsImport = null) }
        executeCloudLoginsImport(pending.rawJson, overwriteExisting = overwriteExisting)
    }

    fun dismissPendingCloudLoginsImport() {
        _uiState.update { it.copy(pendingCloudLoginsImport = null) }
    }

    private fun executeCloudLoginsImport(rawJson: String, overwriteExisting: Boolean) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.importCloudLoginsJson(rawJson, overwriteExisting = overwriteExisting)
            }
            result.onSuccess { info ->
                refreshHome()
                val msg = buildString {
                    when {
                        info.accountsAdded > 0 && info.accountsOverwritten > 0 ->
                            append("已导入 ${info.accountsAdded} 个新网盘，并覆盖 ${info.accountsOverwritten} 个重复账号")
                        info.accountsAdded > 0 && info.accountsSkipped > 0 ->
                            append("已追加导入 ${info.accountsAdded} 个新网盘（跳过 ${info.accountsSkipped} 个已存在）")
                        info.accountsOverwritten > 0 ->
                            append("已覆盖更新 ${info.accountsOverwritten} 个重复网盘登录信息")
                        info.accountsAdded > 0 ->
                            append("已追加导入 ${info.accountsAdded} 个网盘、${info.sourcesAdded} 个目录")
                        info.accountsSkipped > 0 ->
                            append("已保留现有配置：跳过 ${info.accountsSkipped} 个重复账号")
                        else ->
                            append("文件中未找到可导入的夸克或天翼网盘登录信息")
                    }
                }
                showToast(msg)
            }.onFailure { err ->
                showToast("导入网盘登录失败：${err.message ?: "文件格式错误"}")
            }
        }
    }
}
