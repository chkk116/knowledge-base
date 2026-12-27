/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.home

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.ShareInbox
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbAvatarContent
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbSkeletonHome
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.common.kbPress
import com.kb.kbplatform.shell.ui.misc.AppThemeState
import com.kb.kbplatform.shell.ui.misc.extractArticleCoverUrl
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbToneKind
import com.kb.kbplatform.shell.ui.theme.kbTone
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

private data class ToolEntry(
    val label: String,
    val sub: String,
    val icon: ImageVector,
    val route: String,
)

private data class HomeTabSnap(
    val overview: JSONObject?,
    val announcement: JSONObject?,
    val dueCards: Int,
    val recent: List<JSONObject>,
    val spaces: List<JSONObject>,
    val articles: List<JSONObject>,
)

/**
 * 首页 · 现代分层工作台设计（2026-12-27 视觉焕新）：
 * - 顶部多段层次渐变 + 极细点阵光晕 + 悬浮实体搜索/AI 胶囊栏，告别生硬纯色色块拼接；
 * - 主工作区采用「双 Bento 核心入口（拍照建档 / 扫一扫）+ 极简 5 槽高频工具栏 + 可展开分组工具箱」，
 *   收掉杂乱的 16 宫格彩虹贴纸墙，保持全部 16 个入口 1–2 步直达；
 * - 统一中性卡片层级、克制主色点缀、杂志风精选文章卡片与带类型/防护标的最近文档横滑。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    openWeb: (path: String, title: String) -> Unit,
    openRoute: (String) -> Unit,
    switchTab: (Int) -> Unit = {}
) {
    val cachedHome = remember { com.kb.kbplatform.shell.data.AppSwrCache.get<HomeTabSnap>("tab-home") }
    var overview by remember { mutableStateOf(cachedHome?.overview) }
    var announcement by remember { mutableStateOf(cachedHome?.announcement) }
    var dueCards by remember { mutableIntStateOf(cachedHome?.dueCards ?: 0) }

    val homeCtx = LocalContext.current
    val homePrefs = remember { homeCtx.getSharedPreferences("kb_home", Context.MODE_PRIVATE) }
    var heroCollapsed by remember { mutableStateOf(homePrefs.getBoolean("hero_collapsed", false)) }
    var toolsExpanded by remember { mutableStateOf(false) }

    var recent by remember { mutableStateOf(cachedHome?.recent ?: emptyList()) }
    var spaces by remember { mutableStateOf(cachedHome?.spaces ?: emptyList()) }
    var articles by remember { mutableStateOf(cachedHome?.articles ?: emptyList()) }
    var loading by remember { mutableStateOf(cachedHome == null) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val heroTopColor = remember(isDark, MaterialTheme.colorScheme.primary) {
        if (isDark) Color(0xFF141B2D) else Color(0xFF0F3D91)
    }

    val homeView = androidx.compose.ui.platform.LocalView.current
    val statusColorArgb = heroTopColor.toArgb()
    DisposableEffect(statusColorArgb) {
        val win = (homeView.context as? android.app.Activity)?.window
        val ctrl = win?.let { androidx.core.view.WindowCompat.getInsetsController(it, homeView) }
        val prevLight = ctrl?.isAppearanceLightStatusBars
        val prevColor = win?.statusBarColor
        ctrl?.isAppearanceLightStatusBars = false
        runCatching { win?.statusBarColor = statusColorArgb }
        onDispose {
            if (prevLight != null) ctrl?.isAppearanceLightStatusBars = prevLight
            if (prevColor != null) runCatching { win?.statusBarColor = prevColor }
        }
    }

    var showSkeleton by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (!loading) { showSkeleton = false; return@LaunchedEffect }
        kotlinx.coroutines.delay(150)
        if (loading) showSkeleton = true
    }

    val sharePending by ShareInbox.pending.collectAsState()
    var draftCount by remember { mutableIntStateOf(0) }
    var annDetail by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(Unit) { draftCount = com.kb.kbplatform.shell.data.DraftStore.list(homeCtx).size }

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

    val cardBorder = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.65f))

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
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                if (isDark) listOf(Color(0xFF141B2D), Color(0xFF1C2742))
                                else listOf(Color(0xFF0F3D91), Color(0xFF1677FF))
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                        .kbPress(scaleDown = 0.99f) {
                            heroCollapsed = false
                            homePrefs.edit().putBoolean("hero_collapsed", false).apply()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Filled.ExpandMore, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("展开顶部工作栏", fontSize = 12.sp, color = Color.White.copy(alpha = 0.92f))
                }
            } else {
                AtmosphericHero(
                    isDark = isDark,
                    subtitle = buildString {
                        val docs = overview?.optLong("totalDocs", -1L) ?: -1L
                        if (docs >= 0) append("${docs} 篇公开文档")
                        if (spaces.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append("${spaces.size} 个协作空间")
                        }
                        if (isEmpty()) append("随时检索团队沉淀与灵感")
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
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
                    // 1) 待办提醒条（优雅左竖条白卡，不再糊满饱和底色）
                    if (sharePending.isNotEmpty()) {
                        item {
                            AccentNoticeBanner(
                                icon = Icons.Filled.CloudUpload,
                                accentColor = MaterialTheme.colorScheme.primary,
                                title = "收到 ${sharePending.size} 个外部分享文件",
                                desc = "点击即可导入到协作空间",
                                border = cardBorder,
                                modifier = Modifier.kbItemEnter(0)
                            ) { openRoute("share-import") }
                        }
                    }
                    if (draftCount > 0) {
                        item {
                            AccentNoticeBanner(
                                icon = Icons.Filled.CloudUpload,
                                accentColor = Color(0xFFD97706),
                                title = "$draftCount 篇本地草稿待同步",
                                desc = "联网后自动上传到「我的文档」",
                                border = cardBorder,
                                modifier = Modifier.kbItemEnter(1)
                            ) { openRoute("drafts") }
                        }
                    }
                    if (dueCards > 0) {
                        item {
                            AccentNoticeBanner(
                                icon = Icons.Filled.Style,
                                accentColor = Color(0xFFEA580C),
                                title = "$dueCards 张卡片今日待复习",
                                desc = "利用两分钟间隔回顾，巩固记忆曲线",
                                border = cardBorder,
                                modifier = Modifier.kbItemEnter(2)
                            ) { openRoute("cards") }
                        }
                    }

                    // 2) 核心双 Bento 快捷卡（拍照建档 + 扫一扫）—— 取代杂乱的 16 宫格色块拼接
                    item {
                        Row(
                            Modifier.fillMaxWidth().kbItemEnter(3),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SpotlightBentoCard(
                                title = "拍照建文档",
                                subtitle = "OCR 识别 · 秒转电子档",
                                icon = Icons.Filled.PhotoCamera,
                                accent = MaterialTheme.colorScheme.primary,
                                isDark = isDark,
                                border = cardBorder,
                                modifier = Modifier.weight(1f),
                                onClick = { openRoute("capture") }
                            )
                            SpotlightBentoCard(
                                title = "扫一扫",
                                subtitle = "扫码登录 · 资产盘点",
                                icon = Icons.Filled.QrCode2,
                                accent = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7),
                                isDark = isDark,
                                border = cardBorder,
                                modifier = Modifier.weight(1f),
                                onClick = { openRoute("asset-scan") }
                            )
                        }
                    }

                    // 3) 极简 5 槽高频工具栏 + 可展开分组工具箱（克制中性底色，全部 16 项功能完整保留）
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = cardBorder,
                            modifier = Modifier.fillMaxWidth().kbItemEnter(4)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    DockToolItem(
                                        label = "速记",
                                        icon = Icons.Filled.EditNote,
                                        modifier = Modifier.weight(1f),
                                        onClick = { openRoute("quick") }
                                    )
                                    DockToolItem(
                                        label = "复习卡片",
                                        icon = Icons.Filled.Style,
                                        badge = if (dueCards > 0) dueCards.coerceAtMost(99).toString() else null,
                                        modifier = Modifier.weight(1f),
                                        onClick = { openRoute("cards") }
                                    )
                                    DockToolItem(
                                        label = "发现文章",
                                        icon = Icons.Filled.Explore,
                                        modifier = Modifier.weight(1f),
                                        onClick = { openRoute("discover") }
                                    )
                                    DockToolItem(
                                        label = "私信",
                                        icon = Icons.AutoMirrored.Filled.Chat,
                                        modifier = Modifier.weight(1f),
                                        onClick = { openRoute("dm") }
                                    )
                                    DockToolItem(
                                        label = if (toolsExpanded) "收起" else "全部工具",
                                        icon = if (toolsExpanded) Icons.Filled.ExpandLess else Icons.Filled.Apps,
                                        highlighted = toolsExpanded,
                                        modifier = Modifier.weight(1f),
                                        onClick = { toolsExpanded = !toolsExpanded }
                                    )
                                }

                                AnimatedVisibility(
                                    visible = toolsExpanded,
                                    enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                                    exit = fadeOut(tween(120)) + shrinkVertically(tween(180))
                                ) {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(top = 12.dp, start = 4.dp, end = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(0.6.dp)
                                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                        )
                                        ToolCategoryGroup(
                                            heading = "创作与沉淀",
                                            items = listOf(
                                                ToolEntry("网页剪藏", "链接抓正文", Icons.Filled.Link, "clip"),
                                                ToolEntry("我的文档", "跨空间全部", Icons.Filled.FolderOpen, "all-docs"),
                                                ToolEntry("我的收藏", "星标与书签", Icons.Filled.Star, "favorites"),
                                                ToolEntry("我的数据", "活跃与趋势", Icons.Filled.Insights, "stats"),
                                            ),
                                            onOpen = openRoute
                                        )
                                        ToolCategoryGroup(
                                            heading = "协作与效率",
                                            items = listOf(
                                                ToolEntry("AI 问答", "智能知识检索", Icons.Filled.AutoAwesome, "ai"),
                                                ToolEntry("邮箱", "收发站内邮件", Icons.Filled.Email, "mail"),
                                                ToolEntry("软件库", "常用工具下载", Icons.Filled.Apps, "software"),
                                                ToolEntry("全局搜索", "标题与正文", Icons.Filled.Search, "search"),
                                            ),
                                            onOpen = openRoute
                                        )
                                        ToolCategoryGroup(
                                            heading = "培训与成长",
                                            items = listOf(
                                                ToolEntry("课程中心", "专题学习", Icons.AutoMirrored.Filled.MenuBook, "courses"),
                                                ToolEntry("考试测评", "练习与错题", Icons.Filled.EmojiEvents, "exams"),
                                            ),
                                            onOpen = openRoute
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4) 公告条（克制徽章卡片）
                    announcement?.let { a ->
                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = cardBorder,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .kbItemEnter(5)
                                    .kbPress(scaleDown = 0.99f) { annDetail = a }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val pTone = kbTone(KbToneKind.Primary)
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(pTone.bg)
                                            .padding(horizontal = 7.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(Icons.Filled.Campaign, null, tint = pTone.fg, modifier = Modifier.size(13.dp))
                                        Text("公告", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = pTone.fg)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            a.str("title").ifBlank { "平台公告" },
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val body = a.str("content")
                                        if (body.isNotBlank()) {
                                            Text(
                                                body,
                                                fontSize = 11.5.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Icon(Icons.Filled.ChevronRight, null, tint = KbTextDim, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    // 5) 知识库数据概览卡
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = cardBorder,
                            modifier = Modifier
                                .fillMaxWidth()
                                .kbItemEnter(6)
                                .kbPress(scaleDown = 0.99f) { openRoute("stats") }
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "工作台概览",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("数据详情", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.primary)
                                    Icon(
                                        Icons.Filled.ChevronRight,
                                        null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatMetric(overview?.optLong("totalDocs", -1) ?: -1, "公开文档", Modifier.weight(1f))
                                    StatDivider()
                                    StatMetric(overview?.optLong("weekNew", -1) ?: -1, "本周新增", Modifier.weight(1f))
                                    StatDivider()
                                    StatMetric(overview?.optLong("members", -1) ?: -1, "团队成员", Modifier.weight(1f))
                                    StatDivider()
                                    StatMetric(spaces.size.toLong(), "我的空间", Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    // 6) 最近文档（精修卡片：带文档类型微标、安全防护锁图标、清晰时间页脚）
                    if (recent.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "最近编辑",
                                actionLabel = "全部文档",
                                onAction = { openRoute("all-docs") }
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.kbItemEnter(7)
                            ) {
                                itemsIndexed(
                                    recent,
                                    key = { idx, d ->
                                        val sid = d.optLong("shareId", 0)
                                        val did = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)
                                        "rec_${sid}_${did}_$idx"
                                    }
                                ) { _, d ->
                                    val docId = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)
                                    val shareId = d.optLong("shareId", 0)
                                    val docTitle = d.str("title").ifBlank { "未命名文档" }
                                    val spaceName = d.str("spaceName").ifBlank { "协作空间" }
                                    val kindBadge = when (d.str("docType").uppercase()) {
                                        "MINDMAP" -> "导图"
                                        "FLOWCHART" -> "流程"
                                        "SHEET" -> "表格"
                                        else -> null
                                    }
                                    val protectedDoc = d.optBoolean("noCapture", false) ||
                                        d.optBoolean("noCopy", false) ||
                                        d.optBoolean("watermark", false)

                                    Surface(
                                        shape = RoundedCornerShape(15.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = cardBorder,
                                        modifier = Modifier
                                            .size(width = 194.dp, height = 122.dp)
                                            .kbPress(scaleDown = 0.97f) {
                                                openRoute("reader/$shareId/$docId?title=${android.net.Uri.encode(docTitle)}")
                                            }
                                    ) {
                                        Column(Modifier.fillMaxSize().padding(13.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Text(
                                                    spaceName,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .weight(1f, fill = false)
                                                        .background(
                                                            MaterialTheme.colorScheme.surfaceVariant,
                                                            RoundedCornerShape(6.dp)
                                                        )
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                                if (kindBadge != null) {
                                                    val kTone = kbTone(KbToneKind.Primary)
                                                    Text(
                                                        kindBadge,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = kTone.fg,
                                                        modifier = Modifier
                                                            .background(kTone.bg, RoundedCornerShape(5.dp))
                                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                                    )
                                                }
                                                Spacer(Modifier.weight(1f))
                                                if (protectedDoc) {
                                                    Icon(
                                                        Icons.Filled.Lock,
                                                        contentDescription = "已受保护",
                                                        tint = Color(0xFFD97706),
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                } else {
                                                    Icon(
                                                        Icons.Filled.Description,
                                                        contentDescription = null,
                                                        tint = KbTextDim.copy(alpha = 0.7f),
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                docTitle,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                lineHeight = 19.sp,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Spacer(Modifier.weight(1f))
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    formatDateTime(d.str("updatedAt")),
                                                    fontSize = 10.5.sp,
                                                    color = KbTextDim,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(
                                                    Icons.Filled.ChevronRight,
                                                    null,
                                                    tint = KbTextDim.copy(alpha = 0.7f),
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 7) 精选文章（杂志风排版）
                    if (articles.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "精选文章",
                                actionLabel = "查看全部",
                                onAction = { openRoute("discover") }
                            )
                            Spacer(Modifier.height(8.dp))
                            KbCard(
                                border = cardBorder,
                                modifier = Modifier.kbItemEnter(8),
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
                                                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
                                                .padding(horizontal = 14.dp, vertical = 13.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(
                                                Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                if (pinned || hot || category.isNotBlank()) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    ) {
                                                        if (pinned) {
                                                            MicroTag("置顶", KbToneKind.Orange)
                                                        } else if (hot) {
                                                            MicroTag("热门", KbToneKind.Red)
                                                        }
                                                        if (category.isNotBlank()) {
                                                            MicroTag(category, KbToneKind.Gray)
                                                        }
                                                    }
                                                }
                                                Text(
                                                    artTitle,
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    lineHeight = 20.sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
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
                                                        .width(88.dp)
                                                        .height(64.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                                        .border(
                                                            0.6.dp,
                                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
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

                    // 8) 我的空间（统一圆角方标 + 轻盈列表）
                    if (spaces.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "我的空间",
                                actionLabel = "全部空间",
                                onAction = { switchTab(1) }
                            )
                            Spacer(Modifier.height(8.dp))
                            KbCard(
                                border = cardBorder,
                                modifier = Modifier.kbItemEnter(9),
                            ) {
                                Column {
                                    spaces.take(5).forEachIndexed { idx, s ->
                                        if (idx > 0) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 62.dp, end = 14.dp)
                                                    .height(0.6.dp)
                                                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                            )
                                        }
                                        val spName = s.str("name").ifBlank { "未命名空间" }
                                        val typeCn = when (s.str("type").uppercase()) {
                                            "PUBLIC" -> "公开空间"
                                            "TEAM" -> "团队空间"
                                            "PERSONAL" -> "个人空间"
                                            else -> s.str("type").ifBlank { "共享空间" }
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
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.18f else 0.10f))
                                                    .border(
                                                        0.6.dp,
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                                        RoundedCornerShape(10.dp)
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    spName.take(1),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 15.sp
                                                )
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    spName,
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    "$typeCn · ${s.optLong("memberCount", 0)} 名成员",
                                                    fontSize = 11.5.sp,
                                                    color = KbTextDim,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Icon(
                                                Icons.Filled.ChevronRight,
                                                null,
                                                tint = KbTextDim.copy(alpha = 0.7f),
                                                modifier = Modifier.size(18.dp)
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

    annDetail?.let { a ->
        AlertDialog(
            onDismissRequest = { annDetail = null },
            title = {
                Text(
                    a.optString("title").ifBlank { "公告" },
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    a.optString("content").ifBlank { "（无正文）" },
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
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

private fun todayLabel(): String {
    val cal = java.util.Calendar.getInstance()
    val month = cal.get(java.util.Calendar.MONTH) + 1
    val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
    val week = when (cal.get(java.util.Calendar.DAY_OF_WEEK)) {
        java.util.Calendar.SUNDAY -> "周日"
        java.util.Calendar.MONDAY -> "周一"
        java.util.Calendar.TUESDAY -> "周二"
        java.util.Calendar.WEDNESDAY -> "周三"
        java.util.Calendar.THURSDAY -> "周四"
        java.util.Calendar.FRIDAY -> "周五"
        else -> "周六"
    }
    return "${month}月${day}日 · $week"
}

/**
 * 顶部层次头图 + 悬浮实体搜索/AI 胶囊栏：
 * 多段渐变 + 极淡几何光晕点阵，底部白色/深色高对比度实体搜索栏与下方画布自然过渡，
 * 消除原来单一纯蓝块的生硬感。
 */
