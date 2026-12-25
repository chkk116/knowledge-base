/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.misc

import com.kb.kbplatform.shell.str
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.Bookmarks
import com.kb.kbplatform.shell.data.HistoryStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.LocalOcr
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 批量列表页集合（Wave A，逐一对标对应 MobileXxx.vue 的数据与操作）：
 * 待整理箱 / 本地收藏 / 我的考试 / 积分明细 / 排行榜 / 文档订阅 / 回收站 / 我的摘录 / 浏览历史。
 */

private enum class Load { Loading, Ok, Empty, Error }

// ============ 待整理箱（对标 MobileInbox）============

@Composable
fun InboxScreen(onBack: () -> Unit, openWeb: (String, String) -> Unit, openRoute: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(Load.Loading) }
    var archiveTarget by remember { mutableStateOf<JSONObject?>(null) }
    var spaces by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var msg by remember { mutableStateOf("") }

    fun load() {
        state = Load.Loading
        scope.launch {
            try {
                items = KbApi.inboxList().objects()
                state = if (items.isEmpty()) Load.Empty else Load.Ok
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                state = Load.Error
                msg = e.message ?: "加载失败"
            }
        }
    }
    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "待整理箱", onBack = onBack)
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = KbRed, modifier = Modifier.padding(horizontal = 16.dp))
        when (state) {
            Load.Loading -> KbLoading()
            Load.Empty -> KbEmpty("📥", "暂无待整理\n拍照/速记/分享的内容会先收进这里")
            Load.Error -> com.kb.kbplatform.shell.ui.common.KbError("待整理箱加载失败：$msg", onRetry = { load() })
            Load.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.optLong("id", it.hashCode().toLong()) }) { d ->
                    val id = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)
                    val shareId = d.optLong("shareId", 0)
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(d.optString("title").ifBlank { "未命名" }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                formatDateTime(d.optString("createdAt")),
                                fontSize = 11.sp, color = KbTextDim
                            )
                            Row(Modifier.padding(top = 8.dp)) {
                                TextButton(onClick = {
                                    scope.launch {
                                        // 空间列表取不到就别弹归档框（否则确认时会用空列表下标，提示成功但什么都没发生）
                                        val loaded = runCatching { KbApi.myShares().objects() }.getOrNull()
                                        if (loaded.isNullOrEmpty()) {
                                            msg = "没有可归档的空间"
                                        } else {
                                            spaces = loaded
                                            archiveTarget = d
                                        }
                                    }
                                }) { Text("归档到空间", fontSize = 12.sp) }
                                TextButton(onClick = {
                                    scope.launch {
                                        if (runCatching { KbApi.deleteShareDoc(shareId, id) }.isSuccess) {
                                            items = items.filter { (if (it.has("docId")) it.optLong("docId") else it.optLong("id", 0)) != id }
                                        } else {
                                            msg = "删除失败，请重试"
                                        }
                                    }
                                }) { Text("删除", fontSize = 12.sp, color = KbRed) }
                                TextButton(onClick = { openRoute("reader/$shareId/$id?title=" + android.net.Uri.encode(d.optString("title"))) }) {
                                    Text("查看", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    archiveTarget?.let { d ->
        val id = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)
        var target by remember { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { archiveTarget = null },
            title = { Text("归档到空间") },
            text = {
                Column {
                    spaces.forEachIndexed { i, s ->
                        Text(
                            s.optString("name").ifBlank { "未命名空间" },
                            fontSize = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { target = i }
                                .padding(vertical = 10.dp),
                            color = if (target == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val space = spaces.getOrNull(target)
                        if (space == null) {
                            msg = "归档失败：空间列表已失效，请重试"
                            archiveTarget = null
                            return@launch
                        }
                        val ok = runCatching { KbApi.inboxArchive(id, space.optLong("id", 0), d.optString("title")) }.isSuccess
                        archiveTarget = null
                        if (ok) { msg = "已归档"; load() } else { msg = "归档失败，请重试" }
                    }
                }) { Text("归档") }
            },
            dismissButton = { TextButton(onClick = { archiveTarget = null }) { Text("取消") } }
        )
    }
}

// ============ 本地收藏（对标 MobileFavorites：本地书签）============

@Composable
fun FavoritesScreen(onBack: () -> Unit, openWeb: (String, String) -> Unit, openRoute: (String) -> Unit = {}) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    // 两类收藏语义不同，分区展示：云端文章收藏（跨设备同步）/ 本机文档书签（离线快捷）
    var bookmarks by remember { mutableStateOf(Bookmarks.list(ctx)) }
    var articles by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var refresh by remember { mutableStateOf(0) }
    // 收藏多了很难找：按标题过滤（两区共用同一个关键词）
    var kw by remember { mutableStateOf("") }
    LaunchedEffect(refresh) {
        bookmarks = Bookmarks.list(ctx)
        articles = runCatching { KbApi.myFavoriteDocs().objects() }.getOrDefault(emptyList())
    }
    val shownArticles = if (kw.isBlank()) articles else articles.filter { it.optString("title").contains(kw, true) }
    val shownBookmarks = if (kw.isBlank()) bookmarks else bookmarks.filter { it.title.contains(kw, true) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "我的收藏", onBack = onBack)
        OutlinedTextField(
            value = kw,
            onValueChange = { kw = it },
            placeholder = { Text("按标题筛选", fontSize = 13.sp) },
            trailingIcon = { ClearFilterIcon(kw) { kw = "" } },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        )
        if (bookmarks.isEmpty() && articles.isEmpty()) {
            KbEmpty("⭐", "还没有收藏\n在文章页点 ☆ 收藏，或在文档阅读页点 ☆")
        } else if (shownArticles.isEmpty() && shownBookmarks.isEmpty()) {
            KbEmpty("🔍", "没有匹配的收藏")
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shownArticles.isNotEmpty()) {
                    item {
                        Text("文章收藏（云端 · 多端同步）", fontSize = 12.sp, color = KbTextDim)
                    }
                    itemsIndexed(shownArticles, key = { i, it -> "doc:" + it.optLong("id", -1L) + ":" + i }) { i, d ->
                        val title = d.optString("title").ifBlank { "未命名" }
                        KbCard(Modifier.fillMaxWidth().clickable {
                            openRoute("post/${d.optLong("id", 0)}?title=" + android.net.Uri.encode(title))
                        }) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("📄", fontSize = 16.sp)
                                Spacer(Modifier.size(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(title, fontSize = 14.sp)
                                    val t = formatDateTime(d.optString("updatedAt"))
                                    if (t.isNotBlank()) Text("更新于 $t", fontSize = 11.sp, color = KbTextDim)
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        // 失败就不刷新，避免列表与服务端不一致；成功才重新拉取
                                        if (runCatching { KbApi.toggleFavorite(d.optLong("id", 0)) }.isSuccess) refresh++
                                        refresh++
                                    }
                                }) { Text("取消收藏", fontSize = 12.sp, color = KbRed) }
                            }
                        }
                    }
                }
                if (shownBookmarks.isNotEmpty()) {
                    item {
                        Text("文档书签（本机）", fontSize = 12.sp, color = KbTextDim)
                    }
                    items(shownBookmarks, key = { "bm:${it.shareId}:${it.docId}" }) { b ->
                        KbCard(Modifier.fillMaxWidth().clickable {
                            openRoute("reader/${b.shareId}/${b.docId}?title=" + android.net.Uri.encode(b.title))
                        }) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("⭐", fontSize = 16.sp)
                                Spacer(Modifier.size(10.dp))
                                Text(b.title.ifBlank { "未命名文档" }, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    Bookmarks.toggle(ctx, b.shareId, b.docId, b.title)
                                    refresh++
                                }) { Text("取消收藏", fontSize = 12.sp, color = KbRed) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============ 我的考试（对标 MobileExamMine）============

@Composable
fun ExamMineScreen(onBack: () -> Unit) {
    var records by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(Load.Loading) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        state = Load.Loading
        try {
            records = KbApi.myExams().objects()
            state = if (records.isEmpty()) Load.Empty else Load.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = Load.Error
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "我的考试", onBack = onBack)
        when (state) {
            Load.Loading -> KbLoading()
            Load.Empty -> KbEmpty("🏆", "还没有考试记录")
            Load.Error -> com.kb.kbplatform.shell.ui.common.KbError("考试记录加载失败：$err", onRetry = { tick++ })
            Load.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(records, key = { i, it -> it.optLong("id", -1L).let { id -> if (id <= 0) "exam-$i" else id } }) { i, r ->
                    val passed = r.optBoolean("passed", false)
                    KbCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.optString("paperTitle").ifBlank { "考试" }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    "${r.optInt("questionCount", 0)} 题 · " + formatDateTime(
                                        r.optString("submittedAt").ifBlank { r.optString("startedAt") }
                                    ),
                                    fontSize = 11.sp, color = KbTextDim
                                )
                            }
                            Text(
                                "${r.optInt("score", 0)}分",
                                fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                color = if (passed) KbGreen else KbRed
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============ 积分明细（对标 MobilePoints）============

@Composable
fun PointsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    // 汇总口径（后端 log/paged 的 earned / spent）：明细余额之和≠账号 points 时，用户能看懂差异
    var earned by remember { mutableIntStateOf(0) }
    var spent by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(Load.Loading) }
    var err by remember { mutableStateOf("") }

    fun load(p: Int) {
        state = Load.Loading
        scope.launch {
            try {
                val r = KbApi.pointsLog(p)
                items = r.optJSONArray("content")?.objects() ?: emptyList()
                total = r.optInt("total", items.size)
                earned = r.optInt("earned", 0)
                spent = r.optInt("spent", 0)
                page = p
                state = if (items.isEmpty()) Load.Empty else Load.Ok
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                err = e.message ?: "加载失败"
                state = Load.Error
            }
        }
    }
    LaunchedEffect(Unit) { load(0) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "积分明细", onBack = onBack)
        when (state) {
            Load.Loading -> KbLoading()
            Load.Empty -> KbEmpty("📈", "暂无积分记录")
            Load.Error -> com.kb.kbplatform.shell.ui.common.KbError("积分明细加载失败：$err", onRetry = { load(page) })
            Load.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("累计获得 $earned", fontSize = 12.sp, color = KbGreen, modifier = Modifier.weight(1f))
                        Text("已用 $spent", fontSize = 12.sp, color = KbTextDim)
                    }
                }
                items(items, key = { it.optLong("id", it.hashCode().toLong()) }) { l ->
                    val pts = l.optInt("delta", l.optInt("points", 0))
                    KbCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(l.optString("reason").ifBlank { l.optString("type") }, fontSize = 14.sp)
                                Text(formatDateTime(l.optString("createdAt")), fontSize = 11.sp, color = KbTextDim)
                            }
                            Text(
                                (if (pts >= 0) "+" else "") + "$pts",
                                fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                color = if (pts >= 0) KbGreen else KbRed
                            )
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        if (page > 0) TextButton(onClick = { load(page - 1) }) { Text("上一页") }
                        Text("共 $total 条", fontSize = 12.sp, color = KbTextDim, modifier = Modifier.padding(vertical = 12.dp))
                        if ((page + 1) * 20 < total) TextButton(onClick = { load(page + 1) }) { Text("下一页") }
                    }
                }
            }
        }
    }
}

