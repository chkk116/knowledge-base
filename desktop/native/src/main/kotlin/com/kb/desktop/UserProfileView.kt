package com.kb.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// ---------- 等级换算（与 Web utils/level.js 10 档阈值完全对齐） ----------

internal data class UserLevelInfo(
    val level: Int,
    val title: String,
    val nextThreshold: Long?,
    val nextTitle: String?,
    val progress: Float,
    val pointsToNext: Long,
)

private val USER_LEVEL_TIERS: List<Pair<Long, String>> = listOf(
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

internal fun userLevelOf(points: Long): UserLevelInfo {
    val pts = points.coerceAtLeast(0L)
    var idx = 0
    for (i in USER_LEVEL_TIERS.indices) {
        if (pts >= USER_LEVEL_TIERS[i].first) idx = i else break
    }
    val cur = USER_LEVEL_TIERS[idx]
    val nxt = USER_LEVEL_TIERS.getOrNull(idx + 1)
    val progress = if (nxt == null) 1f else {
        val span = (nxt.first - cur.first).coerceAtLeast(1L)
        ((pts - cur.first).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }
    val toNext = if (nxt == null) 0L else (nxt.first - pts).coerceAtLeast(0L)
    return UserLevelInfo(
        level = idx + 1,
        title = cur.second,
        nextThreshold = nxt?.first,
        nextTitle = nxt?.second,
        progress = progress,
        pointsToNext = toNext,
    )
}

// ---------- 通用圆形真实头像（全桌面端文章作者卡 / 个人主页 / 关注粉丝列表共用） ----------

private val USER_AVATAR_GRADIENTS = listOf(
    Color(0xFF6366F1) to Color(0xFF4F46E5),
    Color(0xFF3B82F6) to Color(0xFF2563EB),
    Color(0xFF10B981) to Color(0xFF059669),
    Color(0xFFF59E0B) to Color(0xFFD97706),
    Color(0xFF8B5CF6) to Color(0xFF7C3AED),
    Color(0xFF0EA5E9) to Color(0xFF0284C7),
    Color(0xFFEC4899) to Color(0xFFDB2777),
)

@Composable
internal fun KbUserAvatar(
    name: String,
    avatarUrl: String,
    server: String,
    seed: Long,
    size: Dp,
    borderColor: Color = KbBorder,
    borderWidth: Dp = 1.dp,
    onClick: ((ImageBitmap, String) -> Unit)? = null,
) {
    val thumbUrl = remember(avatarUrl, server) {
        if (avatarUrl.isBlank()) "" else resolveDocImgUrl(avatarUrl, server, width = 240)
    }
    val fullUrl = remember(avatarUrl, server) {
        if (avatarUrl.isBlank()) "" else resolveDocMediaUrl(avatarUrl, server).ifEmpty { thumbUrl }
    }
    var bmp by remember(thumbUrl) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(thumbUrl) {
        if (thumbUrl.isBlank() || thumbUrl.endsWith(".svg", ignoreCase = true)) {
            bmp = null
            return@LaunchedEffect
        }
        bmp = withContext(Dispatchers.IO) { loadDocImgCached(thumbUrl) }
    }
    val idx = Math.floorMod(seed, USER_AVATAR_GRADIENTS.size.toLong()).toInt()
    val grad = USER_AVATAR_GRADIENTS[idx]
    val clickableMod = if (onClick != null && bmp != null) {
        Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { bmp?.let { onClick(it, fullUrl) } }
    } else Modifier

    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(grad.first, grad.second)))
            .border(borderWidth, borderColor, CircleShape)
            .then(clickableMod),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bmp
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                name.ifBlank { "?" }.trim().take(1).uppercase(),
                color = Color.White,
                fontSize = (size.value * 0.40f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

// ---------- 站点资料页封面图会话缓存 ----------

private object ProfileBgCache {
    private val map = ConcurrentHashMap<String, String>()
    fun get(server: String): String? = map[server]
    fun put(server: String, url: String) { map[server] = url }
}

private enum class ProfileTab { ARTICLES, FOLLOWING, FOLLOWERS }

// ---------- 他人公开详情页（桌面端全画布个人主页，对齐 Web UserProfile.vue） ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserProfileView(
    session: Session,
    userId: Long,
    myUserId: Long = 0L,
    currentDocId: Long? = null,
    canPopPrevious: Boolean = false,
    onBack: () -> Unit,
    onOpenUser: (Long) -> Unit,
    onOpenDoc: (Long) -> Unit,
    onSendDm: (Long, String) -> Unit,
    onEditMyProfile: () -> Unit,
) {
    val api = remember(session.server) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    var card by remember(userId) { mutableStateOf<AuthorCard?>(null) }
    var badges by remember(userId) { mutableStateOf<List<ApiClient.BadgeRow>>(emptyList()) }
    var selectedBadge by remember(userId) { mutableStateOf<ApiClient.BadgeRow?>(null) }
    var loading by remember(userId) { mutableStateOf(true) }
    var errMsg by remember(userId) { mutableStateOf<String?>(null) }
    var refreshTick by remember(userId) { mutableStateOf(0) }

    var activeTab by remember(userId) { mutableStateOf(ProfileTab.ARTICLES) }

    // 文章列表（分页加载）
    var articles by remember(userId) { mutableStateOf<List<DocSummary>>(emptyList()) }
    var articlesPage by remember(userId) { mutableStateOf(0) }
    var articlesMore by remember(userId) { mutableStateOf(false) }
    var articlesLoading by remember(userId) { mutableStateOf(true) }

    // 关注 / 粉丝列表（按 Tab 懒加载 + 分页）
    var followingList by remember(userId) { mutableStateOf<List<UserSocialRow>>(emptyList()) }
    var followingLoaded by remember(userId) { mutableStateOf(false) }
    var followingPage by remember(userId) { mutableStateOf(0) }
    var followingMore by remember(userId) { mutableStateOf(false) }
    var followingLoading by remember(userId) { mutableStateOf(false) }

    var followersList by remember(userId) { mutableStateOf<List<UserSocialRow>>(emptyList()) }
    var followersLoaded by remember(userId) { mutableStateOf(false) }
    var followersPage by remember(userId) { mutableStateOf(0) }
    var followersMore by remember(userId) { mutableStateOf(false) }
    var followersLoading by remember(userId) { mutableStateOf(false) }

    var followBusy by remember(userId) { mutableStateOf(false) }
    var actionNotice by remember(userId) { mutableStateOf<String?>(null) }
    var showReportDlg by remember(userId) { mutableStateOf(false) }
    var reportReason by remember(userId) { mutableStateOf("垃圾广告") }
    var reportDetail by remember(userId) { mutableStateOf("") }
    var reportBusy by remember(userId) { mutableStateOf(false) }

    // 封面背景图
    var coverUrl by remember(session.server) { mutableStateOf(ProfileBgCache.get(session.server).orEmpty()) }
    var coverBmp by remember(coverUrl) { mutableStateOf<ImageBitmap?>(null) }
    var lightboxImg by remember(userId) { mutableStateOf<Pair<ImageBitmap, String>?>(null) }

    // 主数据并发拉取
    LaunchedEffect(session.server, session.token, userId, refreshTick) {
        loading = card == null
        errMsg = null
        actionNotice = null
        try {
            coroutineScope {
                val cardJob = async { api.userCard(session.token, userId) }
                val badgeJob = async { runCatching { api.userBadges(session.token, userId) }.getOrDefault(emptyList()) }
                val artJob = async { runCatching { api.userPublishedArticles(session.token, userId, page = 0, size = 20) }.getOrDefault(emptyList()) }
                val bgJob = if (ProfileBgCache.get(session.server) == null) {
                    async { runCatching { api.siteProfileBg(session.token) }.getOrDefault("") }
                } else null

                val gotCard = cardJob.await()
                if (gotCard == null) {
                    errMsg = "该用户不存在或暂不可访问"
                } else {
                    card = gotCard
                }
                badges = badgeJob.await()
                val arts = artJob.await()
                articles = arts
                articlesPage = 0
                articlesMore = arts.size >= 20
                articlesLoading = false
                if (bgJob != null) {
                    val bg = bgJob.await()
                    ProfileBgCache.put(session.server, bg)
                    coverUrl = bg
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (card == null) errMsg = e.message ?: "加载用户主页失败"
        } finally {
            loading = false
            articlesLoading = false
        }
    }

    // 封面图异步解码
    LaunchedEffect(coverUrl, session.server) {
        if (coverUrl.isBlank()) {
            coverBmp = null
            return@LaunchedEffect
        }
        val resolved = resolveDocImgUrl(coverUrl, session.server, width = 1280)
        coverBmp = withContext(Dispatchers.IO) { loadDocImgCached(resolved) }
    }

    fun loadFollowing(append: Boolean) {
        if (followingLoading) return
        val nextPage = if (append) followingPage + 1 else 0
        followingLoading = true
        scope.launch {
            try {
                val list = api.userFollowing(session.token, userId, page = nextPage, size = 50)
                followingList = if (append) followingList + list else list
                followingPage = nextPage
                followingMore = list.size >= 50
                followingLoaded = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                actionNotice = e.message ?: "加载关注列表失败"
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
                val list = api.userFollowers(session.token, userId, page = nextPage, size = 50)
                followersList = if (append) followersList + list else list
                followersPage = nextPage
                followersMore = list.size >= 50
                followersLoaded = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                actionNotice = e.message ?: "加载粉丝列表失败"
            } finally {
                followersLoading = false
            }
        }
    }

    fun loadMoreArticles() {
        if (articlesLoading) return
        val nextPage = articlesPage + 1
        articlesLoading = true
        scope.launch {
            try {
                val more = api.userPublishedArticles(session.token, userId, page = nextPage, size = 20)
                articles = articles + more
                articlesPage = nextPage
                articlesMore = more.size >= 20
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                actionNotice = e.message ?: "加载更多文章失败"
            } finally {
                articlesLoading = false
            }
        }
    }

    fun switchTab(tab: ProfileTab) {
        activeTab = tab
        if (tab == ProfileTab.FOLLOWING && !followingLoaded) loadFollowing(append = false)
        if (tab == ProfileTab.FOLLOWERS && !followersLoaded) loadFollowers(append = false)
    }

    fun toggleFollow() {
        val c = card ?: return
        if (followBusy) return
        val target = !c.isFollowing
        followBusy = true
        actionNotice = null
        // 乐观更新，失败回滚
        val prev = c
        card = c.copy(
            isFollowing = target,
            fans = (c.fans + if (target) 1L else -1L).coerceAtLeast(0L),
        )
        scope.launch {
            try {
                val now = api.setFollow(session.token, c.id, target)
                card = card?.copy(
                    isFollowing = now,
                    fans = if (now == target) (card?.fans ?: prev.fans)
                    else (prev.fans + if (now) 1L else -1L).coerceAtLeast(0L),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                card = prev
                actionNotice = e.message ?: "操作失败，请稍后重试"
            } finally {
                followBusy = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(KbBg),
    ) {
        // 顶部精简导航条：返回 + 浏览器打开 + 刷新
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProfileNavGhostBtn(if (canPopPrevious) "← 返回上一位" else "← 返回") { onBack() }
            Text(
                card?.displayName?.takeIf { it.isNotBlank() }?.let { "$it 的主页" } ?: "用户主页",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = KbTextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            ProfileNavGhostBtn(if (loading) "刷新中…" else "刷新") {
                followingLoaded = false
                followersLoaded = false
                refreshTick++
            }
            if ((myUserId <= 0L || userId != myUserId) && card?.deactivated != true) {
                ProfileNavGhostBtn("举报") {
                    reportReason = "垃圾广告"
                    reportDetail = ""
                    showReportDlg = true
                }
            }
            ProfileNavGhostBtn("浏览器打开 ↗") { openInBrowser(session.server, "/user/$userId") }
        }
        HorizontalDivider(color = KbBorder)

        // 主体滚动画布
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 980.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val c = card
                when {
                    loading && c == null -> ProfileSkeleton()
                    errMsg != null && c == null -> Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(16.dp))
                            .padding(vertical = 48.dp, horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(errMsg ?: "加载失败", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                KbPrimaryAction("重新加载") { refreshTick++ }
                                KbGhostAction("返回") { onBack() }
                            }
                        }
                    }
                    c != null -> {
                        val levelInfo = remember(c.points) { userLevelOf(c.points) }
                        val isSelf = myUserId > 0L && c.id == myUserId
                        val wornBadgeRows = remember(c.wornBadges, badges) {
                            val byId = badges.associateBy { it.id }
                            c.wornBadges.mapNotNull { id ->
                                byId[id] ?: ApiClient.BadgeRow(
                                    id = id, name = id, desc = "", icon = "",
                                    earned = true, current = 0, threshold = 0, progress = 100, worn = true,
                                )
                            }
                        }

                        // ── 1. 顶部视觉 Hero 卡（封面横幅 + 骑边高清头像 + 身份/佩戴勋章 + 操作按钮 + 简介） ──
                        ProfileHeroCard(
                            card = c,
                            server = session.server,
                            coverBmp = coverBmp,
                            levelInfo = levelInfo,
                            wornBadges = wornBadgeRows,
                            earnedBadgeCount = badges.size,
                            isSelf = isSelf,
                            followBusy = followBusy,
                            actionNotice = actionNotice,
                            onAvatarClick = { bmp, url -> lightboxImg = bmp to url },
                            onToggleFollow = ::toggleFollow,
                            onSendDm = { onSendDm(c.id, c.displayName.ifBlank { "用户 ${c.id}" }) },
                            onEditMyProfile = onEditMyProfile,
                        )

                        // ── 2. 双栏内容区（宽屏 280dp 左栏 + 自适应右栏；窄屏自动单列堆叠） ──
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val wide = maxWidth >= 720.dp
                            val sideCol: @Composable (Modifier) -> Unit = { m ->
                                Column(m, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    ProfileMetricsCard(c, levelInfo)
                                    ProfileRelationCard(
                                        following = c.following,
                                        fans = c.fans,
                                        activeTab = activeTab,
                                        onPickTab = ::switchTab,
                                    )
                                    if (badges.isNotEmpty()) {
                                        ProfileBadgesCard(
                                            badges = badges,
                                            selected = selectedBadge,
                                            onSelect = { b -> selectedBadge = if (selectedBadge?.id == b.id) null else b },
                                        )
                                    }
                                }
                            }
                            val mainCol: @Composable (Modifier) -> Unit = { m ->
                                ProfileMainTabsCard(
                                    modifier = m,
                                    card = c,
                                    server = session.server,
                                    currentDocId = currentDocId,
                                    activeTab = activeTab,
                                    onTabChange = ::switchTab,
                                    articles = articles,
                                    articlesLoading = articlesLoading,
                                    articlesMore = articlesMore,
                                    onLoadMoreArticles = ::loadMoreArticles,
                                    onOpenDoc = onOpenDoc,
                                    followingList = followingList,
                                    followingLoading = followingLoading,
                                    followingMore = followingMore,
                                    onLoadMoreFollowing = { loadFollowing(append = true) },
                                    followersList = followersList,
                                    followersLoading = followersLoading,
                                    followersMore = followersMore,
                                    onLoadMoreFollowers = { loadFollowers(append = true) },
                                    onOpenUser = { uid -> if (uid != userId) onOpenUser(uid) },
                                )
                            }

                            if (wide) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    sideCol(Modifier.width(282.dp))
                                    mainCol(Modifier.weight(1f))
                                }
                            } else {
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    sideCol(Modifier.fillMaxWidth())
                                    mainCol(Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    lightboxImg?.let { (bmp, url) ->
        DocImageLightbox(bitmap = bmp, url = url, onDismiss = { lightboxImg = null })
    }

    if (showReportDlg) {
        val reasons = listOf("垃圾广告", "违规或不良信息", "抄袭或侵权", "冒充他人", "其他原因")
        KbDialog(
            onDismissRequest = { if (!reportBusy) showReportDlg = false },
            title = {
                Text(
                    "举报用户 · ${card?.displayName?.ifBlank { null } ?: "#$userId"}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                )
            },
            text = {
                Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("请选择举报原因（管理员核实后将按规范处理）：", fontSize = 12.sp, color = KbTextSub)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        reasons.forEach { r ->
                            val picked = reportReason == r
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (picked) Color(0xFFEEF2FF) else Color(0xFFF8FAFC))
                                    .border(
                                        1.dp,
                                        if (picked) KbPrimary else KbBorder,
                                        RoundedCornerShape(8.dp),
                                    )
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { reportReason = r }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    r,
                                    fontSize = 12.sp,
                                    color = if (picked) KbPrimary else KbTextMain,
                                    fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = reportDetail,
                        onValueChange = { if (it.length <= 500) reportDetail = it },
                        label = { Text("补充说明（选填）", fontSize = 12.sp) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                KbPrimaryAction(if (reportBusy) "提交中…" else "提交举报") {
                    if (reportBusy) return@KbPrimaryAction
                    reportBusy = true
                    scope.launch {
                        try {
                            api.reportContent(session.token, "USER", userId, reportReason, reportDetail.trim())
                            showReportDlg = false
                            actionNotice = "已收到你的举报，感谢共同维护社区环境"
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            actionNotice = e.message ?: "举报提交失败"
                            showReportDlg = false
                        } finally {
                            reportBusy = false
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !reportBusy, onClick = { showReportDlg = false }) {
                    Text("取消", fontSize = 12.sp)
                }
            },
        )
    }
}

// ---------- Hero 封面与身份卡 ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileHeroCard(
    card: AuthorCard,
    server: String,
    coverBmp: ImageBitmap?,
    levelInfo: UserLevelInfo,
    wornBadges: List<ApiClient.BadgeRow>,
    earnedBadgeCount: Int,
    isSelf: Boolean,
    followBusy: Boolean,
    actionNotice: String?,
    onAvatarClick: (ImageBitmap, String) -> Unit,
    onToggleFollow: () -> Unit,
    onSendDm: () -> Unit,
    onEditMyProfile: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(16.dp)),
    ) {
        Box(Modifier.fillMaxWidth()) {
            // 封面图（有站点配置图则铺满 + 柔和暗角；无图则绘制靛蓝极光几何层次封面）
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(164.dp),
            ) {
                if (coverBmp != null) {
                    Image(
                        bitmap = coverBmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.34f)),
                                )
                            ),
                    )
                } else {
                    ProfileDefaultCoverBanner(Modifier.fillMaxSize())
                }
            }

            // 骑边头像 + 右侧身份信息与操作区（Top 对齐精确控制：头像骑跨封面底边 48dp/44dp，姓名与按钮落在 164dp 下方纯白区）
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 116.dp, bottom = 14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 92dp 圆形头像，外包 4dp 纯白环描边骑跨封面底边
                Box(
                    Modifier
                        .size(92.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    KbUserAvatar(
                        name = card.displayName.ifBlank { "?" },
                        avatarUrl = card.avatar,
                        server = server,
                        seed = card.id,
                        size = 84.dp,
                        borderColor = Color(0xFFE2E8F0),
                        borderWidth = 1.dp,
                        onClick = onAvatarClick,
                    )
                }

                // 姓名 + 佩戴勋章 + 等级/码龄标签（位于封面下方白底区，保持高对比度）
                Column(
                    Modifier.weight(1f).padding(top = 58.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            card.displayName.ifBlank { "匿名用户" },
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = KbTextMain,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (wornBadges.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                wornBadges.take(4).forEach { wb ->
                                    HexMedalBadge(
                                        badge = wb,
                                        earned = true,
                                        size = 24.dp,
                                        showLock = false,
                                    )
                                }
                            }
                        } else if (!card.displayBadge.isNullOrBlank()) {
                            ProfileSoftPill(
                                text = card.displayBadge,
                                bg = Color(0xFFFEF3C7),
                                fg = Color(0xFFB45309),
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (card.deactivated) {
                            ProfileSoftPill(
                                text = "账号已注销",
                                bg = Color(0xFFF1F5F9),
                                fg = Color(0xFF64748B),
                            )
                        } else {
                            ProfileSoftPill(
                                text = "Lv${levelInfo.level} · ${levelInfo.title}",
                                bg = Color(0xFFEEF2FF),
                                fg = KbPrimary,
                            )
                        }
                        if (!card.deactivated && card.codingAge > 0) {
                            ProfileSoftPill(
                                text = "入驻 ${card.codingAge} 年",
                                bg = Color(0xFFF1F5F9),
                                fg = Color(0xFF475569),
                            )
                        }
                        if (earnedBadgeCount > 0) {
                            ProfileSoftPill(
                                text = "勋章 $earnedBadgeCount 枚",
                                bg = Color(0xFFFFFBEB),
                                fg = Color(0xFFB45309),
                            )
                        }
                    }
                }

                // 右侧动作按钮组（已注销用户不展示关注/私信按钮）
                if (!card.deactivated) {
                    Row(
                        Modifier.padding(top = 60.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSelf) {
                            ProfileActionPill(
                                label = "编辑我的资料",
                                primary = false,
                                onClick = onEditMyProfile,
                            )
                        } else {
                            ProfileActionPill(
                                label = when {
                                    followBusy -> "处理中…"
                                    card.isFollowing -> "✓ 已关注"
                                    else -> "+ 关注"
                                },
                                primary = !card.isFollowing,
                                enabled = !followBusy,
                                onClick = onToggleFollow,
                            )
                            ProfileActionPill(
                                label = "发私信",
                                primary = false,
                                onClick = onSendDm,
                            )
                        }
                    }
                }
            }
        }

        // 个人简介条
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 18.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFF8FAFC))
                .border(0.8.dp, Color(0xFFEEF2F7), RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (card.bio.isNotBlank()) KbPrimary.copy(alpha = 0.65f) else Color(0xFFCBD5E1)),
            )
            Text(
                card.bio.ifBlank { if (card.deactivated) "该账号已注销" else "这个人很低调，还没有填写个人简介～" },
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                color = if (card.bio.isNotBlank()) Color(0xFF334155) else Color(0xFF94A3B8),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        if (!actionNotice.isNullOrBlank()) {
            val ok = actionNotice.contains("已收到") || actionNotice.contains("已保存")
            Text(
                actionNotice,
                fontSize = 11.5.sp,
                color = if (ok) Color(0xFF059669) else Color(0xFFDC2626),
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            )
        }
    }
}

/** 默认封面：沉稳靛蓝层次渐变 + 柔和几何光晕与微网格，无外部图依赖 */
@Composable
private fun ProfileDefaultCoverBanner(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF1E1B4B), Color(0xFF3730A3), Color(0xFF4F46E5), Color(0xFF6366F1)),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
        )
        // 右上柔和青色极光光晕
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x5538BDF8), Color.Transparent),
                center = Offset(w * 0.84f, h * 0.18f),
                radius = h * 1.15f,
            ),
            radius = h * 1.15f,
            center = Offset(w * 0.84f, h * 0.18f),
        )
        // 左下暖紫层次光晕
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x44A855F7), Color.Transparent),
                center = Offset(w * 0.18f, h * 0.92f),
                radius = h * 0.95f,
            ),
            radius = h * 0.95f,
            center = Offset(w * 0.18f, h * 0.92f),
        )
        // 细腻曲线装饰
        val wave = Path().apply {
            moveTo(0f, h * 0.78f)
            cubicTo(w * 0.28f, h * 0.45f, w * 0.62f, h * 1.05f, w, h * 0.56f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(wave, color = Color.White.copy(alpha = 0.06f))
        val arcLine = Path().apply {
            moveTo(0f, h * 0.78f)
            cubicTo(w * 0.28f, h * 0.45f, w * 0.62f, h * 1.05f, w, h * 0.56f)
        }
        drawPath(arcLine, color = Color.White.copy(alpha = 0.16f), style = Stroke(width = 1.2f))

        // 右侧点阵肌理
        val cols = 10
        val rows = 4
        val step = 18f
        val startX = w - cols * step - 26f
        val startY = 20f
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.13f),
                    radius = 1.6f,
                    center = Offset(startX + c * step, startY + r * step),
                )
            }
        }
    }
}

