package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.ui.theme.GlassRimCyan

/**
 * Aerial TV Liquid Glass — TV 遥控器 D-Pad 焦点核心修饰符：
 * - 聚焦时以无回弹阻尼弹簧平滑抬升、提高 zIndex 防裁切
 * - 使用顶部高光纯白 → 冰川青 → 柔和半透白的方向性镜面玻璃描边
 * - 精准支持短按确认 (OK/Enter)、长按确认与菜单键 (MENU/INFO) 触发次级操作
 */
fun Modifier.tvFocusable(
    shape: Shape = RoundedCornerShape(16.dp),
    focusedScale: Float = 1.045f,
    borderWidth: Dp = 2.25.dp,
    focusedColor: Color? = null,
    isSelected: Boolean = false,
    onFocused: (() -> Unit)? = null,
    onFocusStateChange: ((Boolean) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onMenuOrLongPress: (() -> Unit)? = null,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    var longPressHandled by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "tv_focus_scale",
    )
    val accent = focusedColor ?: MaterialTheme.colorScheme.primary
    val borderBrush: Brush = when {
        focused && focusedColor == null -> Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color.White.copy(alpha = 0.98f),
                0.36f to GlassRimCyan.copy(alpha = 0.95f),
                0.72f to Color.White.copy(alpha = 0.72f),
                1f to GlassRimCyan.copy(alpha = 0.85f),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
        focused -> Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.94f), accent, Color.White.copy(alpha = 0.70f))
        )
        isSelected -> Brush.linearGradient(
            listOf(accent.copy(alpha = 0.78f), Color.White.copy(alpha = 0.34f))
        )
        else -> SolidColor(Color.Transparent)
    }
    val actualWidth = when {
        focused -> borderWidth
        isSelected -> 1.4.dp
        else -> 0.dp
    }

    this
        .zIndex(if (focused) 4f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (actualWidth > 0.dp) Modifier.border(actualWidth, borderBrush, shape)
            else Modifier
        )
        .onFocusChanged { state ->
            val nowFocused = state.isFocused || state.hasFocus
            if (nowFocused != focused) {
                focused = nowFocused
                onFocusStateChange?.invoke(nowFocused)
                if (nowFocused) onFocused?.invoke()
            }
        }
        .then(
            if (onClick != null || onMenuOrLongPress != null) {
                Modifier.onKeyEvent { event ->
                    val isOk = event.key == Key.DirectionCenter ||
                        event.key == Key.Enter ||
                        event.key == Key.NumPadEnter
                    val isMenu = event.key == Key.Menu || event.key == Key.Info

                    when {
                        isMenu && onMenuOrLongPress != null -> {
                            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                onMenuOrLongPress()
                            }
                            true
                        }
                        isOk -> {
                            when (event.type) {
                                KeyEventType.KeyDown -> {
                                    val repeat = event.nativeKeyEvent.repeatCount
                                    if (repeat == 0) {
                                        longPressHandled = false
                                    } else if (repeat >= 4 && !longPressHandled && onMenuOrLongPress != null) {
                                        longPressHandled = true
                                        onMenuOrLongPress()
                                    }
                                    true
                                }
                                KeyEventType.KeyUp -> {
                                    if (!longPressHandled) {
                                        onClick?.invoke()
                                    }
                                    longPressHandled = false
                                    true
                                }
                                else -> false
                            }
                        }
                        else -> false
                    }
                }
            } else Modifier
        )
        .focusable()
}

/** 轻量级聚焦高亮（用于按钮/标签） */
fun Modifier.cinemaFocusHighlight(
    shape: Shape = RoundedCornerShape(14.dp),
    focusedScale: Float = 1.04f,
    borderWidth: Dp = 2.5.dp,
    focusedColor: Color? = null,
    isSelected: Boolean = false,
): Modifier = tvFocusable(
    shape = shape,
    focusedScale = focusedScale,
    borderWidth = borderWidth,
    focusedColor = focusedColor,
    isSelected = isSelected,
)
