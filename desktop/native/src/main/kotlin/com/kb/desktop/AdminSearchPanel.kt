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

    Column(Modifier.fillMaxSize()) {
        AdminHeader("检索测试", "用与用户搜索完全相同的链路跑一次查询，验证「搜得到、搜得准」", onRefresh = { if (ran) run() })

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp)) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(KbAccentSoft).padding(12.dp),
            ) {
                Text(
                    "当前 Meilisearch " + (if (result?.meiliEnabled == false) "未启用" else "状态见搜索后的引擎标签") +
                        "，未启用时自动走 MySQL LIKE（标题×5 / 正文×1 / 标签+3 / 分类+2）。",
                    fontSize = 11.sp, color = KbTextSub,
                )
            }
            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = q, onValueChange = { q = it }, singleLine = true,
                    placeholder = { Text("输入关键词，如：服务器初始化", fontSize = 11.sp) }, modifier = Modifier.width(420.dp))
                OutlinedTextField(value = category, onValueChange = { category = it }, singleLine = true,
                    placeholder = { Text("分类（可留空）", fontSize = 11.sp) }, modifier = Modifier.width(180.dp))
                AdminButton(if (loading) "搜索中…" else "搜索", enabled = !loading) { run() }
                TextButton(onClick = { confirmReindex = true }, enabled = !reindexing, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                    Text(if (reindexing) "重建中…" else "重建索引", fontSize = 12.sp)
                }
            }
            if (note.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(note, fontSize = 11.sp, color = KbTextSub)
            }
            if (err != null) {
                Spacer(Modifier.height(6.dp))
                Text(err ?: "", fontSize = 11.5.sp, color = AdminErrRed)
            }

            val r = result
            if (r != null) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KbTag(if (r.engine == "meili") "引擎：Meilisearch" else "引擎：MySQL LIKE",
                        if (r.engine == "meili") KbTone.Success else KbTone.Neutral)
                    KbTag("命中 ${r.total} 条")
                    KbTag("耗时 ${r.tookMs}ms")
                    if (!r.meiliEnabled) Text("Meilisearch 未启用（kb.search.meili.host 为空）", fontSize = 10.5.sp, color = KbTextSub)
                }

                if (ran && r.total == 0L) {
                    Spacer(Modifier.height(16.dp))
                    AdminHint("没有命中 —— 换个关键词，或检查文章是否已发布")
                }

                r.hits.forEachIndexed { i, h ->
                    Spacer(Modifier.height(10.dp))
                    val shape = RoundedCornerShape(8.dp)
                    Column(
                        Modifier.fillMaxWidth().clip(shape).background(Color.White).border(1.dp, KbBorder, shape).padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("#${i + 1}", fontSize = 11.sp, color = KbTextSub)
                            Text(h.score?.let { String.format("%.2f", it) } ?: "-", fontSize = 11.sp, color = KbAccent, fontWeight = FontWeight.Medium)
                            Text(h.title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            if (h.category.isNotBlank()) KbTag(h.category)
                        }
                        if (h.snippet.isNotBlank()) {
                            Spacer(Modifier.height(5.dp))
                            // 用发起检索时的关键词高亮：跟着输入框走会把旧结果里无关的词也标黄
                            HighlightedSnippet(h.snippet, lastQuery)
                        }
                        Spacer(Modifier.height(5.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(h.ownerName.ifBlank { "佚名" }, fontSize = 10.5.sp, color = KbTextSub)
                            Text("更新于 ${fmtTime(h.updatedAt)}", fontSize = 10.5.sp, color = KbTextSub)
                            TextButton(onClick = { onOpenDoc(h.id) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                                Text("打开文档 ↗", fontSize = 10.5.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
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