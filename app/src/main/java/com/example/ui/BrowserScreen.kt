package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.MediaEntry
import com.example.core.PlaybackProgress
import com.example.core.PlayerSettings
import com.example.core.SavedSource
import com.example.core.SortMode
import com.example.core.ThumbnailEngine
import com.example.core.ViewMode
import com.example.core.extensionOf
import com.example.core.formatTime
import com.example.ui.components.FolderGridCard
import com.example.ui.components.KeyframeStripDialog
import com.example.ui.components.LocalIcons
import com.example.ui.components.SettingsDialog
import com.example.ui.components.ThumbBadge
import com.example.ui.components.TvActionDialog
import com.example.ui.components.TvDialogAction
import com.example.ui.components.VideoGridCard
import com.example.ui.components.VideoListRow
import com.example.ui.components.rememberVideoThumbnail
import com.example.ui.components.tvFocusable
import com.example.ui.components.videoMenuActions
import com.example.ui.theme.CinemaBackground
import com.example.ui.theme.WatchedGreen

/**
 * 纯 Android TV 遥控器优化浏览器：
 * - 10-foot 安全边距（防止老式电视过扫描裁切）
 * - 默认 4 列宽屏缩略图网格，聚焦卡片自动高亮放大
 * - 返回上一级或退出播放器时精准恢复原卡片 D-Pad 焦点
 * - 菜单键 / 长按确认键弹出快捷操作窗（4帧预览 / 刷新缩略图 / 管理目录）
 */