// ---------- 左栏卡片：数据概览 + 等级进度 / 关注粉丝 / 勋章墙 ----------

@Composable
private fun ProfileMetricsCard(card: AuthorCard, level: UserLevelInfo) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("创作数据", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ProfileMetricTile("原创文章", card.original, Color(0xFF4F46E5), Modifier.weight(1f))
            ProfileMetricTile("获得点赞", card.likes, Color(0xFFEF4444), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ProfileMetricTile("文章被藏", card.favorites, Color(0xFFD97706), Modifier.weight(1f))
            ProfileMetricTile("成长积分", card.points, Color(0xFF059669), Modifier.weight(1f))
        }

        HorizontalDivider(color = Color(0xFFF1F5F9))

        // 等级进度条
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Lv${level.level} ${level.title}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (level.nextTitle != null) "距 ${level.nextTitle} 还差 ${level.pointsToNext}" else "已达最高等级",
                    fontSize = 11.sp,
                    color = KbTextSub,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFFEEF2F7)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(level.progress.coerceIn(0.03f, 1f))
                        .clip(RoundedCornerShape(3.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF6366F1), Color(0xFF4F46E5)))),
                )
            }
        }
    }
}

@Composable
private fun ProfileMetricTile(label: String, value: Long, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFF8FAFC))
            .border(0.8.dp, Color(0xFFEEF2F7), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            value.toString(),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Text(label, fontSize = 11.sp, color = KbTextSub)
    }
}

