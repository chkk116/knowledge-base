/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.search

import android.content.Context
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val HIST_KEY = "kb_search_hist"
private const val HIST_MAX = 10

private enum class SearchKind { SHARE_DOC, ARTICLE }
private enum class SearchTab(val label: String) {
    ALL("全部"),
    SHARE_DOC("共享文档"),
    ARTICLE("公开文章"),
}

private data class SearchHit(
    val kind: SearchKind,
    val id: Long,
    val shareId: Long = 0L,
    val sourceLabel: String,
    val title: String,
    val snippet: String,
    val updatedAt: String,
    val titleMatched: Boolean,
)

/**
 * 原生全局搜索页：
 * - 并行检索「公开文章 (/api/search)」与「我加入的共享空间文档」
 * - 极简搜索条 + 分类筛选胶囊（全部 / 共享文档 / 公开文章）+ 本地历史记录
 * - 点击公开文章直达原生帖子页，点击共享文档直达原生文档阅读页
 */
@Composable
fun SearchScreen(
    onBack: () -> Unit = {},
    openRoute: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current

    var keyword by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var searchedKeyword by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var partialTip by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var tab by remember { mutableStateOf(SearchTab.ALL) }
    var history by remember { mutableStateOf(listOf<String>()) }

    LaunchedEffect(Unit) {
        history = ctx.getSharedPreferences(HIST_KEY, Context.MODE_PRIVATE)
            .getString("list", null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
    }

    fun rememberKeyword(k: String) {
        history = (listOf(k) + history.filter { it != k }).take(HIST_MAX)
        ctx.getSharedPreferences(HIST_KEY, Context.MODE_PRIVATE)
            .edit().putString("list", history.joinToString("\n")).apply()
    }

    fun clearHistory() {
        history = emptyList()
        ctx.getSharedPreferences(HIST_KEY, Context.MODE_PRIVATE)
            .edit().remove("list").apply()
    }

    fun doSearch() {
        val q = keyword.trim()
        if (q.isEmpty() || searching) return
        focusManager.clearFocus()
        searching = true
        searched = true
        searchedKeyword = q
        error = ""
        partialTip = ""
        rememberKeyword(q)
        scope.launch {
            try {
                val merged = coroutineScope {
                    // 1) 公开文章全文检索（服务端 /api/search）
                    val articlesJob = async {
                        try {
                            KbApi.searchArticles(q, size = 30).objects()
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            null
                        }
                    }
                    // 2) 共享文档走服务端跨空间聚合接口：一次请求拿全量可读文档（批量 SQL + 正文截断 2 万字），
                    // 替代原来「先列空间再逐空间并发拉文档」的 N+1 HTTP 请求
                    val sharesJob = async {
                        try {
                            KbApi.searchAllShareDocs().objects().map { d ->
                                val sid = d.optLong("shareId", 0L)
                                val spaceName = d.optString("spaceName").ifBlank { "共享空间" }
                                Triple(sid, spaceName, d)
                            }
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            null
                        }
                    }

                    val rawArticles = articlesJob.await()
                    val rawShareDocs = sharesJob.await()
                    if (rawArticles == null && rawShareDocs == null) {
                        throw IllegalStateException("文章与共享文档服务均暂时不可用，请稍后重试")
                    }
                    partialTip = if (rawArticles == null || rawShareDocs == null) "部分来源暂时不可用，当前结果可能不完整" else ""

                    withContext(Dispatchers.Default) {
                        val hits = ArrayList<SearchHit>()
                        rawArticles.orEmpty().forEach { a ->
                            val id = a.optLong("id", 0L)
                            if (id > 0L) {
                                val title = a.optString("title").ifBlank { "未命名文章" }
                                val snippetText = a.optString("snippet")
                                // /api/search 的 snippet 已是服务端纯文本摘要，不能再过 Html.fromHtml（会把 List<String> 当标签吃掉）
                                val cleanSnippet = (if (snippetText.isNotBlank()) snippetText else plainSafe(a.optString("content")))
                                    .replace(Regex("\\s+"), " ").trim()
                                val cat = a.optString("category").ifBlank { "公开文章" }
                                hits.add(
                                    SearchHit(
                                        kind = SearchKind.ARTICLE,
                                        id = id,
                                        sourceLabel = cat,
                                        title = title,
                                        snippet = cleanSnippet.take(120),
                                        updatedAt = a.optString("updatedAt").ifBlank { a.optString("createdAt") },
                                        titleMatched = title.contains(q, ignoreCase = true),
                                    )
                                )
                            }
                        }

                        rawShareDocs.orEmpty().forEach { (shareId, spaceName, d) ->
                            val title = d.optString("title")
                            val content = plainSafe(d.optString("content"))
                            val idx = indexOfHit(title, content, q)
                            if (idx >= 0) {
                                val docId = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0L)
                                if (docId > 0L) {
                                    hits.add(
                                        SearchHit(
                                            kind = SearchKind.SHARE_DOC,
                                            id = docId,
                                            shareId = shareId,
                                            sourceLabel = spaceName,
                                            title = title.ifBlank { "未命名文档" },
                                            snippet = snippet(content, idx, q),
                                            updatedAt = d.optString("updatedAt"),
                                            titleMatched = title.contains(q, ignoreCase = true),
                                        )
                                    )
                                }
                            }
                        }

                        hits.sortedWith(
                            compareByDescending<SearchHit> { it.titleMatched }
                                .thenByDescending { it.updatedAt }
                        )
                    }
                }
                results = merged
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "搜索失败"
            } finally {
                searching = false
            }
        }
    }

    val shareCount = remember(results) { results.count { it.kind == SearchKind.SHARE_DOC } }
    val articleCount = remember(results) { results.count { it.kind == SearchKind.ARTICLE } }
    val shown = remember(results, tab) {
        when (tab) {
            SearchTab.ALL -> results
            SearchTab.SHARE_DOC -> results.filter { it.kind == SearchKind.SHARE_DOC }
            SearchTab.ARTICLE -> results.filter { it.kind == SearchKind.ARTICLE }
        }
    }

    val cs = MaterialTheme.colorScheme
    val primarySoft = cs.primary.copy(alpha = 0.11f)

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
    ) {
        TopBar(title = "搜索", onBack = onBack)

        // 极简搜索条（与首页 / 文档页视觉一致，自动适配深浅色主题）
        Row(
            Modifier
                .fillMaxWidth()
                .background(cs.surface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp),
                shape = RoundedCornerShape(12.dp),
                color = cs.surfaceVariant,
                border = BorderStroke(0.8.dp, cs.outline),
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = null,
                        tint = KbTextDim,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (keyword.isEmpty()) {
                            Text(
                                "搜索公开文章或共享文档…",
                                fontSize = 14.sp,
                                color = KbTextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = keyword,
                            onValueChange = { keyword = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 14.sp, color = cs.onSurface),
                            cursorBrush = SolidColor(cs.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (keyword.isNotEmpty()) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "清空",
                            tint = KbTextDim,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable {
                                    keyword = ""
                                    searched = false
                                    searchedKeyword = ""
                                    error = ""
                                    partialTip = ""
                                    results = emptyList()
                                    tab = SearchTab.ALL
                                },
                        )
                    }
                }
            }
            Text(
                "搜索",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (keyword.isNotBlank() && !searching) cs.primary else KbTextDim,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = keyword.isNotBlank() && !searching) { doSearch() }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = cs.outline)

        when {
            searching -> CenterHint("正在联合检索文章与文档…", loading = true)
            error.isNotEmpty() -> KbError("搜索失败：$error", onRetry = { doSearch() })
            !searched -> {
                if (history.isNotEmpty()) {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        item {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "最近搜索",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.onSurfaceVariant,
                                )
                                TextButton(onClick = { clearHistory() }) {
                                    Text("清空", fontSize = 12.sp, color = KbTextDim)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        itemsIndexed(history, key = { idx, h -> "$idx-$h" }) { idx, h ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { keyword = h; doSearch() }
                                    .padding(horizontal = 4.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.History,
                                    contentDescription = null,
                                    tint = KbTextDim,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    h,
                                    fontSize = 14.sp,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (idx < history.lastIndex) {
                                HorizontalDivider(thickness = 0.5.dp, color = cs.outline.copy(alpha = 0.6f))
                            }
                        }
                    }
                } else {
                    CenterHint("输入关键词，同时搜索公开文章与空间文档")
                }
            }
            results.isEmpty() -> CenterHint("没有找到与「${searchedKeyword}」相关的内容")
            else -> {
                if (partialTip.isNotEmpty()) {
                    Text(
                        partialTip,
                        fontSize = 11.5.sp,
                        color = KbTextDim,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                    )
                }
                // 分类筛选胶囊
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SearchFilterChip("${SearchTab.ALL.label} ${results.size}", tab == SearchTab.ALL) { tab = SearchTab.ALL }
                    SearchFilterChip("${SearchTab.SHARE_DOC.label} $shareCount", tab == SearchTab.SHARE_DOC) { tab = SearchTab.SHARE_DOC }
                    SearchFilterChip("${SearchTab.ARTICLE.label} $articleCount", tab == SearchTab.ARTICLE) { tab = SearchTab.ARTICLE }
                }

                if (shown.isEmpty()) {
                    CenterHint("该分类下暂无匹配结果")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(shown, key = { idx, r -> "$idx-${r.kind}-${r.shareId}-${r.id}" }) { _, r ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = cs.surface,
                                border = BorderStroke(0.8.dp, cs.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        val encTitle = android.net.Uri.encode(r.title)
                                        when (r.kind) {
                                            SearchKind.SHARE_DOC -> openRoute("reader/${r.shareId}/${r.id}?title=$encTitle")
                                            SearchKind.ARTICLE -> openRoute("post/${r.id}?title=$encTitle")
                                        }
                                    },
                            ) {
                                Row(
                                    Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        Modifier
                                            .padding(top = 2.dp)
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (r.kind == SearchKind.SHARE_DOC) primarySoft else cs.surfaceVariant),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            if (r.kind == SearchKind.SHARE_DOC) Icons.Outlined.Description else Icons.Outlined.Article,
                                            contentDescription = null,
                                            tint = if (r.kind == SearchKind.SHARE_DOC) cs.primary else cs.onSurfaceVariant,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            r.title,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (r.snippet.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                r.snippet,
                                                fontSize = 13.sp,
                                                lineHeight = 18.sp,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                if (r.kind == SearchKind.SHARE_DOC) "空间 · ${r.sourceLabel}" else r.sourceLabel,
                                                fontSize = 11.sp,
                                                color = if (r.kind == SearchKind.SHARE_DOC) cs.primary else cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (r.kind == SearchKind.SHARE_DOC) primarySoft else cs.surfaceVariant)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                            if (r.updatedAt.isNotBlank()) {
                                                Text(
                                                    formatDateTime(r.updatedAt),
                                                    fontSize = 11.sp,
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
    }
}

@Composable
private fun SearchFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) cs.primary.copy(alpha = 0.11f) else cs.surface,
        border = BorderStroke(0.8.dp, if (selected) cs.primary.copy(alpha = 0.35f) else cs.outline),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) cs.primary else cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** 命中位置：标题命中恒排第一优先（返回 -1 表示不命中） */
private fun indexOfHit(title: String, content: String, q: String): Int {
    val t = title.indexOf(q, ignoreCase = true)
    if (t >= 0) return 0
    return content.indexOf(q, ignoreCase = true)
}

private fun snippet(content: String, idx: Int, q: String): String {
    if (content.isEmpty()) return ""
    val start = (idx - 20).coerceAtLeast(0)
    val end = (idx + q.length + 60).coerceAtMost(content.length)
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < content.length) "…" else ""
    return prefix + content.substring(start, end).replace('\n', ' ') + suffix
}

private fun plainSafe(html: String): String {
    if (html.isBlank()) return ""
    return runCatching {
        android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
    }.getOrElse {
        html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
    }
}
