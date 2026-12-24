package com.example.ui.player

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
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
 * 纯 Android TV 遥控器优化播放器（零触摸依赖）：
 * - 确认键：播放 / 暂停；快进预览中立即跳转；倒计时中立即播放下一集
 * - 左 / 右键（支持硬件长按 repeatCount 加速）：10s → 30s → 60s → 2% 片长，实时缩略图预览，松手 650ms 自动跳转
 * - 上键：显示 / 隐藏底部进度条
 * - 下键 / 菜单键：弹出夸克风格缩略图选集抽屉与功能条
 * - 频道± / 翻页±：直接切换上一集 / 下一集
 * - 返回键：逐层关闭（面板→抽屉→取消快进→隐藏进度条→取消连播→连按两次退出）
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
    var showKeyframeDialog by remember { mutableStateOf(false) }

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

    val exoPlayer = remember {
        ExoPlayer.Builder(
            context,
            DefaultRenderersFactory(context).setEnableDecoderFallback(true),
        ).build()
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
            )
        )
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
        saveCurrentProgress()
        countdownSec = 0
        cancelSeek()
        currentIndex = newIndex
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
        val isRemote = entry.uriString.startsWith("http://", ignoreCase = true) ||
            entry.uriString.startsWith("https://", ignoreCase = true) ||
            entry.uriString.startsWith("alist://", ignoreCase = true) ||
            entry.uriString.startsWith("quark://", ignoreCase = true)
        if (isRemote) {
            resolveStreamJob = scope.launch {
                val resolved = repository.resolvePlayableStream(entry.uriString)
                if (latestSession.playlist.getOrNull(currentIndex)?.key != entry.key) return@launch
                if (!resolved.url.startsWith("http://", true) && !resolved.url.startsWith("https://", true)) {
                    showHint("无法获取播放地址，请在「存储空间」检查账号或密码", 5000L)
                    return@launch
                }
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(10_000)
                    .setReadTimeoutMs(20_000)
                if (resolved.headers.isNotEmpty()) {
                    httpFactory.setDefaultRequestProperties(resolved.headers)
                }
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
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { WindowCompat.getInsetsController(it, hostView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) restartOsdTimer()
                else {
                    hideOsdJob?.cancel()
                    if (!showDrawer && activePanel == null) showOsd = true
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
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
                showHint("无法播放：${error.errorCodeName}（可能是设备不支持该编码）", 6000L)
            }
        }
        exoPlayer.addListener(listener)

        onDispose {
            latestSaveCurrentProgress()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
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

    LaunchedEffect(exoPlayer) {
        var tickCount = 0
        while (true) {
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            if (dur > 0L) durationMs = dur
            if (seekTargetMs == null) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            tickCount++
            if (tickCount >= 50 && isPlaying) {
                tickCount = 0
                saveCurrentProgress()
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
                showDrawer = true
            }
            countdownSec > 0 -> {
                countdownSec = 0
                showHint("已取消自动播放")
            }
            seekTargetMs != null -> cancelSeek()
            showDrawer -> closeOverlaysAndRefocus()
            showOsd -> showOsd = false
            System.currentTimeMillis() - lastBackMs < 2000L -> {
                saveCurrentProgress()
                onExit()
            }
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

        // ExoPlayer 视频画面（纯 TV 无触摸手势层干扰）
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
                }
            },
            update = { pv -> pv.resizeMode = resizeMode },
            modifier = Modifier.fillMaxSize(),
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

        // 播完自动连播倒计时条
        AutoNextCountdownBanner(
            countdown = countdownSec,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 86.dp),
        )

        // 纯 TV 遥控器底部 OSD + 悬浮缩略图预览
        TvPlayerOsdBar(
            visible = showOsd && !showDrawer && activePanel == null,
            title = currentEntry?.name ?: "",
            episodeIndex = currentIndex,
            episodeCount = episodes.size,
            positionMs = positionMs,
            durationMs = durationMs,
            seekPreviewTargetMs = seekTargetMs,
            seekPreviewBitmap = seekThumbBitmap,
            isPlaying = isPlaying,
            speed = speed,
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
        )

        // 右侧设置面板（纯 D-Pad 操作，左/右键直调字幕参数）
        SidePanelOverlay(panelType = activePanel) { type, firstFocus ->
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
