/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.misc

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android 原生「学习成长」三件套（与桌面端 GrowthPanels / Web 同款设计语言）：
 * - [BadgesScreen] ：六边形渐变勋章墙 + 佩戴展架（最多 3 枚）+ 状态/等级筛选 + 专属矢量图标
 * - [RankingScreen]：我的战绩卡 + 前三领奖台 + 相对进度榜单 + 等级头衔
 * - [PointsScreen] ：收支概览 KPI + 后端类型筛选 + 彩色分类流水与分页
 */

private val GrGold = Color(0xFFD97706)
private val GrSilver = Color(0xFF64748B)
private val GrBronze = Color(0xFFB45309)

private val GR_AVATAR_PALETTE = listOf(
    Color(0xFF4F46E5), Color(0xFF0EA5E9), Color(0xFF10B981),
    Color(0xFFF59E0B), Color(0xFF8B5CF6), Color(0xFFEC4899),
)

private fun grAvatarColor(seed: String): Color {
    var h = 0
    for (c in seed) h = h * 31 + c.code
    return GR_AVATAR_PALETTE[Math.floorMod(h, GR_AVATAR_PALETTE.size)]
}

private data class GrLevel(val level: Int, val title: String)

private val GR_LEVEL_TIERS = listOf(
    0 to "萌新", 50 to "见习写手", 150 to "写手", 350 to "活跃写手", 700 to "博主",
    1200 to "资深博主", 2000 to "大V", 3500 to "文章宗师", 6000 to "帖子传奇", 10000 to "帖子王",
)

private fun grLevelOf(points: Int): GrLevel {
    var lv = 1
    var title = GR_LEVEL_TIERS.first().second
    for (i in GR_LEVEL_TIERS.indices) {
        if (points >= GR_LEVEL_TIERS[i].first) {
            lv = i + 1
            title = GR_LEVEL_TIERS[i].second
        }
    }
    return GrLevel(lv, title)
}

// =========================================================================
//  1. 荣誉徽章墙（六边形渐变勋章 + 专属矢量图标 + 最多佩戴 3 枚）
// =========================================================================

private data class BadgeModel(
    val id: String,
    val name: String,
    val desc: String,
    val icon: String,
    val color: String,
    val tier: String,
    val metric: String,
    val current: Long,
    val threshold: Long,
    val progress: Int,
    val earned: Boolean,
    val worn: Boolean,
)

private fun parseBadgeList(arr: JSONArray?): List<BadgeModel> {
    arr ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val j = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = j.str("id")
        if (id.isBlank()) return@mapNotNull null
        BadgeModel(
            id = id,
            name = j.str("name").ifBlank { "徽章" },
            desc = j.str("desc").ifBlank { j.str("description") },
            icon = j.str("icon"),
            color = j.str("color"),
            tier = j.str("tier"),
            metric = j.str("metric"),
            current = j.optLong("current", 0L),
            threshold = j.optLong("threshold", 0L),
            progress = j.optInt("progress", 0).coerceIn(0, 100),
            earned = j.optBoolean("earned", false),
            worn = j.optBoolean("worn", false),
        )
    }
}

private enum class AndBadgeFilter(val label: String) {
    ALL("全部"), EARNED("已获得"), LOCKED("未解锁"), WORN("佩戴中")
}

private val AND_BADGE_TIERS = listOf("入门", "进阶", "高级", "荣誉")

