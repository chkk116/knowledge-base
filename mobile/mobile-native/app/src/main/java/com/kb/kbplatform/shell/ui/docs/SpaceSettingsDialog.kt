package com.kb.kbplatform.shell.ui.docs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 空间设置：改名 / 改描述 / 空间安全属性 / 删除。
 *
 * 后端：`PUT /doc-shares/{id} {name, description}`、`PUT /doc-shares/{id}/security`（需 OWNER/ADMIN，容量不在这里改）；
 * `DELETE /doc-shares/{id}`（**仅所有者或系统管理员**），会连带删除该空间全部文档、版本、成员与文档级权限。
 */
@Composable
fun SpaceSettingsDialog(
    shareId: Long,
    name: String,
    description: String,
    myPermission: String,
    type: String,
    initNoCopy: Boolean = false,
    initNoCapture: Boolean = false,
    initWatermark: Boolean = false,
    initNoExport: Boolean = false,
    initStatus: String = "ACTIVE",
    onClose: () -> Unit,
    onSaved: (JSONObject?) -> Unit,
    onDeleted: () -> Unit,
) {
    val cs = rememberCoroutineScope()
    var nameState by remember(shareId) { mutableStateOf(name) }
    var descState by remember(shareId) { mutableStateOf(description) }
    var statusState by remember(shareId, initStatus) { mutableStateOf(initStatus.ifEmpty { "ACTIVE" }) }
    var spNoCopy by remember(shareId, initNoCopy) { mutableStateOf(initNoCopy) }
    var spNoCapture by remember(shareId, initNoCapture) { mutableStateOf(initNoCapture) }
    var spWatermark by remember(shareId, initWatermark) { mutableStateOf(initWatermark) }
    var spNoExport by remember(shareId, initNoExport) { mutableStateOf(initNoExport) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val canEdit = myPermission.uppercase().let { it == "OWNER" || it == "ADMIN" }
    val canDelete = myPermission.uppercase() == "OWNER"

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("空间设置", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    "「" + name.ifBlank { "空间 $shareId" } + "」· " +
                        typeLabel(type) + " · 我的权限：" + permLabelOf(myPermission),
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                OutlinedTextField(
                    value = nameState,
                    onValueChange = { nameState = it },
                    label = { Text("空间名称", fontSize = 11.sp) },
                    singleLine = true,
                    enabled = canEdit && !busy,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
                OutlinedTextField(
                    value = descState,
                    onValueChange = { descState = it },
                    label = { Text("描述", fontSize = 11.sp) },
                    minLines = 2,
                    enabled = canEdit && !busy,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
                if (!canEdit) {
                    Text(
                        "只有空间所有者或「可管理」成员能修改空间设置与安全属性",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                Text(
                    "🛡 空间安全属性",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "开启后立即对本空间全部现有与新建文档生效；单篇文档仍可单独叠加更严格限制。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SpaceSecSwitchRow(
                        title = "空间禁止复制正文",
                        desc = "禁止本空间所有文档的长按选字与复制",
                        checked = spNoCopy,
                        enabled = canEdit && !busy,
                        onCheckedChange = { spNoCopy = it },
                    )
                    SpaceSecSwitchRow(
                        title = "空间防截屏 / 防录屏",
                        desc = "App 启用 Android FLAG_SECURE，桌面启用 Windows 防截屏，Web 启用失焦遮罩与水印",
                        checked = spNoCapture,
                        enabled = canEdit && !busy,
                        onCheckedChange = { spNoCapture = it },
                    )
                    SpaceSecSwitchRow(
                        title = "空间强制个人水印",
                        desc = "在本空间所有文档正文区域平铺查看者姓名与时间",
                        checked = spWatermark,
                        enabled = canEdit && !busy,
                        onCheckedChange = { spWatermark = it },
                    )
                    SpaceSecSwitchRow(
                        title = "空间禁止导出与外部打开",
                        desc = "屏蔽普通成员的 Word/Excel/WPS 导出权限（管理员除外）",
                        checked = spNoExport,
                        enabled = canEdit && !busy,
                        onCheckedChange = { spNoExport = it },
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                if (canEdit && type.uppercase() != "PERSONAL") {
                    val isArchived = statusState.uppercase() == "ARCHIVED"
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                if (isArchived) "空间归档 · 当前已归档（只读）" else "空间归档 · 当前活跃中",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (isArchived) "归档期间空间只读封存，恢复活跃后可继续协作编辑"
                                else "暂时停用但保留全部文档与成员关系，可随时恢复",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                val nextStatus = if (isArchived) "ACTIVE" else "ARCHIVED"
                                busy = true
                                cs.launch {
                                    try {
                                        val updated = KbApi.updateShareSpace(
                                            shareId,
                                            nameState.trim().ifEmpty { name },
                                            descState.trim(),
                                            status = nextStatus,
                                        )
                                        statusState = updated.optString("status", nextStatus)
                                        note = if (nextStatus == "ARCHIVED") "已设为归档（只读封存）" else "已恢复活跃状态"
                                        onSaved(updated)
                                    } catch (e: Exception) {
                                        if (e is kotlinx.coroutines.CancellationException) throw e
                                        note = e.message ?: "操作失败"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) { Text(if (isArchived) "恢复活跃" else "设为归档", fontSize = 12.sp) }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                if (canDelete) {
                    Text(
                        "危险操作：删除空间会连同该空间全部文档、历史版本与成员权限一起删除，不可恢复。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                    TextButton(
                        enabled = !busy,
                        onClick = { confirming = true },
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text("删除这个空间", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Text(
                        "只有空间所有者能删除空间",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(
                    enabled = canEdit && !busy && nameState.trim().isNotEmpty(),
                    onClick = {
                        busy = true
                        cs.launch {
                            try {
                                KbApi.updateShareSpace(shareId, nameState.trim(), descState.trim(), status = statusState)
                                val updated = KbApi.updateSpaceSecurity(shareId, spNoCopy, spNoCapture, spWatermark, spNoExport)
                                note = "已保存（空间安全属性已对本空间全部文档生效）"
                                onSaved(updated)
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                note = e.message ?: "保存失败"
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text(if (busy) "保存中…" else "保存", fontSize = 12.sp) }
                TextButton(onClick = onClose) { Text("关闭", fontSize = 12.sp) }
            }
        }
    )

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("确定删除「" + nameState.ifBlank { "空间 $shareId" } + "」？") },
            text = {
                Text(
                    "该空间的全部文档、历史版本、成员与文档级权限都会被删除，无法恢复。",
                    fontSize = 12.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    busy = true
                    cs.launch {
                        try {
                            KbApi.deleteShareSpace(shareId)
                            onDeleted()
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            note = e.message ?: "删除失败"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("取消") }
            }
        )
    }
}

private fun typeLabel(type: String): String = when (type.uppercase()) {
    "PERSONAL" -> "个人空间"
    "TEAM" -> "团队空间"
    "PROJECT" -> "项目空间"
    "PUBLIC" -> "公开空间"
    else -> type.ifBlank { "团队空间" }
}

private fun permLabelOf(perm: String): String = when (perm.uppercase()) {
    "OWNER" -> "所有者"
    "ADMIN" -> "可管理"
    "WRITE", "EDIT" -> "可编辑"
    "READ", "VIEW" -> "只读"
    else -> "只读"
}

@Composable
private fun SpaceSecSwitchRow(
    title: String,
    desc: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            )
            .border(
                1.dp,
                if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(desc, fontSize = 10.5.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}
