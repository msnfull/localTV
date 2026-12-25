package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.LocalStorageRepository
import com.example.core.MediaEntry
import com.example.core.SavedSource
import com.example.core.SortMode
import com.example.core.WebDavConfig
import com.example.ui.theme.WatchedGreen
import com.example.ui.theme.liquidGlassSurface
import kotlinx.coroutines.launch

/**
 * 纯 TV 遥控器友好型「添加文件夹」菜单：
 * - 避免直接跳转系统 SAF（部分电视盒底部「使用此文件夹」必须触摸/鼠标点击）
 * - 支持一键挂载 WebDAV（NAS / Alist / OpenList / 夸克 WebDAV）
 * - 支持在应用内用方向键浏览已有目录并固定任意子文件夹到首页
 * - 保留系统 SAF 目录选择作为兜底
 */
@Composable
fun TvAddFolderDialog(
    hasExistingSources: Boolean,
    onSelectWebDav: () -> Unit,
    onSelectSubfolderPicker: () -> Unit,
    onSelectSystemSaf: () -> Unit,
    onDismiss: () -> Unit,
    onSelectQuarkQr: (() -> Unit)? = null,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth(0.72f)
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
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "添加视频来源",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "方向键选择 · 确认键进入 · 返回键关闭",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (onSelectQuarkQr != null) {
                    AddOptionCard(
                        icon = LocalIcons.Cloud,
                        title = "夸克网盘（TV 扫码登录）",
                        subtitle = "手机夸克 App 扫电视二维码直连观看（参考 OpenList 夸克TV 方案，免部署服务器）",
                        onClick = onSelectQuarkQr,
                        modifier = Modifier
                            .focusRequester(firstFocus)
                            .testTag("add_option_quark_qr"),
                    )
                }

                AddOptionCard(
                    icon = LocalIcons.Cloud,
                    title = "存储空间（WebDAV / Alist）",
                    subtitle = "借鉴 TVBox 多账号管理：支持添加、编辑、删除、测试连接与自动识别 Alist / WebDAV",
                    onClick = onSelectWebDav,
                    modifier = Modifier
                        .then(if (onSelectQuarkQr == null) Modifier.focusRequester(firstFocus) else Modifier)
                        .testTag("add_option_webdav"),
                )

                if (hasExistingSources) {
                    AddOptionCard(
                        icon = LocalIcons.FolderOpen,
                        title = "从已添加目录固定子文件夹",
                        subtitle = "无需触摸系统授权弹窗，纯遥控器浏览并直接添加子目录到首页",
                        onClick = onSelectSubfolderPicker,
                        modifier = Modifier.testTag("add_option_subfolder"),
                    )
                }

                AddOptionCard(
                    icon = LocalIcons.CreateNewFolder,
                    title = "打开系统文件夹选择器（SAF）",
                    subtitle = "部分电视系统底部「使用此文件夹」按钮可能需要鼠标或触摸确认",
                    onClick = onSelectSystemSaf,
                    modifier = Modifier.testTag("add_option_saf"),
                )
            }
        }
    }
}

