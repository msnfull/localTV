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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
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
import com.example.ui.components.LocalIcons
import com.example.ui.components.ThumbBadge
import com.example.ui.components.rememberVideoThumbnail
import com.example.ui.components.tvFocusable
import com.example.ui.theme.GlassRimCyan
import com.example.ui.theme.IcePrimary
import com.example.ui.theme.WatchedGreen
import com.example.ui.theme.liquidGlassPill
import com.example.ui.theme.liquidGlassSurface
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

enum class GestureHudType {
    BRIGHTNESS,
    VOLUME,
    SPEED_BOOST,
}

data class GestureHudState(
    val type: GestureHudType,
    val fraction: Float = 0f,
    val label: String = "",
)

@Composable
fun GestureHudOverlay(
    state: GestureHudState?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = state != null && state.type == GestureHudType.SPEED_BOOST,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            state?.let { hud ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 42.dp)
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(999.dp),
                            topTint = Color(0x40F0F8FF),
                            midTint = Color(0xBD0B1A2E),
                            bottomTint = Color(0xD806101E),
                            edgeWidth = 1.dp,
                            edgeBrightAlpha = 0.46f,
                            edgeMidAlpha = 0.18f,
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = LocalIcons.FastForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = hud.label,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }

    AnimatedVisibility(
        visible = state != null && state.type != GestureHudType.SPEED_BOOST,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            state?.let { hud ->
                val icon = when (hud.type) {
                    GestureHudType.BRIGHTNESS -> LocalIcons.Brightness
                    GestureHudType.VOLUME -> if (hud.fraction <= 0.001f) LocalIcons.VolumeOff else LocalIcons.VolumeUp
                    GestureHudType.SPEED_BOOST -> LocalIcons.FastForward
                }
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Transparent,
                    modifier = Modifier.liquidGlassSurface(
                        shape = RoundedCornerShape(22.dp),
                        topTint = Color(0x40F0F8FF),
                        midTint = Color(0xBD0B1A2E),
                        bottomTint = Color(0xD806101E),
                        edgeWidth = 1.dp,
                        edgeBrightAlpha = 0.46f,
                        edgeMidAlpha = 0.18f,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Box(
                            modifier = Modifier
                                .width(120.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White.copy(alpha = 0.25f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(hud.fraction.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        Text(
                            text = hud.label,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            modifier = Modifier.widthIn(min = 42.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BufferingIndicatorOverlay(
    visible: Boolean,
    speedText: String?,
    streamLabel: String?,
    showQuarkSwitchHint: Boolean,
    onSwitchToStreaming: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.Transparent,
            modifier = Modifier.liquidGlassSurface(
                shape = RoundedCornerShape(22.dp),
                topTint = Color(0x40F0F8FF),
                midTint = Color(0xBD0B1A2E),
                bottomTint = Color(0xD806101E),
                edgeWidth = 1.dp,
                edgeBrightAlpha = 0.46f,
                edgeMidAlpha = 0.18f,
            ),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = buildString {
                                append("正在缓冲")
                                if (!speedText.isNullOrBlank()) append("  ·  $speedText")
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                        if (!streamLabel.isNullOrBlank()) {
                            Text(
                                text = streamLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                if (showQuarkSwitchHint) {
                    Text(
                        text = "传输偏慢（可能为夸克非会员限速）",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                    if (onSwitchToStreaming != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onSwitchToStreaming),
                        ) {
                            Text(
                                text = "切换转码流畅模式试试",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TouchLockOverlayButton(
    visible: Boolean,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color.Transparent,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .liquidGlassPill(shape = RoundedCornerShape(999.dp), focused = false, highlighted = false)
                .clickable(onClick = onUnlock)
                .testTag("player_unlock_button"),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = LocalIcons.Lock,
                    contentDescription = "解锁屏幕",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "已锁屏 · 点击解锁",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun TouchSeekBar(
    positionMs: Long,
    durationMs: Long,
    seekPreviewTargetMs: Long?,
    onSeekScrub: (Long) -> Unit,
    onSeekCommit: (Long) -> Unit,
    onSeekCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestDuration by rememberUpdatedState(durationMs)
    val latestScrub by rememberUpdatedState(onSeekScrub)
    val latestCommit by rememberUpdatedState(onSeekCommit)
    val latestCancel by rememberUpdatedState(onSeekCancel)
    var dragging by remember { mutableStateOf(false) }

    val activePos = seekPreviewTargetMs ?: positionMs
    val progressFraction = if (durationMs > 0L) (activePos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val dur = latestDuration
                    if (dur > 0L && size.width > 0) {
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestCommit((dur * frac).toLong())
                    }
                }
            }
            .pointerInput(Unit) {
                var lastTarget = 0L
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val dur = latestDuration
                        if (dur > 0L && size.width > 0) {
                            dragging = true
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            lastTarget = (dur * frac).toLong()
                            latestScrub(lastTarget)
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        val dur = latestDuration
                        if (dragging && dur > 0L && size.width > 0) {
                            change.consume()
                            val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            lastTarget = (dur * frac).toLong()
                            latestScrub(lastTarget)
                        }
                    },
                    onDragEnd = {
                        if (dragging) {
                            dragging = false
                            latestCommit(lastTarget)
                        }
                    },
                    onDragCancel = {
                        if (dragging) {
                            dragging = false
                            latestCancel()
                        }
                    },
                )
            }
            .testTag("player_seek_bar"),
        contentAlignment = Alignment.CenterStart,
    ) {
        val barWidthPx = constraints.maxWidth.toFloat()
        val thumbSize = if (dragging || seekPreviewTargetMs != null) 18.dp else 14.dp
        val thumbPx = with(androidx.compose.ui.platform.LocalDensity.current) { thumbSize.toPx() }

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
                    .background(Brush.horizontalGradient(listOf(IcePrimary, GlassRimCyan))),
            )
        }
        if (durationMs > 0L) {
            val rawOffset = (barWidthPx * progressFraction - thumbPx / 2f)
                .coerceIn(0f, (barWidthPx - thumbPx).coerceAtLeast(0f))
            Box(
                modifier = Modifier
                    .offset { IntOffset(rawOffset.roundToInt(), 0) }
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(if (dragging) Color.White else IcePrimary)
                    .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape),
            )
        }
    }
}

@Composable
private fun OsdPillButton(
    label: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Transparent,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .liquidGlassPill(shape = RoundedCornerShape(999.dp), focused = false, highlighted = false)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 38.dp)
                .padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}

/**
 * TV 遥控器 + 触摸双模 OSD 控制栏：
 * - 顶部：返回按钮、标题、集数与实时时钟
 * - 底部：可点击/拖拽的高精度进度条、播放/暂停、上/下集、锁屏、选集、倍速、字幕
 * - 按钮不抢占 D-Pad 焦点，遥控器操作体验保持原样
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
    speedText: String? = null,
    streamLabel: String? = null,
    isQuarkStream: Boolean = false,
    isQuarkStreaming: Boolean = false,
    onToggleQuarkMode: (() -> Unit)? = null,
    onBack: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    onPrevEpisode: () -> Unit = {},
    onNextEpisode: () -> Unit = {},
    onSeekScrub: (Long) -> Unit = {},
    onSeekCommit: (Long) -> Unit = {},
    onSeekCancel: () -> Unit = {},
    onOpenDrawer: () -> Unit = {},
    onOpenPanel: (PlayerPanelType) -> Unit = {},
    onToggleLock: () -> Unit = {},
    onInteraction: () -> Unit = {},
) {
    val activePos = seekPreviewTargetMs ?: positionMs

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 顶部标题与实时时钟 + 返回按钮
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xE6000000), Color.Transparent)))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onInteraction,
                    )
                    .padding(start = 18.dp, end = 32.dp, top = 16.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("player_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White,
                    )
                }
                Spacer(Modifier.width(4.dp))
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
                if (!streamLabel.isNullOrBlank() || !speedText.isNullOrBlank()) {
                    ThumbBadge(
                        text = listOfNotNull(streamLabel, speedText).joinToString(" · "),
                        backgroundColor = Color(0x88202836),
                        contentColor = Color.White,
                    )
                    Spacer(Modifier.width(12.dp))
                }
                LiveClockText()
            }

            // 底部渐变控制栏 + 悬浮预览缩略图
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2000000))))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onInteraction,
                    )
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                AnimatedVisibility(
                    visible = seekPreviewTargetMs != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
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
                                            imageVector = LocalIcons.Movie,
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
                                    text = "${formatTime(activePos)} / ${formatTime(durationMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }

                // 可点击/拖拽进度条（48.dp 触控热区）
                TouchSeekBar(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    seekPreviewTargetMs = seekPreviewTargetMs,
                    onSeekScrub = onSeekScrub,
                    onSeekCommit = onSeekCommit,
                    onSeekCancel = onSeekCancel,
                )

                // 控制按钮行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.testTag("player_play_pause_button"),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) LocalIcons.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    if (episodeIndex > 0) {
                        IconButton(
                            onClick = onPrevEpisode,
                            modifier = Modifier.testTag("player_prev_button"),
                        ) {
                            Icon(
                                imageVector = LocalIcons.SkipPrevious,
                                contentDescription = "上一集",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    if (episodeIndex < episodeCount - 1) {
                        IconButton(
                            onClick = onNextEpisode,
                            modifier = Modifier.testTag("player_next_button"),
                        ) {
                            Icon(
                                imageVector = LocalIcons.SkipNext,
                                contentDescription = "下一集",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }

                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${formatTime(activePos)} / ${formatTime(durationMs)}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                        maxLines = 1,
                    )
                    if (speed != 1f) {
                        Spacer(Modifier.width(8.dp))
                        ThumbBadge(
                            text = "${speed}x",
                            backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isQuarkStream && onToggleQuarkMode != null) {
                            OsdPillButton(
                                label = if (isQuarkStreaming) "切原画" else "切流畅",
                                icon = LocalIcons.Cloud,
                                onClick = onToggleQuarkMode,
                                modifier = Modifier.testTag("player_quark_mode_button"),
                            )
                        }
                        OsdPillButton(
                            label = "锁屏",
                            icon = LocalIcons.LockOpen,
                            onClick = onToggleLock,
                            modifier = Modifier.testTag("player_lock_button"),
                        )
                        OsdPillButton(
                            label = if (episodeCount > 1) "选集" else "功能",
                            icon = LocalIcons.GridView,
                            onClick = onOpenDrawer,
                            modifier = Modifier.testTag("player_drawer_button"),
                        )
                        OsdPillButton(
                            label = if (speed == 1f) "倍速" else "${speed}x",
                            icon = LocalIcons.Speed,
                            onClick = { onOpenPanel(PlayerPanelType.SPEED) },
                            modifier = Modifier.testTag("player_speed_button"),
                        )
                        OsdPillButton(
                            label = "字幕",
                            icon = LocalIcons.Subtitles,
                            onClick = { onOpenPanel(PlayerPanelType.SUBTITLE) },
                            modifier = Modifier.testTag("player_subtitle_button"),
                        )
                    }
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
    onDismiss: () -> Unit = {},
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
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            // 顶部标题与时钟
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 36.dp, top = 16.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("drawer_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "关闭选集",
                        tint = Color.White,
                    )
                }
                Spacer(Modifier.width(4.dp))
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
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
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
                                                imageVector = LocalIcons.Movie,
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
                        item { DrawerActionChip(LocalIcons.SkipPrevious, "上一集", onPrevEpisode) }
                    }
                    if (currentIndex < episodes.lastIndex) {
                        item { DrawerActionChip(LocalIcons.SkipNext, "下一集", onNextEpisode) }
                    }
                    item {
                        DrawerActionChip(
                            icon = LocalIcons.Speed,
                            label = if (speed == 1f) "倍速" else "倍速 ${speed}x",
                            onClick = { onOpenPanel(PlayerPanelType.SPEED) },
                        )
                    }
                    item { DrawerActionChip(LocalIcons.Audiotrack, "音轨") { onOpenPanel(PlayerPanelType.AUDIO) } }
                    item { DrawerActionChip(LocalIcons.Subtitles, "字幕") { onOpenPanel(PlayerPanelType.SUBTITLE) } }
                    item { DrawerActionChip(LocalIcons.AspectRatio, "画面") { onOpenPanel(PlayerPanelType.ASPECT) } }
                    item { DrawerActionChip(LocalIcons.GridView, "帧预览", onOpenKeyframePreview) }
                    item { DrawerActionChip(LocalIcons.Replay, "从头播放", onRestart) }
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
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .tvFocusable(
                shape = shape,
                focusedScale = 1.06f,
                borderWidth = 1.8.dp,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .liquidGlassPill(shape = shape, focused = focused, highlighted = false)
            .clickable(onClick = onClick),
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
    onDismiss: () -> Unit = {},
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x55000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            Surface(
                color = Color.Transparent,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .widthIn(min = 320.dp, max = 380.dp)
                    .fillMaxHeight()
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                        topTint = Color(0x3CF0F8FF),
                        midTint = Color(0xD40C1B30),
                        bottomTint = Color(0xEC06101E),
                        edgeWidth = 1.dp,
                        edgeBrightAlpha = 0.44f,
                        edgeMidAlpha = 0.16f,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                panelType?.let { type ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 22.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("panel_close_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "关闭面板",
                                    tint = Color.White,
                                )
                            }
                            Text(
                                text = type.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = if (type == PlayerPanelType.SUBTITLE) "点击或左右键直接调节 · 点击空白处关闭"
                            else "点击选择生效 · 点击空白处关闭",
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
    onPlayNextNow: () -> Unit = {},
    onCancel: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = countdown > 0,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color.Transparent,
            modifier = Modifier
                .liquidGlassSurface(
                    shape = RoundedCornerShape(999.dp),
                    topTint = Color(0x40F0F8FF),
                    midTint = Color(0xC90B1A2E),
                    bottomTint = Color(0xE006101E),
                    edgeWidth = 1.dp,
                    edgeBrightAlpha = 0.48f,
                    edgeMidAlpha = 0.18f,
                )
                .clickable(onClick = onPlayNextNow),
        ) {
            Row(
                modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = LocalIcons.FastForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "$countdown 秒后播放下一集 · 点击立即播放",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0x44FFFFFF),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onCancel),
                ) {
                    Text(
                        text = "取消",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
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
