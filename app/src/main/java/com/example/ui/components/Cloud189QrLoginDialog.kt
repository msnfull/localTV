package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.Cloud189PollResult
import com.example.core.Cloud189QrSession
import com.example.core.Cloud189Session
import com.example.core.Cloud189TvClient
import com.example.core.StorageAccount
import com.example.core.StorageProtocol
import com.example.ui.theme.WatchedGreen
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 天翼云盘登录弹窗（参考 OpenList 天翼云盘挂载说明与 open.e.189.cn 授权流程）：
 * - 默认展示扫码登录：优先使用服务端返回的官方二维码图片（经 ZXing 校验），否则本地生成二维码
 * - 内置「网页/短信登录」备用入口：打开官方 unifyLoginForPC 登录页，完整支持官方二维码、短信验证码与滑块验证
 * - 登录成功后自动持久化会话并在设置备份导出时一并保留
 */
@Composable
fun Cloud189QrLoginDialog(
    existingAccount: StorageAccount? = null,
    onLoginSuccess: (StorageAccount, autoAddSubfolders: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var useWebLogin by remember { mutableStateOf(false) }
    var autoAddSubfolders by remember { mutableStateOf(false) }

    val finishWithSession: (Cloud189Session) -> Unit = { s ->
        val accountId = existingAccount?.id ?: UUID.randomUUID().toString()
        Cloud189TvClient.cacheSession(accountId, s)
        val defaultName = existingAccount?.name?.takeIf { it.isNotBlank() }
            ?: s.loginName.takeIf { it.isNotBlank() }?.let { "天翼云盘 ($it)" }
            ?: "天翼云盘"
        val account = StorageAccount(
            id = accountId,
            name = defaultName,
            serverUrl = Cloud189TvClient.API_BASE,
            initialPath = "",
            protocol = StorageProtocol.CLOUD_189_TV,
            addedAt = existingAccount?.addedAt ?: System.currentTimeMillis(),
            deviceId = s.loginName,
            refreshToken = s.refreshToken,
            queryToken = s.accessToken,
            cloud189SessionKey = s.sessionKey,
            cloud189SessionSecret = s.sessionSecret,
            cloud189FamilySessionKey = s.familySessionKey,
            cloud189FamilySessionSecret = s.familySessionSecret,
        )
        onLoginSuccess(account, existingAccount == null && autoAddSubfolders)
    }

    if (useWebLogin) {
        Cloud189WebLoginDialog(
            isNewAccount = existingAccount == null,
            autoAddSubfolders = autoAddSubfolders,
            onToggleAutoAddSubfolders = { autoAddSubfolders = !autoAddSubfolders },
            onSessionObtained = finishWithSession,
            onBackToQr = { useWebLogin = false },
            onDismiss = onDismiss,
        )
        return
    }

    var reloadNonce by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var qrSession by remember { mutableStateOf<Cloud189QrSession?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var qrTipNote by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf("正在获取天翼云盘登录二维码…") }
    var statusOk by remember { mutableStateOf(false) }
    var remainSec by remember { mutableIntStateOf(120) }
    var expired by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }

    val refreshFocus = remember { FocusRequester() }
    val webFocus = remember { FocusRequester() }

    // 1. 申请登录二维码并在本地解码/校验或渲染 Bitmap
    LaunchedEffect(reloadNonce) {
        loading = true
        expired = false
        completed = false
        errorMsg = null
        qrTipNote = null
        statusOk = false
        statusMsg = "正在获取天翼云盘登录二维码…"
        qrSession = null
        qrBitmap = null
        remainSec = 120

        val res = Cloud189TvClient.requestQrCode()
        res.onSuccess { session ->
            val (bmp, isOfficialQr) = withContext(Dispatchers.Default) {
                val decoded = session.qrImageBytes?.let { decodeOfficialQrBitmap(it) }
                if (decoded != null) {
                    decoded to true
                } else {
                    generateQrBitmap(session.qrContent, sizePx = 512) to false
                }
            }
            if (bmp == null) {
                errorMsg = "二维码加载失败，请点击「网页/短信登录」完成授权"
            } else {
                qrSession = session
                qrBitmap = bmp
                if (!isOfficialQr) {
                    qrTipNote = "如扫码后手机无响应，请点击下方「网页/短信登录」直接完成官方授权。"
                }
                statusMsg = "请打开手机「天翼云盘 App」扫一扫并确认登录"
            }
        }.onFailure { err ->
            errorMsg = err.message ?: "获取天翼云盘二维码失败，可尝试「网页/短信登录」"
        }
        loading = false
    }

    // 2. 自动轮询 + 120 秒倒计时
    LaunchedEffect(qrSession, expired, completed) {
        val session = qrSession ?: return@LaunchedEffect
        if (expired || completed) return@LaunchedEffect

        var ticks = 0
        var consecutiveErrors = 0
        while (remainSec > 0 && !completed) {
            delay(1000L)
            remainSec = (remainSec - 1).coerceAtLeast(0)
            ticks++
            if (ticks % 2 == 0 || ticks == 1) {
                when (val poll = Cloud189TvClient.pollQrLogin(session)) {
                    Cloud189PollResult.Pending -> {
                        consecutiveErrors = 0
                    }
                    Cloud189PollResult.Scanned -> {
                        consecutiveErrors = 0
                        statusMsg = "已扫码，请在手机天翼云盘 App 上点击确认登录"
                    }
                    Cloud189PollResult.Expired -> {
                        expired = true
                        errorMsg = "二维码已过期，请点击「刷新二维码」重新扫码"
                        return@LaunchedEffect
                    }
                    Cloud189PollResult.Cancelled -> {
                        expired = true
                        errorMsg = "已在手机上取消登录，请点击「刷新二维码」重试"
                        return@LaunchedEffect
                    }
                    is Cloud189PollResult.Error -> {
                        if (poll.isTerminal) {
                            expired = true
                            errorMsg = poll.message
                            return@LaunchedEffect
                        }
                        consecutiveErrors++
                        statusMsg = poll.message
                        if (consecutiveErrors >= 3) {
                            expired = true
                            errorMsg = "${poll.message}（可点击「网页/短信登录」重试）"
                            return@LaunchedEffect
                        }
                    }
                    is Cloud189PollResult.Success -> {
                        completed = true
                        statusOk = true
                        statusMsg = "登录成功！正在保存天翼云盘…"
                        finishWithSession(poll.session)
                        return@LaunchedEffect
                    }
                }
            }
        }
        if (!completed) {
            expired = true
            errorMsg = "二维码已过期（超过 120 秒未确认），请刷新或使用「网页/短信登录」"
        }
    }

    LaunchedEffect(errorMsg, expired, loading) {
        if (!loading && (errorMsg != null || expired)) {
            runCatching { webFocus.requestFocus() }
        } else if (!loading && qrBitmap != null) {
            runCatching { refreshFocus.requestFocus() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                // 左侧：高清白底二维码区域
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    modifier = Modifier.size(236.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            loading -> Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(color = Color(0xFF1A73E8))
                                Text(
                                    text = "加载二维码…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF333333),
                                )
                            }
                            qrBitmap != null && !expired -> Image(
                                bitmap = qrBitmap!!.asImageBitmap(),
                                contentDescription = "天翼云盘登录二维码",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                            else -> Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    tint = Color(0xFF555555),
                                    modifier = Modifier.size(40.dp),
                                )
                                Text(
                                    text = if (expired) "二维码已失效" else "加载失败",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFF333333),
                                )
                            }
                        }
                    }
                }

                // 右侧：说明、状态与按钮
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(22.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Text(
                            text = if (existingAccount != null) "天翼云盘重新扫码授权" else "天翼云盘扫码登录",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }

                    Text(
                        text = "支持个人云与家庭云，登录后自动保存会话并随设置备份导出。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Text(
                        text = qrTipNote
                            ?: "提示：扫码无跳转或遇到设备锁错误，可点「网页/短信登录」或先在 e.dlife.cn 关闭设备锁。",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (qrTipNote != null) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (errorMsg != null) {
                        Surface(
                            color = Color(0xFF3A1E20),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = errorMsg.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    } else {
                        Surface(
                            color = if (statusOk) Color(0xFF143524) else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (!loading && qrBitmap != null && !statusOk) {
                                    "$statusMsg（剩余 ${remainSec}s）"
                                } else statusMsg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (statusOk) WatchedGreen else MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }

                    if (existingAccount == null) {
                        AutoAddSubfoldersCheckbox(
                            checked = autoAddSubfolders,
                            onToggle = { autoAddSubfolders = !autoAddSubfolders },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cloud189_auto_subfolders_checkbox"),
                        )
                    }

                    Spacer(Modifier.height(2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Cloud189DialogButton(
                            icon = LocalIcons.Cloud,
                            label = "网页/短信登录",
                            primary = true,
                            onClick = { useWebLogin = true },
                            modifier = Modifier
                                .weight(1.15f)
                                .focusRequester(webFocus)
                                .testTag("cloud189_web_login_button"),
                        )
                        Cloud189DialogButton(
                            icon = Icons.Outlined.Refresh,
                            label = "刷新二维码",
                            onClick = { reloadNonce++ },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(refreshFocus)
                                .testTag("cloud189_qr_refresh_button"),
                        )
                        Cloud189DialogButton(
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            label = "取消",
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(0.75f)
                                .testTag("cloud189_qr_cancel_button"),
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Cloud189WebLoginDialog(
    isNewAccount: Boolean,
    autoAddSubfolders: Boolean,
    onToggleAutoAddSubfolders: () -> Unit,
    onSessionObtained: (Cloud189Session) -> Unit,
    onBackToQr: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val loginUrl = remember { Cloud189TvClient.buildLoginWebUrl() }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageLoading by remember { mutableStateOf(true) }
    var exchanging by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("请使用天翼官方页面扫码、短信验证码或密码登录") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var handledSuccess by remember { mutableStateOf(false) }

    fun tryFinishWithUrl(candidateUrl: String) {
        if (handledSuccess || exchanging) return
        if (!isCloud189CallbackUrl(candidateUrl)) return
        exchanging = true
        errorText = null
        statusText = "正在换取天翼云盘会话…"

        val cm = CookieManager.getInstance()
        cm.flush()
        val cookieUrls = listOf(
            candidateUrl,
            Cloud189TvClient.AUTH_BASE,
            "https://e.189.cn",
            Cloud189TvClient.WEB_BASE,
            "https://m.cloud.189.cn",
        ).distinct()
        val cookieMap = buildMap {
            cookieUrls.forEach { u ->
                val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
                if (raw.isNotBlank()) put(u, raw)
            }
        }

        scope.launch {
            val res = Cloud189TvClient.exchangeSessionFromWebLogin(candidateUrl, cookieMap)
            res.onSuccess { session ->
                handledSuccess = true
                statusText = "登录成功！正在保存天翼云盘…"
                onSessionObtained(session)
            }.onFailure { err ->
                exchanging = false
                errorText = err.message ?: "换取天翼云盘会话失败，请重试"
                statusText = "请重试登录"
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.9f)
                .padding(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "天翼云盘官方网页登录",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Cloud189DialogButton(
                        icon = Icons.Outlined.Refresh,
                        label = "刷新",
                        onClick = {
                            errorText = null
                            exchanging = false
                            handledSuccess = false
                            webViewRef?.loadUrl(Cloud189TvClient.buildLoginWebUrl())
                        },
                        modifier = Modifier.testTag("cloud189_web_refresh_button"),
                    )
                    Cloud189DialogButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        label = "返回",
                        onClick = onBackToQr,
                        modifier = Modifier.testTag("cloud189_web_back_button"),
                    )
                }

                if (errorText != null) {
                    Surface(
                        color = Color(0xFF3A1E20),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorText.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (isNewAccount) {
                    AutoAddSubfoldersCheckbox(
                        checked = autoAddSubfolders,
                        onToggle = onToggleAutoAddSubfolders,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cloud189_web_auto_subfolders_checkbox"),
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.userAgentString = Cloud189TvClient.USER_AGENT
                                val cm = CookieManager.getInstance()
                                cm.setAcceptCookie(true)
                                cm.setAcceptThirdPartyCookies(this, true)
                                webChromeClient = WebChromeClient()
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val nextUrl = request?.url?.toString().orEmpty()
                                        if (isCloud189CallbackUrl(nextUrl)) {
                                            tryFinishWithUrl(nextUrl)
                                            return true
                                        }
                                        return false
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        pageLoading = true
                                        if (!url.isNullOrBlank() && isCloud189CallbackUrl(url)) {
                                            tryFinishWithUrl(url)
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        pageLoading = false
                                        if (!url.isNullOrBlank() && isCloud189CallbackUrl(url)) {
                                            tryFinishWithUrl(url)
                                        }
                                    }
                                }
                                webViewRef = this
                                loadUrl(loginUrl)
                            }
                        },
                        onRelease = { view ->
                            runCatching {
                                view.stopLoading()
                                view.destroy()
                            }
                        },
                    )
                    if (pageLoading || exchanging) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = if (exchanging) 0.85f else 0.35f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(color = Color(0xFF1A73E8))
                                if (exchanging) {
                                    Text(
                                        text = "登录成功，正在同步天翼云盘会话…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFF222222),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun isCloud189CallbackUrl(url: String): Boolean {
    if (url.isBlank()) return false
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    val host = uri.host.orEmpty().lowercase()
    val path = uri.path.orEmpty().lowercase()
    return (host.contains("m.cloud.189.cn") && path.contains("loginerrorpc")) ||
        (host.contains("cloud.189.cn") && (
            !uri.getQueryParameter("accessToken").isNullOrBlank() ||
                !uri.getQueryParameter("paras").isNullOrBlank() ||
                path.startsWith("/web/main")
            ))
}

@Composable
private fun Cloud189DialogButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bgColor = when {
        focused && primary -> Color(0xFFFFCA6B)
        focused -> MaterialTheme.colorScheme.primary
        primary -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fgColor = if (focused || primary) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onBackground

    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.04f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = bgColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fgColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fgColor,
                maxLines = 1,
            )
        }
    }
}

/** 解码服务端返回的二维码图片，并用 ZXing 校验其确实是可扫描的二维码（防止误展示图形验证码）。 */
private fun decodeOfficialQrBitmap(bytes: ByteArray): Bitmap? = runCatching {
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val w = bmp.width
    val h = bmp.height
    if (w < 64 || h < 64) return null
    val pixels = IntArray(w * h)
    bmp.getPixels(pixels, 0, w, 0, 0, w, h)
    val source = RGBLuminanceSource(w, h, pixels)
    val binary = BinaryBitmap(HybridBinarizer(source))
    val decoded = QRCodeReader().decode(binary)
    if (decoded.text.isNullOrBlank()) null else bmp
}.getOrNull()

private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? = runCatching {
    if (content.isBlank()) return null
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 1,
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(sizePx * sizePx)
    for (y in 0 until sizePx) {
        val offset = y * sizePx
        for (x in 0 until sizePx) {
            pixels[offset + x] = if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE
        }
    }
    Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
}.getOrNull()