// ============ 排行榜（对标 MobileRanking）============

@Composable
fun RankingScreen(onBack: () -> Unit) {
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var me by remember { mutableStateOf<JSONObject?>(null) }
    var totalPeople by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(Load.Loading) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(tick) {
        state = Load.Loading
        try {
            // 后端返回 {top:[…], total:人数, me:{rank,username,points}}，不是数组
            val r = KbApi.ranking()
            items = r.optJSONArray("top")?.objects() ?: emptyList()
            totalPeople = r.optInt("total", items.size)
            me = r.optJSONObject("me")
            state = if (items.isEmpty()) Load.Empty else Load.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = Load.Error
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "积分排行榜", onBack = onBack)
        when (state) {
            Load.Loading -> KbLoading()
            Load.Empty -> KbEmpty("🏅", "暂无排行数据")
            Load.Error -> com.kb.kbplatform.shell.ui.common.KbError("排行榜加载失败：$err", onRetry = { tick++ })
            Load.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("共 $totalPeople 人参与", fontSize = 12.sp, color = KbTextDim, modifier = Modifier.weight(1f))
                        me?.let { m ->
                            val rk = m.optInt("rank", 0)
                            Text(
                                if (rk > 0) "我：第 $rk 名 · ${m.optInt("points", 0)} 分" else "我：暂未上榜",
                                fontSize = 12.sp, color = KbBlue
                            )
                        }
                    }
                    // 口径说明（测试报告 N6）：排行榜用账号累计积分，与「积分明细」的余额是两套数
                    Text(
                        "积分口径：账号累计获得（明细流水见「我的 → 积分明细」）",
                        fontSize = 10.5.sp, color = KbTextDim,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                // itemsIndexed 取代 items.indexOf(r)：后者是 O(n²)，榜单一长就卡
                itemsIndexed(items, key = { i, it -> it.optString("username", "u$i") + "#" + i }) { i, r ->
                    KbCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                listOf("🥇", "🥈", "🥉").getOrNull(i) ?: "${r.optInt("rank", i + 1)}",
                                fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(end = 12.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(r.optString("displayName").ifBlank { r.optString("username") }, fontSize = 14.sp)
                                Text(r.optString("username"), fontSize = 11.sp, color = KbTextDim)
                            }
                            Text("${r.optInt("points", 0)} 分", fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

// ============ 文档订阅（对标 MobileSubscriptions）============

@Composable
fun SubscriptionsScreen(onBack: () -> Unit, openPost: (Long, String) -> Unit = { _, _ -> }) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(Load.Loading) }
    var err by remember { mutableStateOf("") }

    fun load() {
        state = Load.Loading
        scope.launch {
            try {
                items = KbApi.subscriptions().objects()
                state = if (items.isEmpty()) Load.Empty else Load.Ok
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                err = e.message ?: "加载失败"
                state = Load.Error
            }
        }
    }
    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "我的订阅", onBack = onBack)
        when (state) {
            Load.Loading -> KbLoading()
            Load.Empty -> KbEmpty("🔔", "还没有订阅的文档\n订阅后文档更新会通知你")
            Load.Error -> com.kb.kbplatform.shell.ui.common.KbError("订阅列表加载失败：$err", onRetry = { load() })
            Load.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 后端字段：{docId,title,category,deleted,subscribedAt}（没有 id，key 用 docId）
                items(items, key = { it.optLong("docId", it.hashCode().toLong()) }) { s ->
                    val docId = s.optLong("docId", 0)
                    val deleted = s.optBoolean("deleted", false)
                    val title = s.optString("title").ifBlank { "已删除文档" }
                    KbCard(
                        Modifier.fillMaxWidth().clickable(enabled = !deleted) { openPost(docId, title) }
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    title,
                                    fontSize = 14.sp,
                                    color = if (deleted) KbTextDim else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "订阅于 " + formatDateTime(s.optString("subscribedAt")),
                                    fontSize = 11.sp, color = KbTextDim
                                )
                            }
                            if (!deleted) {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { KbApi.unsubscribe(docId) }
                                        load()
                                    }
                                }) { Text("退订", fontSize = 12.sp, color = KbRed) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============ 回收站（对标 MobileRecycle）============

@Composable
fun RecycleScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(Load.Loading) }
    var purgeTarget by remember { mutableStateOf<JSONObject?>(null) }
    var msg by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    // 回收站条目多时按标题过滤（删除后想恢复某篇，靠翻列表很难找）
    var kw by remember { mutableStateOf("") }

    fun load() {
        state = Load.Loading
        scope.launch {
            try {
                items = KbApi.recycleList().objects()
                state = if (items.isEmpty()) Load.Empty else Load.Ok
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                err = e.message ?: "加载失败"
                state = Load.Error
            }
        }
    }
    LaunchedEffect(Unit) { load() }
    val shown = if (kw.isBlank()) items else items.filter { it.optString("title").contains(kw, true) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "回收站", onBack = onBack)
        OutlinedTextField(
            value = kw,
            onValueChange = { kw = it },
            placeholder = { Text("按标题筛选", fontSize = 13.sp) },
            trailingIcon = { ClearFilterIcon(kw) { kw = "" } },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        )
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = KbGreen, modifier = Modifier.padding(horizontal = 16.dp))
        when (state) {
            Load.Loading -> KbLoading()
            Load.Empty -> KbEmpty("🗑️", "回收站是空的")
            Load.Error -> com.kb.kbplatform.shell.ui.common.KbError("回收站加载失败：$err", onRetry = { load() })
            Load.Ok -> if (shown.isEmpty()) {
                KbEmpty("🔍", if (kw.isBlank()) "回收站是空的" else "没有匹配的回收站文档")
            } else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.optLong("id", 0) }) { d ->
                    val id = d.optLong("id", 0)
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(d.optString("title").ifBlank { "未命名" }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(formatDateTime(d.optString("updatedAt")), fontSize = 11.sp, color = KbTextDim)
                            Row {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { KbApi.recycleRestore(id) }
                                        items = items.filter { it.optLong("id", 0) != id }
                                        msg = "已恢复"
                                    }
                                }) { Text("恢复", fontSize = 12.sp) }
                                TextButton(onClick = { purgeTarget = d }) {
                                    Text("彻底删除", fontSize = 12.sp, color = KbRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    purgeTarget?.let { d ->
        AlertDialog(
            onDismissRequest = { purgeTarget = null },
            title = { Text("彻底删除") },
            text = { Text("「${d.optString("title").ifBlank { "未命名" }}」将被物理删除，不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching { KbApi.recyclePurge(d.optLong("id", 0)) }
                        items = items.filter { it.optLong("id", 0) != d.optLong("id", 0) }
                        purgeTarget = null
                    }
                }) { Text("删除", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { purgeTarget = null }) { Text("取消") } }
        )
    }
}

