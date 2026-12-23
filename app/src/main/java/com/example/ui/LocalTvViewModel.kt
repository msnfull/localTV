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
import com.example.core.SubtitleEntry
import com.example.core.ThumbnailEngine
import com.example.core.ViewMode
import com.example.core.extensionOf
import com.example.core.isUriUnderSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ContextDialogTarget {
    data class VideoItem(val entry: MediaEntry) : ContextDialogTarget
    data class FolderSource(val source: SavedSource) : ContextDialogTarget
}

data class BrowserUiState(
    val savedSources: List<SavedSource> = emptyList(),
    val appSources: List<SavedSource> = emptyList(),
    val breadcrumbs: List<BreadcrumbItem> = emptyList(),
    val currentEntries: List<MediaEntry> = emptyList(),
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
    val activePlayerSession: PlayerSession? = null,
    val keyframePreviewEntry: MediaEntry? = null,
    val contextDialogTarget: ContextDialogTarget? = null,
    val showSortDialog: Boolean = false,
    val showSettings: Boolean = false,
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

    init {
        refreshHome()
    }

    fun refreshHome() {
        val saved = repository.loadSavedSources()
        val appDirs = repository.appVideoDirectories()
        val progressMap = repository.loadAllProgressMap()
        val settings = repository.loadSettings()
        val continueList = repository.loadContinueWatching(settings.continueWatchingPerFolderOnly)
        val hasAppVideos = repository.hasVideosInAppStorage()
        val cacheBytes = thumbEngine.getDiskCacheSizeBytes()
        val allSources = saved + appDirs
        val instantPreviews = buildMap<String, LocalStorageRepository.FolderPreview> {
            val prev = _uiState.value.folderPreviews
            for (src in allSources) {
                val existing = prev[src.uriString]
                val latestProg = progressMap.values
                    .filter { isUriUnderSource(it.parentUriString ?: it.uriString, src) }
                    .maxByOrNull { it.lastPlayedAt }
                if (existing != null) {
                    val cover = latestProg?.let { p ->
                        MediaEntry(
                            key = p.key,
                            name = p.title,
                            uriString = p.uriString,
                            isDirectory = false,
                            sizeBytes = p.sizeBytes,
                            lastModified = p.lastModified,
                            extension = extensionOf(p.title).uppercase(),
                        )
                    } ?: existing.coverVideo
                    put(src.uriString, existing.copy(coverVideo = cover))
                } else if (latestProg != null) {
                    put(
                        src.uriString,
                        LocalStorageRepository.FolderPreview(
                            coverVideo = MediaEntry(
                                key = latestProg.key,
                                name = latestProg.title,
                                uriString = latestProg.uriString,
                                isDirectory = false,
                                sizeBytes = latestProg.sizeBytes,
                                lastModified = latestProg.lastModified,
                                extension = extensionOf(latestProg.title).uppercase(),
                            ),
                            summary = "",
                        )
                    )
                }
            }
        }
        _uiState.update {
            it.copy(
                savedSources = saved,
                appSources = appDirs,
                progressMap = progressMap,
                continueWatching = continueList,
                folderPreviews = instantPreviews,
                settings = settings,
                cacheSizeBytes = cacheBytes,
                hasAppStorageVideos = hasAppVideos,
            )
        }
        loadFolderPreviews(allSources, progressMap)
    }

    private fun loadFolderPreviews(
        sources: List<SavedSource>,
        progressMap: Map<String, PlaybackProgress>,
    ) {
        folderPreviewJob?.cancel()
        folderPreviewJob = viewModelScope.launch {
            for (src in sources) {
                val latestProg = progressMap.values
                    .filter { isUriUnderSource(it.parentUriString ?: it.uriString, src) }
                    .maxByOrNull { it.lastPlayedAt }
                val preview = repository.scanFolderPreview(src, latestProg)
                _uiState.update { state ->
                    state.copy(folderPreviews = state.folderPreviews + (src.uriString to preview))
                }
            }
        }
    }

    fun addSafFolder(uri: Uri) {
        viewModelScope.launch {
            val source = repository.addSafSource(uri)
            refreshHome()
            showToast("已添加文件夹：${source.displayName}")
            openRootSource(source)
        }
    }

    fun removeSafFolder(uriString: String) {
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
        showToast("已移除文件夹授权")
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
            _uiState.update { it.copy(isLoading = true) }
            val sort = _uiState.value.settings.sortMode
            val entries = repository.listDirectory(uriString, sort)
            _uiState.update {
                it.copy(
                    currentEntries = entries,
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
        _uiState.update { state ->
            val modeChanged = updated.continueWatchingPerFolderOnly != state.settings.continueWatchingPerFolderOnly
            state.copy(
                settings = updated,
                continueWatching = if (modeChanged) {
                    repository.loadContinueWatching(updated.continueWatchingPerFolderOnly)
                } else {
                    state.continueWatching
                },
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
            )
        }
        showToast("缩略图缓存已清理")
    }

    fun refreshThumbnails() {
        _uiState.update {
            it.copy(
                thumbRefreshVersion = it.thumbRefreshVersion + 1,
                contextDialogTarget = null,
            )
        }
        showToast("正在重新提取高清缩略图")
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
}
