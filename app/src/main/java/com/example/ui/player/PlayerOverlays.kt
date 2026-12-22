package com.example.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.MediaEntry
import com.example.core.PlaybackProgress
import com.example.core.ThumbMode
import com.example.core.ThumbnailEngine
import com.example.core.formatSeekDelta
import com.example.core.formatTime
import com.example.ui.components.ThumbBadge
import com.example.ui.components.rememberVideoThumbnail
import com.example.ui.components.tvFocusable
import com.example.ui.theme.WatchedGreen
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PlayerPanelType(val title: String) {
    SPEED("倍速"),
    AUDIO("音轨"),
    SUBTITLE("字幕"),
    ASPECT("画面比例"),
}

/**
 * 纯 TV 遥控器 OSD 进度条：
 * - 无焦点劫持（不再使用 Slider，纯展示高精度进度条）
 * - 左右键快进/快退时在正上方悬浮显示 16:9 实时预览缩略图与时间差 (+01:20 / -00:30)
 */
@Composable
fun TvPlayerOsdBar(
    visible: Boolean,
    title: String,
    episodeIndex: Int,
    episodeCount: Int,
    positionMs: Long,
    durationMs: Long,
    seekPreviewTargetMs: Long?,
    seekPreviewBitmap: Bitmap?,
    isPlaying: Boolean,
    speed: Float,
    modifier: Modifier = Modifier,
) {
    val activePos = seekPreviewTargetMs ?: positionMs
    val progressFraction = if (durationMs > 0L) (activePos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 顶部标题与实时时钟
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xE0000000), Color.Transparent)))
                    .padding(horizontal = 36.dp, vertical = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (episodeCount > 1) {
                        Text(
                            text = "第 ${episodeIndex + 1} / $episodeCount 集",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                LiveClockText()
            }

            // 底部渐变信息条 + 悬浮预览缩略图
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2000000))))
                    .padding(horizontal = 40.dp, vertical = 24.dp),
            ) {
                AnimatedVisibility(
                    visible = seekPreviewTargetMs != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xEE14181F),
                            tonalElevation = 8.dp,
                            modifier = Modifier.background(Color.Transparent),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(230.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF1F2735)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (seekPreviewBitmap != null) {
                                        Image(
                                            bitmap = seekPreviewBitmap.asImageBitmap(),
                                            contentDescription = stringResource(R.string.cd_thumbnail_preview),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.Movie,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.4f),
                                            modifier = Modifier.size(36.dp),
                                        )
                                    }
                                    if (seekPreviewTargetMs != null) {
                                        ThumbBadge(
                                            text = formatSeekDelta(seekPreviewTargetMs, positionMs),
                                            backgroundColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "${formatTime(activePos)} / ${formatTime(durationMs)}   ·   确认立即跳转 / 返回取消",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }

                // 高对比 TV 进度条
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White.copy(alpha = 0.25f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val stateLabel = when {
                        seekPreviewTargetMs != null -> "⏩ 快进/快退预览 ${formatSeekDelta(seekPreviewTargetMs, positionMs)}"
                        isPlaying -> "▶ 播放中"
                        else -> "⏸ 已暂停"
                    }
                    Text(
                        text = "${formatTime(activePos)} / ${formatTime(durationMs)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (!isPlaying || seekPreviewTargetMs != null) MaterialTheme.colorScheme.primary
                        else Color.White.copy(alpha = 0.85f),
                    )
                    Spacer(Modifier.width(14.dp))
                    if (speed != 1f) {
                        ThumbBadge(
                            text = "${speed}x",
                            backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "下/菜单：选集与设置   左/右：快退/快进   确认：暂停",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }
            }
        }
    }
}

/**
 * 夸克网盘风格下键抽屉（TV 遥控器精准焦点）：
 * - 打开自动聚焦「正在播放」那一集并滚动居中
 * - 上/下在缩略图选集条与快捷操作栏之间切换
 * - 方向键聚焦时卡片放大 + 琥珀金边框 + 黑字高对比提示
 */
