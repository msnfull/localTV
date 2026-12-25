package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LocalTvColorScheme = darkColorScheme(
    primary = AmberPrimary,
    onPrimary = OnAmber,
    primaryContainer = AmberContainer,
    onPrimaryContainer = AmberLight,
    secondary = AmberLight,
    onSecondary = OnAmber,
    secondaryContainer = CinemaSurfaceHigh,
    onSecondaryContainer = CinemaTextPrimary,
    tertiary = WatchedGreen,
    background = CinemaBackground,
    onBackground = CinemaTextPrimary,
    surface = CinemaSurface,
    onSurface = CinemaTextPrimary,
    surfaceVariant = CinemaSurfaceVariant,
    onSurfaceVariant = CinemaTextSecondary,
    surfaceContainerLowest = GlassDeepNavy,
    surfaceContainerLow = CinemaSurface,
    surfaceContainer = CinemaSurfaceVariant,
    surfaceContainerHigh = CinemaSurfaceHigh,
    outline = CinemaOutline,
    outlineVariant = GlassEdgeDim,
    error = DangerRed,
)

private val LocalTvShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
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