@Composable
private fun AtmosphericHero(
    isDark: Boolean,
    subtitle: String,
    onAvatar: () -> Unit,
    onSearch: () -> Unit,
    onAi: () -> Unit,
    onClose: () -> Unit,
) {
    val me = TokenStore.info.value
    val heroName = me?.str("displayName").orEmpty().ifBlank {
        me?.str("username").orEmpty().ifBlank { "成员" }
    }
    val dateText = remember { todayLabel() }
    val gradColors = if (isDark) {
        listOf(Color(0xFF141B2D), Color(0xFF1B2A4A), Color(0xFF1E325C))
    } else {
        listOf(Color(0xFF0F3D91), Color(0xFF1668E8), Color(0xFF2884FF))
    }

    Box(
        Modifier
            .fillMaxWidth()
            .kbItemEnter(index = 0, fromBottom = -8)
    ) {
        // 渐变背景只覆到搜索栏中线，让实体白搜索条产生「跨越边界的景深悬浮感」
        Box(
            Modifier
                .fillMaxWidth()
                .matchParentSize()
                .padding(bottom = 22.dp)
                .clip(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))
                .background(Brush.linearGradient(gradColors))
        ) {
            Canvas(Modifier.matchParentSize()) {
                // 右上柔和极光环
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.12f),
                        radius = size.width * 0.48f
                    ),
                    radius = size.width * 0.48f,
                    center = Offset(size.width * 0.88f, size.height * 0.12f)
                )
                // 左下极淡装饰弧
                drawCircle(
                    color = Color.White.copy(alpha = 0.05f),
                    radius = size.height * 0.72f,
                    center = Offset(size.width * 0.10f, size.height * 1.05f),
                )
                // 右侧精致点阵纹理
                val dotColor = Color.White.copy(alpha = 0.10f)
                val startX = size.width * 0.56f
                val step = 18.dp.toPx()
                var x = startX
                while (x < size.width - 12.dp.toPx()) {
                    var y = 26.dp.toPx()
                    while (y < size.height - 16.dp.toPx()) {
                        drawCircle(dotColor, radius = 1.2.dp.toPx(), center = Offset(x, y))
                        y += step
                    }
                    x += step
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        dateText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.76f),
                        letterSpacing = 0.4.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${greet()}，$heroName",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        subtitle,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val avatarUrl = me?.str("avatar").orEmpty()
                Box(
                    Modifier
                        .size(42.dp)
                        .background(Color.White.copy(alpha = 0.18f), CircleShape)
                        .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                        .clip(CircleShape)
                        .kbPress(scaleDown = 0.92f, onClick = onAvatar),
                    contentAlignment = Alignment.Center
                ) {
                    KbAvatarContent(
                        url = avatarUrl,
                        fallbackText = heroName,
                        fontSize = 16.sp,
                        tint = Color.White,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.width(2.dp))
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "收起顶部工作栏",
                        tint = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 悬浮实体搜索 + AI 助手集成栏
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    0.8.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.7f else 0.55f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = if (isDark) 8.dp else 10.dp,
                        shape = RoundedCornerShape(16.dp),
                        ambientColor = Color.Black.copy(alpha = 0.14f),
                        spotColor = Color(0xFF0F3D91).copy(alpha = 0.18f)
                    )
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .kbPress(scaleDown = 0.99f, onClick = onSearch),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = KbTextDim,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "搜索文档、文章、标签…",
                            fontSize = 14.sp,
                            color = KbTextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        Modifier
                            .width(0.8.dp)
                            .height(20.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    )
                    Spacer(Modifier.width(6.dp))
                    Row(
                        Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        Color(0xFF4F46E5)
                                    )
                                )
                            )
                            .kbPress(scaleDown = 0.94f, onClick = onAi)
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = "AI 问答",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            "AI 助手",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

