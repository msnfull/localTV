package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Aerial TV / tvOS 风格极简圆润矢量图标集：
 * - 采用 SF Symbols 式的圆端线条（1.85dp 描边 + Round Cap/Join）与精致实心几何
 * - 替代体积庞大的 material-icons-extended，保持 APK 轻巧
 */
object LocalIcons {

    val Shield: ImageVector by lazy {
        strokeVector("Shield") {
            moveTo(12f, 3f)
            lineTo(5f, 5.8f)
            verticalLineTo(11.4f)
            curveTo(5f, 15.9f, 8.0f, 19.6f, 12f, 21f)
            curveTo(16.0f, 19.6f, 19f, 15.9f, 19f, 11.4f)
            verticalLineTo(5.8f)
            close()
            moveTo(9.2f, 12.1f)
            lineTo(11.1f, 14f)
            lineTo(15f, 9.8f)
        }
    }

    val Folder: ImageVector by lazy {
        strokeVector("Folder") {
            moveTo(3.5f, 7f)
            curveTo(3.5f, 5.6f, 4.6f, 4.5f, 6f, 4.5f)
            horizontalLineTo(9.6f)
            lineTo(11.8f, 7f)
            horizontalLineTo(18f)
            curveTo(19.4f, 7f, 20.5f, 8.1f, 20.5f, 9.5f)
            verticalLineTo(17f)
            curveTo(20.5f, 18.4f, 19.4f, 19.5f, 18f, 19.5f)
            horizontalLineTo(6f)
            curveTo(4.6f, 19.5f, 3.5f, 18.4f, 3.5f, 17f)
            close()
        }
    }

    val FolderOpen: ImageVector by lazy {
        strokeVector("FolderOpen") {
            moveTo(3.5f, 17.5f)
            verticalLineTo(7f)
            curveTo(3.5f, 5.6f, 4.6f, 4.5f, 6f, 4.5f)
            horizontalLineTo(9.4f)
            lineTo(11.6f, 7f)
            horizontalLineTo(17.5f)
            curveTo(18.6f, 7f, 19.5f, 7.9f, 19.5f, 9f)
            verticalLineTo(10.5f)
            moveTo(3.5f, 18f)
            lineTo(5.6f, 12f)
            curveTo(5.9f, 11.1f, 6.8f, 10.5f, 7.7f, 10.5f)
            horizontalLineTo(19.6f)
            curveTo(20.9f, 10.5f, 21.8f, 11.7f, 21.4f, 12.9f)
            lineTo(19.9f, 17.9f)
            curveTo(19.6f, 18.8f, 18.8f, 19.5f, 17.8f, 19.5f)
            horizontalLineTo(5.2f)
            curveTo(4.1f, 19.5f, 3.2f, 18.8f, 3.5f, 18f)
        }
    }

    val CreateNewFolder: ImageVector by lazy {
        strokeVector("CreateNewFolder") {
            moveTo(3.5f, 7f)
            curveTo(3.5f, 5.6f, 4.6f, 4.5f, 6f, 4.5f)
            horizontalLineTo(9.6f)
            lineTo(11.8f, 7f)
            horizontalLineTo(18f)
            curveTo(19.4f, 7f, 20.5f, 8.1f, 20.5f, 9.5f)
            verticalLineTo(17f)
            curveTo(20.5f, 18.4f, 19.4f, 19.5f, 18f, 19.5f)
            horizontalLineTo(6f)
            curveTo(4.6f, 19.5f, 3.5f, 18.4f, 3.5f, 17f)
            close()
            moveTo(12f, 10.5f); verticalLineTo(16f)
            moveTo(9.25f, 13.25f); horizontalLineTo(14.75f)
        }
    }

    val SdStorage: ImageVector by lazy {
        strokeVector("SdStorage") {
            moveTo(9.8f, 3.5f)
            horizontalLineTo(16.8f)
            curveTo(18.1f, 3.5f, 19.2f, 4.6f, 19.2f, 5.9f)
            verticalLineTo(18.1f)
            curveTo(19.2f, 19.4f, 18.1f, 20.5f, 16.8f, 20.5f)
            horizontalLineTo(7.2f)
            curveTo(5.9f, 20.5f, 4.8f, 19.4f, 4.8f, 18.1f)
            verticalLineTo(8.5f)
            close()
            moveTo(9.5f, 7.5f); verticalLineTo(10.5f)
            moveTo(12.5f, 7.5f); verticalLineTo(10.5f)
            moveTo(15.5f, 7.5f); verticalLineTo(10.5f)
        }
    }

