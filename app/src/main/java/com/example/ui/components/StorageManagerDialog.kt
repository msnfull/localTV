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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.runtime.mutableStateMapOf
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
import com.example.core.StorageAccount
import com.example.core.StorageProtocol
import com.example.ui.theme.WatchedGreen
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 借鉴 TVBox 修改版「存储空间」界面的纯遥控器多账号管理页：
 * - 顶部：| 存储空间 + 「添加」+「删除模式」+「返回」
 * - 列表：每个账号支持 点击直接浏览、测试连接、⚙ 编辑账号、🗑 删除账号
 * - 同时兼容标准 WebDAV 与 Alist / OpenList v3 REST API
 */
@Composable
fun StorageManagerDialog(
    accounts: List<StorageAccount>,
    onOpenAccount: (StorageAccount) -> Unit,
    onSaveAccount: (StorageAccount, autoAddSubfolders: Boolean) -> Unit,
    onDeleteAccount: (StorageAccount) -> Unit,
    onTestAccount: suspend (StorageAccount) -> Result<Pair<StorageProtocol, Int>>,
    onDismiss: () -> Unit,
    initialEditingAccount: StorageAccount? = null,
    openAddImmediately: Boolean = false,
    openQuarkQrImmediately: Boolean = false,
    openCloud189QrImmediately: Boolean = false,
    onOpenAccountAfterLogin: ((StorageAccount) -> Unit)? = null,
    onExportCloudLogins: (() -> Unit)? = null,
    onImportCloudLogins: (() -> Unit)? = null,
) {
    var editingAccount by remember(initialEditingAccount) { mutableStateOf(initialEditingAccount) }
    var showCreateDialog by remember(openAddImmediately) { mutableStateOf(openAddImmediately) }
    var showQuarkQrDialog by remember(openQuarkQrImmediately) { mutableStateOf(openQuarkQrImmediately) }
    var rescanQuarkTarget by remember { mutableStateOf<StorageAccount?>(null) }
    var showCloud189QrDialog by remember(openCloud189QrImmediately) { mutableStateOf(openCloud189QrImmediately) }
    var rescanCloud189Target by remember { mutableStateOf<StorageAccount?>(null) }
    var pendingDelete by remember { mutableStateOf<StorageAccount?>(null) }
    var deleteMode by remember { mutableStateOf(false) }

    val rowStatuses = remember { mutableStateMapOf<String, Pair<Boolean, String>>() }
    val testingIds = remember { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()
    val addFocus = remember { FocusRequester() }
    val firstRowFocus = remember { FocusRequester() }

    LaunchedEffect(accounts.size) {
        if (accounts.isEmpty()) runCatching { addFocus.requestFocus() }
        else runCatching { firstRowFocus.requestFocus() }
    }

    BackHandler(enabled = true) {
        when {
            pendingDelete != null -> pendingDelete = null
            showCloud189QrDialog || rescanCloud189Target != null -> {
                showCloud189QrDialog = false
                rescanCloud189Target = null
            }
            showQuarkQrDialog || rescanQuarkTarget != null -> {
                showQuarkQrDialog = false
                rescanQuarkTarget = null
            }
            showCreateDialog || editingAccount != null -> {
                showCreateDialog = false
                editingAccount = null
            }
            deleteMode -> deleteMode = false
            else -> onDismiss()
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
                .fillMaxWidth(0.86f)
                .padding(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // TVBox 风格顶栏：| 存储空间 + 添加 / 删除模式 / 返回
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(22.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    Text(
                        text = "存储空间",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "${accounts.size} 个账号",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))

                    StorageTopAction(
                        icon = LocalIcons.Cloud,
                        label = "夸克扫码",
                        primary = true,
                        onClick = {
                            rescanQuarkTarget = null
                            showQuarkQrDialog = true
                        },
                        modifier = Modifier
                            .then(if (accounts.isEmpty()) Modifier.focusRequester(addFocus) else Modifier)
                            .testTag("storage_quark_qr_button"),
                    )
                    StorageTopAction(
                        icon = LocalIcons.Cloud,
                        label = "天翼扫码",
                        onClick = {
                            rescanCloud189Target = null
                            showCloud189QrDialog = true
                        },
                        modifier = Modifier.testTag("storage_cloud189_qr_button"),
                    )
                    StorageTopAction(
                        icon = Icons.Outlined.Add,
                        label = "添加",
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.testTag("storage_add_button"),
                    )
                    if (accounts.isNotEmpty()) {
                        StorageTopAction(
                            icon = Icons.Outlined.Delete,
                            label = if (deleteMode) "完成删除" else "删除模式",
                            destructive = deleteMode,
                            onClick = { deleteMode = !deleteMode },
                            modifier = Modifier.testTag("storage_delete_mode_button"),
                        )
                    }
                    StorageTopAction(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        label = "返回",
                        onClick = onDismiss,
                        modifier = Modifier.testTag("storage_close_button"),
                    )
                }

                if (onExportCloudLogins != null && onImportCloudLogins != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "换机迁移（默认追加，重复账号弹窗确认是否覆盖）：",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        StorageTopAction(
                            icon = LocalIcons.Download,
                            label = "导出已登录网盘",
                            onClick = onExportCloudLogins,
                            modifier = Modifier.testTag("storage_export_cloud_logins_button"),
                        )
                        StorageTopAction(
                            icon = LocalIcons.Upload,
                            label = "导入网盘登录",
                            onClick = onImportCloudLogins,
                            modifier = Modifier.testTag("storage_import_cloud_logins_button"),
                        )
                    }
                }

                if (deleteMode) {
                    Surface(
                        color = Color(0xFF3A1E20),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "删除模式已开启：按确认键选择账号即可删除（不会删除服务器上的文件）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                if (accounts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = LocalIcons.Cloud,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                modifier = Modifier.size(44.dp),
                            )
                            Text(
                                text = "暂未添加 WebDAV / Alist 存储空间",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = "点击右上角「添加」挂载 Alist、OpenList、群晖、飞牛或夸克 WebDAV",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 330.dp),
                    ) {
                        itemsIndexed(accounts, key = { _, it -> it.id }) { idx, acc ->
                            val isTesting = testingIds[acc.id] == true
                            val status = rowStatuses[acc.id]
                            StorageAccountRow(
                                account = acc,
                                deleteMode = deleteMode,
                                isTesting = isTesting,
                                status = status,
                                onPrimaryClick = {
                                    if (deleteMode) pendingDelete = acc
                                    else onOpenAccount(acc)
                                },
                                onTestClick = {
                                    if (isTesting) return@StorageAccountRow
                                    testingIds[acc.id] = true
                                    rowStatuses.remove(acc.id)
                                    scope.launch {
                                        val res = onTestAccount(acc)
                                        testingIds[acc.id] = false
                                        res.onSuccess { (proto, count) ->
                                            rowStatuses[acc.id] = true to "连接正常（${proto.shortLabel} · $count 项）"
                                        }.onFailure { err ->
                                            rowStatuses[acc.id] = false to (err.message ?: "连接失败")
                                        }
                                    }
                                },
                                onEditClick = { editingAccount = acc },
                                onDeleteClick = { pendingDelete = acc },
                                modifier = if (idx == 0) Modifier.focusRequester(firstRowFocus) else Modifier,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        StorageAccountEditDialog(
            initial = null,
            onTestAccount = onTestAccount,
            onSave = { acc, autoSubs ->
                showCreateDialog = false
                onSaveAccount(acc, autoSubs)
            },
            onDismiss = { showCreateDialog = false },
        )
    }

    if (showQuarkQrDialog || rescanQuarkTarget != null) {
        QuarkQrLoginDialog(
            existingAccount = rescanQuarkTarget,
            onLoginSuccess = { acc, autoSubs ->
                val isNew = rescanQuarkTarget == null
                showQuarkQrDialog = false
                rescanQuarkTarget = null
                rowStatuses.remove(acc.id)
                onSaveAccount(acc, autoSubs)
                if (isNew && !autoSubs && onOpenAccountAfterLogin != null) {
                    onOpenAccountAfterLogin(acc)
                } else if (isNew && autoSubs) {
                    onDismiss()
                }
            },
            onDismiss = {
                showQuarkQrDialog = false
                rescanQuarkTarget = null
            },
        )
    }

    if (showCloud189QrDialog || rescanCloud189Target != null) {
        Cloud189QrLoginDialog(
            existingAccount = rescanCloud189Target,
            onLoginSuccess = { acc, autoSubs ->
                val isNew = rescanCloud189Target == null
                showCloud189QrDialog = false
                rescanCloud189Target = null
                rowStatuses.remove(acc.id)
                onSaveAccount(acc, autoSubs)
                if (isNew && !autoSubs && onOpenAccountAfterLogin != null) {
                    onOpenAccountAfterLogin(acc)
                } else if (isNew && autoSubs) {
                    onDismiss()
                }
            },
            onDismiss = {
                showCloud189QrDialog = false
                rescanCloud189Target = null
            },
        )
    }

    editingAccount?.let { acc ->
        StorageAccountEditDialog(
            initial = acc,
            onTestAccount = onTestAccount,
            onSave = { updated, _ ->
                editingAccount = null
                rowStatuses.remove(updated.id)
                onSaveAccount(updated, false)
            },
            onRescanQuark = when {
                acc.isQuarkTv -> ({
                    editingAccount = null
                    rescanQuarkTarget = acc
                })
                acc.isCloud189Tv -> ({
                    editingAccount = null
                    rescanCloud189Target = acc
                })
                else -> null
            },
            onDismiss = { editingAccount = null },
        )
    }

    pendingDelete?.let { target ->
        TvActionDialog(
            title = "确定删除「${target.name}」？",
            subtitle = "仅移除本机保存的地址与账号密码，不会删除服务器上的任何文件。",
            actions = listOf(
                TvDialogAction("取消", Icons.AutoMirrored.Outlined.ArrowBack) {
                    pendingDelete = null
                },
                TvDialogAction("确定删除", Icons.Outlined.Delete, isDestructive = true) {
                    val toDelete = target
                    pendingDelete = null
                    rowStatuses.remove(toDelete.id)
                    onDeleteAccount(toDelete)
                    if (accounts.size <= 1) deleteMode = false
                },
            ),
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun StorageAccountRow(
    account: StorageAccount,
    deleteMode: Boolean,
    isTesting: Boolean,
    status: Pair<Boolean, String>?,
    onPrimaryClick: () -> Unit,
    onTestClick: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rowShape = RoundedCornerShape(14.dp)
    var mainFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 左侧主体：点击直接浏览（删除模式下点击触发删除确认）
        Surface(
            modifier = modifier
                .weight(1f)
                .tvFocusable(
                    shape = rowShape,
                    focusedScale = 1.015f,
                    onFocusStateChange = { mainFocused = it },
                    onClick = onPrimaryClick,
                )
                .clip(rowShape)
                .clickable(onClick = onPrimaryClick)
                .testTag("storage_account_row"),
            shape = rowShape,
            color = when {
                deleteMode && mainFocused -> Color(0xFF4F2226)
                mainFocused -> MaterialTheme.colorScheme.surfaceContainerHigh
                deleteMode -> Color(0xFF2B181A)
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (deleteMode) Color(0xFF5A2327)
                            else MaterialTheme.colorScheme.primaryContainer
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (deleteMode) Icons.Outlined.Delete else LocalIcons.Cloud,
                        contentDescription = null,
                        tint = if (deleteMode) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = account.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (mainFocused) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = account.protocol.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        val authLabel = when {
                            account.isCloud189Tv -> if (account.cloud189SessionKey.isNotBlank()) "已扫码授权" else "需扫码"
                            account.isQuarkTv -> if (account.refreshToken.isNotBlank()) "已扫码授权" else "需扫码"
                            account.username.isNotBlank() && account.password.isNotBlank() -> "账号+密码"
                            account.password.isNotBlank() -> "已设密码"
                            account.username.isNotBlank() -> "已设账号"
                            else -> "匿名"
                        }
                        Text(
                            text = authLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = when {
                            account.isCloud189Tv -> {
                                val spaceHint = if (account.cloud189FamilySessionKey.isNotBlank()) "个人云 + 家庭云" else "个人云直连"
                                "天翼TV · $spaceHint"
                            }
                            account.isQuarkTv -> {
                                val modeLabel = if (account.quarkLinkMethod == "streaming") "转码流畅" else "原画直链"
                                "夸克TV 直连 · $modeLabel"
                            }
                            else -> "${account.normalizedServerUrl}${account.normalizedInitialPath}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isTesting) {
                        Text(
                            text = "正在测试连接…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else if (status != null) {
                        Text(
                            text = status.second,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status.first) WatchedGreen else MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 右侧独立聚焦按钮：测试 / 编辑（TVBox 齿轮） / 删除（垃圾桶）
        RowIconButton(
            icon = Icons.Outlined.Refresh,
            contentDescription = "测试连接",
            loading = isTesting,
            onClick = onTestClick,
            modifier = Modifier.testTag("storage_row_test"),
        )
        RowIconButton(
            icon = Icons.Outlined.Settings,
            contentDescription = "编辑账号",
            onClick = onEditClick,
            modifier = Modifier.testTag("storage_row_edit"),
        )
        RowIconButton(
            icon = Icons.Outlined.Delete,
            contentDescription = "删除账号",
            destructive = true,
            onClick = onDeleteClick,
            modifier = Modifier.testTag("storage_row_delete"),
        )
    }
}

@Composable
private fun RowIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    loading: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.06f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(enabled = !loading, onClick = onClick),
        shape = shape,
        color = when {
            focused && destructive -> MaterialTheme.colorScheme.error
            focused -> MaterialTheme.colorScheme.primary
            destructive -> Color(0xFF3A1E20)
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
    ) {
        Box(
            modifier = Modifier.padding(13.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = when {
                        focused -> MaterialTheme.colorScheme.onPrimary
                        destructive -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onBackground
                    },
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun StorageTopAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    destructive: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bgColor = when {
        focused && destructive -> MaterialTheme.colorScheme.error
        focused && primary -> Color(0xFFFFCA6B)
        focused -> MaterialTheme.colorScheme.primary
        destructive -> Color(0xFF3A1E20)
        primary -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fgColor = when {
        focused || primary -> MaterialTheme.colorScheme.onPrimary
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onBackground
    }
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvFocusable(
                shape = shape,
                focusedScale = 1.05f,
                onFocusStateChange = { focused = it },
                onClick = onClick,
            )
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = bgColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fgColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fgColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * TVBox 修改版风格的新增/编辑存储空间弹窗：
 * - 空间名称 / 服务地址 / 初始路径 / 协议模式（自动识别 · WebDAV · Alist API）/ 用户名 / 密码
 * - 测试连接自动识别协议（如 Alist 与 /dav WebDAV）
 */
@Composable
fun StorageAccountEditDialog(
    initial: StorageAccount?,
    onTestAccount: suspend (StorageAccount) -> Result<Pair<StorageProtocol, Int>>,
    onSave: (StorageAccount, autoAddSubfolders: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onRescanQuark: (() -> Unit)? = null,
) {
    val isEdit = initial != null
    val isQuarkEdit = initial?.isQuarkTv == true
    val isCloud189Edit = initial?.isCloud189Tv == true
    val isQrCloudEdit = isQuarkEdit || isCloud189Edit
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var serverUrl by remember(initial) { mutableStateOf(initial?.serverUrl ?: "http://") }
    var initialPath by remember(initial) { mutableStateOf(initial?.initialPath ?: "/dav") }
    var username by remember(initial) { mutableStateOf(initial?.username ?: "") }
    var password by remember(initial) { mutableStateOf(initial?.password ?: "") }
    var protocol by remember(initial) { mutableStateOf(initial?.protocol ?: StorageProtocol.AUTO) }
    var quarkLinkMethod by remember(initial) { mutableStateOf(initial?.quarkLinkMethod?.ifBlank { "download" } ?: "download") }
    var detectedProtocol by remember(initial) { mutableStateOf<StorageProtocol?>(null) }
    var autoAddSubfolders by remember(initial) { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusOk by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val nameFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { nameFocus.requestFocus() }
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    )

    fun buildCandidate(protoOverride: StorageProtocol = protocol): StorageAccount = StorageAccount(
        id = initial?.id ?: UUID.randomUUID().toString(),
        name = name.trim(),
        serverUrl = if (isQrCloudEdit) initial?.serverUrl.orEmpty() else serverUrl.trim(),
        initialPath = if (isQrCloudEdit) "" else initialPath.trim(),
        username = if (isQrCloudEdit) "" else username.trim(),
        password = if (isQrCloudEdit) "" else password,
        protocol = when {
            isCloud189Edit -> StorageProtocol.CLOUD_189_TV
            isQuarkEdit -> StorageProtocol.QUARK_TV
            else -> protoOverride
        },
        addedAt = initial?.addedAt ?: System.currentTimeMillis(),
        deviceId = initial?.deviceId.orEmpty(),
        refreshToken = initial?.refreshToken.orEmpty(),
        queryToken = initial?.queryToken.orEmpty(),
        quarkLinkMethod = quarkLinkMethod,
        cloud189SessionKey = initial?.cloud189SessionKey.orEmpty(),
        cloud189SessionSecret = initial?.cloud189SessionSecret.orEmpty(),
        cloud189FamilySessionKey = initial?.cloud189FamilySessionKey.orEmpty(),
        cloud189FamilySessionSecret = initial?.cloud189FamilySessionSecret.orEmpty(),
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .padding(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (isEdit) "编辑存储空间" else "添加存储空间",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )

                if (isCloud189Edit) {
                    LabeledTvField(
                        label = "空间名称",
                        value = name,
                        placeholder = "例如：天翼云盘 / 家庭云",
                        onValueChange = { name = it },
                        colors = textFieldColors,
                        fieldModifier = Modifier
                            .focusRequester(nameFocus)
                            .testTag("storage_name_input"),
                    )
                    if (onRescanQuark != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StorageTopAction(
                                icon = LocalIcons.Cloud,
                                label = "重新扫码",
                                onClick = onRescanQuark,
                                modifier = Modifier.testTag("storage_edit_rescan_cloud189"),
                            )
                        }
                    }
                } else if (isQuarkEdit) {
                    LabeledTvField(
                        label = "空间名称",
                        value = name,
                        placeholder = "例如：夸克网盘 / 我的夸克",
                        onValueChange = { name = it },
                        colors = textFieldColors,
                        fieldModifier = Modifier
                            .focusRequester(nameFocus)
                            .testTag("storage_name_input"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "播放模式",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(68.dp),
                        )
                        listOf("download" to "原画直链", "streaming" to "转码流畅").forEach { (value, label) ->
                            val selected = quarkLinkMethod == value
                            var focused by remember { mutableStateOf(false) }
                            val shape = RoundedCornerShape(10.dp)
                            Surface(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusable(
                                        shape = shape,
                                        focusedScale = 1.04f,
                                        onFocusStateChange = { focused = it },
                                        onClick = { quarkLinkMethod = value },
                                    )
                                    .clip(shape)
                                    .clickable { quarkLinkMethod = value },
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
                        if (onRescanQuark != null) {
                            Spacer(Modifier.weight(1f))
                            StorageTopAction(
                                icon = LocalIcons.Cloud,
                                label = "重新扫码",
                                onClick = onRescanQuark,
                                modifier = Modifier.testTag("storage_edit_rescan_quark"),
                            )
                        }
                    }
                } else {
                    // 协议模式（TV 方向键单选）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "协议",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(68.dp),
                        )
                        StorageProtocol.entries.filter {
                            it != StorageProtocol.QUARK_TV && it != StorageProtocol.CLOUD_189_TV
                        }.forEach { p ->
                            val selected = protocol == p
                            var focused by remember { mutableStateOf(false) }
                            val shape = RoundedCornerShape(10.dp)
                            Surface(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusable(
                                        shape = shape,
                                        focusedScale = 1.04f,
                                        onFocusStateChange = { focused = it },
                                        onClick = {
                                            protocol = p
                                            detectedProtocol = null
                                            statusText = null
                                            if (p == StorageProtocol.ALIST && initialPath == "/dav") {
                                                initialPath = "/"
                                            } else if (p == StorageProtocol.WEBDAV && initialPath.isBlank()) {
                                                initialPath = "/dav"
                                            }
                                        },
                                    )
                                    .clip(shape)
                                    .clickable {
                                        protocol = p
                                        detectedProtocol = null
                                        statusText = null
                                    },
                                shape = shape,
                                color = when {
                                    focused -> MaterialTheme.colorScheme.primary
                                    selected -> MaterialTheme.colorScheme.primaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                },
                            ) {
                                Text(
                                    text = if (selected) "✓ ${p.label}" else p.label,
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
                    }

                    LabeledTvField(
                        label = "空间名称",
                        value = name,
                        placeholder = "例如：家里NAS / 夸克网盘 / q",
                        onValueChange = { name = it },
                        colors = textFieldColors,
                        fieldModifier = Modifier
                            .focusRequester(nameFocus)
                            .testTag("storage_name_input"),
                    )

                    LabeledTvField(
                        label = "服务地址",
                        value = serverUrl,
                        placeholder = "例如：http://192.168.1.10:5244/",
                        onValueChange = {
                            serverUrl = it
                            detectedProtocol = null
                            statusText = null
                        },
                        colors = textFieldColors,
                        fieldModifier = Modifier.testTag("storage_server_input"),
                    )

                    LabeledTvField(
                        label = "初始路径",
                        value = initialPath,
                        placeholder = "WebDAV 填 /dav 或子目录；Alist 留空或填 /电影",
                        onValueChange = {
                            initialPath = it
                            detectedProtocol = null
                            statusText = null
                        },
                        colors = textFieldColors,
                        fieldModifier = Modifier.testTag("storage_path_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it; statusText = null },
                            singleLine = true,
                            label = { Text("用户名（可选；Alist 访客留空）") },
                            colors = textFieldColors,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("storage_user_input"),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it; statusText = null },
                            singleLine = true,
                            label = { Text("密码（可选 / 目录密码）") },
                            visualTransformation = PasswordVisualTransformation(),
                            colors = textFieldColors,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("storage_pass_input"),
                        )
                    }
                }

                if (statusText != null) {
                    Text(
                        text = statusText.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (statusOk) WatchedGreen else MaterialTheme.colorScheme.error,
                    )
                }

                if (!isEdit) {
                    AutoAddSubfoldersCheckbox(
                        checked = autoAddSubfolders,
                        onToggle = { autoAddSubfolders = !autoAddSubfolders },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("storage_auto_subfolders_checkbox"),
                    )
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StorageTopAction(
                        icon = Icons.Outlined.Refresh,
                        label = if (testing) "测试中…" else "测试连接",
                        onClick = {
                            if (testing) return@StorageTopAction
                            if (!isQrCloudEdit) {
                                val rawUrl = serverUrl.trim()
                                if (rawUrl.isEmpty() || rawUrl == "http://" || rawUrl == "https://") {
                                    statusOk = false
                                    statusText = "请先填写服务地址"
                                    return@StorageTopAction
                                }
                            }
                            testing = true
                            statusText = null
                            scope.launch {
                                val res = onTestAccount(buildCandidate())
                                testing = false
                                res.onSuccess { (proto, count) ->
                                    detectedProtocol = proto
                                    statusOk = true
                                    statusText = "连接成功！已识别为 ${proto.shortLabel} 模式，根目录共 $count 项"
                                }.onFailure { err ->
                                    statusOk = false
                                    statusText = err.message ?: "连接失败"
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("storage_edit_test_button"),
                    )

                    StorageTopAction(
                        icon = Icons.Outlined.Check,
                        label = "确定",
                        primary = true,
                        onClick = {
                            if (!isQrCloudEdit) {
                                val rawUrl = serverUrl.trim()
                                if (rawUrl.isEmpty() || rawUrl == "http://" || rawUrl == "https://") {
                                    statusOk = false
                                    statusText = "请先填写服务地址"
                                    return@StorageTopAction
                                }
                            }
                            val saveProto = when {
                                isCloud189Edit -> StorageProtocol.CLOUD_189_TV
                                isQuarkEdit -> StorageProtocol.QUARK_TV
                                protocol == StorageProtocol.AUTO && detectedProtocol != null -> detectedProtocol!!
                                else -> protocol
                            }
                            onSave(buildCandidate(saveProto), !isEdit && autoAddSubfolders)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("storage_edit_save_button"),
                    )

                    StorageTopAction(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        label = "取消",
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("storage_edit_cancel_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun LabeledTvField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    colors: androidx.compose.material3.TextFieldColors,
    fieldModifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(68.dp),
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            colors = colors,
            shape = RoundedCornerShape(10.dp),
            modifier = fieldModifier.weight(1f),
        )
    }
}