/** 核心双 Bento 动作卡：克制白卡 + 右下柔光微晕，有质感不刺眼 */
@Composable
private fun SpotlightBentoCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    isDark: Boolean,
    border: BorderStroke,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        modifier = modifier.kbPress(scaleDown = 0.97f, onClick = onClick)
    ) {
        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = if (isDark) 0.14f else 0.09f), Color.Transparent),
                        center = Offset(size.width * 0.95f, size.height * 0.92f),
                        radius = size.width * 0.62f
                    ),
                    radius = size.width * 0.62f,
                    center = Offset(size.width * 0.95f, size.height * 0.92f)
                )
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 13.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = if (isDark) 0.20f else 0.11f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Icon(
                        Icons.Filled.ChevronRight,
                        null,
                        tint = KbTextDim.copy(alpha = 0.65f),
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 极简 5 槽工具入口：统一中性浅灰方圆底 + 克制主墨色图标，避免彩虹色块堆砌 */
@Composable
private fun DockToolItem(
    label: String,
    icon: ImageVector,
    badge: String? = null,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 700f),
        label = "dockScale"
    )
    val boxBg = if (highlighted) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    }
    val iconTint = if (highlighted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Box(
                Modifier
                    .size(42.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(13.dp))
                    .background(boxBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            if (!badge.isNullOrBlank()) {
                Text(
                    badge,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .background(Color(0xFFEA580C), CircleShape)
                        .padding(horizontal = 4.5.dp, vertical = 0.5.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 展开后的分组工具面板：两列紧凑胶囊行，秩序感强且零色彩噪音 */
@Composable
private fun ToolCategoryGroup(
    heading: String,
    items: List<ToolEntry>,
    onOpen: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(
            heading,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = KbTextDim,
            letterSpacing = 0.3.sp,
            modifier = Modifier.padding(start = 2.dp)
        )
        items.chunked(2).forEach { pair ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { t ->
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .kbPress(scaleDown = 0.97f) { onOpen(t.route) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            t.icon,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                t.label,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                t.sub,
                                fontSize = 10.sp,
                                color = KbTextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** 克制提醒横幅：白卡 + 左侧细强调条，不再整块涂色 */
@Composable
private fun AccentNoticeBanner(
    icon: ImageVector,
    accentColor: Color,
    title: String,
    desc: String,
    border: BorderStroke,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        modifier = modifier
            .fillMaxWidth()
            .kbPress(scaleDown = 0.985f, onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .width(3.5.dp)
                    .height(30.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(accentColor)
            )
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(accentColor.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = accentColor, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    desc,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.Filled.ChevronRight, null, tint = KbTextDim, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun MicroTag(text: String, toneKind: KbToneKind) {
    val t = kbTone(toneKind)
    Text(
        text,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = t.fg,
        modifier = Modifier
            .background(t.bg, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.5.dp, vertical = 1.5.dp)
    )
}

@Composable
private fun StatMetric(num: Long, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (num >= 0) num.toString() else "—",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
        )
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, color = KbTextDim)
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .size(width = 0.8.dp, height = 22.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    )
}

@Composable
private fun SectionHeader(title: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(actionLabel, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                Icon(
                    Icons.Filled.ChevronRight,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
