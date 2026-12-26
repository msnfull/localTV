package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.LocalStorageRepository
import com.example.core.StorageProtocol

/**
 * 网盘登录导入冲突确认弹窗：
 * - 默认聚焦「仅追加（跳过重复）」，避免误覆盖现有网盘凭据
 * - 「覆盖重复账号」仅更新冲突账号的登录信息，保留现有 ID 与其余网盘
 */
@Composable
fun CloudLoginOverwriteDialog(
    preview: LocalStorageRepository.CloudLoginsPreview,
    onAppendSkipConflicts: () -> Unit,
    onOverwriteConflicts: () -> Unit,
    onDismiss: () -> Unit,
) {
    val defaultFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { defaultFocus.requestFocus() }
    }
    BackHandler { onDismiss() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .widthIn(max = 560.dp)
                .padding(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "检测到重复的网盘账号",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val summary = buildString {
                    append("导入文件中有 ${preview.conflicts.size} 个与现有网盘相同 ID 或同一账号")
                    if (preview.newAccounts.isNotEmpty()) {
                        append("，另有 ${preview.newAccounts.size} 个新网盘将一并追加")
                    }
                    append("。是否覆盖这些重复账号的登录信息？")
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    preview.conflicts.forEach { conflict ->
                        val protoLabel = if (conflict.existing.protocol == StorageProtocol.CLOUD_189_TV) {
                            "天翼云盘"
                        } else {
                            "夸克网盘"
                        }
                        val existingHint = conflict.existing.deviceId.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "$protoLabel · 现有：${conflict.existing.name}$existingHint",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "导入：${conflict.incoming.name}（将保留现有 ID 与其余网盘）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ConflictActionButton(
                        label = "仅追加（跳过重复）",
                        primary = true,
                        onClick = onAppendSkipConflicts,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(defaultFocus)
                            .testTag("cloud_import_append_only_button"),
                    )
                    ConflictActionButton(
                        label = "覆盖重复账号",
                        destructive = true,
                        onClick = onOverwriteConflicts,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cloud_import_overwrite_button"),
                    )
                }
                ConflictActionButton(
                    label = "取消导入",
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cloud_import_cancel_button"),
                )
            }
        }
    }
}

@Composable
private fun ConflictActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    destructive: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        focused && primary -> MaterialTheme.colorScheme.primary
        focused && destructive -> MaterialTheme.colorScheme.error
        focused -> MaterialTheme.colorScheme.surfaceVariant
        primary -> MaterialTheme.colorScheme.primaryContainer
        destructive -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    }
    val fgColor = when {
        focused && primary -> MaterialTheme.colorScheme.onPrimary
        focused && destructive -> MaterialTheme.colorScheme.onError
        primary -> MaterialTheme.colorScheme.onPrimaryContainer
        destructive -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = if (focused) {
        BorderStroke(2.dp, if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        contentColor = fgColor,
        border = border,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .onFocusChanged { focused = it.isFocused },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
