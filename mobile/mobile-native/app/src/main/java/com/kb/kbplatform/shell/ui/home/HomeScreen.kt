/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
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
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbSkeletonHome
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.common.kbPress
import com.kb.kbplatform.shell.ui.misc.AppThemeState
import com.kb.kbplatform.shell.ui.misc.extractArticleCoverUrl
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

private data class SheetTool(
    val label: String,
    val desc: String,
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
 * 首页 · 极简杂志风编辑排版（2026-12-27 重构）：
 * 彻底去掉沉重的顶部纯色块与满屏多色卡片堆叠，遵循「中性画布 + 克制单强调色 + 清晰视觉焦点」：
 * - 无色块自然顶栏：日期眉标 + 粗体问候 + 内联统计摘要，右上角放「扫一扫」与头像；
 * - 干净的搜索与 AI 指令条；
 * - 5 个无外框悬浮单色高频键 + 底部抽屉收纳全部工具，主界面零杂乱；
 * - 边到边横向滑览「最近文档」纸张卡片；
 * - 「精选文章」首篇大图头条卡 + 极简列表，去掉花哨多色标签；
 * - 「协作空间」干净目录列表。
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
    var recent by remember { mutableStateOf(cachedHome?.recent ?: emptyList()) }
    var spaces by remember { mutableStateOf(cachedHome?.spaces ?: emptyList()) }
    var articles by remember { mutableStateOf(cachedHome?.articles ?: emptyList()) }
    var loading by remember { mutableStateOf(cachedHome == null) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }

    var showToolsSheet by remember { mutableStateOf(false) }
    var annDetail by remember { mutableStateOf<JSONObject?>(null) }

    val homeCtx = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hairline = BorderStroke(0.65.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.72f))

    var showSkeleton by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (!loading) { showSkeleton = false; return@LaunchedEffect }
        kotlinx.coroutines.delay(150)
        if (loading) showSkeleton = true
    }

    val sharePending by ShareInbox.pending.collectAsState()
    var draftCount by remember { mutableIntStateOf(0) }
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

    val me by TokenStore.info.collectAsState()
    val userName = me?.str("displayName").orEmpty().ifBlank {
        me?.str("username").orEmpty().ifBlank { "成员" }
    }
    val avatarUrl = me?.str("avatar").orEmpty()
    val dateLabel = remember { todayLabel() }
    val showCovers by AppThemeState.showCovers.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { if (!refreshing) refreshTick++ },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // 1) 无色块编辑风顶栏：留白充足，直接呈现日期、问候、内联数据、扫一扫与头像
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .kbItemEnter(0, fromBottom = -6)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    dateLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = KbTextDim,
                                    letterSpacing = 0.4.sp
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    "${greet()}，$userName",
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    letterSpacing = (-0.5).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            // 扫一扫入口：干净圆形线框按钮
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface,
                                border = hairline,
                                modifier = Modifier
                                    .size(38.dp)
                                    .kbPress(scaleDown = 0.92f) { openRoute("asset-scan") }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.QrCode2,
                                        contentDescription = "扫一扫",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            // 个人头像
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    .kbPress(scaleDown = 0.92f) { switchTab(3) },
                                contentAlignment = Alignment.Center
                            ) {
                                KbAvatarContent(
                                    url = avatarUrl,
                                    fallbackText = userName,
                                    fontSize = 15.sp,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        // 内联工作台概览（替代笨重的四格数据看板卡片）
                        val metaSummary = buildString {
                            val docs = overview?.optLong("totalDocs", -1L) ?: -1L
                            val weekNew = overview?.optLong("weekNew", -1L) ?: -1L
                            if (docs >= 0) append("$docs 篇文档")
                            if (weekNew >= 0) {
                                if (isNotEmpty()) append(" · ")
                                append("本周 +$weekNew")
                            }
                            if (spaces.isNotEmpty()) {
                                if (isNotEmpty()) append(" · ")
                                append("${spaces.size} 个空间")
                            }
                        }
                        if (metaSummary.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { openRoute("stats") }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    metaSummary,
                                    fontSize = 12.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                                )
                                Icon(
                                    Icons.Filled.ChevronRight,
                                    contentDescription = "数据详情",
                                    tint = KbTextDim,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        // 2) 极简指令搜索栏 + 克制单色 AI 按钮
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = hairline,
                            shadowElevation = if (isDark) 0.dp else 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .padding(start = 14.dp, end = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .kbPress(scaleDown = 0.99f) { openRoute("search") },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Filled.Search,
                                        contentDescription = null,
                                        tint = KbTextDim,
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Spacer(Modifier.width(9.dp))
                                    Text(
                                        "搜索文档、文章或标签…",
                                        fontSize = 14.sp,
                                        color = KbTextDim,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    Modifier
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.18f else 0.10f)
                                        )
                                        .kbPress(scaleDown = 0.94f) { openRoute("ai") }
                                        .padding(horizontal = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.AutoAwesome,
                                        contentDescription = "AI 问答",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        "AI 问答",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        // 3) 无外框 5 槽高频极简按键（直接呼吸在画布上，彻底摆脱套娃方框）
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MinimalActionKey(
                                label = "拍照建档",
                                icon = Icons.Filled.PhotoCamera,
                                border = hairline,
                                modifier = Modifier.weight(1f),
                                onClick = { openRoute("capture") }
                            )
                            MinimalActionKey(
                                label = "速记",
                                icon = Icons.Filled.EditNote,
                                border = hairline,
                                modifier = Modifier.weight(1f),
                                onClick = { openRoute("quick") }
                            )
                            MinimalActionKey(
                                label = "复习",
                                icon = Icons.Filled.Style,
                                badge = if (dueCards > 0) dueCards.coerceAtMost(99).toString() else null,
                                border = hairline,
                                modifier = Modifier.weight(1f),
                                onClick = { openRoute("cards") }
                            )
                            MinimalActionKey(
                                label = "私信",
                                icon = Icons.AutoMirrored.Filled.Chat,
                                border = hairline,
                                modifier = Modifier.weight(1f),
                                onClick = { openRoute("dm") }
                            )
                            MinimalActionKey(
                                label = "全部",
                                icon = Icons.Filled.Apps,
                                border = hairline,
                                modifier = Modifier.weight(1f),
                                onClick = { showToolsSheet = true }
                            )
                        }
                    }
                }

                if (loading) {
                    if (showSkeleton) {
                        item {
                            Box(Modifier.padding(horizontal = 20.dp)) { KbSkeletonHome() }
                        }
                    }
                } else if (error.isNotEmpty()) {
                    item {
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            KbError(error, onRetry = { refreshTick++ })
                        }
                    }
                } else {
                    // 4) 轻提示条（合并到一处紧凑区域，绝不堆厚重彩色横幅）
                    val hasInlineSignals = sharePending.isNotEmpty() || draftCount > 0 || announcement != null
                    if (hasInlineSignals) {
                        item {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .kbItemEnter(1),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (sharePending.isNotEmpty()) {
                                    WhisperStrip(
                                        icon = Icons.Filled.CloudUpload,
                                        tag = "待导入",
                                        text = "收到 ${sharePending.size} 个分享文件，点击存入知识库",
                                        border = hairline,
                                        onClick = { openRoute("share-import") }
                                    )
                                }
                                if (draftCount > 0) {
                                    WhisperStrip(
                                        icon = Icons.Filled.CloudUpload,
                                        tag = "草稿",
                                        text = "$draftCount 篇本地草稿待联网同步",
                                        border = hairline,
                                        onClick = { openRoute("drafts") }
                                    )
                                }
                                announcement?.let { a ->
                                    WhisperStrip(
                                        icon = Icons.Filled.Campaign,
                                        tag = "公告",
                                        text = a.str("title").ifBlank { a.str("content").ifBlank { "平台公告" } },
                                        border = hairline,
                                        onClick = { annDetail = a }
                                    )
                                }
                            }
                        }
                    }

                    // 5) 视觉焦点 #1：最近文档（边到边横滑纸张卡片，强排版层级）
                    if (recent.isNotEmpty()) {
                        item {
                            Column(Modifier.fillMaxWidth().kbItemEnter(2)) {
                                EditorialSectionHeader(
                                    title = "最近文档",
                                    action = "全部",
                                    onAction = { openRoute("all-docs") }
                                )
                                Spacer(Modifier.height(10.dp))
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(
                                        recent,
                                        key = { idx, d ->
                                            val sid = d.optLong("shareId", 0)
                                            val did = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)
                                            "rec_${sid}_${did}_$idx"
                                        }
                                    ) { _, d ->
                                        RecentDocPaperCard(
                                            doc = d,
                                            border = hairline,
                                            isDark = isDark,
                                            onClick = {
                                                val docId = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)
                                                val shareId = d.optLong("shareId", 0)
                                                val docTitle = d.str("title").ifBlank { "未命名文档" }
                                                openRoute("reader/$shareId/$docId?title=${android.net.Uri.encode(docTitle)}")
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6) 视觉焦点 #2：精选文章（首篇大图头条卡 + 极简列表，克制单色）
                    if (articles.isNotEmpty()) {
                        item {
                            val topList = articles.take(5)
                            val leadArt = topList.firstOrNull()
                            val leadCover = if (showCovers && leadArt != null) {
                                extractArticleCoverUrl(leadArt.str("content"))
                            } else null
                            var leadCoverFailed by remember(leadCover) { mutableStateOf(false) }
                            val showLeadCard = leadArt != null && !leadCover.isNullOrBlank() && !leadCoverFailed
                            val restArts = if (showLeadCard) topList.drop(1) else topList

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .kbItemEnter(3)
                            ) {
                                EditorialSectionHeader(
                                    title = "精选文章",
                                    action = "发现更多",
                                    onAction = { openRoute("discover") }
                                )
                                Spacer(Modifier.height(10.dp))

                                if (showLeadCard && leadArt != null) {
                                    LeadArticleCard(
                                        art = leadArt,
                                        coverUrl = leadCover!!,
                                        border = hairline,
                                        isDark = isDark,
                                        onCoverError = { leadCoverFailed = true },
                                        onClick = {
                                            val id = leadArt.optLong("id", 0)
                                            val t = leadArt.str("title").ifBlank { "未命名文章" }
                                            openRoute("post/$id?title=${android.net.Uri.encode(t)}")
                                        }
                                    )
                                    if (restArts.isNotEmpty()) Spacer(Modifier.height(10.dp))
                                }

                                if (restArts.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = hairline,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp)
                                    ) {
                                        Column {
                                            restArts.forEachIndexed { idx, art ->
                                                if (idx > 0) {
                                                    HorizontalDivider(
                                                        modifier = Modifier.padding(horizontal = 16.dp),
                                                        thickness = 0.5.dp,
                                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                                                    )
                                                }
                                                ArticleRowItem(
                                                    art = art,
                                                    showCovers = showCovers,
                                                    onClick = {
                                                        val id = art.optLong("id", 0)
                                                        val t = art.str("title").ifBlank { "未命名文章" }
                                                        openRoute("post/$id?title=${android.net.Uri.encode(t)}")
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 7) 协作空间（统一极简中性目录卡）
                    if (spaces.isNotEmpty()) {
                        item {
                            Column(Modifier.fillMaxWidth().kbItemEnter(4)) {
                                EditorialSectionHeader(
                                    title = "协作空间",
                                    action = "全部空间",
                                    onAction = { switchTab(1) }
                                )
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = hairline,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp)
                                ) {
                                    Column {
                                        spaces.take(5).forEachIndexed { idx, s ->
                                            if (idx > 0) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 64.dp, end = 16.dp),
                                                    thickness = 0.5.dp,
                                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                                                )
                                            }
                                            val spName = s.str("name").ifBlank { "未命名空间" }
                                            val typeUpper = s.str("type").uppercase()
                                            val typeCn = when (typeUpper) {
                                                "PUBLIC" -> "公开空间"
                                                "TEAM" -> "团队空间"
                                                "PERSONAL" -> "个人空间"
                                                else -> s.str("type").ifBlank { "共享空间" }
                                            }
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clickable { switchTab(1) }
                                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                val spIcon = when (typeUpper) {
                                                    "PERSONAL" -> Icons.Filled.Person
                                                    "PUBLIC" -> Icons.Filled.Public
                                                    else -> Icons.Filled.Folder
                                                }
                                                Box(
                                                    Modifier
                                                        .size(36.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        spIcon,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.size(18.dp)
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
                                                        "$typeCn · ${s.optLong("memberCount", 0)} 位成员",
                                                        fontSize = 12.sp,
                                                        color = KbTextDim,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Icon(
                                                    Icons.Filled.ChevronRight,
                                                    contentDescription = null,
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
    }

    // 全部工具抽屉：收纳低频与二级功能，保持首页常年干净克制
    if (showToolsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showToolsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            AllToolsSheetContent(
                onSelect = { route ->
                    showToolsSheet = false
                    openRoute(route)
                }
            )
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

/** 极简悬浮功能键：白底细边 + 纯墨色图标，不堆彩色贴纸 */
@Composable
private fun MinimalActionKey(
    label: String,
    icon: ImageVector,
    border: BorderStroke,
    badge: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 700f),
        label = "actionKeyScale"
    )
    Column(
        modifier.clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            onClick = onClick
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = border,
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = label,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            if (!badge.isNullOrBlank()) {
                Text(
                    badge,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .padding(horizontal = 5.dp, vertical = 0.5.dp)
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 极简提示条：单行、细边、克制单色标，不抢主体视觉 */
@Composable
private fun WhisperStrip(
    icon: ImageVector,
    tag: String,
    text: String,
    border: BorderStroke,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .kbPress(scaleDown = 0.99f, onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                tag,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = KbTextDim,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

/** 最近文档纸张卡片：宽裕内边距与干净排版层次 */
@Composable
private fun RecentDocPaperCard(
    doc: JSONObject,
    border: BorderStroke,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val docTitle = doc.str("title").ifBlank { "未命名文档" }
    val spaceName = doc.str("spaceName").ifBlank { "协作空间" }
    val kindLabel = when (doc.str("docType").uppercase()) {
        "MINDMAP" -> "思维导图"
        "FLOWCHART" -> "流程图"
        "SHEET" -> "表格"
        else -> null
    }
    val isProtected = doc.optBoolean("noCapture", false) ||
        doc.optBoolean("noCopy", false) ||
        doc.optBoolean("watermark", false)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        shadowElevation = if (isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .size(width = 220.dp, height = 136.dp)
            .kbPress(scaleDown = 0.97f, onClick = onClick)
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    buildString {
                        append(spaceName)
                        if (kindLabel != null) append(" · $kindLabel")
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = KbTextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (isProtected) Icons.Filled.Lock else Icons.Filled.Description,
                    contentDescription = null,
                    tint = KbTextDim.copy(alpha = 0.75f),
                    modifier = Modifier.size(14.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                docTitle,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 22.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.weight(1f))
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    formatDateTime(doc.str("updatedAt")),
                    fontSize = 11.sp,
                    color = KbTextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = KbTextDim.copy(alpha = 0.7f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/** 精选文章头条卡：整幅干净封面 + 杂志式标题与单行元信息，无多色徽章噪点 */
@Composable
private fun LeadArticleCard(
    art: JSONObject,
    coverUrl: String,
    border: BorderStroke,
    isDark: Boolean,
    onCoverError: () -> Unit,
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val title = art.str("title").ifBlank { "未命名文章" }
    val author = art.str("ownerName").ifBlank { "成员" }
    val category = art.str("category")
    val pinned = art.optBoolean("pinned", false)
    val hot = art.optBoolean("hot", false)
    val views = art.optInt("views", 0)
    val likes = art.optInt("likes", 0)

    val eyebrow = buildString {
        if (pinned) append("置顶")
        else if (hot) append("精选推荐")
        if (category.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(category)
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        shadowElevation = if (isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .kbPress(scaleDown = 0.985f, onClick = onClick)
    ) {
        Column {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(coverUrl).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(0f, -0.2f),
                onError = { onCoverError() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(166.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                if (eyebrow.isNotBlank()) {
                    Text(
                        eyebrow,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 0.3.sp
                    )
                    Spacer(Modifier.height(5.dp))
                }
                Text(
                    title,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 23.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "$author · ${formatDateTime(art.str("updatedAt"))}",
                        fontSize = 11.5.sp,
                        color = KbTextDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Filled.Visibility, null, tint = KbTextDim, modifier = Modifier.size(12.5.dp))
                        Text("$views", fontSize = 11.sp, color = KbTextDim)
                    }
                    if (likes > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(Icons.Filled.ThumbUp, null, tint = KbTextDim, modifier = Modifier.size(11.5.dp))
                            Text("$likes", fontSize = 11.sp, color = KbTextDim)
                        }
                    }
                }
            }
        }
    }
}

/** 精选文章列表项：单行克制眉标 + 干净标题 + 右侧圆角缩略图 */
@Composable
private fun ArticleRowItem(
    art: JSONObject,
    showCovers: Boolean,
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val title = art.str("title").ifBlank { "未命名文章" }
    val author = art.str("ownerName").ifBlank { "成员" }
    val category = art.str("category")
    val pinned = art.optBoolean("pinned", false)
    val views = art.optInt("views", 0)
    val likes = art.optInt("likes", 0)
    val coverUrl = if (showCovers) extractArticleCoverUrl(art.str("content")) else null
    var coverFailed by remember(coverUrl) { mutableStateOf(false) }
    val hasCover = !coverUrl.isNullOrBlank() && !coverFailed

    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pinned || category.isNotBlank()) {
                Text(
                    buildString {
                        if (pinned) append("置顶")
                        if (category.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(category)
                        }
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (pinned) MaterialTheme.colorScheme.primary else KbTextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "$author · ${formatDateTime(art.str("updatedAt"))}",
                    fontSize = 11.5.sp,
                    color = KbTextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Icons.Filled.Visibility, null, tint = KbTextDim, modifier = Modifier.size(12.dp))
                    Text("$views", fontSize = 10.5.sp, color = KbTextDim)
                }
                if (likes > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Filled.ThumbUp, null, tint = KbTextDim, modifier = Modifier.size(11.dp))
                        Text("$likes", fontSize = 10.5.sp, color = KbTextDim)
                    }
                }
            }
        }
        if (hasCover) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(coverUrl).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(0f, -0.2f),
                onError = { coverFailed = true },
                modifier = Modifier
                    .width(84.dp)
                    .height(62.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        }
    }
}

@Composable
private fun EditorialSectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (action != null && onAction != null) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(action, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = KbTextDim,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** 底部「全部工具」抽屉：中性极简双列网格，覆盖原首页全部 16 项能力 */
@Composable
private fun AllToolsSheetContent(onSelect: (String) -> Unit) {
    val groups = listOf(
        "创作与记录" to listOf(
            SheetTool("拍照建文档", "OCR 扫描转正文", Icons.Filled.PhotoCamera, "capture"),
            SheetTool("扫一扫", "登录与资产扫码", Icons.Filled.QrCode2, "asset-scan"),
            SheetTool("速记", "随时记录灵感", Icons.Filled.EditNote, "quick"),
            SheetTool("网页剪藏", "链接抓取建档", Icons.Filled.Link, "clip"),
        ),
        "阅读与沉淀" to listOf(
            SheetTool("我的文档", "全部空间文档", Icons.Filled.FolderOpen, "all-docs"),
            SheetTool("发现文章", "公开文章广场", Icons.Filled.Explore, "discover"),
            SheetTool("我的收藏", "星标与常用", Icons.Filled.Star, "favorites"),
            SheetTool("AI 问答", "知识库智能检索", Icons.Filled.AutoAwesome, "ai"),
        ),
        "协作与成长" to listOf(
            SheetTool("私信", "团队即时沟通", Icons.AutoMirrored.Filled.Chat, "dm"),
            SheetTool("邮箱", "站内收发邮件", Icons.Filled.Email, "mail"),
            SheetTool("复习卡片", "间隔重复记忆", Icons.Filled.Style, "cards"),
            SheetTool("学习计划", "每日清单与提醒", Icons.Filled.Checklist, "study-plans"),
            SheetTool("课程中心", "专题学习路径", Icons.AutoMirrored.Filled.MenuBook, "courses"),
            SheetTool("考试测评", "模拟与错题本", Icons.Filled.EmojiEvents, "exams"),
            SheetTool("自建题库", "个人录题与刷题", Icons.Filled.Quiz, "my-quiz"),
            SheetTool("软件库", "常用工具安装", Icons.Filled.Apps, "software"),
            SheetTool("我的数据", "活跃统计概览", Icons.Filled.Insights, "stats"),
            SheetTool("全局搜索", "跨库检索", Icons.Filled.Search, "search"),
        ),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            "全部功能",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        groups.forEach { (heading, items) ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    heading,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = KbTextDim
                )
                items.chunked(2).forEach { pair ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { t ->
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                    .kbPress(scaleDown = 0.97f) { onSelect(t.route) }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    t.icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        t.label,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        t.desc,
                                        fontSize = 11.sp,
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
    }
}
