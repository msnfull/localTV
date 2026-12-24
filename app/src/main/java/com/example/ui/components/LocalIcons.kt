package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 极轻量内置矢量图标集，替代体积达 ~35MB dex 的 material-icons-extended，大幅瘦身 APK。
 */
object LocalIcons {

    val Shield: ImageVector by lazy {
        simpleVector("Shield") {
            moveTo(12f, 2f); lineTo(4f, 5f); verticalLineTo(11.09f)
            curveTo(4f, 16.14f, 7.41f, 20.85f, 12f, 22f)
            curveTo(16.59f, 20.85f, 20f, 16.14f, 20f, 11.09f)
            verticalLineTo(5f); close()
            moveTo(18f, 11.09f)
            curveTo(18f, 15.09f, 15.45f, 18.79f, 12f, 19.92f)
            curveTo(8.55f, 18.79f, 6f, 15.1f, 6f, 11.09f)
            verticalLineTo(6.39f); lineTo(12f, 4.14f); lineTo(18f, 6.39f); close()
            moveTo(10.6f, 15.5f); lineTo(7.4f, 12.3f); lineTo(8.8f, 10.9f)
            lineTo(10.6f, 12.7f); lineTo(15.2f, 8.1f); lineTo(16.6f, 9.5f); close()
        }
    }

    val Folder: ImageVector by lazy {
        simpleVector("Folder") {
            moveTo(10f, 4f); lineTo(4f, 4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f)
            verticalLineTo(18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
            horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            verticalLineTo(8f)
            curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f)
            horizontalLineTo(12f); close()
            moveTo(4f, 6f); lineTo(9.17f, 6f); lineTo(11.17f, 8f); horizontalLineTo(20f)
            verticalLineTo(18f); horizontalLineTo(4f); close()
        }
    }

