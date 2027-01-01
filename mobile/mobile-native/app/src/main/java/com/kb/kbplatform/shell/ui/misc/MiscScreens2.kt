/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.misc

import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.TokenStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.KbButton
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbImageLightbox
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.LightboxImage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbWarn
import com.kb.kbplatform.shell.ui.theme.KbRed
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal enum class L2 { Loading, Ok, Empty }

private fun simpleList(raw: JSONArray?): List<JSONObject> {
    raw ?: return emptyList()
    return (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }
}

// ============ 课程中心（对标 MobileCourses）============

@Composable
fun CoursesScreen(
    onBack: () -> Unit,
    openCourse: (Long, String) -> Unit,
    openCertificates: (() -> Unit)? = null,
    openStudyPlans: (() -> Unit)? = null,
) {
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        state = L2.Loading
        err = ""
        try {
            items = simpleList(KbApi.courses())
            state = if (items.isEmpty()) L2.Empty else L2.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = L2.Empty
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(
            title = "课程中心",
            onBack = onBack,
            actions = {
                if (openStudyPlans != null) {
                    TextButton(onClick = openStudyPlans) {
                        Text("学习计划", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (openCertificates != null) {
                    TextButton(onClick = openCertificates) {
                        Text("证书", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
        )
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> if (err.isNotEmpty()) {
                com.kb.kbplatform.shell.ui.common.KbError("课程加载失败：$err", onRetry = { tick++ })
            } else KbEmpty("📚", "暂无课程")
            L2.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.optLong("id", 0) }) { c ->
                    KbCard(Modifier.fillMaxWidth().clickable {
                        openCourse(c.optLong("id", 0), c.optString("title"))
                    }) {
                        Column(Modifier.padding(14.dp)) {
                            Text(c.optString("title").ifBlank { "未命名课程" },
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            // 后端简介字段是 summary（description 不存在）
                            val intro = c.str("summary").ifBlank { c.str("description") }
                            if (intro.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(intro, fontSize = 12.sp,
                                    color = KbTextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOf(
                                    "${c.optInt("chapterCount", c.optJSONArray("chapters")?.length() ?: 0)} 章节",
                                    formatDateTime(c.optString("createdAt"))
                                ).joinToString(" · "),
                                fontSize = 11.sp, color = KbTextDim
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============ 课程详情 + 章节（对标 MobileCourseDetail/MobileChapter 的学习闭环）============

@Composable
fun CourseDetailScreen(courseId: Long, titleHint: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var chapters by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var doneIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var expandedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var openNoteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var noteDrafts by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var noteLoadedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var noteSavingIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var msg by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(courseId, tick) {
        state = L2.Loading
        err = ""
        try {
            detail = KbApi.courseDetail(courseId)
            chapters = detail?.optJSONArray("chapters")?.objects() ?: emptyList()
            state = L2.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = L2.Empty
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = titleHint.ifBlank { "课程" }, onBack = onBack)
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = KbGreen, modifier = Modifier.padding(horizontal = 16.dp))
        when (state) {
            L2.Loading -> KbLoading()
            // 404 才是「不存在或已下架」；网络失败要给重试，别让用户以为课程没了
            L2.Empty -> if (err.isNotEmpty()) {
                com.kb.kbplatform.shell.ui.common.KbError("课程加载失败：$err", onRetry = { tick++ })
            } else KbEmpty("📚", "课程不存在或已下架")
            L2.Ok -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                // 后端 course 的简介字段是 summary（没有 description，别只读后者，否则整段不显示）
                val intro = detail?.optJSONObject("course")?.let { c ->
                    c.str("summary").ifBlank { c.str("description") }
                }.orEmpty()
                if (intro.isNotEmpty()) {
                    Text(intro, fontSize = 13.sp, color = KbTextDim)
                    Spacer(Modifier.height(12.dp))
                }
                Text("章节（${chapters.size}）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                chapters.forEachIndexed { i, ch ->
                    val chId = ch.optLong("id", 0)
                    val done = doneIds.contains(chId) || ch.optBoolean("finished", false)
                    KbCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(26.dp).background(
                                        if (done) KbGreen.copy(alpha = 0.15f) else KbBlue.copy(alpha = 0.12f),
                                        CircleShape
                                    ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (done) "✓" else "${i + 1}",
                                        fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                        color = if (done) KbGreen else KbBlue
                                    )
                                }
                                Spacer(Modifier.size(10.dp))
                                Text(
                                    ch.optString("title").ifBlank { "第 ${i + 1} 章" },
                                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (ch.optString("content").isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                // 章节正文解析一次即可，别在每次重组（点赞/消息变化）时重解析
                                val chapterText = remember(ch.optString("content")) {
                                    android.text.Html.fromHtml(ch.optString("content"), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
                                }
                                val expanded = chId in expandedIds
                                SelectionContainer {
                                    Text(
                                        chapterText,
                                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (expanded) Int.MAX_VALUE else 6,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (chapterText.length > 160 || chapterText.count { it == '\n' } >= 5) {
                                    TextButton(
                                        onClick = {
                                            expandedIds = if (expanded) expandedIds - chId else expandedIds + chId
                                        },
                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                                    ) {
                                        Text(if (expanded) "收起" else "展开全文", fontSize = 12.sp)
                                    }
                                }
                            }
                            val noteOpen = chId in openNoteIds
                            val noteSaving = chId in noteSavingIds
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (!done) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            // 只有接口成功才记完成，否则重载后勾选会「凭空消失」
                                            if (runCatching { KbApi.finishChapter(courseId, chId) }.isSuccess) {
                                                doneIds = doneIds + chId
                                                msg = "已完成一节"
                                            } else {
                                                msg = "标记失败，请重试"
                                            }
                                        }
                                    }) { Text("标记完成", fontSize = 12.sp) }
                                }
                                TextButton(onClick = {
                                    if (noteOpen) {
                                        openNoteIds = openNoteIds - chId
                                    } else {
                                        openNoteIds = openNoteIds + chId
                                        if (chId !in noteLoadedIds) {
                                            scope.launch {
                                                val txt = runCatching {
                                                    com.kb.kbplatform.shell.ui.study.StudySelfApi.getChapterNote(chId)
                                                }.getOrDefault("")
                                                noteDrafts = noteDrafts + (chId to txt)
                                                noteLoadedIds = noteLoadedIds + chId
                                            }
                                        }
                                    }
                                }) {
                                    Text(if (noteOpen) "收起笔记" else "本章笔记", fontSize = 12.sp)
                                }
                            }
                            if (noteOpen) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = noteDrafts[chId].orEmpty(),
                                    onValueChange = { noteDrafts = noteDrafts + (chId to it) },
                                    placeholder = { Text("记录本章学习要点与心得（仅自己可见）…", fontSize = 12.sp) },
                                    minLines = 2,
                                    maxLines = 6,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    OutlinedButton(
                                        enabled = !noteSaving,
                                        onClick = {
                                            noteSavingIds = noteSavingIds + chId
                                            scope.launch {
                                                val ok = runCatching {
                                                    com.kb.kbplatform.shell.ui.study.StudySelfApi.saveChapterNote(
                                                        chId,
                                                        noteDrafts[chId].orEmpty(),
                                                    )
                                                }.isSuccess
                                                noteSavingIds = noteSavingIds - chId
                                                msg = if (ok) "本章笔记已保存" else "保存笔记失败，请重试"
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Text(if (noteSaving) "保存中…" else "保存笔记", fontSize = 12.sp)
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

// ============ 错题本（对标 MobilePracticeWrong）============

@Composable
fun CertificatesScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val storeInfo = com.kb.kbplatform.shell.TokenStore.info.value
    val learnerName = storeInfo?.optString("displayName").orEmpty().ifBlank {
        storeInfo?.optString("username").orEmpty().ifBlank { "学员" }
    }
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var previewCert by remember { mutableStateOf<JSONObject?>(null) }

    LaunchedEffect(tick) {
        state = L2.Loading
        err = ""
        try {
            items = simpleList(KbApi.myCertificates())
            state = if (items.isEmpty()) L2.Empty else L2.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = L2.Empty
        }
    }

    Column(Modifier.fillMaxSize().background(cs.background).navigationBarsPadding()) {
        TopBar(title = "结业证书", onBack = onBack)
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> if (err.isNotEmpty()) {
                com.kb.kbplatform.shell.ui.common.KbError("证书加载失败：$err", onRetry = { tick++ })
            } else {
                KbEmpty("🎓", "暂未获得结业证书\n学完课程全部章节并通过考试后自动颁发")
            }
            L2.Ok -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items, key = { it.optString("certNo").ifBlank { "${it.optLong("courseId")}" } }) { c ->
                    val courseTitle = c.optString("courseTitle").ifBlank { "培训课程" }
                    val score = c.optInt("score", 0)
                    val certNo = c.optString("certNo").ifBlank { "—" }
                    val issuedAt = formatDateTime(c.optString("issuedAt"))
                    androidx.compose.material3.Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFFDF9EE),
                        border = androidx.compose.foundation.BorderStroke(1.2.dp, Color(0xFFD4B46A)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { previewCert = c },
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("结 业 证 书", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A6A1D))
                                Text("成绩 $score 分", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF8A1F1F))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text("《$courseTitle》", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF2D2018))
                            Spacer(Modifier.height(6.dp))
                            Text("编号：$certNo  ·  颁发：$issuedAt", fontSize = 11.5.sp, color = Color(0xFF6B5A38))
                        }
                    }
                }
            }
        }
    }

    previewCert?.let { c ->
        val courseTitle = c.optString("courseTitle").ifBlank { "培训课程" }
        val score = c.optInt("score", 0)
        val certNo = c.optString("certNo").ifBlank { "—" }
        val issuedAt = formatDateTime(c.optString("issuedAt"))
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { previewCert = null },
            title = { Text("结业证书详情", fontWeight = FontWeight.Bold) },
            text = {
                androidx.compose.material3.Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFFDF9EE),
                    border = androidx.compose.foundation.BorderStroke(1.6.dp, Color(0xFFB08D3E)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Column(
                            Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("结 业 证 书", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A6A1D))
                            Text("兹 证 明", fontSize = 12.sp, color = Color(0xFF6B5A38))
                            Text(learnerName, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2D2018))
                            Text(
                                "已完成课程《$courseTitle》全部章节学习，并通过结业考试（成绩 $score 分，合格），特发此证。",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = Color(0xFF4A3A24),
                            )
                            Spacer(Modifier.height(6.dp))
                            Column(Modifier.fillMaxWidth()) {
                                Text("证书编号：$certNo", fontSize = 11.5.sp, color = Color(0xFF6B5A38))
                                Text("颁发日期：$issuedAt", fontSize = 11.5.sp, color = Color(0xFF6B5A38))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { previewCert = null }) { Text("关闭") }
            },
        )
    }
}

@Composable
fun WrongBookScreen(
    onBack: () -> Unit,
    openRoute: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var msg by remember { mutableStateOf("") }
    var convertingAll by remember { mutableStateOf(false) }
    var convertingIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var convertedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var expandedRelatedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var relatedLoadingIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var relatedDocsMap by remember { mutableStateOf<Map<Long, List<JSONObject>>>(emptyMap()) }

    fun stripWrongHtml(raw: String): String =
        raw.replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun convertCards(ids: List<Long>, batch: Boolean) {
        if (ids.isEmpty()) return
        if (batch) convertingAll = true else convertingIds = convertingIds + ids
        msg = ""
        scope.launch {
            try {
                val res = com.kb.kbplatform.shell.ui.study.StudySelfApi.wrongToCards(ids)
                val created = res.optInt("created", 0)
                val skipped = res.optInt("skipped", 0)
                convertedIds = convertedIds + ids
                msg = when {
                    created > 0 && skipped > 0 -> "已新增 $created 张复习卡（跳过已存在 $skipped 张）"
                    created > 0 -> "已转为 $created 张复习卡，可在「复习卡」中背诵"
                    else -> "所选错题已在复习卡中（跳过 $skipped 张）"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "转复习卡失败"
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
                val docs = com.kb.kbplatform.shell.ui.study.StudySelfApi.wrongRelatedDocs(qid)
                relatedDocsMap = relatedDocsMap + (qid to docs)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                relatedDocsMap = relatedDocsMap + (qid to emptyList())
            } finally {
                relatedLoadingIds = relatedLoadingIds - qid
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            items = simpleList(KbApi.wrongBook())
            state = if (items.isEmpty()) L2.Empty else L2.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            state = L2.Empty
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(
            title = "错题本",
            onBack = onBack,
            actions = {
                if (items.isNotEmpty()) {
                    TextButton(
                        enabled = !convertingAll,
                        onClick = {
                            val ids = items.mapNotNull { q -> q.optLong("id", 0L).takeIf { it > 0L } }
                            convertCards(ids, batch = true)
                        },
                    ) {
                        Text(if (convertingAll) "转卡中…" else "全部转卡", fontSize = 13.sp)
                    }
                }
            },
        )
        if (msg.isNotEmpty()) {
            Text(
                msg,
                fontSize = 12.sp,
                color = KbBlue,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> KbEmpty("📕", "没有错题，继续保持！")
            L2.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.optLong("id", it.hashCode().toLong()) }) { q ->
                    val qid = q.optLong("id", 0L)
                    val isConverting = qid in convertingIds
                    val isConverted = qid in convertedIds
                    val isExpanded = qid in expandedRelatedIds
                    val isRelLoading = qid in relatedLoadingIds
                    val relDocs = relatedDocsMap[qid]
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            SelectionContainer {
                                Column {
                                    Text(stripWrongHtml(q.str("content")), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    val ca = q.optJSONArray("correctAnswer")?.objects()
                                        ?.joinToString("　") { "${it.str("label")}. ${stripWrongHtml(it.str("content"))}" }
                                    if (!ca.isNullOrEmpty()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text("正确答案：$ca", fontSize = 12.sp, color = KbGreen)
                                    }
                                    val last = q.str("lastAnswer")
                                    if (last.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text("上次误选：$last", fontSize = 11.5.sp, color = KbRed)
                                    }
                                    val analysis = stripWrongHtml(q.str("analysis"))
                                    if (analysis.isNotEmpty()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text("解析：$analysis", fontSize = 12.sp, color = KbTextDim)
                                    }
                                }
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
                                        onClick = { convertCards(listOf(qid), batch = false) },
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
                                    TextButton(onClick = {
                                        scope.launch {
                                            if (runCatching { KbApi.clearWrong(qid) }.isSuccess) {
                                                val next = items.filter { it.optLong("id", 0L) != qid }
                                                items = next
                                                if (next.isEmpty()) state = L2.Empty
                                            }
                                        }
                                    }) {
                                        Text("已掌握", fontSize = 12.sp, color = KbGreen)
                                    }
                                }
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
                                                        openRoute("reader/$sid/$did?title=${android.net.Uri.encode(title)}")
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
    }
}

// BadgesScreen 已迁移至同包独立文件 GrowthScreens.kt


// ============ 文件中心（对标 MobileFiles）============

@Composable
fun FilesScreen(onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var tick by remember { mutableIntStateOf(0) }
    var uploading by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var previewIndex by remember { mutableStateOf<Int?>(null) }

    val imageGallery = remember(items) {
        val imgs = ArrayList<LightboxImage>()
        val idxByUrl = HashMap<String, Int>()
        items.forEach { f ->
            val u = f.optString("url")
            if (u.isNotBlank() && FILE_IMG_EXT_RE.containsMatchIn(u.lowercase())) {
                val full = resolveArticleFullImgUrl(u)
                val thumb = resolveArticleImgUrl(u, width = 800)
                if (full != null) {
                    val name = f.optString("name").ifBlank { u.substringAfterLast('/') }
                    idxByUrl[u] = imgs.size
                    imgs.add(LightboxImage(url = full, caption = name, fallbackUrl = thumb))
                }
            }
        }
        imgs to idxByUrl
    }

    LaunchedEffect(tick) {
        state = L2.Loading
        err = ""
        try {
            items = simpleList(KbApi.myFiles())
            state = if (items.isEmpty()) L2.Empty else L2.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = L2.Empty
        }
    }

    // 上传入口：后端只收图片 / 音频 / 视频 / PDF（FileService.ALLOWED + 魔数嗅探），
    // 选择器直接按类型过滤，免得用户选了 txt/docx 才在上传时被拒
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        uploading = true
        msg = ""
        scope.launch {
            var tmp: java.io.File? = null
            try {
                val rawName = queryDisplayName(ctx, uri) ?: "upload_${System.currentTimeMillis()}"
                // 显示名不可信：去掉路径分隔符，并加随机前缀，避免 ../ 越界写或同名互相覆盖
                val name = rawName.replace('/', '_').replace('\\', '_').takeLast(120)
                val f = java.io.File(ctx.cacheDir, System.currentTimeMillis().toString() + "_" + name)
                tmp = f
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    f.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("无法读取所选文件")
                val mime = guessUploadMime(name, ctx.contentResolver.getType(uri))
                KbApi.uploadMyFile(f, mime)
                msg = "上传成功：$name"
                tick++
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "上传失败"
            } finally {
                tmp?.let { runCatching { it.delete() } }
                uploading = false
            }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "我的文件", onBack = onBack, actions = {
            TextButton(enabled = !uploading, onClick = { picker.launch(PICK_MIMES) }) {
                Text(if (uploading) "上传中…" else "上传", fontSize = 13.sp)
            }
        })
        if (msg.isNotEmpty()) {
            Text(
                msg, fontSize = 11.5.sp, color = KbBlue,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> if (err.isNotEmpty()) {
                com.kb.kbplatform.shell.ui.common.KbError("文件列表加载失败：$err", onRetry = { tick++ })
            } else KbEmpty("🗂️", "暂无文件\n支持图片 / 音频 / 视频 / PDF（单个 ≤ 50MB）\n点右上角「上传」，或把文件分享到 App")
            L2.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.optLong("id", it.hashCode().toLong()) }) { f ->
                    val url = f.optString("url")
                    val imgIdx = imageGallery.second[url]
                    val thumbUrl = remember(url) {
                        if (imgIdx != null) resolveArticleImgUrl(url, width = 240) ?: resolveArticleFullImgUrl(url) else null
                    }
                    KbCard(
                        Modifier
                            .fillMaxWidth()
                            .then(if (imgIdx != null) Modifier.clickable { previewIndex = imgIdx } else Modifier)
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (thumbUrl != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(thumbUrl).crossfade(true).build(),
                                    contentDescription = "点击查看大图",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        f.optString("name").ifBlank { url.substringAfterLast('/') },
                                        fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (url.isNotEmpty()) {
                                        TextButton(
                                            onClick = {
                                                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                                    as android.content.ClipboardManager
                                                cm.setPrimaryClip(android.content.ClipData.newPlainText("文件链接", url))
                                                msg = "已复制文件链接"
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                        ) { Text("复制链接", fontSize = 11.5.sp) }
                                    }
                                }
                                Text(
                                    formatDateTime(f.optString("createdAt")),
                                    fontSize = 11.sp, color = KbTextDim
                                )
                                if (url.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        url,
                                        fontSize = 10.sp, color = KbBlue, maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewIndex?.let { idx ->
        KbImageLightbox(
            images = imageGallery.first,
            initialIndex = idx,
            onDismiss = { previewIndex = null },
        )
    }
}

private val FILE_IMG_EXT_RE = Regex("\\.(png|jpe?g|gif|webp|bmp|svg)(\\?.*)?$")

/** 上传白名单 MIME（后端 FileService.ALLOWED 的子集；给选择器做类型过滤） */
private val PICK_MIMES = arrayOf(
    "image/*", "audio/*", "video/*", "application/pdf"
)

/** 扩展名 → MIME 兜底：不少机型/分享来源给不出准确 type，回退 octet-stream 会被后端直接拒 */
private val UPLOAD_EXT_MIME = mapOf(
    "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif",
    "webp" to "image/webp", "bmp" to "image/bmp",
    "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg", "m4a" to "audio/mp4",
    "flac" to "audio/flac", "aac" to "audio/aac",
    "mp4" to "video/mp4", "webm" to "video/webm", "pdf" to "application/pdf"
)

/** 优先用系统给的 type，缺失/泛型时按扩展名推断（仍拿不到就交给后端报错，文案后端已给中文） */
private fun guessUploadMime(name: String, declared: String?): String {
    val t = declared.orEmpty().lowercase()
    if (t.isNotEmpty() && t != "application/octet-stream" && t != "*/*") return t
    return UPLOAD_EXT_MIME[name.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"
}

/** 取文件选择器返回的显示名（拿不到就返回 null，由调用方兜底命名） */
private fun queryDisplayName(ctx: android.content.Context, uri: android.net.Uri): String? = runCatching {
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
    }
}.getOrNull()

// ============ 版本历史（对标 MobileVersions）============

@Composable
fun VersionsScreen(shareId: Long, docId: Long, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var msg by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        state = L2.Loading
        err = ""
        try {
            items = simpleList(KbApi.docVersions(shareId, docId))
            state = if (items.isEmpty()) L2.Empty else L2.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = L2.Empty
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "历史版本", onBack = onBack)
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = KbGreen, modifier = Modifier.padding(horizontal = 16.dp))
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> if (err.isNotEmpty()) {
                com.kb.kbplatform.shell.ui.common.KbError("版本列表加载失败：$err", onRetry = { tick++ })
            } else KbEmpty("🕘", "还没有保存过版本快照")
            L2.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.optLong("id", it.hashCode().toLong()) }) { v ->
                    KbCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    v.optString("title").ifBlank { "版本 ${v.optLong("id", 0)}" },
                                    fontSize = 14.sp, fontWeight = FontWeight.Medium
                                )
                                Text(formatDateTime(v.optString("createdAt")), fontSize = 11.sp, color = KbTextDim)
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    if (runCatching { KbApi.restoreDocVersion(shareId, docId, v.optLong("id", 0)) }.isSuccess) {
                                        msg = "已恢复到该版本"
                                    } else {
                                        msg = "恢复失败，请重试"
                                    }
                                }
                            }) { Text("恢复", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}

/** 权限码分组（与桌面/Web 同一套中文标签；后端会再按「只能授予自身拥有」校验） */
private val ROLE_PERM_GROUPS: List<Pair<String, List<Pair<String, String>>>> = listOf(
    "内容与审核" to listOf(
        "DOC_REVIEW" to "文章审核",
        "POST_MANAGE" to "帖子管理",
        "TAXONOMY_MANAGE" to "分类标签管理",
        "BANNED_WORDS_MANAGE" to "违禁词管理",
        "AVATAR_REVIEW" to "头像审核",
    ),
    "共享文档" to listOf(
        "SHARE_CREATE" to "创建团队空间",
        "SHARE_VIEW" to "共享空间（查看）",
        "SHARE_DELETE" to "共享空间（删除）",
        "SHARE_CAPACITY" to "共享空间（容量分配）",
    ),
    "培训与考核" to listOf(
        "COURSE_MANAGE" to "培训管理",
        "EXAM_MANAGE" to "考试管理",
    ),
    "站点设置" to listOf(
        "SITE_FEATURE_MANAGE" to "功能开关",
        "SITE_SETTINGS_MANAGE" to "站点配置",
        "SSO_MANAGE" to "企业登录",
        "SYSTEM_STATUS_VIEW" to "系统状态",
    ),
    "系统与运营" to listOf(
        "USER_MANAGE" to "用户管理",
        "STATS_VIEW" to "数据看板",
        "ANNOUNCEMENT_MANAGE" to "公告管理",
        "DOC_EXPORT" to "文档导出",
        "ASSET_MANAGE" to "资产管理",
        "SOFTWARE_MANAGE" to "软件库管理",
        "BLACKLIST_MANAGE" to "黑名单管理",
        "CORE_MAINTAIN" to "站点设置（全部）",
        "AI_MANAGE" to "AI 模型管理",
        "AUDIT_VIEW" to "操作审计",
        "LOGIN_LOG_VIEW" to "登录日志",
    ),
    "演示与约束" to listOf(
        "ADMIN_VIEW" to "后台只读浏览",
        "DEMO_MODE" to "演示权限（只读）",
    ),
)

private val ROLE_PERM_LABELS: Map<String, String> =
    ROLE_PERM_GROUPS.flatMap { it.second }.toMap()

// ============ 角色管理（对标 MobileAdminRoles）============

@Composable
fun AdminRolesScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var reload by remember { mutableStateOf(0) }
    var memberCounts by remember { mutableStateOf<JSONObject?>(null) }
    var createOpen by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<JSONObject?>(null) }
    var deleteTarget by remember { mutableStateOf<JSONObject?>(null) }
    var actionMsg by remember { mutableStateOf("") }
    LaunchedEffect(reload) {
        try {
            items = simpleList(KbApi.adminRoles())
            memberCounts = runCatching { KbApi.adminRoleMemberCounts() }.getOrNull()
            state = if (items.isEmpty()) L2.Empty else L2.Ok
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; state = L2.Empty }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "角色管理", onBack = onBack) {
            TextButton(onClick = { createOpen = true }) { Text("＋ 新建", fontSize = 13.sp) }
        }
        if (actionMsg.isNotEmpty()) {
            Text(actionMsg, fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> KbEmpty("👤", "暂无自定义角色")
            L2.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.optLong("id", 0) }) { r ->
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            val builtin = r.optBoolean("builtin", false)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(r.optString("name").ifBlank { "角色" }, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f))
                                val cnt = memberCounts?.optInt(r.optLong("id", 0).toString(), 0) ?: 0
                                if (cnt > 0) {
                                    Text("$cnt 人", fontSize = 10.5.sp, color = KbBlue,
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .background(KbBlue.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp))
                                }
                                if (builtin) {
                                    Text("内置", fontSize = 10.sp, color = KbTextDim,
                                        modifier = Modifier
                                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp))
                                }
                            }
                            val rCode = r.str("code")
                            if (rCode.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(rCode, fontSize = 11.sp, color = KbTextDim)
                            }
                            if (r.str("description").isNotEmpty()) {
                                Spacer(Modifier.height(3.dp))
                                Text(r.str("description"), fontSize = 12.sp, color = KbTextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            val perms = r.optString("permissions").split(',').filter { it.isNotBlank() }
                            if (perms.isNotEmpty()) {
                                Spacer(Modifier.height(5.dp))
                                val labels = perms.map { p -> ROLE_PERM_LABELS[p.trim()] ?: p.trim() }
                                Text(
                                    "${perms.size} 项权限：${labels.take(5).joinToString("、")}${if (labels.size > 5) "…" else ""}",
                                    fontSize = 11.5.sp, color = KbTextDim
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(enabled = !builtin, onClick = { editTarget = r }) {
                                    Text("编辑", fontSize = 12.sp)
                                }
                                if (!builtin) {
                                    TextButton(onClick = { deleteTarget = r }) {
                                        Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (createOpen) {
        RoleEditDialog(
            role = null,
            onDismiss = { createOpen = false },
            onSaved = { createOpen = false; actionMsg = ""; reload++ },
        )
    }
    editTarget?.let { r ->
        RoleEditDialog(
            role = r,
            onDismiss = { editTarget = null },
            onSaved = { editTarget = null; actionMsg = ""; reload++ },
        )
    }
    deleteTarget?.let { r ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除角色") },
            text = { Text("确定删除「${r.optString("name")}」吗？仍有用户使用的角色后端会拒绝。", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    val id = r.optLong("id", 0)
                    deleteTarget = null
                    scope.launch {
                        try {
                            KbApi.adminDeleteRole(id)
                            actionMsg = ""
                            reload++
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            actionMsg = "删除失败：" + (e.message ?: "")
                        }
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }
}

/** 新建/编辑角色：名称、编码（编辑时不可改）、描述、权限多选。内置角色后端拒绝修改，入口已隐藏。 */
@Composable
private fun RoleEditDialog(
    role: JSONObject?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val editing = role != null
    var name by remember { mutableStateOf(role?.optString("name").orEmpty()) }
    var code by remember { mutableStateOf(role?.optString("code").orEmpty()) }
    var desc by remember { mutableStateOf(role?.optString("description").orEmpty()) }
    var perms by remember {
        mutableStateOf(
            role?.optString("permissions").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        )
    }
    val sortOrder = role?.optInt("sortOrder", 0) ?: 0
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (editing) "编辑角色" else "新建角色") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("名称", fontSize = 12.sp) }, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = code, onValueChange = { code = it }, singleLine = true,
                    enabled = !editing,
                    label = { Text(if (editing) "编码（不可修改）" else "编码（英文，如 CONTENT_AUDITOR）", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = desc, onValueChange = { desc = it }, singleLine = true,
                    label = { Text("描述（可选）", fontSize = 12.sp) }, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("权限（只能授予自己拥有的）", fontSize = 11.sp, color = KbTextDim)
                val isAdmin = TokenStore.info.value?.str("role") == "ADMIN"
                ROLE_PERM_GROUPS.forEach { (group, list) ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        group,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    list.forEach { (permCode, label) ->
                        val checked = permCode in perms
                        // 非 ADMIN 只能授予自己拥有的权限；已勾上的保留（否则没法取消），其余灰掉
                        val allowed = isAdmin || TokenStore.hasPerm(permCode) || checked
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = allowed) {
                                perms = if (checked) perms - permCode else perms + permCode
                            }.padding(vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, enabled = allowed, onCheckedChange = {
                                perms = if (it) perms + permCode else perms - permCode
                            })
                            Text(label, fontSize = 12.sp, color = if (allowed) MaterialTheme.colorScheme.onSurface else KbTextDim)
                            if (!allowed) {
                                Text("（自身无此权限）", fontSize = 10.sp, color = KbTextDim,
                                    modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                }
                if (err.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && (editing || code.isNotBlank()) && !busy,
                onClick = {
                    busy = true
                    err = ""
                    scope.launch {
                        try {
                            val body = JSONObject()
                                .put("name", name.trim())
                                .put("description", desc.trim())
                                .put("permissions", perms.joinToString(","))
                                .put("sortOrder", sortOrder)
                            if (code.isNotBlank()) body.put("code", code.trim())
                            if (editing) KbApi.adminUpdateRole(role?.optLong("id", 0) ?: 0L, body)
                            else KbApi.adminCreateRole(body)
                            onSaved()
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            err = "保存失败：" + (e.message ?: "")
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(if (busy) "保存中…" else "保存") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } },
    )
}

// ============ 内容管理（对标 MobileAdminDocs）============

@Composable
fun AdminDocsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var keyword by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("") }
    var delTarget by remember { mutableStateOf<JSONObject?>(null) }
    fun load() {
        state = L2.Loading
        scope.launch {
            try {
                items = KbApi.adminDocs(keyword = keyword).objects()
                state = if (items.isEmpty()) L2.Empty else L2.Ok
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; state = L2.Empty }
        }
    }
    LaunchedEffect(Unit) { load() }
    // 状态筛选在本地做：adminDocs 一次最多回 50 条，客户端过滤足够且切筛选不必再请求
    val shown = if (statusFilter.isEmpty()) items else items.filter { it.optString("status") == statusFilter }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "帖子管理", onBack = onBack)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                placeholder = { Text("搜索标题", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { load() }) { Text("搜索", fontSize = 13.sp) }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "" to "全部", "PUBLISHED" to "已发布", "PENDING_REVIEW" to "待审核",
                "BLOCKED" to "已封禁", "DRAFT" to "草稿"
            ).forEach { (v, label) ->
                KbChip(text = label, selected = statusFilter == v, onClick = { statusFilter = v })
            }
        }
        Spacer(Modifier.height(8.dp))
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> KbEmpty("📄", if (keyword.isBlank()) "暂无内容" else "没有匹配的文章")
            L2.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shown.isEmpty()) {
                    item { KbEmpty("🔍", "该状态下没有文章") }
                }
                items(shown, key = { it.optLong("id", 0) }) { d ->
                    val status = d.optString("status")
                    val blocked = status == "BLOCKED"
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    d.optString("title").ifBlank { "未命名" },
                                    fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                                val sColor = when (status) {
                                    "PUBLISHED" -> KbGreen
                                    "PENDING_REVIEW", "PENDING" -> KbWarn
                                    "BLOCKED" -> KbRed
                                    else -> KbTextDim
                                }
                                Text(
                                    statusCn(status),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = sColor,
                                    modifier = Modifier
                                        .background(sColor.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                listOfNotNull(
                                    d.str("ownerName").takeIf { it.isNotEmpty() },
                                    formatDateTime(d.optString("createdAt")).takeIf { it.isNotEmpty() },
                                    "${d.optInt("views")} 阅"
                                ).joinToString(" · "),
                                fontSize = 11.sp, color = KbTextDim
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    scope.launch {
                                        // 失败就不重载（保持原状态），成功才刷新
                                        if (runCatching { KbApi.adminSetDocBlocked(d.optLong("id", 0), !blocked) }.isSuccess) load()
                                    }
                                }) { Text(if (blocked) "解封" else "封禁", fontSize = 12.sp) }
                                TextButton(onClick = { delTarget = d }) { Text("删除", fontSize = 12.sp, color = KbRed) }
                            }
                        }
                    }
                }
            }
        }
    }
    delTarget?.let { d ->
        AlertDialog(
            onDismissRequest = { delTarget = null },
            title = { Text("删除内容") },
            text = { Text("「${d.optString("title").ifBlank { "未命名" }}」将移入回收站，可在回收站恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        // 只有删除成功才从列表移除；失败保留在原处
                        if (runCatching { KbApi.adminDeleteDoc(d.optLong("id", 0)) }.isSuccess) {
                            items = items.filter { it.optLong("id", 0) != d.optLong("id", 0) }
                        }
                        delTarget = null
                    }
                }) { Text("删除", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { delTarget = null }) { Text("取消") } }
        )
    }
}

private fun statusCn(s: String) = when (s) {
    "PUBLISHED" -> "已发布"
    "PENDING_REVIEW", "PENDING" -> "待审核"
    "DRAFT" -> "草稿"
    "BLOCKED" -> "已封禁"
    "DELETED" -> "已删除"
    else -> s.ifBlank { "—" }
}

// ============ 发现文章（对标 MobileDiscover：文章列表）============

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    onBack: () -> Unit,
    openPost: (Long, String) -> Unit,
    onWrite: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val coverCtx = LocalContext.current
    val showCovers by AppThemeState.showCovers.collectAsState()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var sort by remember { mutableStateOf<String?>(null) }
    var state by remember { mutableStateOf(L2.Loading) }
    var refreshing by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    suspend fun load(userRefresh: Boolean) {
        if (userRefresh) refreshing = true
        else state = L2.Loading
        err = ""
        try {
            items = simpleList(KbApi.articles(page = 0, size = 50, sort = sort))
            state = if (items.isEmpty()) L2.Empty else L2.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            if (items.isEmpty()) state = L2.Empty
        } finally {
            refreshing = false
        }
    }

    LaunchedEffect(sort) { load(userRefresh = false) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(
            title = "发现文章",
            onBack = onBack,
            actions = {
                if (onWrite != null) {
                    TextButton(onClick = onWrite) {
                        Text("+ 写文章", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KbChip("最新发布", selected = sort == null, onClick = { sort = null })
            KbChip("热门阅读", selected = sort == "hot", onClick = { sort = "hot" })
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { load(userRefresh = true) } },
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when (state) {
                L2.Loading -> KbLoading()
                L2.Empty -> if (err.isNotEmpty()) {
                    KbError("文章加载失败：$err", onRetry = { scope.launch { load(userRefresh = false) } })
                } else {
                    KbEmpty("🧭", "暂无文章")
                }
                L2.Ok -> LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items, key = { it.optLong("id", 0) }) { d ->
                        val title = d.optString("title").ifBlank { "未命名" }
                        val author = d.str("ownerName").ifBlank { "成员" }
                        val category = d.str("category")
                        val pinned = d.optBoolean("pinned", false)
                        val hot = d.optBoolean("hot", false)
                        val views = d.optInt("views", 0)
                        val likes = d.optInt("likes", 0)
                        val coverUrl = if (showCovers) extractArticleCoverUrl(d.str("content")) else null
                        var coverFailed by remember(coverUrl) { mutableStateOf(false) }
                        val hasCover = !coverUrl.isNullOrBlank() && !coverFailed
                        KbCard(
                            Modifier.fillMaxWidth().clickable {
                                openPost(d.optLong("id", 0), title)
                            }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (hasCover) {
                                        if (pinned || hot || category.isNotBlank()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                if (pinned) {
                                                    Text(
                                                        "置顶", fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                                        color = KbWarn,
                                                        modifier = Modifier
                                                            .background(KbWarn.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                } else if (hot) {
                                                    Text(
                                                        "热门", fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                                        color = KbRed,
                                                        modifier = Modifier
                                                            .background(KbRed.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                }
                                                if (category.isNotBlank()) {
                                                    Text(
                                                        category, fontSize = 10.sp, fontWeight = FontWeight.Medium,
                                                        color = KbBlue,
                                                        modifier = Modifier
                                                            .background(KbBlue.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            title,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            lineHeight = 20.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            if (pinned) {
                                                Text(
                                                    "置顶", fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                                    color = KbWarn,
                                                    modifier = Modifier
                                                        .background(KbWarn.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            } else if (hot) {
                                                Text(
                                                    "热门", fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                                    color = KbRed,
                                                    modifier = Modifier
                                                        .background(KbRed.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                            if (category.isNotBlank()) {
                                                Text(
                                                    category, fontSize = 10.sp, fontWeight = FontWeight.Medium,
                                                    color = KbBlue,
                                                    modifier = Modifier
                                                        .background(KbBlue.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                            Text(
                                                title,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            "$author · ${formatDateTime(d.optString("updatedAt"))}",
                                            fontSize = 11.5.sp,
                                            color = KbTextDim,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(Icons.Filled.Visibility, null, tint = KbTextDim, modifier = Modifier.size(13.dp))
                                            Text("$views", fontSize = 11.sp, color = KbTextDim)
                                        }
                                        if (likes > 0) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(Icons.Filled.ThumbUp, null, tint = KbTextDim, modifier = Modifier.size(12.dp))
                                                Text("$likes", fontSize = 11.sp, color = KbTextDim)
                                            }
                                        }
                                    }
                                }
                                if (hasCover) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(coverCtx)
                                            .data(coverUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        alignment = BiasAlignment(0f, -0.25f),
                                        onError = { coverFailed = true },
                                        modifier = Modifier
                                            .width(88.dp)
                                            .height(66.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                            .border(
                                                0.6.dp,
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                                RoundedCornerShape(10.dp),
                                            ),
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

// ============ 统计页（对标 MobileStats：概览 + 存储）============

@Composable
fun StatsScreen(onBack: () -> Unit) {
    var ov by remember { mutableStateOf<JSONObject?>(null) }
    var usedBytes by remember { mutableLongStateOf(0L) }
    var quotaBytes by remember { mutableLongStateOf(0L) }
    var state by remember { mutableStateOf(L2.Loading) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        state = L2.Loading
        err = ""
        try {
            coroutineScope {
                val ovJob = async { KbApi.overview() }
                val stJob = async {
                    try { KbApi.storage() }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { null }
                }
                ov = ovJob.await()
                stJob.await()?.let { s ->
                    usedBytes = s.optLong("used", s.optLong("usedBytes", 0))
                    quotaBytes = s.optLong("quota", s.optLong("quotaBytes", 0))
                }
            }
            state = L2.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = L2.Empty
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "我的数据", onBack = onBack)
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> if (err.isNotEmpty()) {
                com.kb.kbplatform.shell.ui.common.KbError("统计加载失败：$err", onRetry = { tick++ })
            } else KbEmpty("📊", "暂无统计数据")
            L2.Ok -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                KbCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${ov?.optLong("totalDocs", 0) ?: 0}", fontSize = 19.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary)
                            Text("文档总数", fontSize = 11.sp, color = KbTextDim)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${ov?.optLong("weekNew", 0) ?: 0}", fontSize = 19.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary)
                            Text("本周新增", fontSize = 11.sp, color = KbTextDim)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${ov?.optLong("members", 0) ?: 0}", fontSize = 19.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary)
                            Text("成员", fontSize = 11.sp, color = KbTextDim)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (quotaBytes > 0) {
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            val pct = (usedBytes * 100 / quotaBytes).toInt().coerceIn(0, 100)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("个人存储", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text(
                                    "$pct%",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (pct > 85) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier.fillMaxWidth().height(8.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(fraction = pct / 100f).height(8.dp)
                                        .background(
                                            if (pct > 85) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(4.dp)
                                        )
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("已用 ${usedBytes / 1048576} MB / 总配额 ${quotaBytes / 1048576} MB",
                                fontSize = 11.5.sp, color = KbTextDim)
                        }
                    }
                }
            }
        }
    }
}