@Composable
private fun ProfileRelationCard(
    following: Long,
    fans: Long,
    activeTab: ProfileTab,
    onPickTab: (ProfileTab) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProfileRelationTile(
            label = "关注",
            count = following,
            selected = activeTab == ProfileTab.FOLLOWING,
            onClick = { onPickTab(ProfileTab.FOLLOWING) },
            modifier = Modifier.weight(1f),
        )
        ProfileRelationTile(
            label = "粉丝",
            count = fans,
            selected = activeTab == ProfileTab.FOLLOWERS,
            onClick = { onPickTab(ProfileTab.FOLLOWERS) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ProfileRelationTile(
    label: String,
    count: Long,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color(0xFFEEF2FF) else if (hovered) Color(0xFFF8FAFC) else Color(0xFFFAFBFD))
            .border(
                1.dp,
                if (selected) KbPrimary.copy(alpha = 0.55f) else if (hovered) KbPrimary.copy(alpha = 0.3f) else Color(0xFFEEF2F7),
                RoundedCornerShape(10.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            count.toString(),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) KbPrimary else KbTextMain,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Text(label, fontSize = 11.5.sp, color = if (selected) KbPrimary else KbTextSub)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileBadgesCard(
    badges: List<ApiClient.BadgeRow>,
    selected: ApiClient.BadgeRow?,
    onSelect: (ApiClient.BadgeRow) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("荣誉勋章", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFF1F5F9))
                    .padding(horizontal = 7.dp, vertical = 1.dp),
            ) {
                Text("${badges.size}", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            badges.forEach { b ->
                val grad = remember(b.color, b.tier) { badgeTierGradient(b.color, b.tier) }
                val isSel = selected?.id == b.id
                val inter = remember { MutableInteractionSource() }
                val hovered by inter.collectIsHoveredAsState()
                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(grad.first.copy(alpha = if (isSel || hovered) 0.17f else 0.10f))
                        .border(
                            if (isSel) 1.2.dp else 0.8.dp,
                            grad.first.copy(alpha = if (isSel) 0.72f else 0.34f),
                            RoundedCornerShape(999.dp),
                        )
                        .hoverable(inter)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onSelect(b) }
                        .padding(start = 4.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    HexMedalBadge(badge = b, earned = true, size = 20.dp, showLock = false)
                    Text(
                        b.name.ifBlank { b.id },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF334155),
                    )
                }
            }
        }
        if (selected != null && selected.desc.isNotBlank()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFFF8FAFC))
                    .border(0.8.dp, Color(0xFFE2E8F0), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(selected.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                Text(selected.desc, fontSize = 11.5.sp, color = KbTextSub, lineHeight = 17.sp)
            }
        }
    }
}