// ============ 我的摘录（对标 MobileNotes）============

@Composable
fun NotesScreen(onBack: () -> Unit) {
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(Load.Loading) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        state = Load.Loading
        try {
            items = KbApi.myAnnotations().objects()
            state = if (items.isEmpty()) Load.Empty else Load.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = Load.Error
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "我的摘录", onBack = onBack)
        when (state) {
            Load.Loading -> KbLoading()
            Load.Empty -> KbEmpty("✂️", "还没有摘录\n在文档阅读页划词保存摘录")
            Load.Error -> com.kb.kbplatform.shell.ui.common.KbError("摘录加载失败：$err", onRetry = { tick++ })
            Load.Ok -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.optString("id", it.hashCode().toString()) + it.hashCode() }) { n ->
                    KbCard(Modifier.fillMaxWidth()) {
                        SelectionContainer {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    n.optString("text").ifBlank { n.optString("content") },
                                    fontSize = 14.sp, lineHeight = 21.sp,
                                )
                                if (n.optString("note").isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "笔记：${n.optString("note")}",
                                        fontSize = 12.sp, color = KbTextDim, lineHeight = 18.sp,
                                    )
                                }
                                Text(
                                    listOf(
                                        n.optString("docTitle").ifBlank { "文档" },
                                        formatDateTime(n.optString("createdAt"))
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
}

// ============ 全部文档（对标 MobileAllDocs：跨空间聚合 + 标题过滤）============

@Composable
fun AllDocsScreen(onBack: () -> Unit, openWeb: (String, String) -> Unit, openRoute: (String) -> Unit = {}) {
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var keyword by remember { mutableStateOf("") }
    var state by remember { mutableStateOf(Load.Loading) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    // 批量改标签：这里是移动端唯一需要它的列表（空间内单篇已有「整理」对话框）
    var selecting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBatch by remember { mutableStateOf(false) }
    var batchNote by remember { mutableStateOf("") }
    // 标签筛选（对齐 Web AllDocs 的 tagFilter 与桌面端）：单选、大小写不敏感。
    // 批量打过标签之后要能一键筛出来，否则在长列表里找不到刚改的那几篇。
    var tag by remember { mutableStateOf<String?>(null) }
    // 类型 / 时间筛选（对齐 Web 的 typeFilter / timeFilter）。移动端不常驻两排 chips，
    // 收进一个筛选弹窗，工具条只显示一个「筛选」入口与当前条件摘要。
    var typeFilter by remember { mutableStateOf<String?>(null) }
    var daysFilter by remember { mutableStateOf<Int?>(null) }
    var showFilter by remember { mutableStateOf(false) }
    // 导出全部（zip）：写应用私有目录再走 FileProvider，任何 Android 版本都不需要存储权限
    var exporting by remember { mutableStateOf(false) }
    var exportFile by remember { mutableStateOf<java.io.File?>(null) }
    var exportErr by remember { mutableStateOf<String?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    fun exportAll() {
        if (exporting) return
        exporting = true
        exportErr = null
        exportFile = null
        scope.launch {
            try {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
                val dir = java.io.File(ctx.filesDir, "exports").also { it.mkdirs() }
                // 每次导出都重新生成整包，旧文件没有价值；不清会在私有目录里越攒越多
                dir.listFiles()?.forEach { old -> runCatching { old.delete() } }
                exportFile = KbApi.exportShareDocs(java.io.File(dir, "kb-export-$stamp.zip"))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                exportErr = e.message ?: "导出失败"
            } finally {
                exporting = false
            }
        }
    }

    LaunchedEffect(tick) {
        state = Load.Loading
        try {
            items = KbApi.allShareDocs().objects()
            state = if (items.isEmpty()) Load.Empty else Load.Ok
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
            state = Load.Error
        }
    }

    // 筛选一变可见集合就变，旧勾选留着会批量到当前看不见的文档
    LaunchedEffect(keyword, tag, typeFilter, daysFilter) {
        picked = emptySet()
        selecting = false
    }

    fun docIdOf(d: JSONObject) = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)

    // 标签清单：与 Web allTags 同口径（按中英文逗号/分号拆，不按空格拆，保留含空格标签）
    val allTags = remember(items) {
        items.flatMap { d ->
            d.str("tags").split(Regex("[,，;；]+")).map { it.trim() }.filter { it.isNotEmpty() }
        }.groupBy { it.lowercase() }.values.map { it.first() }.sorted()
    }

    val pickedTag = tag
    val pickedType = typeFilter
    val since = daysFilter?.let { System.currentTimeMillis() - it.toLong() * 86_400_000L }
    val filtered = items.filter { d ->
        val tags = d.str("tags")
        val kwOk = keyword.isBlank() || d.optString("title").contains(keyword, ignoreCase = true) ||
            tags.contains(keyword, ignoreCase = true)
        val tagOk = pickedTag == null || tags.split(Regex("[,，;；]+"))
            .any { it.trim().equals(pickedTag, ignoreCase = true) }
        val effType = effectiveAllDocType(d)
        val typeOk = pickedType == null || effType.equals(pickedType, ignoreCase = true)
        // 时间解析失败按「不满足」处理：不让陈旧文档混进「近 7 天」
        val timeOk = since == null || (docMillis(d.optString("updatedAt")) ?: 0L) >= since
        kwOk && tagOk && typeOk && timeOk
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "全部文档", onBack = onBack)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selecting) {
                Text("已选 ${picked.size} 篇", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                KbChip(
                    "批量标签",
                    selected = picked.isNotEmpty(),
                    onClick = { if (picked.isNotEmpty()) showBatch = true }
                )
                Spacer(Modifier.width(6.dp))
                KbChip("取消", gray = true, onClick = { selecting = false; picked = emptySet() })
            } else {
                Text("${filtered.size} 篇", fontSize = 12.sp, color = KbTextDim)
                Spacer(Modifier.weight(1f))
                KbChip(
                    if (typeFilter != null || daysFilter != null) "筛选✓" else "筛选",
                    gray = typeFilter == null && daysFilter == null,
                    onClick = { showFilter = true }
                )
                Spacer(Modifier.width(6.dp))
                KbChip(if (exporting) "导出中…" else "导出", gray = true, onClick = { exportAll() })
                Spacer(Modifier.width(6.dp))
                KbChip("多选", gray = true, onClick = { selecting = true; batchNote = "" })
            }
        }
        if (batchNote.isNotEmpty()) {
            Text(
                batchNote,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }
        androidx.compose.material3.OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            placeholder = { Text("按标题或标签筛选") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )
        if (allTags.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KbChip("全部标签", selected = pickedTag == null, onClick = { tag = null })
                allTags.forEach { t ->
                    val active = pickedTag?.equals(t, ignoreCase = true) ?: false
                    Spacer(Modifier.width(6.dp))
                    KbChip(t, selected = active, onClick = { tag = if (active) null else t })
                }
            }
        }
        when (state) {
            Load.Loading -> KbLoading()
            Load.Empty -> KbEmpty("📄", "还没有文档")
            Load.Error -> com.kb.kbplatform.shell.ui.common.KbError("全部文档加载失败：$err", onRetry = { tick++ })
            Load.Ok -> if (filtered.isEmpty()) {
                KbEmpty(
                    "🔍",
                    if (pickedTag != null || pickedType != null || daysFilter != null) "没有符合筛选条件的文档"
                    else "没有匹配的文档"
                )
            } else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.optLong("id", it.hashCode().toLong()) }) { d ->
                    val docId = docIdOf(d)
                    val checked = docId in picked
                    KbCard(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (selecting) {
                                    picked = if (checked) picked - docId else picked + docId
                                } else {
                                    openRoute("reader/${d.optLong("shareId", 0)}/$docId?title=" + android.net.Uri.encode(d.optString("title")))
                                }
                            }
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selecting) {
                                Box(
                                    Modifier
                                        .size(18.dp)
                                        .background(if (checked) KbBlue else Color.Transparent, CircleShape)
                                        .border(
                                            1.dp,
                                            if (checked) KbBlue else MaterialTheme.colorScheme.outlineVariant,
                                            CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (checked) Text("✓", fontSize = 11.sp, color = Color.White)
                                }
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                val kindLabel = canvasDocKindLabel(d.str("docType"))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        d.optString("title").ifBlank { "未命名文档" },
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (kindLabel != null) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            kindLabel,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KbBlue,
                                            modifier = Modifier
                                                .background(KbBlue.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                                Text(
                                    listOf(
                                        d.optString("spaceName").ifBlank { "空间" },
                                        formatDateTime(d.optString("updatedAt")),
                                        d.str("tags")
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 11.sp, color = KbTextDim
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBatch) {
        val chosen = filtered
            .filter { docIdOf(it) in picked }
            .map { it.optLong("shareId", 0) to docIdOf(it) }
            .filter { it.first > 0 && it.second > 0 }
        AllDocsBatchTagsDialog(
            docs = chosen,
            onClose = { showBatch = false },
            onDone = { msg ->
                batchNote = msg
                selecting = false
                picked = emptySet()
                tick++
            },
        )
    }

    if (showFilter) {
        AllDocsFilterDialog(
            type = typeFilter,
            days = daysFilter,
            onClose = { showFilter = false },
            onApply = { t, dd ->
                typeFilter = t
                daysFilter = dd
                showFilter = false
            },
        )
    }

    // 导出结果：Android 没有「打开所在文件夹」，改为把文件交给系统分享面板（含「保存到文件」）
    val expFile = exportFile
    val expErr = exportErr
    if (expFile != null || expErr != null) {
        AlertDialog(
            onDismissRequest = { exportFile = null; exportErr = null },
            title = { Text(if (expFile != null) "导出完成" else "导出失败", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        expFile?.name ?: (expErr ?: ""),
                        fontSize = 12.sp,
                        color = if (expFile != null) MaterialTheme.colorScheme.onSurface else KbRed
                    )
                    if (expFile != null) {
                        Text(
                            "大小 ${(expFile.length() + 1023) / 1024} KB · 点「保存 / 分享」存到文件管理器、网盘或发给自己",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                if (expFile != null) {
                    TextButton(onClick = { shareExportedZip(ctx, expFile) }) { Text("保存 / 分享") }
                } else {
                    TextButton(onClick = { exportFile = null; exportErr = null }) { Text("关闭") }
                }
            },
            dismissButton = if (expFile != null) {
                { TextButton(onClick = { exportFile = null; exportErr = null }) { Text("关闭") } }
            } else null,
        )
    }
}

/**
 * 把导出的 zip 交给系统分享面板。
 *
 * 为什么必须走 [androidx.core.content.FileProvider]：应用私有目录里的文件对外只有 `file://` 路径，
 * 直接塞进 `EXTRA_STREAM` 会让接收方在打开时抛 `SecurityException`（Android 7+ 禁止跨应用共享 file URI）。
 * 用 content:// + `FLAG_GRANT_READ_URI_PERMISSION` 才有读权限，且不需要任何存储权限。
 */
private fun shareExportedZip(context: android.content.Context, file: java.io.File) {
    runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, context.packageName + ".fileprovider", file
        )
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = android.content.Intent.createChooser(send, "导出文档库").apply {
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // 只有非 Activity 的 Context 才需要 NEW_TASK，否则会让分享面板另起一个任务
            if (context !is android.app.Activity) addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}

/**
 * updatedAt 是 ISO local（`2026-11-29T10:00:00`，可能带毫秒）。
 * minSdk 24 且未开 desugaring，不能用 java.time，只能用 SimpleDateFormat。
 */
private fun effectiveAllDocType(d: JSONObject): String {
    val dt = d.str("docType").trim().uppercase()
    if (dt == "MINDMAP" || dt == "FLOWCHART" || dt == "SHEET") return dt
    return d.str("contentType").trim().ifEmpty { "TEXT" }
}

private fun canvasDocKindLabel(docType: String): String? = when (docType.trim().uppercase()) {
    "MINDMAP" -> "思维导图"
    "FLOWCHART" -> "流程图"
    "SHEET" -> "表格"
    else -> null
}

private fun docMillis(raw: String): Long? = runCatching {
    java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
        .parse(raw.trim().replace(' ', 'T').take(19))?.time
}.getOrNull()

/** 类型 / 时间筛选（对齐 Web「全部文档」的 typeFilter / timeFilter） */
@Composable
private fun AllDocsFilterDialog(
    type: String?,
    days: Int?,
    onClose: () -> Unit,
    onApply: (String?, Int?) -> Unit,
) {
    var pickedType by remember { mutableStateOf(type) }
    var pickedDays by remember { mutableStateOf(days) }
    val types: List<Pair<String?, String>> = listOf(
        null to "全部", "TEXT" to "文字",
        "MINDMAP" to "思维导图", "FLOWCHART" to "流程图", "SHEET" to "表格",
        "IMAGE" to "图片", "VIDEO" to "视频", "AUDIO" to "音频", "FILE" to "附件",
    )
    val times: List<Pair<Int?, String>> = listOf(
        null to "全部", 7 to "近 7 天", 30 to "近 30 天", 90 to "近 90 天",
    )

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("筛选文档", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text("类型", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    types.forEach { (v, label) ->
                        KbChip(label, selected = pickedType == v, onClick = { pickedType = v })
                        Spacer(Modifier.width(6.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("更新时间", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    times.forEach { (v, label) ->
                        KbChip(label, selected = pickedDays == v, onClick = { pickedDays = v })
                        Spacer(Modifier.width(6.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(pickedType, pickedDays) }) { Text("应用") }
        },
        dismissButton = {
            Row {
                if (pickedType != null || pickedDays != null) {
                    TextButton(onClick = { pickedType = null; pickedDays = null; onApply(null, null) }) {
                        Text("清除")
                    }
                }
                TextButton(onClick = onClose) { Text("取消") }
            }
        },
    )
}

/**
 * 批量改标签（对齐 Web 端「全部文档」页）：一次请求提交全部勾选篇目。
 * 后端逐条处理并返回 {ok, skipped}，跳过是无写权限 / 文档已删的正常结果，
 * 必须如实展示（只说「成功」会让用户以为全改完了）。
 */
@Composable
private fun AllDocsBatchTagsDialog(
    docs: List<Pair<Long, Long>>,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var add by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var done by remember { mutableStateOf("") }

    fun split(raw: String) =
        raw.split(Regex("[,，、;；]+")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun submit() {
        val addList = split(add)
        val rmList = split(remove)
        if (docs.isEmpty()) { note = "请先勾选文档"; return }
        if (addList.isEmpty() && rmList.isEmpty()) { note = "请至少填一个要添加或移除的标签"; return }
        busy = true
        note = ""
        scope.launch {
            try {
                val r = KbApi.batchDocTags(docs, addList, rmList)
                val okCnt = r.optInt("ok", 0)
                val skipped = r.optJSONArray("skipped")
                val first = skipped?.optString(0, "") ?: ""
                done = if (skipped == null || skipped.length() == 0) {
                    "已更新 $okCnt 篇文档的标签"
                } else {
                    "成功 $okCnt 篇，跳过 ${skipped.length()} 篇" + (if (first.isNotBlank()) "（$first）" else "")
                }
                note = done
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                note = e.message ?: "批量更新失败"
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("批量标签 · ${docs.size} 篇", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "勾选的文档统一追加 / 移除标签；无写权限或已被删除的会逐篇跳过，不影响其他篇",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "添加标签（逗号分隔）",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
                androidx.compose.material3.OutlinedTextField(
                    value = add,
                    onValueChange = { add = it },
                    singleLine = true,
                    enabled = !busy && done.isEmpty(),
                    placeholder = { Text("例如：产品，需求", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "移除标签（逗号分隔，忽略大小写）",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
                androidx.compose.material3.OutlinedTextField(
                    value = remove,
                    onValueChange = { remove = it },
                    singleLine = true,
                    enabled = !busy && done.isEmpty(),
                    placeholder = { Text("例如：废弃，草稿", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        fontSize = 11.5.sp,
                        color = if (done.isNotEmpty()) MaterialTheme.colorScheme.primary else KbRed,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (done.isNotEmpty()) {
                TextButton(onClick = { onDone(done) }) { Text("完成") }
            } else {
                TextButton(enabled = !busy, onClick = { submit() }) {
                    Text(if (busy) "提交中…" else "提交")
                }
            }
        },
        dismissButton = {
            if (done.isEmpty()) {
                TextButton(enabled = !busy, onClick = onClose) { Text("取消") }
            }
        },
    )
}

// ============ 浏览历史（对标 MobileHistory：本地记录）============

@Composable
fun HistoryScreen(onBack: () -> Unit, openWeb: (String, String) -> Unit, openRoute: (String) -> Unit = {}) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var items by remember { mutableStateOf(HistoryStore.list(ctx)) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(refresh) { items = HistoryStore.list(ctx) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "浏览历史", onBack = onBack) {
            TextButton(onClick = { HistoryStore.clear(ctx); refresh++ }) { Text("清空", fontSize = 13.sp) }
        }
        if (items.isEmpty()) {
            KbEmpty("🕘", "暂无浏览记录")
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { "${it.shareId}:${it.docId}:${it.at}" }) { h ->
                    KbCard(Modifier.fillMaxWidth().clickable {
                        openRoute("reader/${h.shareId}/${h.docId}?title=" + android.net.Uri.encode(h.title))
                    }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(h.title.ifBlank { "未命名文档" }, fontSize = 14.sp)
                                Text(
                                    formatDateTime(
                                        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss")
                                            .format(java.util.Date(h.at))
                                    ),
                                    fontSize = 11.sp, color = KbTextDim
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 筛选框的一键清空：两处（收藏/回收站）共用，顺手把点击区做到 44dp 以上，别让手指打不中 */
@Composable
private fun ClearFilterIcon(value: String, onClear: () -> Unit) {
    if (value.isEmpty()) return
    Box(Modifier.size(44.dp).clickable(onClick = onClear), contentAlignment = Alignment.Center) {
        Text("✕", fontSize = 14.sp, color = KbTextDim)
    }
}
