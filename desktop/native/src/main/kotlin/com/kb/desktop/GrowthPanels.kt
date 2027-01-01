package com.kb.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 桌面端「学习成长」三件套：
 * - [RankingPanel]：积分排行榜（我的名次卡 + 前三领奖台 + 相对进度榜单 + 本人高亮）
 * - [BadgesPanel] ：荣誉徽章墙（解锁进度总览 + 状态筛选 + 响应式多列卡片网格 + 一键佩戴/卸下）
 * - [PointsPanel] ：积分明细账单（余额/收支概览 KPI + 收支/类型筛选 + 流水列表）
 */

private val GrowthPageBg = Color(0xFFF8F9FC)
private val GrowthGold = Color(0xFFD97706)
private val GrowthSilver = Color(0xFF64748B)
private val GrowthBronze = Color(0xFFB45309)
private val GrowthGreen = Color(0xFF059669)
private val GrowthRed = Color(0xFFDC2626)

private val GROWTH_AVATAR_PALETTE = listOf(
    Color(0xFF4F46E5), Color(0xFF0EA5E9), Color(0xFF10B981),
    Color(0xFFF59E0B), Color(0xFF8B5CF6), Color(0xFFEC4899),
)

private fun growthAvatarColor(seed: String): Color {
    var h = 0
    for (c in seed) h = h * 31 + c.code
    return GROWTH_AVATAR_PALETTE[Math.floorMod(h, GROWTH_AVATAR_PALETTE.size)]
}

// =========================================================================
//  1. 积分排行榜
// =========================================================================