@Composable
fun BrowserScreen(
    state: BrowserUiState,
    thumbEngine: ThumbnailEngine,
    onAddFolder: () -> Unit,
    onPickVideo: () -> Unit,
    onOpenSource: (SavedSource) -> Unit,
    onRemoveSource: (String) -> Unit,
    onOpenDirectory: (MediaEntry) -> Unit,
    onPlayEntry: (MediaEntry, Long?) -> Unit,
    onPlayContinue: (PlaybackProgress) -> Unit,
    onRemoveContinue: (String) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onNavigateUp: () -> Boolean,
    onSearchActiveChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleViewMode: () -> Unit,
    onSetShowSortDialog: (Boolean) -> Unit,
    onSelectSortMode: (SortMode) -> Unit,
    onRefreshThumbs: () -> Unit,
    onOpenContextMenu: (ContextDialogTarget) -> Unit,
    onDismissContextMenu: () -> Unit,
    onOpenKeyframePreview: (MediaEntry) -> Unit,
    onDismissKeyframePreview: () -> Unit,
    onSetShowSettings: (Boolean) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onClearCache: () -> Unit,
    onConsumeToast: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusToast) {
        state.statusToast?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            onConsumeToast()
        }
    }

    BackHandler(enabled = !state.isAtRoot || state.isSearchActive) {
        if (state.isSearchActive) onSearchActiveChange(false)
        else onNavigateUp()
    }

    Scaffold(
        containerColor = CinemaBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF141A24), CinemaBackground))
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!state.isAtRoot) {
                        TvHeaderChip(
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            label = "返回",
                            onClick = { onNavigateUp() },
                            modifier = Modifier.testTag("nav_back_button"),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (state.isAtRoot) stringResource(R.string.app_name)
                            else state.breadcrumbs.joinToString(" / ") { it.label },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.isAtRoot) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = state.settings.thumbMode.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Icon(
                                imageVector = LocalIcons.Shield,
                                contentDescription = null,
                                tint = WatchedGreen,
                                modifier = Modifier.size(12.dp),
                            )
                        } else {
                            Text(
                                text = "${state.folderCount} 目录 · ${state.videoCount} 视频",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }

                    if (state.isAtRoot) {
                        TvHeaderChip(
                            icon = LocalIcons.CreateNewFolder,
                            label = "添加文件夹",
                            primary = true,
                            onClick = onAddFolder,
                            modifier = Modifier.testTag("add_folder_button"),
                        )
                        TvHeaderChip(
                            icon = LocalIcons.VideoLibrary,
                            label = "选视频",
                            onClick = onPickVideo,
                            modifier = Modifier.testTag("pick_video_button"),
                        )
                    } else {
                        TvHeaderChip(
                            icon = Icons.Outlined.Search,
                            label = "筛选",
                            onClick = { onSearchActiveChange(!state.isSearchActive) },
                            modifier = Modifier.testTag("search_toggle_button"),
                        )
                        TvHeaderChip(
                            icon = if (state.settings.viewMode == ViewMode.GRID) LocalIcons.ViewList
                            else LocalIcons.GridView,
                            label = if (state.settings.viewMode == ViewMode.GRID) "列表" else "网格",
                            onClick = onToggleViewMode,
                            modifier = Modifier.testTag("view_mode_button"),
                        )
                        TvHeaderChip(
                            icon = LocalIcons.Sort,
                            label = state.settings.sortMode.label,
                            onClick = { onSetShowSortDialog(true) },
                            modifier = Modifier.testTag("sort_mode_button"),
                        )
                    }

                    TvHeaderChip(
                        icon = Icons.Outlined.Refresh,
                        label = "刷新",
                        onClick = onRefreshThumbs,
                        modifier = Modifier.testTag("refresh_thumbs_button"),
                    )
                    TvHeaderChip(
                        icon = Icons.Outlined.Settings,
                        label = "设置",
                        onClick = { onSetShowSettings(true) },
                        modifier = Modifier.testTag("settings_button"),
                    )
                }

                AnimatedVisibility(visible = state.isSearchActive && !state.isAtRoot) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.action_search_hint)) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .testTag("search_input"),
                    )
                }
            }
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val gridColumns = when {
                maxWidth >= 840.dp -> 4
                maxWidth >= 560.dp -> 3
                else -> 2
            }

            if (state.isAtRoot) {
                HomeContent(
                    state = state,
                    gridColumns = gridColumns,
                    thumbEngine = thumbEngine,
                    onAddFolder = onAddFolder,
                    onOpenSource = onOpenSource,
                    onMenuSource = { src -> onOpenContextMenu(ContextDialogTarget.FolderSource(src)) },
                    onPlayContinue = onPlayContinue,
                    onRemoveContinue = onRemoveContinue,
                )
            } else {
                FolderContent(
                    state = state,
                    gridColumns = gridColumns,
                    thumbEngine = thumbEngine,
                    onOpenDirectory = onOpenDirectory,
                    onPlayEntry = onPlayEntry,
                    onMenuVideo = { entry -> onOpenContextMenu(ContextDialogTarget.VideoItem(entry)) },
                )
            }
        }
    }

    // TV 菜单键：排序弹窗
    if (state.showSortDialog) {
        TvActionDialog(
            title = "选择排序方式",
            subtitle = "按方向键选择，确认键应用",
            actions = SortMode.entries.map { mode ->
                TvDialogAction(
                    label = if (state.settings.sortMode == mode) "✓ ${mode.label}" else mode.label,
                    icon = LocalIcons.Sort,
                    onClick = { onSelectSortMode(mode) },
                )
            },
            onDismiss = { onSetShowSortDialog(false) },
        )
    }

    // TV 菜单键 / 长按确认键：视频或文件夹上下文菜单
    when (val target = state.contextDialogTarget) {
        is ContextDialogTarget.VideoItem -> {
            val entry = target.entry
            val hasProg = (state.progressMap[entry.key]?.positionMs ?: 0L) > 0L
            TvActionDialog(
                title = entry.name,
                subtitle = "遥控器快捷菜单",
                actions = videoMenuActions(
                    hasProgress = hasProg,
                    onPlay = { onPlayEntry(entry, null) },
                    onKeyframe = { onOpenKeyframePreview(entry) },
                    onRefreshThumbs = onRefreshThumbs,
                    onClearProgress = { onRemoveContinue(entry.key) },
                ),
                onDismiss = onDismissContextMenu,
            )
        }
        is ContextDialogTarget.FolderSource -> {
            val src = target.source
            TvActionDialog(
                title = src.displayName,
                subtitle = "文件夹管理",
                actions = buildList {
                    add(
                        TvDialogAction("打开文件夹", LocalIcons.FolderOpen) {
                            onOpenSource(src)
                        }
                    )
                    add(
                        TvDialogAction("刷新缩略图", Icons.Outlined.Refresh) {
                            onRefreshThumbs()
                        }
                    )
                    if (src.isSafTree) {
                        add(
                            TvDialogAction("移除此授权文件夹", Icons.Outlined.Delete, isDestructive = true) {
                                onRemoveSource(src.uriString)
                            }
                        )
                    }
                },
                onDismiss = onDismissContextMenu,
            )
        }
        null -> Unit
    }

    // 4帧关键画面预览弹窗
    state.keyframePreviewEntry?.let { entry ->
        val durationHint = state.progressMap[entry.key]?.durationMs
            ?: thumbEngine.peekMemory(entry)?.meta?.durationMs
            ?: 0L
        KeyframeStripDialog(
            entry = entry,
            thumbEngine = thumbEngine,
            durationHintMs = durationHint,
            onJumpToMs = { timeMs -> onPlayEntry(entry, timeMs) },
            onDismiss = onDismissKeyframePreview,
        )
    }

    // 设置弹窗（纯 D-Pad 步进器）
    if (state.showSettings) {
        SettingsDialog(
            settings = state.settings,
            cacheSizeBytes = state.cacheSizeBytes,
            onUpdateSettings = onUpdateSettings,
            onClearCache = onClearCache,
            onDismiss = { onSetShowSettings(false) },
        )
    }
}