@Composable
internal fun AutoAddSubfoldersCheckbox(
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvFocusable(
                shape = shape,
                isSelected = false,
                focusedScale = 1.02f,
                onFocusStateChange = { focused = it },
                onClick = onToggle,
            )
            .clip(shape)
            .clickable(onClick = onToggle),
        shape = shape,
        color = when {
            focused -> MaterialTheme.colorScheme.primaryContainer
            else -> Color.Transparent
        },
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                    uncheckedColor = if (focused) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
            Text(
                text = "自动添加子文件夹",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (focused) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
            )
            Text(
                text = if (checked) "（仅添加直接子文件夹，不含父文件夹）" else "（默认仅添加当前文件夹）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ConfirmAddFolderDialog(
    folderName: String,
    onConfirm: (autoAddSubfolders: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var autoAddSubfolders by remember { mutableStateOf(false) }
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { confirmFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth(0.56f)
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
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = LocalIcons.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = "确认添加文件夹",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = folderName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                AutoAddSubfoldersCheckbox(
                    checked = autoAddSubfolders,
                    onToggle = { autoAddSubfolders = !autoAddSubfolders },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("saf_confirm_auto_subfolders"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DialogActionButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        label = "取消",
                        primary = false,
                        enabled = true,
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("saf_confirm_cancel_button"),
                    )
                    DialogActionButton(
                        icon = Icons.Outlined.Check,
                        label = "确定添加",
                        primary = true,
                        enabled = true,
                        onClick = { onConfirm(autoAddSubfolders) },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(confirmFocus)
                            .testTag("saf_confirm_add_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun AddOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.02f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (focused) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) {
                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                )
            }
        }
    }
}

private data class PickerCrumb(
    val uriString: String,
    val name: String,
    val isSafTree: Boolean,
)

/**
 * 纯遥控器应用内子文件夹选择器：
 * - 从已添加来源（SAF / 应用内置目录 / WebDAV）开始逐层浏览
 * - 顶部大号聚焦按钮「添加当前文件夹」直接用确认键固定到首页
 * - 返回键返回上一级目录或关闭弹窗
 */
@Composable
fun TvSubfolderPickerDialog(
    rootSources: List<SavedSource>,
    repository: LocalStorageRepository,
    onPinFolder: (uriString: String, displayName: String, isSafTree: Boolean, autoAddSubfolders: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val stack = remember { mutableStateListOf<PickerCrumb>() }
    var subFolders by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var autoAddSubfolders by remember { mutableStateOf(false) }
    val current = stack.lastOrNull()
    val pinFocus = remember { FocusRequester() }
    val firstItemFocus = remember { FocusRequester() }

    LaunchedEffect(current?.uriString) {
        if (current != null) {
            loading = true
            subFolders = repository.listDirectory(current.uriString, SortMode.NATURAL)
                .filter { it.isDirectory }
            loading = false
            runCatching { pinFocus.requestFocus() }
        } else {
            subFolders = emptyList()
            runCatching { firstItemFocus.requestFocus() }
        }
    }

    BackHandler(enabled = true) {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
        else onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth(0.78f)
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
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (current != null) {
                        var backFocused by remember { mutableStateOf(false) }
                        val backShape = RoundedCornerShape(10.dp)
                        Surface(
                            modifier = Modifier
                                .tvFocusable(
                                    shape = backShape,
                                    focusedScale = 1.04f,
                                    onFocusStateChange = { backFocused = it },
                                    onClick = { stack.removeAt(stack.lastIndex) },
                                )
                                .clip(backShape)
                                .clickable { stack.removeAt(stack.lastIndex) },
                            shape = backShape,
                            color = if (backFocused) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "上一级",
                                    tint = if (backFocused) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "上一级",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (backFocused) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onBackground,
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (current == null) "选择要固定的子文件夹" else stack.joinToString(" / ") { it.name },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "按确认键进入子目录 · 顶部「添加当前文件夹」直接固定到首页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 当前在某个目录内时，提供复选框与大号聚焦的「添加当前文件夹」按钮
                if (current != null) {
                    AutoAddSubfoldersCheckbox(
                        checked = autoAddSubfolders,
                        onToggle = { autoAddSubfolders = !autoAddSubfolders },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("picker_auto_subfolders_toggle"),
                    )
                    var pinFocused by remember { mutableStateOf(false) }
                    val pinShape = RoundedCornerShape(12.dp)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(pinFocus)
                            .tvFocusable(
                                shape = pinShape,
                                focusedScale = 1.02f,
                                onFocusStateChange = { pinFocused = it },
                                onClick = {
                                    onPinFolder(current.uriString, current.name, current.isSafTree, autoAddSubfolders)
                                },
                            )
                            .clip(pinShape)
                            .clickable {
                                onPinFolder(current.uriString, current.name, current.isSafTree, autoAddSubfolders)
                            }
                            .testTag("pin_current_folder_button"),
                        shape = pinShape,
                        color = if (pinFocused) Color(0xFFFFCA6B) else MaterialTheme.colorScheme.primary,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (autoAddSubfolders) "仅添加「${current.name}」的直接子文件夹到首页"
                                else "添加当前文件夹「${current.name}」到首页",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 300.dp),
                ) {
                    when {
                        loading -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }

                        current == null -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(rootSources, key = { _, s -> s.uriString }) { idx, src ->
                                    PickerRow(
                                        icon = if (src.isWebDav) LocalIcons.Cloud else LocalIcons.Folder,
                                        title = src.displayName,
                                        subtitle = if (src.isWebDav) "WebDAV 目录 · 确认进入" else "本地/内置目录 · 确认进入",
                                        onClick = {
                                            stack.add(PickerCrumb(src.uriString, src.displayName, src.isSafTree))
                                        },
                                        modifier = if (idx == 0) Modifier.focusRequester(firstItemFocus) else Modifier,
                                    )
                                }
                            }
                        }

                        subFolders.isEmpty() -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "此目录下没有更深层子文件夹，可直接点击上方按钮添加",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        else -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(subFolders, key = { _, e -> e.key }) { _, dir ->
                                    PickerRow(
                                        icon = LocalIcons.FolderOpen,
                                        title = dir.name,
                                        subtitle = "子文件夹 · 按确认进入",
                                        onClick = {
                                            stack.add(PickerCrumb(dir.uriString, dir.name, current.isSafTree))
                                        },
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

@Composable
private fun PickerRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.015f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 轻量 WebDAV 挂载弹窗（纯 D-Pad 操作）：
 * - 支持测试连接并反馈目录条目数或具体错误原因
 * - 凭据保存在应用私有 SharedPreferences 中，不在界面或 URL 中明文泄露
 */
@Composable
fun WebDavMountDialog(
    onTestConnection: suspend (WebDavConfig) -> Result<Int>,
    onMount: (WebDavConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var url by remember { mutableStateOf("http://") }
    var displayName by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusSuccess by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val urlFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { urlFocus.requestFocus() }
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    )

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
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = LocalIcons.Cloud,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = "挂载 WebDAV 服务器",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = "兼容 Alist / OpenList / 群晖 / 飞牛 / 夸克 WebDAV，支持 HTTP 与 HTTPS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; statusText = null },
                    singleLine = true,
                    label = { Text("服务器地址（如 http://192.168.1.10:5244/dav）") },
                    colors = textFieldColors,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(urlFocus)
                        .testTag("webdav_url_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        singleLine = true,
                        label = { Text("显示名称（可选）") },
                        colors = textFieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("webdav_name_input"),
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it; statusText = null },
                        singleLine = true,
                        label = { Text("用户名（可选）") },
                        colors = textFieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("webdav_user_input"),
                    )
                }

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; statusText = null },
                    singleLine = true,
                    label = { Text("密码（可选）") },
                    visualTransformation = PasswordVisualTransformation(),
                    colors = textFieldColors,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("webdav_pass_input"),
                )

                if (statusText != null) {
                    Text(
                        text = statusText.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (statusSuccess) WatchedGreen else MaterialTheme.colorScheme.error,
                    )
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DialogActionButton(
                        icon = Icons.Outlined.Refresh,
                        label = if (testing) "正在测试…" else "测试连接",
                        primary = false,
                        enabled = !testing,
                        onClick = {
                            val cleanUrl = url.trim()
                            if (cleanUrl.isEmpty() || cleanUrl == "http://" || cleanUrl == "https://") {
                                statusSuccess = false
                                statusText = "请先输入完整的 WebDAV 地址"
                                return@DialogActionButton
                            }
                            testing = true
                            statusText = null
                            scope.launch {
                                val res = onTestConnection(
                                    WebDavConfig(cleanUrl, displayName, username, password)
                                )
                                testing = false
                                res.onSuccess { count ->
                                    statusSuccess = true
                                    statusText = "连接成功！根目录共读取到 $count 个项目"
                                }.onFailure { err ->
                                    statusSuccess = false
                                    statusText = err.message ?: "连接失败，请检查地址和账号"
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("webdav_test_button"),
                    )

                    DialogActionButton(
                        icon = Icons.Outlined.Check,
                        label = "挂载并打开",
                        primary = true,
                        enabled = !testing,
                        onClick = {
                            val cleanUrl = url.trim()
                            if (cleanUrl.isEmpty() || cleanUrl == "http://" || cleanUrl == "https://") {
                                statusSuccess = false
                                statusText = "请先输入完整的 WebDAV 地址"
                                return@DialogActionButton
                            }
                            onMount(WebDavConfig(cleanUrl, displayName, username, password))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("webdav_mount_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun DialogActionButton(
    icon: ImageVector,
    label: String,
    primary: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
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
            .tvFocusable(
                shape = shape,
                focusedScale = 1.03f,
                onFocusStateChange = { focused = it },
                onClick = { if (enabled) onClick() },
            )
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick),
        shape = shape,
        color = bgColor.copy(alpha = if (enabled) 1f else 0.55f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = fgColor,
                maxLines = 1,
            )
        }
    }
}
