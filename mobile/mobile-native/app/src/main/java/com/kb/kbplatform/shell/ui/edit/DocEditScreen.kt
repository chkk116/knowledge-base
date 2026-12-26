/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.edit

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.ui.web.WebScreen

/**
 * 共享文档编辑页：
 * - 普通文档默认进移动端轻量编辑器（`/m/doc/{sid}/{did}/edit?embed=1`），省内存、手势友好；
 * - 流程图 / 思维导图 / 在线表格等协同画布文档（数据保存在 Yjs 实时状态中，HTML 快照常为空）
 *   默认直接进实时协同编辑器（`/doc-shares/{sid}?doc={did}&embed=1`），避免打开看到空白页或误覆盖画布；
 * - 顶栏提供一键切换「协同 / 轻编」以及「浏览器」兜底入口。
 */
@Composable
fun DocEditScreen(
    shareId: Long,
    docId: Long,
    titleHint: String,
    docType: String = "",
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val isCanvasDoc = remember(docType) {
        docType.uppercase() in setOf("MINDMAP", "FLOWCHART", "SHEET")
    }
    var collabMode by remember(shareId, docId, isCanvasDoc) { mutableStateOf(isCanvasDoc) }
    val targetPath = if (collabMode) {
        "/doc-shares/$shareId?doc=$docId&embed=1"
    } else {
        "/m/doc/$shareId/$docId/edit?embed=1"
    }
    WebScreen(
        path = targetPath,
        title = titleHint.ifBlank { "编辑文档" },
        onBack = onBack,
        extraActions = {
            TextButton(onClick = { collabMode = !collabMode }) {
                Text(if (collabMode) "切轻编" else "切协同", fontSize = 12.5.sp)
            }
            TextButton(onClick = {
                val url = AppConfig.effectiveBaseUrl + "/doc-shares/$shareId?doc=$docId"
                runCatching {
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure {
                    Toast.makeText(ctx, "未找到可用的系统浏览器", Toast.LENGTH_SHORT).show()
                }
            }) {
                Text("浏览器", fontSize = 12.5.sp)
            }
        },
    )
}
