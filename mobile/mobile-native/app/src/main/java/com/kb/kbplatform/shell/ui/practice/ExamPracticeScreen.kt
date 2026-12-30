/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.practice

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbButton
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.study.StudySelfApi
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbWarn
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 刷题练习（原生）：替换原来套 WebView 的 `/m/exam/practice`。
 *
 * 会话式判分（后端 r11 加固）：`POST /practice/session` 拿 sessionId+题目（不含答案），
 * 每题 `POST /practice/check` 才返回正确答案与解析，且校验 sessionId 归属/有效期——
 * 所以这里必须保持「先开会话、再逐题判分」，不能本地缓存答案。
 *
 * 错题本：答错自动进（服务端只在最近一次答错时保留），答对自动移出；也可「已掌握」手动移除。
 * 主观题（FILL/ESSAY）服务端不自动判分，这里提示去考试作答。
 */
@Composable
fun ExamPracticeScreen(
    onBack: () -> Unit = {},
    openRoute: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()

    var sessionId by remember { mutableStateOf("") }
    var questions by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var idx by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var answered by remember { mutableIntStateOf(0) }
    var correctCount by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }

    var wrongMode by remember { mutableStateOf(false) }
    var wrongs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var wrongLoading by remember { mutableStateOf(false) }
    var wrongMsg by remember { mutableStateOf("") }
    var convertingAll by remember { mutableStateOf(false) }
    var convertingIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var convertedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var expandedRelatedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var relatedLoadingIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var relatedDocsMap by remember { mutableStateOf<Map<Long, List<JSONObject>>>(emptyMap()) }

    fun convertWrongCards(ids: List<Long>, batch: Boolean) {
        if (ids.isEmpty()) return
        if (batch) convertingAll = true else convertingIds = convertingIds + ids
        wrongMsg = ""
        scope.launch {
            try {
                val res = StudySelfApi.wrongToCards(ids)
                val created = res.optInt("created", 0)
                val skipped = res.optInt("skipped", 0)
                convertedIds = convertedIds + ids
                wrongMsg = when {
                    created > 0 && skipped > 0 -> "已新增 $created 张复习卡（跳过已存在 $skipped 张）"
                    created > 0 -> "已转为 $created 张复习卡，可在「复习卡」中背诵"
                    else -> "所选错题已在复习卡中（跳过 $skipped 张）"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                wrongMsg = e.message ?: "转复习卡失败"
            } finally {
                if (batch) convertingAll = false else convertingIds = convertingIds - ids.toSet()
            }
        }
    }

    fun toggleRelatedDocs(qid: Long) {
        if (qid <= 0L) return
        if (qid in expandedRelatedIds) {
            expandedRelatedIds = expandedRelatedIds - qid
            return
        }
        expandedRelatedIds = expandedRelatedIds + qid
        if (relatedDocsMap.containsKey(qid) || qid in relatedLoadingIds) return
        relatedLoadingIds = relatedLoadingIds + qid
        scope.launch {
            try {
                val docs = StudySelfApi.wrongRelatedDocs(qid)
                relatedDocsMap = relatedDocsMap + (qid to docs)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                relatedDocsMap = relatedDocsMap + (qid to emptyList())
            } finally {
                relatedLoadingIds = relatedLoadingIds - qid
            }
        }
    }

    fun newSession() {
        loading = true
        error = ""
        result = null
        selected = emptySet()
        idx = 0
        answered = 0
        correctCount = 0
        scope.launch {
            try {
                val r = KbApi.startPractice(10)
                sessionId = r.optString("sessionId")
                questions = r.optJSONArray("questions")?.objects().orEmpty()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    fun openWrongBook() {
        wrongMode = true
        wrongLoading = true
        scope.launch {
            try {
                wrongs = KbApi.wrongBook().objects()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                wrongs = emptyList()
            } finally {
                wrongLoading = false
            }
        }
    }

    LaunchedEffect(Unit) { newSession() }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = if (wrongMode) "错题本" else "刷题练习", onBack = onBack, actions = {
            if (wrongMode) {
                if (wrongs.isNotEmpty()) {
                    TextButton(
                        enabled = !convertingAll,
                        onClick = {
                            val ids = wrongs.mapNotNull { w -> w.optLong("id", 0L).takeIf { it > 0L } }
                            convertWrongCards(ids, batch = true)
                        },
                    ) {
                        Text(if (convertingAll) "转卡中…" else "全部转卡", fontSize = 13.sp)
                    }
                }
                TextButton(onClick = { wrongMode = false }) { Text("返回练习", fontSize = 13.sp) }
            } else {
                TextButton(onClick = { openWrongBook() }) { Text("错题本", fontSize = 13.sp) }
                TextButton(onClick = { newSession() }) { Text("换一组", fontSize = 13.sp) }
            }
        })

        if (wrongMode) {
            if (wrongMsg.isNotEmpty()) {
                Text(
                    wrongMsg,
                    fontSize = 12.sp,
                    color = KbBlue,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            when {
                wrongLoading -> KbSkeletonPage(count = 4)
                wrongs.isEmpty() -> CenterHint("错题本是空的，继续练习吧")
                else -> LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item { Text("共 ${wrongs.size} 道待复习错题", fontSize = 12.sp, color = KbTextDim) }
                    itemsIndexed(wrongs, key = { i, w -> w.optLong("id", -1L).let { if (it == -1L) "w-$i" else it } }) { _, w ->
                        val qid = w.optLong("id", 0L)
                        val isConverting = qid in convertingIds
                        val isConverted = qid in convertedIds
                        val isExpanded = qid in expandedRelatedIds
                        val isRelLoading = qid in relatedLoadingIds
                        val relDocs = relatedDocsMap[qid]
                        KbCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(stripHtml(w.str("content")), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(6.dp))
                                Text("正确答案：" + correctText(w), fontSize = 12.sp, color = KbGreen)
                                val last = w.str("lastAnswer")
                                if (last.isNotBlank()) {
                                    Text("你上次选：$last", fontSize = 11.5.sp, color = KbRed)
                                }
                                val analysis = stripHtml(w.str("analysis"))
                                if (analysis.isNotBlank()) {
                                    Text("解析：$analysis", fontSize = 11.5.sp, color = KbTextDim,
                                        modifier = Modifier.padding(top = 4.dp))
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (qid > 0L) {
                                        TextButton(onClick = { toggleRelatedDocs(qid) }) {
                                            Text(if (isExpanded) "收起文档" else "关联文档", fontSize = 12.sp)
                                        }
                                        TextButton(
                                            enabled = !isConverting,
                                            onClick = { convertWrongCards(listOf(qid), batch = false) },
                                        ) {
                                            Text(
                                                when {
                                                    isConverting -> "转卡中…"
                                                    isConverted -> "✓ 已转卡"
                                                    else -> "转复习卡"
                                                },
                                                fontSize = 12.sp,
                                                color = KbBlue,
                                            )
                                        }
                                    }
                                    TextButton(onClick = {
                                        scope.launch {
                                            if (runCatching { KbApi.clearWrong(qid) }.isSuccess) {
                                                wrongs = wrongs.filter { it.optLong("id", 0L) != qid }
                                            }
                                        }
                                    }) { Text("已掌握", fontSize = 12.sp, color = KbGreen) }
                                }
                                if (isExpanded) {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                                RoundedCornerShape(10.dp),
                                            )
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text("关联知识库文档", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextDim)
                                        when {
                                            isRelLoading -> Text("正在检索关联文档…", fontSize = 12.sp, color = KbTextDim)
                                            relDocs.isNullOrEmpty() -> Text("未匹配到相关知识库文档", fontSize = 12.sp, color = KbTextDim)
                                            else -> relDocs.forEach { doc ->
                                                val sid = doc.optLong("shareId", 0L)
                                                val did = doc.optLong("docId", 0L)
                                                val title = doc.str("title").ifBlank { "文档 #$did" }
                                                val snippet = doc.str("snippet")
                                                Column(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                                                        .border(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                                        .clickable(enabled = sid > 0L && did > 0L) {
                                                            openRoute("reader/$sid/$did?title=${Uri.encode(title)}")
                                                        }
                                                        .padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            title,
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        Text("查看 →", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                                    }
                                                    if (snippet.isNotBlank()) {
                                                        Text(
                                                            snippet,
                                                            fontSize = 11.5.sp,
                                                            color = KbTextDim,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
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
            }
            return@Column
        }

        when {
            loading -> KbSkeletonPage(count = 5)
            error.isNotEmpty() -> CenterHint(error)
            questions.isEmpty() -> CenterHint("没有可练习的题目")
            idx >= questions.size -> {
                // 完成页
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("本组完成 🎉", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text("共 ${questions.size} 题 · 作答 $answered 题 · 答对 $correctCount 题", fontSize = 13.sp, color = KbTextDim)
                    Spacer(Modifier.height(20.dp))
                    KbButton(text = "再来一组", onClick = { newSession() }, modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    KbButton(text = "看错题本", ghost = true, onClick = { openWrongBook() }, modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth())
                }
            }
            else -> {
                val q = questions[idx]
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
                val correctSet = remember(result) {
                    result?.optJSONArray("correctAnswer")?.objects().orEmpty()
                        .map { it.optString("label") }.filter { it.isNotBlank() }.toSet()
                }
                LinearProgressIndicator(
                    progress = { (idx + 1).toFloat() / questions.size.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().height(3.dp)
                )
                LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                typeLabel,
                                fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                            Spacer(Modifier.weight(1f))
                            Text("第 ${idx + 1} / ${questions.size} 题 · 答对 $correctCount", fontSize = 12.sp, color = KbTextDim)
                        }
                    }
                    item {
                        KbCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp)) {
                                Text(stripHtml(q.optString("content")), fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    if (options.isNotEmpty()) {
                        itemsIndexed(options, key = { i, o -> o.optString("label", "opt-$i") }) { _, o ->
                            val label = o.optString("label")
                            val on = label in selected
                            val revealed = result != null
                            val isRight = revealed && label in correctSet
                            val isWrongPick = revealed && on && label !in correctSet
                            val bgColor = when {
                                isRight -> KbGreen.copy(alpha = 0.13f)
                                isWrongPick -> KbRed.copy(alpha = 0.13f)
                                on -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                else -> MaterialTheme.colorScheme.surface
                            }
                            val borderColor = when {
                                isRight -> KbGreen
                                isWrongPick -> KbRed
                                on -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            }
                            val badgeBg = when {
                                isRight -> KbGreen
                                isWrongPick -> KbRed
                                on -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                            val badgeFg = if (isRight || isWrongPick || on) Color.White else KbTextDim
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(bgColor, RoundedCornerShape(12.dp))
                                    .border(if (isRight || isWrongPick || on) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
                                    .clickable(enabled = !revealed && !checking) {
                                        selected = if (multi) {
                                            if (on) selected - label else selected + label
                                        } else {
                                            setOf(label)
                                        }
                                    }
                                    .padding(horizontal = 13.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(26.dp).background(badgeBg, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = badgeFg)
                                }
                                Text(
                                    stripHtml(o.optString("content")),
                                    fontSize = 14.sp, lineHeight = 20.sp,
                                    modifier = Modifier.weight(1f).padding(start = 11.dp)
                                )
                            }
                        }
                    } else if (manual) {
                        item {
                            Text("主观题（填空/问答）暂由考试统一评阅，练习中不判分。", fontSize = 12.sp, color = KbWarn)
                        }
                    }

                    val r = result
                    if (r != null) {
                        item {
                            val isCorrect = r.optBoolean("correct")
                            val isManual = r.optBoolean("manual")
                            val color = if (isManual) KbWarn else if (isCorrect) KbGreen else KbRed
                            val title = if (isManual) "已提交（主观题需人工评阅）" else if (isCorrect) "回答正确 ✅" else "回答错误 ❌"
                            KbCard(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.08f))) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color)
                                    val ca = r.optJSONArray("correctAnswer")?.objects().orEmpty()
                                    if (ca.isNotEmpty()) {
                                        Text(
                                            "正确答案：" + ca.joinToString("；") { "${it.optString("label")}. ${stripHtml(it.optString("content"))}" },
                                            fontSize = 12.5.sp, color = KbGreen, modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                    val an = stripHtml(r.optString("analysis"))
                                    if (an.isNotBlank()) {
                                        Text("解析：$an", fontSize = 12.5.sp, color = KbTextDim,
                                            modifier = Modifier.padding(top = 6.dp))
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (result == null) {
                                KbButton(
                                    text = if (checking) "判分中…" else if (manual) "跳过本题" else "提交答案",
                                    enabled = !checking && (if (manual) true else selected.isNotEmpty()),
                                    onClick = {
                                        if (manual) {
                                            result = JSONObject().put("manual", true).put("correct", false)
                                            answered++
                                        } else {
                                            checking = true
                                            scope.launch {
                                                try {
                                                    val resp = KbApi.practiceCheck(sessionId, q.optLong("id", 0), selected.toList())
                                                    result = resp
                                                    answered++
                                                    if (!resp.optBoolean("manual") && resp.optBoolean("correct")) correctCount++
                                                } catch (e: Exception) {
                                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                                    error = e.message ?: "判分失败"
                                                } finally {
                                                    checking = false
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                KbButton(
                                    text = if (idx + 1 >= questions.size) "完成" else "下一题",
                                    onClick = {
                                        result = null
                                        selected = emptySet()
                                        idx++
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun correctText(w: JSONObject): String {
    val ca = w.optJSONArray("correctAnswer")?.objects().orEmpty()
    return if (ca.isEmpty()) "—" else ca.joinToString("；") { "${it.optString("label")}. ${stripHtml(it.optString("content"))}" }
}

private fun stripHtml(s: String): String =
    s.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace("&amp;", "&").trim()
