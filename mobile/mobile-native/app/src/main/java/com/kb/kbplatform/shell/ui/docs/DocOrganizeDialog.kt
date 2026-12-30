/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.docs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.OfflineCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 文档整理（清单右侧「⋯」入口）：重命名 / 改标签 / 移动到其他空间 / 删除文档。
 */
@Composable
fun DocOrganizeDialog(
    shareId: Long,
    docId: Long,
    title: String,
    tagsRaw: String,
    spaces: List<JSONObject>,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val cs = rememberCoroutineScope()
    var titleInput by remember(docId) { mutableStateOf(title) }
    var tags by remember(docId) { mutableStateOf(splitTags(tagsRaw).joinToString("，")) }
    var note by remember { mutableStateOf("") }
    var noteIsErr by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var busyKind by remember { mutableStateOf("") }
    var currentTitle by remember(docId) { mutableStateOf(title) }
    var movingTo by remember { mutableStateOf<Long?>(null) }
    var confirmTarget by remember { mutableStateOf<JSONObject?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val targets = spaces.filter { s ->
        s.optLong("id", 0) != shareId &&
            !s.optString("status").equals("ARCHIVED", ignoreCase = true) &&
            s.optString("myPermission").uppercase().let { it == "WRITE" || it == "ADMIN" || it == "OWNER" }
    }

    fun saveTitle() {
        val next = titleInput.trim()
        if (next.isEmpty()) {
            noteIsErr = true
            note = "标题不能为空"
            return
        }
        busy = true
        busyKind = "title"
        cs.launch {
            try {
                KbApi.renameShareDoc(shareId, docId, next)
                currentTitle = next
                noteIsErr = false
                note = "已重命名为「$next」"
                onDone(note)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                noteIsErr = true
                note = e.message ?: "重命名失败"
            } finally {
                busy = false
                busyKind = ""
            }
        }
    }

    fun saveTags() {
        busy = true
        busyKind = "tags"
        cs.launch {
            try {
                val list = splitTags(tags).take(20)
                KbApi.updateDocTags(shareId, docId, list)
                noteIsErr = false
                note = if (list.isEmpty()) "已清空标签" else "已保存 " + list.size + " 个标签"
                onDone(note)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                noteIsErr = true
                note = e.message ?: "保存标签失败"
            } finally {
                busy = false
                busyKind = ""
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("整理文档", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        fontSize = 11.5.sp,
                        color = if (noteIsErr) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
                Text(
                    "文档标题",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    singleLine = true,
                    placeholder = { Text("输入新标题", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp)
                )
                Row(Modifier.padding(top = 2.dp)) {
                    TextButton(
                        enabled = !busy && titleInput.trim().isNotEmpty() && titleInput.trim() != currentTitle,
                        onClick = { saveTitle() }
                    ) { Text(if (busy && busyKind == "title") "保存中…" else "保存标题", fontSize = 12.sp) }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    "标签（逗号分隔，最多 20 个）",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    singleLine = true,
                    placeholder = { Text("例如：产品，需求，2026", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp)
                )
                Row(Modifier.padding(top = 2.dp)) {
                    TextButton(enabled = !busy, onClick = { saveTags() }) {
                        Text(if (busy && busyKind == "tags") "保存中…" else "保存标签", fontSize = 12.sp)
                    }
                    TextButton(enabled = !busy && tags.isNotEmpty(), onClick = { tags = "" }) {
                        Text("清空输入", fontSize = 12.sp)
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    "移动到其他空间",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Box(Modifier.fillMaxWidth().heightIn(max = 180.dp).padding(top = 2.dp)) {
                    if (targets.isEmpty()) {
                        Text(
                            "没有可移动的目标空间",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxWidth()) {
                            items(targets, key = { it.optLong("id", it.hashCode().toLong()) }) { s ->
                                val sid = s.optLong("id", 0)
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            s.optString("name").ifBlank { "空间 $sid" },
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            permLabelOf(s.optString("myPermission")),
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        enabled = movingTo == null && !busy,
                                        onClick = { confirmTarget = s },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) { Text(if (movingTo == sid) "移动中…" else "移到这里", fontSize = 11.5.sp) }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "删除文档（不可撤销）",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(enabled = !busy, onClick = { confirmDelete = true }) {
                        Text(
                            "删除",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("关闭") }
        }
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("确认删除「${currentTitle.ifBlank { "当前文档" }}」？", fontWeight = FontWeight.SemiBold) },
            text = { Text("删除后将移除该文档及其历史版本，且无法撤销。", fontSize = 12.5.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    busy = true
                    busyKind = "delete"
                    cs.launch {
                        try {
                            KbApi.deleteShareDoc(shareId, docId)
                            withContext(Dispatchers.IO) { OfflineCache.deleteDocContent(ctx, shareId, docId) }
                            onDone("已删除文档")
                            onClose()
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            noteIsErr = true
                            note = e.message ?: "删除失败"
                        } finally {
                            busy = false
                            busyKind = ""
                        }
                    }
                }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }

    confirmTarget?.let { target ->
        val targetId = target.optLong("id", 0)
        val targetName = target.optString("name").ifBlank { "空间 $targetId" }
        AlertDialog(
            onDismissRequest = { confirmTarget = null },
            title = { Text("移动到「$targetName」？") },
            text = { Text("移动后本文档会从当前空间消失，历史版本随文档一起走；归属人不变。", fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmTarget = null
                    movingTo = targetId
                    busy = true
                    cs.launch {
                        try {
                            KbApi.moveShareDoc(shareId, docId, targetId)
                            noteIsErr = false
                            note = "已移动到「$targetName」"
                            onDone(note)
                            onClose()
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            noteIsErr = true
                            note = e.message ?: "移动失败"
                        } finally {
                            movingTo = null
                            busy = false
                        }
                    }
                }) { Text("确认移动") }
            },
            dismissButton = {
                TextButton(onClick = { confirmTarget = null }) { Text("取消") }
            }
        )
    }
}

private val TAG_SEP = Regex("[,，、;；]+")

private fun splitTags(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    return raw.split(TAG_SEP).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

private fun permLabelOf(perm: String): String = when (perm.uppercase()) {
    "OWNER" -> "所有者"
    "ADMIN" -> "可管理"
    "WRITE", "EDIT" -> "可编辑"
    "READ", "VIEW" -> "只读"
    else -> "只读"
}
