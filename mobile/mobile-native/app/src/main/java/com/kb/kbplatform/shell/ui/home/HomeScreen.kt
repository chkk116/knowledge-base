/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.home

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.kb.kbplatform.shell.str
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Email
import com.kb.kbplatform.shell.ui.common.KbError
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import com.kb.kbplatform.shell.ui.theme.KbToneKind
import com.kb.kbplatform.shell.ui.theme.kbIconGradient
import com.kb.kbplatform.shell.ui.theme.kbTone
import com.kb.kbplatform.shell.ui.common.KbAvatarContent
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kb.kbplatform.shell.ui.misc.AppThemeState
import com.kb.kbplatform.shell.ui.misc.extractArticleCoverUrl
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.ShareInbox
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbSkeletonHome
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.common.kbPress
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/**
 * 金刚区入口：图标用 Material 线性图标 + 浅色底瓦片，对齐套壳 `.q-ico.*`。
 * 原来用 emoji（📷✏️🔗…），和网页端的单色线性图标观感差得远。
 */
private data class Quick(
    val label: String,
    val icon: ImageVector,
    val tone: KbToneKind,
    val route: String?
)

/**
 * 首页 · 严格对标 MobileHome.vue：
 * 蓝色 hero（问候+姓名+头像 / 搜索条+AI 按钮）→ 分享/待复习提示卡 → 快捷宫格 →
 * 四联统计 → 公告条 → 最近文档横滑 → 空间列表。
 */