    val VideoLibrary: ImageVector by lazy {
        strokeVector("VideoLibrary") {
            moveTo(6.5f, 5.5f)
            curveTo(6.5f, 4.1f, 7.6f, 3f, 9f, 3f)
            horizontalLineTo(18.5f)
            curveTo(19.9f, 3f, 21f, 4.1f, 21f, 5.5f)
            verticalLineTo(14.5f)
            curveTo(21f, 15.9f, 19.9f, 17f, 18.5f, 17f)
            horizontalLineTo(9f)
            curveTo(7.6f, 17f, 6.5f, 15.9f, 6.5f, 14.5f)
            close()
            moveTo(3.5f, 7.5f)
            verticalLineTo(18f)
            curveTo(3.5f, 19.7f, 4.8f, 21f, 6.5f, 21f)
            horizontalLineTo(16.5f)
            moveTo(12f, 7.5f); lineTo(16.5f, 10f); lineTo(12f, 12.5f); close()
        }
    }

    val Movie: ImageVector by lazy {
        strokeVector("Movie") {
            moveTo(5.5f, 4.5f)
            horizontalLineTo(18.5f)
            curveTo(19.9f, 4.5f, 21f, 5.6f, 21f, 7f)
            verticalLineTo(17f)
            curveTo(21f, 18.4f, 19.9f, 19.5f, 18.5f, 19.5f)
            horizontalLineTo(5.5f)
            curveTo(4.1f, 19.5f, 3f, 18.4f, 3f, 17f)
            verticalLineTo(7f)
            curveTo(3f, 5.6f, 4.1f, 4.5f, 5.5f, 4.5f)
            close()
            moveTo(3f, 9f); horizontalLineTo(21f)
            moveTo(8.5f, 4.5f); lineTo(6.5f, 9f)
            moveTo(13.5f, 4.5f); lineTo(11.5f, 9f)
            moveTo(18.5f, 4.5f); lineTo(16.5f, 9f)
        }
    }

    val GridView: ImageVector by lazy {
        strokeVector("GridView") {
            moveTo(5.5f, 4f); horizontalLineTo(8.5f)
            curveTo(9.6f, 4f, 10.5f, 4.9f, 10.5f, 6f); verticalLineTo(8.5f)
            curveTo(10.5f, 9.6f, 9.6f, 10.5f, 8.5f, 10.5f); horizontalLineTo(5.5f)
            curveTo(4.4f, 10.5f, 3.5f, 9.6f, 3.5f, 8.5f); verticalLineTo(6f)
            curveTo(3.5f, 4.9f, 4.4f, 4f, 5.5f, 4f); close()

            moveTo(15.5f, 4f); horizontalLineTo(18.5f)
            curveTo(19.6f, 4f, 20.5f, 4.9f, 20.5f, 6f); verticalLineTo(8.5f)
            curveTo(20.5f, 9.6f, 19.6f, 10.5f, 18.5f, 10.5f); horizontalLineTo(15.5f)
            curveTo(14.4f, 10.5f, 13.5f, 9.6f, 13.5f, 8.5f); verticalLineTo(6f)
            curveTo(13.5f, 4.9f, 14.4f, 4f, 15.5f, 4f); close()

            moveTo(5.5f, 13.5f); horizontalLineTo(8.5f)
            curveTo(9.6f, 13.5f, 10.5f, 14.4f, 10.5f, 15.5f); verticalLineTo(18.5f)
            curveTo(10.5f, 19.6f, 9.6f, 20.5f, 8.5f, 20.5f); horizontalLineTo(5.5f)
            curveTo(4.4f, 20.5f, 3.5f, 19.6f, 3.5f, 18.5f); verticalLineTo(15.5f)
            curveTo(3.5f, 14.4f, 4.4f, 13.5f, 5.5f, 13.5f); close()

            moveTo(15.5f, 13.5f); horizontalLineTo(18.5f)
            curveTo(19.6f, 13.5f, 20.5f, 14.4f, 20.5f, 15.5f); verticalLineTo(18.5f)
            curveTo(20.5f, 19.6f, 19.6f, 20.5f, 18.5f, 20.5f); horizontalLineTo(15.5f)
            curveTo(14.4f, 20.5f, 13.5f, 19.6f, 13.5f, 18.5f); verticalLineTo(15.5f)
            curveTo(13.5f, 14.4f, 14.4f, 13.5f, 15.5f, 13.5f); close()
        }
    }

