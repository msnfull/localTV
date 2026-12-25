package com.example.ui.theme

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * 参照 pengchujin/aerial-tv 的 Liquid Glass 材质与动态景深背景系统：
 * - 首页展示高清航拍微光壁纸（低开销预烘焙高斯模糊层用于文件夹/弹窗背景切换，兼容 API 24+ 电视盒子）
 * - 玻璃表面使用「多段斜向磨砂高光填充 + 顶部微亮折射边 + 方向性玻璃描边」
 */
@Composable
fun AerialAmbientBackground(
    useBlurredLayer: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier = modifier.fillMaxSize().background(GlassBackground)) {
        Crossfade(
            targetState = useBlurredLayer,
            animationSpec = tween(durationMillis = 360),
            label = "aerial_backdrop_crossfade",
        ) { blurred ->
            Image(
                painter = painterResource(
                    id = if (blurred) R.drawable.aerial_glass_backdrop_blur
                    else R.drawable.aerial_glass_backdrop
                ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 顶部柔和微光与底部渐暗暗角，确保液态玻璃文字与卡片高对比可读
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0x52040914),
                        0.32f to Color(0x28061020),
                        0.72f to Color(0x66060D19),
                        1f to Color(0xB8040A14),
                    )
                )
        )
        content()
    }
}

/**
 * 液态玻璃面板修饰符（对应 Aerial TV `LiquidGlass.drawGlassEdge`）：
 * 适用于首页货架底板、顶部浮动胶囊栏、设置/存储/扫码弹窗与播放器控制面板。
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(22.dp),
    topTint: Color = Color(0x36FFFFFF),
    midTint: Color = Color(0x9C0E1B2F),
    bottomTint: Color = Color(0xB8091322),
    edgeWidth: Dp = 1.dp,
    edgeBrightAlpha: Float = 0.42f,
    edgeMidAlpha: Float = 0.16f,
): Modifier = this
    .clip(shape)
    .background(
        brush = Brush.linearGradient(
            0f to topTint,
            0.28f to midTint,
            1f to bottomTint,
        ),
        shape = shape,
    )
    .drawBehind {
        // 顶部极细斜向玻璃内高光折射
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.10f),
                0.22f to Color.Transparent,
            )
        )
    }
    .border(
        width = edgeWidth,
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color.White.copy(alpha = edgeBrightAlpha),
                0.35f to GlassRimCyan.copy(alpha = edgeMidAlpha),
                0.75f to Color.White.copy(alpha = edgeMidAlpha * 0.55f),
                1f to Color.White.copy(alpha = edgeBrightAlpha * 0.42f),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        ),
        shape = shape,
    )

/**
 * 轻量级液态玻璃货架底板（首页「继续观看」专用）：
 * 让航拍壁纸从大圆角磨砂底板后柔和透出，并带有清晰顶边光泽。
 */
fun Modifier.liquidGlassShelf(
    shape: Shape = RoundedCornerShape(24.dp),
): Modifier = liquidGlassSurface(
    shape = shape,
    topTint = Color(0x28E2F2FF),
    midTint = Color(0x6E0E1D34),
    bottomTint = Color(0x88081426),
    edgeWidth = 1.dp,
    edgeBrightAlpha = 0.36f,
    edgeMidAlpha = 0.14f,
)

/**
 * 液态玻璃胶囊（顶部按钮 / 状态角标 / 播放 OSD 按钮）。
 */
fun Modifier.liquidGlassPill(
    shape: Shape = RoundedCornerShape(999.dp),
    focused: Boolean = false,
    highlighted: Boolean = false,
): Modifier = this
    .clip(shape)
    .background(
        brush = when {
            focused -> Brush.linearGradient(
                listOf(Color(0xF5F0FAFF), Color(0xE8BCEBFF))
            )
            highlighted -> Brush.linearGradient(
                listOf(Color(0x6E64D2FF), Color(0x521C5882))
            )
            else -> Brush.linearGradient(
                listOf(Color(0x36FFFFFF), Color(0x6B0F1E33))
            )
        },
        shape = shape,
    )
    .border(
        width = if (focused) 1.5.dp else 0.9.dp,
        brush = Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (focused) 0.95f else 0.38f),
                GlassRimCyan.copy(alpha = if (focused) 0.72f else 0.16f),
                Color.White.copy(alpha = if (focused) 0.45f else 0.10f),
            )
        ),
        shape = shape,
    )
