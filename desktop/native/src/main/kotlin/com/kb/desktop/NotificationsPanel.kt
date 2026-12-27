package com.kb.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * 桌面端「通知中心」：
 * - 全部 / 未读 + 通知类型分组 + 关键词筛选
 * - 按类型着色的自绘矢量图标徽标 + 未读高亮条 + 点击已读并直达文章
 * - SWR 缓存 + 分页加载更多 + 全部已读 + 删除
 */

private val NotiPageBg = Color(0xFFF8F9FC)

private enum class NotiCat(val label: String) {
    ALL("全部类型"),
    COMMENT("评论回复"),
    MENTION("提及提醒"),
    INTERACT("点赞与订阅"),
    SYSTEM("审核与系统"),
}

private enum class NotiGlyph { CHAT, AT, THUMB, DOC, SHIELD, BELL }

private data class NotiMeta(val label: String, val accent: Color, val glyph: NotiGlyph, val cat: NotiCat)

private fun notiMeta(type: String): NotiMeta = when (type) {
    "COMMENT_MENTION" -> NotiMeta("评论中提到了你", Color(0xFF7C3AED), NotiGlyph.AT, NotiCat.MENTION)
    "DOC_MENTION" -> NotiMeta("文档里提到了你", Color(0xFF7C3AED), NotiGlyph.AT, NotiCat.MENTION)
    "COMMENT_REPLY" -> NotiMeta("回复了你的评论", Color(0xFF2563EB), NotiGlyph.CHAT, NotiCat.COMMENT)
    "COMMENT" -> NotiMeta("新评论", Color(0xFF2563EB), NotiGlyph.CHAT, NotiCat.COMMENT)
    "LIKE" -> NotiMeta("点赞了你", Color(0xFFE11D48), NotiGlyph.THUMB, NotiCat.INTERACT)
    "DOC_UPDATE" -> NotiMeta("订阅文档有更新", Color(0xFF0EA5E9), NotiGlyph.DOC, NotiCat.INTERACT)
    "REVIEW" -> NotiMeta("内容审核", Color(0xFFD97706), NotiGlyph.SHIELD, NotiCat.SYSTEM)
    "REVIEW_SUBMIT" -> NotiMeta("审核提交", Color(0xFFD97706), NotiGlyph.SHIELD, NotiCat.SYSTEM)
    "AVATAR_REVIEW_SUBMIT" -> NotiMeta("头像审核提交", Color(0xFFD97706), NotiGlyph.SHIELD, NotiCat.SYSTEM)
    "CERTIFICATE" -> NotiMeta("获得结业证书", Color(0xFF059669), NotiGlyph.BELL, NotiCat.SYSTEM)
    "SECURITY_ALERT" -> NotiMeta("安全提醒", Color(0xFFDC2626), NotiGlyph.SHIELD, NotiCat.SYSTEM)
    else -> NotiMeta(type.ifBlank { "系统通知" }, Color(0xFF475569), NotiGlyph.BELL, NotiCat.SYSTEM)
}

private data class NotiSnap(
    val items: List<ApiClient.NotiItem>,
    val unreadTotal: Int,
    val hasMore: Boolean,
)

