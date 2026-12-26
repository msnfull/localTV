package com.example.ui.player

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.concurrent.atomic.AtomicLong
import com.example.core.AspectMode
import com.example.core.LocalStorageRepository
import com.example.core.MediaEntry
import com.example.core.PlaybackProgress
import com.example.core.PlayerSession
import com.example.core.PlayerSettings
import com.example.core.SubtitleCue
import com.example.core.SubtitleEntry
import com.example.core.ThumbnailEngine
import com.example.core.cueTextAt
import com.example.core.decodeText
import com.example.core.formatTime
import com.example.core.parseSubtitles
import com.example.core.resumePosition
import com.example.core.seekStep
import com.example.ui.components.KeyframeStripDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * TV 遥控器 + 触摸双模播放器：
 * - 遥控器：确认播放/暂停，左右加速快进预览，上键进度条，下/菜单键选集抽屉，频道±切集，返回逐层关闭
 * - 触摸手势：单击显隐控制栏，双击左右±10s/中间暂停，长按2倍速，横向拖动快进预览，左侧上下调亮度，右侧上下调音量
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    session: PlayerSession,
    settings: PlayerSettings,
    repository: LocalStorageRepository,
    thumbEngine: ThumbnailEngine,
    progressMap: Map<String, PlaybackProgress>,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onSaveProgress: (PlaybackProgress) -> Unit,
    onThumbSnapshotSaved: (String) -> Unit = {},
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val scope = rememberCoroutineScope()
    val rootFocusRequester = remember { FocusRequester() }

    val episodes = session.playlist
    var currentIndex by remember(session) {
        mutableIntStateOf(session.startIndex.coerceIn(0, (episodes.size - 1).coerceAtLeast(0)))
    }
    val currentEntry: MediaEntry? = episodes.getOrNull(currentIndex)

    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(settings.speed) }
    var aspectMode by remember { mutableStateOf(settings.aspectMode) }
    var subSizeSp by remember { mutableIntStateOf(settings.subSizeSp) }
    var subBottomPercent by remember { mutableIntStateOf(settings.subBottomPercent) }
    var subBackdrop by remember { mutableStateOf(settings.subBackdrop) }
    val latestAutoPlayNext by rememberUpdatedState(settings.autoPlayNext)
    val latestOnSaveProgress by rememberUpdatedState(onSaveProgress)
    val latestSession by rememberUpdatedState(session)

    var showOsd by remember { mutableStateOf(false) }
    var showDrawer by remember { mutableStateOf(false) }
    var activePanel by remember { mutableStateOf<PlayerPanelType?>(null) }
    var panelOpenedFromDrawer by remember { mutableStateOf(false) }
    var showKeyframeDialog by remember { mutableStateOf(false) }

    // 触摸锁屏与手势指示状态
    var touchLocked by remember { mutableStateOf(false) }
    var showLockButton by remember { mutableStateOf(false) }
    var hideLockBtnJob by remember { mutableStateOf<Job?>(null) }
    var gestureHud by remember { mutableStateOf<GestureHudState?>(null) }
    var hideHudJob by remember { mutableStateOf<Job?>(null) }
    var longPressBoostJob by remember { mutableStateOf<Job?>(null) }
    var isDragGestureActive by remember { mutableStateOf(false) }
    var suppressNextTap by remember { mutableStateOf(false) }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    // 远程流网络测速与缓冲诊断
    val bytesTransferredCounter = remember { AtomicLong(0L) }
    var networkSpeedBytesPerSec by remember { mutableLongStateOf(0L) }
    var isBuffering by remember { mutableStateOf(false) }
    var isResolvingStream by remember { mutableStateOf(false) }
    var showBufferingOverlay by remember { mutableStateOf(false) }
    var activeStreamLabel by remember { mutableStateOf<String?>(null) }
    var prefetchedNextKey by remember { mutableStateOf<String?>(null) }
    var quarkMethodOverride by remember(session, currentIndex) { mutableStateOf<String?>(null) }
    var activeIsQuarkStreaming by remember { mutableStateOf(false) }
    val transferListener = remember {
        object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                if (isNetwork && bytesTransferred > 0) {
                    bytesTransferredCounter.addAndGet(bytesTransferred.toLong())
                }
            }
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        }
    }

    var seekTargetMs by remember { mutableStateOf<Long?>(null) }
    var seekThumbBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var commitSeekJob by remember { mutableStateOf<Job?>(null) }
    var hideOsdJob by remember { mutableStateOf<Job?>(null) }
    var scrubJob by remember { mutableStateOf<Job?>(null) }
    var resolveStreamJob by remember { mutableStateOf<Job?>(null) }

    var countdownSec by remember { mutableIntStateOf(0) }
    var lastBackMs by remember { mutableLongStateOf(0L) }
    var hintMessage by remember { mutableStateOf<String?>(null) }
    var hintJob by remember { mutableStateOf<Job?>(null) }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var lastSnapshotCaptureMs by remember { mutableLongStateOf(0L) }
    var capturedSnapshotForKey by remember { mutableStateOf<String?>(null) }
    val latestOnThumbSnapshotSaved by rememberUpdatedState(onThumbSnapshotSaved)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    // 字幕状态
    var embeddedSubtitleText by remember { mutableStateOf("") }
    var activeExternalSub by remember { mutableStateOf<SubtitleEntry?>(null) }
    var externalCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var subOffsetMs by remember { mutableLongStateOf(0L) }
    var tracksVersion by remember { mutableIntStateOf(0) }

    fun reclaimRootFocus() {
        scope.launch {
            delay(40L)
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    fun showHint(msg: String, durationMs: Long = 2200L) {
        hintMessage = msg
        hintJob?.cancel()
        hintJob = scope.launch {
            delay(durationMs)
            hintMessage = null
        }
    }

    fun restartOsdTimer() {
        hideOsdJob?.cancel()
        hideOsdJob = scope.launch {
            delay(4000L)
            if (isPlaying && seekTargetMs == null && !showDrawer && activePanel == null) {
                showOsd = false
            }
        }
    }

    fun showLockBtnTemporarily() {
        showLockButton = true
        hideLockBtnJob?.cancel()
        hideLockBtnJob = scope.launch {
            delay(3000L)
            showLockButton = false
        }
    }

    fun hideGestureHudSoon() {
        hideHudJob?.cancel()
        hideHudJob = scope.launch {
            delay(700L)
            gestureHud = null
        }
    }

    fun readCurrentBrightness(): Float {
        val window = (context as? Activity)?.window
        val cur = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (cur in 0f..1f) return cur.coerceIn(0.02f, 1.0f)
        val sys = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        }.getOrDefault(128)
        return (sys / 255f).coerceIn(0.02f, 1.0f)
    }

    fun setWindowBrightness(fraction: Float) {
        val window = (context as? Activity)?.window ?: return
        val lp = window.attributes
        lp.screenBrightness = fraction.coerceIn(0.02f, 1.0f)
        window.attributes = lp
    }

    val exoPlayer = remember {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                20_000, // minBufferMs：保留 20s 缓冲垫，降低网盘波动卡顿
                90_000, // maxBufferMs：起播后尽量多预缓存
                1_000,  // bufferForPlaybackMs：首帧 1s 即起播，缩短天翼等网盘等待
                2_500,  // bufferForPlaybackAfterRebufferMs：拖动或卡顿后更快恢复
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(
            context,
            DefaultRenderersFactory(context).setEnableDecoderFallback(true),
        )
            .setLoadControl(loadControl)
            .build()
    }

    fun capturePlaybackSnapshot(force: Boolean = false) {
        val sess = latestSession
        val entry = sess.playlist.getOrNull(currentIndex) ?: return
        val pv = playerViewRef ?: return
        if (exoPlayer.playbackState != Player.STATE_READY) return
        val pos = exoPlayer.currentPosition
        if (pos < 800L && (!force || pos < 500L)) return
        val videoSize = exoPlayer.videoSize
        if (videoSize.width <= 0 || videoSize.height <= 0) return
        val now = System.currentTimeMillis()
        if (!force && capturedSnapshotForKey == entry.key && now - lastSnapshotCaptureMs < 15_000L) return

        val surfaceView = pv.videoSurfaceView ?: return
        val scale = minOf(480f / videoSize.width.toFloat(), 270f / videoSize.height.toFloat(), 1f)
        val targetW = (videoSize.width * scale).toInt().coerceAtLeast(1)
        val targetH = (videoSize.height * scale).toInt().coerceAtLeast(1)
        val dur = exoPlayer.duration.coerceAtLeast(0L)

        when {
            surfaceView is TextureView && surfaceView.isAvailable -> {
                val bmp = runCatching { surfaceView.getBitmap(targetW, targetH) }.getOrNull() ?: return
                lastSnapshotCaptureMs = now
                capturedSnapshotForKey = entry.key
                thumbEngine.savePlayerSnapshotAsync(
                    entry = entry,
                    rawBitmap = bmp,
                    durationMs = dur,
                    width = videoSize.width,
                    height = videoSize.height,
                    onSaved = { latestOnThumbSnapshotSaved(entry.key) },
                )
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                surfaceView is SurfaceView &&
                surfaceView.holder.surface?.isValid == true -> {
                val bmp = runCatching {
                    Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                }.getOrNull() ?: return
                lastSnapshotCaptureMs = now
                capturedSnapshotForKey = entry.key
                runCatching {
                    PixelCopy.request(
                        surfaceView,
                        bmp,
                        { copyResult ->
                            if (copyResult == PixelCopy.SUCCESS) {
                                thumbEngine.savePlayerSnapshotAsync(
                                    entry = entry,
                                    rawBitmap = bmp,
                                    durationMs = dur,
                                    width = videoSize.width,
                                    height = videoSize.height,
                                    onSaved = { latestOnThumbSnapshotSaved(entry.key) },
                                )
                            } else {
                                if (!bmp.isRecycled) bmp.recycle()
                            }
                        },
                        mainHandler,
                    )
                }.onFailure {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
        }
    }

    fun saveCurrentProgress() {
        val sess = latestSession
        val entry = sess.playlist.getOrNull(currentIndex) ?: return
        val dur = exoPlayer.duration
        if (dur <= 0L || exoPlayer.playbackState == Player.STATE_ENDED) return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        latestOnSaveProgress(
            PlaybackProgress(
                key = entry.key,
                uriString = entry.uriString,
                title = entry.name,
                positionMs = pos,
                durationMs = dur,
                percent = ((pos * 100L) / dur).toInt().coerceIn(0, 100),
                lastPlayedAt = System.currentTimeMillis(),
                parentUriString = sess.parentUriString,
                sizeBytes = entry.sizeBytes,
                lastModified = entry.lastModified,
                remoteThumbUrl = entry.remoteThumbUrl,
            )
        )
    }

    fun togglePlayPause() {
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.seekTo(0)
            exoPlayer.play()
        } else {
            exoPlayer.playWhenReady = !exoPlayer.playWhenReady
        }
        showOsd = true
        restartOsdTimer()
    }

    fun seekRelativeMs(deltaMs: Long) {
        val dur = exoPlayer.duration
        if (dur <= 0L) return
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, (dur - 1000L).coerceAtLeast(0L))
        exoPlayer.seekTo(target)
        positionMs = target
        showHint(if (deltaMs >= 0) "快进 ${deltaMs / 1000L} 秒" else "快退 ${-deltaMs / 1000L} 秒", 1000L)
    }

    fun exitPlayerNow() {
        capturePlaybackSnapshot(force = true)
        saveCurrentProgress()
        onExit()
    }

    fun loadExternalSubtitle(sub: SubtitleEntry, entry: MediaEntry) {
        activeExternalSub = sub
        externalCues = emptyList()
        embeddedSubtitleText = ""
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        scope.launch {
            val bytes = repository.readSubtitleBytes(sub)
            val parsed = if (bytes != null) {
                runCatching { parseSubtitles(decodeText(bytes), sub.extension) }
                    .getOrDefault(emptyList())
            } else emptyList()
            if (currentEntry?.key == entry.key && activeExternalSub?.key == sub.key) {
                externalCues = parsed
                if (parsed.isEmpty()) showHint("字幕读取失败：${sub.name}")
            }
        }
    }

    fun requestScrubThumb(targetMs: Long) {
        val entry = currentEntry ?: return
        scrubJob?.cancel()
        scrubJob = scope.launch {
            val bmp = thumbEngine.loadScrubFrame(entry.uriString, targetMs)
            if (seekTargetMs != null) seekThumbBitmap = bmp
        }
    }

    fun applySeekCommit(targetMs: Long) {
        commitSeekJob?.cancel()
        exoPlayer.seekTo(targetMs)
        positionMs = targetMs
        seekTargetMs = null
        seekThumbBitmap = null
        restartOsdTimer()
    }

    fun cancelSeek() {
        commitSeekJob?.cancel()
        seekTargetMs = null
        seekThumbBitmap = null
        restartOsdTimer()
    }

    fun seekByStep(direction: Int, hardwareRepeat: Int) {
        val dur = exoPlayer.duration
        if (dur <= 0L) return
        commitSeekJob?.cancel()
        val from = seekTargetMs ?: exoPlayer.currentPosition
        val next = (from + direction * seekStep(hardwareRepeat, dur))
            .coerceIn(0L, (dur - 1000L).coerceAtLeast(0L))
        seekTargetMs = next
        showOsd = true
        requestScrubThumb(next)
    }

    fun switchEpisode(newIndex: Int, explicitSeekMs: Long? = null) {
        if (newIndex !in episodes.indices) return
        capturePlaybackSnapshot(force = false)
        saveCurrentProgress()
        countdownSec = 0
        cancelSeek()
        currentIndex = newIndex
        capturedSnapshotForKey = null
        lastSnapshotCaptureMs = 0L
        val entry = episodes[newIndex]
        activeExternalSub = null
        externalCues = emptyList()
        embeddedSubtitleText = ""
        subOffsetMs = repository.getSubtitleOffset(entry.key)
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage("zh")
            .build()
        val saved = repository.getProgress(entry.key)
        val resumeMs = explicitSeekMs
            ?: saved?.let { resumePosition(it.positionMs, it.durationMs) }
            ?: 0L
        resolveStreamJob?.cancel()
        val isQuarkEntry = entry.uriString.startsWith("quark://", ignoreCase = true)
        val isCloud189Entry = entry.uriString.startsWith("cloud189://", ignoreCase = true)
        val isRemote = entry.uriString.startsWith("http://", ignoreCase = true) ||
            entry.uriString.startsWith("https://", ignoreCase = true) ||
            entry.uriString.startsWith("alist://", ignoreCase = true) ||
            isQuarkEntry ||
            isCloud189Entry
        activeStreamLabel = null
        isResolvingStream = false
        networkSpeedBytesPerSec = 0L
        bytesTransferredCounter.set(0L)
        if (isRemote) {
            isResolvingStream = true
            resolveStreamJob = scope.launch {
                val resolved = try {
                    repository.resolvePlayableStream(entry.uriString, quarkMethodOverride)
                } finally {
                    if (latestSession.playlist.getOrNull(currentIndex)?.key == entry.key) {
                        isResolvingStream = false
                    }
                }
                if (latestSession.playlist.getOrNull(currentIndex)?.key != entry.key) return@launch
                if (!resolved.url.startsWith("http://", true) && !resolved.url.startsWith("https://", true)) {
                    showHint("无法获取播放地址，请在「存储空间」检查账号或密码", 5000L)
                    return@launch
                }
                activeStreamLabel = resolved.streamLabel
                activeIsQuarkStreaming = resolved.streamLabel?.contains("转码") == true
                val mergedHeaders = buildMap {
                    put("Accept-Encoding", "identity")
                    putAll(resolved.headers)
                }
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(8_000)
                    .setReadTimeoutMs(20_000)
                    .setDefaultRequestProperties(mergedHeaders)
                    .setTransferListener(transferListener)
                val source = ProgressiveMediaSource.Factory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(resolved.url))
                exoPlayer.setMediaSource(source, resumeMs)
                exoPlayer.setPlaybackSpeed(speed)
                exoPlayer.prepare()
                exoPlayer.play()
            }
        } else {
            // 原子化设置媒体项和续播起点，减少切集闪黑
            exoPlayer.setMediaItem(MediaItem.fromUri(entry.uri), resumeMs)
            exoPlayer.setPlaybackSpeed(speed)
            exoPlayer.prepare()
            exoPlayer.play()
        }
        if (resumeMs > 0L) {
            showHint("从 ${formatTime(resumeMs)} 继续播放（下键菜单可从头播放）", 3500L)
        }
        // 切集瞬间先写入新剧集的播放记录，保证退出或闪退后「继续观看」立即切换到当前集
        if (explicitSeekMs == null || explicitSeekMs == 0L) {
            latestOnSaveProgress(
                PlaybackProgress(
                    key = entry.key,
                    uriString = entry.uriString,
                    title = entry.name,
                    positionMs = resumeMs,
                    durationMs = saved?.durationMs ?: 0L,
                    percent = if ((saved?.durationMs ?: 0L) > 0L) {
                        ((resumeMs * 100L) / saved!!.durationMs).toInt().coerceIn(0, 100)
                    } else 0,
                    lastPlayedAt = System.currentTimeMillis(),
                    parentUriString = latestSession.parentUriString,
                    sizeBytes = entry.sizeBytes,
                    lastModified = entry.lastModified,
                    remoteThumbUrl = entry.remoteThumbUrl,
                )
            )
        }
        entry.matchedSubtitleKey?.let { matchKey ->
            entry.subtitleUris.firstOrNull { it.key == matchKey }?.let { sub ->
                loadExternalSubtitle(sub, entry)
            }
        }
        thumbEngine.prefetchEpisodes(episodes, newIndex, settings.thumbMode)
        showDrawer = false
        activePanel = null
        reclaimRootFocus()
    }

    fun closeOverlaysAndRefocus() {
        activePanel = null
        showDrawer = false
        showKeyframeDialog = false
        reclaimRootFocus()
    }

    val latestSwitchEpisode by rememberUpdatedState(::switchEpisode)
    val latestSaveCurrentProgress by rememberUpdatedState(::saveCurrentProgress)

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val initialWindowBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { WindowCompat.getInsetsController(it, hostView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) restartOsdTimer()
                else {
                    capturePlaybackSnapshot(force = false)
                    hideOsdJob?.cancel()
                    if (!showDrawer && activePanel == null) showOsd = true
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    val nextEntry = latestSession.playlist.getOrNull(currentIndex + 1)
                    if (nextEntry != null &&
                        nextEntry.uriString.startsWith("cloud189://", ignoreCase = true) &&
                        prefetchedNextKey != nextEntry.key
                    ) {
                        prefetchedNextKey = nextEntry.key
                        scope.launch {
                            runCatching { repository.prefetchCloud189Stream(nextEntry.uriString) }
                        }
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    val sess = latestSession
                    val entry = sess.playlist.getOrNull(currentIndex)
                    if (entry != null && exoPlayer.duration > 0L) {
                        latestOnSaveProgress(
                            PlaybackProgress(
                                key = entry.key,
                                uriString = entry.uriString,
                                title = entry.name,
                                positionMs = exoPlayer.duration,
                                durationMs = exoPlayer.duration,
                                percent = 100,
                                lastPlayedAt = System.currentTimeMillis(),
                                parentUriString = sess.parentUriString,
                                sizeBytes = entry.sizeBytes,
                                lastModified = entry.lastModified,
                                remoteThumbUrl = entry.remoteThumbUrl,
                            )
                        )
                    }
                    if (latestAutoPlayNext && currentIndex < sess.playlist.lastIndex) {
                        countdownSec = 0
                        latestSwitchEpisode(currentIndex + 1, null)
                    } else {
                        showOsd = false
                        showDrawer = true
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksVersion++
            }

            override fun onCues(cueGroup: CueGroup) {
                if (activeExternalSub == null) {
                    embeddedSubtitleText = cueGroup.cues.mapNotNull { it.text }.joinToString("\n")
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val entry = latestSession.playlist.getOrNull(currentIndex)
                if (entry != null && entry.uriString.startsWith("cloud189://", ignoreCase = true)) {
                    repository.invalidateCloud189StreamCache(entry.uriString)
                }
                showHint("无法播放：${error.errorCodeName}（可能是设备不支持该编码或直链已失效）", 6000L)
            }
        }
        exoPlayer.addListener(listener)

        onDispose {
            latestSaveCurrentProgress()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = initialWindowBrightness
                w.attributes = lp
            }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(session) {
        switchEpisode(currentIndex, session.initialSeekMs)
    }

    LaunchedEffect(countdownSec) {
        if (countdownSec > 0) {
            delay(1000L)
            if (countdownSec == 1) {
                countdownSec = 0
                switchEpisode(currentIndex + 1)
            } else {
                countdownSec--
            }
        }
    }

    LaunchedEffect(isBuffering, isResolvingStream) {
        if (isResolvingStream) {
            showBufferingOverlay = true
        } else if (isBuffering) {
            delay(300L)
            showBufferingOverlay = true
        } else {
            showBufferingOverlay = false
        }
    }

    LaunchedEffect(exoPlayer) {
        var tickCount = 0
        var lastSpeedSampleAt = System.currentTimeMillis()
        while (true) {
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            if (dur > 0L) durationMs = dur
            if (seekTargetMs == null) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            val now = System.currentTimeMillis()
            val elapsedMs = now - lastSpeedSampleAt
            if (elapsedMs >= 600L) {
                val bytes = bytesTransferredCounter.getAndSet(0L)
                networkSpeedBytesPerSec = (bytes * 1000L) / elapsedMs
                lastSpeedSampleAt = now
            }
            tickCount++
            if (tickCount == 8 && isPlaying && capturedSnapshotForKey != currentEntry?.key) {
                capturePlaybackSnapshot(force = false)
            }
            if (tickCount >= 50 && isPlaying) {
                tickCount = 0
                saveCurrentProgress()
                capturePlaybackSnapshot(force = false)
            }
            delay(if (activeExternalSub != null) 180L else 350L)
        }
    }

    fun handleBack() {
        when {
            showKeyframeDialog -> {
                showKeyframeDialog = false
                reclaimRootFocus()
            }
            activePanel != null -> {
                activePanel = null
                if (panelOpenedFromDrawer) {
                    showDrawer = true
                } else {
                    reclaimRootFocus()
                }
            }
            touchLocked -> {
                showLockBtnTemporarily()
                showHint("屏幕已锁定，请先点击解锁", 1800L)
            }
            countdownSec > 0 -> {
                countdownSec = 0
                showHint("已取消自动播放")
            }
            seekTargetMs != null -> cancelSeek()
            showDrawer -> closeOverlaysAndRefocus()
            showOsd -> showOsd = false
            System.currentTimeMillis() - lastBackMs < 2000L -> exitPlayerNow()
            else -> {
                lastBackMs = System.currentTimeMillis()
                showHint("再按一次返回键退出播放", 2000L)
            }
        }
    }

    BackHandler { handleBack() }

    val activeSubtitleText = if (activeExternalSub != null) {
        cueTextAt(externalCues, positionMs - subOffsetMs)
    } else {
        embeddedSubtitleText
    }

    val resizeMode = when (aspectMode) {
        AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                val isDown = event.type == KeyEventType.KeyDown
                val isUp = event.type == KeyEventType.KeyUp
                val repeat = event.nativeKeyEvent.repeatCount
                when (event.key) {
                    Key.Menu, Key.Info -> {
                        if (isDown && repeat == 0) {
                            if (activePanel != null || showDrawer) closeOverlaysAndRefocus()
                            else {
                                cancelSeek()
                                showOsd = false
                                showDrawer = true
                            }
                        }
                        true
                    }
                    Key.MediaPlayPause -> {
                        if (isDown && repeat == 0) {
                            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                                exoPlayer.seekTo(0); exoPlayer.play()
                            } else {
                                exoPlayer.playWhenReady = !exoPlayer.playWhenReady
                            }
                            showOsd = true; restartOsdTimer()
                        }
                        true
                    }
                    Key.MediaPlay -> { if (isDown) exoPlayer.play(); true }
                    Key.MediaPause -> { if (isDown) exoPlayer.pause(); true }
                    Key.MediaNext, Key.ChannelDown, Key.PageDown -> {
                        if (isDown && repeat == 0 && currentIndex < episodes.lastIndex) {
                            switchEpisode(currentIndex + 1)
                        }
                        true
                    }
                    Key.MediaPrevious, Key.ChannelUp, Key.PageUp -> {
                        if (isDown && repeat == 0 && currentIndex > 0) {
                            switchEpisode(currentIndex - 1)
                        }
                        true
                    }
                    else -> {
                        // 抽屉 / 面板 / 帧预览打开时把方向键和确认键完全交给 Compose 焦点树
                        if (showDrawer || activePanel != null || showKeyframeDialog) {
                            false
                        } else when (event.key) {
                            Key.DirectionLeft, Key.MediaRewind -> {
                                if (isDown) {
                                    seekByStep(-1, repeat)
                                } else if (isUp && seekTargetMs != null) {
                                    val target = seekTargetMs!!
                                    commitSeekJob?.cancel()
                                    commitSeekJob = scope.launch { delay(650L); applySeekCommit(target) }
                                }
                                true
                            }
                            Key.DirectionRight, Key.MediaFastForward -> {
                                if (isDown) {
                                    seekByStep(1, repeat)
                                } else if (isUp && seekTargetMs != null) {
                                    val target = seekTargetMs!!
                                    commitSeekJob?.cancel()
                                    commitSeekJob = scope.launch { delay(650L); applySeekCommit(target) }
                                }
                                true
                            }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                if (isDown && repeat == 0) {
                                    when {
                                        countdownSec > 0 -> { countdownSec = 0; switchEpisode(currentIndex + 1) }
                                        seekTargetMs != null -> applySeekCommit(seekTargetMs!!)
                                        exoPlayer.playbackState == Player.STATE_ENDED -> {
                                            exoPlayer.seekTo(0); exoPlayer.play()
                                        }
                                        else -> {
                                            exoPlayer.playWhenReady = !exoPlayer.playWhenReady
                                            showOsd = true; restartOsdTimer()
                                        }
                                    }
                                }
                                true
                            }
                            Key.DirectionUp -> {
                                if (isDown && repeat == 0) {
                                    showOsd = !showOsd
                                    if (showOsd) restartOsdTimer()
                                }
                                true
                            }
                            Key.DirectionDown -> {
                                if (isDown && repeat == 0) {
                                    seekTargetMs?.let { applySeekCommit(it) }
                                    showOsd = false
                                    showDrawer = true
                                }
                                true
                            }
                            else -> false
                        }
                    }
                }
            },
    ) {
        val bottomPaddingDp = (maxHeight * (subBottomPercent / 100f)).coerceAtLeast(16.dp)

        // ExoPlayer 视频画面
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isFocusable = false
                    subtitleView?.visibility = android.view.View.GONE
                    // 切集重置时保留最后一帧画面，避免黑屏闪烁
                    setKeepContentOnPlayerReset(true)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    player = exoPlayer
                    this.resizeMode = resizeMode
                    playerViewRef = this
                }
            },
            update = { pv ->
                pv.resizeMode = resizeMode
                playerViewRef = pv
            },
            modifier = Modifier.fillMaxSize(),
        )

        // 全屏触摸手势层（位于视频之上、控制栏与弹窗之下；不拦截 TV 遥控器按键）
        val latestTouchLocked by rememberUpdatedState(touchLocked)
        val latestShowDrawer by rememberUpdatedState(showDrawer)
        val latestActivePanel by rememberUpdatedState(activePanel)
        val latestShowKeyframe by rememberUpdatedState(showKeyframeDialog)
        val latestIsPlaying by rememberUpdatedState(isPlaying)
        val latestSpeed by rememberUpdatedState(speed)
        val latestDurationMs by rememberUpdatedState(durationMs)
        val latestPositionMs by rememberUpdatedState(positionMs)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            if (latestTouchLocked || latestShowDrawer || latestActivePanel != null || latestShowKeyframe) {
                                return@detectTapGestures
                            }
                            suppressNextTap = false
                            val savedSpeed = latestSpeed
                            var boosted = false
                            longPressBoostJob?.cancel()
                            longPressBoostJob = scope.launch {
                                delay(450L)
                                if (!isDragGestureActive && latestIsPlaying && !latestTouchLocked) {
                                    boosted = true
                                    suppressNextTap = true
                                    val targetSpeed = if (savedSpeed >= 2f) 3f else 2f
                                    exoPlayer.setPlaybackSpeed(targetSpeed)
                                    hideHudJob?.cancel()
                                    gestureHud = GestureHudState(
                                        type = GestureHudType.SPEED_BOOST,
                                        label = "${targetSpeed}x 倍速播放中（松开恢复）",
                                    )
                                }
                            }
                            try {
                                tryAwaitRelease()
                            } finally {
                                longPressBoostJob?.cancel()
                                if (boosted) {
                                    exoPlayer.setPlaybackSpeed(savedSpeed)
                                    gestureHud = null
                                }
                            }
                        },
                        onTap = {
                            if (latestShowDrawer || latestActivePanel != null || latestShowKeyframe) return@detectTapGestures
                            if (suppressNextTap) {
                                suppressNextTap = false
                                return@detectTapGestures
                            }
                            if (latestTouchLocked) {
                                showLockBtnTemporarily()
                                return@detectTapGestures
                            }
                            showOsd = !showOsd
                            if (showOsd) restartOsdTimer()
                        },
                        onDoubleTap = { offset ->
                            if (latestTouchLocked || latestShowDrawer || latestActivePanel != null || latestShowKeyframe) {
                                return@detectTapGestures
                            }
                            if (suppressNextTap) {
                                suppressNextTap = false
                                return@detectTapGestures
                            }
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            when {
                                offset.x < w * 0.30f -> seekRelativeMs(-10_000L)
                                offset.x > w * 0.70f -> seekRelativeMs(10_000L)
                                else -> togglePlayPause()
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (latestTouchLocked || latestShowDrawer || latestActivePanel != null || latestShowKeyframe) {
                            return@awaitEachGesture
                        }
                        var totalDx = 0f
                        var totalDy = 0f
                        var mode = 0 // 0=none, 1=seek, 2=brightness, 3=volume
                        var dragStartPosMs = 0L
                        var pendingSeekTarget = 0L
                        var startBrightness = 0.5f
                        var startVolFrac = 0.5f
                        var lastAppliedVol = -1
                        var cancelled = false

                        val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15

                        while (true) {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.filter { it.pressed }
                            if (activePointers.isEmpty()) break
                            if (activePointers.size > 1) {
                                cancelled = true
                                if (mode == 1) cancelSeek()
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y

                            if (mode == 0 && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                                longPressBoostJob?.cancel()
                                isDragGestureActive = true
                                mode = when {
                                    abs(totalDx) > abs(totalDy) -> {
                                        dragStartPosMs = seekTargetMs ?: latestPositionMs
                                        pendingSeekTarget = dragStartPosMs
                                        showOsd = true
                                        1
                                    }
                                    down.position.x < size.width / 2f -> {
                                        startBrightness = readCurrentBrightness()
                                        2
                                    }
                                    else -> {
                                        val curVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                                        lastAppliedVol = curVol
                                        startVolFrac = curVol.toFloat() / maxVol.toFloat()
                                        3
                                    }
                                }
                            }

                            if (mode != 0) {
                                change.consume()
                                when (mode) {
                                    1 -> {
                                        val dur = latestDurationMs
                                        if (dur > 0L && size.width > 0) {
                                            val rangeMs = minOf(dur, 180_000L).toFloat()
                                            val target = (dragStartPosMs + (totalDx / size.width.toFloat()) * rangeMs)
                                                .toLong()
                                                .coerceIn(0L, (dur - 1000L).coerceAtLeast(0L))
                                            pendingSeekTarget = target
                                            seekTargetMs = target
                                            requestScrubThumb(target)
                                        }
                                    }
                                    2 -> {
                                        val h = (size.height.toFloat() * 0.72f).coerceAtLeast(1f)
                                        val frac = (startBrightness - totalDy / h).coerceIn(0.02f, 1.0f)
                                        setWindowBrightness(frac)
                                        hideHudJob?.cancel()
                                        gestureHud = GestureHudState(
                                            type = GestureHudType.BRIGHTNESS,
                                            fraction = frac,
                                            label = "${(frac * 100f).roundToInt()}%",
                                        )
                                    }
                                    3 -> {
                                        val h = (size.height.toFloat() * 0.72f).coerceAtLeast(1f)
                                        val frac = (startVolFrac - totalDy / h).coerceIn(0f, 1f)
                                        val targetVol = (frac * maxVol).roundToInt().coerceIn(0, maxVol)
                                        if (targetVol != lastAppliedVol) {
                                            lastAppliedVol = targetVol
                                            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                        }
                                        hideHudJob?.cancel()
                                        gestureHud = GestureHudState(
                                            type = GestureHudType.VOLUME,
                                            fraction = frac,
                                            label = "${(frac * 100f).roundToInt()}%",
                                        )
                                    }
                                }
                            }
                        }

                        if (mode == 1 && !cancelled) {
                            applySeekCommit(pendingSeekTarget)
                        } else if (mode == 2 || mode == 3) {
                            hideGestureHudSoon()
                        }
                        isDragGestureActive = false
                    }
                },
        )

        // 高清字幕渲染层
        if (activeSubtitleText.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 48.dp)
                    .padding(bottom = bottomPaddingDp),
            ) {
                Text(
                    text = activeSubtitleText,
                    fontSize = subSizeSp.sp,
                    lineHeight = (subSizeSp * 1.32f).sp,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (subBackdrop) Color(0x99000000) else Color.Transparent)
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                )
            }
        }

        // 顶部提示胶囊（续播 / 退出确认 / 报错）
        AnimatedVisibility(
            visible = hintMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 42.dp),
        ) {
            hintMessage?.let { msg ->
                Surface(
                    color = Color(0xD90D1117),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }
        }

        val isCurrentQuark = currentEntry?.uriString?.startsWith("quark://", ignoreCase = true) == true
        val isCurrentCloud189 = currentEntry?.uriString?.startsWith("cloud189://", ignoreCase = true) == true
        val isCurrentRemote = isCurrentQuark ||
            isCurrentCloud189 ||
            currentEntry?.uriString?.startsWith("alist://", ignoreCase = true) == true ||
            currentEntry?.uriString?.startsWith("http://", ignoreCase = true) == true ||
            currentEntry?.uriString?.startsWith("https://", ignoreCase = true) == true
        val speedText = if (isCurrentRemote && !isResolvingStream && (networkSpeedBytesPerSec > 0L || showBufferingOverlay)) {
            formatTransferSpeed(networkSpeedBytesPerSec)
        } else null
        val toggleQuarkMode: () -> Unit = {
            val nextMode = if (activeIsQuarkStreaming) "download" else "streaming"
            quarkMethodOverride = nextMode
            val resumeAt = exoPlayer.currentPosition.coerceAtLeast(0L)
            showHint(if (nextMode == "streaming") "正在切换夸克转码流畅模式…" else "正在切换夸克原画直链…", 2000L)
            switchEpisode(currentIndex, resumeAt)
        }

        // 亮度 / 音量 / 长按倍速 悬浮指示器
        GestureHudOverlay(state = gestureHud)

        // 缓冲进度 + 实时网速诊断浮层（避开手势亮度/音量 HUD）
        BufferingIndicatorOverlay(
            visible = showBufferingOverlay && gestureHud == null && !showDrawer && activePanel == null,
            speedText = speedText,
            streamLabel = activeStreamLabel,
            statusText = if (isResolvingStream) "正在解析播放地址" else "正在缓冲",
            showQuarkSwitchHint = isCurrentQuark && !activeIsQuarkStreaming && !isResolvingStream && networkSpeedBytesPerSec < 600 * 1024L,
            onSwitchToStreaming = if (isCurrentQuark && !activeIsQuarkStreaming) toggleQuarkMode else null,
            modifier = Modifier.align(Alignment.Center),
        )

        // 锁屏后点击屏幕显示的解锁按钮
        TouchLockOverlayButton(
            visible = touchLocked && showLockButton,
            onUnlock = {
                touchLocked = false
                showLockButton = false
                hideLockBtnJob?.cancel()
                showOsd = true
                restartOsdTimer()
                showHint("已解除屏幕锁定", 1200L)
            },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 24.dp),
        )

        // 播完自动连播倒计时条
        AutoNextCountdownBanner(
            countdown = countdownSec,
            onPlayNextNow = {
                countdownSec = 0
                switchEpisode(currentIndex + 1)
            },
            onCancel = {
                countdownSec = 0
                showHint("已取消自动播放")
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 86.dp),
        )

        // TV 遥控器 + 触摸双模底部 OSD + 悬浮缩略图预览
        TvPlayerOsdBar(
            visible = showOsd && !touchLocked && !showDrawer && activePanel == null,
            title = currentEntry?.name ?: "",
            episodeIndex = currentIndex,
            episodeCount = episodes.size,
            positionMs = positionMs,
            durationMs = durationMs,
            seekPreviewTargetMs = seekTargetMs,
            seekPreviewBitmap = seekThumbBitmap,
            isPlaying = isPlaying,
            speed = speed,
            speedText = speedText,
            streamLabel = activeStreamLabel,
            isQuarkStream = isCurrentQuark,
            isQuarkStreaming = activeIsQuarkStreaming,
            onToggleQuarkMode = if (isCurrentQuark) toggleQuarkMode else null,
            onBack = { exitPlayerNow() },
            onTogglePlayPause = { togglePlayPause() },
            onPrevEpisode = { switchEpisode(currentIndex - 1) },
            onNextEpisode = { switchEpisode(currentIndex + 1) },
            onSeekScrub = { targetMs ->
                commitSeekJob?.cancel()
                seekTargetMs = targetMs
                requestScrubThumb(targetMs)
            },
            onSeekCommit = { targetMs -> applySeekCommit(targetMs) },
            onSeekCancel = { cancelSeek() },
            onOpenDrawer = {
                seekTargetMs?.let { applySeekCommit(it) }
                showOsd = false
                showDrawer = true
            },
            onOpenPanel = { panel ->
                seekTargetMs?.let { applySeekCommit(it) }
                panelOpenedFromDrawer = false
                showOsd = false
                activePanel = panel
            },
            onToggleLock = {
                touchLocked = true
                showOsd = false
                showLockBtnTemporarily()
                showHint("已锁定触摸，点击屏幕解锁按钮恢复", 1800L)
            },
            onInteraction = { restartOsdTimer() },
        )

        // 夸克网盘风格下键缩略图选集抽屉
        QuarkEpisodeDrawer(
            visible = showDrawer && activePanel == null,
            episodes = episodes,
            currentIndex = currentIndex,
            progressMap = progressMap,
            thumbEngine = thumbEngine,
            thumbMode = settings.thumbMode,
            speed = speed,
            onPickEpisode = { idx ->
                if (idx != currentIndex) switchEpisode(idx)
                else {
                    exoPlayer.play()
                    closeOverlaysAndRefocus()
                }
            },
            onPrevEpisode = { switchEpisode(currentIndex - 1) },
            onNextEpisode = { switchEpisode(currentIndex + 1) },
            onOpenPanel = { panel ->
                panelOpenedFromDrawer = true
                showDrawer = false
                activePanel = panel
            },
            onOpenKeyframePreview = {
                showDrawer = false
                showKeyframeDialog = true
            },
            onRestart = {
                exoPlayer.seekTo(0)
                exoPlayer.play()
                closeOverlaysAndRefocus()
            },
            onDismiss = { closeOverlaysAndRefocus() },
        )

        // 右侧设置面板（支持触摸与 D-Pad，左/右键直调字幕参数）
        SidePanelOverlay(
            panelType = activePanel,
            onDismiss = {
                activePanel = null
                if (panelOpenedFromDrawer) {
                    showDrawer = true
                } else {
                    reclaimRootFocus()
                }
            },
        ) { type, firstFocus ->
            when (type) {
                PlayerPanelType.SPEED -> {
                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f).forEachIndexed { idx, s ->
                        PanelOptionRow(
                            text = if (s == 1f) "1.0x 正常" else "${s}x",
                            selected = speed == s,
                            onClick = {
                                speed = s
                                exoPlayer.setPlaybackSpeed(s)
                                onUpdateSettings { it.copy(speed = s) }
                                showHint("倍速 ${s}x", 1000L)
                            },
                            modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                }

                PlayerPanelType.ASPECT -> {
                    AspectMode.entries.forEachIndexed { idx, mode ->
                        PanelOptionRow(
                            text = mode.label,
                            selected = aspectMode == mode,
                            onClick = {
                                aspectMode = mode
                                onUpdateSettings { it.copy(aspectMode = mode) }
                            },
                            modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                }

                PlayerPanelType.AUDIO -> {
                    val audioRows = remember(tracksVersion) {
                        buildTrackRows(exoPlayer, C.TRACK_TYPE_AUDIO)
                    }
                    if (audioRows.isEmpty()) {
                        Text(
                            text = "没有可用音轨（DTS 等编码可能不受当前电视硬解支持）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        audioRows.forEachIndexed { idx, row ->
                            PanelOptionRow(
                                text = row.label,
                                selected = row.selected,
                                onClick = {
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                        .setOverrideForType(TrackSelectionOverride(row.group.mediaTrackGroup, row.trackIndex))
                                        .build()
                                    tracksVersion++
                                },
                                modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                            )
                        }
                    }
                }

                PlayerPanelType.SUBTITLE -> {
                    val entry = currentEntry
                    PanelStepperRow(
                        label = "字号",
                        valueText = "$subSizeSp sp",
                        onStep = { dir ->
                            subSizeSp = (subSizeSp + dir * 2).coerceIn(14, 48)
                            onUpdateSettings { it.copy(subSizeSp = subSizeSp) }
                        },
                        modifier = Modifier.focusRequester(firstFocus),
                    )
                    PanelStepperRow(
                        label = "高度",
                        valueText = "$subBottomPercent%",
                        onStep = { dir ->
                            subBottomPercent = (subBottomPercent + dir * 2).coerceIn(2, 50)
                            onUpdateSettings { it.copy(subBottomPercent = subBottomPercent) }
                        },
                    )
                    PanelToggleRow(
                        label = "半透明底框",
                        checked = subBackdrop,
                        onToggle = {
                            subBackdrop = !subBackdrop
                            onUpdateSettings { it.copy(subBackdrop = subBackdrop) }
                        },
                    )
                    if (activeExternalSub != null && entry != null) {
                        PanelStepperRow(
                            label = "时间偏移",
                            valueText = "%+.1fs".format(subOffsetMs / 1000.0),
                            onStep = { dir ->
                                subOffsetMs += dir * 500L
                                repository.saveSubtitleOffset(entry.key, subOffsetMs)
                            },
                        )
                    }
                    val textDisabled = activeExternalSub == null &&
                        exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
                    PanelOptionRow(
                        text = "关闭字幕",
                        selected = textDisabled,
                        onClick = {
                            activeExternalSub = null
                            externalCues = emptyList()
                            embeddedSubtitleText = ""
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            tracksVersion++
                        },
                    )
                    entry?.subtitleUris?.forEach { sub ->
                        PanelOptionRow(
                            text = "外挂 · ${sub.name}",
                            selected = activeExternalSub?.key == sub.key,
                            onClick = { loadExternalSubtitle(sub, entry) },
                        )
                    }
                    val embeddedRows = remember(tracksVersion, activeExternalSub) {
                        buildTrackRows(exoPlayer, C.TRACK_TYPE_TEXT, activeExternalSub == null)
                    }
                    embeddedRows.forEach { row ->
                        PanelOptionRow(
                            text = row.label,
                            selected = row.selected,
                            onClick = {
                                activeExternalSub = null
                                externalCues = emptyList()
                                embeddedSubtitleText = ""
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(row.group.mediaTrackGroup, row.trackIndex))
                                    .build()
                                tracksVersion++
                            },
                        )
                    }
                }
            }
        }

        // 4帧关键画面快速跳转（D-Pad 2x2 网格）
        if (showKeyframeDialog && currentEntry != null) {
            KeyframeStripDialog(
                entry = currentEntry,
                thumbEngine = thumbEngine,
                durationHintMs = durationMs,
                onJumpToMs = { targetMs ->
                    exoPlayer.seekTo(targetMs)
                    positionMs = targetMs
                    exoPlayer.play()
                    closeOverlaysAndRefocus()
                },
                onDismiss = {
                    showKeyframeDialog = false
                    reclaimRootFocus()
                },
            )
        }
    }
}