// ---------- 右栏：文章 / 关注的人 / 粉丝 Tab 卡片 ----------

@Composable
private fun ProfileMainTabsCard(
    modifier: Modifier,
    card: AuthorCard,
    server: String,
    currentDocId: Long?,
    activeTab: ProfileTab,
    onTabChange: (ProfileTab) -> Unit,
    articles: List<DocSummary>,
    articlesLoading: Boolean,
    articlesMore: Boolean,
    onLoadMoreArticles: () -> Unit,
    onOpenDoc: (Long) -> Unit,
    followingList: List<UserSocialRow>,
    followingLoading: Boolean,
    followingMore: Boolean,
    onLoadMoreFollowing: () -> Unit,
    followersList: List<UserSocialRow>,
    followersLoading: Boolean,
    followersMore: Boolean,
    onLoadMoreFollowers: () -> Unit,
    onOpenUser: (Long) -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(14.dp))
            .heightIn(min = 420.dp),
    ) {
        // Tab 栏
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProfileTabItem("文章", card.original, activeTab == ProfileTab.ARTICLES) { onTabChange(ProfileTab.ARTICLES) }
            ProfileTabItem("关注的人", card.following, activeTab == ProfileTab.FOLLOWING) { onTabChange(ProfileTab.FOLLOWING) }
            ProfileTabItem("粉丝", card.fans, activeTab == ProfileTab.FOLLOWERS) { onTabChange(ProfileTab.FOLLOWERS) }
        }
        HorizontalDivider(color = Color(0xFFEEF2F7))

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (activeTab) {
                ProfileTab.ARTICLES -> {
                    when {
                        articlesLoading && articles.isEmpty() -> KbSkeletonList(rows = 4)
                        articles.isEmpty() -> ProfileEmptyHint("还没有公开发布的文章", "发布公开文章后会展示在这里")
                        else -> {
                            articles.forEach { doc ->
                                ProfileArticleRow(
                                    doc = doc,
                                    server = server,
                                    isCurrent = currentDocId != null && doc.id == currentDocId,
                                    onClick = { onOpenDoc(doc.id) },
                                )
                            }
                            if (articlesMore) {
                                Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                                    ProfileActionPill(
                                        label = if (articlesLoading) "加载中…" else "加载更多文章",
                                        primary = false,
                                        enabled = !articlesLoading,
                                        onClick = onLoadMoreArticles,
                                    )
                                }
                            }
                        }
                    }
                }
                ProfileTab.FOLLOWING -> {
                    ProfileSocialUserList(
                        rows = followingList,
                        loading = followingLoading,
                        hasMore = followingMore,
                        server = server,
                        emptyTitle = "还没有关注任何人",
                        emptySub = "关注感兴趣的作者后会出现在这里",
                        onLoadMore = onLoadMoreFollowing,
                        onOpenUser = onOpenUser,
                    )
                }
                ProfileTab.FOLLOWERS -> {
                    ProfileSocialUserList(
                        rows = followersList,
                        loading = followersLoading,
                        hasMore = followersMore,
                        server = server,
                        emptyTitle = "还没有粉丝",
                        emptySub = "优质内容会吸引更多读者关注",
                        onLoadMore = onLoadMoreFollowers,
                        onOpenUser = onOpenUser,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileTabItem(label: String, count: Long, selected: Boolean, onClick: () -> Unit) {
    val inter = remember { MutableInteractionSource() }
    val hovered by inter.collectIsHoveredAsState()
    Column(
        Modifier
            .hoverable(inter)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.padding(top = 13.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                label,
                fontSize = 13.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) KbPrimary else if (hovered) KbTextMain else KbTextSub,
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (selected) Color(0xFFEEF2FF) else Color(0xFFF1F5F9))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    count.toString(),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) KbPrimary else KbTextSub,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
        Box(
            Modifier
                .width(36.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                .background(if (selected) KbPrimary else Color.Transparent),
        )
    }
}

@Composable
private fun ProfileArticleRow(
    doc: DocSummary,
    server: String,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val inter = remember { MutableInteractionSource() }
    val hovered by inter.collectIsHoveredAsState()
    val coverResolved = remember(doc.coverUrl, server) {
        val raw = doc.coverUrl?.trim().orEmpty()
        if (raw.isEmpty()) "" else resolveDocImgUrl(raw, server, width = 320)
    }
    var thumb by remember(coverResolved) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(coverResolved) {
        if (coverResolved.isNotBlank()) {
            thumb = withContext(Dispatchers.IO) { loadDocImgCached(coverResolved) }
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(
                when {
                    isCurrent -> Color(0xFFF5F7FF)
                    hovered -> Color(0xFFFAFBFD)
                    else -> Color.White
                }
            )
            .border(
                1.dp,
                when {
                    isCurrent -> KbPrimary.copy(alpha = 0.45f)
                    hovered -> KbPrimary.copy(alpha = 0.28f)
                    else -> Color(0xFFEEF2F7)
                },
                RoundedCornerShape(11.dp),
            )
            .hoverable(inter)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (doc.pinned) {
                    ProfileSoftPill("置顶", Color(0xFFFEF3C7), Color(0xFFB45309))
                }
                if (doc.hot) {
                    ProfileSoftPill("HOT", Color(0xFFFEE2E2), Color(0xFFDC2626))
                }
                Text(
                    doc.title.ifBlank { "未命名文章" },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hovered || isCurrent) KbPrimary else KbTextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isCurrent) {
                    ProfileSoftPill("当前阅读", Color(0xFFEEF2FF), KbPrimary)
                }
            }
            val snip = doc.snippet?.trim().orEmpty()
            if (snip.isNotEmpty()) {
                Text(
                    snip,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = KbTextSub,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val cat = doc.category?.trim().orEmpty()
                if (cat.isNotEmpty()) {
                    ProfileSoftPill(cat, Color(0xFFEEF2FF), KbPrimary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    RailVectorIcon(RailIcon.EYE, Color(0xFF94A3B8), modifier = Modifier.size(13.dp))
                    Text("${doc.views}", fontSize = 11.5.sp, color = KbTextSub, style = TextStyle(fontFeatureSettings = "tnum"))
                }
                if (doc.likes > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        RailVectorIcon(RailIcon.HEART, Color(0xFF94A3B8), modifier = Modifier.size(12.dp))
                        Text("${doc.likes}", fontSize = 11.5.sp, color = KbTextSub, style = TextStyle(fontFeatureSettings = "tnum"))
                    }
                }
                val time = doc.updatedAt.replace('T', ' ').take(16)
                if (time.isNotBlank()) {
                    Text(time, fontSize = 11.5.sp, color = Color(0xFF94A3B8), style = TextStyle(fontFeatureSettings = "tnum"))
                }
            }
        }
        val t = thumb
        if (t != null) {
            Image(
                bitmap = t,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 92.dp, height = 62.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(0.6.dp, Color(0xFFE2E8F0), RoundedCornerShape(8.dp)),
            )
        }
    }
}