@Composable
fun NotificationsPanel(
    session: Session,
    onOpenDoc: (Long) -> Unit = {},
    onUnreadChanged: (Int) -> Unit = {},
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val pageSize = 30
    val cachedSnap = remember(session.server, session.token) { SwrCache.get<NotiSnap>(session, "noti") }
    var items by remember(session.server, session.token) { mutableStateOf(cachedSnap?.items ?: emptyList()) }
    var loading by remember(session.server, session.token) { mutableStateOf(cachedSnap == null) }
    var loadingMore by remember(session.server, session.token) { mutableStateOf(false) }
    var hasMore by remember(session.server, session.token) { mutableStateOf(cachedSnap?.hasMore ?: false) }
    var nextPage by remember(session.server, session.token) { mutableStateOf(if (cachedSnap != null) 1 else 0) }
    var unreadTotal by remember(session.server, session.token) { mutableStateOf(cachedSnap?.unreadTotal ?: 0) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var moreMsg by remember(session.server, session.token) { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }

    var onlyUnread by remember(session.server, session.token) { mutableStateOf(false) }
    var cat by remember(session.server, session.token) { mutableStateOf(NotiCat.ALL) }
    var kw by remember(session.server, session.token) { mutableStateOf("") }

    fun report() {
        onUnreadChanged(unreadTotal)
        SwrCache.put(session, "noti", NotiSnap(items, unreadTotal, hasMore))
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = items.isEmpty()
        err = null
        moreMsg = ""
        try {
            val firstJob = async { api.notifications(session.token, page = 0, size = pageSize) }
            val unreadJob = async { runCatching { api.unreadNotifications(session.token) }.getOrNull() }
            val first = firstJob.await()
            items = first
            nextPage = 1
            hasMore = first.size >= pageSize
            unreadTotal = unreadJob.await() ?: first.count { !it.read }
            report()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (items.isEmpty()) err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        if (loadingMore || !hasMore) return
        loadingMore = true
        moreMsg = ""
        scope.launch {
            try {
                val more = api.notifications(session.token, page = nextPage, size = pageSize)
                val known = items.map { it.id }.toSet()
                items = items + more.filter { it.id !in known }
                nextPage += 1
                hasMore = more.size >= pageSize
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                moreMsg = e.message ?: "加载失败"
            } finally {
                loadingMore = false
            }
        }
    }

    val shown = remember(items, onlyUnread, cat, kw) {
        val q = kw.trim().lowercase()
        items.filter { n ->
            val rOk = !onlyUnread || !n.read
            val cOk = cat == NotiCat.ALL || notiMeta(n.type).cat == cat
            val kOk = q.isEmpty() ||
                n.summary.lowercase().contains(q) ||
                n.actor.lowercase().contains(q) ||
                notiMeta(n.type).label.lowercase().contains(q)
            rOk && cOk && kOk
        }
    }

    Box(Modifier.fillMaxSize().background(NotiPageBg), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 960.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            // 顶部标题栏
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("通知中心", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                        if (unreadTotal > 0) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFFFEF3C7))
                                    .border(0.8.dp, Color(0xFFF59E0B).copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    "$unreadTotal 条未读",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFB45309),
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                        } else if (!loading && items.isNotEmpty()) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFFECFDF5))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("已全部已读", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFF059669))
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text("评论回复、@ 提及、点赞订阅与系统审核动态集中在此查看", fontSize = 11.5.sp, color = KbTextSub)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (unreadTotal > 0) {
                        KbGhostAction("✓ 全部已读") {
                            scope.launch {
                                runCatching { api.markAllNotificationsRead(session.token) }
                                items = items.map { it.copy(read = true) }
                                unreadTotal = 0
                                report()
                            }
                        }
                    }
                    KbGhostAction("↻ 刷新") { tick++ }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 筛选工具条
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    NotiPill("全部 (${items.size})", !onlyUnread) { onlyUnread = false }
                    NotiPill("仅未读 ($unreadTotal)", onlyUnread) { onlyUnread = true }
                    Box(Modifier.width(1.dp).height(16.dp).background(KbBorder))
                    for (c in NotiCat.entries) {
                        NotiPill(c.label, cat == c) { cat = c }
                    }
                }
                SearchBox(kw, { kw = it }, Modifier.width(190.dp), placeholder = "搜索摘要或触发人")
            }

            Spacer(Modifier.height(12.dp))

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading && items.isEmpty() -> KbSkeletonList(rows = 6)
                    err != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            KbEmptyState(glyph = "!", title = "通知加载失败", desc = err ?: "")
                            Spacer(Modifier.height(10.dp))
                            KbPrimaryAction("重试") { tick++ }
                        }
                    }
                    items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        KbEmptyState(
                            glyph = "✓",
                            title = "暂无通知",
                            desc = "有人评论、回复、点赞或 @ 你时会第一时间出现在这里",
                        )
                    }
                    shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        KbEmptyState(
                            glyph = "?",
                            title = if (onlyUnread) "没有未读通知" else "没有匹配的通知",
                            desc = "试试切换「全部」或清空筛选关键词",
                        )
                    }
                    else -> {
                        val listState = rememberLazyListState()
                        Box(Modifier.fillMaxSize()) {
                            LazyColumn(
                                Modifier.fillMaxSize().padding(end = 10.dp),
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 18.dp),
                            ) {
                                items(shown, key = { it.id }) { n ->
                                    NotiRowCard(
                                        n = n,
                                        onOpen = {
                                            if (!n.read) {
                                                items = items.map { if (it.id == n.id) it.copy(read = true) else it }
                                                unreadTotal = (unreadTotal - 1).coerceAtLeast(0)
                                                report()
                                                scope.launch { runCatching { api.markNotificationRead(session.token, n.id) } }
                                            }
                                            val docId = n.docId
                                            if (docId != null && n.shareId == null) onOpenDoc(docId)
                                        },
                                        onDelete = {
                                            items = items.filterNot { it.id == n.id }
                                            if (!n.read) unreadTotal = (unreadTotal - 1).coerceAtLeast(0)
                                            report()
                                            scope.launch { runCatching { api.deleteNotification(session.token, n.id) } }
                                        },
                                    )
                                }
                                if (hasMore || loadingMore || moreMsg.isNotEmpty()) {
                                    item {
                                        Column(
                                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            if (moreMsg.isNotEmpty()) {
                                                Text(moreMsg, fontSize = 11.5.sp, color = Color(0xFFDC2626))
                                                Spacer(Modifier.height(6.dp))
                                            }
                                            if (loadingMore) {
                                                Text("加载更多通知…", fontSize = 12.sp, color = KbTextSub)
                                            } else if (hasMore) {
                                                TextButton(onClick = { loadMore() }) {
                                                    Text("加载更多（当前已载入 ${items.size} 条）", fontSize = 12.5.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(listState),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(vertical = 4.dp),
                                style = defaultScrollbarStyle().copy(
                                    thickness = 6.dp,
                                    unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.30f),
                                    hoverColor = Color(0xFF475569).copy(alpha = 0.60f),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotiRowCard(
    n: ApiClient.NotiItem,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val meta = remember(n.type) { notiMeta(n.type) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val canJump = n.docId != null && n.shareId == null

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(
                when {
                    !n.read && hovered -> Color(0xFFEEF4FF)
                    !n.read -> Color(0xFFF6F9FF)
                    hovered -> Color(0xFFFAFBFD)
                    else -> Color.White
                }
            )
            .border(
                if (!n.read || hovered) 1.2.dp else 1.dp,
                when {
                    !n.read -> KbPrimary.copy(alpha = 0.32f)
                    hovered -> KbCardBorderHover
                    else -> KbBorder
                },
                RoundedCornerShape(13.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onOpen)
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧彩色矢量图标徽标 + 未读红点
        Box(Modifier.size(38.dp)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(11.dp))
                    .background(meta.accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                NotiVectorIcon(meta.glyph, meta.accent, Modifier.size(18.dp))
            }
            if (!n.read) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(KbPrimary)
                        .border(1.5.dp, Color.White, CircleShape),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        SelectionContainer(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(meta.accent.copy(alpha = 0.11f))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    ) {
                        Text(meta.label, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = meta.accent)
                    }
                    if (n.actor.isNotBlank()) {
                        Text(n.actor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        n.createdAt.replace('T', ' ').take(16),
                        fontSize = 11.sp,
                        color = KbTextSub,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    n.summary.ifBlank { "（无摘要）" },
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    fontWeight = if (n.read) FontWeight.Normal else FontWeight.Medium,
                    color = KbTextMain,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (canJump) {
                    Spacer(Modifier.height(4.dp))
                    Text("点击查看关联文章 →", fontSize = 11.sp, color = KbPrimary, fontWeight = FontWeight.Medium)
                }
            }
        }

        Spacer(Modifier.width(10.dp))
        TextButton(
            onClick = onDelete,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text("删除", fontSize = 11.5.sp, color = if (hovered) Color(0xFFDC2626) else KbTextSub)
        }
    }
}

@Composable
private fun NotiPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(
                when {
                    selected -> KbSidebarSelected
                    hovered -> Color(0xFFF3F4F6)
                    else -> Color.Transparent
                }
            )
            .border(
                0.8.dp,
                if (selected) KbPrimary.copy(alpha = 0.45f) else Color.Transparent,
                RoundedCornerShape(7.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) KbPrimary else KbTextSub,
        )
    }
}

@Composable
private fun NotiVectorIcon(glyph: NotiGlyph, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = (w * 0.10f).coerceAtLeast(1.3f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            NotiGlyph.CHAT -> {
                val p = Path().apply {
                    moveTo(w * 0.18f, h * 0.20f)
                    lineTo(w * 0.82f, h * 0.20f)
                    lineTo(w * 0.82f, h * 0.66f)
                    lineTo(w * 0.44f, h * 0.66f)
                    lineTo(w * 0.26f, h * 0.82f)
                    lineTo(w * 0.26f, h * 0.66f)
                    lineTo(w * 0.18f, h * 0.66f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            NotiGlyph.AT -> {
                drawCircle(tint, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 305f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.14f),
                    size = Size(w * 0.72f, h * 0.72f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.66f, h * 0.36f), Offset(w * 0.66f, h * 0.62f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            NotiGlyph.THUMB -> {
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.48f)
                    lineTo(w * 0.36f, h * 0.48f)
                    lineTo(w * 0.46f, h * 0.18f)
                    lineTo(w * 0.56f, h * 0.18f)
                    lineTo(w * 0.52f, h * 0.42f)
                    lineTo(w * 0.80f, h * 0.42f)
                    lineTo(w * 0.73f, h * 0.80f)
                    lineTo(w * 0.22f, h * 0.80f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            NotiGlyph.DOC -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.20f, h * 0.14f),
                    size = Size(w * 0.60f, h * 0.72f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.34f, h * 0.38f), Offset(w * 0.66f, h * 0.38f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.34f, h * 0.56f), Offset(w * 0.66f, h * 0.56f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            NotiGlyph.SHIELD -> {
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.80f, h * 0.26f)
                    lineTo(w * 0.76f, h * 0.58f)
                    quadraticTo(w * 0.68f, h * 0.76f, w * 0.50f, h * 0.86f)
                    quadraticTo(w * 0.32f, h * 0.76f, w * 0.24f, h * 0.58f)
                    lineTo(w * 0.20f, h * 0.26f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            NotiGlyph.BELL -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.66f)
                    lineTo(w * 0.28f, h * 0.42f)
                    quadraticTo(w * 0.30f, h * 0.20f, w * 0.50f, h * 0.20f)
                    quadraticTo(w * 0.70f, h * 0.20f, w * 0.72f, h * 0.42f)
                    lineTo(w * 0.76f, h * 0.66f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.42f, h * 0.78f), Offset(w * 0.58f, h * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
            }
        }
    }
}
