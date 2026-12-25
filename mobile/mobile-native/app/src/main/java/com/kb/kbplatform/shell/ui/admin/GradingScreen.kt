/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbWarn
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 阅卷（EXAM_MANAGE）：主观题人工打分。
 *
 * 流程与桌面 GradingTab / 后端 AdminExamController 的 grading 三接口一一对应：
 * pending 列表 → 打开卷面（客观题已自动判分，主观题 pending=true）→ 逐题给分+评语 → 提交。
 *
 * 移动端定位：老师随手改主观题，一题一屏、输入数字键盘，比在 PC 前逐条点更顺手。
 * 只有待评分的题才要求填分；已评题仅回显，不改。
 */
@Composable
fun AdminGradingScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var msgOk by remember { mutableStateOf(false) }
    var scores by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var comments by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun load(silent: Boolean = false) {
        if (!silent) loading = true
        error = ""
        scope.launch {
            try {
                rows = KbApi.adminGradingPending().objects()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    fun open(recordId: Long) {
        scope.launch {
            detailLoading = true
            detail = null
            scores = emptyMap()
            comments = emptyMap()
            msg = ""
            try {
                val d = KbApi.adminGradingDetail(recordId)
                detail = d
                comments = d.optJSONArray("items")?.objects().orEmpty()
                    .filter { it.str("comment").isNotBlank() }
                    .associate { it.optLong("questionId") to it.str("comment") }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "加载失败"
            } finally {
                detailLoading = false
            }
        }
    }

    fun submit() {
        val d = detail ?: return
        val pending = d.optJSONArray("items")?.objects().orEmpty().filter { it.optBoolean("pending") }
        if (pending.isEmpty()) { msg = "没有待打分的题目"; msgOk = false; return }
        val marks = ArrayList<Triple<Long, Int, String>>()
        for ((i, q) in pending.withIndex()) {
            val qid = q.optLong("questionId", 0)
            val raw = scores[qid]?.trim().orEmpty()
            val n = raw.toIntOrNull()
            if (n == null) { msg = "请给第 ${i + 1} 题打分"; msgOk = false; return }
            val max = q.optInt("maxScore", 0)
            if (max > 0 && n > max) { msg = "第 ${i + 1} 题分数需在 0~$max"; msgOk = false; return }
            marks.add(Triple(qid, n, comments[qid].orEmpty()))
        }
        busy = true
        msg = ""
        scope.launch {
            try {
                KbApi.adminSubmitGrading(d.optLong("recordId", 0), marks)
                detail = null
                msg = "已提交阅卷"; msgOk = true
                load(silent = true)   // 静默刷新：刚打完的列表不该被骨架屏闪一下
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "提交失败"; msgOk = false
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        val d = detail
        TopBar(
            title = if (d == null) "阅卷" else "阅卷 · #${d.optLong("recordId", 0)}",
            onBack = { if (d == null) onBack() else { detail = null; msg = "" } }
        )
        if (msg.isNotEmpty()) {
            Text(msg, fontSize = 12.sp, color = if (msgOk) KbGreen else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        if (d == null) {
            when {
                loading -> KbSkeletonPage(count = 6)
                error.isNotEmpty() -> CenterHint(error)
                rows.isEmpty() -> CenterHint("没有待阅卷的考试 🎉")
                else -> LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item { Text("共 ${rows.size} 场待阅", fontSize = 12.sp, color = KbTextDim) }
                    itemsIndexed(rows, key = { i, r -> r.optLong("recordId", -1L).let { if (it == -1L) "g-$i" else it } }) { i, r ->
                        val rid = r.optLong("recordId", 0)
                        KbCard(
                            modifier = Modifier.kbItemEnter(i),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(r.str("paperTitle").ifBlank { "试卷" },
                                    fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    listOfNotNull(
                                        r.str("user").takeIf { it.isNotBlank() }?.let { "考生 " + it },
                                        "得分 ${r.optInt("score", 0)}",
                                        formatDateTime(r.str("submittedAt"))
                                    ).joinToString(" · "),
                                    fontSize = 11.sp, color = KbTextDim,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val pending = r.optInt("pendingCount", 0)
                                    Text("待评 $pending 题", fontSize = 11.5.sp,
                                        color = if (pending > 0) KbWarn else KbGreen)
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = { open(rid) }) { Text("阅卷 →", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val items = d.optJSONArray("items")?.objects().orEmpty()
            val pendingCount = items.count { it.optBoolean("pending") }
            if (detailLoading) {
                KbSkeletonPage(count = 4)
            } else {
                LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text("共 ${items.size} 题 · 待评 $pendingCount 题", fontSize = 12.sp, color = KbTextDim)
                    }
                    itemsIndexed(items, key = { i, q -> q.optLong("questionId", -1L).let { if (it == -1L) "q-$i" else it } }) { i, q ->
                        QuestionCard(
                            index = i + 1,
                            q = q,
                            scoreText = scores[q.optLong("questionId", 0)].orEmpty(),
                            commentText = comments[q.optLong("questionId", 0)].orEmpty(),
                            onScore = { v -> scores = scores + (q.optLong("questionId", 0) to v) },
                            onComment = { v -> comments = comments + (q.optLong("questionId", 0) to v) }
                        )
                    }
                    item {
                        androidx.compose.material3.Button(
                            onClick = { submit() },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) { Text(if (busy) "提交中…" else "提交阅卷", fontSize = 14.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionCard(
    index: Int,
    q: JSONObject,
    scoreText: String,
    commentText: String,
    onScore: (String) -> Unit,
    onComment: (String) -> Unit
) {
    val pending = q.optBoolean("pending")
    KbCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("第 $index 题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("满分 ${q.optInt("maxScore", 0)}", fontSize = 10.5.sp, color = KbTextDim,
                    modifier = Modifier.padding(start = 6.dp))
                Spacer(Modifier.weight(1f))
                if (pending) {
                    Text("待评分", fontSize = 10.5.sp, color = KbWarn)
                } else {
                    Text("已评 ${q.optInt("score", 0)}", fontSize = 10.5.sp, color = KbGreen)
                }
            }
            Text(stripHtml(q.str("content")), fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 6.dp))
            Text("学生答案", fontSize = 10.5.sp, color = KbTextDim,
                modifier = Modifier.padding(top = 8.dp))
            Text(
                stripHtml(q.str("userAnswer")).ifBlank { "（未作答）" },
                fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp)
            )
            if (pending) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = scoreText,
                        onValueChange = { onScore(it.filter { c -> c.isDigit() }) },
                        singleLine = true,
                        label = { Text("分数", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(96.dp)
                    )
                    OutlinedTextField(
                        value = commentText,
                        onValueChange = onComment,
                        singleLine = true,
                        label = { Text("评语（可选）", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            } else if (q.str("comment").isNotBlank()) {
                Text("评语：" + q.str("comment"), fontSize = 11.5.sp, color = KbTextDim,
                    modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

private val HTML_TAG_RE = Regex("<[^>]+>")

private fun stripHtml(s: String): String =
    s.replace(HTML_TAG_RE, " ").replace("&nbsp;", " ").replace("&amp;", "&").trim()
