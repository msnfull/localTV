package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.core.LoadedThumb
import com.example.core.MediaEntry
import com.example.core.PlaybackProgress
import com.example.core.SavedSource
import com.example.core.ThumbMode
import com.example.core.ThumbnailEngine
import com.example.core.formatFileSize
import com.example.core.formatTime
import com.example.core.resolutionBadge
import com.example.ui.theme.BadgeScrim
import com.example.ui.theme.GlassRimCyan
import com.example.ui.theme.IcePrimary
import com.example.ui.theme.WatchedGreen
import com.example.ui.theme.liquidGlassSurface

@Composable
fun rememberVideoThumbnail(
    entry: MediaEntry,
    thumbEngine: ThumbnailEngine,
    thumbMode: ThumbMode,
    refreshVersion: Int,
    snapshotVersion: Int = 0,
): LoadedThumb? {
    var result by remember(
        entry.key,
        entry.uriString,
        entry.sizeBytes,
        entry.lastModified,
        entry.remoteThumbUrl,
        snapshotVersion,
    ) {
        mutableStateOf(thumbEngine.peekMemory(entry))
    }
    LaunchedEffect(
        entry.key,
        entry.uriString,
        entry.sizeBytes,
        entry.lastModified,
        entry.remoteThumbUrl,
        thumbMode,
        refreshVersion,
        snapshotVersion,
    ) {
        if (result?.bitmap == null || refreshVersion > 0 || snapshotVersion > 0) {
            result = thumbEngine.loadThumb(
                entry = entry,
                thumbMode = thumbMode,
                forceRefresh = false,
            )
        }
    }
    return result
}