@Composable
private fun ProfileSocialUserList(
    rows: List<UserSocialRow>,
    loading: Boolean,
    hasMore: Boolean,
    server: String,
    emptyTitle: String,
    emptySub: String,
    onLoadMore: () -> Unit,
    onOpenUser: (Long) -> Unit,
) {
    when {
        loading && rows.isEmpty() -> KbSkeletonList(rows = 4)
        rows.isEmpty() -> ProfileEmptyHint(emptyTitle, emptySub)
        else -> {
            rows.forEach { u ->
                val inter = remember { MutableInteractionSource() }
                val hovered by inter.collectIsHoveredAsState()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (hovered) Color(0xFFF8FAFC) else Color.White)
                        .border(
                            1.dp,
                            if (hovered) KbPrimary.copy(alpha = 0.30f) else Color(0xFFEEF2F7),
                            RoundedCornerShape(11.dp),
                        )
                        .hoverable(inter)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onOpenUser(u.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KbUserAvatar(
                        name = u.displayName.ifBlank { "用户" },
                        avatarUrl = u.avatar,
                        server = server,
                        seed = u.id,
                        size = 42.dp,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            u.displayName.ifBlank { "用户 #${u.id}" },
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = KbTextMain,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            u.bio.ifBlank { "这个人还没有填写简介" },
                            fontSize = 12.sp,
                            color = if (u.bio.isNotBlank()) KbTextSub else Color(0xFFCBD5E1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        "查看主页 ›",
                        fontSize = 11.5.sp,
                        color = if (hovered) KbPrimary else Color(0xFF94A3B8),
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (hasMore) {
                Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                    ProfileActionPill(
                        label = if (loading) "加载中…" else "加载更多",
                        primary = false,
                        enabled = !loading,
                        onClick = onLoadMore,
                    )
                }
            }
        }
    }
}

// ---------- 小组件与骨架屏 ----------

@Composable
private fun ProfileSoftPill(text: String, bg: Color, fg: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProfileNavGhostBtn(label: String, onClick: () -> Unit) {
    val inter = remember { MutableInteractionSource() }
    val hovered by inter.collectIsHoveredAsState()
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (hovered) Color(0xFFF1F5F9) else Color.Transparent)
            .hoverable(inter)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (hovered) KbPrimary else Color(0xFF475569),
        )
    }
}