@Composable
fun BadgesScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var badges by remember { mutableStateOf<List<BadgeModel>>(emptyList()) }
    var earnedCount by remember { mutableIntStateOf(0) }
    var totalCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf(AndBadgeFilter.ALL) }
    var tierFilter by remember { mutableStateOf("") }
    var wearingId by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2200)
            toast = null
        }
    }

    LaunchedEffect(tick) {
        loading = badges.isEmpty()
        err = ""
        try {
            val r = KbApi.badges()
            val list = parseBadgeList(r.optJSONArray("badges"))
            val wornArr = r.optJSONArray("wornBadges")
            val wornSet = if (wornArr != null) {
                (0 until wornArr.length()).mapNotNull { wornArr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
            } else {
                list.filter { it.worn }.map { it.id }.toSet()
            }
            badges = list.map { it.copy(worn = it.id in wornSet) }
            earnedCount = r.optInt("earned", badges.count { it.earned })
            totalCount = r.optInt("total", badges.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (badges.isEmpty()) err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun toggleWear(b: BadgeModel) {
        if (!b.earned || wearingId != null) return
        val curWorn = badges.count { it.worn }
        if (!b.worn && curWorn >= 3) {
            toast = "最多同时佩戴 3 枚勋章" to true
            return
        }
        wearingId = b.id
        scope.launch {
            try {
                // 后端 /api/badges/wear 语义：传 b.id 即切换佩戴/卸下（切勿传空串，空串会清空全部佩戴）
                val res = KbApi.wearBadge(b.id)
                val arr = res.optJSONArray("wornBadges")
                val nextSet = if (arr != null) {
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
                } else {
                    val cur = badges.filter { it.worn }.map { it.id }.toMutableSet()
                    if (b.worn) cur.remove(b.id) else cur.add(b.id)
                    cur
                }
                badges = badges.map { it.copy(worn = it.id in nextSet) }
                toast = (if (b.id in nextSet) "已佩戴「${b.name}」" else "已卸下「${b.name}」") to false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast = (e.message ?: "操作失败") to true
            } finally {
                wearingId = null
            }
        }
    }

    val wornList = remember(badges) { badges.filter { it.worn } }
    val wornCount = wornList.size
    val pctInt = if (totalCount > 0) ((earnedCount * 100) / totalCount).coerceIn(0, 100) else 0
    val progAnim by animateFloatAsState(
        targetValue = if (totalCount > 0) (earnedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(320),
        label = "and-badge-prog",
    )

    val shown = remember(badges, filter, tierFilter) {
        var list = when (filter) {
            AndBadgeFilter.ALL -> badges
            AndBadgeFilter.EARNED -> badges.filter { it.earned }
            AndBadgeFilter.LOCKED -> badges.filter { !it.earned }
            AndBadgeFilter.WORN -> badges.filter { it.worn }
        }
        if (tierFilter.isNotEmpty()) list = list.filter { it.tier == tierFilter }
        val tierOrder = mapOf("入门" to 0, "进阶" to 1, "高级" to 2, "荣誉" to 3)
        list.sortedWith(
            compareByDescending<BadgeModel> { it.worn }
                .thenByDescending { it.earned }
                .thenBy { tierOrder[it.tier] ?: 9 }
                .thenByDescending { it.progress }
        )
    }

    Box(Modifier.fillMaxSize().navigationBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(title = "徽章成就", onBack = onBack) {
                TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
            }

            when {
                loading -> KbLoading()
                err.isNotEmpty() -> KbError("徽章加载失败：$err", onRetry = { tick++ })
                badges.isEmpty() -> KbEmpty("★", "暂无徽章定义")
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 顶部渐变荣誉总览卡 + 3 格佩戴展架
                    item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.linearGradient(listOf(Color(0xFF4F46E5), Color(0xFF6366F1), Color(0xFF8B5CF6)))
                                )
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            "$earnedCount",
                                            fontSize = 28.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                        Text(
                                            "/ $totalCount 枚已点亮",
                                            fontSize = 13.sp,
                                            color = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier.padding(bottom = 4.dp),
                                        )
                                    }
                                    Text(
                                        "完成度 $pctInt% · 最多同时佩戴 3 枚",
                                        fontSize = 11.5.sp,
                                        color = Color.White.copy(alpha = 0.85f),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (slotIdx in 0 until 3) {
                                        val sb = wornList.getOrNull(slotIdx)
                                        Box(
                                            Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color.White.copy(alpha = if (sb != null) 0.22f else 0.12f))
                                                .border(
                                                    1.dp,
                                                    Color.White.copy(alpha = if (sb != null) 0.6f else 0.3f),
                                                    RoundedCornerShape(12.dp),
                                                )
                                                .then(if (sb != null) Modifier.clickable { toggleWear(sb) } else Modifier),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (sb != null) {
                                                AndroidHexMedal(badge = sb, earned = true, size = 30.dp, showLock = false)
                                            } else {
                                                Text("+", fontSize = 16.sp, color = Color.White.copy(alpha = 0.7f))
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.22f)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(progAnim)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color.White),
                                )
                            }
                        }
                    }

                    // 状态 + 等级筛选栏
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                for (f in AndBadgeFilter.entries) {
                                    val sel = filter == f
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (sel) MaterialTheme.colorScheme.surface else Color.Transparent)
                                            .clickable { filter = f }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            f.label,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            color = if (sel) MaterialTheme.colorScheme.primary else KbTextDim,
                                        )
                                    }
                                }
                            }
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                GrFilterPill("全等级", tierFilter.isEmpty()) { tierFilter = "" }
                                for (t in AND_BADGE_TIERS) {
                                    GrFilterPill(t, tierFilter == t) { tierFilter = if (tierFilter == t) "" else t }
                                }
                            }
                        }
                    }

                    if (shown.isEmpty()) {
                        item { KbEmpty("★", "该筛选下暂无徽章\n试试切换「全部」查看全部徽章") }
                    } else {
                        val rows = shown.chunked(2)
                        items(rows, key = { r -> r.joinToString("|") { it.id } }) { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                for (b in row) {
                                    AndroidBadgeCard(
                                        badge = b,
                                        wornFull = wornCount >= 3,
                                        busy = wearingId == b.id,
                                        modifier = Modifier.weight(1f),
                                        onToggleWear = { toggleWear(b) },
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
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
                    .padding(bottom = 24.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isErr) Color(0xFF991B1B) else Color(0xFF1F2937))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(msg, fontSize = 12.5.sp, color = Color.White)
            }
        }
    }
}

