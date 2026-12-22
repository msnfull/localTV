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
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VideoLibrary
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
import androidx.compose.ui.res.painterResource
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
import com.example.ui.components.SettingsDialog
import com.example.ui.components.SourceCard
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
                    .padding(horizontal = 28.dp, vertical = 14.dp),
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
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f).padding(start = 6.dp)) {
                        Text(
                            text = if (state.isAtRoot) stringResource(R.string.app_name)
                            else state.breadcrumbs.joinToString(" / ") { it.label },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.isAtRoot) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = WatchedGreen,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "纯离线 TV 版 · 菜单/长按确认键看帧预览",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WatchedGreen,
                                )
                            }
                        } else {
                            Text(
                                text = "${state.folderCount} 文件夹 · ${state.videoCount} 视频 · 菜单键看帧预览",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (!state.isAtRoot) {
                        TvHeaderChip(
                            icon = Icons.Outlined.Search,
                            label = "筛选",
                            onClick = { onSearchActiveChange(!state.isSearchActive) },
                            modifier = Modifier.testTag("search_toggle_button"),
                        )
                        TvHeaderChip(
                            icon = if (state.settings.viewMode == ViewMode.GRID) Icons.AutoMirrored.Outlined.ViewList
                            else Icons.Outlined.GridView,
                            label = if (state.settings.viewMode == ViewMode.GRID) "列表" else "网格",
                            onClick = onToggleViewMode,
                            modifier = Modifier.testTag("view_mode_button"),
                        )
                        TvHeaderChip(
                            icon = Icons.AutoMirrored.Outlined.Sort,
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
            val folderColumns = when {
                maxWidth >= 840.dp -> 3
                maxWidth >= 560.dp -> 2
                else -> 1
            }

            if (state.isAtRoot) {
                HomeContent(
                    state = state,
                    folderColumns = folderColumns,
                    thumbEngine = thumbEngine,
                    onAddFolder = onAddFolder,
                    onPickVideo = onPickVideo,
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
                    icon = Icons.AutoMirrored.Outlined.Sort,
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
                        TvDialogAction("打开文件夹", Icons.Outlined.FolderOpen) {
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
                            TvDialogAction("移除此授权文件夹", Icons.Outlined.DeleteOutline, isDestructive = true) {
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
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = modifier
            .tvFocusable(
                shape = shape,
                focusedScale = 1.06f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun HomeContent(
    state: BrowserUiState,
    folderColumns: Int,
    thumbEngine: ThumbnailEngine,
    onAddFolder: () -> Unit,
    onPickVideo: () -> Unit,
    onOpenSource: (SavedSource) -> Unit,
    onMenuSource: (SavedSource) -> Unit,
    onPlayContinue: (PlaybackProgress) -> Unit,
    onRemoveContinue: (String) -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }

    LaunchedEffect(state.isAtRoot, state.lastFocusedKey) {
        if (state.isAtRoot) {
            if (state.lastFocusedKey != null) {
                runCatching { restoreFocus.requestFocus() }
                    .onFailure { runCatching { firstFocus.requestFocus() } }
            } else {
                runCatching { firstFocus.requestFocus() }
            }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(folderColumns),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            HeroBannerCard(
                onAddFolder = onAddFolder,
                onPickVideo = onPickVideo,
                thumbModeLabel = state.settings.thumbMode.label,
                primaryFocusRequester = if (state.continueWatching.isEmpty() && state.savedSources.isEmpty()) firstFocus else null,
            )
        }

        if (state.continueWatching.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(
                        text = stringResource(R.string.continue_watching),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(state.continueWatching, key = { _, it -> it.key }) { idx, item ->
                            val isRestore = item.key == state.lastFocusedKey
                            ContinueWatchingCard(
                                progress = item,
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

        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.folders_and_sources),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${state.savedSources.size + state.appSources.size} 个来源 · 菜单键管理",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        itemsIndexed(state.savedSources, key = { _, it -> "saf_${it.uriString}" }) { idx, src ->
            val isRestore = src.uriString == state.lastFocusedKey
            SourceCard(
                source = src,
                onClick = { onOpenSource(src) },
                onMenuAction = { onMenuSource(src) },
                modifier = when {
                    isRestore -> Modifier.focusRequester(restoreFocus)
                    idx == 0 && state.continueWatching.isEmpty() -> Modifier.focusRequester(firstFocus)
                    else -> Modifier
                },
            )
        }

        itemsIndexed(state.appSources, key = { _, it -> "app_${it.uriString}" }) { idx, src ->
            val isRestore = src.uriString == state.lastFocusedKey
            SourceCard(
                source = src,
                onClick = { onOpenSource(src) },
                onMenuAction = { onMenuSource(src) },
                modifier = if (isRestore) Modifier.focusRequester(restoreFocus)
                else if (idx == 0 && state.savedSources.isEmpty() && state.continueWatching.isEmpty())
                    Modifier.focusRequester(firstFocus)
                else Modifier,
            )
        }
    }
}

@Composable
private fun HeroBannerCard(
    onAddFolder: () -> Unit,
    onPickVideo: () -> Unit,
    thumbModeLabel: String,
    primaryFocusRequester: FocusRequester?,
) {
    val cardShape = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Image(
            painter = painterResource(R.drawable.hero_cinema_banner),
            contentDescription = stringResource(R.string.cd_hero_background),
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color(0xF20F131A),
                        0.58f to Color(0xBA0F131A),
                        1.0f to Color(0x330F131A),
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = "缩略图引擎：$thumbModeLabel · 遥控器直达",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.hero_title),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.hero_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                var addFocused by remember { mutableStateOf(false) }
                val btnShape = RoundedCornerShape(12.dp)
                Surface(
                    modifier = Modifier
                        .then(if (primaryFocusRequester != null) Modifier.focusRequester(primaryFocusRequester) else Modifier)
                        .tvFocusable(
                            shape = btnShape,
                            focusedScale = 1.05f,
                            onFocusStateChange = { addFocused = it },
                            onClick = onAddFolder,
                        )
                        .clip(btnShape)
                        .clickable(onClick = onAddFolder)
                        .testTag("add_folder_button"),
                    shape = btnShape,
                    color = if (addFocused) Color(0xFFFFCA6B) else MaterialTheme.colorScheme.primary,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_add_folder),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }

                var pickFocused by remember { mutableStateOf(false) }
                Surface(
                    modifier = Modifier
                        .tvFocusable(
                            shape = btnShape,
                            focusedScale = 1.05f,
                            onFocusStateChange = { pickFocused = it },
                            onClick = onPickVideo,
                        )
                        .clip(btnShape)
                        .clickable(onClick = onPickVideo)
                        .testTag("pick_video_button"),
                    shape = btnShape,
                    color = if (pickFocused) MaterialTheme.colorScheme.primary else Color(0x991E2634),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VideoLibrary,
                            contentDescription = null,
                            tint = if (pickFocused) MaterialTheme.colorScheme.onPrimary else Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_pick_video),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (pickFocused) MaterialTheme.colorScheme.onPrimary else Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    progress: PlaybackProgress,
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
    val shape = RoundedCornerShape(14.dp)

    Surface(
        modifier = modifier
            .width(232.dp)
            .tvFocusable(
                shape = shape,
                focusedScale = 1.055f,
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
                            imageVector = Icons.Outlined.Movie,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0xA6000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                ThumbBadge(
                    text = "续播 ${formatTime(progress.positionMs)}",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(7.dp),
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
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = progress.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (focused) {
                    Text(
                        text = "确认续播 · 菜单/长按移除记录",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
                    imageVector = Icons.Outlined.Movie,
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