@Composable
private fun ProfileActionPill(
    label: String,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val inter = remember { MutableInteractionSource() }
    val hovered by inter.collectIsHoveredAsState()
    val bg = when {
        primary && !enabled -> KbPrimary.copy(alpha = 0.45f)
        primary && hovered -> Color(0xFF4338CA)
        primary -> KbPrimary
        hovered -> Color(0xFFF1F5F9)
        else -> Color.White
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .border(
                1.dp,
                if (primary) Color.Transparent else if (hovered) KbPrimary.copy(alpha = 0.4f) else KbBorder,
                RoundedCornerShape(9.dp),
            )
            .hoverable(inter)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (primary) Color.White else if (hovered) KbPrimary else KbTextMain,
        )
    }
}

@Composable
private fun ProfileEmptyHint(title: String, sub: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
        Text(sub, fontSize = 11.5.sp, color = Color(0xFF94A3B8))
    }
}

@Composable
private fun ProfileSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(16.dp)),
        ) {
            Box(Modifier.fillMaxWidth().height(150.dp).background(Color(0xFFE9EEF5)))
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(160.dp).height(20.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE2E8F0)))
                Box(Modifier.fillMaxWidth(0.7f).height(14.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFF1F5F9)))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier
                    .width(282.dp)
                    .height(220.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(14.dp))
                    .padding(16.dp),
            ) { KbSkeletonList(rows = 3) }
            Box(
                Modifier
                    .weight(1f)
                    .height(260.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(14.dp))
                    .padding(16.dp),
            ) { KbSkeletonList(rows = 4) }
        }
    }
}