@Composable
private fun AndroidBadgeCard(
    badge: BadgeModel,
    wornFull: Boolean,
    busy: Boolean,
    modifier: Modifier = Modifier,
    onToggleWear: () -> Unit,
) {
    val grad = remember(badge.color, badge.tier) { andBadgeTierGrad(badge.color, badge.tier) }
    val accent = grad.second
    val surface = MaterialTheme.colorScheme.surface
    val borderCol = when {
        badge.worn -> accent
        badge.earned -> accent.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }

    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (badge.earned) surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(if (badge.worn) 1.5.dp else 1.dp, borderCol, RoundedCornerShape(16.dp)),
    ) {
        if (badge.worn) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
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
                .padding(horizontal = 12.dp, vertical = 15.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AndroidHexMedal(badge = badge, earned = badge.earned, size = 64.dp, showLock = !badge.earned)
            Spacer(Modifier.height(10.dp))
            Text(
                badge.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (badge.earned) MaterialTheme.colorScheme.onSurface else KbTextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (badge.tier.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (badge.earned) accent.copy(alpha = 0.13f) else MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 1.5.dp),
                ) {
                    Text(
                        badge.tier,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (badge.earned) accent else KbTextDim,
                    )
                }
            }
            if (badge.desc.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    badge.desc,
                    fontSize = 11.sp,
                    lineHeight = 15.5.sp,
                    color = KbTextDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(10.dp))
            if (badge.earned) {
                val disabled = busy || (!badge.worn && wornFull)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (badge.worn) Brush.horizontalGradient(listOf(grad.first, grad.second))
                            else Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                )
                            )
                        )
                        .clickable(enabled = !disabled, onClick = onToggleWear)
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
                            disabled -> KbTextDim.copy(alpha = 0.6f)
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(badge.progress / 100f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Brush.horizontalGradient(listOf(grad.first, grad.second))),
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    "${andBadgeRemainText(badge)} · ${badge.current}/${badge.threshold}",
                    fontSize = 10.5.sp,
                    color = KbTextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

private fun andBadgeRemainText(b: BadgeModel): String {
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

private fun andBadgeTierGrad(hex: String, tier: String): Pair<Color, Color> = when (tier) {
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
        } else Color(0xFF6366F1) to Color(0xFF8B5CF6)
    }
}

private enum class AndBadgeGlyph {
    PEN, EDIT, BOOK, TROPHY, THUMB, STAR, STAR_FILLED, BOOKMARK,
    BOLT, COIN, MEDAL, USER, USERS, CHAT, LINK_NET, CLOCK, LOCK, CROWN,
}

