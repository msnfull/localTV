package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LocalTvColorScheme = darkColorScheme(
    primary = IcePrimary,
    onPrimary = OnIce,
    primaryContainer = IceContainer,
    onPrimaryContainer = IceLight,
    secondary = GlassRimCyan,
    onSecondary = GlassBackground,
    secondaryContainer = GlassSurfaceFillHigh,
    onSecondaryContainer = GlassTextPrimary,
    tertiary = WatchedGreen,
    background = GlassBackground,
    onBackground = GlassTextPrimary,
    surface = GlassPanel,
    onSurface = GlassTextPrimary,
    surfaceVariant = GlassSurfaceFill,
    onSurfaceVariant = GlassTextSecondary,
    surfaceContainerLowest = GlassDeepNavy,
    surfaceContainerLow = GlassPanel,
    surfaceContainer = GlassSurfaceFill,
    surfaceContainerHigh = GlassSurfaceFillHigh,
    outline = GlassEdgeMid,
    outlineVariant = GlassEdgeDim,
    error = DangerRed,
)

private val LocalTvShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun LocalTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LocalTvColorScheme,
        typography = LocalTvTypography,
        shapes = LocalTvShapes,
        content = content,
    )
}