@Composable
fun RankingPanel(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val cachedRank = remember(session.server, session.token) { SwrCache.get<ApiClient.RankingData>(session, "ranking") }
    var data by remember(session.server, session.token) { mutableStateOf(cachedRank) }
    var loading by remember(session.server, session.token) { mutableStateOf(cachedRank == null) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }

    LaunchedEffect(session.server, session.token, tick) {
        loading = data == null
        err = null
        try {
            val fresh = api.pointsRanking(session.token)
            data = fresh
            SwrCache.put(session, "ranking", fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (data == null) err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(GrowthPageBg)
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("积分排行榜", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                Spacer(Modifier.height(2.dp))
                Text("实时汇总站内发文、学习与互动积分，展示前 20 名", fontSize = 11.5.sp, color = KbTextSub)
            }
            KbGhostAction("↻ 刷新") { tick++ }
        }

        Spacer(Modifier.height(14.dp))

        val d = data
        when {
            loading -> KbSkeletonList(rows = 7)
            err != null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    KbEmptyState(glyph = "!", title = "排行榜加载失败", desc = err ?: "")
                    Spacer(Modifier.height(10.dp))
                    KbPrimaryAction("重试") { tick++ }
                }
            }
            d == null || d.top.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                KbEmptyState(glyph = "★", title = "暂无排行数据", desc = "参与发文、评论、签到和学习即可获得积分")
            }
            else -> {
                val maxPts = (d.top.firstOrNull()?.points ?: 1L).coerceAtLeast(1L)
                val beatPct = if (d.total > 1 && d.myRank > 0) {
                    (((d.total - d.myRank).coerceAtLeast(0L) * 100) / d.total).toInt()
                } else 0
                val prevRankPts = if (d.myRank > 1) d.top.firstOrNull { it.rank == d.myRank - 1 }?.points else null
                val gapToAbove = if (prevRankPts != null && prevRankPts > d.myPoints) prevRankPts - d.myPoints else null

                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 18.dp),
                ) {
                    // 我的战绩总览横幅
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFFEEF2FF), Color(0xFFF5F3FF), Color.White)
                                    )
                                )
                                .border(1.dp, KbPrimary.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(KbIconGradient(KbTileViolet.first, KbTileViolet.second)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    session.username.take(1).uppercase().ifBlank { "我" },
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(session.username, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(KbPrimary.copy(alpha = 0.12f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            if (d.myRank > 0) "当前第 ${d.myRank} 名" else "暂未上榜",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KbPrimary,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    buildString {
                                        append("共 ${d.total} 位成员参与排行")
                                        if (beatPct > 0) append(" · 领先 $beatPct% 的成员")
                                        if (gapToAbove != null) append(" · 距前一名还差 $gapToAbove 分")
                                    },
                                    fontSize = 11.5.sp,
                                    color = KbTextSub,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("我的积分", fontSize = 10.5.sp, color = KbTextSub)
                                Text(
                                    "${d.myPoints}",
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KbPrimary,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                        }
                    }

                    // 前三领奖台
                    val podium = d.top.take(3)
                    if (podium.isNotEmpty()) {
                        item {
                            val ordered = when (podium.size) {
                                3 -> listOf(podium[1], podium[0], podium[2]) // 2 - 1 - 3 经典领奖台排布
                                2 -> listOf(podium[0], podium[1])
                                else -> podium
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                for (r in ordered) {
                                    PodiumCard(
                                        row = r,
                                        isMe = r.username.equals(session.username, ignoreCase = true),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    // 完整榜单（从第 1 或第 4 开始：如果不足 4 人也展示完整对照）
                    val rest = if (d.top.size > 3) d.top.drop(3) else emptyList()
                    if (rest.isNotEmpty()) {
                        item {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .border(1.dp, KbBorder, RoundedCornerShape(14.dp)),
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFFFAFBFD))
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("名次", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(56.dp))
                                    Text("成员", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.weight(1.4f))
                                    Text("与榜首对比", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.weight(1.4f))
                                    Text("积分", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, textAlign = TextAlign.End, modifier = Modifier.width(78.dp))
                                }
                                HorizontalDivider(color = KbBorder)
                                rest.forEachIndexed { idx, r ->
                                    val isMe = r.username.equals(session.username, ignoreCase = true)
                                    val ratio = (r.points.toFloat() / maxPts.toFloat()).coerceIn(0.04f, 1f)
                                    val name = r.displayName.ifBlank { r.username }
                                    val avColor = growthAvatarColor(r.username)
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(if (isMe) Color(0xFFF5F7FF) else Color.White)
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(Modifier.width(56.dp)) {
                                            Text(
                                                "#${r.rank}",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isMe) KbPrimary else KbTextSub,
                                                style = TextStyle(fontFeatureSettings = "tnum"),
                                            )
                                        }
                                        Row(Modifier.weight(1.4f), verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(avColor.copy(alpha = 0.14f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(name.take(1).uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = avColor)
                                            }
                                            Spacer(Modifier.width(9.dp))
                                            Text(
                                                name,
                                                fontSize = 13.sp,
                                                fontWeight = if (isMe) FontWeight.SemiBold else FontWeight.Medium,
                                                color = KbTextMain,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (isMe) {
                                                Spacer(Modifier.width(6.dp))
                                                Box(
                                                    Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(KbPrimary)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                ) { Text("我", fontSize = 9.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold) }
                                            }
                                        }
                                        Box(
                                            Modifier
                                                .weight(1.4f)
                                                .padding(end = 14.dp)
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(Color(0xFFEEF0F4)),
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(ratio)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(if (isMe) KbPrimary else KbPrimary.copy(alpha = 0.45f)),
                                            )
                                        }
                                        Text(
                                            "${r.points}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isMe) KbPrimary else KbTextMain,
                                            textAlign = TextAlign.End,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                            modifier = Modifier.width(78.dp),
                                        )
                                    }
                                    if (idx < rest.lastIndex) {
                                        HorizontalDivider(color = Color(0xFFF1F5F9))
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
private fun PodiumCard(row: ApiClient.RankRow, isMe: Boolean, modifier: Modifier = Modifier) {
    val isFirst = row.rank == 1
    val accent = when (row.rank) {
        1 -> GrowthGold
        2 -> GrowthSilver
        else -> GrowthBronze
    }
    val softBg = when (row.rank) {
        1 -> Color(0xFFFFFBEB)
        2 -> Color(0xFFF8FAFC)
        else -> Color(0xFFFFF7ED)
    }
    val rankLabel = when (row.rank) {
        1 -> "第 1 名 · 榜首"
        2 -> "第 2 名"
        else -> "第 3 名"
    }
    val name = row.displayName.ifBlank { row.username }

    Column(
        modifier
            .padding(top = if (isFirst) 0.dp else 14.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(
                if (isFirst || isMe) 1.4.dp else 1.dp,
                if (isFirst) accent.copy(alpha = 0.55f) else if (isMe) KbPrimary.copy(alpha = 0.5f) else KbBorder,
                RoundedCornerShape(16.dp),
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 顶部柔和色带
        Row(
            Modifier
                .fillMaxWidth()
                .background(softBg)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GrowthVectorIcon(GrowthGlyph.CROWN, accent, Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(rankLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = accent)
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (isFirst) 18.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(if (isFirst) 48.dp else 40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f))
                    .border(1.5.dp, accent.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name.take(1).uppercase(),
                    fontSize = if (isFirst) 19.sp else 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    name,
                    fontSize = if (isFirst) 14.5.sp else 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isMe) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(KbPrimary)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) { Text("我", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.SemiBold) }
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(
                "${row.points} 分",
                fontSize = if (isFirst) 18.sp else 15.5.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

// =========================================================================
//  2. 荣誉徽章墙（六边形渐变勋章 + 佩戴展架 + 等级/状态筛选 + 最多佩戴 3 枚）
// =========================================================================

private enum class BadgeFilter(val label: String) {
    ALL("全部"), EARNED("已获得"), LOCKED("未解锁"), WORN("佩戴中")
}

private val BADGE_TIERS = listOf("入门", "进阶", "高级", "荣誉")

@Composable
fun BadgesPanel(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val cachedWall = remember(session.server, session.token) { SwrCache.get<ApiClient.BadgeWall>(session, "badges") }
    var wall by remember(session.server, session.token) { mutableStateOf(cachedWall) }
    var loading by remember(session.server, session.token) { mutableStateOf(cachedWall == null) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf(BadgeFilter.ALL) }
    var tierFilter by remember { mutableStateOf("") }
    var wearingId by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2400)
            toast = null
        }
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = wall == null
        err = null
        try {
            val fresh = api.badgeWall(session.token)
            wall = fresh
            SwrCache.put(session, "badges", fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (wall == null) err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun toggleWear(badge: ApiClient.BadgeRow) {
        if (!badge.earned || wearingId != null) return
        val curWorn = wall?.badges?.count { it.worn } ?: 0
        if (!badge.worn && curWorn >= 3) {
            toast = ("最多同时佩戴 3 枚勋章，请先卸下一枚" to true)
            return
        }
        wearingId = badge.id
        scope.launch {
            try {
                val wornList = api.wearBadge(session.token, badge.id).toSet()
                wall = wall?.let { w ->
                    val next = w.copy(badges = w.badges.map { it.copy(worn = it.id in wornList) })
                    SwrCache.put(session, "badges", next)
                    next
                }
                toast = (if (badge.id in wornList) "已佩戴「${badge.name}」" else "已卸下「${badge.name}」") to false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast = (e.message ?: "操作失败") to true
            } finally {
                wearingId = null
            }
        }
    }

    Box(Modifier.fillMaxSize().background(GrowthPageBg)) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("荣誉徽章墙", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                    Spacer(Modifier.height(2.dp))
                    Text("勋章由发文、获赞、积分与粉丝数据实时解锁，最多同时佩戴 3 枚展示在个人名片", fontSize = 11.5.sp, color = KbTextSub)
                }
                KbGhostAction("↻ 刷新") { tick++ }
            }

            Spacer(Modifier.height(14.dp))

            val w = wall
            when {
                loading -> KbSkeletonList(rows = 6)
                err != null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        KbEmptyState(glyph = "!", title = "徽章墙加载失败", desc = err ?: "")
                        Spacer(Modifier.height(10.dp))
                        KbPrimaryAction("重试") { tick++ }
                    }
                }
                w == null || w.badges.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    KbEmptyState(glyph = "★", title = "还没有徽章定义")
                }
                else -> {
                    val wornBadges = remember(w.badges) { w.badges.filter { it.worn } }
                    val wornCount = wornBadges.size
                    val pctInt = if (w.total > 0) ((w.earned * 100) / w.total).coerceIn(0, 100) else 0
                    val ratio by animateFloatAsState(
                        targetValue = if (w.total > 0) (w.earned.toFloat() / w.total.toFloat()).coerceIn(0f, 1f) else 0f,
                        animationSpec = tween(320),
                        label = "badge-progress",
                    )

                    // 顶部荣誉总览横幅 + 3 格当前佩戴展架
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFFEEF2FF), Color(0xFFF8FAFF), Color.White)
                                )
                            )
                            .border(1.dp, KbPrimary.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "${w.earned}",
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KbPrimary,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                                Text(
                                    "/ ${w.total} 枚已解锁",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = KbTextSub,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(KbPrimary.copy(alpha = 0.12f))
                                        .padding(horizontal = 9.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        "完成度 $pctInt%",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = KbPrimary,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth(0.88f)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFFE5EAF5)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(ratio)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Brush.horizontalGradient(listOf(KbPrimary, GrowthGreen))),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (w.earned >= w.total) "恭喜！已解锁全部荣誉勋章" else "再解锁 ${w.total - w.earned} 枚即可集齐全套勋章",
                                fontSize = 11.sp,
                                color = KbTextSub,
                            )
                        }

                        // 右侧 3 格佩戴展架
                        Column(
                            Modifier
                                .widthIn(min = 236.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(13.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("正在佩戴", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "$wornCount / 3",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KbPrimary,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (slotIdx in 0 until 3) {
                                    val sb = wornBadges.getOrNull(slotIdx)
                                    Column(
                                        Modifier
                                            .width(68.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (sb != null) Color(0xFFF8FAFF) else Color(0xFFF9FAFB))
                                            .border(
                                                1.dp,
                                                if (sb != null) KbPrimary.copy(alpha = 0.28f) else KbBorder,
                                                RoundedCornerShape(10.dp),
                                            )
                                            .then(
                                                if (sb != null) {
                                                    Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { toggleWear(sb) }
                                                } else Modifier
                                            )
                                            .padding(vertical = 7.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        if (sb != null) {
                                            HexMedalBadge(
                                                badge = sb,
                                                earned = true,
                                                size = 34.dp,
                                                showLock = false,
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                sb.name,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = KbTextMain,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        } else {
                                            Box(
                                                Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFEEF2F7)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text("+", fontSize = 15.sp, color = KbTextSub)
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text("空位", fontSize = 10.sp, color = KbTextSub)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // 状态 + 等级双筛选栏
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (f in BadgeFilter.entries) {
                            val count = when (f) {
                                BadgeFilter.ALL -> w.total
                                BadgeFilter.EARNED -> w.earned
                                BadgeFilter.LOCKED -> (w.total - w.earned).coerceAtLeast(0)
                                BadgeFilter.WORN -> wornCount
                            }
                            GrowthPillChip("${f.label} ($count)", filter == f) { filter = f }
                        }
                        Box(Modifier.width(1.dp).height(16.dp).background(KbBorder))
                        GrowthPillChip("全等级", tierFilter.isEmpty()) { tierFilter = "" }
                        for (t in BADGE_TIERS) {
                            GrowthPillChip(t, tierFilter == t) {
                                tierFilter = if (tierFilter == t) "" else t
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    val shown = remember(w.badges, filter, tierFilter) {
                        var filtered = when (filter) {
                            BadgeFilter.ALL -> w.badges
                            BadgeFilter.EARNED -> w.badges.filter { it.earned }
                            BadgeFilter.LOCKED -> w.badges.filter { !it.earned }
                            BadgeFilter.WORN -> w.badges.filter { it.worn }
                        }
                        if (tierFilter.isNotEmpty()) {
                            filtered = filtered.filter { it.tier == tierFilter }
                        }
                        val tierOrder = mapOf("入门" to 0, "进阶" to 1, "高级" to 2, "荣誉" to 3)
                        filtered.sortedWith(
                            compareByDescending<ApiClient.BadgeRow> { it.worn }
                                .thenByDescending { it.earned }
                                .thenBy { tierOrder[it.tier] ?: 9 }
                                .thenByDescending { it.progress }
                        )
                    }

                    if (shown.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            KbEmptyState(glyph = "★", title = "该筛选条件下暂无徽章", desc = "切换「全部」查看全部勋章进度")
                        }
                    } else {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                            val cols = when {
                                maxWidth >= 1040.dp -> 4
                                maxWidth >= 740.dp -> 3
                                maxWidth >= 460.dp -> 2
                                else -> 1
                            }
                            val rows = remember(shown, cols) { shown.chunked(cols) }
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(bottom = 18.dp),
                            ) {
                                items(rows, key = { r -> r.joinToString("|") { it.id } }) { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        for (b in row) {
                                            BadgeGalleryCard(
                                                badge = b,
                                                wornFull = wornCount >= 3,
                                                busy = wearingId == b.id,
                                                modifier = Modifier.weight(1f),
                                                onToggleWear = { toggleWear(b) },
                                            )
                                        }
                                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        toast?.let { (msg, isErr) ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isErr) Color(0xFF991B1B) else Color(0xFF1F2937))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(msg, fontSize = 12.sp, color = Color.White)
            }
        }
    }
}

@Composable
private fun BadgeGalleryCard(
    badge: ApiClient.BadgeRow,
    wornFull: Boolean,
    busy: Boolean,
    modifier: Modifier = Modifier,
    onToggleWear: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pct = badge.progress.coerceIn(0, 100)
    val grad = remember(badge.color, badge.tier) { badgeTierGradient(badge.color, badge.tier) }
    val tierAccent = grad.second

    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (badge.earned) Color.White else Color(0xFFFAFBFC))
            .border(
                if (badge.worn) 1.6.dp else if (hovered && badge.earned) 1.3.dp else 1.dp,
                when {
                    badge.worn -> tierAccent.copy(alpha = 0.85f)
                    badge.earned && hovered -> tierAccent.copy(alpha = 0.65f)
                    badge.earned -> tierAccent.copy(alpha = 0.25f)
                    else -> KbBorder
                },
                RoundedCornerShape(16.dp),
            )
            .hoverable(interaction),
    ) {
        // 顶部等级渐变细条（已佩戴或悬停高亮）
        if (badge.earned && (badge.worn || hovered)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Brush.horizontalGradient(listOf(grad.first, grad.second)))
                    .align(Alignment.TopCenter),
            )
        }

        // 右上角「佩戴中」角标
        if (badge.worn) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brush.horizontalGradient(listOf(grad.first, grad.second)))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text("佩戴中", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HexMedalBadge(
                badge = badge,
                earned = badge.earned,
                size = 72.dp,
                showLock = !badge.earned,
            )

            Spacer(Modifier.height(12.dp))

            Text(
                badge.name.ifBlank { "未命名徽章" },
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (badge.earned) KbTextMain else KbTextSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )

            if (badge.desc.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    badge.desc,
                    fontSize = 11.5.sp,
                    lineHeight = 16.5.sp,
                    color = KbTextSub,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            if (badge.tier.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (badge.earned) tierAccent.copy(alpha = 0.12f) else Color(0xFFF1F5F9))
                        .border(
                            0.8.dp,
                            if (badge.earned) tierAccent.copy(alpha = 0.35f) else Color(0xFFE2E8F0),
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 9.dp, vertical = 2.dp),
                ) {
                    Text(
                        badge.tier,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (badge.earned) tierAccent else KbTextSub,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (badge.earned) {
                Text(
                    "✓ 已解锁",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GrowthGreen,
                )
                Spacer(Modifier.height(8.dp))
                val disabled = busy || (!badge.worn && wornFull)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (badge.worn) Brush.horizontalGradient(listOf(grad.first, grad.second))
                            else Brush.horizontalGradient(listOf(Color.White, Color.White))
                        )
                        .border(
                            1.dp,
                            if (badge.worn) Color.Transparent else if (disabled) KbBorder else KbPrimary.copy(alpha = 0.38f),
                            RoundedCornerShape(10.dp),
                        )
                        .then(
                            if (!disabled) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onToggleWear)
                            else Modifier
                        )
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when {
                            busy -> "处理中…"
                            badge.worn -> "卸下"
                            wornFull -> "已满 3 枚"
                            else -> "佩戴"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            badge.worn -> Color.White
                            disabled -> KbTextSub.copy(alpha = 0.65f)
                            else -> KbPrimary
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFFEEF0F4)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(pct / 100f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Brush.horizontalGradient(listOf(grad.first, grad.second))),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "${badgeRemainText(badge)} · ${badge.current}/${badge.threshold}",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = KbTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

/**
 * 六边形渐变勋章（与 Web Badges.vue 同款视觉语言）：
 * 外层六边形等级渐变底 + 内层半透明描边六边形 + 居中专属矢量图标 + 未解锁右下角锁标
 */
@Composable
internal fun HexMedalBadge(
    badge: ApiClient.BadgeRow,
    earned: Boolean,
    size: androidx.compose.ui.unit.Dp,
    showLock: Boolean,
) {
    val grad = remember(badge.color, badge.tier) { badgeTierGradient(badge.color, badge.tier) }
    val glyph = remember(badge.id, badge.icon) { badgeIconGlyph(badge.id, badge.icon) }
    val iconSize = size * 0.43f

    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            fun hexPath(pts: List<Pair<Float, Float>>) = Path().apply {
                moveTo(w * pts[0].first, h * pts[0].second)
                for (i in 1 until pts.size) lineTo(w * pts[i].first, h * pts[i].second)
                close()
            }
            val outer = hexPath(
                listOf(0.50f to 0.03f, 0.91f to 0.27f, 0.91f to 0.73f, 0.50f to 0.97f, 0.09f to 0.73f, 0.09f to 0.27f)
            )
            val inner = hexPath(
                listOf(0.50f to 0.13f, 0.82f to 0.32f, 0.82f to 0.68f, 0.50f to 0.87f, 0.18f to 0.68f, 0.18f to 0.32f)
            )
            val outerStroke = Stroke(width = w * 0.05f, join = StrokeJoin.Round)
            val innerStroke = Stroke(width = w * 0.018f, join = StrokeJoin.Round)

            if (earned) {
                val brush = Brush.linearGradient(
                    colors = listOf(grad.first, grad.second),
                    start = Offset(0f, 0f),
                    end = Offset(w, h),
                )
                drawPath(outer, brush = brush)
                drawPath(outer, brush = brush, style = outerStroke)
                drawPath(inner, color = Color.White.copy(alpha = 0.16f))
                drawPath(inner, color = Color.White.copy(alpha = 0.52f), style = innerStroke)
            } else {
                drawPath(outer, color = Color(0xFFF1F5F9))
                drawPath(outer, color = Color(0xFF94A3B8).copy(alpha = 0.45f), style = outerStroke)
                drawPath(inner, color = Color(0xFFCBD5E1).copy(alpha = 0.18f))
                drawPath(inner, color = Color(0xFF94A3B8).copy(alpha = 0.32f), style = innerStroke)
            }
        }

        GrowthVectorIcon(
            glyph = glyph,
            tint = if (earned) Color.White else Color(0xFF94A3B8),
            modifier = Modifier.size(iconSize),
        )

        if (showLock) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 1.dp, bottom = 2.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E293B))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                GrowthVectorIcon(GrowthGlyph.LOCK, Color.White, Modifier.size(11.dp))
            }
        }
    }
}

private fun badgeRemainText(b: ApiClient.BadgeRow): String {
    val left = (b.threshold - b.current).coerceAtLeast(0L)
    val unit = when (b.metric.uppercase()) {
        "POINTS" -> "积分"
        "DOCS" -> "篇"
        "LIKES" -> "赞"
        "FAVS" -> "次收藏"
        "FANS" -> "粉丝"
        "FOLLOWING" -> "关注"
        "DAYS" -> "天"
        else -> ""
    }
    return "还差 $left $unit".trim()
}

// =========================================================================
//  3. 积分明细账单（余额/收支概览 KPI + 收支与类型筛选）
// =========================================================================

private enum class PointsDirection(val label: String) { ALL("全部"), IN("仅收入"), OUT("仅消耗") }

@Composable
fun PointsPanel(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val cachedLogs = remember(session.server, session.token) { SwrCache.get<List<ApiClient.PointLogRow>>(session, "points") }
    var logs by remember(session.server, session.token) { mutableStateOf(cachedLogs ?: emptyList()) }
    var loading by remember(session.server, session.token) { mutableStateOf(cachedLogs == null) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var dir by remember { mutableStateOf(PointsDirection.ALL) }
    var typeFilter by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session.server, session.token, tick) {
        loading = logs.isEmpty()
        err = null
        try {
            logs = api.pointsLog(session.token)
            SwrCache.put(session, "points", logs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (logs.isEmpty()) err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    val balance = logs.firstOrNull()?.balance ?: 0
    val totalIn = remember(logs) { logs.filter { it.delta > 0 }.sumOf { it.delta } }
    val totalOut = remember(logs) { logs.filter { it.delta < 0 }.sumOf { -it.delta } }
    val net = totalIn - totalOut
    val availableTypes = remember(logs) { logs.map { it.type.uppercase() }.distinct() }
    val shown = remember(logs, dir, typeFilter) {
        logs.filter { l ->
            val dOk = when (dir) {
                PointsDirection.ALL -> true
                PointsDirection.IN -> l.delta > 0
                PointsDirection.OUT -> l.delta < 0
            }
            val tOk = typeFilter == null || l.type.equals(typeFilter, ignoreCase = true)
            dOk && tOk
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(GrowthPageBg)
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("积分明细", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                Spacer(Modifier.height(2.dp))
                Text("展示最近 ${logs.size} 条积分流水，变动实时入账", fontSize = 11.5.sp, color = KbTextSub)
            }
            KbGhostAction("↻ 刷新") { tick++ }
        }

        Spacer(Modifier.height(14.dp))

        // 4 格积分收支 KPI 卡
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PointsKpiTile("当前积分余额", "$balance", "可用总积分", KbPrimary, GrowthGlyph.COIN, Modifier.weight(1f))
            PointsKpiTile("近期累计获得", "+$totalIn", "收入 ${logs.count { it.delta > 0 }} 笔", GrowthGreen, GrowthGlyph.TREND_UP, Modifier.weight(1f))
            PointsKpiTile("近期累计消耗", if (totalOut > 0) "-$totalOut" else "0", "消耗 ${logs.count { it.delta < 0 }} 笔", GrowthRed, GrowthGlyph.TREND_DOWN, Modifier.weight(1f))
            PointsKpiTile("近期净变动", (if (net > 0) "+" else "") + "$net", "共 ${logs.size} 条流水", if (net >= 0) Color(0xFF0EA5E9) else GrowthRed, GrowthGlyph.LEDGER, Modifier.weight(1f))
        }

        Spacer(Modifier.height(12.dp))

        // 筛选工具条
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(11.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(11.dp))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (d in PointsDirection.entries) {
                GrowthPillChip(d.label, dir == d) { dir = d }
            }
            if (availableTypes.isNotEmpty()) {
                Box(Modifier.width(1.dp).height(16.dp).background(KbBorder))
                GrowthPillChip("全部类型", typeFilter == null) { typeFilter = null }
                for (t in availableTypes) {
                    GrowthPillChip(pointTypeLabel(t), typeFilter == t) {
                        typeFilter = if (typeFilter == t) null else t
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> KbSkeletonList(rows = 6)
                err != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        KbEmptyState(glyph = "!", title = "积分明细加载失败", desc = err ?: "")
                        Spacer(Modifier.height(10.dp))
                        KbPrimaryAction("重试") { tick++ }
                    }
                }
                shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    KbEmptyState(
                        glyph = "¥",
                        title = if (logs.isEmpty()) "还没有积分记录" else "该筛选下暂无流水",
                        desc = if (logs.isEmpty()) "发文、评论、签到或完成学习任务都会获得积分" else "试试切换「全部」筛选",
                    )
                }
                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(14.dp)),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFFAFBFD))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("类型", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(84.dp))
                        Text("变动说明", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.weight(2.6f))
                        Text("变动", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, textAlign = TextAlign.End, modifier = Modifier.width(84.dp))
                        Text("余额", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, textAlign = TextAlign.End, modifier = Modifier.width(84.dp))
                        Text("时间", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, textAlign = TextAlign.End, modifier = Modifier.width(126.dp))
                    }
                    HorizontalDivider(color = KbBorder)
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        items(shown, key = { it.id }) { l ->
                            val isPos = l.delta > 0
                            val isNeg = l.delta < 0
                            SelectionContainer {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.width(84.dp)) {
                                        KbTag(
                                            pointTypeLabel(l.type),
                                            if (isPos) KbTone.Success else if (isNeg) KbTone.Danger else KbTone.Neutral,
                                        )
                                    }
                                    Text(
                                        l.reason.ifBlank { "—" },
                                        modifier = Modifier.weight(2.6f),
                                        fontSize = 12.5.sp,
                                        color = KbTextMain,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        (if (isPos) "+" else "") + l.delta,
                                        modifier = Modifier.width(84.dp),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.End,
                                        color = if (isPos) GrowthGreen else if (isNeg) GrowthRed else KbTextSub,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                    Text(
                                        "${l.balance}",
                                        modifier = Modifier.width(84.dp),
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.End,
                                        color = KbTextSub,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                    Text(
                                        l.createdAt.replace('T', ' ').take(16),
                                        modifier = Modifier.width(126.dp),
                                        fontSize = 11.5.sp,
                                        textAlign = TextAlign.End,
                                        color = KbTextSub,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                            HorizontalDivider(color = Color(0xFFF3F4F6))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PointsKpiTile(
    title: String,
    value: String,
    sub: String,
    accent: Color,
    glyph: GrowthGlyph,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(13.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(13.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.11f)),
            contentAlignment = Alignment.Center,
        ) {
            GrowthVectorIcon(glyph, accent, Modifier.size(17.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 11.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    value,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = KbTextMain,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Text(
                    sub,
                    fontSize = 10.sp,
                    color = KbTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun GrowthPillChip(label: String, selected: Boolean, onClick: () -> Unit) {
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

internal enum class GrowthGlyph {
    CROWN, TROPHY, MEDAL, COIN, TREND_UP, TREND_DOWN, LEDGER,
    PEN, EDIT, BOOK, STAR, STAR_FILLED, BOOKMARK, BOLT, THUMB,
    USER, USERS, CHAT, LINK_NET, CLOCK, LOCK,
}

internal fun badgeIconGlyph(badgeId: String, iconName: String): GrowthGlyph {
    when (badgeId.trim().lowercase()) {
        "first_post" -> return GrowthGlyph.PEN
        "writer" -> return GrowthGlyph.EDIT
        "author" -> return GrowthGlyph.BOOK
        "sage" -> return GrowthGlyph.TROPHY
        "liked10" -> return GrowthGlyph.THUMB
        "liked100" -> return GrowthGlyph.STAR
        "liked500" -> return GrowthGlyph.STAR_FILLED
        "fav20" -> return GrowthGlyph.BOOKMARK
        "pts100" -> return GrowthGlyph.BOLT
        "pts1000" -> return GrowthGlyph.COIN
        "pts5000" -> return GrowthGlyph.MEDAL
        "fan1" -> return GrowthGlyph.USER
        "fan50" -> return GrowthGlyph.USERS
        "fan200" -> return GrowthGlyph.CHAT
        "social10" -> return GrowthGlyph.LINK_NET
        "vet365" -> return GrowthGlyph.CLOCK
    }
    return when (iconName.trim().lowercase()) {
        "editpen" -> GrowthGlyph.PEN
        "edit" -> GrowthGlyph.EDIT
        "notebook", "book" -> GrowthGlyph.BOOK
        "trophy" -> GrowthGlyph.TROPHY
        "star" -> GrowthGlyph.STAR
        "starfilled" -> GrowthGlyph.STAR_FILLED
        "collection" -> GrowthGlyph.BOOKMARK
        "lightning", "bolt" -> GrowthGlyph.BOLT
        "coin" -> GrowthGlyph.COIN
        "pointer", "like" -> GrowthGlyph.THUMB
        "user" -> GrowthGlyph.USER
        "userfilled", "users" -> GrowthGlyph.USERS
        "connection" -> GrowthGlyph.LINK_NET
        "chatdotround", "chat" -> GrowthGlyph.CHAT
        "timer" -> GrowthGlyph.CLOCK
        else -> GrowthGlyph.MEDAL
    }
}

internal fun badgeTierGradient(hex: String, tier: String): Pair<Color, Color> = when (tier) {
    "入门" -> Color(0xFF22C55E) to Color(0xFF16A34A)
    "进阶" -> Color(0xFF38BDF8) to Color(0xFF0EA5E9)
    "高级" -> Color(0xFFFBBF24) to Color(0xFFF59E0B)
    "荣誉" -> Color(0xFFA78BFA) to Color(0xFF8B5CF6)
    else -> {
        val clean = hex.trim().removePrefix("#")
        val rgb = if (clean.length == 6) clean.toLongOrNull(16) else null
        if (rgb != null) {
            val base = Color(0xFF000000L or rgb)
            base.copy(alpha = 0.85f) to base
        } else {
            Color(0xFF6366F1) to Color(0xFF8B5CF6)
        }
    }
}

@Composable
internal fun GrowthVectorIcon(glyph: GrowthGlyph, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = (w * 0.095f).coerceAtLeast(1.4f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            GrowthGlyph.CROWN -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.74f)
                    lineTo(w * 0.20f, h * 0.30f)
                    lineTo(w * 0.40f, h * 0.50f)
                    lineTo(w * 0.50f, h * 0.22f)
                    lineTo(w * 0.60f, h * 0.50f)
                    lineTo(w * 0.80f, h * 0.30f)
                    lineTo(w * 0.86f, h * 0.74f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            GrowthGlyph.TROPHY -> {
                val cup = Path().apply {
                    moveTo(w * 0.28f, h * 0.16f)
                    lineTo(w * 0.72f, h * 0.16f)
                    lineTo(w * 0.68f, h * 0.46f)
                    quadraticTo(w * 0.64f, h * 0.64f, w * 0.50f, h * 0.64f)
                    quadraticTo(w * 0.36f, h * 0.64f, w * 0.32f, h * 0.46f)
                    close()
                }
                drawPath(cup, tint, style = stroke)
                val leftH = Path().apply {
                    moveTo(w * 0.28f, h * 0.24f)
                    lineTo(w * 0.16f, h * 0.24f)
                    lineTo(w * 0.18f, h * 0.44f)
                    lineTo(w * 0.31f, h * 0.46f)
                }
                val rightH = Path().apply {
                    moveTo(w * 0.72f, h * 0.24f)
                    lineTo(w * 0.84f, h * 0.24f)
                    lineTo(w * 0.82f, h * 0.44f)
                    lineTo(w * 0.69f, h * 0.46f)
                }
                drawPath(leftH, tint, style = stroke)
                drawPath(rightH, tint, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.64f), Offset(w * 0.50f, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.32f, h * 0.84f), Offset(w * 0.68f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.MEDAL -> {
                drawCircle(tint, radius = w * 0.26f, center = Offset(w * 0.50f, h * 0.38f), style = stroke)
                val ribbon = Path().apply {
                    moveTo(w * 0.36f, h * 0.60f)
                    lineTo(w * 0.28f, h * 0.86f)
                    lineTo(w * 0.45f, h * 0.76f)
                    lineTo(w * 0.50f, h * 0.84f)
                    lineTo(w * 0.55f, h * 0.76f)
                    lineTo(w * 0.72f, h * 0.86f)
                    lineTo(w * 0.64f, h * 0.60f)
                }
                drawPath(ribbon, tint, style = stroke)
            }
            GrowthGlyph.COIN -> {
                drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.30f), Offset(w * 0.50f, h * 0.70f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.38f, h * 0.42f), Offset(w * 0.62f, h * 0.42f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.40f, h * 0.56f), Offset(w * 0.60f, h * 0.56f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.TREND_UP -> {
                val p = Path().apply {
                    moveTo(w * 0.16f, h * 0.72f)
                    lineTo(w * 0.42f, h * 0.46f)
                    lineTo(w * 0.58f, h * 0.60f)
                    lineTo(w * 0.84f, h * 0.28f)
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.66f, h * 0.28f), Offset(w * 0.84f, h * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.28f), Offset(w * 0.84f, h * 0.46f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.TREND_DOWN -> {
                val p = Path().apply {
                    moveTo(w * 0.16f, h * 0.28f)
                    lineTo(w * 0.42f, h * 0.54f)
                    lineTo(w * 0.58f, h * 0.40f)
                    lineTo(w * 0.84f, h * 0.72f)
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.66f, h * 0.72f), Offset(w * 0.84f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.72f), Offset(w * 0.84f, h * 0.54f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.LEDGER -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.18f, h * 0.14f),
                    size = Size(w * 0.64f, h * 0.72f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.32f, h * 0.38f), Offset(w * 0.68f, h * 0.38f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.32f, h * 0.56f), Offset(w * 0.68f, h * 0.56f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.32f, h * 0.72f), Offset(w * 0.54f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.PEN -> {
                val p = Path().apply {
                    moveTo(w * 0.68f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.32f)
                    lineTo(w * 0.34f, h * 0.82f)
                    lineTo(w * 0.16f, h * 0.84f)
                    lineTo(w * 0.18f, h * 0.66f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.56f, h * 0.28f), Offset(w * 0.72f, h * 0.44f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.EDIT -> {
                val p = Path().apply {
                    moveTo(w * 0.64f, h * 0.16f)
                    lineTo(w * 0.80f, h * 0.32f)
                    lineTo(w * 0.38f, h * 0.74f)
                    lineTo(w * 0.22f, h * 0.76f)
                    lineTo(w * 0.24f, h * 0.60f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.18f, h * 0.86f), Offset(w * 0.82f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.BOOK -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.20f, h * 0.16f),
                    size = Size(w * 0.60f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.36f, h * 0.16f), Offset(w * 0.36f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.48f, h * 0.38f), Offset(w * 0.68f, h * 0.38f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.48f, h * 0.56f), Offset(w * 0.64f, h * 0.56f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.STAR, GrowthGlyph.STAR_FILLED -> {
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.61f, h * 0.38f)
                    lineTo(w * 0.87f, h * 0.41f)
                    lineTo(w * 0.68f, h * 0.59f)
                    lineTo(w * 0.73f, h * 0.85f)
                    lineTo(w * 0.50f, h * 0.72f)
                    lineTo(w * 0.27f, h * 0.85f)
                    lineTo(w * 0.32f, h * 0.59f)
                    lineTo(w * 0.13f, h * 0.41f)
                    lineTo(w * 0.39f, h * 0.38f)
                    close()
                }
                if (glyph == GrowthGlyph.STAR_FILLED) {
                    drawPath(p, tint)
                } else {
                    drawPath(p, tint, style = stroke)
                }
            }
            GrowthGlyph.BOOKMARK -> {
                val p = Path().apply {
                    moveTo(w * 0.26f, h * 0.16f)
                    lineTo(w * 0.74f, h * 0.16f)
                    lineTo(w * 0.74f, h * 0.84f)
                    lineTo(w * 0.50f, h * 0.66f)
                    lineTo(w * 0.26f, h * 0.84f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            GrowthGlyph.BOLT -> {
                val p = Path().apply {
                    moveTo(w * 0.56f, h * 0.14f)
                    lineTo(w * 0.24f, h * 0.54f)
                    lineTo(w * 0.48f, h * 0.54f)
                    lineTo(w * 0.44f, h * 0.86f)
                    lineTo(w * 0.76f, h * 0.46f)
                    lineTo(w * 0.52f, h * 0.46f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            GrowthGlyph.THUMB -> {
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
                drawLine(tint, Offset(w * 0.36f, h * 0.48f), Offset(w * 0.36f, h * 0.80f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.USER -> {
                drawCircle(tint, radius = w * 0.17f, center = Offset(w * 0.50f, h * 0.34f), style = stroke)
                val arc = Path().apply {
                    moveTo(w * 0.20f, h * 0.82f)
                    quadraticTo(w * 0.50f, h * 0.54f, w * 0.80f, h * 0.82f)
                }
                drawPath(arc, tint, style = stroke)
            }
            GrowthGlyph.USERS -> {
                drawCircle(tint, radius = w * 0.15f, center = Offset(w * 0.40f, h * 0.34f), style = stroke)
                val arc = Path().apply {
                    moveTo(w * 0.16f, h * 0.78f)
                    quadraticTo(w * 0.40f, h * 0.56f, w * 0.64f, h * 0.78f)
                }
                drawPath(arc, tint, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.70f, h * 0.40f), style = stroke)
                val arc2 = Path().apply {
                    moveTo(w * 0.60f, h * 0.76f)
                    quadraticTo(w * 0.74f, h * 0.62f, w * 0.86f, h * 0.76f)
                }
                drawPath(arc2, tint, style = stroke)
            }
            GrowthGlyph.CHAT -> {
                val p = Path().apply {
                    moveTo(w * 0.18f, h * 0.22f)
                    lineTo(w * 0.82f, h * 0.22f)
                    lineTo(w * 0.82f, h * 0.66f)
                    lineTo(w * 0.44f, h * 0.66f)
                    lineTo(w * 0.26f, h * 0.82f)
                    lineTo(w * 0.26f, h * 0.66f)
                    lineTo(w * 0.18f, h * 0.66f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = w * 0.045f, center = Offset(w * 0.37f, h * 0.44f))
                drawCircle(tint, radius = w * 0.045f, center = Offset(w * 0.50f, h * 0.44f))
                drawCircle(tint, radius = w * 0.045f, center = Offset(w * 0.63f, h * 0.44f))
            }
            GrowthGlyph.LINK_NET -> {
                val a = Offset(w * 0.26f, h * 0.50f)
                val b = Offset(w * 0.72f, h * 0.26f)
                val c = Offset(w * 0.72f, h * 0.74f)
                drawLine(tint, a, b, strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, a, c, strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.11f, center = a, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = b, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = c, style = stroke)
            }
            GrowthGlyph.CLOCK -> {
                drawCircle(tint, radius = w * 0.36f, center = Offset(w * 0.50f, h * 0.52f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.32f), Offset(w * 0.50f, h * 0.52f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.66f, h * 0.60f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            GrowthGlyph.LOCK -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.20f, h * 0.46f),
                    size = Size(w * 0.60f, h * 0.42f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                val shackle = Path().apply {
                    moveTo(w * 0.32f, h * 0.46f)
                    lineTo(w * 0.32f, h * 0.30f)
                    quadraticTo(w * 0.32f, h * 0.14f, w * 0.50f, h * 0.14f)
                    quadraticTo(w * 0.68f, h * 0.14f, w * 0.68f, h * 0.30f)
                    lineTo(w * 0.68f, h * 0.46f)
                }
                drawPath(shackle, tint, style = stroke)
            }
        }
    }
}

private fun pointTypeLabel(t: String): String = when (t.uppercase()) {
    "LOGIN" -> "登录"
    "PUBLISH", "DOC_PUBLISH" -> "发文"
    "HOT" -> "热门"
    "SYSTEM" -> "系统"
    "ADJUST" -> "调整"
    "COMMENT" -> "评论"
    "LIKE" -> "点赞"
    "CHECKIN" -> "签到"
    "EXAM", "PAPER" -> "考试"
    "COURSE", "CHAPTER" -> "课程"
    "FLASHCARD", "REVIEW" -> "复习"
    else -> "其他"
}