    val FolderOpen: ImageVector by lazy {
        simpleVector("FolderOpen") {
            moveTo(20f, 6f); horizontalLineTo(12f); lineTo(10f, 4f); horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2.01f, 4.9f, 2.01f, 6f); lineTo(2f, 18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f); horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(8f)
            curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f); close()
            moveTo(20f, 18f); horizontalLineTo(4f); verticalLineTo(8f); horizontalLineTo(20f); close()
        }
    }

    val CreateNewFolder: ImageVector by lazy {
        simpleVector("CreateNewFolder") {
            moveTo(20f, 6f); horizontalLineTo(12f); lineTo(10f, 4f); horizontalLineTo(4f)
            curveTo(2.89f, 4f, 2.01f, 4.89f, 2.01f, 6f); lineTo(2f, 18f)
            curveTo(2f, 19.11f, 2.89f, 20f, 4f, 20f); horizontalLineTo(20f)
            curveTo(21.11f, 20f, 22f, 19.11f, 22f, 18f); verticalLineTo(8f)
            curveTo(22f, 6.89f, 21.11f, 6f, 20f, 6f); close()
            moveTo(20f, 18f); horizontalLineTo(4f); verticalLineTo(8f); horizontalLineTo(20f); close()
            moveTo(12f, 14f); horizontalLineTo(14f); verticalLineTo(16f); horizontalLineTo(16f)
            verticalLineTo(14f); horizontalLineTo(18f); verticalLineTo(12f); horizontalLineTo(16f)
            verticalLineTo(10f); horizontalLineTo(14f); verticalLineTo(12f); horizontalLineTo(12f); close()
        }
    }

    val SdStorage: ImageVector by lazy {
        simpleVector("SdStorage") {
            moveTo(18f, 2f); horizontalLineTo(10f); lineTo(4f, 8f); verticalLineTo(20f)
            curveTo(4f, 21.1f, 4.9f, 22f, 6f, 22f); horizontalLineTo(18f)
            curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f); verticalLineTo(4f)
            curveTo(20f, 2.9f, 19.1f, 2f, 18f, 2f); close()
            moveTo(18f, 20f); horizontalLineTo(6f); verticalLineTo(8.83f); lineTo(10.83f, 4f); horizontalLineTo(18f); close()
            moveTo(9f, 7f); horizontalLineTo(11f); verticalLineTo(11f); horizontalLineTo(9f); close()
            moveTo(12f, 7f); horizontalLineTo(14f); verticalLineTo(11f); horizontalLineTo(12f); close()
            moveTo(15f, 7f); horizontalLineTo(17f); verticalLineTo(11f); horizontalLineTo(15f); close()
        }
    }

    val VideoLibrary: ImageVector by lazy {
        simpleVector("VideoLibrary") {
            moveTo(4f, 6f); horizontalLineTo(2f); verticalLineTo(20f)
            curveTo(2f, 21.1f, 2.9f, 22f, 4f, 22f); horizontalLineTo(18f); verticalLineTo(20f); horizontalLineTo(4f); close()
            moveTo(20f, 2f); horizontalLineTo(8f)
            curveTo(6.9f, 2f, 6f, 2.9f, 6f, 4f); verticalLineTo(16f)
            curveTo(6f, 17.1f, 6.9f, 18f, 8f, 18f); horizontalLineTo(20f)
            curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f); verticalLineTo(4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f); close()
            moveTo(20f, 16f); horizontalLineTo(8f); verticalLineTo(4f); horizontalLineTo(20f); close()
            moveTo(12f, 5.5f); verticalLineTo(14.5f); lineTo(18f, 10f); close()
        }
    }

    val Movie: ImageVector by lazy {
        simpleVector("Movie") {
            moveTo(18f, 4f); lineTo(20f, 8f); horizontalLineTo(17f); lineTo(15f, 4f); horizontalLineTo(13f)
            lineTo(15f, 8f); horizontalLineTo(12f); lineTo(10f, 4f); horizontalLineTo(8f)
            lineTo(10f, 8f); horizontalLineTo(7f); lineTo(5f, 4f); horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f); verticalLineTo(18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f); horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(4f); close()
            moveTo(20f, 18f); horizontalLineTo(4f); verticalLineTo(10f); horizontalLineTo(20f); close()
        }
    }

    val GridView: ImageVector by lazy {
        simpleVector("GridView") {
            moveTo(3f, 3f); horizontalLineTo(11f); verticalLineTo(11f); horizontalLineTo(3f); close()
            moveTo(5f, 5f); verticalLineTo(9f); horizontalLineTo(9f); verticalLineTo(5f); close()
            moveTo(13f, 3f); horizontalLineTo(21f); verticalLineTo(11f); horizontalLineTo(13f); close()
            moveTo(15f, 5f); verticalLineTo(9f); horizontalLineTo(19f); verticalLineTo(5f); close()
            moveTo(3f, 13f); horizontalLineTo(11f); verticalLineTo(21f); horizontalLineTo(3f); close()
            moveTo(5f, 15f); verticalLineTo(19f); horizontalLineTo(9f); verticalLineTo(15f); close()
            moveTo(13f, 13f); horizontalLineTo(21f); verticalLineTo(21f); horizontalLineTo(13f); close()
            moveTo(15f, 15f); verticalLineTo(19f); horizontalLineTo(19f); verticalLineTo(15f); close()
        }
    }

    val ViewList: ImageVector by lazy {
        simpleVector("ViewList") {
            moveTo(3f, 5f); horizontalLineTo(21f); verticalLineTo(9f); horizontalLineTo(3f); close()
            moveTo(3f, 10f); horizontalLineTo(21f); verticalLineTo(14f); horizontalLineTo(3f); close()
            moveTo(3f, 15f); horizontalLineTo(21f); verticalLineTo(19f); horizontalLineTo(3f); close()
        }
    }

    val Sort: ImageVector by lazy {
        simpleVector("Sort") {
            moveTo(3f, 18f); horizontalLineTo(9f); verticalLineTo(16f); horizontalLineTo(3f); close()
            moveTo(3f, 6f); verticalLineTo(8f); horizontalLineTo(21f); verticalLineTo(6f); close()
            moveTo(3f, 13f); horizontalLineTo(15f); verticalLineTo(11f); horizontalLineTo(3f); close()
        }
    }

    val Subtitles: ImageVector by lazy {
        simpleVector("Subtitles") {
            moveTo(20f, 4f); horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f); verticalLineTo(18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f); horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(6f)
            curveTo(22f, 4.9f, 21.1f, 4f, 20f, 4f); close()
            moveTo(20f, 18f); horizontalLineTo(4f); verticalLineTo(6f); horizontalLineTo(20f); close()
            moveTo(6f, 10f); horizontalLineTo(8f); verticalLineTo(12f); horizontalLineTo(6f); close()
            moveTo(6f, 14f); horizontalLineTo(14f); verticalLineTo(16f); horizontalLineTo(6f); close()
            moveTo(16f, 14f); horizontalLineTo(18f); verticalLineTo(16f); horizontalLineTo(16f); close()
            moveTo(10f, 10f); horizontalLineTo(18f); verticalLineTo(12f); horizontalLineTo(10f); close()
        }
    }

    val SkipPrevious: ImageVector by lazy {
        simpleVector("SkipPrevious") {
            moveTo(6f, 6f); horizontalLineTo(8f); verticalLineTo(18f); horizontalLineTo(6f); close()
            moveTo(9.5f, 12f); lineTo(18f, 18f); verticalLineTo(6f); close()
        }
    }

    val SkipNext: ImageVector by lazy {
        simpleVector("SkipNext") {
            moveTo(6f, 18f); lineTo(14.5f, 12f); lineTo(6f, 6f); close()
            moveTo(16f, 6f); horizontalLineTo(18f); verticalLineTo(18f); horizontalLineTo(16f); close()
        }
    }

    val Speed: ImageVector by lazy {
        simpleVector("Speed") {
            moveTo(20.38f, 8.57f); lineTo(19.15f, 10.42f)
            curveTo(19.7f, 11.49f, 20f, 12.71f, 20f, 14f)
            curveTo(20f, 15.13f, 19.76f, 16.21f, 19.33f, 17.18f)
            lineTo(20.82f, 18.67f)
            curveTo(21.56f, 17.28f, 22f, 15.69f, 22f, 14f)
            curveTo(22f, 12.01f, 21.41f, 10.15f, 20.38f, 8.57f); close()
            moveTo(12f, 4f)
            curveTo(6.48f, 4f, 2f, 8.48f, 2f, 14f)
            curveTo(2f, 15.69f, 2.44f, 17.28f, 3.18f, 18.67f)
            lineTo(4.67f, 17.18f)
            curveTo(4.24f, 16.21f, 4f, 15.13f, 4f, 14f)
            curveTo(4f, 9.58f, 7.58f, 6f, 12f, 6f)
            curveTo(13.29f, 6f, 14.51f, 6.3f, 15.58f, 6.85f)
            lineTo(17.43f, 5.62f)
            curveTo(15.85f, 4.59f, 13.99f, 4f, 12f, 4f); close()
            moveTo(15.95f, 8.05f); lineTo(10.59f, 13.41f)
            curveTo(10.22f, 13.78f, 10f, 14.29f, 10f, 14.83f)
            curveTo(10f, 15.93f, 10.9f, 16.83f, 12f, 16.83f)
            curveTo(12.54f, 16.83f, 13.05f, 16.61f, 13.41f, 16.24f)
            lineTo(18.78f, 10.88f); close()
        }
    }

    val Audiotrack: ImageVector by lazy {
        simpleVector("Audiotrack") {
            moveTo(12f, 3f); verticalLineTo(13.55f)
            curveTo(11.41f, 13.21f, 10.73f, 13f, 10f, 13f)
            curveTo(7.79f, 13f, 6f, 14.79f, 6f, 17f)
            curveTo(6f, 19.21f, 7.79f, 21f, 10f, 21f)
            curveTo(12.21f, 21f, 14f, 19.21f, 14f, 17f)
            verticalLineTo(7f); horizontalLineTo(18f); verticalLineTo(3f); close()
        }
    }

    val AspectRatio: ImageVector by lazy {
        simpleVector("AspectRatio") {
            moveTo(19f, 12f); horizontalLineTo(17f); verticalLineTo(15f); horizontalLineTo(14f); verticalLineTo(17f); horizontalLineTo(19f); close()
            moveTo(7f, 9f); horizontalLineTo(10f); verticalLineTo(7f); horizontalLineTo(5f); verticalLineTo(12f); horizontalLineTo(7f); close()
            moveTo(21f, 3f); horizontalLineTo(3f)
            curveTo(1.9f, 3f, 1f, 3.9f, 1f, 5f); verticalLineTo(19f)
            curveTo(1f, 20.1f, 1.9f, 21f, 3f, 21f); horizontalLineTo(21f)
            curveTo(22.1f, 21f, 23f, 20.1f, 23f, 19f); verticalLineTo(5f)
            curveTo(23f, 3.9f, 22.1f, 3f, 21f, 3f); close()
            moveTo(21f, 19f); horizontalLineTo(3f); verticalLineTo(5f); horizontalLineTo(21f); close()
        }
    }

    val Replay: ImageVector by lazy {
        simpleVector("Replay") {
            moveTo(12f, 5f); verticalLineTo(1f); lineTo(7f, 6f); lineTo(12f, 11f); verticalLineTo(7f)
            curveTo(15.31f, 7f, 18f, 9.69f, 18f, 13f)
            curveTo(18f, 16.31f, 15.31f, 19f, 12f, 19f)
            curveTo(8.69f, 19f, 6f, 16.31f, 6f, 13f)
            horizontalLineTo(4f)
            curveTo(4f, 17.42f, 7.58f, 21f, 12f, 21f)
            curveTo(16.42f, 21f, 20f, 17.42f, 20f, 13f)
            curveTo(20f, 8.58f, 16.42f, 5f, 12f, 5f); close()
        }
    }

    val FastForward: ImageVector by lazy {
        simpleVector("FastForward") {
            moveTo(4f, 18f); lineTo(12.5f, 12f); lineTo(4f, 6f); close()
            moveTo(13f, 6f); verticalLineTo(18f); lineTo(21.5f, 12f); close()
        }
    }

    val DeleteSweep: ImageVector by lazy {
        simpleVector("DeleteSweep") {
            moveTo(15f, 16f); horizontalLineTo(19f); verticalLineTo(18f); horizontalLineTo(15f); close()
            moveTo(15f, 8f); horizontalLineTo(22f); verticalLineTo(10f); horizontalLineTo(15f); close()
            moveTo(15f, 12f); horizontalLineTo(21f); verticalLineTo(14f); horizontalLineTo(15f); close()
            moveTo(3f, 18f); curveTo(3f, 19.1f, 3.9f, 20f, 5f, 20f); horizontalLineTo(11f)
            curveTo(12.1f, 20f, 13f, 19.1f, 13f, 18f); verticalLineTo(8f); horizontalLineTo(3f); close()
            moveTo(14f, 5f); horizontalLineTo(11f); lineTo(10f, 4f); horizontalLineTo(6f)
            lineTo(5f, 5f); horizontalLineTo(2f); verticalLineTo(7f); horizontalLineTo(14f); close()
        }
    }

    val Tv: ImageVector by lazy {
        simpleVector("Tv") {
            moveTo(21f, 3f); horizontalLineTo(3f)
            curveTo(1.9f, 3f, 1f, 3.9f, 1f, 5f); verticalLineTo(17f)
            curveTo(1f, 18.1f, 1.9f, 19f, 3f, 19f); horizontalLineTo(8f); verticalLineTo(21f); horizontalLineTo(16f); verticalLineTo(19f); horizontalLineTo(21f)
            curveTo(22.1f, 19f, 22.99f, 18.1f, 22.99f, 17f); lineTo(23f, 5f)
            curveTo(23f, 3.9f, 22.1f, 3f, 21f, 3f); close()
            moveTo(21f, 17f); horizontalLineTo(3f); verticalLineTo(5f); horizontalLineTo(21f); close()
        }
    }

    val Cloud: ImageVector by lazy {
        simpleVector("Cloud") {
            moveTo(19.35f, 10.04f)
            curveTo(18.67f, 6.59f, 15.64f, 4f, 12f, 4f)
            curveTo(9.11f, 4f, 6.6f, 5.64f, 5.35f, 8.04f)
            curveTo(2.34f, 8.36f, 0f, 10.91f, 0f, 14f)
            curveTo(0f, 17.31f, 2.69f, 20f, 6f, 20f)
            horizontalLineTo(19f)
            curveTo(21.76f, 20f, 24f, 17.76f, 24f, 15f)
            curveTo(24f, 12.36f, 21.95f, 10.22f, 19.35f, 10.04f); close()
            moveTo(19f, 18f); horizontalLineTo(6f)
            curveTo(3.79f, 18f, 2f, 16.21f, 2f, 14f)
            curveTo(2f, 11.95f, 3.53f, 10.24f, 5.56f, 10.03f)
            lineTo(6.63f, 9.92f); lineTo(7.13f, 8.97f)
            curveTo(8.08f, 7.14f, 9.94f, 6f, 12f, 6f)
            curveTo(14.62f, 6f, 16.88f, 7.86f, 17.39f, 10.43f)
            lineTo(17.69f, 11.93f); lineTo(19.22f, 12.04f)
            curveTo(20.78f, 12.14f, 22f, 13.45f, 22f, 15f)
            curveTo(22f, 16.65f, 20.65f, 18f, 19f, 18f); close()
        }
    }

    private fun simpleVector(
        name: String,
        builder: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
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