@Composable
fun QuarkEpisodeDrawer(
    visible: Boolean,
    episodes: List<MediaEntry>,
    currentIndex: Int,
    progressMap: Map<String, PlaybackProgress>,
    thumbEngine: ThumbnailEngine,
    thumbMode: ThumbMode,
    speed: Float,
    onPickEpisode: (Int) -> Unit,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenPanel: (PlayerPanelType) -> Unit,
    onOpenKeyframePreview: () -> Unit,
    onRestart: () -> Unit,
) {
    val listState = rememberLazyListState()
    val currentCardFocus = remember { FocusRequester() }

    LaunchedEffect(visible, currentIndex) {
        if (visible && episodes.isNotEmpty()) {
            listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
            delay(40L)
            runCatching { currentCardFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0xA6000000),
                        0.38f to Color(0xCC0B0E14),
                        1.0f to Color(0xF7090C11),
                    )
                ),
        ) {
            // 顶部标题与时钟
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp, vertical = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = episodes.getOrNull(currentIndex)?.name ?: "",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (episodes.size > 1) {
                        Text(
                            text = "第 ${currentIndex + 1} 集 / 共 ${episodes.size} 集",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                LiveClockText()
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 26.dp),
            ) {
                Text(
                    text = "选集 (${episodes.size})   ·   下键切换功能   返回关闭",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.padding(horizontal = 36.dp, vertical = 6.dp),
                )

                LazyRow(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 36.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(episodes, key = { _, e -> e.key }) { i, ep ->
                        val isCurrent = i == currentIndex
                        val thumb = rememberVideoThumbnail(ep, thumbEngine, thumbMode, refreshVersion = 0)
                        val prog = progressMap[ep.key]
                        val duration = thumb?.meta?.durationMs ?: prog?.durationMs ?: 0L
                        val pct = prog?.percent?.coerceIn(0, 100) ?: 0
                        var focused by remember { mutableStateOf(false) }
                        val cardShape = RoundedCornerShape(12.dp)

                        Surface(
                            modifier = Modifier
                                .width(190.dp)
                                .then(if (isCurrent) Modifier.focusRequester(currentCardFocus) else Modifier)
                                .tvFocusable(
                                    shape = cardShape,
                                    isSelected = isCurrent,
                                    focusedScale = 1.07f,
                                    onFocusStateChange = { focused = it },
                                    onClick = { onPickEpisode(i) },
                                )
                                .clip(cardShape)
                                .clickable { onPickEpisode(i) }
                                .testTag("drawer_episode_card"),
                            shape = cardShape,
                            color = when {
                                focused -> MaterialTheme.colorScheme.primary
                                isCurrent -> MaterialTheme.colorScheme.primaryContainer
                                else -> Color(0xCC1E2430)
                            },
                        ) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .background(Color(0xFF283040)),
                                ) {
                                    if (thumb?.bitmap != null) {
                                        Image(
                                            bitmap = thumb.bitmap.asImageBitmap(),
                                            contentDescription = ep.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.Movie,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.4f),
                                                modifier = Modifier.size(30.dp),
                                            )
                                        }
                                    }
                                    if (isCurrent) {
                                        ThumbBadge(
                                            text = "正在播放",
                                            backgroundColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(6.dp),
                                        )
                                    }
                                    if (duration > 0L) {
                                        ThumbBadge(
                                            text = formatTime(duration),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(6.dp),
                                        )
                                    }
                                    if (pct > 0 && !isCurrent) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .fillMaxWidth()
                                                .height(3.5.dp)
                                                .background(Color(0x66000000))
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(pct / 100f)
                                                    .height(3.5.dp)
                                                    .background(
                                                        if (pct >= 95) WatchedGreen
                                                        else MaterialTheme.colorScheme.primary
                                                    )
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = ep.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isCurrent || focused) FontWeight.Bold else FontWeight.Normal,
                                    ),
                                    color = when {
                                        focused -> MaterialTheme.colorScheme.onPrimary
                                        isCurrent -> MaterialTheme.colorScheme.primary
                                        else -> Color.White
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 快捷功能横排（从左到右：上一集/下一集/倍速/音轨/字幕/画面/帧预览/从头播放）
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (currentIndex > 0) {
                        item { DrawerActionChip(Icons.Outlined.SkipPrevious, "上一集", onPrevEpisode) }
                    }
                    if (currentIndex < episodes.lastIndex) {
                        item { DrawerActionChip(Icons.Outlined.SkipNext, "下一集", onNextEpisode) }
                    }
                    item {
                        DrawerActionChip(
                            icon = Icons.Outlined.Speed,
                            label = if (speed == 1f) "倍速" else "倍速 ${speed}x",
                            onClick = { onOpenPanel(PlayerPanelType.SPEED) },
                        )
                    }
                    item { DrawerActionChip(Icons.Outlined.Audiotrack, "音轨") { onOpenPanel(PlayerPanelType.AUDIO) } }
                    item { DrawerActionChip(Icons.Outlined.Subtitles, "字幕") { onOpenPanel(PlayerPanelType.SUBTITLE) } }
                    item { DrawerActionChip(Icons.Outlined.AspectRatio, "画面") { onOpenPanel(PlayerPanelType.ASPECT) } }
                    item { DrawerActionChip(Icons.Outlined.GridView, "帧预览", onOpenKeyframePreview) }
                    item { DrawerActionChip(Icons.Outlined.Replay, "从头播放", onRestart) }
                }
            }
        }
    }
}

