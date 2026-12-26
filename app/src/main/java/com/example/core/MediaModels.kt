package com.example.core

import android.net.Uri
import androidx.compose.runtime.Immutable

enum class SortMode(val label: String) {
    NATURAL("自然排序"),
    NAME("名称排序"),
    RECENT("最近修改"),
    PROGRESS("观看进度"),
}

enum class ViewMode(val label: String) {
    GRID("网格"),
    LIST("列表"),
}

enum class ThumbMode(val label: String, val description: String) {
    SMART("智能避黑帧", "在 22% / 38% / 55% / 72% 采样，自动跳过片头黑屏与纯色过渡"),
    FAST("快速单帧", "仅采样 25% 位置帧，老旧电视盒子解码更快"),
}

enum class RemoteThumbPolicy(val label: String) {
    OFF("关闭（推荐）"),
    LAN_ONLY("仅局域网"),
    ALL("全部开启"),
}

enum class AspectMode(val label: String) {
    FIT("适应屏幕"),
    ZOOM("裁切铺满"),
    FILL("拉伸铺满"),
}

enum class StorageProtocol(val label: String, val shortLabel: String) {
    AUTO("自动识别 (推荐)", "自动"),
    WEBDAV("WebDAV 协议", "WebDAV"),
    ALIST("Alist / OpenList", "Alist"),
    QUARK_TV("夸克TV扫码", "夸克TV"),
    CLOUD_189_TV("天翼云盘扫码", "天翼TV"),
}

@Immutable
data class StorageAccount(
    val id: String,
    val name: String,
    val serverUrl: String,
    val initialPath: String = "",
    val username: String = "",
    val password: String = "",
    val protocol: StorageProtocol = StorageProtocol.AUTO,
    val addedAt: Long = System.currentTimeMillis(),
    val deviceId: String = "",
    val refreshToken: String = "",
    val queryToken: String = "",
    val quarkLinkMethod: String = "download",
    val cloud189SessionKey: String = "",
    val cloud189SessionSecret: String = "",
    val cloud189FamilySessionKey: String = "",
    val cloud189FamilySessionSecret: String = "",
) {
    /** 组合服务地址与初始路径（无重复斜杠） */
    val normalizedServerUrl: String
        get() = serverUrl.trim().let { raw ->
            if (raw.isEmpty()) ""
            else if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw.trimEnd('/')
            else "http://${raw.trimEnd('/')}"
        }

    val normalizedInitialPath: String
        get() {
            val p = initialPath.trim().replace('\\', '/').trim('/')
            return if (p.isEmpty()) "" else "/$p"
        }

    val isAlistScheme: Boolean
        get() = protocol == StorageProtocol.ALIST

    val isQuarkTv: Boolean
        get() = protocol == StorageProtocol.QUARK_TV

    val isCloud189Tv: Boolean
        get() = protocol == StorageProtocol.CLOUD_189_TV

    val rootUriString: String
        get() = when {
            isCloud189Tv -> "cloud189://$id/${Cloud189TvClient.NODE_ROOT}"
            isQuarkTv -> "quark://$id/0"
            isAlistScheme -> "alist://$id$normalizedInitialPath"
            else -> {
                val base = normalizedServerUrl
                if (base.isEmpty()) "" else "$base$normalizedInitialPath"
            }
        }
}

@Immutable
data class SavedSource(
    val uriString: String,
    val displayName: String,
    val isSafTree: Boolean,
    val addedAt: Long = System.currentTimeMillis(),
    val accountId: String? = null,
) {
    val uri: Uri get() = Uri.parse(uriString)
    val isCloud189: Boolean
        get() = uriString.startsWith("cloud189://", ignoreCase = true)
    val isQuark: Boolean
        get() = uriString.startsWith("quark://", ignoreCase = true)
    val isAlist: Boolean
        get() = uriString.startsWith("alist://", ignoreCase = true)
    val isWebDav: Boolean
        get() = isCloud189 ||
            isQuark ||
            isAlist ||
            uriString.startsWith("http://", ignoreCase = true) ||
            uriString.startsWith("https://", ignoreCase = true)
}

@Immutable
data class WebDavConfig(
    val url: String,
    val displayName: String,
    val username: String = "",
    val password: String = "",
)

@Immutable
data class MediaEntry(
    val key: String,
    val name: String,
    val uriString: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
    val extension: String = "",
    val isAppStorageRoot: Boolean = false,
    val isSafRoot: Boolean = false,
    val subtitleUris: List<SubtitleEntry> = emptyList(),
    val matchedSubtitleKey: String? = null,
    val remoteThumbUrl: String? = null,
) {
    val uri: Uri get() = Uri.parse(uriString)
}

@Immutable
data class SubtitleEntry(
    val key: String,
    val name: String,
    val uriString: String,
    val extension: String,
) {
    val uri: Uri get() = Uri.parse(uriString)
}

@Immutable
data class PlaybackProgress(
    val key: String,
    val uriString: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val percent: Int,
    val lastPlayedAt: Long,
    val parentUriString: String? = null,
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
    val remoteThumbUrl: String? = null,
)

@Immutable
data class ThumbMeta(
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
)

@Immutable
data class PlayerSettings(
    val speed: Float = 1f,
    val aspectMode: AspectMode = AspectMode.FIT,
    val autoPlayNext: Boolean = true,
    val subSizeSp: Int = 22,
    val subBottomPercent: Int = 8,
    val subBackdrop: Boolean = true,
    val thumbMode: ThumbMode = ThumbMode.SMART,
    val remoteThumbPolicy: RemoteThumbPolicy = RemoteThumbPolicy.OFF,
    val viewMode: ViewMode = ViewMode.GRID,
    val sortMode: SortMode = SortMode.NATURAL,
    val continueWatchingPerFolderOnly: Boolean = true,
)

@Immutable
data class BreadcrumbItem(
    val label: String,
    val uriString: String?,
)

@Immutable
data class PlayerSession(
    val playlist: List<MediaEntry>,
    val startIndex: Int,
    val initialSeekMs: Long? = null,
    val parentUriString: String? = null,
)
