/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.exam

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbButton
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 考试作答（原生）：替换原 WebView 套壳 `/m/exam/:id`。
 *
 * 与后端严格对齐：
 * - 打开先看卷（GET /exams/{id}，不含答案）；
 * - 点「开始作答」才 POST /exams/{id}/start 生成 record（避免只浏览就落一条考试记录）；
 * - 交卷 POST /exams/{paperId}/submit {recordId, items:[{questionId, answer:[label…]}]} → score/passed。
 * 倒计时用接口返回的 deadlineAt（LocalDateTime 截断到秒解析，minSdk24 禁 java.time）。
 * 主观题（FILL/ESSAY）用文本框作答，后端按人工评阅计分。
 */
@Composable
fun ExamTakeScreen(paperId: Long, titleHint: String, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()

    var stage by remember { mutableStateOf("loading") } // loading / intro / doing / result
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var questions by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var recordId by remember { mutableStateOf(0L) }
    var deadlineMs by remember { mutableStateOf(0L) }
    var remaining by remember { mutableIntStateOf(0) }
    var idx by remember { mutableIntStateOf(0) }
    var answers by remember { mutableStateOf<Map<Long, Set<String>>>(emptyMap()) }
    var textAnswers by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var confirmSubmit by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<JSONObject?>(null) }

    fun buildItems(): List<Pair<Long, List<String>>> =
        questions.mapNotNull { q ->
            val qid = q.optLong("id", 0)
            val type = q.optString("type").uppercase()
            val manual = type == "FILL" || type == "ESSAY"
            val ans = if (manual) {
                textAnswers[qid]?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
            } else {
                answers[qid]?.toList() ?: emptyList()
            }
            if (ans.isEmpty()) null else qid to ans
        }

    fun doSubmit() {
        if (submitting) return
        submitting = true
        confirmSubmit = false
        scope.launch {
            try {
                result = KbApi.submitExam(paperId, recordId, buildItems())
                stage = "result"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "交卷失败"
            } finally {
                submitting = false
            }
        }
    }

    fun start() {
        if (starting) return
        starting = true
        error = ""
        scope.launch {
            try {
                val rec = KbApi.startExam(paperId)
                recordId = rec.optLong("id", 0)
                deadlineMs = parseMillis(rec.optString("deadlineAt"))
                stage = "doing"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "开始考试失败"
            } finally {
                starting = false
            }
        }
    }

    LaunchedEffect(paperId) {
        try {
            val d = KbApi.examDetail(paperId)
            detail = d
            questions = d.optJSONArray("questions")?.objects().orEmpty()
            stage = "intro"
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e.message ?: "加载失败"
        }
    }

    LaunchedEffect(stage, deadlineMs) {
        if (stage == "doing" && deadlineMs > 0) {
            while (true) {
                val left = ((deadlineMs - System.currentTimeMillis()) / 1000).toInt()
                remaining = left.coerceAtLeast(0)
                if (left <= 0) { doSubmit(); break }
                delay(1000)
            }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        val qCount = questions.size
        TopBar(
            title = when (stage) {
                "result" -> "考试结果"
                "doing" -> "考试作答（${idx + 1}/$qCount）"
                else -> titleHint.ifBlank { "考试" }
            },
            onBack = onExit,
            actions = {
                if (stage == "doing") {
                    Text(
                        "剩余 " + fmtClock(remaining),
                        fontSize = 12.5.sp,
                        color = if (remaining < 60) KbRed else MaterialTheme.colorScheme.primary,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    TextButton(onClick = { confirmSubmit = true }, enabled = !submitting) {
                        Text(if (submitting) "交卷中…" else "交卷", fontSize = 13.sp)
                    }
                }
            }
        )
        if (error.isNotEmpty()) {
            Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }

        when (stage) {
            "loading" -> KbSkeletonPage(count = 6)
            "intro" -> {
                val paper = detail?.optJSONObject("paper")
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(paper?.optString("title").orEmpty().ifBlank { titleHint }, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "共 $qCount 题 · 总分 ${paper?.optInt("totalScore", 0) ?: 0} · 时长 ${paper?.optInt("durationMin", 0) ?: 0} 分钟",
                        fontSize = 13.sp, color = KbTextDim
                    )
                    Spacer(Modifier.height(24.dp))
                    KbButton(
                        if (starting) "准备试卷中…" else "开始作答",
                        enabled = !starting,
                        onClick = { start() },
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth()
                    )
                }
            }
            "result" -> {
                val r = result
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val passed = r?.optBoolean("passed") ?: false
                    Text(if (passed) "🎉 已通过" else "成绩已提交", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        color = if (passed) KbGreen else MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(10.dp))
                    Text("得分 ${r?.optDouble("score", 0.0) ?: 0.0}", fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("主观题若含人工评阅，分数以后台阅卷为准", fontSize = 12.sp, color = KbTextDim)
                    Spacer(Modifier.height(24.dp))
                    KbButton("返回", onClick = onExit, modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth())
                }
            }
            else -> {
                val q = questions.getOrNull(idx) ?: return@Column
                val qid = q.optLong("id", 0)
                val type = q.optString("type").uppercase()
                val manual = type == "FILL" || type == "ESSAY"
                val multi = type.contains("MULTI")
                val typeLabel = when {
                    multi -> "多选题"
                    type == "JUDGE" || type == "TRUE_FALSE" -> "判断题"
                    type == "FILL" -> "填空题"
                    type == "ESSAY" -> "问答题"
                    else -> "单选题"
                }
                val options = q.optJSONArray("options")?.objects().orEmpty()
                LinearProgressIndicator(
                    progress = { (idx + 1).toFloat() / qCount.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().height(3.dp)
                )
                // 顶部快捷题号卡：已答=主色软底，当前=主色实心，未答=中性，点任意题号直跳
                Row(
                    Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .align(Alignment.CenterHorizontally)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    questions.forEachIndexed { qi, item ->
                        val itemId = item.optLong("id", 0)
                        val done = (answers[itemId]?.isNotEmpty() == true) || !textAnswers[itemId].isNullOrBlank()
                        val cur = qi == idx
                        Box(
                            Modifier
                                .size(28.dp)
                                .background(
                                    when {
                                        cur -> MaterialTheme.colorScheme.primary
                                        done -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    CircleShape
                                )
                                .clickable { idx = qi },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${qi + 1}",
                                fontSize = 11.5.sp,
                                fontWeight = if (cur || done) FontWeight.SemiBold else FontWeight.Normal,
                                color = when {
                                    cur -> Color.White
                                    done -> MaterialTheme.colorScheme.primary
                                    else -> KbTextDim
                                }
                            )
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        KbCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        typeLabel,
                                        fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                    Text("第 ${idx + 1} 题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text("（${q.optInt("score", 0)} 分）", fontSize = 11.sp, color = KbTextDim)
                                }
                                Text(stripHtml(q.optString("content")), fontSize = 15.sp, lineHeight = 22.sp,
                                    modifier = Modifier.padding(top = 8.dp))
                            }
                        }
                    }
                    if (options.isNotEmpty()) {
                        itemsIndexed(options, key = { i, o -> o.optString("label", "o-$i") }) { _, o ->
                            val label = o.optString("label")
                            val on = answers[qid]?.contains(label) == true
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(
                                        if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                        else MaterialTheme.colorScheme.surface,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .border(
                                        if (on) 1.5.dp else 1.dp,
                                        if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        val cur = answers[qid] ?: emptySet()
                                        answers = answers + (qid to if (multi) {
                                            if (on) cur - label else cur + label
                                        } else setOf(label))
                                    }
                                    .padding(horizontal = 13.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(26.dp).background(
                                        if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        CircleShape
                                    ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                        color = if (on) Color.White else KbTextDim)
                                }
                                Text(stripHtml(o.optString("content")), fontSize = 14.sp, lineHeight = 20.sp,
                                    modifier = Modifier.weight(1f).padding(start = 11.dp))
                            }
                        }
                    } else if (manual) {
                        item {
                            OutlinedTextField(
                                value = textAnswers[qid].orEmpty(),
                                onValueChange = { textAnswers = textAnswers + (qid to it) },
                                placeholder = { Text("在此作答（主观题）") },
                                minLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KbButton("上一题", ghost = true, enabled = idx > 0,
                                onClick = { idx-- }, modifier = Modifier.weight(1f))
                            KbButton(
                                if (idx + 1 >= qCount) "去交卷" else "下一题",
                                enabled = !submitting,
                                onClick = { if (idx + 1 >= qCount) confirmSubmit = true else idx++ },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    item {
                        Text("已作答 ${answers.count { it.value.isNotEmpty() } + textAnswers.count { it.value.isNotBlank() }} / $qCount 题",
                            fontSize = 11.5.sp, color = KbTextDim)
                    }
                }
            }
        }
    }

    if (confirmSubmit) {
        val answeredCount = answers.count { it.value.isNotEmpty() } + textAnswers.count { it.value.isNotBlank() }
        AlertDialog(
            onDismissRequest = { if (!submitting) confirmSubmit = false },
            title = { Text("确认交卷？") },
            text = { Text("已作答 $answeredCount / ${questions.size} 题，未作答题目按 0 分计。交卷后不可修改。", fontSize = 13.sp) },
            confirmButton = { TextButton(onClick = { doSubmit() }) { Text("交卷") } },
            dismissButton = { TextButton(onClick = { confirmSubmit = false }) { Text("继续作答") } }
        )
    }
}

private fun fmtClock(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}

/** LocalDateTime 字符串（可能带 6 位微秒/空格分隔）→ 毫秒；minSdk24 禁 java.time */
private fun parseMillis(s: String): Long = try {
    val t = s.replace('T', ' ').let { if (it.length >= 19) it.substring(0, 19) else it }
    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).parse(t)?.time ?: 0L
} catch (e: Exception) {
    0L
}

private fun stripHtml(s: String): String =
    s.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace("&amp;", "&").trim()