@Composable
private fun DrawerActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = Modifier
            .tvFocusable(
                shape = shape,
                focusedScale = 1.06f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.primary else Color(0xD9202836),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (focused) MaterialTheme.colorScheme.onPrimary else Color.White,
            )
        }
    }
}

@Composable
fun PanelOptionRow(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusable(
                shape = shape,
                isSelected = selected,
                focusedScale = 1.03f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = when {
            focused -> MaterialTheme.colorScheme.primary
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> Color(0x80222B3B)
        },
    ) {
        Text(
            text = (if (selected) "✓ " else "") + text,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal,
            ),
            color = when {
                focused -> MaterialTheme.colorScheme.onPrimary
                selected -> MaterialTheme.colorScheme.primary
                else -> Color.White
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

/** TV 遥控器专属直调行：聚焦后直接按左/右键调节数值，无需移动光标点击小按钮 */
@Composable
fun PanelStepperRow(
    label: String,
    valueText: String,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionLeft -> { onStep(-1); true }
                        Key.DirectionRight -> { onStep(1); true }
                        else -> false
                    }
                } else false
            }
            .tvFocusable(
                shape = shape,
                focusedScale = 1.03f,
                onFocusStateChange = { focused = it },
                onClick = { onStep(1) },
            )
            .clip(shape)
            .clickable { onStep(1) },
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.primary else Color(0x80222B3B),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                ),
                color = if (focused) MaterialTheme.colorScheme.onPrimary else Color.White,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "◀  $valueText  ▶",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun PanelToggleRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    PanelStepperRow(
        label = label,
        valueText = if (checked) "开启" else "关闭",
        onStep = { onToggle() },
    )
}

@Composable
fun SidePanelOverlay(
    panelType: PlayerPanelType?,
    content: @Composable (PlayerPanelType, FocusRequester) -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(panelType) {
        if (panelType != null) {
            delay(50L)
            runCatching { firstFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = panelType != null,
        enter = fadeIn() + slideInHorizontally { it },
        exit = fadeOut() + slideOutHorizontally { it },
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = Color(0xF2121720),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .widthIn(min = 320.dp, max = 380.dp)
                    .fillMaxHeight(),
            ) {
                panelType?.let { type ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 22.dp, vertical = 26.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = type.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (type == PlayerPanelType.SUBTITLE) "上/下选项目 · 左/右直接调节 · 返回回抽屉"
                            else "上/下选择 · 确认生效 · 返回回抽屉",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        content(type, firstFocus)
                    }
                }
            }
        }
    }
}

@Composable
fun AutoNextCountdownBanner(
    countdown: Int,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = countdown > 0,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xEB141A24),
            tonalElevation = 8.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.FastForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "$countdown 秒后播放下一集 · 按确认键立即播放 · 返回键取消",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun LiveClockText() {
    var clockText by remember { mutableStateOf(currentClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = currentClock()
            delay(15_000L)
        }
    }
    Text(
        text = clockText,
        style = MaterialTheme.typography.titleLarge,
        color = Color.White.copy(alpha = 0.92f),
    )
}

private fun currentClock(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
