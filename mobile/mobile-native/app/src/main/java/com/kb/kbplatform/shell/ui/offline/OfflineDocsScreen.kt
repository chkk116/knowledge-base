/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.offline

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.OfflineCache
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbTextDim

/**
 * 离线文档：阅读过的文档正文会自动缓存（DocReaderScreen 打开即存，最多 100 篇），
 * 断网时阅读页自动回落到缓存。这里提供显式管理：看占用、单篇删除、一键清空、离线打开。
 *
 * 与 Capacitor 版 IndexedDB 缓存对齐；正文级缓存在 OfflineCache.contentFile（按账号隔离）。
 */
@Composable
fun OfflineDocsScreen(onBack: () -> Unit, openDoc: (Long, Long, String) -> Unit) {
    val ctx = LocalContext.current
    var docs by remember { mutableStateOf<List<OfflineCache.CachedDoc>>(emptyList()) }
    var totalBytes by remember { mutableStateOf(0L) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmOne by remember { mutableStateOf<OfflineCache.CachedDoc?>(null) }

    fun reload() {
        docs = OfflineCache.listDocContents(ctx)
        totalBytes = OfflineCache.totalBytes(ctx)
    }
    LaunchedEffect(Unit) { reload() }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "离线文档", onBack = onBack, actions = {
            if (docs.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) {
                    Text("清空", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        })

        if (docs.isNotEmpty()) {
            Row(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(KbBlue.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.CloudDone, null, tint = KbBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "已缓存 ${docs.size} 篇文档 · 占用 ${fmtBytes(totalBytes)}（断网可离线阅读）",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (docs.isEmpty()) {
            CenterHint("还没有离线文档；打开任意文档会自动缓存，断网也能读")
        } else {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(docs, key = { i, d -> "${d.shareId}:${d.docId}".ifBlank { "off-$i" } }) { i, d ->
                    KbCard(
                        modifier = Modifier.kbItemEnter(i),
                        border = androidx.compose.foundation.BorderStroke(
                            0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        ),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { openDoc(d.shareId, d.docId, d.title) }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(KbBlue.copy(alpha = 0.1f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Description, null, tint = KbBlue, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    d.title,
                                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "缓存于 ${fmtDate(d.savedAt)} · 约 ${fmtBytes(d.chars.toLong() * 3)}",
                                    fontSize = 11.sp, color = KbTextDim,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            TextButton(onClick = { confirmOne = d }) {
                                Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    confirmOne?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmOne = null },
            title = { Text("删除离线缓存？") },
            text = { Text("将移除「${d.title}」的本地缓存，联网后可重新打开。", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    OfflineCache.deleteDocContent(ctx, d.shareId, d.docId)
                    confirmOne = null
                    reload()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmOne = null }) { Text("取消") } }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空离线文档？") },
            text = { Text("将删除全部 ${docs.size} 篇缓存正文（约 ${fmtBytes(totalBytes)}），断网时将无法阅读。", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    OfflineCache.clearDocContents(ctx)
                    confirmClear = false
                    reload()
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } }
        )
    }
}

private fun fmtBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 KB"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}

/** 毫秒时间戳 → yyyy-MM-dd HH:mm（minSdk24 无 desugaring，禁 java.time.*） */
private fun fmtDate(ms: Long): String =
    if (ms <= 0) "—" else java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(ms))
