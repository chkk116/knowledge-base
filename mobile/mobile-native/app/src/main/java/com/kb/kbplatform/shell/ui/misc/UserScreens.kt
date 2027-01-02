/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.misc

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.kb.kbplatform.shell.str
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects

import com.kb.kbplatform.shell.ui.common.KbAvatarContent
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbImageLightbox
import com.kb.kbplatform.shell.ui.common.LightboxImage
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbReportDialog
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class MobileLevelInfo(
    val level: Int,
    val title: String,
    val nextTitle: String?,
    val progress: Float,
    val pointsToNext: Long,
)

private val MOBILE_LEVEL_TIERS = listOf(
    0L to "萌新",
    50L to "见习写手",
    150L to "写手",
    350L to "活跃写手",
    700L to "博主",
    1200L to "资深博主",
    2000L to "大V",
    3500L to "文章宗师",
    6000L to "帖子传奇",
    10000L to "帖子王",
)

private fun mobileLevelOf(points: Long): MobileLevelInfo {
    val pts = points.coerceAtLeast(0L)
    var idx = 0
    for (i in MOBILE_LEVEL_TIERS.indices) {
        if (pts >= MOBILE_LEVEL_TIERS[i].first) idx = i else break
    }
    val cur = MOBILE_LEVEL_TIERS[idx]
    val nxt = MOBILE_LEVEL_TIERS.getOrNull(idx + 1)
    val progress = if (nxt == null) 1f else {
        ((pts - cur.first).toFloat() / (nxt.first - cur.first).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    }
    val toNext = if (nxt == null) 0L else (nxt.first - pts).coerceAtLeast(0L)
    return MobileLevelInfo(idx + 1, cur.second, nxt?.second, progress, toNext)
}

private fun resolveMobileAvatarUrl(raw: String): String {
    val s = raw.trim()
    return when {
        s.isEmpty() || s.startsWith("//") -> ""
        s.startsWith("http://", true) || s.startsWith("https://", true) -> s
        s.startsWith("/") -> AppConfig.effectiveBaseUrl.trimEnd('/') + s
        else -> ""
    }
}

private fun mobileBadgeAccent(tier: String, colorHex: String): Color {
    val hex = colorHex.trim().removePrefix("#")
    if (hex.length == 6) {
        val parsed = hex.toLongOrNull(16)
        if (parsed != null) return Color(0xFF000000L or parsed)
    }
    return when (tier.lowercase()) {
        "gold", "legend" -> Color(0xFFD97706)
        "silver", "epic" -> Color(0xFF6366F1)
        "rare" -> Color(0xFF0EA5E9)
        else -> Color(0xFF4F46E5)
    }
}

/** 用户主页（对齐 Web UserProfile.vue 与桌面端 UserProfileView）：封面 + 真实头像 + 等级/数据 + 勋章 + 文章/关注/粉丝 */
@Composable
fun UserProfileScreen(
    userId: Long,
    onBack: () -> Unit,
    openPost: (Long, String) -> Unit,
    openChat: (Long, String) -> Unit = { _, _ -> },
    openUser: (Long) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var card by remember(userId) { mutableStateOf<JSONObject?>(null) }
    var articles by remember(userId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var badges by remember(userId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var selectedBadgeId by remember(userId) { mutableStateOf<String?>(null) }
    var following by remember(userId) { mutableStateOf(false) }
    var fansCount by remember(userId) { mutableLongStateOf(0L) }
    var followBusy by remember(userId) { mutableStateOf(false) }
    var activeTab by remember(userId) { mutableStateOf("articles") } // articles | following | followers

    var followingList by remember(userId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var followingLoaded by remember(userId) { mutableStateOf(false) }
    var followingPage by remember(userId) { mutableIntStateOf(0) }
    var followingMore by remember(userId) { mutableStateOf(false) }
    var followingLoading by remember(userId) { mutableStateOf(false) }

    var followersList by remember(userId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var followersLoaded by remember(userId) { mutableStateOf(false) }
    var followersPage by remember(userId) { mutableIntStateOf(0) }
    var followersMore by remember(userId) { mutableStateOf(false) }
    var followersLoading by remember(userId) { mutableStateOf(false) }

    var state by remember(userId) { mutableStateOf(L2.Loading) }
    var reportUser by remember(userId) { mutableStateOf(false) }
    var profileMsg by remember(userId) { mutableStateOf("") }
    var previewAvatar by remember(userId) { mutableStateOf<String?>(null) }

    LaunchedEffect(userId) {
        try {
            val (c, arts, bds) = coroutineScope {
                val cardJob = async { KbApi.userCard(userId) }
                val artsJob = async {
                    try { KbApi.userArticles(userId).objects() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                }
                val badgeJob = async {
                    try { KbApi.userBadges(userId).objects() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                }
                Triple(cardJob.await(), artsJob.await(), badgeJob.await())
            }
            card = c
            following = c.optBoolean("isFollowing", c.optBoolean("following", false))
            fansCount = c.optLong("fans", 0L)
            articles = arts
            badges = bds
            state = L2.Ok
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            profileMsg = e.message ?: "加载失败"
            state = if (card == null) L2.Empty else L2.Ok
        }
    }

    fun loadFollowing(append: Boolean) {
        if (followingLoading) return
        val nextPage = if (append) followingPage + 1 else 0
        followingLoading = true
        scope.launch {
            try {
                val list = KbApi.userFollowing(userId, page = nextPage, size = 50).objects()
                followingList = if (append) followingList + list else list
                followingPage = nextPage
                followingMore = list.size >= 50
                followingLoaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!append) followingList = emptyList()
                followingLoaded = true
            } finally {
                followingLoading = false
            }
        }
    }

    fun loadFollowers(append: Boolean) {
        if (followersLoading) return
        val nextPage = if (append) followersPage + 1 else 0
        followersLoading = true
        scope.launch {
            try {
                val list = KbApi.userFollowers(userId, page = nextPage, size = 50).objects()
                followersList = if (append) followersList + list else list
                followersPage = nextPage
                followersMore = list.size >= 50
                followersLoaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!append) followersList = emptyList()
                followersLoaded = true
            } finally {
                followersLoading = false
            }
        }
    }

    fun switchTab(t: String) {
        activeTab = t
        if (t == "following" && !followingLoaded) loadFollowing(false)
        if (t == "followers" && !followersLoaded) loadFollowers(false)
    }

    if (reportUser) {
        KbReportDialog(
            targetType = "USER",
            targetId = userId,
            preview = card?.str("displayName").orEmpty().ifBlank { card?.str("username").orEmpty() },
            onDismiss = { reportUser = false },
            onResult = { profileMsg = it },
        )
    }

    previewAvatar?.let { url ->
        KbImageLightbox(
            images = listOf(LightboxImage(url = url, caption = card?.str("displayName").orEmpty())),
            initialIndex = 0,
            onDismiss = { previewAvatar = null },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .navigationBarsPadding()
    ) {
        TopBar(
            title = card?.str("displayName")?.takeIf { it.isNotBlank() } ?: "用户主页",
            onBack = onBack,
        )
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> KbEmpty("👤", "用户不存在")
            L2.Ok -> {
                val c = card
                val displayName = c?.str("displayName").orEmpty().ifBlank { "用户" }
                val avatarUrl = resolveMobileAvatarUrl(c?.str("avatar").orEmpty())
                val bio = c?.str("bio").orEmpty()
                val original = c?.optLong("original", articles.size.toLong()) ?: articles.size.toLong()
                val likes = c?.optLong("likes", 0L) ?: 0L
                val favorites = c?.optLong("favorites", 0L) ?: 0L
                val points = c?.optLong("points", 0L) ?: 0L
                val followingCount = c?.optLong("following", 0L) ?: 0L
                val codingAge = c?.optInt("codingAge", 0) ?: 0
                val displayBadge = c?.str("displayBadge").orEmpty()
                val levelInfo = remember(points) { mobileLevelOf(points) }
                val meId = TokenStore.info.value?.optLong("id", 0L) ?: 0L
                val isSelf = meId > 0L && userId == meId
                val isDeactivated = c?.optBoolean("deactivated", displayName == "已注销用户") == true

                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // ── 1. 顶部视觉名片（靛蓝克制封面 + 骑边高清头像 + 身份/等级 + 操作按钮 + 简介） ──
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth()) {
                                // 克制层次渐变封面
                                Canvas(Modifier.fillMaxWidth().height(112.dp)) {
                                    val w = size.width
                                    val h = size.height
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            listOf(Color(0xFF1E1B4B), Color(0xFF3730A3), Color(0xFF4F46E5)),
                                            start = Offset(0f, 0f),
                                            end = Offset(w, h),
                                        )
                                    )
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            listOf(Color(0x4D38BDF8), Color.Transparent),
                                            center = Offset(w * 0.85f, h * 0.2f),
                                            radius = h * 1.15f,
                                        ),
                                        radius = h * 1.15f,
                                        center = Offset(w * 0.85f, h * 0.2f),
                                    )
                                    val wave = Path().apply {
                                        moveTo(0f, h * 0.78f)
                                        cubicTo(w * 0.30f, h * 0.48f, w * 0.65f, h * 1.02f, w, h * 0.58f)
                                        lineTo(w, h)
                                        lineTo(0f, h)
                                        close()
                                    }
                                    drawPath(wave, color = Color.White.copy(alpha = 0.08f))
                                    val line = Path().apply {
                                        moveTo(0f, h * 0.78f)
                                        cubicTo(w * 0.30f, h * 0.48f, w * 0.65f, h * 1.02f, w, h * 0.58f)
                                    }
                                    drawPath(line, color = Color.White.copy(alpha = 0.18f), style = Stroke(width = 1.6f))
                                }

                                // 骑边圆形真实头像 + 右侧快捷操作
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, top = 74.dp),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Box(
                                        Modifier
                                            .size(76.dp)
                                            .clip(CircleShape)
                                            .background(cs.surface)
                                            .padding(3.dp)
                                            .clip(CircleShape)
                                            .background(cs.primary.copy(alpha = 0.14f))
                                            .border(0.8.dp, cs.outline, CircleShape)
                                            .clickable(enabled = avatarUrl.isNotEmpty()) {
                                                if (avatarUrl.isNotEmpty()) previewAvatar = avatarUrl
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        KbAvatarContent(
                                            url = avatarUrl,
                                            fallbackText = displayName,
                                            fontSize = 26.sp,
                                            tint = cs.primary,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }

                                    if (!isSelf && !isDeactivated) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(bottom = 2.dp),
                                        ) {
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(if (following) cs.surfaceVariant else cs.primary)
                                                    .border(
                                                        1.dp,
                                                        if (following) cs.outline else Color.Transparent,
                                                        RoundedCornerShape(9.dp),
                                                    )
                                                    .clickable(enabled = !followBusy) {
                                                        followBusy = true
                                                        val target = !following
                                                        scope.launch {
                                                            try {
                                                                KbApi.followUser(userId, target)
                                                                following = target
                                                                fansCount = (fansCount + if (target) 1L else -1L).coerceAtLeast(0L)
                                                            } catch (e: CancellationException) {
                                                                throw e
                                                            } catch (_: Exception) {
                                                                profileMsg = "操作失败，请重试"
                                                            } finally {
                                                                followBusy = false
                                                            }
                                                        }
                                                    }
                                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                            ) {
                                                Text(
                                                    when {
                                                        followBusy -> "处理中…"
                                                        following -> "✓ 已关注"
                                                        else -> "+ 关注"
                                                    },
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (following) cs.onSurfaceVariant else Color.White,
                                                )
                                            }
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(cs.surface)
                                                    .border(1.dp, cs.outline, RoundedCornerShape(9.dp))
                                                    .clickable { openChat(userId, displayName) }
                                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                            ) {
                                                Text("发私信", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                                            }
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(cs.surfaceVariant)
                                                    .clickable { reportUser = true }
                                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                            ) {
                                                Text("举报", fontSize = 11.5.sp, color = KbTextDim)
                                            }
                                        }
                                    }
                                }
                            }

                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        displayName,
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isDeactivated) cs.surfaceVariant else cs.primary.copy(alpha = 0.12f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            if (isDeactivated) "账号已注销" else "Lv${levelInfo.level} · ${levelInfo.title}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isDeactivated) KbTextDim else cs.primary,
                                        )
                                    }
                                }
                                if (codingAge > 0 || displayBadge.isNotBlank() || badges.isNotEmpty()) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (codingAge > 0) {
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(cs.surfaceVariant)
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                            ) { Text("入驻 $codingAge 年", fontSize = 11.sp, color = cs.onSurfaceVariant) }
                                        }
                                        if (displayBadge.isNotBlank()) {
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(Color(0xFFFEF3C7))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                            ) { Text(displayBadge, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFFB45309)) }
                                        }
                                        if (badges.isNotEmpty()) {
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(Color(0xFFFFFBEB))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                            ) { Text("勋章 ${badges.size} 枚", fontSize = 11.sp, color = Color(0xFFB45309)) }
                                        }
                                    }
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(cs.surfaceVariant)
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                ) {
                                    Text(
                                        bio.ifBlank { if (isDeactivated) "该账号已注销" else "这个人很低调，还没有填写个人简介～" },
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp,
                                        color = if (bio.isNotBlank()) cs.onSurfaceVariant else KbTextDim,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (profileMsg.isNotEmpty()) {
                                    Text(profileMsg, fontSize = 11.5.sp, color = cs.primary)
                                }
                            }
                        }
                    }

                    // ── 2. 创作数据与等级进度卡 ──
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf(
                                    Triple("原创", original, cs.primary),
                                    Triple("获赞", likes, Color(0xFFEF4444)),
                                    Triple("被藏", favorites, Color(0xFFD97706)),
                                    Triple("积分", points, Color(0xFF059669)),
                                ).forEach { (lb, v, col) ->
                                    Column(
                                        Modifier.weight(1f),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            v.toString(),
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = col,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                        Text(lb, fontSize = 11.sp, color = KbTextDim)
                                    }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        "Lv${levelInfo.level} ${levelInfo.title}",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        if (levelInfo.nextTitle != null) "距 ${levelInfo.nextTitle} 还差 ${levelInfo.pointsToNext}" else "已达最高等级",
                                        fontSize = 11.sp,
                                        color = KbTextDim,
                                    )
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(cs.surfaceVariant),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(levelInfo.progress.coerceIn(0.03f, 1f))
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(cs.primary),
                                    )
                                }
                            }
                        }
                    }

                    // ── 3. 已获得荣誉勋章条（可横向滑动并点击查看说明） ──
                    if (badges.isNotEmpty()) {
                        KbCard(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text("荣誉勋章", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                                    Text("${badges.size}", fontSize = 11.5.sp, color = KbTextDim)
                                }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    badges.forEach { b ->
                                        val bid = b.str("id")
                                        val bname = b.str("name").ifBlank { bid }
                                        val accent = mobileBadgeAccent(b.str("tier"), b.str("color"))
                                        val sel = selectedBadgeId == bid
                                        Row(
                                            Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(accent.copy(alpha = if (sel) 0.18f else 0.10f))
                                                .border(
                                                    if (sel) 1.2.dp else 0.8.dp,
                                                    accent.copy(alpha = if (sel) 0.75f else 0.32f),
                                                    RoundedCornerShape(999.dp),
                                                )
                                                .clickable { selectedBadgeId = if (sel) null else bid }
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Box(
                                                Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(accent),
                                            )
                                            Text(bname, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                                        }
                                    }
                                }
                                val chosen = badges.firstOrNull { it.str("id") == selectedBadgeId }
                                val chosenDesc = chosen?.str("desc").orEmpty()
                                if (chosen != null && chosenDesc.isNotBlank()) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(cs.surfaceVariant)
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            "${chosen.str("name")}：$chosenDesc",
                                            fontSize = 11.5.sp,
                                            color = cs.onSurfaceVariant,
                                            lineHeight = 17.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ── 4. 文章 / 关注 / 粉丝 三栏切换卡 ──
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    Triple("articles", "文章", original),
                                    Triple("following", "关注", followingCount),
                                    Triple("followers", "粉丝", fansCount),
                                ).forEach { (key, label, cnt) ->
                                    val on = activeTab == key
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (on) cs.primary.copy(alpha = 0.12f) else cs.surfaceVariant)
                                            .clickable { switchTab(key) }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "$label $cnt",
                                            fontSize = 12.5.sp,
                                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                            color = if (on) cs.primary else cs.onSurfaceVariant,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = cs.outline.copy(alpha = 0.6f))

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when (activeTab) {
                                    "articles" -> {
                                        if (articles.isEmpty()) {
                                            Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                                                Text("还没有公开文章", fontSize = 13.sp, color = KbTextDim)
                                            }
                                        } else {
                                            articles.forEachIndexed { idx, d ->
                                                val title = d.optString("title").ifBlank { "未命名" }
                                                val cat = d.str("category")
                                                val views = d.optInt("views", 0)
                                                val docLikes = d.optInt("likes", 0)
                                                val snippet = d.str("snippet")
                                                Column(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .clickable { openPost(d.optLong("id", 0), title) }
                                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Text(
                                                        title,
                                                        fontSize = 14.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = cs.onSurface,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    if (snippet.isNotBlank()) {
                                                        Text(
                                                            snippet,
                                                            fontSize = 12.sp,
                                                            color = cs.onSurfaceVariant,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        if (cat.isNotBlank()) {
                                                            Box(
                                                                Modifier
                                                                    .clip(RoundedCornerShape(5.dp))
                                                                    .background(cs.primary.copy(alpha = 0.10f))
                                                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                                            ) { Text(cat, fontSize = 10.5.sp, color = cs.primary) }
                                                        }
                                                        Text(
                                                            listOfNotNull(
                                                                "$views 浏览",
                                                                if (docLikes > 0) "$docLikes 赞" else null,
                                                                formatDateTime(d.optString("updatedAt")).takeIf { it.isNotBlank() },
                                                            ).joinToString(" · "),
                                                            fontSize = 11.sp,
                                                            color = KbTextDim,
                                                        )
                                                    }
                                                }
                                                if (idx < articles.lastIndex) {
                                                    HorizontalDivider(color = cs.outline.copy(alpha = 0.45f))
                                                }
                                            }
                                        }
                                    }
                                    "following" -> {
                                        MobileProfileUserList(
                                            list = followingList,
                                            loading = followingLoading,
                                            hasMore = followingMore,
                                            emptyText = "还没有关注任何人",
                                            onLoadMore = { loadFollowing(true) },
                                            onOpenUser = { uid -> if (uid != userId) openUser(uid) },
                                        )
                                    }
                                    "followers" -> {
                                        MobileProfileUserList(
                                            list = followersList,
                                            loading = followersLoading,
                                            hasMore = followersMore,
                                            emptyText = "还没有粉丝",
                                            onLoadMore = { loadFollowers(true) },
                                            onOpenUser = { uid -> if (uid != userId) openUser(uid) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun MobileProfileUserList(
    list: List<JSONObject>,
    loading: Boolean,
    hasMore: Boolean,
    emptyText: String,
    onLoadMore: () -> Unit,
    onOpenUser: (Long) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    when {
        loading && list.isEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
            Text("加载中…", fontSize = 12.5.sp, color = KbTextDim)
        }
        list.isEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
            Text(emptyText, fontSize = 13.sp, color = KbTextDim)
        }
        else -> {
            list.forEachIndexed { idx, u ->
                val uid = u.optLong("id", 0L)
                val name = u.str("displayName").ifBlank { "用户 #$uid" }
                val avatar = resolveMobileAvatarUrl(u.str("avatar"))
                val bio = u.str("bio")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = uid > 0L) { onOpenUser(uid) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(cs.primary.copy(alpha = 0.12f))
                            .border(0.6.dp, cs.outline, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        KbAvatarContent(
                            url = avatar,
                            fallbackText = name,
                            fontSize = 16.sp,
                            tint = cs.primary,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            bio.ifBlank { "这个人还没有填写简介" },
                            fontSize = 12.sp,
                            color = KbTextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text("›", fontSize = 16.sp, color = KbTextDim)
                }
                if (idx < list.lastIndex) {
                    HorizontalDivider(color = cs.outline.copy(alpha = 0.45f))
                }
            }
            if (hasMore) {
                Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                    TextButton(enabled = !loading, onClick = onLoadMore) {
                        Text(if (loading) "加载中…" else "加载更多", fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}

/** 帖子/文章页（对标 MobilePostView）：正文 + 互动（点赞/收藏/订阅）+ 评论区（列表 + 发表 + 评论点赞） */
@Composable
fun PostViewScreen(
    postId: Long,
    titleHint: String,
    onBack: () -> Unit,
    openRoute: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var article by remember { mutableStateOf<JSONObject?>(null) }
    var comments by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var likedCommentIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var input by remember { mutableStateOf("") }
    var posting by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf(L2.Loading) }
    var authorId by remember { mutableLongStateOf(0L) }
    // 互动状态：点赞 / 收藏 / 订阅（后端只允许对已发布内容互动，403 文案直接透出）
    var liked by remember { mutableStateOf(false) }
    var likeCount by remember { mutableIntStateOf(0) }
    var faved by remember { mutableStateOf(false) }
    var subscribed by remember { mutableStateOf(false) }
    var subCount by remember { mutableLongStateOf(0L) }
    var msg by remember { mutableStateOf("") }
    var related by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var replyTo by remember { mutableStateOf<JSONObject?>(null) }
    var commentSort by remember { mutableStateOf("latest") } // latest | hot
    var expandedReplyRoots by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var lastPokeAtMs by remember { mutableLongStateOf(0L) }
    // 评论管理：自己的可删、别人的可举报
    val meId = TokenStore.info.value?.optLong("id", 0L) ?: 0L
    var delComment by remember { mutableStateOf<JSONObject?>(null) }
    var reportTarget by remember { mutableStateOf<JSONObject?>(null) }
    var reportReason by remember { mutableStateOf("垃圾广告") }
    var reportDetail by remember { mutableStateOf("") }
    // 举报整篇文章（顶栏入口）
    var reportPost by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current

    // @提及与拍一拍候选用户：文章作者优先 + 本帖评论区去重参与者
    val mentionTargets = remember(article, comments) {
        val seen = LinkedHashSet<String>()
        val list = ArrayList<CommentTargetUser>()
        val authorUser = article?.str("ownerUsername")?.takeIf { it.isNotBlank() }
        val authorDisplay = article?.str("ownerName")?.takeIf { it.isNotBlank() } ?: authorUser.orEmpty()
        if (!authorUser.isNullOrBlank() && seen.add(authorUser)) {
            list.add(CommentTargetUser(authorUser, authorDisplay, "作者"))
        }
        comments.forEach { c ->
            val u = c.optString("username").takeIf { it.isNotBlank() && it != "null" && it != "匿名" }
            if (u != null && seen.add(u)) {
                list.add(CommentTargetUser(u, commentDisplayName(c)))
            }
        }
        list
    }

    fun loadComments() {
        scope.launch {
            coroutineScope {
                launch {
                    try { comments = KbApi.articleComments(postId).objects() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    try { likedCommentIds = KbApi.myCommentLikeIds() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
            }
        }
    }

    fun submitComment(rawText: String, parentIdOverride: Long?, clearInput: Boolean, toastText: String = "") {
        val html = serializeCommentInputToHtml(rawText)
        if (html.isBlank() || posting) return
        posting = true
        scope.launch {
            try {
                KbApi.postComment(postId, html, parentIdOverride)
                if (clearInput) {
                    input = ""
                    replyTo = null
                }
                loadComments()
                if (toastText.isNotEmpty()) {
                    android.widget.Toast.makeText(ctx, toastText, android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg = e.message ?: "评论失败"
            } finally {
                posting = false
            }
        }
    }

    fun quickPokeCommenter(username: String, displayName: String, threadRootId: Long) {
        val now = System.currentTimeMillis()
        if (now - lastPokeAtMs < 2000L || posting) return
        lastPokeAtMs = now
        submitComment(
            rawText = "👋 拍了拍 @$username 的肩膀",
            parentIdOverride = threadRootId,
            clearInput = false,
            toastText = "拍了拍 $displayName 👋",
        )
    }

    LaunchedEffect(postId) {
        try {
            // 7 路并发：正文详情与评论/点赞/收藏/订阅/相关阅读同时起飞，正文回包立刻渲染，辅助态就地回填
            coroutineScope {
                val detailJob = async { KbApi.articleDetail(postId) }
                launch {
                    try { comments = KbApi.articleComments(postId).objects() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    try { likedCommentIds = KbApi.myCommentLikeIds() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    try { liked = postId in KbApi.myLikeIds() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    // 收藏状态必须与点赞一样从服务端回填：否则首次点「收藏」实际是取消收藏
                    try { faved = postId in KbApi.myFavoriteIds() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    try {
                        val sub = KbApi.docSubscription(postId)
                        subscribed = sub.first; subCount = sub.second
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    // 相关阅读是可选信息，失败留空不影响正文与评论
                    try { related = KbApi.relatedDocs(postId, 5).objects() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                val a = detailJob.await()
                article = a
                likeCount = a.optInt("likes")
                authorId = a.optLong("ownerId", a.optLong("userId", 0L))
                state = L2.Ok
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 同理：加载失败不能伪装成「文章不存在」
            msg = e.message ?: "加载失败"
            state = if (article == null) L2.Empty else L2.Ok
        }
    }

    // 删除自己的评论
    delComment?.let { dc ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { delComment = null },
            title = { Text("删除评论") },
            text = { Text("删除后不可恢复，确定删除这条评论吗？") },
            confirmButton = {
                TextButton(onClick = {
                    val id = dc.optLong("id", 0)
                    delComment = null
                    scope.launch {
                        runCatching { KbApi.deleteComment(id) }
                            .onFailure { msg = it.message ?: "删除失败" }
                        loadComments()
                    }
                }) { Text("删除", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { delComment = null }) { Text("取消") } }
        )
    }

    // 举报他人评论（原因必填；后端 10 分钟内同一对象只收一次）
    reportTarget?.let { rc ->
        val reasons = listOf("垃圾广告", "辱骂攻击", "违法违规", "侵权内容", "虚假信息", "其它")
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text("举报评论") },
            text = {
                Column {
                    Text("「${commentPlainPreview(rc.optString("content")).take(24)}」", fontSize = 12.sp, color = KbTextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    reasons.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { r ->
                                KbChip(r, selected = reportReason == r, onClick = { reportReason = r })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    OutlinedTextField(
                        value = reportDetail,
                        onValueChange = { reportDetail = it },
                        label = { Text("补充说明（选填）") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = rc.optLong("id", 0)
                    reportTarget = null
                    scope.launch {
                        runCatching { KbApi.reportContent("COMMENT", id, reportReason, reportDetail) }
                            .onSuccess { msg = "举报已提交，管理员会尽快处理" }
                            .onFailure { msg = it.message ?: "举报失败" }
                    }
                }) { Text("提交举报") }
            },
            dismissButton = { TextButton(onClick = { reportTarget = null }) { Text("取消") } }
        )
    }

    // 举报整篇文章（后端按 targetType=POST 处理，处置动作可下架）
    if (reportPost) {
        KbReportDialog(
            targetType = "POST",
            targetId = postId,
            preview = article?.optString("title").orEmpty(),
            onDismiss = { reportPost = false },
            onResult = { msg = it },
        )
    }

    val canEditArticle = authorId > 0L && (authorId == meId || TokenStore.hasPerm("POST_MANAGE") || TokenStore.info.value?.str("role") == "ADMIN")

    Column(Modifier.fillMaxSize()) {
        TopBar(title = titleHint.ifBlank { "文章" }, onBack = onBack, actions = {
            if (canEditArticle && postId > 0L) {
                TextButton(onClick = { openRoute("article-edit/$postId") }) {
                    Text("编辑", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(onClick = {
                val url = com.kb.kbplatform.shell.AppConfig.effectiveBaseUrl.trimEnd('/') + "/m/post/$postId"
                runCatching {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, "${titleHint.ifBlank { "文章" }}\n$url")
                    }
                    ctx.startActivity(android.content.Intent.createChooser(send, "分享文章"))
                }
            }) { Text("分享", fontSize = 13.sp) }
            TextButton(onClick = { reportPost = true }) { Text("举报", fontSize = 13.sp) }
        })
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> KbEmpty("📄", "文章不存在")
            L2.Ok -> Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    SelectionContainer {
                        Text(
                            article?.optString("title").orEmpty().ifBlank { "未命名" },
                            fontSize = 20.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "作者：${article?.str("ownerName").orEmpty().ifBlank { "—"}}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable(enabled = authorId > 0) {
                                openRoute("user/$authorId")
                            }
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            formatDateTime(article?.optString("updatedAt")),
                            fontSize = 11.sp, color = KbTextDim
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    // 互动栏：点一下立即变状态，失败回滚并透出后端文案
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KbChip(
                            text = (if (liked) "♥ " else "♡ ") + likeCount,
                            selected = liked,
                            onClick = {
                                scope.launch {
                                    val was = liked
                                    liked = !liked
                                    runCatching { KbApi.toggleLike(postId) }
                                        .onSuccess { (on, n) -> liked = on; likeCount = n }
                                        .onFailure { liked = was; msg = it.message ?: "点赞失败" }
                                }
                            }
                        )
                        KbChip(
                            text = if (faved) "★ 已收藏" else "☆ 收藏",
                            selected = faved,
                            onClick = {
                                scope.launch {
                                    val was = faved
                                    faved = !faved
                                    runCatching { KbApi.toggleFavorite(postId) }
                                        .onSuccess { faved = it }
                                        .onFailure { faved = was; msg = it.message ?: "收藏失败" }
                                }
                            }
                        )
                        KbChip(
                            text = (if (subscribed) "已订阅 " else "订阅 ") + subCount,
                            selected = subscribed,
                            onClick = {
                                scope.launch {
                                    runCatching { KbApi.setDocSubscribed(postId, !subscribed) }
                                        .onSuccess { subscribed = it.first; subCount = it.second }
                                        .onFailure { msg = it.message ?: "订阅失败" }
                                }
                            }
                        )
                    }
                    if (msg.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(msg, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    // N137：帖子正文图片一直显示 [OBJ]。根因是这条路径把整段 HTML 交给
                    // TextView + Html.ImageGetter：ImageGetter 在真机上拿不到图时会静默退化成
                    // 「拍平纯文本」，<img> 就变成 \uFFFC（界面上显示成 [OBJ]），而且无法补救。
                    // 改成按块拆分：文字段交给 AnnotatedString.fromHtml 保留行内样式，
                    // 图片段交给 Coil 的 AsyncImage 单独绘制——不再依赖 Html 的图片回调，
                    // 也就不存在「拿不到图就整段拍平」的退化路径（与文档阅读页口径一致）。
                    PostBody(article?.str("content").orEmpty())
                    Spacer(Modifier.height(20.dp))
                    // 相关阅读：同分类 + 标签重叠的文章（公开接口，失败就整块不出现）
                    if (related.isNotEmpty()) {
                        Text("相关阅读", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        related.forEach { r ->
                            val rid = r.optLong("id", 0)
                            KbCard(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable(enabled = rid > 0) {
                                        openRoute(
                                            "post/$rid?title=" +
                                                android.net.Uri.encode(r.optString("title"))
                                        )
                                    }
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(
                                        r.optString("title").ifBlank { "未命名" },
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val views = r.optInt("views", 0)
                                    Text(
                                        listOfNotNull(
                                            r.str("category").takeIf { it.isNotBlank() },
                                            r.str("ownerName").takeIf { it.isNotBlank() },
                                            if (views > 0) "$views 阅" else null,
                                        ).joinToString(" · "),
                                        fontSize = 11.sp, color = KbTextDim,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                    CommentListHeader(
                        totalCount = comments.size,
                        sort = commentSort,
                        onSortChange = { commentSort = it },
                    )
                    Spacer(Modifier.height(8.dp))
                    if (comments.isEmpty()) {
                        Text(
                            "还没有评论，快来发条带表情或拍一拍的互动评论吧",
                            fontSize = 12.5.sp,
                            color = KbTextDim,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    // 楼中楼：按 parentId 分组，顶层按最新/最热排序，子回复超 3 条可折叠展开
                    val byParent = remember(comments) { comments.groupBy { it.optLong("parentId", 0) } }
                    val sortedRoots = remember(byParent, commentSort) {
                        val roots = byParent[0L].orEmpty()
                        if (commentSort == "hot") {
                            roots.sortedWith(
                                compareByDescending<JSONObject> { it.optInt("likes", 0) }
                                    .thenByDescending { it.optString("createdAt") }
                            )
                        } else {
                            roots.sortedByDescending { it.optString("createdAt") }
                        }
                    }
                    sortedRoots.forEach { root ->
                        val rootId = root.optLong("id", 0)
                        val rootDisplay = commentDisplayName(root)
                        RichCommentCard(
                            c = root,
                            liked = rootId in likedCommentIds,
                            mine = root.optLong("userId", 0) == meId,
                            onLikedChange = { on ->
                                likedCommentIds = if (on) likedCommentIds + rootId else likedCommentIds - rootId
                            },
                            onReply = { replyTo = root },
                            onPoke = { u, d -> quickPokeCommenter(u, d, rootId) },
                            onDelete = { delComment = root },
                            onReport = { reportTarget = root; reportReason = "垃圾广告"; reportDetail = "" },
                            onOpenUser = { uid -> openRoute("user/$uid") },
                            onOpenRoute = openRoute,
                            onError = { e -> msg = e }
                        )
                        val replies = byParent[rootId].orEmpty()
                        val expanded = rootId in expandedReplyRoots
                        val shownReplies = if (expanded || replies.size <= 3) replies else replies.take(3)
                        shownReplies.forEach { child ->
                            val cid = child.optLong("id", 0)
                            RichCommentCard(
                                c = child,
                                liked = cid in likedCommentIds,
                                indent = true,
                                mine = child.optLong("userId", 0) == meId,
                                parentDisplayName = rootDisplay,
                                onLikedChange = { on ->
                                    likedCommentIds = if (on) likedCommentIds + cid else likedCommentIds - cid
                                },
                                onReply = { replyTo = root },
                                onPoke = { u, d -> quickPokeCommenter(u, d, rootId) },
                                onDelete = { delComment = child },
                                onReport = { reportTarget = child; reportReason = "垃圾广告"; reportDetail = "" },
                                onOpenUser = { uid -> openRoute("user/$uid") },
                                onOpenRoute = openRoute,
                                onError = { e -> msg = e }
                            )
                        }
                        if (replies.size > 3) {
                            TextButton(
                                onClick = {
                                    expandedReplyRoots = if (expanded) expandedReplyRoots - rootId else expandedReplyRoots + rootId
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.padding(start = 24.dp),
                            ) {
                                Text(
                                    if (expanded) "收起回复" else "展开其余 ${replies.size - 3} 条回复",
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
                PostCommentComposer(
                    input = input,
                    onInputChange = { input = it },
                    posting = posting,
                    replyTo = replyTo,
                    onCancelReply = { replyTo = null },
                    mentionTargets = mentionTargets,
                    defaultPokeTarget = mentionTargets.firstOrNull(),
                    onSendRaw = { rawText, parentOverride ->
                        val isDirectPoke = rawText != input
                        submitComment(
                            rawText = rawText,
                            parentIdOverride = parentOverride,
                            clearInput = !isDirectPoke,
                            toastText = if (isDirectPoke) "已拍一拍 👋" else "评论已发表",
                        )
                    },
                )
            }
        }
    }
}

/** 帖子正文的一段：HTML 文字段、图片段或音视频/内嵌媒体卡片 */
private sealed interface BodyBlock {
    data class Text(val html: String) : BodyBlock
    data class Image(val src: String, val alt: String) : BodyBlock
    data class Media(val kind: String, val src: String, val label: String) : BodyBlock
}

private val BODY_SRC_RE = Regex("\\ssrc=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_DATA_SRC_RE = Regex("\\sdata-src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_SRCSET_RE = Regex("\\s(?:data-)?srcset=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_ALT_RE = Regex("\\salt=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
private val BODY_TITLE_RE = Regex("\\stitle=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
private val BODY_TOKEN_RE = Regex(
    "<video[^>]*>.*?</video>|<video[^>]*/?>|<audio[^>]*>.*?</audio>|<audio[^>]*/?>|<iframe[^>]*>.*?</iframe>|<iframe[^>]*/?>|<img[^>]*>",
    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
)

private fun resolveBodyMediaUrl(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return ""
    return when {
        s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true) -> s
        s.startsWith("//") -> "https:$s"
        s.startsWith("/") -> com.kb.kbplatform.shell.AppConfig.effectiveBaseUrl.trimEnd('/') + s
        else -> s
    }
}

private fun mediaDisplayName(url: String, fallback: String): String {
    if (url.isBlank()) return fallback
    val path = runCatching { android.net.Uri.parse(url).lastPathSegment }.getOrNull().orEmpty()
    val decoded = runCatching { android.net.Uri.decode(path) }.getOrDefault(path).trim()
    if (decoded.isNotEmpty() && decoded.length <= 48) return decoded
    val host = runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()
    return if (host.isNotEmpty()) host else fallback
}

/**
 * 正文 HTML 拆成「文字段 / 图片 / 音视频与内嵌媒体」三类块（N137 + 媒体原生直开）。
 *
 * 为什么不再交给 `Html.fromHtml(...)` 一次性渲染：`ImageGetter` 在真机上拿不到图时
 * 会静默把整段拍平成纯文本，`<img>` 变成 \uFFFC（界面显示 [OBJ]），失败后没有任何补救。
 * 拆块之后图片由 Compose 的 AsyncImage 自己画，单张失败只影响那一张；
 * 视频 / 音频 / iframe 提取真实 src 渲染为可点击卡片，直接拉起系统播放器或浏览器查看。
 */
private fun splitPostBody(raw: String): List<BodyBlock> {
    if (raw.isBlank()) return emptyList()
    val out = ArrayList<BodyBlock>()
    var cursor = 0
    for (m in BODY_TOKEN_RE.findAll(raw)) {
        val before = raw.substring(cursor, m.range.first)
        if (before.isNotBlank()) out.add(BodyBlock.Text(before))
        val tag = m.value
        val lower = tag.lowercase()
        when {
            lower.startsWith("<img") -> {
                val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_SRCSET_RE.find(tag)?.groupValues?.get(1)
                        ?.split(',')?.firstOrNull()?.trim()?.split(' ')?.firstOrNull()
                    ?: ""
                val alt = BODY_ALT_RE.find(tag)?.groupValues?.get(1).orEmpty()
                out.add(BodyBlock.Image(src.trim(), alt))
            }
            lower.startsWith("<video") -> {
                val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: ""
                val abs = resolveBodyMediaUrl(src)
                val title = BODY_TITLE_RE.find(tag)?.groupValues?.get(1).orEmpty().ifBlank {
                    mediaDisplayName(abs, "视频内容")
                }
                out.add(BodyBlock.Media("video", abs, title))
            }
            lower.startsWith("<audio") -> {
                val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: ""
                val abs = resolveBodyMediaUrl(src)
                val title = BODY_TITLE_RE.find(tag)?.groupValues?.get(1).orEmpty().ifBlank {
                    mediaDisplayName(abs, "音频附件")
                }
                out.add(BodyBlock.Media("audio", abs, title))
            }
            else -> {
                val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: ""
                val abs = resolveBodyMediaUrl(src)
                val title = BODY_TITLE_RE.find(tag)?.groupValues?.get(1).orEmpty().ifBlank {
                    mediaDisplayName(abs, "内嵌网页内容")
                }
                out.add(BodyBlock.Media("iframe", abs, title))
            }
        }
        cursor = m.range.last + 1
    }
    val tail = raw.substring(cursor)
    if (tail.isNotBlank()) out.add(BodyBlock.Text(tail))
    return out
}

/** 帖子正文渲染：文字段保留行内样式，图片段用 Coil 单独绘制并支持点击全屏缩放看原图，图块空壳给提示卡 */
@Composable
private fun PostBody(raw: String) {
    val ctx = LocalContext.current
    val blocks = remember(raw) { splitPostBody(raw) }
    val gallery = remember(blocks) {
        val imgs = ArrayList<LightboxImage>()
        val idxMap = HashMap<Int, Int>()
        blocks.forEachIndexed { bi, b ->
            if (b is BodyBlock.Image && b.src.isNotBlank() && !b.src.startsWith("/emojis/", ignoreCase = true)) {
                val thumb = resolveArticleImgUrl(b.src, width = 800)
                val full = resolveArticleFullImgUrl(b.src) ?: thumb
                if (full != null) {
                    idxMap[bi] = imgs.size
                    imgs.add(LightboxImage(url = full, caption = b.alt, fallbackUrl = thumb))
                }
            }
        }
        imgs to idxMap
    }
    val lightboxImages = gallery.first
    val blockToLightboxIdx = gallery.second
    var previewIndex by remember(raw) { mutableStateOf<Int?>(null) }

    val bodyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f)
    SelectionContainer {
        Column(Modifier.fillMaxWidth()) {
            blocks.forEachIndexed { bi, block ->
                when (block) {
                    is BodyBlock.Text -> Text(
                        AnnotatedString.fromHtml(block.html),
                        fontSize = 14.sp,
                        lineHeight = 23.sp,
                        color = bodyColor,
                    )
                    is BodyBlock.Image -> DisableSelection {
                        if (block.src.isBlank()) {
                            // 只有 alt 没有 src（思维导图 / 流程图空壳）：给提示卡，别留空白（同文档阅读页口径）
                            Text(
                                "📊 " + block.alt.ifBlank { "图表" } + "：该图块需要在 App 编辑页或网页端查看",
                                fontSize = 12.sp,
                                color = KbTextDim,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                            )
                        } else {
                            // 站内 /uploads/ 图走 /api/thumb?w=800 省流量；按真实比例居中展示并限制最大高度，避免小图被拉伸或长图占满屏
                            val abs = remember(block.src) { resolveArticleImgUrl(block.src, width = 800) }
                            var failed by remember(abs) { mutableStateOf(false) }
                            val lbIdx = blockToLightboxIdx[bi]
                            if (abs == null || failed) {
                                Text(
                                    if (block.alt.isNotBlank()) "图片加载失败：${block.alt}" else "图片加载失败",
                                    fontSize = 12.sp,
                                    color = KbTextDim,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                        .padding(12.dp),
                                )
                            } else {
                                Box(
                                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    coil.compose.AsyncImage(
                                        model = coil.request.ImageRequest.Builder(ctx)
                                            .data(abs)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = block.alt.ifBlank { "点击查看大图" },
                                        contentScale = ContentScale.Fit,
                                        onError = { failed = true },
                                        modifier = Modifier
                                            .heightIn(max = 420.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .then(
                                                if (lbIdx != null) Modifier.clickable { previewIndex = lbIdx } else Modifier
                                            )
                                            .border(
                                                0.6.dp,
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                                RoundedCornerShape(10.dp),
                                            ),
                                    )
                                }
                            }
                        }
                    }
                    is BodyBlock.Media -> DisableSelection {
                        val hasUrl = block.src.startsWith("http://", ignoreCase = true) ||
                            block.src.startsWith("https://", ignoreCase = true)
                        val iconEmoji = when (block.kind) {
                            "video" -> "▶"
                            "audio" -> "♪"
                            else -> "↗"
                        }
                        val titlePrefix = when (block.kind) {
                            "video" -> "视频"
                            "audio" -> "音频"
                            else -> "内嵌内容"
                        }
                        val subHint = when {
                            !hasUrl -> "未附带可打开地址，请在网页端查看"
                            block.kind == "video" -> "点击调用播放器观看"
                            block.kind == "audio" -> "点击调用播放器收听"
                            else -> "点击在系统浏览器中查看"
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .border(
                                    0.8.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                    RoundedCornerShape(12.dp),
                                )
                                .then(
                                    if (hasUrl) {
                                        Modifier.clickable {
                                            val uri = android.net.Uri.parse(block.src)
                                            val opened = runCatching {
                                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                                    if (block.kind == "video") setDataAndType(uri, "video/*")
                                                    else if (block.kind == "audio") setDataAndType(uri, "audio/*")
                                                    else data = uri
                                                }
                                                ctx.startActivity(intent)
                                            }.isSuccess || runCatching {
                                                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
                                            }.isSuccess
                                            if (!opened) {
                                                android.widget.Toast.makeText(ctx, "未找到可打开该媒体的应用", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else Modifier,
                                )
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    iconEmoji,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "$titlePrefix · ${block.label}",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    subHint,
                                    fontSize = 11.5.sp,
                                    color = KbTextDim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    previewIndex?.let { idx ->
        KbImageLightbox(
            images = lightboxImages,
            initialIndex = idx,
            onDismiss = { previewIndex = null },
        )
    }
}