private data class TrackRowInfo(
    val label: String,
    val selected: Boolean,
    val group: Tracks.Group,
    val trackIndex: Int,
)

private fun buildTrackRows(
    player: ExoPlayer,
    trackType: Int,
    allowSelected: Boolean = true,
): List<TrackRowInfo> {
    val rows = mutableListOf<TrackRowInfo>()
    for (group in player.currentTracks.groups) {
        if (group.type != trackType) continue
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val fmt = group.getTrackFormat(i)
            val meta = listOfNotNull(
                fmt.label,
                fmt.language,
                fmt.sampleMimeType?.substringAfter('/'),
            ).joinToString(" · ").ifBlank { "轨道 ${rows.size + 1}" }
            rows += TrackRowInfo(
                label = "内嵌 ${rows.size + 1} · $meta",
                selected = allowSelected && group.isTrackSelected(i),
                group = group,
                trackIndex = i,
            )
        }
    }
    return rows
}

private fun formatTransferSpeed(bytesPerSec: Long): String = when {
    bytesPerSec >= 1024L * 1024L -> "%.1f MB/s".format(bytesPerSec / (1024.0 * 1024.0))
    bytesPerSec >= 1024L -> "${bytesPerSec / 1024L} KB/s"
    bytesPerSec > 0L -> "$bytesPerSec B/s"
    else -> "0 KB/s"
}