@Composable
fun ThumbBadge(
    text: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = BadgeScrim,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    maxLines: Int = 1,
) {
    Surface(
        modifier = modifier.border(
            width = 0.6.dp,
            color = Color.White.copy(alpha = 0.22f),
            shape = RoundedCornerShape(999.dp),
        ),
        color = backgroundColor,
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

/**
 * TV 专用单一焦点视频卡片（无嵌套按钮，避免遥控器左右/上下焦点被内部小图标劫持）：
 * - 短按确认键：立即播放
 * - 长按确认键 / 菜单键：打开帧预览与快捷操作菜单
 */
@Composable
fun VideoGridCard(
    entry: MediaEntry,
    progress: PlaybackProgress?,
    thumbEngine: ThumbnailEngine,
    thumbMode: ThumbMode,
    refreshVersion: Int,
    snapshotVersion: Int = 0,
    onClick: () -> Unit,
    onMenuAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumb = rememberVideoThumbnail(
        entry = entry,
        thumbEngine = thumbEngine,
        thumbMode = thumbMode,
        refreshVersion = refreshVersion,
        snapshotVersion = snapshotVersion,
    )
    val duration = thumb?.meta?.durationMs ?: progress?.durationMs ?: 0L
    val resolution = thumb?.meta?.let { resolutionBadge(it.width, it.height) }
    val percent = progress?.percent?.coerceIn(0, 100) ?: 0
    var focused by remember { mutableStateOf(false) }

    val cardShape = RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusable(
                shape = cardShape,
                focusedScale = 1.055f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
                onMenuOrLongPress = onMenuAction,
            )
            .liquidGlassSurface(
                shape = cardShape,
                topTint = if (focused) Color(0x44F0FAFF) else Color(0x28E2F2FF),
                midTint = if (focused) Color(0xBD152E4D) else Color(0x8C0D1C31),
                bottomTint = if (focused) Color(0xDA0B1B30) else Color(0xAC071323),
                edgeWidth = 0.9.dp,
                edgeBrightAlpha = if (focused) 0.56f else 0.30f,
                edgeMidAlpha = 0.14f,
            )
            .clickable(onClick = onClick)
            .testTag("video_grid_card"),
        shape = cardShape,
        color = Color.Transparent,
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
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }

                // 顶部渐变增强角标可读性
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent)))
                )

                // 左上角：分辨率 & 格式角标
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (resolution != null) {
                        ThumbBadge(
                            text = resolution,
                            backgroundColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.94f),
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    if (entry.extension.isNotEmpty()) {
                        ThumbBadge(text = entry.extension)
                    }
                }

                // 右上角：匹配外挂字幕标记
                if (entry.matchedSubtitleKey != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(7.dp),
                        color = BadgeScrim,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = LocalIcons.Subtitles,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "字幕",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                }

                // 右下角：时长
                if (duration > 0L) {
                    ThumbBadge(
                        text = formatTime(duration),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(7.dp),
                    )
                }

                // 左下角：观看状态
                if (percent > 0) {
                    ThumbBadge(
                        text = if (percent >= 95) "已看完" else "已看 $percent%",
                        backgroundColor = if (percent >= 95) WatchedGreen.copy(alpha = 0.92f) else BadgeScrim,
                        contentColor = if (percent >= 95) Color(0xFF04261A) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(7.dp),
                    )
                }

                // 底部播放进度条
                if (percent > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .background(Color(0x66000000))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(percent / 100f)
                                .height(3.5.dp)
                                .background(
                                    if (percent >= 95) WatchedGreen
                                    else MaterialTheme.colorScheme.primary
                                )
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                val sizeText = formatFileSize(entry.sizeBytes)
                Text(
                    text = if (focused) {
                        "确认播放 · 菜单/长按帧预览"
                    } else {
                        buildString {
                            if (sizeText.isNotEmpty()) append(sizeText)
                            if (entry.subtitleUris.isNotEmpty()) {
                                if (isNotEmpty()) append(" · ")
                                append("${entry.subtitleUris.size} 字幕")
                            }
                            if (isEmpty()) append("本地视频")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * TV 专用单一焦点列表行（同样无嵌套按钮，支持短按播放、长按/菜单键弹操作窗）
 */
@Composable
fun VideoListRow(
    entry: MediaEntry,
    progress: PlaybackProgress?,
    thumbEngine: ThumbnailEngine,
    thumbMode: ThumbMode,
    refreshVersion: Int,
    snapshotVersion: Int = 0,
    onClick: () -> Unit,
    onMenuAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumb = rememberVideoThumbnail(
        entry = entry,
        thumbEngine = thumbEngine,
        thumbMode = thumbMode,
        refreshVersion = refreshVersion,
        snapshotVersion = snapshotVersion,
    )
    val duration = thumb?.meta?.durationMs ?: progress?.durationMs ?: 0L
    val resolution = thumb?.meta?.let { resolutionBadge(it.width, it.height) }
    val percent = progress?.percent?.coerceIn(0, 100) ?: 0
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.02f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
                onMenuOrLongPress = onMenuAction,
            )
            .liquidGlassSurface(
                shape = shape,
                topTint = if (focused) Color(0x40F0FAFF) else Color(0x24E2F2FF),
                midTint = if (focused) Color(0xB5142C4A) else Color(0x820D1B30),
                bottomTint = if (focused) Color(0xCF0A192D) else Color(0xA4071222),
                edgeWidth = 0.9.dp,
                edgeBrightAlpha = if (focused) 0.52f else 0.28f,
                edgeMidAlpha = 0.14f,
            )
            .clickable(onClick = onClick)
            .testTag("video_list_row"),
        shape = shape,
        color = Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(148.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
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
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                if (duration > 0L) {
                    ThumbBadge(
                        text = formatTime(duration),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(5.dp),
                    )
                }
                if (percent > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .background(Color(0x66000000))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(percent / 100f)
                                .height(3.5.dp)
                                .background(
                                    if (percent >= 95) WatchedGreen
                                    else MaterialTheme.colorScheme.primary
                                )
                        )
                    }
                }
            }

            Spacer(Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (resolution != null) {
                        ThumbBadge(
                            text = resolution,
                            backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (entry.extension.isNotEmpty()) {
                        ThumbBadge(text = entry.extension, backgroundColor = MaterialTheme.colorScheme.surfaceVariant)
                    }
                    val sizeText = formatFileSize(entry.sizeBytes)
                    if (sizeText.isNotEmpty()) {
                        Text(
                            text = sizeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (percent > 0) {
                        Text(
                            text = if (percent >= 95) "已看完" else "已看 $percent%",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (percent >= 95) WatchedGreen else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (focused) {
                Text(
                    text = "菜单键更多",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
    }
}

/**
 * TV 专用单一焦点文件夹卡片（无嵌套删除图标；长按确认/菜单键管理文件夹）
 */
@Composable
fun FolderGridCard(
    name: String,
    subtitle: String,
    isExternal: Boolean = false,
    onClick: () -> Unit,
    onMenuAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.04f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
                onMenuOrLongPress = onMenuAction,
            )
            .liquidGlassSurface(
                shape = shape,
                topTint = if (focused) Color(0x40F0FAFF) else Color(0x26E2F2FF),
                midTint = if (focused) Color(0xB5142C4A) else Color(0x860D1C31),
                bottomTint = if (focused) Color(0xCF0A192D) else Color(0xA8071323),
                edgeWidth = 0.9.dp,
                edgeBrightAlpha = if (focused) 0.52f else 0.28f,
                edgeMidAlpha = 0.14f,
            )
            .clickable(onClick = onClick)
            .testTag("folder_card"),
        shape = shape,
        color = Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (focused) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isExternal) LocalIcons.SdStorage else LocalIcons.Folder,
                    contentDescription = null,
                    tint = if (focused) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (focused && onMenuAction != null) "确认打开 · 菜单/长按管理" else subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun SourceCard(
    source: SavedSource,
    onClick: () -> Unit,
    onMenuAction: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    FolderGridCard(
        name = source.displayName,
        subtitle = when {
            source.isQuark -> "夸克网盘 TV 直连"
            source.isAlist -> "Alist / OpenList 存储"
            source.isWebDav -> "远程 WebDAV 目录"
            source.isSafTree -> "已授权本地/U盘目录"
            else -> "零权限私有目录"
        },
        isExternal = !source.isSafTree,
        onClick = onClick,
        onMenuAction = onMenuAction,
        modifier = modifier,
    )
}

/**
 * 首页专用 16:9 文件夹缩略图卡片：
 * - 优先展示最近观看视频（或目录内首个视频）的高清智能缩略图
 * - 单一焦点容器，短按确认进入目录，菜单键/长按管理授权
 */
@Composable
fun FolderThumbnailCard(
    source: SavedSource,
    coverEntry: MediaEntry?,
    summaryText: String,
    thumbEngine: ThumbnailEngine,
    thumbMode: ThumbMode,
    refreshVersion: Int,
    snapshotVersion: Int = 0,
    onClick: () -> Unit,
    onMenuAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumb = if (coverEntry != null) {
        rememberVideoThumbnail(
            entry = coverEntry,
            thumbEngine = thumbEngine,
            thumbMode = thumbMode,
            refreshVersion = refreshVersion,
            snapshotVersion = snapshotVersion,
        )
    } else {
        null
    }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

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
            .liquidGlassSurface(
                shape = shape,
                topTint = if (focused) Color(0x42F0FAFF) else Color(0x28E2F2FF),
                midTint = if (focused) Color(0xBD152E4D) else Color(0x8C0D1C31),
                bottomTint = if (focused) Color(0xDA0B1B30) else Color(0xAC071323),
                edgeWidth = 0.9.dp,
                edgeBrightAlpha = if (focused) 0.56f else 0.32f,
                edgeMidAlpha = 0.15f,
            )
            .clickable(onClick = onClick)
            .testTag("folder_thumbnail_card"),
        shape = shape,
        color = Color.Transparent,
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
                        contentDescription = source.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color(0x66000000),
                                    0.5f to Color.Transparent,
                                    1.0f to Color(0x99000000),
                                )
                            )
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        MaterialTheme.colorScheme.surfaceContainerHigh,
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = when {
                                source.isWebDav -> LocalIcons.Cloud
                                source.isSafTree -> LocalIcons.Folder
                                else -> LocalIcons.SdStorage
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                            modifier = Modifier.size(38.dp),
                        )
                    }
                }

                // 左上角：文件夹类型小图标角标
                Surface(
                    color = if (focused) MaterialTheme.colorScheme.primary else BadgeScrim,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = when {
                                source.isWebDav -> LocalIcons.Cloud
                                source.isSafTree -> LocalIcons.Folder
                                else -> LocalIcons.SdStorage
                            },
                            contentDescription = null,
                            tint = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = when {
                                source.isQuark -> "夸克TV"
                                source.isAlist -> "Alist"
                                source.isWebDav -> "WebDAV"
                                source.isSafTree -> "文件夹"
                                else -> "私有目录"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }

                // 右下角：目录内容数量
                if (summaryText.isNotBlank()) {
                    ThumbBadge(
                        text = summaryText,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 7.dp),
            ) {
                Text(
                    text = source.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        focused -> "确认打开 · 菜单/长按管理"
                        source.isQuark -> "夸克网盘 TV 直连"
                        source.isAlist -> "Alist / OpenList 存储"
                        source.isWebDav -> "远程 WebDAV 目录"
                        source.isSafTree -> "本地/U盘授权目录"
                        else -> "零权限私有目录"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** TV 遥控器菜单键弹出的操作对话框（替代容易劫持焦点的内嵌小按钮） */
@Composable
fun TvActionDialog(
    title: String,
    subtitle: String? = null,
    actions: List<TvDialogAction>,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(title) {
        runCatching { firstFocus.requestFocus() }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassSurface(
                    shape = RoundedCornerShape(26.dp),
                    topTint = Color(0x3CF0F8FF),
                    midTint = Color(0xD40C1B30),
                    bottomTint = Color(0xEC06101E),
                    edgeWidth = 1.dp,
                    edgeBrightAlpha = 0.48f,
                    edgeMidAlpha = 0.18f,
                ),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                actions.forEachIndexed { idx, action ->
                    val shape = RoundedCornerShape(12.dp)
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier)
                            .tvFocusable(
                                shape = shape,
                                focusedScale = 1.03f,
                                onFocusStateChange = { focused = it },
                                onClick = action.onClick,
                            )
                            .clip(shape)
                            .clickable(onClick = action.onClick),
                        shape = shape,
                        color = when {
                            focused -> MaterialTheme.colorScheme.primary
                            action.isDestructive -> Color(0xFF3A1E20)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = when {
                                    focused -> MaterialTheme.colorScheme.onPrimary
                                    action.isDestructive -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = when {
                                    focused -> MaterialTheme.colorScheme.onPrimary
                                    action.isDestructive -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onBackground
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

data class TvDialogAction(
    val label: String,
    val icon: ImageVector,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun KeyframeStripDialog(
    entry: MediaEntry,
    thumbEngine: ThumbnailEngine,
    durationHintMs: Long,
    onJumpToMs: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var frames by remember(entry.key) { mutableStateOf<List<Pair<Long, Bitmap>>>(emptyList()) }
    var loading by remember(entry.key) { mutableStateOf(true) }
    val firstFrameFocus = remember { FocusRequester() }

    LaunchedEffect(entry.key) {
        loading = true
        frames = thumbEngine.loadKeyframeStrip(entry.uriString, durationHintMs)
        loading = false
    }

    LaunchedEffect(loading, frames.size) {
        if (!loading && frames.isNotEmpty()) {
            runCatching { firstFrameFocus.requestFocus() }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassSurface(
                    shape = RoundedCornerShape(26.dp),
                    topTint = Color(0x3CF0F8FF),
                    midTint = Color(0xD40C1B30),
                    bottomTint = Color(0xEC06101E),
                    edgeWidth = 1.dp,
                    edgeBrightAlpha = 0.48f,
                    edgeMidAlpha = 0.18f,
                ),
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                Text(
                    text = "关键帧预览（按方向键选择，确认键跳转）",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(16.dp))

                when {
                    loading -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                                strokeWidth = 3.dp,
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "正在抽取高清关键帧…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    frames.isEmpty() -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "该视频格式暂不支持快速抽取预览帧（按返回键关闭）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            itemsIndexed(frames) { idx, (timeMs, bitmap) ->
                                val frameShape = RoundedCornerShape(12.dp)
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(16f / 9f)
                                        .then(if (idx == 0) Modifier.focusRequester(firstFrameFocus) else Modifier)
                                        .tvFocusable(
                                            shape = frameShape,
                                            focusedScale = 1.06f,
                                            onClick = { onJumpToMs(timeMs) },
                                        )
                                        .clip(frameShape)
                                        .clickable { onJumpToMs(timeMs) }
                                        .testTag("keyframe_strip_item"),
                                ) {
                                    Image(
                                        bitmap = bitmap.asImageBitmap(),
                                        contentDescription = "跳转到 ${formatTime(timeMs)}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(Color(0x99000000)),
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
                                        text = formatTime(timeMs),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(7.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "按返回键关闭预览",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Normal),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

fun videoMenuActions(
    hasProgress: Boolean,
    onPlay: () -> Unit,
    onKeyframe: () -> Unit,
    onRefreshThumbs: () -> Unit,
    onClearProgress: () -> Unit,
): List<TvDialogAction> = buildList {
    add(TvDialogAction("立即播放", Icons.Rounded.PlayArrow, onClick = onPlay))
    add(TvDialogAction("关键帧预览（4画面）", LocalIcons.GridView, onClick = onKeyframe))
    add(TvDialogAction("刷新缩略图", Icons.Outlined.Refresh, onClick = onRefreshThumbs))
    if (hasProgress) {
        add(TvDialogAction("清除观看进度", Icons.Outlined.Delete, isDestructive = true, onClick = onClearProgress))
    }
}
