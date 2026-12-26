package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.AspectMode
import com.example.core.PlayerSettings
import com.example.core.RemoteThumbPolicy
import com.example.core.ThumbMode
import com.example.core.formatFileSize

/**
 * 纯 TV 遥控器优化设置窗：
 * - 移除难以用方向键操作的 Slider / 开关，全部改为「◀ 值 ▶」直调行与确认键切换行
 * - 打开自动聚焦首项，返回键随时关闭
 */
@Composable
fun SettingsDialog(
    settings: PlayerSettings,
    cacheSizeBytes: Long,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onClearCache: () -> Unit,
    onExportSettings: (includeCredentials: Boolean) -> Unit,
    onImportSettings: () -> Unit,
    onExportCloudLogins: () -> Unit = {},
    onImportCloudLogins: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    var exportIncludeCredentials by remember { mutableStateOf(true) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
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
                .fillMaxWidth(0.9f)
                .widthIn(max = 620.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "设置与遥控器指南",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "按返回关闭",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 缩略图模式
                SectionTitle("缩略图采样引擎")
                ThumbMode.entries.forEachIndexed { idx, mode ->
                    val selected = settings.thumbMode == mode
                    var focused by remember { mutableStateOf(false) }
                    val shape = RoundedCornerShape(12.dp)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier)
                            .tvFocusable(
                                shape = shape,
                                isSelected = selected,
                                focusedScale = 1.02f,
                                onFocusStateChange = { focused = it },
                                onClick = { onUpdateSettings { it.copy(thumbMode = mode) } },
                            )
                            .clip(shape)
                            .clickable { onUpdateSettings { it.copy(thumbMode = mode) } }
                            .testTag("thumb_mode_${mode.name.lowercase()}"),
                        color = when {
                            focused -> MaterialTheme.colorScheme.primary
                            selected -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = shape,
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = (if (selected) "✓ " else "") + mode.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = when {
                                    focused -> MaterialTheme.colorScheme.onPrimary
                                    selected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onBackground
                                },
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (focused) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 远程缩略图策略
                TvSettingStepperRow(
                    label = "远程自动抓缩略图",
                    valueText = settings.remoteThumbPolicy.label,
                    onStep = { dir ->
                        val modes = RemoteThumbPolicy.entries
                        val nextIdx = (settings.remoteThumbPolicy.ordinal + dir + modes.size) % modes.size
                        onUpdateSettings { it.copy(remoteThumbPolicy = modes[nextIdx]) }
                    },
                    modifier = Modifier.testTag("remote_thumb_policy_row"),
                )
                Text(
                    text = "夸克网盘优先使用官方缩略图（不自动抽视频帧）；最近观看的视频会自动保存播放画面。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                // 清理缓存
                val clearShape = RoundedCornerShape(12.dp)
                var clearFocused by remember { mutableStateOf(false) }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusable(
                            shape = clearShape,
                            focusedScale = 1.02f,
                            onFocusStateChange = { clearFocused = it },
                            onClick = { if (cacheSizeBytes > 0L) onClearCache() },
                        )
                        .clip(clearShape)
                        .clickable(enabled = cacheSizeBytes > 0L) { onClearCache() }
                        .testTag("clear_cache_button"),
                    shape = clearShape,
                    color = if (clearFocused) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = LocalIcons.DeleteSweep,
                            contentDescription = null,
                            tint = if (clearFocused) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "清理本地缩略图缓存",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (clearFocused) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = if (cacheSizeBytes > 0L) "已占用 ${formatFileSize(cacheSizeBytes)}（上限 150 MB 自动淘汰）"
                                else "当前缓存为空",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (clearFocused) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // 默认播放偏好（全方向键直调）
                SectionTitle("默认播放偏好（左/右键调整）")

                TvSettingStepperRow(
                    label = "继续观看显示",
                    valueText = if (settings.continueWatchingPerFolderOnly) "仅每文件夹最后播放" else "显示全部最近视频",
                    onStep = {
                        onUpdateSettings { it.copy(continueWatchingPerFolderOnly = !it.continueWatchingPerFolderOnly) }
                    },
                )

                TvSettingStepperRow(
                    label = "播完自动连播",
                    valueText = if (settings.autoPlayNext) "开启（立即切换）" else "关闭",
                    onStep = { onUpdateSettings { it.copy(autoPlayNext = !it.autoPlayNext) } },
                )

                TvSettingStepperRow(
                    label = "默认画面比例",
                    valueText = settings.aspectMode.label,
                    onStep = { dir ->
                        val modes = AspectMode.entries
                        val nextIdx = (settings.aspectMode.ordinal + dir + modes.size) % modes.size
                        onUpdateSettings { it.copy(aspectMode = modes[nextIdx]) }
                    },
                )

                TvSettingStepperRow(
                    label = "默认字幕字号",
                    valueText = "${settings.subSizeSp} sp",
                    onStep = { dir ->
                        val next = (settings.subSizeSp + dir * 2).coerceIn(14, 48)
                        onUpdateSettings { it.copy(subSizeSp = next) }
                    },
                )

                TvSettingStepperRow(
                    label = "默认字幕高度",
                    valueText = "${settings.subBottomPercent}%",
                    onStep = { dir ->
                        val next = (settings.subBottomPercent + dir * 2).coerceIn(2, 50)
                        onUpdateSettings { it.copy(subBottomPercent = next) }
                    },
                )

                TvSettingStepperRow(
                    label = "字幕半透明底框",
                    valueText = if (settings.subBackdrop) "开启" else "关闭",
                    onStep = { onUpdateSettings { it.copy(subBackdrop = !it.subBackdrop) } },
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // 备份与导出
                SectionTitle("备份与导出")
                TvSettingSwitchRow(
                    label = "导出包含 WebDAV/Alist 密码",
                    statusText = if (exportIncludeCredentials) "已开启（默认）" else "已关闭",
                    checked = exportIncludeCredentials,
                    onCheckedChange = { exportIncludeCredentials = it },
                    modifier = Modifier.testTag("export_credentials_toggle_row"),
                )
                Text(
                    text = "夸克与天翼云盘登录信息始终包含，导入后无需重新扫码；上方开关控制是否同时导出 WebDAV/Alist 密码（默认开启）。请妥善保管备份文件。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SettingsActionButton(
                        icon = LocalIcons.Download,
                        label = "导出设置",
                        primary = true,
                        onClick = { onExportSettings(exportIncludeCredentials) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_settings_button"),
                    )
                    SettingsActionButton(
                        icon = LocalIcons.Upload,
                        label = "导入设置",
                        primary = false,
                        onClick = onImportSettings,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_settings_button"),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "单独导入导出已扫码登录的夸克与天翼网盘（切换设备免重登）；默认追加导入，遇到同 ID 或同一账号时会弹出确认是否覆盖。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SettingsActionButton(
                        icon = LocalIcons.Download,
                        label = "导出已登录网盘",
                        primary = false,
                        onClick = onExportCloudLogins,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_cloud_logins_button"),
                    )
                    SettingsActionButton(
                        icon = LocalIcons.Upload,
                        label = "导入网盘登录",
                        primary = false,
                        onClick = onImportCloudLogins,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_cloud_logins_button"),
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // 遥控器快捷键说明
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = LocalIcons.Tv,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    SectionTitle("遥控器快捷键")
                }
                val shortcuts = listOf(
                    "确认" to "播放 / 暂停；浏览时打开；快进中立即跳转",
                    "左 / 右" to "快退 / 快进，长按加速并预览缩略图",
                    "上" to "播放中显示 / 隐藏进度条",
                    "下 / 菜单" to "弹出缩略图选集抽屉；浏览时长按/菜单键预览帧",
                    "频道±" to "上一集 / 下一集",
                    "返回" to "取消快进 → 逐层关闭 → 连按两次退出",
                )
                shortcuts.forEach { (key, desc) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = key,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .width(82.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSettingSwitchRow(
    label: String,
    statusText: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionLeft -> { onCheckedChange(false); true }
                        Key.DirectionRight -> { onCheckedChange(true); true }
                        else -> false
                    }
                } else false
            }
            .tvFocusable(
                shape = shape,
                focusedScale = 1.02f,
                onFocusStateChange = { focused = it },
                onClick = { onCheckedChange(!checked) },
            )
            .clip(shape)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (focused) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.primary,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = if (focused) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier.testTag("export_credentials_switch"),
            )
        }
    }
}

@Composable
private fun TvSettingStepperRow(
    label: String,
    valueText: String,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionLeft -> { onStep(-1); true }
                        Key.DirectionRight -> { onStep(1); true }
                        else -> false
                    }
                } else false
            }
            .tvFocusable(
                shape = shape,
                focusedScale = 1.02f,
                onFocusStateChange = { focused = it },
                onClick = { onStep(1) },
            )
            .clip(shape)
            .clickable { onStep(1) },
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (focused) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "◀  $valueText  ▶",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (focused) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun SettingsActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.03f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = when {
            focused -> MaterialTheme.colorScheme.primary
            primary -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    focused -> MaterialTheme.colorScheme.onPrimary
                    primary -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onBackground
                },
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    focused -> MaterialTheme.colorScheme.onPrimary
                    primary -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onBackground
                },
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onBackground,
    )
}