    val ViewList: ImageVector by lazy {
        strokeVector("ViewList") {
            moveTo(8f, 6.5f); horizontalLineTo(20f)
            moveTo(8f, 12f); horizontalLineTo(20f)
            moveTo(8f, 17.5f); horizontalLineTo(20f)
            moveTo(4f, 6.5f); horizontalLineTo(4.4f)
            moveTo(4f, 12f); horizontalLineTo(4.4f)
            moveTo(4f, 17.5f); horizontalLineTo(4.4f)
        }
    }

    val Sort: ImageVector by lazy {
        strokeVector("Sort") {
            moveTo(4f, 7f); horizontalLineTo(20f)
            moveTo(6.5f, 12f); horizontalLineTo(17.5f)
            moveTo(9.5f, 17f); horizontalLineTo(14.5f)
        }
    }

    val Subtitles: ImageVector by lazy {
        strokeVector("Subtitles") {
            moveTo(5.5f, 5f); horizontalLineTo(18.5f)
            curveTo(19.9f, 5f, 21f, 6.1f, 21f, 7.5f); verticalLineTo(16.5f)
            curveTo(21f, 17.9f, 19.9f, 19f, 18.5f, 19f); horizontalLineTo(5.5f)
            curveTo(4.1f, 19f, 3f, 17.9f, 3f, 16.5f); verticalLineTo(7.5f)
            curveTo(3f, 6.1f, 4.1f, 5f, 5.5f, 5f); close()
            moveTo(6.8f, 12f); horizontalLineTo(10.5f)
            moveTo(13.2f, 12f); horizontalLineTo(17.2f)
            moveTo(6.8f, 15.2f); horizontalLineTo(13.5f)
            moveTo(15.8f, 15.2f); horizontalLineTo(17.2f)
        }
    }

    val SkipPrevious: ImageVector by lazy {
        filledVector("SkipPrevious") {
            moveTo(6f, 6f); curveTo(6f, 5.45f, 6.45f, 5f, 7f, 5f)
            curveTo(7.55f, 5f, 8f, 5.45f, 8f, 6f); verticalLineTo(18f)
            curveTo(8f, 18.55f, 7.55f, 19f, 7f, 19f)
            curveTo(6.45f, 19f, 6f, 18.55f, 6f, 18f); close()
            moveTo(10f, 12.8f)
            curveTo(9.4f, 12.4f, 9.4f, 11.6f, 10f, 11.2f)
            lineTo(17.4f, 6.2f)
            curveTo(18.1f, 5.75f, 19f, 6.25f, 19f, 7.05f)
            verticalLineTo(16.95f)
            curveTo(19f, 17.75f, 18.1f, 18.25f, 17.4f, 17.8f); close()
        }
    }

    val SkipNext: ImageVector by lazy {
        filledVector("SkipNext") {
            moveTo(16f, 6f); curveTo(16f, 5.45f, 16.45f, 5f, 17f, 5f)
            curveTo(17.55f, 5f, 18f, 5.45f, 18f, 6f); verticalLineTo(18f)
            curveTo(18f, 18.55f, 17.55f, 19f, 17f, 19f)
            curveTo(16.45f, 19f, 16f, 18.55f, 16f, 18f); close()
            moveTo(14f, 12.8f)
            curveTo(14.6f, 12.4f, 14.6f, 11.6f, 14f, 11.2f)
            lineTo(6.6f, 6.2f)
            curveTo(5.9f, 5.75f, 5f, 6.25f, 5f, 7.05f)
            verticalLineTo(16.95f)
            curveTo(5f, 17.75f, 5.9f, 18.25f, 6.6f, 17.8f); close()
        }
    }

    val Speed: ImageVector by lazy {
        strokeVector("Speed") {
            moveTo(4.6f, 18f)
            curveTo(3.6f, 16.5f, 3f, 14.7f, 3f, 12.8f)
            curveTo(3f, 7.9f, 7f, 4f, 12f, 4f)
            curveTo(17f, 4f, 21f, 7.9f, 21f, 12.8f)
            curveTo(21f, 14.7f, 20.4f, 16.5f, 19.4f, 18f)
            moveTo(12f, 13.8f); lineTo(16.2f, 9.2f)
            moveTo(12f, 15.2f); horizontalLineTo(12.01f)
        }
    }

