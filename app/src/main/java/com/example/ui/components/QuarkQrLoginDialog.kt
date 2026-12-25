package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.QuarkPollResult
import com.example.core.QuarkQrCode
import com.example.core.QuarkTvClient
import com.example.core.StorageAccount
import com.example.core.StorageProtocol
import com.example.ui.theme.WatchedGreen
import com.example.ui.theme.liquidGlassSurface
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * 夸克TV 扫码登录弹窗（参考 OpenList `drivers/quark_uc_tv` 流程）：
 * - 打开自动请求二维码并在后台每 2.5 秒轮询授权状态
 * - 倒计时 120 秒（过期后自动停止轮询并聚焦「刷新二维码」）
 * - 扫码成功后自动保存 StorageAccount 并支持切换「原画直链 / 转码流畅」
 */
@Composable
fun QuarkQrLoginDialog(
    existingAccount: StorageAccount? = null,
    onLoginSuccess: (StorageAccount, autoAddSubfolders: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var reloadNonce by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var qrCode by remember { mutableStateOf<QuarkQrCode?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf("正在获取夸克TV 登录二维码…") }
    var statusOk by remember { mutableStateOf(false) }
    var remainSec by remember { mutableIntStateOf(120) }
    var expired by remember { mutableStateOf(false) }
    var linkMethod by remember(existingAccount) {
        mutableStateOf(existingAccount?.quarkLinkMethod?.ifBlank { "download" } ?: "download")
    }
    var autoAddSubfolders by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }

    val refreshFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }

    // 1. 请求二维码
    LaunchedEffect(reloadNonce) {
        loading = true
        expired = false
        completed = false
        errorMsg = null
        statusOk = false
        statusMsg = "正在获取夸克TV 登录二维码…"
        qrCode = null
        qrBitmap = null
        remainSec = 120

        val res = QuarkTvClient.requestQrCode(existingAccount?.deviceId.orEmpty())
        res.onSuccess { code ->
            val bmp = decodeBase64Bitmap(code.qrDataBase64)
            if (bmp == null) {
                errorMsg = "二维码图片解析失败，请点击刷新重试"
            } else {
                qrCode = code
                qrBitmap = bmp
                statusMsg = "请打开手机「夸克 App」扫一扫，并在手机上确认登录"
            }
        }.onFailure { err ->
            errorMsg = err.message ?: "获取二维码失败"
        }
        loading = false
    }

    // 2. 自动轮询 + 120 秒倒计时
    LaunchedEffect(qrCode, expired, completed) {
        val code = qrCode ?: return@LaunchedEffect
        if (expired || completed) return@LaunchedEffect

        var ticks = 0
        while (remainSec > 0 && !completed) {
            delay(1000L)
            remainSec = (remainSec - 1).coerceAtLeast(0)
            ticks++
            if (ticks % 2 == 0 || ticks == 1) {
                when (val poll = QuarkTvClient.pollQrLogin(code.deviceId, code.queryToken)) {
                    QuarkPollResult.Pending -> Unit
                    QuarkPollResult.Expired -> {
                        expired = true
                        errorMsg = "二维码已过期（超过 120 秒未确认），请点击「刷新二维码」重试"
                        return@LaunchedEffect
                    }
                    is QuarkPollResult.Error -> {
                        // 临时网络抖动只提示状态，不立刻终止倒计时
                        statusMsg = poll.message
                    }
                    is QuarkPollResult.Success -> {
                        completed = true
                        statusOk = true
                        statusMsg = "登录成功！正在保存夸克网盘…"
                        val accountId = existingAccount?.id ?: UUID.randomUUID().toString()
                        QuarkTvClient.cacheAccessToken(accountId, poll.accessToken)
                        val account = StorageAccount(
                            id = accountId,
                            name = existingAccount?.name?.ifBlank { "夸克网盘" } ?: "夸克网盘",
                            serverUrl = QuarkTvClient.API_BASE,
                            initialPath = "",
                            protocol = StorageProtocol.QUARK_TV,
                            addedAt = existingAccount?.addedAt ?: System.currentTimeMillis(),
                            deviceId = poll.deviceId,
                            refreshToken = poll.refreshToken,
                            queryToken = code.queryToken,
                            quarkLinkMethod = linkMethod,
                        )
                        onLoginSuccess(account, existingAccount == null && autoAddSubfolders)
                        return@LaunchedEffect
                    }
                }
            }
        }
        if (!completed) {
            expired = true
            errorMsg = "二维码已过期，请点击「刷新二维码」重新扫码"
        }
    }

    LaunchedEffect(errorMsg, expired, loading) {
        if (!loading && (errorMsg != null || expired)) {
            runCatching { refreshFocus.requestFocus() }
        } else if (!loading && qrBitmap != null) {
            runCatching { cancelFocus.requestFocus() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .padding(16.dp)
                .liquidGlassSurface(
                    shape = RoundedCornerShape(26.dp),
                    topTint = Color(0x3CF0F8FF),
                    midTint = Color(0xD40C1B30),
                    bottomTint = Color(0xEC06101E),
                    edgeWidth = 1.dp,
                    edgeBrightAlpha = 0.48f,
                    edgeMidAlpha = 0.18f,
                ),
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
                                contentDescription = "夸克TV 登录二维码",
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
                                    text = if (expired) "二维码已过期" else "加载失败",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFF333333),
                                )
                            }
                        }
                    }
                }

                // 右侧：说明、倒计时、画质切换与遥控器按钮
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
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
                            text = if (existingAccount != null) "夸克TV 重新扫码授权" else "夸克TV 扫码登录",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }

                    Text(
                        text = "参考 OpenList「夸克TV」接口（仅自用分支）：扫码一次自动保存 Refresh Token 与设备 ID，后续自动续期。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

                    // 播放画质偏好（原画直链 / 转码流畅）
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "播放模式",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        QuarkModeChip(
                            label = "原画直链",
                            selected = linkMethod == "download",
                            onClick = { linkMethod = "download" },
                            modifier = Modifier.testTag("quark_mode_download"),
                        )
                        QuarkModeChip(
                            label = "转码流畅",
                            selected = linkMethod == "streaming",
                            onClick = { linkMethod = "streaming" },
                            modifier = Modifier.testTag("quark_mode_streaming"),
                        )
                    }

                    if (existingAccount == null) {
                        AutoAddSubfoldersCheckbox(
                            checked = autoAddSubfolders,
                            onToggle = { autoAddSubfolders = !autoAddSubfolders },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("quark_auto_subfolders_checkbox"),
                        )
                    }

                    Spacer(Modifier.height(2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QuarkDialogButton(
                            icon = Icons.Outlined.Refresh,
                            label = "刷新二维码",
                            primary = errorMsg != null || expired,
                            onClick = { reloadNonce++ },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(refreshFocus)
                                .testTag("quark_qr_refresh_button"),
                        )
                        QuarkDialogButton(
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            label = "取消",
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(cancelFocus)
                                .testTag("quark_qr_cancel_button"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuarkModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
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
        color = when {
            focused -> MaterialTheme.colorScheme.primary
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
    ) {
        Text(
            text = if (selected) "✓ $label" else label,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                focused -> MaterialTheme.colorScheme.onPrimary
                selected -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onBackground
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun QuarkDialogButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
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

private fun decodeBase64Bitmap(rawBase64: String): Bitmap? = runCatching {
    val clean = rawBase64.substringAfter("base64,", rawBase64).trim()
    val bytes = Base64.decode(clean, Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}.getOrNull()
