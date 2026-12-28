/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.study

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private fun stripHtmlLite(s: String): String =
    s.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()

/** 原生「我的自建题库 & 个人刷题」页（对齐 Web MyQuiz.vue）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelfExamScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var stats by remember { mutableStateOf<JSONObject?>(null) }
    var questions by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    var showSingleAdd by remember { mutableStateOf(false) }
    var showBatchPaste by remember { mutableStateOf(false) }
    var deletingQ by remember { mutableStateOf<JSONObject?>(null) }
    var practicingCategory by remember { mutableStateOf<String?>(null) }

    suspend fun load(userRefresh: Boolean) {
        if (userRefresh) refreshing = true else loading = stats == null && questions.isEmpty()
        error = ""
        try {
            stats = StudySelfApi.selfExamStats()
            questions = StudySelfApi.selfExamQuestions()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (stats == null) error = e.message ?: "加载失败"
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) { load(userRefresh = false) }

    val activePracticeCat = practicingCategory
    if (activePracticeCat != null) {
        SelfPracticeSubScreen(
            category = activePracticeCat,
            onBack = { practicingCategory = null },
        )
        return
    }

    val totalCount = stats?.optInt("questions", questions.size) ?: questions.size
    val limitCount = stats?.optInt("limit", 300) ?: 300
    val category = stats?.str("category").orEmpty()

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .navigationBarsPadding(),
    ) {
        TopBar(
            title = "我的自建题库",
            onBack = onBack,
            actions = {
                TextButton(onClick = { showSingleAdd = true }) {
                    Text("+ 录题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            },
        )

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { load(userRefresh = true) } },
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when {
                loading -> KbLoading()
                error.isNotEmpty() -> KbError("加载题库失败：$error", onRetry = { scope.launch { load(false) } })
                else -> {
                    val border = BorderStroke(0.8.dp, cs.outline.copy(alpha = 0.7f))
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = cs.surface,
                                border = border,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("个人专属题库", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)
                                            Text("仅自己可见 · 已建 $totalCount / $limitCount 题", fontSize = 12.sp, color = KbTextDim)
                                        }
                                    }
                                    if (limitCount > 0) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(cs.surfaceVariant),
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth((totalCount.toFloat() / limitCount).coerceIn(0f, 1f))
                                                    .background(if (totalCount >= limitCount) KbRed else cs.primary),
                                            )
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { practicingCategory = category },
                                            enabled = category.isNotBlank() && totalCount > 0,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("开始刷题", fontSize = 13.sp)
                                        }
                                        OutlinedButton(
                                            onClick = { showBatchPaste = true },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("批量粘贴导入", fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }

                        if (questions.isEmpty()) {
                            item {
                                KbEmpty("📝", "还没有自建题目\n点右上角「+ 录题」或「批量粘贴导入」开始建库")
                            }
                        } else {
                            items(questions, key = { it.optLong("id", 0L) }) { q ->
                                val qType = when (q.str("type").uppercase()) {
                                    "MULTI" -> "多选"
                                    "JUDGE" -> "判断"
                                    else -> "单选"
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = cs.surface,
                                    border = border,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(cs.primary.copy(alpha = 0.12f))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                            ) {
                                                Text(qType, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = cs.primary)
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                formatDateTime(q.str("createdAt")),
                                                fontSize = 11.sp,
                                                color = KbTextDim,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(onClick = { deletingQ = q }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Filled.DeleteOutline, contentDescription = "删除", tint = KbRed.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        Text(
                                            stripHtmlLite(q.str("content")),
                                            fontSize = 14.sp,
                                            lineHeight = 20.sp,
                                            color = cs.onSurface,
                                        )
                                        val ana = q.str("analysis")
                                        if (ana.isNotBlank()) {
                                            Text(
                                                "解析：$ana",
                                                fontSize = 12.sp,
                                                lineHeight = 18.sp,
                                                color = KbTextDim,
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
    }

    if (showSingleAdd) {
        SingleQuestionDialog(
            onDismiss = { showSingleAdd = false },
            onSave = { draft ->
                scope.launch {
                    runCatching {
                        val n = StudySelfApi.selfExamBatchCreate(listOf(draft))
                        showSingleAdd = false
                        Toast.makeText(ctx, "已添加 $n 道题", Toast.LENGTH_SHORT).show()
                        load(false)
                    }.onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        Toast.makeText(ctx, it.message ?: "添加失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    if (showBatchPaste) {
        BatchPasteQuestionDialog(
            onDismiss = { showBatchPaste = false },
            onImport = { drafts ->
                scope.launch {
                    runCatching {
                        val n = StudySelfApi.selfExamBatchCreate(drafts.take(50))
                        showBatchPaste = false
                        Toast.makeText(ctx, "已导入 $n 道题", Toast.LENGTH_SHORT).show()
                        load(false)
                    }.onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        Toast.makeText(ctx, it.message ?: "导入失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    deletingQ?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingQ = null },
            title = { Text("删除题目") },
            text = { Text("确定从个人题库中移除这道题吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            runCatching {
                                StudySelfApi.selfExamDeleteQuestion(target.optLong("id", 0L))
                                deletingQ = null
                                load(false)
                            }.onFailure {
                                if (it is kotlinx.coroutines.CancellationException) throw it
                                Toast.makeText(ctx, it.message ?: "删除失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                ) { Text("删除", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { deletingQ = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun SelfPracticeSubScreen(
    category: String,
    onBack: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var sessionId by remember { mutableStateOf("") }
    var questions by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var idx by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var checkRes by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var checking by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    var answered by remember { mutableIntStateOf(0) }
    var correct by remember { mutableIntStateOf(0) }

    fun startBatch() {
        loading = true
        err = ""
        idx = 0
        selected = emptySet()
        checkRes = null
        answered = 0
        correct = 0
        scope.launch {
            try {
                val resp = StudySelfApi.startCategoryPractice(category, 10)
                sessionId = resp.str("sessionId")
                val arr = resp.optJSONArray("questions")
                questions = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                err = e.message ?: "开启个人刷题失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(category) { startBatch() }

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .navigationBarsPadding(),
    ) {
        TopBar(
            title = "自建题库刷题",
            onBack = onBack,
            actions = {
                TextButton(onClick = { startBatch() }) {
                    Text("换一组", fontSize = 13.sp)
                }
            },
        )
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError(err, onRetry = { startBatch() })
            questions.isEmpty() -> KbEmpty("📚", "暂无可练习的题目")
            else -> {
                val q = questions.getOrNull(idx) ?: return
                val qId = q.optLong("id", 0L)
                val qType = q.str("type").uppercase()
                val multi = qType.contains("MULTI")
                val optsArr = q.optJSONArray("options") ?: JSONArray()
                val opts = (0 until optsArr.length()).mapNotNull { optsArr.optJSONObject(it) }

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("第 ${idx + 1} / ${questions.size} 题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                        Text(if (multi) "多选题" else if (qType == "JUDGE") "判断题" else "单选题", fontSize = 12.sp, color = cs.primary)
                        Spacer(Modifier.weight(1f))
                        if (answered > 0) {
                            Text("正确 $correct / $answered", fontSize = 12.sp, color = KbGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surface,
                        border = BorderStroke(0.8.dp, cs.outline.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stripHtmlLite(q.str("content")),
                            fontSize = 15.sp,
                            lineHeight = 23.sp,
                            color = cs.onSurface,
                            modifier = Modifier.padding(16.dp),
                        )
                    }

                    opts.forEach { o ->
                        val lb = o.str("label")
                        val txt = stripHtmlLite(o.str("content"))
                        val on = lb in selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) cs.primary.copy(alpha = 0.1f) else cs.surface)
                                .border(
                                    if (on) 1.4.dp else 0.8.dp,
                                    if (on) cs.primary else cs.outline.copy(alpha = 0.7f),
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable(enabled = checkRes == null && !checking) {
                                    selected = if (multi) {
                                        if (on) selected - lb else selected + lb
                                    } else {
                                        setOf(lb)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(if (on) cs.primary else cs.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(lb, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (on) cs.onPrimary else cs.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(txt, fontSize = 14.sp, color = cs.onSurface, modifier = Modifier.weight(1f))
                        }
                    }

                    checkRes?.let { cr ->
                        val ok = cr.optBoolean("correct", false)
                        val ansArr = cr.optJSONArray("correctAnswer")
                        val ansList = if (ansArr == null) emptyList() else (0 until ansArr.length()).map { ansArr.optString(it) }
                        val ana = cr.str("analysis")
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (ok) KbGreen.copy(alpha = 0.1f) else KbRed.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, if (ok) KbGreen.copy(alpha = 0.35f) else KbRed.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    if (ok) "✓ 回答正确" else "✗ 回答有误（已加入错题本）",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (ok) KbGreen else KbRed,
                                )
                                if (ansList.isNotEmpty()) {
                                    Text("正确答案：${ansList.joinToString("、")}", fontSize = 13.sp, color = cs.onSurface)
                                }
                                if (ana.isNotBlank()) {
                                    Text("解析：$ana", fontSize = 12.5.sp, color = cs.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (checkRes == null) {
                        Button(
                            onClick = {
                                if (selected.isEmpty() || checking) return@Button
                                checking = true
                                scope.launch {
                                    runCatching {
                                        val r = StudySelfApi.practiceCheck(sessionId, qId, selected.sorted())
                                        checkRes = r
                                        answered += 1
                                        if (r.optBoolean("correct", false)) correct += 1
                                    }.onFailure {
                                        if (it is kotlinx.coroutines.CancellationException) throw it
                                        err = it.message ?: "判分失败"
                                    }
                                    checking = false
                                }
                            },
                            enabled = selected.isNotEmpty() && !checking,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (checking) "判分中…" else "提交核对")
                        }
                    } else if (idx < questions.lastIndex) {
                        Button(
                            onClick = {
                                idx += 1
                                selected = emptySet()
                                checkRes = null
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("下一题") }
                    } else {
                        Button(
                            onClick = { startBatch() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("本组已完成 · 再来一组") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SingleQuestionDialog(
    onDismiss: () -> Unit,
    onSave: (AndroidDraftQuestion) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var qType by remember { mutableStateOf("SINGLE") }
    var stem by remember { mutableStateOf("") }
    var analysis by remember { mutableStateOf("") }
    val optTexts = remember { mutableStateListOf("", "", "", "") }
    var correctSet by remember { mutableStateOf(setOf("A")) }
    var judgeTrue by remember { mutableStateOf(true) }
    val labels = listOf("A", "B", "C", "D")

    val valid = stem.isNotBlank() && (
        qType == "JUDGE" ||
            (optTexts.count { it.isNotBlank() } >= 2 && correctSet.any { lb ->
                val i = labels.indexOf(lb)
                i in optTexts.indices && optTexts[i].isNotBlank()
            })
        )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("录入个人题目", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("SINGLE" to "单选", "MULTI" to "多选", "JUDGE" to "判断").forEach { (code, lb) ->
                        val active = qType == code
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) cs.primary else cs.surfaceVariant)
                                .clickable {
                                    qType = code
                                    if (code == "SINGLE" && correctSet.size > 1) correctSet = setOf(correctSet.first())
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(lb, fontSize = 12.5.sp, color = if (active) cs.onPrimary else cs.onSurface)
                        }
                    }
                }
                OutlinedTextField(
                    value = stem,
                    onValueChange = { stem = it },
                    label = { Text("题干（必填）") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (qType == "JUDGE") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("正确答案：", fontSize = 13.sp)
                        listOf(true to "正确", false to "错误").forEach { (v, lb) ->
                            val active = judgeTrue == v
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) KbGreen else cs.surfaceVariant)
                                    .clickable { judgeTrue = v }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text(lb, fontSize = 12.5.sp, color = if (active) cs.onPrimary else cs.onSurface)
                            }
                        }
                    }
                } else {
                    Text("点左侧字母标记正确答案（至少填 2 个选项）", fontSize = 11.5.sp, color = KbTextDim)
                    labels.forEachIndexed { i, lb ->
                        val isAns = lb in correctSet
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(if (isAns) KbGreen else cs.surfaceVariant)
                                    .clickable {
                                        correctSet = if (qType == "MULTI") {
                                            if (isAns && correctSet.size > 1) correctSet - lb else correctSet + lb
                                        } else {
                                            setOf(lb)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(lb, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (isAns) cs.onPrimary else cs.onSurfaceVariant)
                            }
                            OutlinedTextField(
                                value = optTexts[i],
                                onValueChange = { optTexts[i] = it },
                                placeholder = { Text("选项 $lb") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = analysis,
                    onValueChange = { analysis = it },
                    label = { Text("答案解析（可选）") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val opts = if (qType == "JUDGE") {
                        listOf(AndroidDraftOption("A", "正确", judgeTrue), AndroidDraftOption("B", "错误", !judgeTrue))
                    } else {
                        labels.mapIndexedNotNull { i, lb ->
                            val txt = optTexts[i].trim()
                            if (txt.isEmpty()) null else AndroidDraftOption(lb, txt, lb in correctSet)
                        }
                    }
                    onSave(AndroidDraftQuestion(qType, stem.trim(), analysis.trim(), opts))
                },
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun BatchPasteQuestionDialog(
    onDismiss: () -> Unit,
    onImport: (List<AndroidDraftQuestion>) -> Unit,
) {
    var raw by remember { mutableStateOf("") }
    val parsed = remember(raw) { parseAndroidPastedQuestions(raw) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量粘贴导入（最多 50 题）", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "每题空一行，格式示例：\n1. 题干内容\nA. 选项一\nB. 选项二\n答案：A\n解析：可选说明",
                    fontSize = 11.5.sp,
                    color = KbTextDim,
                )
                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it },
                    placeholder = { Text("粘贴题目文本…") },
                    minLines = 6,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (raw.isBlank()) "等待粘贴"
                    else if (parsed.isEmpty()) "暂未识别到有效题目"
                    else "已识别 ${parsed.size} 道题目",
                    fontSize = 12.sp,
                    color = if (parsed.isNotEmpty()) KbGreen else KbTextDim,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed.isNotEmpty(),
                onClick = { onImport(parsed) },
            ) { Text("导入 ${parsed.size.coerceAtMost(50)} 题") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