    val Audiotrack: ImageVector by lazy {
        strokeVector("Audiotrack") {
            moveTo(11f, 17f)
            curveTo(11f, 18.65f, 9.65f, 20f, 8f, 20f)
            curveTo(6.35f, 20f, 5f, 18.65f, 5f, 17f)
            curveTo(5f, 15.35f, 6.35f, 14f, 8f, 14f)
            curveTo(9.65f, 14f, 11f, 15.35f, 11f, 17f); close()
            moveTo(11f, 17f); verticalLineTo(5.5f); lineTo(18.5f, 4f); verticalLineTo(14.5f)
            moveTo(18.5f, 14.5f)
            curveTo(18.5f, 16.15f, 17.15f, 17.5f, 15.5f, 17.5f)
            curveTo(13.85f, 17.5f, 12.5f, 16.15f, 12.5f, 14.5f)
            curveTo(12.5f, 12.85f, 13.85f, 11.5f, 15.5f, 11.5f)
            curveTo(17.15f, 11.5f, 18.5f, 12.85f, 18.5f, 14.5f); close()
        }
    }

    val AspectRatio: ImageVector by lazy {
        strokeVector("AspectRatio") {
            moveTo(5.5f, 5f); horizontalLineTo(18.5f)
            curveTo(19.9f, 5f, 21f, 6.1f, 21f, 7.5f); verticalLineTo(16.5f)
            curveTo(21f, 17.9f, 19.9f, 19f, 18.5f, 19f); horizontalLineTo(5.5f)
            curveTo(4.1f, 19f, 3f, 17.9f, 3f, 16.5f); verticalLineTo(7.5f)
            curveTo(3f, 6.1f, 4.1f, 5f, 5.5f, 5f); close()
            moveTo(6.5f, 11.5f); verticalLineTo(8.5f); horizontalLineTo(9.5f)
            moveTo(17.5f, 12.5f); verticalLineTo(15.5f); horizontalLineTo(14.5f)
        }
    }

    val Replay: ImageVector by lazy {
        strokeVector("Replay") {
            moveTo(5.2f, 11.5f)
            curveTo(5.8f, 7.8f, 8.9f, 5f, 12.7f, 5f)
            curveTo(16.8f, 5f, 20f, 8.3f, 20f, 12.4f)
            curveTo(20f, 16.5f, 16.8f, 19.8f, 12.7f, 19.8f)
            curveTo(9.8f, 19.8f, 7.2f, 18.2f, 6f, 15.8f)
            moveTo(5f, 6.8f); verticalLineTo(11.6f); horizontalLineTo(9.8f)
        }
    }

    val FastForward: ImageVector by lazy {
        filledVector("FastForward") {
            moveTo(3.8f, 6.8f)
            curveTo(3.8f, 6f, 4.7f, 5.5f, 5.4f, 5.95f)
            lineTo(12.2f, 11.15f)
            curveTo(12.8f, 11.55f, 12.8f, 12.45f, 12.2f, 12.85f)
            lineTo(5.4f, 18.05f)
            curveTo(4.7f, 18.5f, 3.8f, 18f, 3.8f, 17.2f); close()

            moveTo(12.2f, 6.8f)
            curveTo(12.2f, 6f, 13.1f, 5.5f, 13.8f, 5.95f)
            lineTo(20.6f, 11.15f)
            curveTo(21.2f, 11.55f, 21.2f, 12.45f, 20.6f, 12.85f)
            lineTo(13.8f, 18.05f)
            curveTo(13.1f, 18.5f, 12.2f, 18f, 12.2f, 17.2f); close()
        }
    }

