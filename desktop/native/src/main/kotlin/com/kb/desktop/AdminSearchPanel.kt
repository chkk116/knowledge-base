package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * 检索测试（内容与运营，2026-12-02）。
 *
 * `GET /api/admin/search/test?q=&category=` → {engine, meiliEnabled, tookMs, total, hits:[…]}，
 * 用与用户搜索完全相同的链路跑一次查询，纯只读。权限 ADMIN 或 ADMIN_VIEW。
 * 另 `POST /api/admin/search/reindex` 重建 Meili 索引（Meili 未启用 → 400）。
 */
@Composable
internal fun SearchTestTab(session: Session, onOpenDoc: (Long) -> Unit = {}) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var q by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var ran by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ApiClient.SearchProbe?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var reindexing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    // 高亮与「刚刚那一次检索」绑定，不跟输入框实时变化
    var lastQuery by remember { mutableStateOf("") }
    // 重建索引是重活（全量拉文档整包推 Meili），点错一次就给生产加压，先确认
    var confirmReindex by remember { mutableStateOf(false) }

    fun run() {
        if (q.trim().isEmpty()) { err = "输入要测试的关键词"; return }
        if (loading) return
        loading = true; err = null; note = ""
        scope.launch {
            try {
                val kw = q.trim()
                result = api.adminSearchTest(session.token, kw, category.trim())
                lastQuery = kw
                ran = true
            } catch (e: Exception) {
                e.rethrowCancel()
                err = "检索测试失败：" + (e.message ?: "网络异常")
            } finally { loading = false }
        }
    }

    fun reindex() {
        if (reindexing) return
        reindexing = true; note = ""
        scope.launch {
            try {
                api.adminSearchReindex(session.token)
                note = "已提交重建索引任务（异步执行）"
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "重建索引失败：" + (e.message ?: "")
            } finally { reindexing = false }
        }
    }

    fun fmtTime(t: String): String =
        if (t.length >= 16) t.substring(5, 10) + " " + t.substring(11, 16) else t.ifBlank { "-" }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            title = "检索测试",
            subtitle = "用与用户搜索完全相同的链路跑一次查询，验证「搜得到、搜得准」",
            onRefresh = { if (ran) run() },
            actions = {
                AdminButton(if (reindexing) "重建中…" else "重建索引", enabled = !reindexing) {
                    confirmReindex = true
                }
            },
        )

        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().widthIn(max = 940.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(KbPrimary.copy(alpha = 0.06f))
                        .border(1.dp, KbPrimary.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        "当前 Meilisearch " + (if (result?.meiliEnabled == false) "未启用" else "状态见搜索后的引擎标签") +
                            "，未启用时自动走 MySQL LIKE（标题×5 / 正文×1 / 标签+3 / 分类+2）。",
                        fontSize = 11.5.sp, color = KbTextSub,
                    )
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = q,
                        onValueChange = { q = it },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        placeholder = { Text("输入关键词，如：服务器初始化", fontSize = 11.5.sp) },
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        placeholder = { Text("分类（可留空）", fontSize = 11.5.sp) },
                        modifier = Modifier.width(180.dp),
                    )
                    AdminButton(if (loading) "搜索中…" else "执行检索", primary = true, enabled = !loading) { run() }
                }

                if (note.isNotEmpty()) {
                    val ok = note.startsWith("已")
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                            .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(note, fontSize = 12.sp, color = if (ok) Color(0xFF15803D) else AdminErrRed)
                    }
                }
                if (err != null) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFEF2F2))
                            .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(err ?: "", fontSize = 12.sp, color = AdminErrRed)
                    }
                }

                val r = result
                if (r != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KbTag(
                            if (r.engine == "meili") "引擎：Meilisearch" else "引擎：MySQL LIKE",
                            if (r.engine == "meili") KbTone.Success else KbTone.Neutral,
                        )
                        KbTag("命中 ${r.total} 条", KbTone.Primary)
                        KbTag("耗时 ${r.tookMs}ms")
                        if (!r.meiliEnabled) Text("Meilisearch 未启用（kb.search.meili.host 为空）", fontSize = 11.sp, color = KbTextSub)
                    }

                    if (ran && r.total == 0L) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("没有命中 —— 换个关键词，或检查文章是否已发布", fontSize = 12.sp, color = KbTextSub)
                        }
                    }

                    r.hits.forEachIndexed { i, h ->
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(Color.White)
                                .border(1.dp, KbBorder, shape)
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AdminChip("#${i + 1}", Color(0xFFF1F5F9), KbTextSub)
                                h.score?.let {
                                    AdminChip(String.format(java.util.Locale.ROOT, "%.2f", it), KbPrimary.copy(alpha = 0.09f), KbPrimary)
                                }
                                Text(h.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain, modifier = Modifier.weight(1f))
                                if (h.category.isNotBlank()) KbTag(h.category)
                            }
                            if (h.snippet.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                // 用发起检索时的关键词高亮：跟着输入框走会把旧结果里无关的词也标黄
                                HighlightedSnippet(h.snippet, lastQuery)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(h.ownerName.ifBlank { "佚名" }, fontSize = 11.sp, color = KbTextSub)
                                Text("更新于 ${fmtTime(h.updatedAt)}", fontSize = 11.sp, color = KbTextSub)
                                Spacer(Modifier.weight(1f))
                                AdminButton("打开文档 ↗") { onOpenDoc(h.id) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (confirmReindex) {
        KbDialog(
            onDismissRequest = { confirmReindex = false },
            title = { Text("重建搜索索引", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("会全量拉取所有文档并整包推送到 Meilisearch，期间检索结果可能短暂不全。\n文档量大时耗时较长，建议在空闲时段执行。", fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = { confirmReindex = false; reindex() }) {
                    Text("开始重建", fontSize = 12.sp, color = AdminErrRed)
                }
            },
            dismissButton = { TextButton(onClick = { confirmReindex = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }
}

@Composable
private fun HighlightedSnippet(text: String, kw: String) {
    val annotated = buildAnnotatedString {
        if (kw.isEmpty()) { append(text); return@buildAnnotatedString }
        val lower = text.lowercase()
        val k = kw.lowercase()
        var i = 0
        while (i < text.length) {
            val idx = lower.indexOf(k, i)
            if (idx < 0) { append(text.substring(i)); break }
            if (idx > i) append(text.substring(i, idx))
            withStyle(SpanStyle(background = KbAccentSoft, color = KbAccent)) {
                append(text.substring(idx, idx + k.length))
            }
            i = idx + k.length
        }
    }
    Text(annotated, fontSize = 12.sp, color = KbTextSub)
}