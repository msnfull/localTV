package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.Cloud189Session
import com.example.core.Cloud189TvClient
import com.example.core.StorageAccount
import com.example.core.StorageProtocol
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 天翼云盘官方登录弹窗（参考 OpenList 推荐的官方 unifyLoginForPC 登录流程）：
 * - 直接内嵌天翼官方统一登录页，原生支持官方可识别二维码扫码、短信验证码及滑块验证
 * - 避免自拼二维码接口导致的「欢迎来到天翼」网页误跳转问题
 * - 登录成功后自动交换 Session 并持久化，随设置备份导出
 */
@Composable
fun Cloud189QrLoginDialog(
    existingAccount: StorageAccount? = null,
    onLoginSuccess: (StorageAccount, autoAddSubfolders: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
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

    Cloud189WebLoginDialog(
        title = if (existingAccount != null) "天翼云盘重新登录授权" else "天翼云盘官方登录",
        isNewAccount = existingAccount == null,
        autoAddSubfolders = autoAddSubfolders,
        onToggleAutoAddSubfolders = { autoAddSubfolders = !autoAddSubfolders },
        onSessionObtained = finishWithSession,
        onDismiss = onDismiss,
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Cloud189WebLoginDialog(
    title: String,
    isNewAccount: Boolean,
    autoAddSubfolders: Boolean,
    onToggleAutoAddSubfolders: () -> Unit,
    onSessionObtained: (Cloud189Session) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val loginUrl = remember { Cloud189TvClient.buildLoginWebUrl() }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageLoading by remember { mutableStateOf(true) }
    var exchanging by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("请在下方官方页面切换「扫码登录」、「短信验证码」或「密码登录」") }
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
                errorText = err.message ?: "换取天翼云盘会话失败，请点击刷新重试"
                statusText = "登录未完成，请重试"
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
                        text = title,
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
                            statusText = "正在重新加载天翼官方登录页…"
                            webViewRef?.loadUrl(Cloud189TvClient.buildLoginWebUrl())
                        },
                        modifier = Modifier.testTag("cloud189_qr_refresh_button"),
                    )
                    Cloud189DialogButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        label = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.testTag("cloud189_qr_cancel_button"),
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
                        text = "$statusText（如提示设备锁，请先在 e.dlife.cn 关闭后重试）",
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
                            .testTag("cloud189_auto_subfolders_checkbox"),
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
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bgColor = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fgColor = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground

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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