    val DeleteSweep: ImageVector by lazy {
        strokeVector("DeleteSweep") {
            moveTo(4f, 7.5f); horizontalLineTo(13.5f)
            moveTo(6.5f, 7.5f); verticalLineTo(5.5f)
            curveTo(6.5f, 4.7f, 7.2f, 4f, 8f, 4f); horizontalLineTo(9.5f)
            curveTo(10.3f, 4f, 11f, 4.7f, 11f, 5.5f); verticalLineTo(7.5f)
            moveTo(5.2f, 7.5f); lineTo(5.9f, 18f)
            curveTo(6f, 19.1f, 6.9f, 20f, 8f, 20f); horizontalLineTo(9.5f)
            curveTo(10.6f, 20f, 11.5f, 19.1f, 11.6f, 18f); lineTo(12.3f, 7.5f)
            moveTo(15.5f, 10f); horizontalLineTo(20.5f)
            moveTo(15.5f, 13.8f); horizontalLineTo(19.5f)
            moveTo(15.5f, 17.6f); horizontalLineTo(18f)
        }
    }

    val Tv: ImageVector by lazy {
        strokeVector("Tv") {
            moveTo(5f, 4.5f); horizontalLineTo(19f)
            curveTo(20.4f, 4.5f, 21.5f, 5.6f, 21.5f, 7f); verticalLineTo(15.5f)
            curveTo(21.5f, 16.9f, 20.4f, 18f, 19f, 18f); horizontalLineTo(5f)
            curveTo(3.6f, 18f, 2.5f, 16.9f, 2.5f, 15.5f); verticalLineTo(7f)
            curveTo(2.5f, 5.6f, 3.6f, 4.5f, 5f, 4.5f); close()
            moveTo(8.5f, 20.8f); horizontalLineTo(15.5f)
        }
    }

    val Cloud: ImageVector by lazy {
        strokeVector("Cloud") {
            moveTo(7.2f, 18.5f); horizontalLineTo(17.6f)
            curveTo(19.9f, 18.5f, 21.7f, 16.7f, 21.7f, 14.5f)
            curveTo(21.7f, 12.5f, 20.2f, 10.8f, 18.3f, 10.5f)
            curveTo(17.6f, 7.4f, 14.9f, 5.2f, 11.7f, 5.2f)
            curveTo(8.1f, 5.2f, 5.1f, 8f, 4.9f, 11.6f)
            curveTo(3.3f, 12.2f, 2.3f, 13.7f, 2.3f, 15.3f)
            curveTo(2.3f, 17.1f, 4.5f, 18.5f, 7.2f, 18.5f); close()
        }
    }

    val Pause: ImageVector by lazy {
        filledVector("Pause") {
            moveTo(7.2f, 5.5f); horizontalLineTo(9.8f)
            curveTo(10.5f, 5.5f, 11f, 6f, 11f, 6.7f); verticalLineTo(17.3f)
            curveTo(11f, 18f, 10.5f, 18.5f, 9.8f, 18.5f); horizontalLineTo(7.2f)
            curveTo(6.5f, 18.5f, 6f, 18f, 6f, 17.3f); verticalLineTo(6.7f)
            curveTo(6f, 6f, 6.5f, 5.5f, 7.2f, 5.5f); close()

            moveTo(14.2f, 5.5f); horizontalLineTo(16.8f)
            curveTo(17.5f, 5.5f, 18f, 6f, 18f, 6.7f); verticalLineTo(17.3f)
            curveTo(18f, 18f, 17.5f, 18.5f, 16.8f, 18.5f); horizontalLineTo(14.2f)
            curveTo(13.5f, 18.5f, 13f, 18f, 13f, 17.3f); verticalLineTo(6.7f)
            curveTo(13f, 6f, 13.5f, 5.5f, 14.2f, 5.5f); close()
        }
    }

    val VolumeUp: ImageVector by lazy {
        strokeVector("VolumeUp") {
            moveTo(4f, 9.5f); horizontalLineTo(7.4f); lineTo(12.2f, 5.4f); verticalLineTo(18.6f)
            lineTo(7.4f, 14.5f); horizontalLineTo(4f); close()
            moveTo(15.6f, 9.2f); curveTo(16.8f, 10.6f, 16.8f, 13.4f, 15.6f, 14.8f)
            moveTo(18.4f, 6.8f); curveTo(20.9f, 9.6f, 20.9f, 14.4f, 18.4f, 17.2f)
        }
    }

    val VolumeOff: ImageVector by lazy {
        strokeVector("VolumeOff") {
            moveTo(4f, 9.5f); horizontalLineTo(7.4f); lineTo(12.2f, 5.4f); verticalLineTo(18.6f)
            lineTo(7.4f, 14.5f); horizontalLineTo(4f); close()
            moveTo(15.8f, 9.4f); lineTo(20.4f, 14.6f)
            moveTo(20.4f, 9.4f); lineTo(15.8f, 14.6f)
        }
    }

