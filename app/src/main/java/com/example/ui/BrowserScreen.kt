package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.Check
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
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.LocalStorageRepository
import com.example.core.MediaEntry
import com.example.core.PlaybackProgress
import com.example.core.PlayerSettings
import com.example.core.SavedSource
import com.example.core.SortMode
import com.example.core.StorageAccount
import com.example.core.StorageProtocol
import com.example.core.ThumbnailEngine
import com.example.core.ViewMode
import com.example.core.extensionOf
import com.example.core.formatTime
import com.example.core.resolveFolderDisplayPath
import com.example.ui.components.FolderGridCard
import com.example.ui.components.FolderThumbnailCard
import com.example.ui.components.KeyframeStripDialog
import com.example.ui.components.LocalIcons
import com.example.ui.components.SettingsDialog
import com.example.ui.components.StorageManagerDialog
import com.example.ui.components.ThumbBadge
import com.example.ui.components.TvActionDialog
import com.example.ui.components.TvAddFolderDialog
import com.example.ui.components.TvDialogAction
import com.example.ui.components.TvSubfolderPickerDialog
import com.example.ui.components.VideoGridCard
import com.example.ui.components.VideoListRow
import com.example.ui.components.rememberVideoThumbnail
import com.example.ui.components.tvFocusable
import com.example.ui.components.videoMenuActions
import com.example.ui.theme.AerialAmbientBackground
import com.example.ui.theme.GlassRimCyan
import com.example.ui.theme.IcePrimary
import com.example.ui.theme.WatchedGreen
import com.example.ui.theme.liquidGlassPill
import com.example.ui.theme.liquidGlassShelf
import com.example.ui.theme.liquidGlassSurface
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    repository: LocalStorageRepository,
    thumbEngine: ThumbnailEngine,
    onAddFolder: () -> Unit,
    onOpenStorageAccount: (StorageAccount) -> Unit,
    onSaveStorageAccount: (StorageAccount, autoAddSubfolders: Boolean) -> Unit,
    onDeleteStorageAccount: (StorageAccount) -> Unit,
    onTestStorageAccount: suspend (StorageAccount) -> Result<Pair<StorageProtocol, Int>>,
    onPinFolder: (uriString: String, displayName: String, isSafTree: Boolean, autoAddSubfolders: Boolean) -> Unit,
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
    onRefreshSingleThumb: (MediaEntry) -> Unit,
    onOpenContextMenu: (ContextDialogTarget) -> Unit,
    onDismissContextMenu: () -> Unit,
    onOpenKeyframePreview: (MediaEntry) -> Unit,
    onDismissKeyframePreview: () -> Unit,
    onSetShowSettings: (Boolean) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onClearCache: () -> Unit,
    onExportSettings: (includeCredentials: Boolean) -> Unit,
    onImportSettings: () -> Unit,
    onConsumeToast: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddSourceMenu by remember { mutableStateOf(false) }
    var showSubfolderPicker by remember { mutableStateOf(false) }
    var showStorageManager by remember { mutableStateOf(false) }
    var storageOpenAddImmediately by remember { mutableStateOf(false) }
    var storageOpenQuarkQrImmediately by remember { mutableStateOf(false) }
    var storageEditAccount by remember { mutableStateOf<StorageAccount?>(null) }
    val allRootSources = remember(state.savedSources, state.appSources) {
        state.savedSources + state.appSources
    }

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

    val useBlurredBackdrop = !state.isAtRoot ||
        state.showSettings ||
        showStorageManager ||
        showAddSourceMenu ||
        showSubfolderPicker ||
        state.contextDialogTarget != null ||
        state.keyframePreviewEntry != null ||
        state.showSortDialog

    AerialAmbientBackground(useBlurredLayer = useBlurredBackdrop) {
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(22.dp),
                            topTint = Color(0x34F0F8FF),
                            midTint = Color(0x7A0C1B30),
                            bottomTint = Color(0x96071324),
                            edgeWidth = 1.dp,
                            edgeBrightAlpha = 0.44f,
                            edgeMidAlpha = 0.16f,
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.38f),
                                    shape = RoundedCornerShape(10.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_localtv_glass_fg),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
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
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.2.sp,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.isAtRoot) {
                            Surface(
                                color = Color.White.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = state.settings.thumbMode.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IcePrimary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            Icon(
                                imageVector = LocalIcons.Shield,
                                contentDescription = null,
                                tint = WatchedGreen,
                                modifier = Modifier.size(14.dp),
                            )
                            TvCornerClock(modifier = Modifier.padding(start = 6.dp))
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
                            icon = LocalIcons.Cloud,
                            label = "存储空间",
                            onClick = {
                                storageEditAccount = null
                                storageOpenAddImmediately = false
                                showStorageManager = true
                            },
                            modifier = Modifier.testTag("storage_manager_button"),
                        )
                        TvHeaderChip(
                            icon = LocalIcons.CreateNewFolder,
                            label = "添加文件夹",
                            primary = true,
                            onClick = { showAddSourceMenu = true },
                            modifier = Modifier.testTag("add_folder_button"),
                        )
                        TvHeaderChip(
                            icon = LocalIcons.VideoLibrary,
                            label = "选视频",
                            onClick = onPickVideo,
                            modifier = Modifier.testTag("pick_video_button"),
                        )
                    } else {
                        val currentCrumb = state.breadcrumbs.lastOrNull()
                        val currentUri = currentCrumb?.uriString
                        val alreadyPinned = currentUri != null && allRootSources.any { it.uriString == currentUri }
                        if (currentCrumb != null && currentUri != null && !alreadyPinned) {
                            val rootUri = state.breadcrumbs.firstOrNull()?.uriString
                            val isFromSafTree = allRootSources.firstOrNull { it.uriString == rootUri }?.isSafTree == true
                            TvHeaderChip(
                                icon = Icons.Outlined.Check,
                                label = "固定到首页",
                                primary = true,
                                onClick = { onPinFolder(currentUri, currentCrumb.label, isFromSafTree, false) },
                                modifier = Modifier.testTag("pin_subfolder_header_button"),
                            )
                        }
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
                    onAddFolder = { showAddSourceMenu = true },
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
                    onOpenStorageManager = {
                        storageEditAccount = null
                        storageOpenAddImmediately = false
                        showStorageManager = true
                    },
                )
            }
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
                    onRefreshThumbs = { onRefreshSingleThumb(entry) },
                    onClearProgress = { onRemoveContinue(entry.key) },
                ),
                onDismiss = onDismissContextMenu,
            )
        }
        is ContextDialogTarget.FolderSource -> {
            val src = target.source
            val isRemovable = state.savedSources.any { it.uriString == src.uriString }
            val matchedAccount = src.accountId?.let { id -> state.storageAccounts.firstOrNull { it.id == id } }
            val isAccountRoot = matchedAccount != null && src.uriString == matchedAccount.rootUriString
            TvActionDialog(
                title = src.displayName,
                subtitle = when {
                    src.isQuark -> "夸克网盘 TV 存储管理"
                    src.isAlist -> "Alist / OpenList 存储管理"
                    src.isWebDav -> "WebDAV 挂载管理"
                    else -> "文件夹管理"
                },
                actions = buildList {
                    add(
                        TvDialogAction("打开文件夹", LocalIcons.FolderOpen) {
                            onOpenSource(src)
                        }
                    )
                    if (matchedAccount != null) {
                        add(
                            TvDialogAction("编辑账号", Icons.Outlined.Settings) {
                                onDismissContextMenu()
                                storageEditAccount = matchedAccount
                                storageOpenAddImmediately = false
                                showStorageManager = true
                            }
                        )
                    }
                    if (matchedAccount != null || src.isWebDav) {
                        add(
                            TvDialogAction("管理存储空间", LocalIcons.Cloud) {
                                onDismissContextMenu()
                                storageEditAccount = null
                                storageOpenAddImmediately = false
                                showStorageManager = true
                            }
                        )
                    }
                    add(
                        TvDialogAction("刷新缩略图", Icons.Outlined.Refresh) {
                            onRefreshThumbs()
                        }
                    )
                    if (isRemovable || isAccountRoot) {
                        add(
                            TvDialogAction(
                                label = if (isAccountRoot || src.isWebDav) "删除此存储空间" else "移除此文件夹",
                                icon = Icons.Outlined.Delete,
                                isDestructive = true,
                            ) {
                                if (isAccountRoot && matchedAccount != null) {
                                    onDeleteStorageAccount(matchedAccount)
                                } else {
                                    onRemoveSource(src.uriString)
                                }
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
            onExportSettings = onExportSettings,
            onImportSettings = onImportSettings,
            onDismiss = { onSetShowSettings(false) },
        )
    }

    // 纯遥控器添加来源弹窗
    if (showAddSourceMenu) {
        TvAddFolderDialog(
            hasExistingSources = allRootSources.isNotEmpty(),
            onSelectQuarkQr = {
                showAddSourceMenu = false
                storageEditAccount = null
                storageOpenAddImmediately = false
                storageOpenQuarkQrImmediately = true
                showStorageManager = true
            },
            onSelectWebDav = {
                showAddSourceMenu = false
                storageEditAccount = null
                storageOpenAddImmediately = state.storageAccounts.isEmpty()
                storageOpenQuarkQrImmediately = false
                showStorageManager = true
            },
            onSelectSubfolderPicker = {
                showAddSourceMenu = false
                showSubfolderPicker = true
            },
            onSelectSystemSaf = {
                showAddSourceMenu = false
                onAddFolder()
            },
            onDismiss = { showAddSourceMenu = false },
        )
    }

    // 纯遥控器子文件夹固定弹窗
    if (showSubfolderPicker) {
        TvSubfolderPickerDialog(
            rootSources = allRootSources,
            repository = repository,
            onPinFolder = { uri, name, isSafTree, autoSubs ->
                showSubfolderPicker = false
                onPinFolder(uri, name, isSafTree, autoSubs)
            },
            onDismiss = { showSubfolderPicker = false },
        )
    }

    // TVBox 风格「存储空间」多账号管理弹窗（WebDAV / Alist）
    if (showStorageManager) {
        StorageManagerDialog(
            accounts = state.storageAccounts,
            onOpenAccount = { acc ->
                showStorageManager = false
                storageEditAccount = null
                storageOpenAddImmediately = false
                storageOpenQuarkQrImmediately = false
                onOpenStorageAccount(acc)
            },
            onSaveAccount = { acc, autoSubs ->
                onSaveStorageAccount(acc, autoSubs)
            },
            onDeleteAccount = onDeleteStorageAccount,
            onTestAccount = onTestStorageAccount,
            onDismiss = {
                showStorageManager = false
                storageEditAccount = null
                storageOpenAddImmediately = false
                storageOpenQuarkQrImmediately = false
            },
            initialEditingAccount = storageEditAccount,
            openAddImmediately = storageOpenAddImmediately,
            openQuarkQrImmediately = storageOpenQuarkQrImmediately,
            onOpenAccountAfterLogin = { acc ->
                showStorageManager = false
                storageEditAccount = null
                storageOpenAddImmediately = false
                storageOpenQuarkQrImmediately = false
                onOpenStorageAccount(acc)
            },
        )
    }
}

@Composable
private fun TvCornerClock(modifier: Modifier = Modifier) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val timeText = remember(nowMs / 60_000L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs))
    }
    val dateText = remember(nowMs / 3_600_000L) {
        SimpleDateFormat("M月d日 E", Locale.getDefault()).format(Date(nowMs))
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = timeText,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.5.sp,
            ),
            color = Color.White.copy(alpha = 0.94f),
            maxLines = 1,
        )
        Text(
            text = dateText,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.62f),
            maxLines = 1,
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
    val shape = RoundedCornerShape(999.dp)
    val fgColor = when {
        focused -> Color(0xFF041423)
        primary -> Color(0xFFEAF7FF)
        else -> MaterialTheme.colorScheme.onBackground
    }

    Box(
        modifier = modifier
            .tvFocusable(
                shape = shape,
                focusedScale = 1.05f,
                borderWidth = 1.8.dp,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .liquidGlassPill(
                shape = shape,
                focused = focused,
                highlighted = primary,
            )
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fgColor,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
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

    LazyVerticalGrid(
        columns = GridCells.Fixed(gridColumns),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // 顶部单行「继续观看」液态玻璃货架：不限数量，支持遥控器左右键/滑动浏览全部续播记录
        if (state.continueWatching.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassShelf(shape = RoundedCornerShape(24.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp, start = 2.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.continue_watching),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Surface(
                            color = Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = if (state.settings.continueWatchingPerFolderOnly) "每文件夹最后播放" else "全部最近视频",
                                style = MaterialTheme.typography.labelSmall,
                                color = IcePrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${state.continueWatching.size} 项 · 左右滑动查看更多 · 菜单/长按移除",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(vertical = 2.dp, horizontal = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("continue_watching_row"),
                    ) {
                        itemsIndexed(state.continueWatching, key = { _, it -> it.key }) { idx, item ->
                            val isRestore = item.key == state.lastFocusedKey
                            val folderPathLabel = remember(item.parentUriString, item.uriString, allSources) {
                                resolveFolderDisplayPath(item.parentUriString, allSources, item.uriString)
                            }
                            ContinueWatchingCard(
                                progress = item,
                                folderLabel = folderPathLabel,
                                thumbEngine = thumbEngine,
                                thumbMode = state.settings.thumbMode,
                                refreshVersion = state.thumbRefreshVersion,
                                snapshotVersion = state.snapshotVersions[item.key] ?: 0,
                                onClick = { onPlayContinue(item) },
                                onMenuAction = { onRemoveContinue(item.key) },
                                modifier = Modifier
                                    .width(226.dp)
                                    .then(
                                        when {
                                            isRestore -> Modifier.focusRequester(restoreFocus)
                                            idx == 0 -> Modifier.focusRequester(firstFocus)
                                            else -> Modifier
                                        }
                                    ),
                            )
                        }
                    }
                }
            }
        }

        // 下方区域：以 16:9 缩略图网格完整列出所有文件夹
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (state.continueWatching.isNotEmpty()) 6.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.folders_and_sources),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${allSources.size} 个文件夹 · 菜单/长按管理",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (allSources.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusable(
                            shape = RoundedCornerShape(22.dp),
                            focusedScale = 1.02f,
                            onClick = onAddFolder,
                        )
                        .liquidGlassShelf(shape = RoundedCornerShape(22.dp))
                        .clickable(onClick = onAddFolder)
                        .then(if (state.continueWatching.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = LocalIcons.FolderOpen,
                            contentDescription = null,
                            tint = IcePrimary.copy(alpha = 0.85f),
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "尚未添加视频文件夹，按确认键添加",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }
            }
        } else {
            itemsIndexed(allSources, key = { _, it -> "folder_${it.uriString}" }) { idx, src ->
                val isRestore = src.uriString == state.lastFocusedKey
                val preview = state.folderPreviews[src.uriString]
                FolderThumbnailCard(
                    source = src,
                    coverEntry = preview?.coverVideo,
                    summaryText = preview?.summary ?: "",
                    thumbEngine = thumbEngine,
                    thumbMode = state.settings.thumbMode,
                    refreshVersion = state.thumbRefreshVersion,
                    snapshotVersion = preview?.coverVideo?.key?.let { state.snapshotVersions[it] } ?: 0,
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
}

@Composable
private fun ContinueWatchingCard(
    progress: PlaybackProgress,
    folderLabel: String?,
    thumbEngine: ThumbnailEngine,
    thumbMode: com.example.core.ThumbMode,
    refreshVersion: Int,
    snapshotVersion: Int = 0,
    onClick: () -> Unit,
    onMenuAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val syntheticEntry = remember(
        progress.key,
        progress.uriString,
        progress.sizeBytes,
        progress.lastModified,
        progress.remoteThumbUrl,
    ) {
        MediaEntry(
            key = progress.key,
            name = progress.title,
            uriString = progress.uriString,
            isDirectory = false,
            sizeBytes = progress.sizeBytes,
            lastModified = progress.lastModified,
            extension = extensionOf(progress.title).uppercase(),
            remoteThumbUrl = progress.remoteThumbUrl,
        )
    }
    val thumb = rememberVideoThumbnail(
        entry = syntheticEntry,
        thumbEngine = thumbEngine,
        thumbMode = thumbMode,
        refreshVersion = refreshVersion,
        snapshotVersion = snapshotVersion,
    )
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

    Surface(
        modifier = modifier
            .tvFocusable(
                shape = shape,
                focusedScale = 1.05f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
                onMenuOrLongPress = onMenuAction,
            )
            .liquidGlassSurface(
                shape = shape,
                topTint = if (focused) Color(0x42F0FAFF) else Color(0x28E2F2FF),
                midTint = if (focused) Color(0xB8142C4A) else Color(0x8A0D1B30),
                bottomTint = if (focused) Color(0xD40B1B30) else Color(0xA8071222),
                edgeWidth = 0.9.dp,
                edgeBrightAlpha = if (focused) 0.56f else 0.30f,
                edgeMidAlpha = 0.14f,
            )
            .clickable(onClick = onClick)
            .testTag("continue_watching_card"),
        shape = shape,
        color = Color.Transparent,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color(0x550A1628)),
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
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                if (!folderLabel.isNullOrBlank()) {
                    ThumbBadge(
                        text = folderLabel,
                        maxLines = 2,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0x78071424))
                        .border(1.2.dp, Color.White.copy(alpha = if (focused) 0.85f else 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = if (focused) IcePrimary else Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                ThumbBadge(
                    text = "续播 ${formatTime(progress.positionMs)}",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp),
                    contentColor = IcePrimary,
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
                            .background(
                                Brush.horizontalGradient(listOf(IcePrimary, GlassRimCyan))
                            )
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = progress.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) IcePrimary else MaterialTheme.colorScheme.onBackground,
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
    onOpenStorageManager: () -> Unit,
) {
    val firstItemFocus = remember { FocusRequester() }
    val restoreItemFocus = remember { FocusRequester() }
    val errorActionFocus = remember { FocusRequester() }
    val entries = state.filteredEntries

    LaunchedEffect(state.currentDirUri, state.isLoading, entries.size, state.folderError) {
        if (!state.isLoading) {
            if (entries.isNotEmpty()) {
                if (state.lastFocusedKey != null && entries.any { it.key == state.lastFocusedKey }) {
                    runCatching { restoreItemFocus.requestFocus() }
                        .onFailure { runCatching { firstItemFocus.requestFocus() } }
                } else {
                    runCatching { firstItemFocus.requestFocus() }
                }
            } else if (!state.folderError.isNullOrBlank()) {
                runCatching { errorActionFocus.requestFocus() }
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
                    text = "正在读取视频目录…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        entries.isEmpty() && !state.folderError.isNullOrBlank() -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = LocalIcons.Cloud,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = "远程目录读取失败",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = state.folderError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(4.dp))
                TvHeaderChip(
                    icon = LocalIcons.Cloud,
                    label = "打开存储空间检查账号",
                    primary = true,
                    onClick = onOpenStorageManager,
                    modifier = Modifier
                        .focusRequester(errorActionFocus)
                        .testTag("folder_error_storage_button"),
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
                        snapshotVersion = state.snapshotVersions[entry.key] ?: 0,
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
                    snapshotVersion = state.snapshotVersions[video.key] ?: 0,
                    onClick = { onPlayEntry(video, null) },
                    onMenuAction = { onMenuVideo(video) },
                    modifier = mod,
                )
            }
        }
    }
}