private fun andBadgeGlyph(id: String, icon: String): AndBadgeGlyph {
    when (id.trim().lowercase()) {
        "first_post" -> return AndBadgeGlyph.PEN
        "writer" -> return AndBadgeGlyph.EDIT
        "author" -> return AndBadgeGlyph.BOOK
        "sage" -> return AndBadgeGlyph.TROPHY
        "liked10" -> return AndBadgeGlyph.THUMB
        "liked100" -> return AndBadgeGlyph.STAR
        "liked500" -> return AndBadgeGlyph.STAR_FILLED
        "fav20" -> return AndBadgeGlyph.BOOKMARK
        "pts100" -> return AndBadgeGlyph.BOLT
        "pts1000" -> return AndBadgeGlyph.COIN
        "pts5000" -> return AndBadgeGlyph.MEDAL
        "fan1" -> return AndBadgeGlyph.USER
        "fan50" -> return AndBadgeGlyph.USERS
        "fan200" -> return AndBadgeGlyph.CHAT
        "social10" -> return AndBadgeGlyph.LINK_NET
        "vet365" -> return AndBadgeGlyph.CLOCK
    }
    return when (icon.trim().lowercase()) {
        "editpen" -> AndBadgeGlyph.PEN
        "edit" -> AndBadgeGlyph.EDIT
        "notebook", "book" -> AndBadgeGlyph.BOOK
        "trophy" -> AndBadgeGlyph.TROPHY
        "star" -> AndBadgeGlyph.STAR
        "starfilled" -> AndBadgeGlyph.STAR_FILLED
        "collection" -> AndBadgeGlyph.BOOKMARK
        "lightning", "bolt" -> AndBadgeGlyph.BOLT
        "coin" -> AndBadgeGlyph.COIN
        "pointer", "like" -> AndBadgeGlyph.THUMB
        "user" -> AndBadgeGlyph.USER
        "userfilled", "users" -> AndBadgeGlyph.USERS
        "connection" -> AndBadgeGlyph.LINK_NET
        "chatdotround", "chat" -> AndBadgeGlyph.CHAT
        "timer" -> AndBadgeGlyph.CLOCK
        else -> AndBadgeGlyph.MEDAL
    }
}

@Composable
private fun AndroidHexMedal(badge: BadgeModel, earned: Boolean, size: Dp, showLock: Boolean) {
    val grad = remember(badge.color, badge.tier) { andBadgeTierGrad(badge.color, badge.tier) }
    val glyph = remember(badge.id, badge.icon) { andBadgeGlyph(badge.id, badge.icon) }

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
                val brush = Brush.linearGradient(listOf(grad.first, grad.second), Offset.Zero, Offset(w, h))
                drawPath(outer, brush = brush)
                drawPath(outer, brush = brush, style = outerStroke)
                drawPath(inner, color = Color.White.copy(alpha = 0.16f))
                drawPath(inner, color = Color.White.copy(alpha = 0.50f), style = innerStroke)
            } else {
                drawPath(outer, color = Color(0xFF94A3B8).copy(alpha = 0.14f))
                drawPath(outer, color = Color(0xFF94A3B8).copy(alpha = 0.45f), style = outerStroke)
                drawPath(inner, color = Color(0xFF94A3B8).copy(alpha = 0.08f))
                drawPath(inner, color = Color(0xFF94A3B8).copy(alpha = 0.32f), style = innerStroke)
            }
        }

        AndroidBadgeVectorIcon(
            glyph = glyph,
            tint = if (earned) Color.White else Color(0xFF94A3B8),
            modifier = Modifier.size(size * 0.43f),
        )

        if (showLock) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 1.dp, bottom = 2.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E293B))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AndroidBadgeVectorIcon(AndBadgeGlyph.LOCK, Color.White, Modifier.size(10.dp))
            }
        }
    }
}