@Composable
private fun TvHeaderChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    val bgColor = when {
        focused && primary -> Color(0xFFFFCA6B)
        focused -> MaterialTheme.colorScheme.primary
        primary -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fgColor = if (focused || primary) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onBackground

    Surface(
        modifier = modifier
            .tvFocusable(
                shape = shape,
                focusedScale = 1.05f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = bgColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fgColor,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fgColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HomeContent(
    state: BrowserUiState,
    gridColumns: Int,
    thumbEngine: ThumbnailEngine,
    onAddFolder: () -> Unit,
    onOpenSource: (SavedSource) -> Unit,
    onMenuSource: (SavedSource) -> Unit,
    onPlayContinue: (PlaybackProgress) -> Unit,
    onRemoveContinue: (String) -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }
    val allSources = remember(state.savedSources, state.appSources) {
        state.savedSources + state.appSources
    }

    LaunchedEffect(state.isAtRoot, state.lastFocusedKey, state.continueWatching.size, allSources.size) {
        if (state.isAtRoot) {
            if (state.lastFocusedKey != null) {
                runCatching { restoreFocus.requestFocus() }
                    .onFailure { runCatching { firstFocus.requestFocus() } }
            } else {
                runCatching { firstFocus.requestFocus() }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 紧凑顶部横向文件夹选择条（低高度单行，支持海量文件夹左右滑动直选）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "文件夹",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (allSources.isEmpty()) {
                    item(key = "empty_add_folder") {
                        FolderStripChip(
                            name = "点击添加视频文件夹",
                            isExternal = false,
                            onClick = onAddFolder,
                            onMenuAction = null,
                            modifier = if (state.continueWatching.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                } else {
                    itemsIndexed(allSources, key = { _, it -> "src_${it.uriString}" }) { idx, src ->
                        val isRestore = src.uriString == state.lastFocusedKey
                        FolderStripChip(
                            name = src.displayName,
                            isExternal = !src.isSafTree,
                            onClick = { onOpenSource(src) },
                            onMenuAction = { onMenuSource(src) },
                            modifier = when {
                                isRestore -> Modifier.focusRequester(restoreFocus)
                                idx == 0 && state.continueWatching.isEmpty() -> Modifier.focusRequester(firstFocus)
                                else -> Modifier
                            },
                        )
                    }
                }
            }
            Text(
                text = "${allSources.size} 个",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }

        // 下方全部空间用于「继续观看」缩略图网格
        if (state.continueWatching.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = LocalIcons.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "暂无观看记录",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "从上方选择文件夹开始播放，这里会自动保留续播进度",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.continue_watching),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = if (state.settings.continueWatchingPerFolderOnly) "每文件夹最后播放" else "全部最近视频",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${state.continueWatching.size} 项 · 菜单/长按移除",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                itemsIndexed(state.continueWatching, key = { _, it -> it.key }) { idx, item ->
                    val isRestore = item.key == state.lastFocusedKey
                    val folderLabel = remember(item.parentUriString, allSources) {
                        extractFolderLabel(item.parentUriString, allSources)
                    }
                    ContinueWatchingCard(
                        progress = item,
                        folderLabel = folderLabel,
                        thumbEngine = thumbEngine,
                        thumbMode = state.settings.thumbMode,
                        refreshVersion = state.thumbRefreshVersion,
                        onClick = { onPlayContinue(item) },
                        onMenuAction = { onRemoveContinue(item.key) },
                        modifier = when {
                            isRestore -> Modifier.focusRequester(restoreFocus)
                            idx == 0 -> Modifier.focusRequester(firstFocus)
                            else -> Modifier
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderStripChip(
    name: String,
    isExternal: Boolean,
    onClick: () -> Unit,
    onMenuAction: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Surface(
        modifier = modifier
            .tvFocusable(
                shape = shape,
                focusedScale = 1.04f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
                onMenuOrLongPress = onMenuAction,
            )
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("folder_strip_chip"),
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = if (isExternal) LocalIcons.SdStorage else LocalIcons.Folder,
                contentDescription = null,
                tint = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                color = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun extractFolderLabel(parentUriString: String?, sources: List<SavedSource>): String? {
    if (parentUriString.isNullOrBlank()) return null
    sources.firstOrNull { it.uriString == parentUriString }?.let { return it.displayName }
    val decoded = runCatching { android.net.Uri.decode(parentUriString) }.getOrDefault(parentUriString)
    val cleaned = decoded.substringAfterLast(':').trimEnd('/').substringAfterLast('/')
    return cleaned.takeIf { it.isNotBlank() && it.length <= 24 }
}

@Composable
private fun ContinueWatchingCard(
    progress: PlaybackProgress,
    folderLabel: String?,
    thumbEngine: ThumbnailEngine,
    thumbMode: com.example.core.ThumbMode,
    refreshVersion: Int,
    onClick: () -> Unit,
    onMenuAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val syntheticEntry = remember(progress.key) {
        MediaEntry(
            key = progress.key,
            name = progress.title,
            uriString = progress.uriString,
            isDirectory = false,
            sizeBytes = progress.sizeBytes,
            lastModified = progress.lastModified,
            extension = extensionOf(progress.title).uppercase(),
        )
    }
    val thumb = rememberVideoThumbnail(syntheticEntry, thumbEngine, thumbMode, refreshVersion)
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.05f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
                onMenuOrLongPress = onMenuAction,
            )
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("continue_watching_card"),
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        tonalElevation = if (focused) 6.dp else 2.dp,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (thumb?.bitmap != null) {
                    Image(
                        bitmap = thumb.bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.cd_video_thumbnail),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = LocalIcons.Movie,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                if (!folderLabel.isNullOrBlank()) {
                    ThumbBadge(
                        text = folderLabel,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xA6000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                ThumbBadge(
                    text = "续播 ${formatTime(progress.positionMs)}",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp),
                    contentColor = MaterialTheme.colorScheme.primary,
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .background(Color(0x66000000))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.percent.coerceIn(1, 100) / 100f)
                            .height(3.5.dp)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
                Text(
                    text = progress.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (focused) "确认续播 · 菜单/长按移除记录"
                    else if (progress.percent > 0) "已看 ${progress.percent}%"
                    else "本地视频",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FolderContent(
    state: BrowserUiState,
    gridColumns: Int,
    thumbEngine: ThumbnailEngine,
    onOpenDirectory: (MediaEntry) -> Unit,
    onPlayEntry: (MediaEntry, Long?) -> Unit,
    onMenuVideo: (MediaEntry) -> Unit,
) {
    val firstItemFocus = remember { FocusRequester() }
    val restoreItemFocus = remember { FocusRequester() }
    val entries = state.filteredEntries

    LaunchedEffect(state.currentDirUri, state.isLoading, entries.size) {
        if (!state.isLoading && entries.isNotEmpty()) {
            if (state.lastFocusedKey != null && entries.any { it.key == state.lastFocusedKey }) {
                runCatching { restoreItemFocus.requestFocus() }
                    .onFailure { runCatching { firstItemFocus.requestFocus() } }
            } else {
                runCatching { firstItemFocus.requestFocus() }
            }
        }
    }

    when {
        state.isLoading -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "正在扫描本地视频…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        entries.isEmpty() -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = LocalIcons.Movie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(60.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (state.searchQuery.isNotBlank()) "没有匹配「${state.searchQuery}」的结果"
                    else stringResource(R.string.empty_folder_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "按返回键回到上一级 · ${stringResource(R.string.empty_folder_hint)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        state.settings.viewMode == ViewMode.LIST -> LazyColumn(
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(entries, key = { _, it -> it.key }) { idx, entry ->
                val mod = when {
                    entry.key == state.lastFocusedKey -> Modifier.focusRequester(restoreItemFocus)
                    idx == 0 -> Modifier.focusRequester(firstItemFocus)
                    else -> Modifier
                }
                if (entry.isDirectory) {
                    FolderGridCard(
                        name = entry.name,
                        subtitle = "文件夹 · 按确认进入",
                        onClick = { onOpenDirectory(entry) },
                        modifier = mod,
                    )
                } else {
                    VideoListRow(
                        entry = entry,
                        progress = state.progressMap[entry.key],
                        thumbEngine = thumbEngine,
                        thumbMode = state.settings.thumbMode,
                        refreshVersion = state.thumbRefreshVersion,
                        onClick = { onPlayEntry(entry, null) },
                        onMenuAction = { onMenuVideo(entry) },
                        modifier = mod,
                    )
                }
            }
        }

        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns),
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            val folders = entries.filter { it.isDirectory }
            val videos = entries.filter { !it.isDirectory }

            itemsIndexed(folders, key = { _, it -> it.key }) { idx, folder ->
                val mod = when {
                    folder.key == state.lastFocusedKey -> Modifier.focusRequester(restoreItemFocus)
                    idx == 0 -> Modifier.focusRequester(firstItemFocus)
                    else -> Modifier
                }
                FolderGridCard(
                    name = folder.name,
                    subtitle = "文件夹",
                    onClick = { onOpenDirectory(folder) },
                    modifier = mod,
                )
            }

            itemsIndexed(videos, key = { _, it -> it.key }) { idx, video ->
                val mod = when {
                    video.key == state.lastFocusedKey -> Modifier.focusRequester(restoreItemFocus)
                    idx == 0 && folders.isEmpty() -> Modifier.focusRequester(firstItemFocus)
                    else -> Modifier
                }
                VideoGridCard(
                    entry = video,
                    progress = state.progressMap[video.key],
                    thumbEngine = thumbEngine,
                    thumbMode = state.settings.thumbMode,
                    refreshVersion = state.thumbRefreshVersion,
                    onClick = { onPlayEntry(video, null) },
                    onMenuAction = { onMenuVideo(video) },
                    modifier = mod,
                )
            }
        }
    }
}