    val Brightness: ImageVector by lazy {
        strokeVector("Brightness") {
            moveTo(12f, 8f)
            curveTo(14.2f, 8f, 16f, 9.8f, 16f, 12f)
            curveTo(16f, 14.2f, 14.2f, 16f, 12f, 16f)
            curveTo(9.8f, 16f, 8f, 14.2f, 8f, 12f)
            curveTo(8f, 9.8f, 9.8f, 8f, 12f, 8f); close()
            moveTo(12f, 3f); verticalLineTo(4.8f)
            moveTo(12f, 19.2f); verticalLineTo(21f)
            moveTo(3f, 12f); horizontalLineTo(4.8f)
            moveTo(19.2f, 12f); horizontalLineTo(21f)
            moveTo(5.6f, 5.6f); lineTo(6.9f, 6.9f)
            moveTo(17.1f, 17.1f); lineTo(18.4f, 18.4f)
            moveTo(18.4f, 5.6f); lineTo(17.1f, 6.9f)
            moveTo(6.9f, 17.1f); lineTo(5.6f, 18.4f)
        }
    }

    val Lock: ImageVector by lazy {
        strokeVector("Lock") {
            moveTo(7f, 10.5f); horizontalLineTo(17f)
            curveTo(18.4f, 10.5f, 19.5f, 11.6f, 19.5f, 13f); verticalLineTo(18.2f)
            curveTo(19.5f, 19.6f, 18.4f, 20.7f, 17f, 20.7f); horizontalLineTo(7f)
            curveTo(5.6f, 20.7f, 4.5f, 19.6f, 4.5f, 18.2f); verticalLineTo(13f)
            curveTo(4.5f, 11.6f, 5.6f, 10.5f, 7f, 10.5f); close()
            moveTo(8f, 10.5f); verticalLineTo(7.8f)
            curveTo(8f, 5.5f, 9.8f, 3.6f, 12f, 3.6f)
            curveTo(14.2f, 3.6f, 16f, 5.5f, 16f, 7.8f); verticalLineTo(10.5f)
            moveTo(12f, 14.8f); verticalLineTo(16.6f)
        }
    }

    val LockOpen: ImageVector by lazy {
        strokeVector("LockOpen") {
            moveTo(7f, 10.5f); horizontalLineTo(17f)
            curveTo(18.4f, 10.5f, 19.5f, 11.6f, 19.5f, 13f); verticalLineTo(18.2f)
            curveTo(19.5f, 19.6f, 18.4f, 20.7f, 17f, 20.7f); horizontalLineTo(7f)
            curveTo(5.6f, 20.7f, 4.5f, 19.6f, 4.5f, 18.2f); verticalLineTo(13f)
            curveTo(4.5f, 11.6f, 5.6f, 10.5f, 7f, 10.5f); close()
            moveTo(8f, 10.5f); verticalLineTo(7.8f)
            curveTo(8f, 5.5f, 9.8f, 3.6f, 12f, 3.6f)
            curveTo(13.9f, 3.6f, 15.5f, 5.0f, 15.9f, 6.8f)
            moveTo(12f, 14.8f); verticalLineTo(16.6f)
        }
    }

    val Download: ImageVector by lazy {
        strokeVector("Download") {
            moveTo(12f, 4.5f); verticalLineTo(15.2f)
            moveTo(7.5f, 11f); lineTo(12f, 15.5f); lineTo(16.5f, 11f)
            moveTo(5f, 19.5f); horizontalLineTo(19f)
        }
    }

    val Upload: ImageVector by lazy {
        strokeVector("Upload") {
            moveTo(12f, 15.5f); verticalLineTo(4.8f)
            moveTo(7.5f, 9f); lineTo(12f, 4.5f); lineTo(16.5f, 9f)
            moveTo(5f, 19.5f); horizontalLineTo(19f)
        }
    }

    private fun strokeVector(
        name: String,
        strokeWidth: Float = 1.85f,
        builder: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = builder,
        )
    }.build()

    private fun filledVector(
        name: String,
        builder: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.EvenOdd,
            pathBuilder = builder,
        )
    }.build()
}