@Composable
private fun AndroidBadgeVectorIcon(glyph: AndBadgeGlyph, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = (w * 0.095f).coerceAtLeast(1.4f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            AndBadgeGlyph.CROWN -> {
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
            AndBadgeGlyph.TROPHY -> {
                val cup = Path().apply {
                    moveTo(w * 0.28f, h * 0.16f)
                    lineTo(w * 0.72f, h * 0.16f)
                    lineTo(w * 0.68f, h * 0.46f)
                    quadraticTo(w * 0.64f, h * 0.64f, w * 0.50f, h * 0.64f)
                    quadraticTo(w * 0.36f, h * 0.64f, w * 0.32f, h * 0.46f)
                    close()
                }
                drawPath(cup, tint, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.64f), Offset(w * 0.50f, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.32f, h * 0.84f), Offset(w * 0.68f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            AndBadgeGlyph.MEDAL -> {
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
            AndBadgeGlyph.COIN -> {
                drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.30f), Offset(w * 0.50f, h * 0.70f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.38f, h * 0.42f), Offset(w * 0.62f, h * 0.42f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.40f, h * 0.56f), Offset(w * 0.60f, h * 0.56f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            AndBadgeGlyph.PEN -> {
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
            AndBadgeGlyph.EDIT -> {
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
            AndBadgeGlyph.BOOK -> {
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
            AndBadgeGlyph.STAR, AndBadgeGlyph.STAR_FILLED -> {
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
                if (glyph == AndBadgeGlyph.STAR_FILLED) drawPath(p, tint) else drawPath(p, tint, style = stroke)
            }
            AndBadgeGlyph.BOOKMARK -> {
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
            AndBadgeGlyph.BOLT -> {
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
            AndBadgeGlyph.THUMB -> {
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
            AndBadgeGlyph.USER -> {
                drawCircle(tint, radius = w * 0.17f, center = Offset(w * 0.50f, h * 0.34f), style = stroke)
                val arc = Path().apply {
                    moveTo(w * 0.20f, h * 0.82f)
                    quadraticTo(w * 0.50f, h * 0.54f, w * 0.80f, h * 0.82f)
                }
                drawPath(arc, tint, style = stroke)
            }
            AndBadgeGlyph.USERS -> {
                drawCircle(tint, radius = w * 0.15f, center = Offset(w * 0.40f, h * 0.34f), style = stroke)
                val arc = Path().apply {
                    moveTo(w * 0.16f, h * 0.78f)
                    quadraticTo(w * 0.40f, h * 0.56f, w * 0.64f, h * 0.78f)
                }
                drawPath(arc, tint, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.70f, h * 0.40f), style = stroke)
            }
            AndBadgeGlyph.CHAT -> {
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
            AndBadgeGlyph.LINK_NET -> {
                val a = Offset(w * 0.26f, h * 0.50f)
                val b = Offset(w * 0.72f, h * 0.26f)
                val c = Offset(w * 0.72f, h * 0.74f)
                drawLine(tint, a, b, strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, a, c, strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.11f, center = a, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = b, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = c, style = stroke)
            }
            AndBadgeGlyph.CLOCK -> {
                drawCircle(tint, radius = w * 0.36f, center = Offset(w * 0.50f, h * 0.52f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.32f), Offset(w * 0.50f, h * 0.52f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.66f, h * 0.60f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            AndBadgeGlyph.LOCK -> {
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

// =========================================================================
//  2. 积分排行榜（我的战绩卡 + 前三领奖台 + 相对进度榜单）
// =========================================================================

@Composable
fun RankingScreen(onBack: () -> Unit) {
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var me by remember { mutableStateOf<JSONObject?>(null) }
    var totalPeople by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(tick) {
        loading = items.isEmpty()
        err = ""
        try {
            val r = KbApi.ranking()
            items = r.optJSONArray("top")?.objects() ?: emptyList()
            totalPeople = r.optInt("total", items.size)
            me = r.optJSONObject("me")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (items.isEmpty()) err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "积分排行榜", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("排行榜加载失败：$err", onRetry = { tick++ })
            items.isEmpty() -> KbEmpty("★", "暂无排行数据")
            else -> {
                val maxPts = (items.firstOrNull()?.optInt("points", 1) ?: 1).coerceAtLeast(1)
                val myUsername = me?.optString("username").orEmpty()
                val myRank = me?.optInt("rank", 0) ?: 0
                val myPoints = me?.optInt("points", 0) ?: 0
                val myLv = grLevelOf(myPoints)
                val beatPct = if (totalPeople > 1 && myRank > 0) {
                    (((totalPeople - myRank).coerceAtLeast(0) * 100) / totalPeople)
                } else 0
                val prevPts = if (myRank > 1) items.firstOrNull { it.optInt("rank", 0) == myRank - 1 }?.optInt("points", 0) else null
                val gap = if (prevPts != null && prevPts > myPoints) prevPts - myPoints else null

                val podiumRaw = items.take(3)
                val podium = when (podiumRaw.size) {
                    3 -> listOf(podiumRaw[1], podiumRaw[0], podiumRaw[2])
                    else -> podiumRaw
                }
                val rest = if (items.size > 3) items.drop(3) else emptyList()

                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 我的战绩卡
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF4F86FF), Color(0xFF6366F1))))
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        if (myRank > 0) "第 $myRank 名" else "暂未上榜",
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color.White.copy(alpha = 0.22f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text("Lv${myLv.level} · ${myLv.title}", fontSize = 10.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    buildString {
                                        append("共 $totalPeople 人参与")
                                        if (beatPct > 0) append(" · 领先 $beatPct%")
                                        if (gap != null) append(" · 距前一名差 $gap 分")
                                    },
                                    fontSize = 11.5.sp,
                                    color = Color.White.copy(alpha = 0.88f),
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    "$myPoints",
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                                Text("我的积分", fontSize = 10.5.sp, color = Color.White.copy(alpha = 0.85f))
                            }
                        }
                    }

                    // 前三领奖台
                    item {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            for (u in podium) {
                                val rk = u.optInt("rank", 1)
                                val pts = u.optInt("points", 0)
                                val nm = u.optString("displayName").ifBlank { u.optString("username") }
                                val isMe = u.optString("username").equals(myUsername, ignoreCase = true)
                                val accent = when (rk) {
                                    1 -> GrGold
                                    2 -> GrSilver
                                    else -> GrBronze
                                }
                                val isFirst = rk == 1
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .padding(top = if (isFirst) 0.dp else 12.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(
                                            if (isFirst || isMe) 1.4.dp else 1.dp,
                                            if (isFirst) accent.copy(alpha = 0.6f)
                                            else if (isMe) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                            RoundedCornerShape(16.dp),
                                        )
                                        .padding(horizontal = 8.dp, vertical = if (isFirst) 14.dp else 11.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(accent.copy(alpha = 0.13f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        AndroidBadgeVectorIcon(AndBadgeGlyph.CROWN, accent, Modifier.size(11.dp))
                                        Text(
                                            if (isFirst) "榜首" else "第 $rk 名",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = accent,
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Box(
                                        Modifier
                                            .size(if (isFirst) 44.dp else 38.dp)
                                            .clip(CircleShape)
                                            .background(accent.copy(alpha = 0.14f))
                                            .border(1.2.dp, accent.copy(alpha = 0.45f), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(nm.take(1).uppercase(), fontSize = if (isFirst) 17.sp else 15.sp, fontWeight = FontWeight.Bold, color = accent)
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(nm, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Lv${grLevelOf(pts).level}", fontSize = 10.sp, color = KbTextDim)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "$pts 分",
                                        fontSize = if (isFirst) 15.sp else 13.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = accent,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                        }
                    }

                    // 其余榜单
                    if (rest.isNotEmpty()) {
                        itemsIndexed(rest, key = { i, it -> it.optString("username", "u$i") + "#" + i }) { _, u ->
                            val rk = u.optInt("rank", 0)
                            val pts = u.optInt("points", 0)
                            val uname = u.optString("username")
                            val nm = u.optString("displayName").ifBlank { uname }
                            val isMe = uname.equals(myUsername, ignoreCase = true)
                            val avCol = grAvatarColor(uname)
                            val ratio = (pts.toFloat() / maxPts.toFloat()).coerceIn(0.05f, 1f)

                            KbCard(
                                Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isMe) Modifier.border(1.2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                                        else Modifier
                                    )
                            ) {
                                Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "#$rk",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isMe) MaterialTheme.colorScheme.primary else KbTextDim,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                        modifier = Modifier.width(32.dp),
                                    )
                                    Box(
                                        Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(avCol.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(nm.take(1).uppercase(), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = avCol)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(
                                                nm,
                                                fontSize = 13.5.sp,
                                                fontWeight = if (isMe) FontWeight.Bold else FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (isMe) {
                                                Box(
                                                    Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(MaterialTheme.colorScheme.primary)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                ) { Text("我", fontSize = 9.5.sp, color = Color.White, fontWeight = FontWeight.Bold) }
                                            }
                                            Text("Lv${grLevelOf(pts).level}", fontSize = 10.sp, color = KbTextDim)
                                        }
                                        Spacer(Modifier.height(5.dp))
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(ratio)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(
                                                        if (isMe) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                                    ),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "$pts 分",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isMe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            "积分口径：账号累计获得积分（每笔增减流水见「我的 → 积分明细」）",
                            fontSize = 11.sp,
                            color = KbTextDim,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

// =========================================================================
//  3. 积分明细（收支概览卡 + 后端类型筛选 + 彩色分类流水）
// =========================================================================

private val AND_POINT_TYPES = listOf(
    "" to "全部",
    "LOGIN" to "每日登录",
    "PUBLISH" to "发布文章",
    "HOT" to "热帖奖励",
    "COURSE" to "课程学习",
    "EXAM" to "考试奖励",
    "ADJUST" to "管理员调整",
    "SYSTEM" to "系统调整",
)

private fun andPointTypeMeta(type: String): Pair<String, Color> = when (type.uppercase()) {
    "LOGIN" -> "登录" to Color(0xFF6366F1)
    "PUBLISH", "DOC_PUBLISH" -> "发文" to Color(0xFF16A34A)
    "HOT" -> "热帖" to Color(0xFFD97706)
    "COURSE", "CHAPTER" -> "课程" to Color(0xFF0284C7)
    "EXAM", "PAPER" -> "考试" to Color(0xFF7C3AED)
    "ADJUST" -> "调整" to Color(0xFF475569)
    "SYSTEM" -> "系统" to Color(0xFF64748B)
    "COMMENT" -> "评论" to Color(0xFF2563EB)
    "LIKE" -> "点赞" to Color(0xFFE11D48)
    "CHECKIN" -> "签到" to Color(0xFF059669)
    else -> "变动" to Color(0xFF64748B)
}

@Composable
fun PointsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var earned by remember { mutableIntStateOf(0) }
    var spent by remember { mutableIntStateOf(0) }
    var activeType by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }

    fun load(p: Int, t: String = activeType) {
        loading = true
        err = ""
        scope.launch {
            try {
                val r = KbApi.pointsLog(p, t)
                items = r.optJSONArray("content")?.objects() ?: emptyList()
                total = r.optInt("total", items.size)
                earned = r.optInt("earned", 0)
                spent = r.optInt("spent", 0)
                page = p
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load(0, "") }

    val spentAbs = kotlin.math.abs(spent)
    val latestBal = items.firstOrNull()?.optInt("balance", earned - spentAbs) ?: (earned - spentAbs)

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "积分明细", onBack = onBack) {
            TextButton(onClick = { load(0, activeType) }) { Text("刷新", fontSize = 13.sp) }
        }

        // 顶部汇总概览卡 + 类型筛选（始终固定展示，切筛选不跳动）
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFFEA580C))))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("最近结余", fontSize = 11.5.sp, color = Color.White.copy(alpha = 0.88f))
                    Text(
                        "$latestBal",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text("共 $total 条流水", fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
                }
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("累计获得", fontSize = 11.5.sp, color = Color.White.copy(alpha = 0.85f))
                        Text("+$earned", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White, style = TextStyle(fontFeatureSettings = "tnum"))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("累计支出", fontSize = 11.5.sp, color = Color.White.copy(alpha = 0.85f))
                        Text("-$spentAbs", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White, style = TextStyle(fontFeatureSettings = "tnum"))
                    }
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((code, label) in AND_POINT_TYPES) {
                    GrFilterPill(label, activeType == code) {
                        activeType = code
                        load(0, code)
                    }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> KbLoading()
                err.isNotEmpty() -> KbError("积分明细加载失败：$err", onRetry = { load(page, activeType) })
                items.isEmpty() -> KbEmpty("¥", if (activeType.isEmpty()) "暂无积分记录" else "该类型下暂无积分流水")
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items, key = { it.optLong("id", it.hashCode().toLong()) }) { l ->
                        val pts = l.optInt("delta", l.optInt("points", 0))
                        val bal = l.optInt("balance", 0)
                        val (tLabel, tColor) = andPointTypeMeta(l.optString("type"))
                        KbCard(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(tColor.copy(alpha = 0.13f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(tLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tColor)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        l.optString("reason").ifBlank { tLabel },
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        formatDateTime(l.optString("createdAt")),
                                        fontSize = 11.sp,
                                        color = KbTextDim,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        (if (pts > 0) "+" else "") + "$pts",
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (pts > 0) KbGreen else if (pts < 0) KbRed else KbTextDim,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                    Text(
                                        "余 $bal",
                                        fontSize = 10.5.sp,
                                        color = KbTextDim,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                        }
                    }

                    item {
                        HorizontalDivider(Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (page > 0) {
                                TextButton(onClick = { load(page - 1, activeType) }) { Text("上一页") }
                            }
                            Text(
                                "第 ${page + 1} 页 · 共 $total 条",
                                fontSize = 12.sp,
                                color = KbTextDim,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(horizontal = 10.dp),
                            )
                            if ((page + 1) * 20 < total) {
                                TextButton(onClick = { load(page + 1, activeType) }) { Text("下一页") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GrFilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else KbTextDim,
        )
    }
}