private data class HomeTabSnap(
    val overview: JSONObject?,
    val announcement: JSONObject?,
    val dueCards: Int,
    val recent: List<JSONObject>,
    val spaces: List<JSONObject>,
    val articles: List<JSONObject>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    openWeb: (path: String, title: String) -> Unit,
    openRoute: (String) -> Unit,
    /**
     * 切主框架的 Tab（0 首页 / 1 文档库 / 2 消息 / 3 我的）。
     *
     * 「我的」「文档库」是 Tab 页，**不是 NavHost 路由**——原来头像写 openRoute("profile")、
     * 空间行写 openRoute("docs")，点下去直接抛
     * `Navigation destination that matches route profile cannot be found` 闪退。
     */
    switchTab: (Int) -> Unit = {}
) {
    val cachedHome = remember { com.kb.kbplatform.shell.data.AppSwrCache.get<HomeTabSnap>("tab-home") }
    var overview by remember { mutableStateOf(cachedHome?.overview) }
    var announcement by remember { mutableStateOf(cachedHome?.announcement) }
    var dueCards by remember { mutableIntStateOf(cachedHome?.dueCards ?: 0) }
    // 顶部 Hero（搜索条 + 圆弧头部）可收起：状态持久化，收起后只留一条细展开条
    val homeCtx = androidx.compose.ui.platform.LocalContext.current
    val homePrefs = remember { homeCtx.getSharedPreferences("kb_home", Context.MODE_PRIVATE) }
    var heroCollapsed by remember { mutableStateOf(homePrefs.getBoolean("hero_collapsed", false)) }
    var recent by remember { mutableStateOf(cachedHome?.recent ?: emptyList()) }
    var spaces by remember { mutableStateOf(cachedHome?.spaces ?: emptyList()) }
    var articles by remember { mutableStateOf(cachedHome?.articles ?: emptyList()) }
    var loading by remember { mutableStateOf(cachedHome == null) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    // 状态栏色/图标跟随首页本身（展开 Hero 与收起蓝条均需要白图标，避免收起后黑字压蓝底）
    val homeView = androidx.compose.ui.platform.LocalView.current
    val homePrimary = MaterialTheme.colorScheme.primary.toArgb()
    androidx.compose.runtime.DisposableEffect(homePrimary) {
        val win = (homeView.context as? android.app.Activity)?.window
        val ctrl = win?.let { androidx.core.view.WindowCompat.getInsetsController(it, homeView) }
        val prevLight = ctrl?.isAppearanceLightStatusBars
        val prevColor = win?.statusBarColor
        ctrl?.isAppearanceLightStatusBars = false
        runCatching { win?.statusBarColor = homePrimary }
        onDispose {
            if (prevLight != null) ctrl?.isAppearanceLightStatusBars = prevLight
            if (prevColor != null) runCatching { win?.statusBarColor = prevColor }
        }
    }
    // 骨架屏防闪：有 30s 内存缓存时首帧直出内容不进骨架；首次冷加载且超过 150ms 才淡入骨架
    var showSkeleton by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (!loading) { showSkeleton = false; return@LaunchedEffect }
        kotlinx.coroutines.delay(150)
        if (loading) showSkeleton = true
    }
    val sharePending by ShareInbox.pending.collectAsState()
    val draftCtx = androidx.compose.ui.platform.LocalContext.current
    var draftCount by remember { mutableIntStateOf(0) }
    // 公告详情：原生弹窗展示，不再跳 /m/
    var annDetail by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(Unit) { draftCount = com.kb.kbplatform.shell.data.DraftStore.list(draftCtx).size }

    LaunchedEffect(refreshTick) {
        val isUserRefresh = refreshTick > 0
        if (isUserRefresh) refreshing = true
        loading = !isUserRefresh && cachedHome == null && overview == null
        error = ""
        try {
            coroutineScope {
                val ov = async { runCatching { KbApi.overview() }.getOrNull() }
                val an = async { runCatching { KbApi.announcements().objects() }.getOrDefault(emptyList()) }
                val due = async { runCatching { KbApi.dueCards().objects().size }.getOrDefault(0) }
                val all = async { runCatching { KbApi.allShareDocs().objects() }.getOrDefault(emptyList()) }
                val sp = async { runCatching { KbApi.myShares().objects() }.getOrDefault(emptyList()) }
                // 与 Web 首页一致取热门（按浏览量），否则拿到的是「最新发布」，和「精选文章」标题不符
                val art = async { runCatching { KbApi.articles(page = 0, size = 6, sort = "hot").objects() }.getOrDefault(emptyList()) }
                overview = ov.await() ?: overview
                announcement = an.await().firstOrNull()
                dueCards = due.await()
                recent = all.await().sortedByDescending { it.optString("updatedAt") }.take(10)
                spaces = sp.await()
                articles = art.await()
                com.kb.kbplatform.shell.data.AppSwrCache.put(
                    "tab-home",
                    HomeTabSnap(overview, announcement, dueCards, recent, spaces, articles)
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (overview == null && recent.isEmpty() && spaces.isEmpty()) {
                error = e.message ?: "加载失败"
            }
        } finally {
            loading = false
            refreshing = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AnimatedContent(
            targetState = heroCollapsed,
            transitionSpec = {
                (fadeIn(tween(180)) + expandVertically(tween(200)))
                    .togetherWith(fadeOut(tween(130)) + shrinkVertically(tween(180)))
            },
            label = "homeHeroToggle"
        ) { collapsed ->
            if (collapsed) {
                // 收起态：细条随时点回展开；其余空间全给下方内容
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primary)
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .kbPress(scaleDown = 0.99f) {
                            heroCollapsed = false
                            homePrefs.edit().putBoolean("hero_collapsed", false).apply()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Filled.ExpandMore, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("显示顶部搜索栏", fontSize = 11.5.sp, color = Color.White.copy(alpha = 0.92f))
                }
            } else {
                Hero(
                    subtitle = buildString {
                        val docs = overview?.optLong("totalDocs", -1L) ?: -1L
                        if (docs >= 0) append("${docs} 篇公开文档")
                        if (spaces.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append("${spaces.size} 个空间")
                        }
                        if (isEmpty()) append("今天想查点什么？")
                    },
                    onAvatar = { switchTab(3) },
                    onSearch = { openRoute("search") },
                    onAi = { openRoute("ai") },
                    onClose = {
                        heroCollapsed = true
                        homePrefs.edit().putBoolean("hero_collapsed", true).apply()
                    }
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { if (!refreshing) refreshTick++ },
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (loading) {
                    if (showSkeleton) {
                        item {
                            Box(Modifier.kbItemEnter(index = 0, fromBottom = 0)) { KbSkeletonHome() }
                        }
                    }
                } else if (error.isNotEmpty()) {
                    item { KbError(error, onRetry = { refreshTick++ }) }
                } else {
                if (sharePending.isNotEmpty()) {
                    item {
                        NoticeCard(
                            Icons.Filled.CloudUpload, KbToneKind.Blue,
                            "收到 ${sharePending.size} 个分享文件", "点击导入到知识库",
                            modifier = Modifier.kbItemEnter(0)
                        ) { openRoute("share-import") }
                    }
                }
                if (draftCount > 0) {
                    item {
                        NoticeCard(
                            Icons.Filled.CloudUpload, KbToneKind.Orange,
                            "$draftCount 篇草稿待同步", "联网后会自动上传到「我的文档」",
                            modifier = Modifier.kbItemEnter(1),
                            onClick = { openRoute("drafts") }
                        )
                    }
                }
                if (dueCards > 0) {
                    item {
                        NoticeCard(
                            Icons.Filled.Style, KbToneKind.Orange,
                            "$dueCards 张卡片待复习", "花两分钟过一遍，别让记过的忘掉",
                            modifier = Modifier.kbItemEnter(2)
                        ) { openRoute("cards") }
                    }
                }
                item {
                    // 金刚区收进干净的白卡容器 + 细边框，避免满屏色块堆砌；4 列 × 4 行保持全部 16 个入口
                    val quicks = listOf(
                        Quick("扫一扫", Icons.Filled.QrCode2, KbToneKind.Purple, "asset-scan"),
                        Quick("拍照建文档", Icons.Filled.PhotoCamera, KbToneKind.Primary, "capture"),
                        Quick("速记", Icons.Filled.EditNote, KbToneKind.Cyan, "quick"),
                        Quick("网页剪藏", Icons.Filled.Link, KbToneKind.Blue, "clip"),
                        Quick("复习卡片", Icons.Filled.Style, KbToneKind.Orange, "cards"),
                        Quick("我的文档", Icons.Filled.FolderOpen, KbToneKind.Blue, "all-docs"),
                        Quick("AI 问答", Icons.Filled.AutoAwesome, KbToneKind.Cyan, "ai"),
                        Quick("发现文章", Icons.Filled.Explore, KbToneKind.Green, "discover"),
                        Quick("私信", Icons.AutoMirrored.Filled.Chat, KbToneKind.Blue, "dm"),
                        Quick("邮箱", Icons.Filled.Email, KbToneKind.Cyan, "mail"),
                        Quick("软件库", Icons.Filled.Apps, KbToneKind.Purple, "software"),
                        Quick("搜索", Icons.Filled.Search, KbToneKind.Gray, "search"),
                        Quick("我的收藏", Icons.Filled.Star, KbToneKind.Orange, "favorites"),
                        Quick("课程", Icons.AutoMirrored.Filled.MenuBook, KbToneKind.Blue, "courses"),
                        Quick("考试", Icons.Filled.EmojiEvents, KbToneKind.Green, "exams"),
                        Quick("我的数据", Icons.Filled.Insights, KbToneKind.Red, "stats")
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .kbItemEnter(3)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 8.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        quicks.chunked(4).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                row.forEach { q ->
                                    QuickTile(q, Modifier.weight(1f)) { openRoute(q.route!!) }
                                }
                                repeat(4 - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                item {
                    // 数据概览：全部使用真实数据（替换原来恒为「—」的连续天数/本周阅读）
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .kbItemEnter(4)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .kbPress(scaleDown = 0.99f) { openRoute("stats") }
                            .padding(horizontal = 6.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Stat(overview?.optLong("totalDocs", -1) ?: -1, "公开文档", Modifier.weight(1f))
                        StatDivider()
                        Stat(overview?.optLong("weekNew", -1) ?: -1, "本周新增", Modifier.weight(1f))
                        StatDivider()
                        Stat(overview?.optLong("members", -1) ?: -1, "成员", Modifier.weight(1f))
                        StatDivider()
                        Stat(spaces.size.toLong(), "我的空间", Modifier.weight(1f))
                    }
                }
                announcement?.let { a ->
                    item {
                        // 公告（对齐套壳 .ann）：主色浅底 + 主色图标，标题 13.5 粗、正文 12 两行截断
                        val tone = kbTone(KbToneKind.Primary)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .kbItemEnter(5)
                                .clip(RoundedCornerShape(14.dp))
                                .background(tone.bg)
                                .kbPress(scaleDown = 0.99f) { annDetail = a }
                                .padding(horizontal = 13.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Campaign, null,
                                tint = tone.fg, modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    a.str("title").ifBlank { "公告" },
                                    fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    a.str("content"),
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.Filled.ChevronRight, null,
                                tint = KbTextDim, modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                if (recent.isNotEmpty()) {
                    item {
                        SectionTitle("最近文档")
                        Spacer(Modifier.height(8.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.kbItemEnter(6)
                        ) {
                            items(recent, key = { it.optLong("id", it.hashCode().toLong()) }) { d ->
                                val docId = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)
                                KbCard(
                                    border = androidx.compose.foundation.BorderStroke(
                                        0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                    ),
                                    modifier = Modifier
                                        .size(width = 172.dp, height = 108.dp)
                                        .clickable {
                                            openRoute(
                                                "reader/${d.optLong("shareId", 0)}/$docId?title=" +
                                                    android.net.Uri.encode(d.str("title"))
                                            )
                                        }
                                ) {
                                    Column(Modifier.fillMaxSize().padding(13.dp)) {
                                        val tagTone = kbTone(KbToneKind.Primary)
                                        Text(
                                            d.str("spaceName").ifBlank { "空间" },
                                            fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                                            color = tagTone.fg,
                                            modifier = Modifier
                                                .background(tagTone.bg, RoundedCornerShape(6.dp))
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            d.str("title").ifBlank { "未命名文档" },
                                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            formatDateTime(d.str("updatedAt")),
                                            fontSize = 10.sp, color = KbTextDim
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (articles.isNotEmpty()) {
                    item {
                        SectionTitle("精选文章", trailing = {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { openRoute("discover") }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("查看全部", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                Icon(
                                    Icons.Filled.ChevronRight, null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        })
                        KbCard(
                            border = androidx.compose.foundation.BorderStroke(
                                0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.kbItemEnter(7),
                        ) {
                            val showCovers by AppThemeState.showCovers.collectAsState()
                            val coverCtx = LocalContext.current
                            Column {
                                articles.take(5).forEachIndexed { idx, art ->
                                    if (idx > 0) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp)
                                                .height(0.6.dp)
                                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                        )
                                    }
                                    val artId = art.optLong("id", 0)
                                    val artTitle = art.str("title").ifBlank { "未命名文章" }
                                    val author = art.str("ownerName").ifBlank { "成员" }
                                    val category = art.str("category")
                                    val pinned = art.optBoolean("pinned", false)
                                    val hot = art.optBoolean("hot", false)
                                    val views = art.optInt("views", 0)
                                    val likes = art.optInt("likes", 0)
                                    val coverUrl = if (showCovers) extractArticleCoverUrl(art.str("content")) else null
                                    var coverFailed by remember(coverUrl) { mutableStateOf(false) }
                                    val hasCover = !coverUrl.isNullOrBlank() && !coverFailed
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                openRoute("post/$artId?title=${android.net.Uri.encode(artTitle)}")
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(
                                            Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            if (hasCover) {
                                                if (pinned || hot || category.isNotBlank()) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    ) {
                                                        if (pinned) {
                                                            val pTone = kbTone(KbToneKind.Orange)
                                                            Text(
                                                                "置顶", fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                                                color = pTone.fg,
                                                                modifier = Modifier
                                                                    .background(pTone.bg, RoundedCornerShape(4.dp))
                                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                                            )
                                                        } else if (hot) {
                                                            val hTone = kbTone(KbToneKind.Red)
                                                            Text(
                                                                "热门", fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                                                color = hTone.fg,
                                                                modifier = Modifier
                                                                    .background(hTone.bg, RoundedCornerShape(4.dp))
                                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                                            )
                                                        }
                                                        if (category.isNotBlank()) {
                                                            val cTone = kbTone(KbToneKind.Blue)
                                                            Text(
                                                                category, fontSize = 10.sp, fontWeight = FontWeight.Medium,
                                                                color = cTone.fg,
                                                                modifier = Modifier
                                                                    .background(cTone.bg, RoundedCornerShape(4.dp))
                                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                Text(
                                                    artTitle,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    lineHeight = 19.sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            } else {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    if (pinned) {
                                                        val pTone = kbTone(KbToneKind.Orange)
                                                        Text(
                                                            "置顶", fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                                            color = pTone.fg,
                                                            modifier = Modifier
                                                                .background(pTone.bg, RoundedCornerShape(4.dp))
                                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                                        )
                                                    } else if (hot) {
                                                        val hTone = kbTone(KbToneKind.Red)
                                                        Text(
                                                            "热门", fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                                            color = hTone.fg,
                                                            modifier = Modifier
                                                                .background(hTone.bg, RoundedCornerShape(4.dp))
                                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                    if (category.isNotBlank()) {
                                                        val cTone = kbTone(KbToneKind.Blue)
                                                        Text(
                                                            category, fontSize = 10.sp, fontWeight = FontWeight.Medium,
                                                            color = cTone.fg,
                                                            modifier = Modifier
                                                                .background(cTone.bg, RoundedCornerShape(4.dp))
                                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                    Text(
                                                        artTitle,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                }
                                            }
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text(
                                                    "$author · ${formatDateTime(art.str("updatedAt"))}",
                                                    fontSize = 11.sp,
                                                    color = KbTextDim,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                ) {
                                                    Icon(Icons.Filled.Visibility, null, tint = KbTextDim, modifier = Modifier.size(12.dp))
                                                    Text("$views", fontSize = 10.5.sp, color = KbTextDim)
                                                }
                                                if (likes > 0) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    ) {
                                                        Icon(Icons.Filled.ThumbUp, null, tint = KbTextDim, modifier = Modifier.size(11.dp))
                                                        Text("$likes", fontSize = 10.5.sp, color = KbTextDim)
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
                                                    .width(84.dp)
                                                    .height(62.dp)
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                                    .border(
                                                        0.6.dp,
                                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                                        RoundedCornerShape(9.dp),
                                                    ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (spaces.isNotEmpty()) {
                    item {
                        SectionTitle("我的空间", trailing = {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { switchTab(1) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("全部空间", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                Icon(
                                    Icons.Filled.ChevronRight, null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        })
                        KbCard(
                            border = androidx.compose.foundation.BorderStroke(
                                0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.kbItemEnter(8),
                        ) {
                            // ⚠️ KbCard 的内容槽是 Box（不是 Column），多个子项直接放进去会全部叠在
                            // 同一个原点 —— 表现就是「我的空间」里几条名字和成员数糊成一团。
                            Column {
                                spaces.take(5).forEachIndexed { idx, s ->
                                    if (idx > 0) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(start = 60.dp)
                                                .height(0.6.dp)
                                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                        )
                                    }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { switchTab(1) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            Modifier
                                                .size(34.dp)
                                                .background(
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                                    CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                s.str("name").ifBlank { "空" }.take(1),
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold, fontSize = 14.sp
                                            )
                                        }
                                        Spacer(Modifier.size(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                s.str("name").ifBlank { "未命名空间" },
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                            )
                                            val typeCn = when (s.str("type").uppercase()) {
                                                "PUBLIC" -> "公开空间"
                                                "TEAM" -> "团队空间"
                                                "PERSONAL" -> "个人空间"
                                                else -> s.str("type").ifBlank { "共享空间" }
                                            }
                                            Text(
                                                "$typeCn · ${s.optLong("memberCount", 0)} 名成员",
                                                fontSize = 11.sp, color = KbTextDim,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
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

    annDetail?.let { a ->
        AlertDialog(
            onDismissRequest = { annDetail = null },
            title = {
                Text(
                    a.optString("title").ifBlank { "公告" },
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    a.optString("content").ifBlank { "（无正文）" },
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = { annDetail = null }) { Text("知道了") }
            }
        )
    }
}

private fun greet(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..8 -> "早上好"
        in 9..11 -> "上午好"
        in 12..13 -> "中午好"
        in 14..17 -> "下午好"
        else -> "晚上好"
    }
}

@Composable
private fun Hero(
    subtitle: String,
    onAvatar: () -> Unit,
    onSearch: () -> Unit,
    onAi: () -> Unit,
    onClose: () -> Unit,
) {
    val me = TokenStore.info.value
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
            .background(primary)
            .kbItemEnter(index = 0, fromBottom = -10)
    ) {
        // 极淡的几何装饰圆弧，增加层次但不改主题色、不花哨
        Canvas(Modifier.matchParentSize()) {
            drawCircle(
                color = Color.White.copy(alpha = 0.07f),
                radius = size.height * 0.85f,
                center = Offset(size.width * 0.92f, size.height * 0.1f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.05f),
                radius = size.height * 0.55f,
                center = Offset(size.width * 0.72f, size.height * 0.95f),
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val heroName = me?.str("displayName").orEmpty().ifBlank {
                    me?.str("username").orEmpty().ifBlank { "…" }
                }
                Column(Modifier.weight(1f)) {
                    Text(greet() + "，" + heroName, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        color = Color.White, letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text(subtitle, fontSize = 12.sp, color = Color.White.copy(alpha = 0.82f))
                }
                val avatarUrl = me?.str("avatar").orEmpty()
                Box(
                    Modifier
                        .size(42.dp)
                        .background(Color.White.copy(alpha = 0.2f), CircleShape)
                        .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                        .clip(CircleShape)
                        .kbPress(scaleDown = 0.92f, onClick = onAvatar),
                    contentAlignment = Alignment.Center
                ) {
                    KbAvatarContent(
                        url = avatarUrl,
                        fallbackText = heroName,
                        fontSize = 17.sp,
                        tint = Color.White,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.size(4.dp))
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Close, "收起顶部搜索栏",
                        tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                        .border(0.8.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(12.dp))
                        .kbPress(scaleDown = 0.99f, onClick = onSearch)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Search, null,
                        tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "搜索文档、标签、内容",
                        fontSize = 14.sp, color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier
                        .size(42.dp)
                        .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                        .border(0.8.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(12.dp))
                        .kbPress(scaleDown = 0.92f, onClick = onAi),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.AutoAwesome, null,
                        tint = Color.White, modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(
    icon: ImageVector,
    tone: KbToneKind,
    title: String,
    desc: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // 对齐套壳 .offline-card：浅色底 + 同色深字（不是白卡），图标是 38dp 渐变瓦片
    val t = kbTone(tone)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(t.bg)
            .kbPress(scaleDown = 0.985f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .background(Brush.linearGradient(kbIconGradient(tone)), RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = t.fg)
            Text(desc, fontSize = 12.sp, color = t.fg.copy(alpha = 0.82f))
        }
        Icon(
            Icons.Filled.ChevronRight, null,
            tint = t.fg.copy(alpha = 0.6f), modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun Stat(num: Long, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (num >= 0) num.toString() else "—",
            fontSize = 17.sp, fontWeight = FontWeight.Bold,
            // 数字用正文色而不是主色：套壳里主色只留给「主行动点 + 选中态」
            color = MaterialTheme.colorScheme.onSurface,
            // 等宽数字，避免数字变化时左右跳动
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
        )
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = KbTextDim)
    }
}

/** 概览卡里的竖分割线（套壳 .ovw i：1px × 20px） */
@Composable
private fun StatDivider() {
    Box(
        Modifier
            .size(width = 1.dp, height = 20.dp)
            .background(MaterialTheme.colorScheme.outline)
    )
}

/** 区块标题（套壳 .m-sec-title：12.5sp、字重 500、淡灰、字距 .3） */
@Composable
private fun SectionTitle(text: String, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = KbTextDim,
            letterSpacing = 0.3.sp,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/**
 * 金刚区单个入口（套壳 .quick）：52dp 浅色瓦片 + 23dp 单色图标 + 12sp 文字，
 * 按下只有瓦片缩到 0.92，文字不动。
 */
@Composable
private fun QuickTile(q: Quick, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tone = kbTone(q.tone)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "quickTileScale"
    )
    Column(
        modifier.clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            onClick = onClick
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(44.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .background(tone.bg, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(q.icon, null, tint = tone.fg, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            q.label,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
