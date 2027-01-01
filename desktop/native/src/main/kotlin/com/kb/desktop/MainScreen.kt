package com.kb.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.BoxWithConstraints
import io.github.kdroidfilter.webview.web.WebContent
import io.github.kdroidfilter.webview.web.WebView
import io.github.kdroidfilter.webview.web.WebViewState
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.awt.LocalAwtWindow
import java.awt.FileDialog
import java.awt.Frame
import java.net.URI

enum class MenuKind(val label: String) {
    HOME("首页"), DOCS("文章"), SHARES("共享空间"), COURSES("培训"), EXAMS("考试"),
    FAVORITES("收藏"), RANKING("排行榜"), BADGES("徽章"), POINTS("积分"), DM("私信"), CARDS("复习卡片"),
    CHAT("AI 问答"), FILES("我的文件"), MAIL("邮箱"), NOTIFICATIONS("通知"), SOFTWARE("软件库"), ADMIN("管理"), SETTINGS("设置")
}

/** 侧栏收成图标栏的宽度阈值（低于它窗口放不下完整侧栏+内容） */
private val RAIL_BREAK = 880.dp
private val KbRailBg = Color(0xFFFAFBFC)   // 侧栏浅底（与 ChatPanel 会话侧栏同色）

/** 公告摘要取纯文本用：公告卡每次重组都会走一遍，正则不能写在组合里 */
private val HTML_TAG = Regex("<[^>]+>")
private val WHITESPACE_RUN = Regex("\\s+")

@Composable
fun MainScreen(session: Session, onLogout: () -> Unit) {
    var selected by remember { mutableStateOf(MenuKind.HOME) }
    var update by remember { mutableStateOf<AppVersionInfo?>(null) }
    // AI 问答里点「引用来源」→ 跳到文章面板并打开对应文章（DocsPanel 读一次后消费掉）
    var jumpDocId by remember { mutableStateOf<Long?>(null) }
    // 浏览历史里点「协作文档」→ 跳到共享空间并打开指定文档（SharesPanel 读一次后消费掉）
    var jumpShareTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    // 更新横幅点击「查看更新」→ 直达设置页「版本更新」分类并预填新版本详情
    var jumpSettingsCategory by remember { mutableStateOf<String?>(null) }
    // 通知未读：60s 轮询（后端另有 SSE，桌面端用简单轮询即可，零额外依赖）
    var notiUnread by remember { mutableStateOf(0) }
    // Ctrl+K 快速跳转面板：即使折叠了低频分组，也可一键直达任意模块
    var quickJumpOpen by remember { mutableStateOf(false) }
    // 是否显示「管理」入口：管理员、持后台权限码者或部门负责人可见；普通 USER 不再看到（走查 12-17）
    var adminAccess by remember(session) { mutableStateOf(AdminAccess()) }
    val canAdmin = adminAccess.canSeeAdmin
    LaunchedEffect(session) {
        // 网络抖动/5xx 时重试一次，别因为一次失败就把真管理员的「管理」入口藏掉到重登
        var ok = false
        repeat(2) {
            if (ok) return@repeat
            val r = runCatching { ApiClient(session.server).adminAccess(session.token) }
            if (r.isSuccess) { adminAccess = r.getOrDefault(AdminAccess()); ok = true }
            else kotlinx.coroutines.delay(1500)
        }
        if (!adminAccess.canSeeAdmin && selected == MenuKind.ADMIN) selected = MenuKind.HOME
    }
    LaunchedEffect(session) {
        val api = ApiClient(session.server)
        // 首次采样只记账不通知：初值 0 会让「启动时就存在的未读」看起来像刚变多，
        // 窗口又恰好不在前台时就会为几条旧消息弹系统通知（N: 首轮误报）
        var prevUnread: Int? = null
        while (true) {
            val prev = prevUnread ?: notiUnread
            val now = runCatching { api.unreadNotifications(session.token) }.getOrNull() ?: prev
            notiUnread = now
            // 未读数变多且主窗口不在前台：发一条系统通知（前台有角标，再弹就是打扰）
            if (prevUnread != null && now > prev && !KbNotify.windowActive()) {
                KbNotify.notify("知识库 · 新消息", "你有 $now 条未读通知")
            }
            prevUnread = now
            delay(60_000)
        }
    }

    // 启动后静默检查更新：发现更高 versionCode 就在顶部提示（不打断使用）
    LaunchedEffect(session.server) {
        try {
            val v = ApiClient(session.server).appVersion(AppInfo.channel)
            if (v.versionCode > AppInfo.versionCode) update = v
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e   // 协程取消必须继续传播，不能吞掉
        } catch (e: Exception) {
            // 静默：更新检查失败不打断主界面
        }
    }

    // 主侧栏折叠状态：userRail 为用户主动收起（Ctrl+B 或顶栏/侧栏按钮），focusRail 为进入协同编辑时自动收起让出画布；
    // nativeWebViewActive 追踪当前页面是否挂载了原生 WebView2（重组件 HWND）：存在重组件时侧栏采用单帧瞬切而非 180ms 逐帧动画，
    // 彻底避免逐帧缩放 HWND 产生的黑边与重组件短暂覆盖展开中菜单栏的问题。
    var userRail by remember { mutableStateOf(false) }
    var focusRail by remember { mutableStateOf(false) }
    var nativeWebViewActive by remember { mutableStateOf(false) }
    var profileSyncTick by remember(session.server, session.token) { mutableStateOf(0) }
    // 他人公开主页导航栈：(userId, 来源文章 id)，支持关注/粉丝页层层下钻与 Esc / 返回逐级回退
    var profileStack by remember(session.server, session.token) { mutableStateOf<List<Pair<Long, Long?>>>(emptyList()) }
    var jumpDmPeer by remember(session.server, session.token) { mutableStateOf<Pair<Long, String>?>(null) }
    fun openUserProfile(uid: Long, sourceDocId: Long? = null) {
        if (uid <= 0L) return
        if (profileStack.lastOrNull()?.first == uid) return
        profileStack = (profileStack + (uid to sourceDocId)).takeLast(20)
    }
    LaunchedEffect(selected) {
        if (selected != MenuKind.SHARES) focusRail = false
        if (selected != MenuKind.SHARES && selected != MenuKind.DOCS && selected != MenuKind.FILES) {
            nativeWebViewActive = false
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(KbBg)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && profileStack.isNotEmpty() && !quickJumpOpen) {
                    profileStack = profileStack.dropLast(1)
                    true
                } else if (e.type == KeyEventType.KeyDown && (e.isCtrlPressed || e.isMetaPressed)) {
                    when (e.key) {
                        Key.K -> {
                            quickJumpOpen = true
                            true
                        }
                        Key.B -> {
                            if (focusRail) {
                                focusRail = false
                                userRail = false
                            } else {
                                userRail = !userRail
                            }
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
    ) {
        val narrow = maxWidth < RAIL_BREAK
        val effectiveRail = narrow || userRail || focusRail

        Row(Modifier.fillMaxSize()) {
            Sidebar(
                session = session,
                selected = selected,
                onSelect = {
                    profileStack = emptyList()
                    selected = it
                },
                rail = effectiveRail,
                instantSnap = nativeWebViewActive,
                onToggleRail = {
                    if (focusRail) {
                        focusRail = false
                        userRail = false
                    } else {
                        userRail = !effectiveRail
                    }
                },
                onLogout = onLogout,
                notiUnread = notiUnread,
                canAdmin = canAdmin,
                profileSyncTick = profileSyncTick,
                onQuickJump = { quickJumpOpen = true },
            )
            Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Header(
                    kind = selected,
                    rail = effectiveRail,
                    onToggleRail = {
                        if (focusRail) {
                            focusRail = false
                            userRail = false
                        } else {
                            userRail = !effectiveRail
                        }
                    },
                )
                val u = update
                if (u != null) {
                    UpdateBanner(
                        info = u,
                        onOpen = {
                            jumpSettingsCategory = "update"
                            selected = MenuKind.SETTINGS
                        },
                        onDismiss = { update = null },
                    )
                }
                // 2026-11-13：去掉外层 20dp + 白卡 1dp 边框（框套框冗余），内容区直接铺开，留白由各 Panel 自理
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    // 面板切换加短促淡入+微上移：原来 when 直接换树，视觉上「啪」一下，像卡了一帧
                    AnimatedContent(
                        targetState = selected,
                        transitionSpec = {
                            (fadeIn(tween(170)) + slideInVertically(tween(170)) { it / 90 })
                                .togetherWith(fadeOut(tween(110)))
                        },
                        label = "kb-panel",
                    ) { kind ->
                        when (kind) {
                            MenuKind.HOME -> HomePanel(
                                session,
                                onNavigate = { selected = it },
                                onOpenDoc = { id ->
                                    jumpDocId = id
                                    selected = MenuKind.DOCS
                                },
                            )
                            MenuKind.DOCS -> DocsPanel(
                                session = session,
                                jumpDocId = jumpDocId,
                                onEditorModeChange = { editing -> nativeWebViewActive = editing },
                                onOpenUserProfile = { uid, docId -> openUserProfile(uid, docId) },
                            ) { jumpDocId = null }
                            MenuKind.SHARES -> SharesPanel(
                                session = session,
                                isSysAdmin = adminAccess.isAdmin,
                                jumpTarget = jumpShareTarget,
                                onJumpConsumed = { jumpShareTarget = null },
                                onEditorModeChange = { editing ->
                                    nativeWebViewActive = editing
                                    focusRail = editing
                                },
                            )
                            MenuKind.COURSES -> CoursesPanel(session)
                            MenuKind.EXAMS -> ExamsPanel(
                                session = session,
                                onOpenSharedDoc = { sid, did ->
                                    jumpShareTarget = sid to did
                                    selected = MenuKind.SHARES
                                },
                            )
                            MenuKind.FAVORITES -> FavoritesPanel(
                                session = session,
                                onOpenDoc = { id ->
                                    jumpDocId = id
                                    selected = MenuKind.DOCS
                                },
                                onOpenSharedDoc = { sid, did ->
                                    jumpShareTarget = sid to did
                                    selected = MenuKind.SHARES
                                },
                            )
                            MenuKind.RANKING -> RankingPanel(session)
                            MenuKind.BADGES -> BadgesPanel(session)
                            MenuKind.POINTS -> PointsPanel(session)
                            MenuKind.DM -> DmPanel(
                                session = session,
                                jumpPeer = jumpDmPeer,
                                onJumpPeerConsumed = { jumpDmPeer = null },
                                onOpenUserProfile = { uid -> openUserProfile(uid) },
                            )
                            MenuKind.CARDS -> CardsPanel(session)
                            MenuKind.FILES -> FilesPanel(
                                session = session,
                                onWebViewActiveChange = { active -> nativeWebViewActive = active },
                            )
                            MenuKind.MAIL -> MailPanel(session)
                            MenuKind.SOFTWARE -> SoftwarePanel(session)
                            MenuKind.ADMIN -> AdminPanel(
                                session = session,
                                access = adminAccess,
                                onOpenDoc = { id -> jumpDocId = id; selected = MenuKind.DOCS },
                            )
                            MenuKind.SETTINGS -> SettingsPanel(
                                session = session,
                                onLogout = onLogout,
                                onProfileUpdated = { profileSyncTick++ },
                                initialCategory = jumpSettingsCategory,
                                initialUpdate = update,
                                onInitialCategoryConsumed = { jumpSettingsCategory = null },
                            )
                            MenuKind.NOTIFICATIONS -> NotificationsPanel(
                                session = session,
                                onOpenDoc = { id -> jumpDocId = id; selected = MenuKind.DOCS },
                                onUnreadChanged = { notiUnread = it },
                            )
                            MenuKind.CHAT -> ChatPanel(
                                session,
                                onOpenDoc = { id ->
                                    jumpDocId = id
                                    selected = MenuKind.DOCS
                                },
                            )
                        }
                    }
                    // 他人公开主页全画布视图（保留底层页面状态，返回时恢复原阅读位置）
                    profileStack.lastOrNull()?.let { (profileUid, srcDocId) ->
                        val myId = SwrCache.get<ApiClient.DmMeProfile>(session, "sidebar-me")?.id ?: 0L
                        UserProfileView(
                            session = session,
                            userId = profileUid,
                            myUserId = myId,
                            currentDocId = srcDocId,
                            canPopPrevious = profileStack.size > 1,
                            onBack = { profileStack = profileStack.dropLast(1) },
                            onOpenUser = { nextUid -> openUserProfile(nextUid) },
                            onOpenDoc = { docId ->
                                profileStack = emptyList()
                                jumpDocId = docId
                                selected = MenuKind.DOCS
                            },
                            onSendDm = { targetUid, targetName ->
                                profileStack = emptyList()
                                jumpDmPeer = targetUid to targetName
                                selected = MenuKind.DM
                            },
                            onEditMyProfile = {
                                profileStack = emptyList()
                                jumpSettingsCategory = null
                                selected = MenuKind.SETTINGS
                            },
                        )
                    }
                }
            }
        }
    }

    if (quickJumpOpen) {
        QuickJumpDialog(
            canAdmin = canAdmin,
            current = selected,
            onDismiss = { quickJumpOpen = false },
            onPick = {
                profileStack = emptyList()
                selected = it
                quickJumpOpen = false
            },
        )
    }
}

/** 顶部核心 5 项：日常最高频路径，无需包裹在分组标题里 */
private val SIDEBAR_CORE: List<MenuKind> = listOf(
    MenuKind.HOME, MenuKind.DOCS, MenuKind.SHARES, MenuKind.CHAT, MenuKind.NOTIFICATIONS,
)

/** 次级分组（学习成长默认收起，避免 18 项平铺占满侧栏；设置收进底部用户卡） */
private val FILE_IMG_EXTS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg")
private val FILE_MEDIA_EXTS = setOf("mp3", "wav", "m4a", "mp4", "mov", "webm")

private val SIDEBAR_GROUPS: List<Pair<String, List<MenuKind>>> = listOf(
    "工作台" to listOf(MenuKind.FAVORITES, MenuKind.FILES, MenuKind.DM, MenuKind.MAIL),
    "学习成长" to listOf(MenuKind.COURSES, MenuKind.EXAMS, MenuKind.CARDS, MenuKind.RANKING, MenuKind.POINTS, MenuKind.BADGES),
    "工具与管理" to listOf(MenuKind.SOFTWARE, MenuKind.ADMIN),
)

private val SIDEBAR_GROUPS_CHECK: Unit = run {
    val flat = SIDEBAR_CORE + SIDEBAR_GROUPS.flatMap { it.second } + MenuKind.SETTINGS
    require(flat.size == flat.toSet().size) { "侧栏分组有重复菜单项" }
    require(flat.toSet() == enumValues<MenuKind>().toSet()) { "侧栏分组没有覆盖全部 MenuKind" }
}

private fun menuGroupLabel(kind: MenuKind): String? = when (kind) {
    MenuKind.SETTINGS -> "账号"
    in SIDEBAR_CORE -> null
    else -> SIDEBAR_GROUPS.firstOrNull { kind in it.second }?.first
}

@Composable
private fun Sidebar(
    session: Session,
    selected: MenuKind,
    onSelect: (MenuKind) -> Unit,
    rail: Boolean,
    instantSnap: Boolean = false,
    onToggleRail: () -> Unit,
    onLogout: () -> Unit,
    notiUnread: Int = 0,
    canAdmin: Boolean,
    profileSyncTick: Int = 0,
    onQuickJump: () -> Unit,
) {
    // 默认收起低频的「学习成长」6 项，让首屏只露 ~11 个清晰入口；外部跳进该组时自动展开
    var collapsedGroups by remember { mutableStateOf(setOf("学习成长")) }
    val sidebarApi = remember(session.server) { ApiClient(session.server) }
    var myProfile by remember(session.server, session.token) {
        mutableStateOf(SwrCache.get<ApiClient.DmMeProfile>(session, "sidebar-me"))
    }
    LaunchedEffect(session.server, session.token, profileSyncTick) {
        SwrCache.get<ApiClient.DmMeProfile>(session, "sidebar-me")?.let { myProfile = it }
        runCatching { sidebarApi.dmMeProfile(session.token) }.onFailure { it.rethrowCancel() }.getOrNull()?.let {
            myProfile = it
            SwrCache.put(session, "sidebar-me", it)
        }
    }
    val displayName = myProfile?.name?.takeIf { it.isNotBlank() } ?: session.username
    val avatarUrl = myProfile?.avatar.orEmpty()
    LaunchedEffect(selected) {
        val owner = SIDEBAR_GROUPS.firstOrNull { selected in it.second }?.first
        if (owner != null && owner in collapsedGroups) {
            collapsedGroups = collapsedGroups - owner
        }
    }
    val targetSidebarWidth = if (rail) 58.dp else 212.dp
    val animatedSidebarWidth by animateDpAsState(
        targetValue = targetSidebarWidth,
        animationSpec = tween(180),
        label = "main-sidebar-width",
    )
    // 原生 WebView2（重组件 HWND）在场时使用单帧瞬切，杜绝 180ms 逐帧动画引发的黑边与菜单遮挡
    val sidebarWidth = if (instantSnap) targetSidebarWidth else animatedSidebarWidth

    Column(
        Modifier
            .width(sidebarWidth)
            .fillMaxHeight()
            .background(KbRailBg)
    ) {
        Spacer(Modifier.height(14.dp))
        // 品牌行 + 收起/展开按钮 + 快速跳转（Ctrl+K）
        if (rail) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(KbIconGradient(KbTileViolet.first, KbTileViolet.second))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(onClick = onToggleRail),
                    contentAlignment = Alignment.Center,
                ) { BrandGlyphMini(Color.White, Modifier.size(18.dp)) }
                SidebarToggleButton(collapsed = true, onClick = onToggleRail)
                RailSearchButton(onClick = onQuickJump)
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(KbIconGradient(KbTileViolet.first, KbTileViolet.second)),
                    contentAlignment = Alignment.Center,
                ) { BrandGlyphMini(Color.White, Modifier.size(17.dp)) }
                Spacer(Modifier.width(9.dp))
                Text("知识库", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = KbTextMain, modifier = Modifier.weight(1f))
                SidebarToggleButton(collapsed = false, onClick = onToggleRail)
            }
            Spacer(Modifier.height(10.dp))
            QuickJumpBar(onClick = onQuickJump)
        }
        Spacer(Modifier.height(8.dp))

        // 导航区：去除了每行吵闹的彩色方块，改用双色线性图标 + 左侧竖条高亮
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (rail) 6.dp else 8.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            for (kind in SIDEBAR_CORE) {
                MenuItem(
                    kind,
                    sel = kind == selected,
                    rail = rail,
                    badge = if (kind == MenuKind.NOTIFICATIONS) notiUnread else 0,
                ) { onSelect(kind) }
            }

            SIDEBAR_GROUPS.forEach { (groupName, allKinds) ->
                val kinds = if (canAdmin) allKinds else allKinds.filter { it != MenuKind.ADMIN }
                if (kinds.isEmpty()) return@forEach
                if (rail) {
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(1.dp).background(KbBorder.copy(alpha = 0.8f)))
                    Spacer(Modifier.height(5.dp))
                    for (kind in kinds) {
                        MenuItem(kind, sel = kind == selected, rail = true) { onSelect(kind) }
                    }
                } else {
                    val isCollapsed = groupName in collapsedGroups
                    val chevronDeg by animateFloatAsState(
                        targetValue = if (isCollapsed) -90f else 0f,
                        animationSpec = tween(150),
                        label = "group-chevron-$groupName",
                    )
                    Spacer(Modifier.height(10.dp))
                    val headerInteraction = remember { MutableInteractionSource() }
                    val headerHovered by headerInteraction.collectIsHoveredAsState()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .hoverable(headerInteraction)
                            .background(if (headerHovered) Color(0xFF111827).copy(alpha = 0.03f) else Color.Transparent)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable {
                                collapsedGroups = if (isCollapsed) collapsedGroups - groupName else collapsedGroups + groupName
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            groupName,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (headerHovered) KbTextMain else KbTextSub.copy(alpha = 0.85f),
                            modifier = Modifier.weight(1f),
                        )
                        if (isCollapsed) {
                            Text("${kinds.size}", fontSize = 10.sp, color = KbTextSub.copy(alpha = 0.65f))
                            Spacer(Modifier.width(4.dp))
                        }
                        SmallChevron(
                            color = KbTextSub.copy(alpha = 0.7f),
                            modifier = Modifier.size(11.dp).rotate(chevronDeg),
                        )
                    }
                    AnimatedVisibility(
                        visible = !isCollapsed,
                        enter = expandVertically(tween(150)) + fadeIn(tween(130)),
                        exit = shrinkVertically(tween(130)) + fadeOut(tween(100)),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            for (kind in kinds) {
                                MenuItem(kind, sel = kind == selected, rail = false) { onSelect(kind) }
                            }
                        }
                    }
                }
            }
        }

        Box(Modifier.fillMaxWidth().padding(horizontal = if (rail) 8.dp else 10.dp).height(1.dp).background(KbBorder.copy(alpha = 0.85f)))

        // 底部用户卡（唯一「设置」入口，避免在菜单列表里重复占一行）
        if (rail) {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected == MenuKind.SETTINGS) KbPrimary.copy(alpha = 0.1f) else Color.Transparent)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onSelect(MenuKind.SETTINGS) },
                    contentAlignment = Alignment.Center,
                ) {
                    UserAvatar(displayName, avatarUrl = avatarUrl, server = session.server)
                }
            }
        } else {
            val userInteraction = remember { MutableInteractionSource() }
            val userHovered by userInteraction.collectIsHoveredAsState()
            val settingsSel = selected == MenuKind.SETTINGS
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        when {
                            settingsSel -> KbPrimary.copy(alpha = 0.09f)
                            userHovered -> Color(0xFF111827).copy(alpha = 0.04f)
                            else -> Color.Transparent
                        }
                    )
                    .hoverable(userInteraction)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onSelect(MenuKind.SETTINGS) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UserAvatar(displayName, avatarUrl = avatarUrl, server = session.server)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            displayName,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (settingsSel) KbPrimary else KbTextMain,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "设置与账号",
                            fontSize = 10.sp,
                            color = if (settingsSel) KbPrimary.copy(alpha = 0.85f) else KbTextSub,
                        )
                    }
                }
                Text(
                    "退出",
                    fontSize = 11.sp,
                    color = KbTextSub,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(onClick = onLogout)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun QuickJumpBar(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .height(31.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (hovered) Color.White else Color(0xFF111827).copy(alpha = 0.04f))
            .border(1.dp, if (hovered) KbBorder else Color.Transparent, RoundedCornerShape(8.dp))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchMiniIcon(KbTextSub, Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text("快速跳转", fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.weight(1f))
        Text(
            "Ctrl K",
            fontSize = 9.5.sp,
            color = KbTextSub.copy(alpha = 0.8f),
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.9f))
                .border(0.6.dp, KbBorder, RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun RailSearchButton(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (hovered) Color(0xFF111827).copy(alpha = 0.05f) else Color.Transparent)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SearchMiniIcon(KbTextSub, Modifier.size(16.dp))
    }
}

@Composable
private fun SearchMiniIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val s = w * 0.11f
        val r = w * 0.30f
        drawCircle(color, radius = r, center = Offset(w * 0.43f, w * 0.43f), style = Stroke(width = s))
        drawLine(color, Offset(w * 0.65f, w * 0.65f), Offset(w * 0.88f, w * 0.88f), strokeWidth = s, cap = StrokeCap.Round)
    }
}

@Composable
private fun SmallChevron(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.36f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.78f, h * 0.36f)
        }
        drawPath(path, color, style = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun QuickJumpDialog(
    canAdmin: Boolean,
    current: MenuKind,
    onDismiss: () -> Unit,
    onPick: (MenuKind) -> Unit,
) {
    var kw by remember { mutableStateOf("") }
    var activeIdx by remember { mutableStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val allItems = remember(canAdmin) {
        enumValues<MenuKind>().filter { canAdmin || it != MenuKind.ADMIN }
    }
    val matches = remember(allItems, kw) {
        val q = kw.trim().lowercase()
        if (q.isEmpty()) allItems
        else allItems.filter { k ->
            k.label.lowercase().contains(q) ||
                k.name.lowercase().contains(q) ||
                (menuGroupLabel(k)?.lowercase()?.contains(q) == true)
        }
    }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    LaunchedEffect(kw) { activeIdx = 0 }

    val dialogState = androidx.compose.ui.window.rememberDialogState(
        position = androidx.compose.ui.window.WindowPosition(Alignment.Center),
        size = androidx.compose.ui.unit.DpSize(460.dp, 420.dp),
    )

    androidx.compose.ui.window.DialogWindow(
        onCloseRequest = onDismiss,
        state = dialogState,
        title = "快速跳转（Ctrl+K）",
        resizable = true,
        onPreviewKeyEvent = { e ->
            if (e.type != KeyEventType.KeyDown) return@DialogWindow false
            when (e.key) {
                Key.Escape -> { onDismiss(); true }
                Key.DirectionDown -> {
                    if (matches.isNotEmpty()) activeIdx = (activeIdx + 1) % matches.size
                    true
                }
                Key.DirectionUp -> {
                    if (matches.isNotEmpty()) activeIdx = (activeIdx - 1 + matches.size) % matches.size
                    true
                }
                Key.Enter, Key.NumPadEnter -> {
                    matches.getOrNull(activeIdx)?.let(onPick)
                    true
                }
                else -> false
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.White),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchMiniIcon(KbTextSub, Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (kw.isEmpty()) {
                        Text("输入页面或分组名称…", fontSize = 13.5.sp, color = KbTextSub.copy(alpha = 0.7f))
                    }
                    BasicTextField(
                        value = kw,
                        onValueChange = { kw = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 13.5.sp, color = KbTextMain),
                        cursorBrush = SolidColor(KbPrimary),
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    )
                }
                Text(
                    "ESC",
                    fontSize = 9.5.sp,
                    color = KbTextSub,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(KbBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            HorizontalDivider()
            if (matches.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    Text("没有匹配的功能", fontSize = 12.5.sp, color = KbTextSub)
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    matches.forEachIndexed { idx, kind ->
                        val active = idx == activeIdx
                        val group = menuGroupLabel(kind) ?: "常用"
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) KbPrimary.copy(alpha = 0.09f) else Color.Transparent)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { onPick(kind) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MenuGlyph(
                                kind,
                                tint = if (active) KbPrimary else KbTextSub,
                                secondary = if (active) KbPrimary.copy(alpha = 0.42f) else KbTextSub.copy(alpha = 0.35f),
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                kind.label,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) KbPrimary else KbTextMain,
                                modifier = Modifier.weight(1f),
                            )
                            if (kind == current) {
                                Text("当前", fontSize = 10.sp, color = KbPrimary)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(group, fontSize = 10.5.sp, color = KbTextSub)
                        }
                    }
                }
            }
        }
    }
}

/** 语义色板（方案二）：浏览=蓝 学习=绿 社交=琥珀 数据=紫 管理=石板——侧栏与首页卡片共用 */
private fun menuTile(kind: MenuKind): Pair<Color, Color> = when (kind) {
    MenuKind.HOME -> KbTileSemBlue
    MenuKind.DOCS -> KbTileSemBlue
    MenuKind.SHARES -> KbTileSemBlue
    MenuKind.FAVORITES -> KbTileSemBlue
    MenuKind.FILES -> KbTileSemBlue
    MenuKind.COURSES -> KbTileSemGreen
    MenuKind.EXAMS -> KbTileSemGreen
    MenuKind.CARDS -> KbTileSemGreen
    MenuKind.DM -> KbTileSemAmber
    MenuKind.CHAT -> KbTileSemAmber
    MenuKind.MAIL -> KbTileSemAmber
    MenuKind.NOTIFICATIONS -> KbTileSemAmber
    MenuKind.RANKING -> KbTileSemViolet
    MenuKind.POINTS -> KbTileSemViolet
    MenuKind.BADGES -> KbTileSemViolet
    MenuKind.SOFTWARE -> KbTileSemSlate
    MenuKind.ADMIN -> KbTileSemSlate
    MenuKind.SETTINGS -> KbTileSemSlate
}

@Composable
private fun MenuItem(kind: MenuKind, sel: Boolean, rail: Boolean, badge: Int = 0, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        sel -> KbPrimary.copy(alpha = 0.09f)
        hovered -> Color(0xFF111827).copy(alpha = 0.045f)
        else -> Color.Transparent
    }
    val fg = when {
        sel -> KbPrimary
        hovered -> KbTextMain
        else -> KbTextSub
    }
    val fgSub = if (sel) KbPrimary.copy(alpha = 0.42f) else KbTextSub.copy(alpha = 0.34f)

    if (rail) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(bg)
                .hoverable(interaction)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (sel) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(3.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(KbPrimary),
                )
            }
            Box(contentAlignment = Alignment.Center) {
                MenuGlyph(kind, tint = fg, secondary = fgSub, modifier = Modifier.size(18.dp))
                if (badge > 0) {
                    val ringColor = if (sel) Color(0xFFEEF0FC) else KbRailBg
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 3.dp, y = (-2).dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(ringColor)
                            .padding(1.5.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFDC2626)),
                    )
                }
            }
        }
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .height(33.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(bg)
                .hoverable(interaction)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onClick),
        ) {
            if (sel) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(3.dp)
                        .height(15.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(KbPrimary),
                )
            }
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(start = 11.dp, end = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MenuGlyph(kind, tint = fg, secondary = fgSub, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(9.dp))
                Text(
                    kind.label,
                    fontSize = 12.5.sp,
                    color = fg,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (badge > 0) {
                    Box(
                        Modifier
                            .height(18.dp)
                            .widthIn(min = 18.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFDC2626).copy(alpha = 0.12f))
                            .padding(horizontal = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (badge > 99) "99+" else "$badge",
                            fontSize = 10.sp,
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            lineHeight = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserAvatar(
    username: String,
    avatarUrl: String = "",
    server: String = "",
    onClick: (() -> Unit)? = null,
) {
    val bmp = rememberDmPublicBitmap(avatarUrl, server)
    val baseMod = Modifier
        .size(28.dp)
        .clip(CircleShape)
        .let { m -> if (onClick != null) m.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick) else m }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = username,
            contentScale = ContentScale.Crop,
            modifier = baseMod.border(0.8.dp, KbBorder, CircleShape),
        )
    } else {
        Box(
            baseMod.background(KbIconGradient(KbTileBlue.first, KbTileBlue.second)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                username.take(1).uppercase(),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun SidebarToggleButton(collapsed: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (hovered) Color(0xFF111827).copy(alpha = 0.06f) else Color.Transparent)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(15.dp)) {
            val w = size.width
            val h = size.height
            val sw = w * 0.11f
            val tint = if (hovered) KbTextMain else KbTextSub
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.08f, h * 0.14f),
                size = Size(w * 0.84f, h * 0.72f),
                cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                style = Stroke(width = sw),
            )
            val divX = if (collapsed) w * 0.34f else w * 0.42f
            drawLine(tint, Offset(divX, h * 0.16f), Offset(divX, h * 0.84f), strokeWidth = sw)
            val arrow = Path().apply {
                if (collapsed) {
                    moveTo(w * 0.56f, h * 0.38f)
                    lineTo(w * 0.70f, h * 0.50f)
                    lineTo(w * 0.56f, h * 0.62f)
                } else {
                    moveTo(w * 0.70f, h * 0.38f)
                    lineTo(w * 0.56f, h * 0.50f)
                    lineTo(w * 0.70f, h * 0.62f)
                }
            }
            drawPath(arrow, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun Header(kind: MenuKind, rail: Boolean, onToggleRail: () -> Unit) {
    val group = menuGroupLabel(kind)
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(Color.White)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SidebarToggleButton(collapsed = rail, onClick = onToggleRail)
        Spacer(Modifier.width(8.dp))
        if (group != null) {
            Text(group, fontSize = 12.5.sp, color = KbTextSub)
            Text(" / ", fontSize = 12.5.sp, color = KbTextSub.copy(alpha = 0.5f))
        }
        Text(kind.label, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
        Spacer(Modifier.weight(1f))
        Text(
            if (rail) "Ctrl+B 展开菜单" else "Ctrl+B 收起菜单",
            fontSize = 10.5.sp,
            color = KbTextSub.copy(alpha = 0.7f),
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onToggleRail)
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(KbBorder))
}

@Composable
private fun HorizontalDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(KbBorder))
}

@Composable
private fun PanelHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center)
    }
}

/**
 * 首页快照：菜单来回切换时先拿上次数据立即出画面，再后台刷新（30s TTL，账号隔离由 SwrCache 保证）。
 */
private data class HomeSnap(
    val ov: HomeOverview,
    val notices: List<AnnouncementItem>,
    val recent: List<DocSummary>,
    val trendLabels: List<String>,
    val trendCounts: List<Int>,
    val catSegments: List<Triple<String, Int, Color>>,
)

@Composable
private fun HomePanel(
    session: Session,
    onNavigate: (MenuKind) -> Unit,
    onOpenDoc: (Long) -> Unit,
) {
    val api = remember(session) { ApiClient(session.server) }
    // 统一走 SwrCache（account 隔离由它按完整 token 做，别再用局部 object 各存一份）
    val cached = remember(session.server, session.token) { SwrCache.get<HomeSnap>(session, "home") }
    var ov by remember { mutableStateOf(cached?.ov) }
    var notices by remember { mutableStateOf(cached?.notices ?: emptyList()) }
    var recent by remember { mutableStateOf(cached?.recent ?: emptyList()) }
    var loading by remember { mutableStateOf(cached == null) }
    var loadFailed by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    var trendLabels by remember { mutableStateOf(cached?.trendLabels ?: emptyList()) }
    var trendCounts by remember { mutableStateOf(cached?.trendCounts ?: emptyList()) }
    var catSegments by remember { mutableStateOf(cached?.catSegments ?: emptyList()) }
    val dismissedKey = remember(session.server, session.username) {
        "dismissed_notices_" + Integer.toHexString("${session.server}|${session.username}".hashCode())
    }
    var dismissedNoticeIds by remember(dismissedKey) {
        mutableStateOf(
            ConfigStore.readString(dismissedKey)
                .split(',')
                .mapNotNull { it.trim().toLongOrNull() }
                .toSet(),
        )
    }
    fun dismissNotice(id: Long) {
        val next = dismissedNoticeIds + id
        dismissedNoticeIds = next
        ConfigStore.writeString(dismissedKey, next.joinToString(","))
    }
    fun restoreNotices() {
        dismissedNoticeIds = emptySet()
        ConfigStore.writeString(dismissedKey, "")
    }

    // 首页各块独立降级：某一块取不到不拖垮整页（概览/公告失败就是空，不弹错）
    LaunchedEffect(session.server, session.token, refresh) {
        // 已有缓存时不要退回骨架屏：后台静默刷新，切页回来是「秒开」
        loading = ov == null
        // 三个接口互不依赖：并发发（原来串行，首页每次进来白等 2 个 RTT 的骨架屏）
        val ovJob = async { runCatching { api.overview(session.token) }.getOrNull() }
        val noticesJob = async { runCatching { api.announcements(session.token) }.getOrDefault(emptyList()) }
        val docsJob = async { runCatching { api.docs(session.token, size = 80, sort = "latest").items }.getOrDefault(emptyList()) }
        val freshOv = ovJob.await()
        if (freshOv != null) ov = freshOv
        // 后面按 pinned 拆两组展示，filter 保留原顺序，这里再排一次是多余工作
        notices = noticesJob.await()
        val latest = docsJob.await()
        recent = latest.take(6)
        // 近 7 天更新趋势：每篇只解析一次日期再按天分桶。
        // 原来内层对每篇 × 每天各 parse 一次（7×80 次），把异常当控制流用，活跃库上纯属浪费。
        val fmt = java.time.format.DateTimeFormatter.ofPattern("MM-dd")
        val days = (6 downTo 0).map { java.time.LocalDate.now().minusDays(it.toLong()) }
        val updatedDays = latest.mapNotNull { doc ->
            runCatching { java.time.LocalDate.parse(doc.updatedAt.take(10)) }.getOrNull()
        }
        trendLabels = days.map { it.format(fmt) }
        trendCounts = days.map { d -> updatedDays.count { it == d } }
        // 分类分布：前 4 类 + 其余折成「其他」。尾部直接丢掉的话，图例与合计只剩一部分分布，
        // 看着却像完整分类；空数据也不造假分段（DonutChart 自己会画灰色空环）。
        val palette = listOf(KbTileSemViolet.first, KbTileSemGreen.first, KbTileSemBlue.first, KbTileSemAmber.first)
        val grouped = latest.groupBy { it.category?.takeIf { c -> c.isNotBlank() } ?: "未分类" }
            .map { (k, v) -> k to v.size }
            .sortedByDescending { it.second }
        val head = grouped.take(4)
        val tailCount = grouped.drop(4).sumOf { it.second }
        val segments = if (tailCount > 0) head + ("其他" to tailCount) else head
        catSegments = segments.mapIndexed { i, (k, v) ->
            Triple(k, v, palette.getOrElse(i) { Color(0xFF9CA3AF) })
        }
        // 概览失败时别把缓存刷成「新鲜」：否则坏接口期间旧快照会一直被当成最新
        if (freshOv != null) {
            loadFailed = false
            SwrCache.put(
                session, "home",
                HomeSnap(freshOv, notices, recent, trendLabels, trendCounts, catSegments),
            )
        } else {
            loadFailed = ov == null && latest.isEmpty() && notices.isEmpty()
        }
        loading = false
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 22.dp),
    ) {
        val visibleNotices = notices.filterNot { it.id in dismissedNoticeIds }
        val hiddenNoticeCount = (notices.size - visibleNotices.size).coerceAtLeast(0)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${greeting()}，${session.username}",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = KbTextMain,
                )
                Spacer(Modifier.height(4.dp))
                Text("从最近更新的文章继续，或者直接问 AI。", fontSize = 12.5.sp, color = KbTextSub)
            }
            if (hiddenNoticeCount > 0) {
                TextButton(onClick = ::restoreNotices, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("显示公告($hiddenNoticeCount)", fontSize = 11.5.sp, color = KbTextSub)
                }
            }
            TextButton(onClick = { refresh++ }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(if (loading) "刷新中…" else "刷新", fontSize = 11.5.sp)
            }
        }
        Spacer(Modifier.height(14.dp))

        // 置顶公告真正放在最顶部（问候语正下方、指标卡与图表之前）；支持点 × 忽略并记住
        val pinnedNotices = visibleNotices.filter { it.pinned }
        val normalNotices = visibleNotices.filterNot { it.pinned }
        if (pinnedNotices.isNotEmpty()) {
            pinnedNotices.take(2).forEach { a ->
                AnnouncementCard(a, onDismiss = { dismissNotice(a.id) })
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(4.dp))
        }

        // 概览：已发布文档 / 本周新增 / 成员（+ 管理员待审核）；加载中显示「—」避免闪 0
        val o = ov
        Row(Modifier.fillMaxWidth()) {
            StatCard("已发布文章", o?.totalDocs, KbTileSemBlue, MenuKind.DOCS, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            StatCard("本周新增", o?.weekNew, KbTileSemGreen, MenuKind.HOME, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            StatCard("在册成员", o?.members, KbTileSemViolet, MenuKind.DM, Modifier.weight(1f))
            val pending = o?.pendingReview
            if (pending != null) {
                Spacer(Modifier.width(12.dp))
                StatCard("待审核", pending, KbTileSemSlate, MenuKind.NOTIFICATIONS, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(14.dp))

        // 高频快捷入口提到首屏：17 项侧栏太长，常用功能无需滚过图表和文章列表即可直达
        Row(Modifier.fillMaxWidth()) {
            QuickCard("问 AI", "检索知识库并给出出处", MenuKind.CHAT, Modifier.weight(1f)) {
                onNavigate(MenuKind.CHAT)
            }
            Spacer(Modifier.width(12.dp))
            QuickCard("全部文章", "浏览与新建文档", MenuKind.DOCS, Modifier.weight(1f)) {
                onNavigate(MenuKind.DOCS)
            }
            Spacer(Modifier.width(12.dp))
            QuickCard("我的文件", "附件与上传记录", MenuKind.FILES, Modifier.weight(1f)) {
                onNavigate(MenuKind.FILES)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            QuickCard("我的收藏", "收藏过的文章", MenuKind.FAVORITES, Modifier.weight(1f)) { onNavigate(MenuKind.FAVORITES) }
            Spacer(Modifier.width(12.dp))
            QuickCard("复习卡片", "按间隔复习", MenuKind.CARDS, Modifier.weight(1f)) { onNavigate(MenuKind.CARDS) }
            Spacer(Modifier.width(12.dp))
            QuickCard("私信", "与同事一对一沟通", MenuKind.DM, Modifier.weight(1f)) { onNavigate(MenuKind.DM) }
        }
        Spacer(Modifier.height(16.dp))

        // 趋势与分类分布：复用看板图表组件，数据来自「最近更新的 80 篇」——标题如实标注范围，
        // 否则文档总数过 80 后，读者会把截断后的样本当成全局分布
        if (trendLabels.isNotEmpty()) {
            Row(Modifier.fillMaxWidth()) {
                LineChart(
                    title = "近 7 天更新（最近 80 篇）",
                    labels = trendLabels,
                    series = listOf(Triple("更新篇数", trendCounts, KbTileSemViolet.first)),
                    modifier = Modifier.weight(1.7f),
                )
                Spacer(Modifier.width(12.dp))
                DonutChart(title = "分类分布（最近 80 篇）", segments = catSegments, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(18.dp))
        }

        // 普通公告：放在图表下方避免挤占首屏指标，最多两条
        if (normalNotices.isNotEmpty()) {
            normalNotices.take(2).forEach { a ->
                AnnouncementCard(a, onDismiss = { dismissNotice(a.id) })
                Spacer(Modifier.height(10.dp))
            }
        }

        SectionCard(title = "最近更新", action = "查看全部", onAction = { onNavigate(MenuKind.DOCS) }) {
            when {
                loading && recent.isEmpty() -> Box(Modifier.height(180.dp)) { KbSkeletonList(rows = 4) }
                loadFailed && recent.isEmpty() -> Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text("首页数据加载失败，请检查网络", fontSize = 12.sp, color = KbTextSub)
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { refresh++ }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("重试", fontSize = 12.sp)
                    }
                }
                recent.isEmpty() -> Text(
                    "还没有已发布的文章",
                    fontSize = 12.sp,
                    color = KbTextSub,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
                else -> recent.forEachIndexed { idx, d ->
                    if (idx > 0) {
                        Box(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                .height(1.dp).background(KbBorder.copy(alpha = 0.7f)),
                        )
                    }
                    HomeDocRow(d) { onOpenDoc(d.id) }
                }
            }
        }
    }
}

/** 时段问候（与 Web 端首页口径一致：不出现具体钟点，只分时段）。 */
private fun greeting(): String {
    val h = java.time.LocalTime.now().hour
    return when {
        h < 6 -> "夜深了"
        h < 12 -> "早上好"
        h < 14 -> "中午好"
        h < 18 -> "下午好"
        else -> "晚上好"
    }
}

@Composable
private fun StatCard(
    label: String,
    value: Long?,
    tile: Pair<Color, Color>,
    icon: MenuKind,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 11.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text(
                value?.toString() ?: "—",
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                color = KbTextMain,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tile.first.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            MenuGlyph(icon, tile.first, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun AnnouncementCard(a: AnnouncementItem, onDismiss: (() -> Unit)? = null) {
    // 置顶/紧急用暖黄底提醒，普通通知保持白底卡（避免所有公告都像警告）
    val bg = if (a.pinned) Color(0xFFFFFBEB) else Color.White
    val borderColor = if (a.pinned) Color(0xFFFDE68A) else KbBorder
    val titleColor = if (a.pinned) Color(0xFF92400E) else KbTextMain
    val bodyColor = if (a.pinned) Color(0xFF92400E) else KbTextSub
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (a.pinned) {
                    Text(
                        "置顶",
                        fontSize = 9.5.sp,
                        color = Color(0xFFB45309),
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFFFDE68A))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(a.title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val body = a.content.replace(HTML_TAG, " ").replace(WHITESPACE_RUN, " ").trim()
            if (body.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(body, fontSize = 11.5.sp, color = bodyColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (a.createdAt.isNotBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                fmtTime(a.createdAt).take(10),
                fontSize = 10.sp,
                color = if (a.pinned) Color(0xFFB45309) else KbTextSub,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        if (onDismiss != null) {
            Spacer(Modifier.width(6.dp))
            val closeHoverSrc = remember { MutableInteractionSource() }
            val closeHovered by closeHoverSrc.collectIsHoveredAsState()
            Box(
                Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (closeHovered) titleColor.copy(alpha = 0.10f) else Color.Transparent)
                    .hoverable(closeHoverSrc)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text("×", fontSize = 15.sp, color = bodyColor.copy(alpha = 0.8f), fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
            Spacer(Modifier.weight(1f))
            if (action != null && onAction != null) {
                Text(
                    action, fontSize = 11.sp, color = KbPrimary,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onAction).padding(4.dp),
                )
            }
        }
        HorizontalDivider()
        Column(Modifier.padding(vertical = 6.dp)) { content() }
    }
}

@Composable
private fun HomeDocRow(d: DocSummary, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (hovered) KbHoverBg else Color.Transparent)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val cat = d.category?.takeIf { it.isNotBlank() }
                if (cat != null) {
                    KbTag(cat, KbTone.Primary)
                }
                Text(
                    d.title.ifBlank { "（无标题）" },
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = KbTextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(
                    d.ownerName.takeIf { it.isNotBlank() },
                    fmtTime(d.updatedAt).takeIf { it.isNotBlank() },
                ).joinToString(" · "),
                fontSize = 10.5.sp,
                color = KbTextSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text("${d.views} 浏览", fontSize = 10.5.sp, color = KbTextSub)
        Spacer(Modifier.width(6.dp))
        Text("›", fontSize = 14.sp, color = KbTextSub.copy(alpha = 0.7f))
    }
}

@Composable
private fun QuickCard(title: String, desc: String, kind: MenuKind, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (hovered) KbHoverBg else Color.White)
            .border(1.dp, if (hovered) KbCardBorderHover else KbBorder, RoundedCornerShape(12.dp))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tile = menuTile(kind)
        Box(
            Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(KbIconGradient(tile.first, tile.second)),
            contentAlignment = Alignment.Center,
        ) {
            MenuGlyph(kind, Color.White, Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(desc, fontSize = 10.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun UpdateBanner(info: AppVersionInfo, onOpen: () -> Unit, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFFFFF7E6)).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("发现新版本 ${info.versionName}", fontSize = 12.sp, color = Color(0xFF92400E), fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(12.dp))
        Text(
            "查看更新", fontSize = 11.5.sp, color = Color(0xFFB45309), fontWeight = FontWeight.Medium,
            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onOpen),
        )
        Spacer(Modifier.weight(1f))
        Text("关闭", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onDismiss))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFFDE68A)))
}

// NotificationsPanel 已拆分至 NotificationsPanel.kt


@Composable
internal fun DesktopPasswordField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    isError: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val outerShape = RoundedCornerShape(11.dp)
    val innerShape = RoundedCornerShape(9.dp)
    val borderColor = when {
        isError -> Color(0xFFDC2626)
        focused -> KbPrimary
        hovered -> Color(0xFFCBD5E1)
        else -> Color(0xFFE2E8F0)
    }
    val ringColor = when {
        focused && isError -> Color(0xFFDC2626).copy(alpha = 0.14f)
        focused -> KbPrimary.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
        Box(
            Modifier
                .fillMaxWidth()
                .background(ringColor, outerShape)
                .padding(2.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.5.sp, color = KbTextMain),
                visualTransformation = if (visible) {
                    androidx.compose.ui.text.input.VisualTransformation.None
                } else {
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                },
                cursorBrush = androidx.compose.ui.graphics.SolidColor(KbPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .hoverable(hoverSource)
                    .onFocusChanged { focused = it.isFocused }
                    .clip(innerShape)
                    .background(if (focused) Color.White else Color(0xFFF8FAFC))
                    .border(if (focused) 1.5.dp else 1.dp, borderColor, innerShape),
                decorationBox = { inner ->
                    Row(
                        Modifier.fillMaxSize().padding(start = 12.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (value.isEmpty()) Text(placeholder, fontSize = 12.5.sp, color = Color(0xFF94A3B8))
                            inner()
                        }
                        val tint = if (visible) KbPrimary else Color(0xFF64748B)
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(onClick = onToggleVisible),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.size(16.dp)) {
                                val w = size.width
                                val h = size.height
                                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 1.5f.dp.toPx(),
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                                )
                                val path = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(w * 0.08f, h * 0.5f)
                                    cubicTo(w * 0.28f, h * 0.16f, w * 0.72f, h * 0.16f, w * 0.92f, h * 0.5f)
                                    cubicTo(w * 0.72f, h * 0.84f, w * 0.28f, h * 0.84f, w * 0.08f, h * 0.5f)
                                    close()
                                }
                                drawPath(path, tint, style = stroke)
                                drawCircle(tint, radius = w * 0.14f, center = Offset(w * 0.5f, h * 0.5f))
                                if (!visible) {
                                    drawLine(
                                        tint,
                                        Offset(w * 0.16f, h * 0.84f),
                                        Offset(w * 0.84f, h * 0.16f),
                                        strokeWidth = 1.5f.dp.toPx(),
                                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                                    )
                                }
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun SettingsCardHeader(
    glyph: String,
    gradient: Pair<Color, Color>,
    title: String,
    subtitle: String,
    tagText: String = "",
    tagTone: KbTone = KbTone.Neutral,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        KbGlyphTile(glyph, gradient, size = 34, corner = 9)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
            Text(subtitle, fontSize = 11.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (tagText.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            KbTag(tagText, tagTone)
        }
    }
}

/** 桌面端界面偏好（响应式内存态 + ConfigStore 持久化） */
private object DesktopPrefs {
    private val _showArticleCovers = mutableStateOf(ConfigStore.readBool("showArticleCovers", true))
    val showArticleCovers: Boolean get() = _showArticleCovers.value

    fun setShowArticleCovers(v: Boolean) {
        _showArticleCovers.value = v
        ConfigStore.writeBool("showArticleCovers", v)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SettingsPanel(
    session: Session,
    onLogout: () -> Unit = {},
    onProfileUpdated: () -> Unit = {},
    initialCategory: String? = null,
    initialUpdate: AppVersionInfo? = null,
    onInitialCategoryConsumed: () -> Unit = {},
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val awtFrame = LocalAwtWindow.current as? Frame
    // 个人资料编辑（头像上传/清除 + 昵称 + 简介 + 性别 + 修改密码）
    var profile by remember(session.server, session.token) { mutableStateOf<ApiClient.UserProfile?>(null) }
    var profileLoading by remember(session.server, session.token) { mutableStateOf(true) }
    var displayNameDraft by remember(session.server, session.token) { mutableStateOf(session.username) }
    var bioDraft by remember(session.server, session.token) { mutableStateOf("") }
    var genderDraft by remember(session.server, session.token) { mutableStateOf("") }
    var avatarAtLoad by remember(session.server, session.token) { mutableStateOf("") }
    var avatarDraft by remember(session.server, session.token) { mutableStateOf("") }
    var localAvatarBmp by remember(session.server, session.token) { mutableStateOf<ImageBitmap?>(null) }
    var avatarUploading by remember { mutableStateOf(false) }
    var profileSaving by remember { mutableStateOf(false) }
    var profileMsg by remember { mutableStateOf("") }
    var profileMsgOk by remember { mutableStateOf(true) }
    var pwdDialogOpen by remember { mutableStateOf(false) }
    var oldPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirmPwd by remember { mutableStateOf("") }
    var pwdBusy by remember { mutableStateOf(false) }
    var pwdMsg by remember { mutableStateOf("") }

    // 登录设备（N181）/ API 密钥 / 注销账号（N179）
    var devices by remember(session.server, session.token) { mutableStateOf<List<ApiClient.LoginDevice>>(emptyList()) }
    var devicesLoading by remember { mutableStateOf(false) }
    var devicesLoaded by remember { mutableStateOf(false) }
    var devicesMsg by remember { mutableStateOf("") }
    var devicesMsgOk by remember { mutableStateOf(true) }
    var apiKeys by remember(session.server, session.token) { mutableStateOf<List<ApiClient.MyApiKey>>(emptyList()) }
    var keysLoading by remember { mutableStateOf(false) }
    var keysLoaded by remember { mutableStateOf(false) }
    var keysMsg by remember { mutableStateOf("") }
    var keysMsgOk by remember { mutableStateOf(true) }
    var keyDialogOpen by remember { mutableStateOf(false) }
    var keyNameDraft by remember { mutableStateOf("") }
    var keyDaysDraft by remember { mutableStateOf("90") }
    var keyScopesDraft by remember { mutableStateOf("") }
    var keyIpsDraft by remember { mutableStateOf("") }
    var keyBusy by remember { mutableStateOf(false) }
    var keyErr by remember { mutableStateOf("") }
    var newKeyPlain by remember { mutableStateOf("") }
    var confirmDeleteAccount by remember { mutableStateOf(false) }
    var deletePwd by remember { mutableStateOf("") }
    var deleteBusy by remember { mutableStateOf(false) }
    var deleteMsg by remember { mutableStateOf("") }

    fun loadDevices() {
        if (devicesLoading) return
        devicesLoading = true
        scope.launch {
            try {
                devices = api.loginSessions(session.token)
                devicesLoaded = true
                devicesMsg = ""
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!e.canceled()) {
                    devicesMsg = e.message ?: "登录设备加载失败"
                    devicesMsgOk = false
                }
            } finally {
                devicesLoading = false
            }
        }
    }

    fun loadApiKeys() {
        if (keysLoading) return
        keysLoading = true
        scope.launch {
            try {
                apiKeys = api.myApiKeys(session.token)
                keysLoaded = true
                keysMsg = ""
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!e.canceled()) {
                    keysMsg = e.message ?: "密钥列表加载失败"
                    keysMsgOk = false
                }
            } finally {
                keysLoading = false
            }
        }
    }

    LaunchedEffect(session.server, session.token) {
        profileLoading = true
        runCatching { api.myProfile(session.token) }
            .onFailure { it.rethrowCancel() }
            .onSuccess { p ->
                profile = p
                displayNameDraft = p.displayName.ifBlank { p.username }
                bioDraft = p.bio
                genderDraft = p.gender
                avatarAtLoad = p.avatar
                avatarDraft = p.avatar
                localAvatarBmp = null
            }
        profileLoading = false
    }

    fun pickAvatarImage() {
        if (avatarUploading || profileSaving) return
        val frame = awtFrame ?: run { profileMsg = "无法打开文件选择器"; profileMsgOk = false; return }
        val fd = FileDialog(frame, "选择头像图片", FileDialog.LOAD)
        fd.isMultipleMode = false
        fd.setFilenameFilter { _, fname ->
            fname.substringAfterLast('.', "").lowercase() in DM_IMG_EXT_MIME
        }
        fd.isVisible = true
        val f = fd.files.firstOrNull() ?: return
        val mime = DM_IMG_EXT_MIME[f.extension.lowercase()]
        if (mime == null) {
            profileMsg = "仅支持 PNG / JPG / GIF / WebP / BMP 图片"
            profileMsgOk = false
            return
        }
        if (f.length() > 8L * 1024 * 1024) {
            profileMsg = "头像图片不能超过 8MB"
            profileMsgOk = false
            return
        }
        avatarUploading = true
        profileMsg = "正在上传头像…"
        profileMsgOk = true
        scope.launch {
            try {
                val preview = withContext(Dispatchers.IO) {
                    runCatching { f.inputStream().use { loadImageBitmap(it) } }.getOrNull()
                }
                if (preview != null) localAvatarBmp = preview
                val url = api.uploadInlineImage(session.token, f, mime)
                avatarDraft = url
                profileMsg = "头像已上传，点击「保存资料」生效（需管理员审核通过后对外展示）"
                profileMsgOk = true
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                localAvatarBmp = null
                if (!e.canceled()) {
                    profileMsg = e.message ?: "头像上传失败"
                    profileMsgOk = false
                }
            } finally {
                avatarUploading = false
            }
        }
    }

    fun saveProfile() {
        val dn = displayNameDraft.trim()
        if (dn.isEmpty()) {
            profileMsg = "昵称不能为空"
            profileMsgOk = false
            return
        }
        if (profileSaving || avatarUploading) return
        profileSaving = true
        profileMsg = ""
        val avatarToSend: String? = if (avatarDraft != avatarAtLoad) avatarDraft else null
        scope.launch {
            try {
                val updated = api.updateMyProfile(
                    token = session.token,
                    displayName = dn,
                    bio = bioDraft.trim().take(200),
                    gender = genderDraft,
                    avatar = avatarToSend,
                )
                profile = updated
                displayNameDraft = updated.displayName.ifBlank { updated.username }
                bioDraft = updated.bio
                genderDraft = updated.gender
                avatarAtLoad = updated.avatar
                avatarDraft = updated.avatar
                if (updated.avatarPending == null) localAvatarBmp = null
                SwrCache.put(
                    session,
                    "sidebar-me",
                    ApiClient.DmMeProfile(updated.id, updated.displayName, updated.avatar),
                )
                onProfileUpdated()
                profileMsgOk = true
                profileMsg = if (!updated.avatarPending.isNullOrBlank()) {
                    "资料已保存；新头像已提交审核，通过前对外仍展示原头像，请勿重复提交"
                } else {
                    "个人资料已保存并同步"
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!e.canceled()) {
                    profileMsg = e.message ?: "保存失败"
                    profileMsgOk = false
                }
            } finally {
                profileSaving = false
            }
        }
    }

    var checking by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var remote by remember { mutableStateOf<AppVersionInfo?>(null) }
    // 本地数据：图片缓存条数（内存态）与操作结果提示
    var imgCacheCount by remember { mutableStateOf(docImageCacheSize()) }
    var localMsg by remember { mutableStateOf("") }
    var localMsgOk by remember { mutableStateOf(true) }
    var connMsg by remember { mutableStateOf("") }
    var connMsgOk by remember { mutableStateOf(true) }
    // 应用内更新：下载进度 / 结果提示
    var downloading by remember { mutableStateOf(false) }
    var dlProgress by remember { mutableStateOf(0f) }
    var dlText by remember { mutableStateOf("") }
    var updateMsg by remember { mutableStateOf("") }
    // 顶部筛选页签 + 搜索词 + 危险操作二次确认弹窗
    var category by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    // 从顶部更新横幅跳转时直达「版本更新」页签并带入已检出的新版本详情（省去再找菜单与重复点击检查）
    LaunchedEffect(initialCategory, initialUpdate) {
        if (!initialCategory.isNullOrBlank()) {
            category = initialCategory
            query = ""
            if (initialCategory == "update" && initialUpdate != null) {
                remote = initialUpdate
                checked = true
                error = null
            }
            onInitialCategoryConsumed()
        }
    }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    val osRuntime = remember {
        val os = System.getProperty("os.name").orEmpty()
        val jv = System.getProperty("java.version").orEmpty()
        listOf(os, if (jv.isNotBlank()) "Java $jv" else "").filter { it.isNotBlank() }.joinToString(" · ")
    }

    val q = query.trim().lowercase()
    fun matchCard(catKey: String, keywords: String): Boolean {
        val catOk = category == "all" || category == catKey
        val qOk = q.isEmpty() || keywords.lowercase().contains(q)
        return catOk && qOk
    }

    val showProfileCard = matchCard("profile", "个人资料 头像 昵称 名称 修改头像 修改名字 简介 性别 修改密码 ${profile?.displayName.orEmpty()} ${session.username}")
    val showUpdateCard = matchCard("update", "版本与软件更新 检查更新 当前版本 更新通道 下载并安装 手动下载 静默覆盖安装 ${AppInfo.versionName} ${AppInfo.channel}")
    val showStorageCard = matchCard("storage", "本地缓存与存储 显示 封面 图片 列表封面图 正文图片缓存 配置目录 清空图片缓存 内存态 打开配置目录 ${ConfigStore.dirPath()}")
    val showConnCard = matchCard("account", "连接与运行环境 服务器 账号 网页版 令牌 ${session.server} ${session.username} $osRuntime")
    val showSecurityCard = matchCard("security", "账号退出与重置 退出登录 清除本地配置 安全退出 注销账号 删除账号 导出个人数据 备份 隐私")
    val showDevicesCard = matchCard("security", "登录设备 设备管理 会话 下线 当前设备")
    val showApiKeysCard = matchCard("account", "API 密钥 密钥 开放接口 调用 脚本")
    val showMyAiModelsCard = matchCard("account", "我的 AI 模型 自定义模型 DeepSeek OpenAI 百炼 智谱 大模型 API Key")

    // 卡片首次可见时懒加载数据（避免进设置页就打两个接口；失败可在卡片内点刷新重试）
    LaunchedEffect(showDevicesCard, session.server, session.token) {
        if (showDevicesCard && !devicesLoaded) loadDevices()
    }
    LaunchedEffect(showApiKeysCard, session.server, session.token) {
        if (showApiKeysCard && !keysLoaded) loadApiKeys()
    }

    // 个人资料与头像编辑卡片
    val profileCard: @Composable () -> Unit = {
        val pendingAvatar = profile?.avatarPending
        val remoteAvatarBmp = rememberDmPublicBitmap(avatarDraft, session.server)
        val previewBmp = localAvatarBmp ?: remoteAvatarBmp
        val avatarChanged = avatarDraft != avatarAtLoad
        KbSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                SettingsCardHeader(
                    glyph = "资",
                    gradient = KbTileViolet,
                    title = "个人资料与头像",
                    subtitle = "修改昵称、头像、简介与性别，保存后自动同步全端",
                    tagText = if (!pendingAvatar.isNullOrBlank()) "头像审核中" else if (avatarChanged) "待保存" else "已同步",
                    tagTone = if (!pendingAvatar.isNullOrBlank() || avatarChanged) KbTone.Warning else KbTone.Success,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(14.dp))

                // 头像预览与操作行
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(KbIconGradient(KbTileBlue.first, KbTileBlue.second))
                            .border(1.dp, KbBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (previewBmp != null) {
                            Image(
                                bitmap = previewBmp,
                                contentDescription = "头像预览",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                displayNameDraft.ifBlank { session.username }.take(1).uppercase(),
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            KbGhostAction(
                                if (avatarUploading) "上传中…" else "更换头像",
                                enabled = !avatarUploading && !profileSaving,
                            ) { pickAvatarImage() }
                            if (avatarDraft.isNotBlank() || localAvatarBmp != null) {
                                KbGhostAction("恢复默认", enabled = !avatarUploading && !profileSaving) {
                                    avatarDraft = ""
                                    localAvatarBmp = null
                                    profileMsg = "已设为默认首字头像，点击「保存资料」立即生效"
                                    profileMsgOk = true
                                }
                            }
                        }
                        Text(
                            "支持 PNG / JPG / WebP / GIF（≤ 8MB），上传新头像需管理员审核通过后对外展示",
                            fontSize = 11.sp,
                            color = KbTextSub,
                        )
                    }
                }

                if (!pendingAvatar.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFFFBEB))
                            .border(1.dp, Color(0xFFFDE68A), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "新头像正在审核中，通过前对外仍显示当前头像，审核结果会通过站内通知告知，无需重复上传。",
                            fontSize = 11.5.sp,
                            color = Color(0xFFB45309),
                            lineHeight = 17.sp,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("显示昵称", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                        Spacer(Modifier.height(5.dp))
                        OutlinedTextField(
                            value = displayNameDraft,
                            onValueChange = { if (it.length <= 32) displayNameDraft = it },
                            singleLine = true,
                            placeholder = { Text("输入显示名称", fontSize = 12.sp, color = KbTextSub) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(9.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = KbPrimary,
                                unfocusedBorderColor = KbBorder,
                            ),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text("性别", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("" to "不填", "男" to "男", "女" to "女", "保密" to "保密").forEach { (value, label) ->
                                SortChip(label, sel = genderDraft == value) { genderDraft = value }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("个人简介", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                    Text("${bioDraft.length}/200", fontSize = 11.sp, color = KbTextSub)
                }
                Spacer(Modifier.height(5.dp))
                OutlinedTextField(
                    value = bioDraft,
                    onValueChange = { if (it.length <= 200) bioDraft = it },
                    minLines = 2,
                    maxLines = 3,
                    placeholder = { Text("一句话介绍自己…", fontSize = 12.sp, color = KbTextSub) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(9.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = KbPrimary,
                        unfocusedBorderColor = KbBorder,
                    ),
                )

                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KbPrimaryAction(
                        if (profileSaving) "保存中…" else "保存资料",
                        enabled = !profileSaving && !avatarUploading && !profileLoading,
                    ) { saveProfile() }
                    KbGhostAction("修改密码") {
                        oldPwd = ""
                        newPwd = ""
                        confirmPwd = ""
                        pwdMsg = ""
                        pwdDialogOpen = true
                    }
                    if (profileMsg.isNotBlank()) {
                        Text(
                            profileMsg,
                            fontSize = 11.5.sp,
                            color = if (profileMsgOk) Color(0xFF059669) else Color(0xFFDC2626),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                DesktopEmailBindBlock(
                    session = session,
                    api = api,
                    onFeedback = { m, ok ->
                        profileMsg = m
                        profileMsgOk = ok
                    },
                )
            }
        }
    }

    // 版本更新卡片内容
    val updateCard: @Composable () -> Unit = {
        val r = remote
        val hasNew = checked && r != null && r.versionCode > AppInfo.versionCode
        val tagPair: Pair<String, KbTone> = when {
            error != null -> "检查异常" to KbTone.Danger
            hasNew -> "有新版本 ${r.versionName}" to KbTone.Warning
            checked -> "已是最新" to KbTone.Success
            else -> "通道 ${AppInfo.channel}" to KbTone.Neutral
        }
        KbSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                SettingsCardHeader(
                    glyph = "更",
                    gradient = KbTileBlue,
                    title = "版本与软件更新",
                    subtitle = "检测新版本并校验 SHA-256 静默覆盖升级",
                    tagText = tagPair.first,
                    tagTone = tagPair.second,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                KbSettingRow("当前版本", "v${AppInfo.versionName}（Build ${AppInfo.versionCode}）")
                KbSettingRow("更新通道", AppInfo.channel)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KbPrimaryAction(if (checking) "检查中…" else "检查更新", enabled = !checking && !downloading) {
                        checking = true
                        error = null
                        scope.launch {
                            try {
                                remote = api.appVersion(AppInfo.channel)
                                checked = true
                            } catch (e: Exception) {
                                remote = null
                                checked = false
                                if (!e.canceled()) error = e.message ?: "检查失败"
                            } finally {
                                checking = false
                            }
                        }
                    }
                    val errText = error
                    if (errText != null) {
                        Text(errText, fontSize = 11.5.sp, color = Color(0xFFDC2626), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else if (checked && r != null && r.versionCode <= AppInfo.versionCode) {
                        Text("当前已是最新版本", fontSize = 12.sp, color = Color(0xFF059669))
                    }
                }

                if (hasNew) {
                    Spacer(Modifier.height(12.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFFFFFBEB))
                            .border(1.dp, Color(0xFFFDE68A), RoundedCornerShape(9.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            "发现新版本 ${r.versionName}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFB45309),
                        )
                        if (r.notes.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(r.notes, fontSize = 11.5.sp, color = KbTextMain, lineHeight = 18.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        if (r.url.isNotBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                KbPrimaryAction(if (downloading) "下载中…" else "下载并安装", enabled = !downloading) {
                                    downloading = true
                                    dlProgress = 0f
                                    dlText = ""
                                    updateMsg = ""
                                    scope.launch {
                                        try {
                                            val name = "kb-desktop-" + KbUpdater.sanitizeFileName(r.versionName) + "-setup.exe"
                                            val fullUrl = if (r.url.startsWith("http")) r.url else session.server.trimEnd('/') + "/" + r.url.trimStart('/')
                                            val file = KbUpdater.download(fullUrl, name) { got, total ->
                                                if (total > 0) dlProgress = (got.toFloat() / total).coerceIn(0f, 1f)
                                                dlText = fmtMb(got) + if (total > 0) " / " + fmtMb(total) else ""
                                            }
                                            val sum = r.checksum.trim()
                                            if (sum.length < 32) {
                                                runCatching { java.nio.file.Files.delete(file) }
                                                updateMsg = "服务端未提供安装包校验值，已停止自动安装；请用「手动下载」并核对官网提供的 SHA-256"
                                                return@launch
                                            }
                                            val actual = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                KbUpdater.sha256(file)
                                            }
                                            if (!actual.equals(sum, ignoreCase = true)) {
                                                runCatching { java.nio.file.Files.delete(file) }
                                                updateMsg = "安装包校验失败（SHA-256 不一致），已删除，请重试或手动下载"
                                                return@launch
                                            }
                                            updateMsg = "下载完成，正在启动安装程序…应用会自动关闭并在安装后重启"
                                            if (!KbUpdater.launchApplyScript(file)) {
                                                val why = KbUpdater.lastLaunchError?.takeIf { it.isNotBlank() }
                                                updateMsg = "无法启动安装程序" + (if (why != null) "（$why）" else "") +
                                                    "，请手动运行：" + file.toAbsolutePath()
                                            } else {
                                                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                                                    kotlinx.coroutines.delay(1200)
                                                    kotlin.system.exitProcess(0)
                                                }
                                            }
                                        } catch (ce: kotlinx.coroutines.CancellationException) {
                                            throw ce
                                        } catch (e: Exception) {
                                            if (!e.canceled()) updateMsg = "更新失败：" + (e.message ?: "未知错误")
                                        } finally {
                                            downloading = false
                                        }
                                    }
                                }
                                KbGhostAction("手动下载", enabled = !downloading) {
                                    openInBrowser(session.server, r.url)
                                }
                            }
                            if (downloading) {
                                Spacer(Modifier.height(8.dp))
                                androidx.compose.material3.LinearProgressIndicator(
                                    progress = { dlProgress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (dlText.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(dlText, fontSize = 11.sp, color = KbTextSub)
                                }
                            }
                            if (updateMsg.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    updateMsg,
                                    fontSize = 11.5.sp,
                                    color = if (updateMsg.startsWith("更新失败") || updateMsg.contains("校验失败")) Color(0xFFDC2626)
                                    else Color(0xFF059669),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "静默覆盖安装后将自动重启，安装目录、设置与本地数据均保持不变。",
                                fontSize = 10.5.sp,
                                color = KbTextSub,
                            )
                        } else {
                            Text("安装包尚未上传，请联系管理员", fontSize = 12.sp, color = KbTextSub)
                        }
                    }
                }
            }
        }
    }

    // 本地缓存与存储目录卡片
    val storageCard: @Composable () -> Unit = {
        val dirPath = ConfigStore.dirPath().ifBlank { "（尚未创建）" }
        KbSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                SettingsCardHeader(
                    glyph = "存",
                    gradient = KbTileGreen,
                    title = "本地缓存与存储",
                    subtitle = "管理内存图片缓存与本机配置文件目录",
                    tagText = "$imgCacheCount 张缓存",
                    tagTone = KbTone.Neutral,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                KbSettingRow("正文图片缓存", "$imgCacheCount 张（内存态，重启自动清空）")
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(KbBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("文章列表显示封面图", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                        Spacer(Modifier.height(2.dp))
                        Text("关闭后文章页切换为紧凑纯文字卡片，更省流量与空间", fontSize = 11.sp, color = KbTextSub)
                    }
                    Switch(
                        checked = DesktopPrefs.showArticleCovers,
                        onCheckedChange = { DesktopPrefs.setShowArticleCovers(it) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("本地配置目录", fontSize = 12.sp, color = KbTextSub)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(KbBg)
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(dirPath, fontSize = 11.5.sp, color = KbTextMain, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KbGhostAction("清空图片缓存") {
                        val n = clearDocImageCache()
                        imgCacheCount = docImageCacheSize()
                        localMsg = "已释放 $n 张图片内存缓存"; localMsgOk = true
                    }
                    KbGhostAction("打开配置目录") {
                        val dir = ConfigStore.dirPath()
                        if (dir.isNotBlank()) {
                            runCatching { java.awt.Desktop.getDesktop().open(java.io.File(dir)) }
                                .onFailure { localMsg = "打开目录失败：${it.message}"; localMsgOk = false }
                        } else { localMsg = "配置目录尚未创建"; localMsgOk = false }
                    }
                }
                if (localMsg.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(localMsg, fontSize = 11.5.sp,
                        color = if (localMsgOk) Color(0xFF059669) else Color(0xFFDC2626))
                }
            }
        }
    }

    // 连接与运行环境卡片
    val connCard: @Composable () -> Unit = {
        KbSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                SettingsCardHeader(
                    glyph = "连",
                    gradient = KbTileViolet,
                    title = "连接与运行环境",
                    subtitle = "当前服务端节点、运行平台与会话安全策略",
                    // 登录页允许 http / https：明文会话不能挂绿色「已加密连接」
                    tagText = if (session.server.startsWith("https://", ignoreCase = true)) "已加密连接" else "明文连接",
                    tagTone = if (session.server.startsWith("https://", ignoreCase = true)) KbTone.Success else KbTone.Warning,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                KbSettingRow("服务器地址", session.server)
                KbSettingRow("当前账号", session.username)
                if (osRuntime.isNotBlank()) {
                    KbSettingRow("运行环境", osRuntime)
                }
                KbSettingRow("令牌存储", "仅驻留内存，关闭即销毁")
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KbGhostAction("复制服务器地址") {
                        runCatching {
                            val sel = java.awt.datatransfer.StringSelection(session.server)
                            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
                            connMsg = "已复制服务器地址"; connMsgOk = true
                        }.onFailure { connMsg = "复制失败"; connMsgOk = false }
                    }
                    KbGhostAction("浏览器打开网页端") {
                        openInBrowser(session.server, "/")
                    }
                }
                if (connMsg.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(connMsg, fontSize = 11.5.sp,
                        color = if (connMsgOk) Color(0xFF059669) else Color(0xFFDC2626))
                }
            }
        }
    }

    // 安全退出与重置卡片
    var exportingData by remember { mutableStateOf(false) }
    var exportDataMsg by remember { mutableStateOf("") }
    var exportDataOk by remember { mutableStateOf(true) }
    var exportDataFile by remember { mutableStateOf<java.io.File?>(null) }
    val studyExportClient = remember(session) { StudySelfClient(session.server) }

    val securityCard: @Composable () -> Unit = {
        KbSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                SettingsCardHeader(
                    glyph = "安",
                    gradient = KbTileAmber,
                    title = "账号退出、数据导出与注销",
                    subtitle = "导出我的个人数据备份、切换账号或清理本机配置",
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                Text(
                    "• 导出个人数据：将你的资料、文章、收藏、批注与积分记录打包为 JSON 保存到本地（每小时最多 3 次）。\n" +
                        "• 退出当前账号：立即销毁内存中的登录令牌并返回登录页，保留上次填写的服务器地址。\n" +
                        "• 清除本地配置并退出：额外删除本机配置文件，不会影响服务器上的任何文档与数据。\n" +
                        "• 注销账号：永久删除账号与关联的个人数据（需输入登录密码确认，不可恢复）；企业组织架构成员、部门负责人或团队空间所有者请联系管理员处理。",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(14.dp))
                // N179：卡片列宽有限，Row 不换行会把「注销账号」等按钮裁出界外不可达 → FlowRow 自动换行
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KbGhostAction(if (exportingData) "导出中…" else "导出个人数据（JSON）", enabled = !exportingData) {
                        val today = java.time.LocalDate.now().toString()
                        val defaultName = "kb-export-$today.json"
                        val fd = java.awt.FileDialog(null as java.awt.Frame?, "保存个人数据导出", java.awt.FileDialog.SAVE)
                        fd.file = defaultName
                        fd.isVisible = true
                        val dir = fd.directory
                        val name = fd.file
                        if (!dir.isNullOrBlank() && !name.isNullOrBlank()) {
                            val dest = java.io.File(dir, if (name.endsWith(".json", true)) name else "$name.json")
                            exportingData = true
                            exportDataMsg = ""
                            scope.launch {
                                try {
                                    studyExportClient.exportPersonalData(session.token, dest)
                                    exportDataFile = dest
                                    exportDataOk = true
                                    exportDataMsg = "已导出至：${dest.absolutePath}"
                                } catch (ce: kotlinx.coroutines.CancellationException) {
                                    throw ce
                                } catch (e: Exception) {
                                    if (!e.canceled()) {
                                        exportDataOk = false
                                        exportDataMsg = e.message ?: "导出失败"
                                    }
                                } finally {
                                    exportingData = false
                                }
                            }
                        }
                    }
                    KbGhostAction("退出当前账号") { confirmLogout = true }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                            .background(Color(0xFFFEF2F2))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { confirmReset = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("清除本地配置并退出", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color(0xFFDC2626))
                    }
                    // 注销账号（N179）：与 Web/App 同口径，密码二次确认后调 DELETE /api/auth/me
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                            .background(Color(0xFFFEF2F2))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { deletePwd = ""; deleteMsg = ""; confirmDeleteAccount = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("注销账号", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color(0xFFDC2626))
                    }
                }
                if (exportDataMsg.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            exportDataMsg,
                            fontSize = 11.5.sp,
                            color = if (exportDataOk) Color(0xFF059669) else Color(0xFFDC2626),
                            modifier = Modifier.weight(1f),
                        )
                        exportDataFile?.parentFile?.takeIf { exportDataOk && it.exists() }?.let { parent ->
                            TextButton(
                                onClick = { runCatching { java.awt.Desktop.getDesktop().open(parent) } },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text("打开所在文件夹", fontSize = 11.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // 登录设备卡片（N181）
    val devicesCard: @Composable () -> Unit = {
        KbSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                SettingsCardHeader(
                    glyph = "设",
                    gradient = KbTileBlue,
                    title = "登录设备",
                    subtitle = "查看当前账号在哪些设备登录，可下线可疑或不再使用的设备",
                    tagText = if (devicesLoaded) "${devices.size} 台" else if (devicesLoading) "加载中" else "未加载",
                    tagTone = KbTone.Neutral,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                if (devices.isEmpty()) {
                    Text(
                        when {
                            devicesLoading -> "正在加载登录设备…"
                            devicesLoaded -> "暂无登录设备记录（旧版本登录的会话在下次登录后才会出现在这里）。"
                            else -> "尚未加载"
                        },
                        fontSize = 11.5.sp, color = KbTextSub,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        devices.forEach { d ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(KbBg)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(d.device.ifBlank { "未知设备" }, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                                        if (d.current) KbTag("当前设备", KbTone.Success)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        listOfNotNull(
                                            d.ip.takeIf { it.isNotBlank() }?.let { "IP $it" },
                                            d.createdAt.takeIf { it.isNotBlank() }?.let { "登录 ${fmtShortTime(it)}" },
                                            d.lastActiveAt.takeIf { it.isNotBlank() }?.let { "最近活跃 ${fmtShortTime(it)}" },
                                        ).joinToString(" · "),
                                        fontSize = 11.sp, color = KbTextSub,
                                    )
                                }
                                if (!d.current) {
                                    KbGhostAction("下线") {
                                        scope.launch {
                                            try {
                                                api.revokeLoginSession(session.token, d.id)
                                                devicesMsg = "已下线「${d.device.ifBlank { "未知设备" }}」"
                                                devicesMsgOk = true
                                                devices = api.loginSessions(session.token)
                                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                                throw ce
                                            } catch (e: Exception) {
                                                if (!e.canceled()) { devicesMsg = e.message ?: "下线失败"; devicesMsgOk = false }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    KbGhostAction(if (devicesLoading) "刷新中…" else "刷新", enabled = !devicesLoading) { loadDevices() }
                    KbGhostAction("下线其他设备", enabled = !devicesLoading && devices.any { !it.current }) {
                        scope.launch {
                            try {
                                val n = api.revokeOtherSessions(session.token)
                                devicesMsg = "已下线 $n 台其他设备"
                                devicesMsgOk = true
                                devices = api.loginSessions(session.token)
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                if (!e.canceled()) { devicesMsg = e.message ?: "下线失败"; devicesMsgOk = false }
                            }
                        }
                    }
                }
                if (devicesMsg.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(devicesMsg, fontSize = 11.5.sp, color = if (devicesMsgOk) Color(0xFF059669) else Color(0xFFDC2626))
                }
            }
        }
    }

    // API 密钥卡片（N179）
    val apiKeysCard: @Composable () -> Unit = {
        KbSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                SettingsCardHeader(
                    glyph = "钥",
                    gradient = KbTileViolet,
                    title = "API 密钥",
                    subtitle = "给脚本或外部系统调用；密钥只显示一次，丢了只能重建",
                    tagText = if (keysLoaded) "${apiKeys.count { !it.revoked }} 把有效" else if (keysLoading) "加载中" else "未加载",
                    tagTone = KbTone.Neutral,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                if (apiKeys.isEmpty()) {
                    Text(
                        when {
                            keysLoading -> "正在加载密钥…"
                            keysLoaded -> "还没有密钥。需要脚本定时拉数据时再建，平时不用开。"
                            else -> "尚未加载"
                        },
                        fontSize = 11.5.sp, color = KbTextSub,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        apiKeys.forEach { k ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(KbBg)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(k.name.ifBlank { "未命名密钥" }, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                                        if (k.revoked) KbTag("已吊销", KbTone.Neutral)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "${k.prefix}… · " +
                                            (if (k.scopes.isBlank()) "作用域：与账号同权" else "作用域：${k.scopes}") +
                                            (if (k.expiresAt.isNotBlank()) " · 到期 ${fmtShortTime(k.expiresAt)}" else " · 永久有效"),
                                        fontSize = 11.sp, color = KbTextSub,
                                    )
                                }
                                if (!k.revoked) {
                                    KbGhostAction("吊销") {
                                        scope.launch {
                                            try {
                                                api.revokeMyApiKey(session.token, k.id)
                                                keysMsg = "已吊销「${k.name.ifBlank { "未命名密钥" }}」"
                                                keysMsgOk = true
                                                apiKeys = api.myApiKeys(session.token)
                                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                                throw ce
                                            } catch (e: Exception) {
                                                if (!e.canceled()) { keysMsg = e.message ?: "吊销失败"; keysMsgOk = false }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    KbPrimaryAction("新建密钥") {
                        keyNameDraft = ""; keyDaysDraft = "90"; keyScopesDraft = ""; keyIpsDraft = ""
                        keyErr = ""; newKeyPlain = ""; keyDialogOpen = true
                    }
                    KbGhostAction(if (keysLoading) "刷新中…" else "刷新", enabled = !keysLoading) { loadApiKeys() }
                }
                if (keysMsg.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(keysMsg, fontSize = 11.5.sp, color = if (keysMsgOk) Color(0xFF059669) else Color(0xFFDC2626))
                }
            }
        }
    }

    val myAiModelsCard: @Composable () -> Unit = {
        DesktopMyAiModelsCard(session)
    }

    val visibleCards = buildList<@Composable () -> Unit> {
        if (showMyAiModelsCard) add(myAiModelsCard)
        if (showDevicesCard) add(devicesCard)
        if (showApiKeysCard) add(apiKeysCard)
        if (showUpdateCard) add(updateCard)
        if (showStorageCard) add(storageCard)
        if (showConnCard) add(connCard)
        if (showSecurityCard) add(securityCard)
    }

    val settingsScroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(KbBg), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 1000.dp)
                .fillMaxSize()
                .verticalScroll(settingsScroll)
                .padding(horizontal = 28.dp, vertical = 22.dp)
        ) {
            val twoCols = maxWidth >= 680.dp
            Column(Modifier.fillMaxWidth()) {
                // ── 顶部页头 + 即时搜索框 ──
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("设置与偏好", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                        Spacer(Modifier.height(2.dp))
                        Text("管理个人资料与头像、账号安全、本机缓存及桌面客户端更新", fontSize = 12.sp, color = KbTextSub)
                    }
                    SearchBox(
                        value = query,
                        onValue = { query = it },
                        placeholder = "搜索设置项…",
                        modifier = Modifier.width(220.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))

                // ── 顶部账号横幅概览卡 ──
                val shownName = profile?.displayName?.takeIf { it.isNotBlank() } ?: session.username
                val shownAvatar = profile?.avatar.orEmpty()
                KbSurface(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatar(shownName, avatarUrl = shownAvatar, server = session.server)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(shownName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                Text("@${session.username}", fontSize = 11.5.sp, color = KbTextSub)
                                KbTag("在线", KbTone.Success)
                                if (!profile?.avatarPending.isNullOrBlank()) {
                                    KbTag("头像审核中", KbTone.Warning)
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "${session.server}  ·  桌面端 v${AppInfo.versionName}",
                                fontSize = 11.5.sp,
                                color = KbTextSub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        KbGhostAction("修改密码") {
                            oldPwd = ""
                            newPwd = ""
                            confirmPwd = ""
                            pwdMsg = ""
                            pwdDialogOpen = true
                        }
                        Spacer(Modifier.width(8.dp))
                        KbGhostAction("网页端") { openInBrowser(session.server, "/") }
                        Spacer(Modifier.width(8.dp))
                        KbGhostAction("退出登录") { confirmLogout = true }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // ── 分类筛选胶囊栏 ──
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SortChip("全部设置", sel = category == "all") { category = "all" }
                    SortChip("个人资料", sel = category == "profile") { category = "profile" }
                    SortChip("版本与更新", sel = category == "update") { category = "update" }
                    SortChip("存储与缓存", sel = category == "storage") { category = "storage" }
                    SortChip("账号与连接", sel = category == "account") { category = "account" }
                    SortChip("退出与重置", sel = category == "security") { category = "security" }
                }

                Spacer(Modifier.height(14.dp))

                // 个人资料与头像全宽卡片（优先展示，改名换头像不用再切网页端）
                if (showProfileCard) {
                    profileCard()
                    if (visibleCards.isNotEmpty()) Spacer(Modifier.height(14.dp))
                }

                // ── 双列自适应 Bento 卡片区 ──
                if (!showProfileCard && visibleCards.isEmpty()) {
                    KbSurface(Modifier.fillMaxWidth()) {
                        KbEmptyState(
                            glyph = "查",
                            title = "没有匹配的设置项",
                            desc = "换个关键词或切回「全部设置」查看",
                            actionText = "重置筛选",
                            onAction = { query = ""; category = "all" },
                        )
                    }
                } else if (twoCols && visibleCards.size > 1) {
                    val leftCards = visibleCards.filterIndexed { idx, _ -> idx % 2 == 0 }
                    val rightCards = visibleCards.filterIndexed { idx, _ -> idx % 2 == 1 }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            leftCards.forEach { it() }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            rightCards.forEach { it() }
                        }
                    }
                } else if (visibleCards.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        visibleCards.forEach { it() }
                    }
                }
            }
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(settingsScroll),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(end = 3.dp, top = 6.dp, bottom = 6.dp),
            style = defaultScrollbarStyle().copy(
                thickness = 6.dp,
                unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.30f),
                hoverColor = Color(0xFF475569).copy(alpha = 0.60f),
            ),
        )
    }

    if (pwdDialogOpen) {
        var showOld by remember { mutableStateOf(false) }
        var showNew by remember { mutableStateOf(false) }
        var showConfirm by remember { mutableStateOf(false) }
        val hasLen = newPwd.length >= 8
        val kinds = listOf(
            newPwd.any { it.isLetter() },
            newPwd.any { it.isDigit() },
            newPwd.any { !it.isLetterOrDigit() },
        ).count { it }
        val hasKinds = kinds >= 2
        val strengthLevel = when {
            newPwd.isEmpty() -> 0
            newPwd.length >= 10 && kinds >= 3 -> 3
            hasLen && hasKinds -> 2
            else -> 1
        }
        val strengthColor = when (strengthLevel) {
            3 -> Color(0xFF059669)
            2 -> KbPrimary
            1 -> Color(0xFFD97706)
            else -> Color(0xFFE2E8F0)
        }
        val strengthLabel = when (strengthLevel) {
            3 -> "强"
            2 -> "中"
            1 -> "偏弱"
            else -> ""
        }
        val confirmMismatch = confirmPwd.isNotEmpty() && confirmPwd != newPwd
        val confirmOk = confirmPwd.isNotEmpty() && confirmPwd == newPwd && newPwd.isNotEmpty()

        KbDialog(
            onDismissRequest = { if (!pwdBusy) pwdDialogOpen = false },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("修改登录密码", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    Text("改密后全部登录设备将退出，需使用新密码重新登录", fontSize = 11.5.sp, fontWeight = FontWeight.Normal, color = KbTextSub)
                }
            },
            text = {
                Column(Modifier.widthIn(min = 376.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DesktopPasswordField(
                        label = "当前密码",
                        value = oldPwd,
                        onValueChange = { oldPwd = it; if (pwdMsg.isNotBlank()) pwdMsg = "" },
                        placeholder = "请输入当前使用的登录密码",
                        visible = showOld,
                        onToggleVisible = { showOld = !showOld },
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DesktopPasswordField(
                            label = "新密码",
                            value = newPwd,
                            onValueChange = { newPwd = it; if (pwdMsg.isNotBlank()) pwdMsg = "" },
                            placeholder = "至少 8 位，含字母/数字/符号中两类",
                            visible = showNew,
                            onToggleVisible = { showNew = !showNew },
                        )
                        // 强度条 + 实时规则提示（对齐后端 PasswordPolicy：≥8 位且含两类字符）
                        if (newPwd.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (i in 1..3) {
                                    Box(
                                        Modifier.weight(1f).height(4.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (i <= strengthLevel) strengthColor else Color(0xFFE2E8F0)),
                                    )
                                }
                                Text(
                                    strengthLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = strengthColor,
                                    modifier = Modifier.width(26.dp),
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                (if (hasLen) "✓ " else "· ") + "至少 8 位",
                                fontSize = 11.sp,
                                color = if (hasLen) Color(0xFF059669) else KbTextSub,
                            )
                            Text(
                                (if (hasKinds) "✓ " else "· ") + "含字母/数字/符号中两类",
                                fontSize = 11.sp,
                                color = if (hasKinds) Color(0xFF059669) else KbTextSub,
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DesktopPasswordField(
                            label = "确认新密码",
                            value = confirmPwd,
                            onValueChange = { confirmPwd = it; if (pwdMsg.isNotBlank()) pwdMsg = "" },
                            placeholder = "请再次输入新密码",
                            visible = showConfirm,
                            onToggleVisible = { showConfirm = !showConfirm },
                            isError = confirmMismatch,
                        )
                        if (confirmMismatch) {
                            Text("两次输入的新密码不一致", fontSize = 11.sp, color = Color(0xFFDC2626))
                        } else if (confirmOk) {
                            Text("✓ 两次输入一致", fontSize = 11.sp, color = Color(0xFF059669))
                        }
                    }
                    if (pwdMsg.isNotBlank()) {
                        Box(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFFEF2F2))
                                .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(pwdMsg, fontSize = 11.5.sp, color = Color(0xFFDC2626))
                        }
                    }
                }
            },
            confirmButton = {
                KbPrimaryAction(if (pwdBusy) "提交中…" else "确认修改", enabled = !pwdBusy) {
                    when {
                        oldPwd.isBlank() -> { pwdMsg = "请输入当前密码"; return@KbPrimaryAction }
                        newPwd.length < 8 -> { pwdMsg = "新密码长度至少 8 位"; return@KbPrimaryAction }
                        kinds < 2 -> { pwdMsg = "新密码需包含字母、数字、符号中的至少两类"; return@KbPrimaryAction }
                        newPwd != confirmPwd -> { pwdMsg = "两次输入的新密码不一致"; return@KbPrimaryAction }
                    }
                    pwdBusy = true
                    pwdMsg = ""
                    scope.launch {
                        try {
                            api.changePassword(session.token, oldPwd, newPwd)
                            // 后端改密后 tokenVersion 递增，当前令牌同步失效：直接回登录页重新登录
                            pwdDialogOpen = false
                            oldPwd = ""; newPwd = ""; confirmPwd = ""
                            onLogout()
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            if (!e.canceled()) pwdMsg = e.message ?: "修改密码失败"
                        } finally {
                            pwdBusy = false
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!pwdBusy) pwdDialogOpen = false }) { Text("取消", fontSize = 12.sp, color = KbTextSub) }
            },
        )
    }

    if (confirmLogout) {
        KbDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出当前账号", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = { Text("退出后当前会话令牌将立即失效并返回登录页，确定退出吗？", fontSize = 13.sp, color = KbTextSub, lineHeight = 20.sp) },
            confirmButton = {
                KbPrimaryAction("确认退出") {
                    confirmLogout = false
                    onLogout()
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消", fontSize = 12.sp) }
            },
        )
    }

    if (confirmReset) {
        KbDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("清除本地配置并退出", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = {
                Text(
                    "将删除本机保存的服务器地址与客户端偏好文件，并立即退出登录（服务器上的文档与账号数据不受影响）。确定继续？",
                    fontSize = 13.sp, color = KbTextSub, lineHeight = 20.sp,
                )
            },
            confirmButton = {
                KbPrimaryAction("清除并退出") {
                    confirmReset = false
                    val ok = ConfigStore.clear()
                    localMsg = if (ok) "本地配置已清除" else "清除失败（文件被占用？）"
                    localMsgOk = ok
                    // 失败时人已经退出登录、设置页随之销毁，错误根本没人看得到 → 失败就留在当前页提示
                    if (ok) onLogout()
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消", fontSize = 12.sp) }
            },
        )
    }

    // 新建 API 密钥对话框（N179）：创建成功后原地展示明文一次
    if (keyDialogOpen) {
        KbDialog(
            onDismissRequest = { if (!keyBusy) { keyDialogOpen = false; newKeyPlain = "" } },
            title = {
                Text(
                    if (newKeyPlain.isBlank()) "新建 API 密钥" else "密钥已创建",
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain,
                )
            },
            text = {
                Column(Modifier.widthIn(min = 340.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (newKeyPlain.isBlank()) {
                        OutlinedTextField(
                            value = keyNameDraft,
                            onValueChange = { keyNameDraft = it },
                            singleLine = true,
                            label = { Text("名称（用于区分用途）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = keyDaysDraft,
                            onValueChange = { keyDaysDraft = it.filter { ch -> ch.isDigit() }.take(4) },
                            singleLine = true,
                            label = { Text("有效期（天，留空 = 永久）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = keyScopesDraft,
                            onValueChange = { keyScopesDraft = it },
                            singleLine = true,
                            label = { Text("作用域（权限码逗号分隔，留空 = 与账号同权）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = keyIpsDraft,
                            onValueChange = { keyIpsDraft = it },
                            singleLine = true,
                            label = { Text("来源 IP 白名单（逗号分隔，留空 = 不限）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "调用时带请求头 X-API-Key: <密钥>；密钥只显示一次，丢了只能重建。",
                            fontSize = 11.sp, color = KbTextSub,
                        )
                    } else {
                        Text("这串密钥只显示这一次，关掉就找不回来了：", fontSize = 12.sp, color = Color(0xFFB45309))
                        Text(
                            newKeyPlain,
                            fontSize = 12.sp, color = KbTextMain,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        )
                        KbGhostAction("复制密钥") {
                            runCatching {
                                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(
                                    java.awt.datatransfer.StringSelection(newKeyPlain), null,
                                )
                                keysMsg = "已复制密钥"; keysMsgOk = true
                            }.onFailure { keysMsg = "复制失败"; keysMsgOk = false }
                        }
                    }
                    if (keyErr.isNotBlank()) Text(keyErr, fontSize = 11.5.sp, color = Color(0xFFDC2626))
                }
            },
            confirmButton = {
                if (newKeyPlain.isBlank()) {
                    KbPrimaryAction(if (keyBusy) "创建中…" else "创建", enabled = !keyBusy) {
                        val nm = keyNameDraft.trim()
                        if (nm.isEmpty()) { keyErr = "给密钥起个名字，方便日后分辨用途"; return@KbPrimaryAction }
                        keyBusy = true; keyErr = ""
                        scope.launch {
                            try {
                                val scopes = keyScopesDraft.split(',', '，', ' ', ';')
                                    .map { it.trim().uppercase() }.filter { it.isNotEmpty() }
                                val ips = keyIpsDraft.split(',', '，', ' ', ';')
                                    .map { it.trim() }.filter { it.isNotEmpty() }
                                val days = keyDaysDraft.trim().toIntOrNull()
                                newKeyPlain = api.createMyApiKey(session.token, nm, scopes, ips, days)
                                apiKeys = api.myApiKeys(session.token)
                                keysLoaded = true
                                keysMsg = "已创建「$nm」"; keysMsgOk = true
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                if (!e.canceled()) keyErr = e.message ?: "创建失败"
                            } finally { keyBusy = false }
                        }
                    }
                } else {
                    KbPrimaryAction("完成") { keyDialogOpen = false; newKeyPlain = "" }
                }
            },
            dismissButton = {
                if (newKeyPlain.isBlank()) {
                    TextButton(onClick = { if (!keyBusy) keyDialogOpen = false }) { Text("取消", fontSize = 12.sp) }
                }
            },
        )
    }

    // 注销账号确认对话框（N179）：密码二次确认后调 DELETE /api/auth/me，成功即回登录页
    if (confirmDeleteAccount) {
        var showDeletePwd by remember { mutableStateOf(false) }
        KbDialog(
            onDismissRequest = { if (!deleteBusy) confirmDeleteAccount = false },
            title = { Text("注销账号", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFDC2626)) },
            text = {
                Column(Modifier.widthIn(min = 340.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "注销后你的账号与关联的个人数据将被永久删除，且无法恢复。请输入登录密码确认。\n企业组织架构成员、部门负责人或团队空间所有者不能自助注销，请联系管理员处理。",
                        fontSize = 12.5.sp, color = KbTextSub, lineHeight = 19.sp,
                    )
                    DesktopPasswordField(
                        label = "登录密码",
                        value = deletePwd,
                        onValueChange = { deletePwd = it; if (deleteMsg.isNotBlank()) deleteMsg = "" },
                        placeholder = "请输入当前登录密码以确认注销",
                        visible = showDeletePwd,
                        onToggleVisible = { showDeletePwd = !showDeletePwd },
                    )
                    if (deleteMsg.isNotBlank()) {
                        Box(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFFEF2F2))
                                .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(deleteMsg, fontSize = 11.5.sp, color = Color(0xFFDC2626))
                        }
                    }
                }
            },
            confirmButton = {
                KbPrimaryAction(if (deleteBusy) "注销中…" else "确认注销", enabled = !deleteBusy) {
                    if (deletePwd.isBlank()) { deleteMsg = "请输入登录密码"; return@KbPrimaryAction }
                    deleteBusy = true; deleteMsg = ""
                    scope.launch {
                        try {
                            api.deleteAccount(session.token, deletePwd)
                            confirmDeleteAccount = false
                            onLogout()
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            if (!e.canceled()) deleteMsg = e.message ?: "注销失败"
                        } finally { deleteBusy = false }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!deleteBusy) confirmDeleteAccount = false }) { Text("取消", fontSize = 12.sp) }
            },
        )
    }
}

/** 把后端时间串（2026-12-28T11:05:12.123）截成「12-28 11:05」用于设置页列表展示 */
private fun fmtShortTime(t: String): String {
    val m = Regex("""^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})""").find(t) ?: return t.take(16)
    return "${m.groupValues[2]}-${m.groupValues[3]} ${m.groupValues[4]}:${m.groupValues[5]}"
}

private val STRICT_EMAIL_RE = Regex(
    "^[A-Za-z0-9_%+-]+(?:\\.[A-Za-z0-9_%+-]+)*@(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+(?:[A-Za-z]{2,63}|[Xx][Nn]--[A-Za-z0-9-]{2,59})$"
)

private fun isValidEmailAddress(raw: String): Boolean {
    val s = raw.trim()
    if (s.length > 254) return false
    val at = s.indexOf('@')
    if (at <= 0 || at > 64) return false
    return STRICT_EMAIL_RE.matches(s)
}

@Composable
private fun DesktopEmailBindBlock(
    session: Session,
    api: ApiClient,
    onFeedback: (String, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var email by remember(session.server, session.token) { mutableStateOf("") }
    var verified by remember(session.server, session.token) { mutableStateOf(false) }
    var notifyEnabled by remember(session.server, session.token) { mutableStateOf(false) }
    var mailConfigured by remember(session.server, session.token) { mutableStateOf(true) }
    var code by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }
    var cooldown by remember { mutableStateOf(0) }
    var sending by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var unbinding by remember { mutableStateOf(false) }
    var togglingNotify by remember { mutableStateOf(false) }

    LaunchedEffect(session.server, session.token) {
        runCatching { api.emailStatus(session.token) }
            .onFailure { it.rethrowCancel() }
            .onSuccess { st ->
                email = st.email
                verified = st.verified
                notifyEnabled = st.notifyEnabled
                mailConfigured = st.mailConfigured
            }
    }

    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            delay(1000)
            cooldown -= 1
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("安全邮箱与邮件通知", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
            Spacer(Modifier.width(8.dp))
            KbTag(if (verified) "已绑定" else "未绑定", if (verified) KbTone.Success else KbTone.Neutral)
        }

        if (verified) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(KbBg)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(email, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain, modifier = Modifier.weight(1f))
                KbGhostAction(if (unbinding) "解绑中…" else "解绑邮箱", enabled = !unbinding) {
                    unbinding = true
                    scope.launch {
                        try {
                            api.unbindEmail(session.token)
                            verified = false
                            notifyEnabled = false
                            email = ""
                            code = ""
                            codeSent = false
                            onFeedback("已解绑安全邮箱", true)
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            if (!e.canceled()) onFeedback(e.message ?: "解绑失败", false)
                        } finally {
                            unbinding = false
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(KbBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("站内通知同步发邮件", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                    Text("开启后评论回复、@提及与审核提醒同步发送至绑定邮箱", fontSize = 11.sp, color = KbTextSub)
                }
                Switch(
                    checked = notifyEnabled,
                    enabled = !togglingNotify,
                    onCheckedChange = { target ->
                        val prev = notifyEnabled
                        notifyEnabled = target
                        togglingNotify = true
                        scope.launch {
                            try {
                                api.setEmailNotify(session.token, target)
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                notifyEnabled = prev
                                if (!e.canceled()) onFeedback(e.message ?: "保存邮件通知开关失败", false)
                            } finally {
                                togglingNotify = false
                            }
                        }
                    },
                )
            }
        } else if (!mailConfigured) {
            Text("管理员尚未配置邮件服务，暂时无法发送绑定验证码。", fontSize = 11.5.sp, color = Color(0xFFB45309))
        } else {
            val trimmedEmail = email.trim()
            val emailValid = isValidEmailAddress(trimmedEmail)
            val showEmailErr = trimmedEmail.isNotEmpty() && !emailValid
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { next ->
                        email = next
                        if (codeSent) {
                            codeSent = false
                            code = ""
                        }
                    },
                    singleLine = true,
                    isError = showEmailErr,
                    placeholder = { Text("输入安全邮箱（如 name@example.com）", fontSize = 12.sp, color = KbTextSub) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(9.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (showEmailErr) Color(0xFFDC2626) else KbPrimary,
                        unfocusedBorderColor = if (showEmailErr) Color(0xFFDC2626) else KbBorder,
                        errorBorderColor = Color(0xFFDC2626),
                    ),
                )
                KbGhostAction(
                    when {
                        sending -> "发送中…"
                        cooldown > 0 -> "重新发送(${cooldown}s)"
                        codeSent -> "重新发送"
                        else -> "获取验证码"
                    },
                    enabled = emailValid && !sending && cooldown <= 0,
                ) {
                    if (!emailValid) {
                        onFeedback("请输入有效的邮箱地址（例如 name@example.com）", false)
                        return@KbGhostAction
                    }
                    sending = true
                    scope.launch {
                        try {
                            api.sendEmailCode(session.token, trimmedEmail)
                            codeSent = true
                            cooldown = 60
                            onFeedback("验证码已发送至邮箱（10 分钟内有效）", true)
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            if (!e.canceled()) onFeedback(e.message ?: "发送验证码失败", false)
                        } finally {
                            sending = false
                        }
                    }
                }
            }
            if (showEmailErr) {
                Text(
                    "请输入有效的邮箱地址（例如 name@example.com）",
                    fontSize = 11.sp,
                    color = Color(0xFFDC2626),
                )
            }
            if (codeSent) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { next -> code = next.filter(Char::isDigit).take(6) },
                        singleLine = true,
                        placeholder = { Text("输入收到的 6 位数字验证码", fontSize = 12.sp, color = KbTextSub) },
                        modifier = Modifier.width(220.dp),
                        shape = RoundedCornerShape(9.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KbPrimary,
                            unfocusedBorderColor = KbBorder,
                        ),
                    )
                    KbPrimaryAction(
                        if (verifying) "验证中…" else "验证并绑定",
                        enabled = emailValid && code.length == 6 && !verifying,
                    ) {
                        if (!emailValid) {
                            onFeedback("请输入有效的邮箱地址", false)
                            return@KbPrimaryAction
                        }
                        if (code.length != 6) {
                            onFeedback("请输入 6 位数字验证码", false)
                            return@KbPrimaryAction
                        }
                        verifying = true
                        scope.launch {
                            try {
                                api.verifyEmailCode(session.token, trimmedEmail, code)
                                verified = true
                                codeSent = false
                                code = ""
                                onFeedback("安全邮箱绑定成功", true)
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                if (!e.canceled()) onFeedback(e.message ?: "验证码校验失败", false)
                            } finally {
                                verifying = false
                            }
                        }
                    }
                }
            }
            Text("绑定安全邮箱后可用于接收密码重置链接与站内通知邮件。", fontSize = 11.sp, color = KbTextSub)
        }
    }
}

private data class DocsFirstPageSnap(val items: List<DocSummary>, val total: Long)

@Composable
private fun DocsPanel(
    session: Session,
    jumpDocId: Long? = null,
    onEditorModeChange: (Boolean) -> Unit = {},
    onOpenUserProfile: (Long, Long?) -> Unit = { _, _ -> },
    onJumpConsumed: () -> Unit = {},
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var sort by remember(session.server, session.token) { mutableStateOf("latest") }
    var category by remember(session.server, session.token) { mutableStateOf("") }
    val initDocsSnap = remember(session.server, session.token) {
        SwrCache.get<DocsFirstPageSnap>(session, "docs:latest:")
    }
    var docs by remember(session.server, session.token) { mutableStateOf(initDocsSnap?.items ?: emptyList()) }
    var total by remember(session.server, session.token) { mutableStateOf(initDocsSnap?.total ?: 0L) }
    var loading by remember(session.server, session.token) { mutableStateOf(initDocsSnap == null) }
    var error by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var selected by remember(session.server, session.token) { mutableStateOf<DocSummary?>(null) }
    var detail by remember(session.server, session.token) { mutableStateOf<DocDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var detailTick by remember { mutableStateOf(0) }
    var wv2Ok by remember { mutableStateOf<Boolean?>(null) }
    var editing by remember { mutableStateOf(false) }
    var editTarget by remember(session.server, session.token) { mutableStateOf<Long?>(null) }
    // 列表侧：搜索（输入即搜，350ms 防抖）与排序切换
    var q by remember(session.server, session.token) { mutableStateOf("") }
    // 分类筛选（N83）：数据源与 Web 端一致 /api/docs/categories
    var catList by remember(session.server, session.token) {
        mutableStateOf(SwrCache.get<List<String>>(session, "docs-cats") ?: emptyList())
    }
    var results by remember(session.server, session.token) { mutableStateOf<List<DocSummary>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    // 列表模式：全部文章 / 我的订阅 / 我的帖子
    var mode by remember(session.server, session.token) { mutableStateOf("all") }
    var subs by remember(session.server, session.token) {
        mutableStateOf(SwrCache.get<List<SubscriptionItem>>(session, "docs-subs") ?: emptyList())
    }
    var subLoading by remember { mutableStateOf(false) }
    var subErr by remember { mutableStateOf<String?>(null) }
    // 作者视角：我的帖子（草稿提交审核 / 待审撤回 / 删除）与个人回收站（恢复 / 彻底删除）
    var mineItems by remember(session.server, session.token) {
        mutableStateOf(SwrCache.get<List<AdminDocItem>>(session, "docs-mine") ?: emptyList())
    }
    var mineLoading by remember { mutableStateOf(false) }
    var mineErr by remember { mutableStateOf<String?>(null) }
    var mineActionErr by remember { mutableStateOf<String?>(null) }

    var recycleItems by remember(session.server, session.token) { mutableStateOf<List<AdminDocItem>>(emptyList()) }
    var recycleLoading by remember { mutableStateOf(false) }
    var recycleErr by remember { mutableStateOf<String?>(null) }
    var purgeTarget by remember { mutableStateOf<AdminDocItem?>(null) }

    // 网页剪藏弹窗状态
    var clipDlgOpen by remember { mutableStateOf(false) }
    var clipUrl by remember { mutableStateOf("") }
    var clipFetching by remember { mutableStateOf(false) }
    var clipSaving by remember { mutableStateOf(false) }
    var clipPreview by remember { mutableStateOf<ApiClient.WebClipPreview?>(null) }
    var clipTitleDraft by remember { mutableStateOf("") }
    var clipErr by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session.server, session.token, mode, refresh) {
        if (mode == "recycle") {
            recycleLoading = recycleItems.isEmpty()
            recycleErr = null
            try {
                recycleItems = api.myRecycleDocs(session.token)
            } catch (e: Exception) {
                e.rethrowCancel()
                if (!e.canceled() && recycleItems.isEmpty()) recycleErr = e.message ?: "回收站加载失败"
            } finally {
                recycleLoading = false
            }
            return@LaunchedEffect
        }
        if (mode == "sub") {
            val cached = SwrCache.get<List<SubscriptionItem>>(session, "docs-subs")
            if (cached != null && subs.isEmpty()) subs = cached
            subLoading = subs.isEmpty()
            subErr = null
            try {
                subs = api.mySubscriptions(session.token)
                SwrCache.put(session, "docs-subs", subs)
            } catch (e: Exception) {
                if (!e.canceled() && subs.isEmpty()) subErr = e.message ?: "加载失败"
            } finally {
                subLoading = false
            }
            return@LaunchedEffect
        }
        if (mode == "mine") {
            val cached = SwrCache.get<List<AdminDocItem>>(session, "docs-mine")
            if (cached != null && mineItems.isEmpty()) mineItems = cached
            mineLoading = mineItems.isEmpty()
            mineErr = null
            try {
                mineItems = api.myOwnDocs(session.token)
                SwrCache.put(session, "docs-mine", mineItems)
            } catch (e: Exception) {
                if (!e.canceled() && mineItems.isEmpty()) mineErr = e.message ?: "加载失败"
            } finally {
                mineLoading = false
            }
        }
    }

    // 外部跳转（AI 问答引用来源）：只拿到 id 时也直接打开详情
    LaunchedEffect(jumpDocId) {
        val id = jumpDocId ?: return@LaunchedEffect
        selected = DocSummary(id = id, title = "", ownerName = "", updatedAt = "", views = 0, category = null, snippet = null)
        onJumpConsumed()
    }
    val webState = remember(session) {
        WebViewState(WebContent.Data(BLANK_READER, null)).apply {
            // 显式设纯白不透明背景：避免 WebView2 默认 Transparent 在 Win32 下落成纯黑底（缩放/加载闪黑边）
            webSettings.backgroundColor = Color.White
            webSettings.desktopWebSettings.transparent = false
            // 编辑视图加载 Web 端 SPA 页：页面脚本执行前注入 token（会话内存值，匿名档案不落盘）
            webSettings.desktopWebSettings.incognito = true
            webSettings.desktopWebSettings.initScript =
                "try{localStorage.setItem('kb_token',${jsStr(session.token)})}catch(e){}"
        }
    }

    // 服务端分页（每页 30）：列表底部「加载更多」把剩余文章翻出来，
    // 否则文档超过一页后，用户看不到第 31 篇之后的内容，也没有任何提示
    var page by remember { mutableStateOf(0) }
    var loadingMore by remember { mutableStateOf(false) }
    var moreError by remember { mutableStateOf<String?>(null) }
    // 列表代次：刷新/换排序会 +1，让在途的「加载更多」结果作废。
    // 否则旧一页会追加到刚刷新的列表后面——重复条目会让 items(key = id) 直接崩，
    // 排序不同时还会把两种顺序混在一起。
    var listGen by remember { mutableStateOf(0) }
    fun loadMore() {
        if (loadingMore || q.trim().isNotEmpty() || docs.size >= total) return
        val gen = listGen
        loadingMore = true
        moreError = null
        scope.launch {
            try {
                val next = page + 1
                val p = api.docs(session.token, page = next, sort = sort, category = category)
                if (gen != listGen) return@launch
                // 去重兜底：即使服务端在两次请求间插入/删除了文章，也不会出现重复 key
                docs = (docs + p.items).distinctBy { it.id }
                total = p.total
                page = next
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 列表非空时 error 分支不渲染，失败就成了「点了没反应」；单独给一条可见提示
                if (gen == listGen && !e.canceled()) moreError = e.message ?: "加载更多失败"
                if (gen == listGen && docs.isEmpty()) error = moreError
            } finally {
                if (gen == listGen) loadingMore = false
            }
        }
    }

    // 切账号/服务器后清掉上一篇文档的编辑目标与搜索词，避免旧文档 id 配新 token 继续操作
    LaunchedEffect(session.server, session.token) {
        editTarget = null
        q = ""
        results = emptyList()
    }

    LaunchedEffect(session.server, session.token, refresh, sort, category) {
        val slot = "docs:$sort:$category"
        val snap = SwrCache.get<DocsFirstPageSnap>(session, slot)
        if (snap != null && refresh == 0) {
            docs = snap.items
            total = snap.total
        }
        loading = docs.isEmpty()
        error = null
        listGen++            // 作废在途的加载更多
        loadingMore = false
        moreError = null
        page = 0
        try {
            val first = api.docs(session.token, sort = sort, category = category)
            docs = first.items
            total = first.total
            SwrCache.put(session, slot, DocsFirstPageSnap(first.items, first.total))
        } catch (e: Exception) {
            if (!e.canceled() && docs.isEmpty()) error = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    // 分类清单：随刷新重取（新发布的文章可能带出新分类），写回 30s 缓存
    LaunchedEffect(session.server, session.token, refresh) {
        runCatching { api.docCategories(session.token) }.onSuccess {
            catList = it
            SwrCache.put(session, "docs-cats", it)
        }
        // 当前选中的分类已不存在（文档全删）→ 回到「全部」，否则列表永远是空的
        if (category.isNotBlank() && catList.isNotEmpty() && !catList.contains(category)) category = ""
    }

    // 搜索：清空输入即回到服务端分页列表；失败保留上一次结果并给出小提示，不替掉整个列表
    LaunchedEffect(session.server, session.token, q) {
        val query = q.trim()
        if (query.isEmpty()) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(350)
        try {
            results = api.searchDocs(session.token, query).map { d ->
                DocSummary(
                    id = d.id, title = d.title, ownerName = "", updatedAt = "",
                    views = 0, category = null, snippet = d.snippet,
                )
            }
            error = null
        } catch (e: Exception) {
            if (!e.canceled()) error = e.message ?: "搜索失败"
        } finally {
            searching = false
        }
    }

    // 阅读详情：原生渲染（2026-11-13 起不再喂 WebView；WebView 只服务编辑视图）
    LaunchedEffect(session.server, session.token, selected?.id, detailTick) {
        val s = selected
        if (s == null) {
            detail = null
            detailError = null
            detailLoading = false
            return@LaunchedEffect
        }
        detail = null
        detailError = null
        detailLoading = true
        try {
            val loaded = api.doc(session.token, s.id)
            detail = loaded
            DesktopHistoryStore.recordArticle(session, loaded.id, loaded.title, loaded.category.orEmpty())
        } catch (e: Exception) {
            if (!e.canceled()) detailError = e.message ?: "加载失败"
        } finally {
            detailLoading = false
        }
    }

    LaunchedEffect(Unit) {
        wv2Ok = hasWebView2Runtime()
    }

    LaunchedEffect(editing) {
        onEditorModeChange(editing)
    }
    DisposableEffect(Unit) {
        onDispose { onEditorModeChange(false) }
    }

    LaunchedEffect(session.server, session.token, editing, editTarget) {
        if (editing) {
            val root = session.server.trimEnd('/')
            webState.content = WebContent.Url(
                if (editTarget == null) "$root/write" else "$root/write/edit/$editTarget"
            )
        }
    }

    when {
        // ── 编辑视图（全宽 WebView 编辑器） ──
        editing -> Column(Modifier.fillMaxSize().background(Color.White)) {
            Row(
                Modifier.fillMaxWidth().height(42.dp).background(Color.White).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { editing = false; detailTick++; refresh++ },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text(if (selected != null) "← 返回阅读" else "← 返回文章列表", fontSize = 12.sp) }
                Spacer(Modifier.width(8.dp))
                Text("在页面内保存后点返回，列表会自动刷新", fontSize = 11.sp, color = KbTextSub)
            }
            HorizontalDivider()
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.White)) {
                when {
                    wv2Ok == false -> PanelHint("缺少 WebView2 运行时：请安装微软 Edge WebView2 Evergreen Runtime 后重试")
                    else -> WebView(
                        state = webState,
                        modifier = Modifier.fillMaxSize().background(Color.White),
                        onCreated = { panel: io.github.kdroidfilter.webview.wry.WryWebViewPanel ->
                            panel.background = java.awt.Color.WHITE
                            panel.isOpaque = true
                        },
                    )
                }
            }
        }

        // ── 阅读视图（全宽沉浸阅读，不再被左侧 5 层工具栏挤占） ──
        selected != null -> Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(42.dp).background(Color.White).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { selected = null; detailError = null },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("← 返回文章列表", fontSize = 12.sp) }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { editing = true; editTarget = selected?.id },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("编辑", fontSize = 12.sp) }
            }
            HorizontalDivider()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val d = detail
                when {
                    detailError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(detailError ?: "", fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { detailTick++ }) { Text("重试", fontSize = 12.sp) }
                        }
                    }
                    detailLoading -> KbSkeletonList(rows = 5)
                    d != null -> ArticleView(
                        api = api,
                        token = session.token,
                        server = session.server,
                        username = session.username,
                        doc = d,
                        onOpenDoc = { id ->
                            selected = DocSummary(
                                id = id, title = "", ownerName = "", updatedAt = "",
                                views = 0, category = null, snippet = null,
                            )
                        },
                        onEdit = { editing = true; editTarget = d.id },
                        onOpenUserProfile = { uid -> onOpenUserProfile(uid, d.id) },
                    )
                    else -> KbSkeletonList(rows = 5)
                }
            }
        }

        // ── 浏览画廊（单行精简顶栏 + 全宽封面卡片网格，告别「叠叠乐」侧栏） ──
        else -> Column(Modifier.fillMaxSize().background(KbBg)) {
            val count = when {
                mode == "sub" -> subs.size.toLong()
                mode == "mine" -> mineItems.size.toLong()
                mode == "recycle" -> recycleItems.size.toLong()
                q.trim().isNotEmpty() -> results.size.toLong()
                else -> total
            }
            // 单行主工具栏：模式切换 + 自适应搜索 + 排序 + 刷新 + 网页剪藏 + 新建
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 20.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DocsUnderlineTab("全部文章", mode == "all", badge = if (mode == "all" && count > 0) count else null) {
                    mode = "all"
                }
                DocsUnderlineTab("我的订阅", mode == "sub", badge = if (mode == "sub" && count > 0) count else null) {
                    mode = "sub"; q = ""
                }
                DocsUnderlineTab("我的帖子", mode == "mine", badge = if (mode == "mine" && count > 0) count else null) {
                    mode = "mine"; q = ""
                }
                DocsUnderlineTab("回收站", mode == "recycle", badge = if (mode == "recycle" && count > 0) count else null) {
                    mode = "recycle"; q = ""
                }
                Spacer(Modifier.weight(1f))
                if (mode == "all") {
                    if (searching) {
                        Text("搜索中…", fontSize = 11.sp, color = KbTextSub, maxLines = 1, softWrap = false)
                    }
                    SearchBox(
                        q, { q = it },
                        Modifier.widthIn(min = 120.dp, max = 210.dp).weight(1f, fill = false),
                        placeholder = "搜索标题或正文",
                    )
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(KbBg)
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        SortChip("最新", sort == "latest") { sort = "latest" }
                        SortChip("最热", sort == "hot") { sort = "hot" }
                    }
                } else if (mode == "mine" || mode == "recycle") {
                    SearchBox(
                        q, { q = it },
                        Modifier.widthIn(min = 120.dp, max = 200.dp).weight(1f, fill = false),
                        placeholder = "按标题筛选",
                    )
                }
                TextButton(onClick = { refresh++ }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("刷新", fontSize = 11.5.sp, color = KbTextSub, maxLines = 1, softWrap = false)
                }
                KbGhostAction("网页剪藏") {
                    clipUrl = ""
                    clipPreview = null
                    clipTitleDraft = ""
                    clipErr = null
                    clipDlgOpen = true
                }
                KbPrimaryAction("+ 新建") { editing = true; editTarget = null }
            }
            HorizontalDivider()

            // 分类筛选条（仅全部模式且有分类时显示，无重边框，轻盈横滑）
            if (mode == "all" && catList.isNotEmpty() && q.trim().isEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(KbRailBg)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuietCatPill("全部", category.isEmpty()) { category = "" }
                    catList.forEach { c ->
                        QuietCatPill(c, category == c) { category = if (category == c) "" else c }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(KbBorder.copy(alpha = 0.7f)))
            }

            if ((mode == "mine" || mode == "recycle") && mineActionErr != null) {
                Text(
                    mineActionErr ?: "",
                    fontSize = 11.5.sp,
                    color = Color(0xFFDC2626),
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFFEF2F2)).padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val inSub = mode == "sub"
                val inMine = mode == "mine"
                val inRecycle = mode == "recycle"
                val mineShown = if (q.trim().isEmpty()) mineItems
                else mineItems.filter { it.title.contains(q.trim(), ignoreCase = true) }
                val recycleShown = if (q.trim().isEmpty()) recycleItems
                else recycleItems.filter { it.title.contains(q.trim(), ignoreCase = true) }
                val shown = if (q.trim().isNotEmpty()) results else docs
                val cols = when {
                    maxWidth >= 1120.dp -> 3
                    maxWidth >= 680.dp -> 2
                    else -> 1
                }

                when {
                    inRecycle && recycleLoading -> Box(Modifier.padding(20.dp)) { KbSkeletonList(rows = 5) }
                    inRecycle && recycleErr != null -> Column(
                        Modifier.fillMaxSize().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(recycleErr ?: "", fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { refresh++ }) { Text("重试", fontSize = 12.sp) }
                    }
                    inRecycle && recycleItems.isEmpty() -> PanelHint("个人回收站为空\n已删除的文章会在此保留，支持恢复或彻底清除")
                    inRecycle && recycleShown.isEmpty() -> PanelHint("没有匹配「${q.trim()}」的已删文章")
                    inRecycle -> {
                        val recListState = rememberLazyListState()
                        Box(Modifier.fillMaxSize()) {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                state = recListState,
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(recycleShown, key = { it.id }) { item ->
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        KbSurface(Modifier.widthIn(max = 920.dp).fillMaxWidth()) {
                                            Row(
                                                Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Text(
                                                            item.title.ifBlank { "未命名文章" },
                                                            fontSize = 14.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = KbTextMain,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        KbTag("已移入回收站", KbTone.Neutral)
                                                    }
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        listOfNotNull(
                                                            item.category?.takeIf { it.isNotBlank() },
                                                            fmtTime(item.updatedAt).takeIf { it.isNotBlank() }?.let { "删除前更新 $it" },
                                                        ).joinToString(" · ").ifBlank { "—" },
                                                        fontSize = 11.5.sp,
                                                        color = KbTextSub,
                                                    )
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    KbGhostAction("恢复文章") {
                                                        mineActionErr = null
                                                        scope.launch {
                                                            try {
                                                                api.restoreMyDoc(session.token, item.id)
                                                                recycleItems = recycleItems.filterNot { it.id == item.id }
                                                                refresh++
                                                            } catch (e: Exception) {
                                                                e.rethrowCancel()
                                                                if (!e.canceled()) mineActionErr = e.message ?: "恢复失败"
                                                            }
                                                        }
                                                    }
                                                    TextButton(onClick = { purgeTarget = item }) {
                                                        Text("彻底删除", fontSize = 12.sp, color = Color(0xFFDC2626))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(recListState),
                                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 3.dp, top = 6.dp, bottom = 6.dp),
                                style = defaultScrollbarStyle().copy(
                                    thickness = 6.dp,
                                    unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.30f),
                                    hoverColor = Color(0xFF475569).copy(alpha = 0.60f),
                                ),
                            )
                        }
                    }

                    inMine && mineLoading -> Box(Modifier.padding(20.dp)) { KbSkeletonList(rows = 5) }
                    inMine && mineErr != null -> Column(
                        Modifier.fillMaxSize().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(mineErr ?: "", fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { refresh++ }) { Text("重试", fontSize = 12.sp) }
                    }
                    inMine && mineItems.isEmpty() -> PanelHint("还没有写过文章\n点右上角「+ 新建」开始创作")
                    inMine && mineShown.isEmpty() -> PanelHint("没有匹配「${q.trim()}」的文章")
                    inMine -> {
                        val mineListState = rememberLazyListState()
                        Box(Modifier.fillMaxSize()) {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                state = mineListState,
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(mineShown, key = { it.id }) { m ->
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        MineWideCard(
                                            item = m,
                                            modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth(),
                                            onOpen = {
                                                if (m.status == "PUBLISHED" || m.status == "BLOCKED") {
                                                    selected = DocSummary(
                                                        id = m.id, title = m.title, ownerName = m.ownerName,
                                                        updatedAt = m.updatedAt, views = m.views,
                                                        category = m.category, snippet = null,
                                                    )
                                                }
                                            },
                                            onEdit = { editing = true; editTarget = m.id },
                                            onSubmit = {
                                                mineActionErr = null
                                                scope.launch {
                                                    runCatching { api.submitDocReview(session.token, m.id) }
                                                        .onFailure { mineActionErr = it.message ?: "提交失败" }
                                                    refresh++
                                                }
                                            },
                                            onWithdraw = {
                                                mineActionErr = null
                                                scope.launch {
                                                    runCatching { api.withdrawDocReview(session.token, m.id) }
                                                        .onFailure { mineActionErr = it.message ?: "撤回失败" }
                                                    refresh++
                                                }
                                            },
                                            onDelete = {
                                                mineActionErr = null
                                                scope.launch {
                                                    runCatching { api.deleteOwnDoc(session.token, m.id) }
                                                        .onFailure { mineActionErr = it.message ?: "删除失败" }
                                                    refresh++
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(mineListState),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(end = 3.dp, top = 6.dp, bottom = 6.dp),
                                style = defaultScrollbarStyle().copy(
                                    thickness = 6.dp,
                                    unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.30f),
                                    hoverColor = Color(0xFF475569).copy(alpha = 0.60f),
                                ),
                            )
                        }
                    }

                    inSub && subLoading -> Box(Modifier.padding(20.dp)) { KbSkeletonList(rows = 5) }
                    inSub && subErr != null -> Column(
                        Modifier.fillMaxSize().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(subErr ?: "", fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { refresh++ }) { Text("重试", fontSize = 12.sp) }
                    }
                    inSub && subs.isEmpty() -> PanelHint("还没有订阅任何文章\n打开文章后可在阅读页点「订阅」")
                    inSub -> {
                        val subListState = rememberLazyListState()
                        Box(Modifier.fillMaxSize()) {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                state = subListState,
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(subs, key = { it.docId }) { s ->
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        SubWideCard(
                                            s = s,
                                            modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth(),
                                        ) {
                                            if (!s.deleted) {
                                                selected = DocSummary(
                                                    id = s.docId, title = s.title, ownerName = "", updatedAt = "",
                                                    views = 0, category = s.category, snippet = null,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(subListState),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(end = 3.dp, top = 6.dp, bottom = 6.dp),
                                style = defaultScrollbarStyle().copy(
                                    thickness = 6.dp,
                                    unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.30f),
                                    hoverColor = Color(0xFF475569).copy(alpha = 0.60f),
                                ),
                            )
                        }
                    }

                    loading && q.trim().isEmpty() -> Box(Modifier.padding(20.dp)) { KbSkeletonList(rows = 6) }
                    error != null && shown.isEmpty() -> Column(
                        Modifier.fillMaxSize().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(error ?: "", fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { refresh++ }) { Text("重试", fontSize = 12.sp) }
                    }
                    shown.isEmpty() -> PanelHint(if (q.trim().isNotEmpty()) "没有匹配「${q.trim()}」的文章" else "暂无文章")
                    else -> {
                        val rows = remember(shown, cols) { shown.chunked(cols) }
                        val gridListState = rememberLazyListState()
                        Box(Modifier.fillMaxSize()) {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                state = gridListState,
                                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(rows, key = { row -> row.joinToString("-") { it.id.toString() } }) { row ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        row.forEach { d ->
                                            ArticleGridCard(
                                                d = d,
                                                modifier = Modifier.weight(1f),
                                                onClick = { selected = d },
                                            )
                                        }
                                        repeat(cols - row.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                                if (q.trim().isEmpty() && docs.size < total) {
                                    item {
                                        Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
                                            when {
                                                loadingMore -> Text("加载中…", fontSize = 11.5.sp, color = KbTextSub)
                                                moreError != null -> TextButton(onClick = { loadMore() }) {
                                                    Text(moreError + "（点此重试）", fontSize = 11.5.sp, color = Color(0xFFDC2626))
                                                }
                                                else -> KbGhostAction("加载更多（还有 ${total - docs.size} 篇）") { loadMore() }
                                            }
                                        }
                                    }
                                }
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(gridListState),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(end = 3.dp, top = 6.dp, bottom = 6.dp),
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

    // 个人回收站彻底删除二次确认
    purgeTarget?.let { target ->
        KbDialog(
            onDismissRequest = { purgeTarget = null },
            title = { Text("彻底删除文章", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = {
                Text(
                    "确定将「${target.title.ifBlank { "未命名文章" }}」从回收站彻底永久删除吗？该操作不可恢复。",
                    fontSize = 13.sp,
                    color = KbTextSub,
                    lineHeight = 20.sp,
                )
            },
            confirmButton = {
                KbPrimaryAction("永久删除") {
                    val id = target.id
                    purgeTarget = null
                    mineActionErr = null
                    scope.launch {
                        try {
                            api.purgeMyDoc(session.token, id)
                            recycleItems = recycleItems.filterNot { it.id == id }
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            if (!e.canceled()) mineActionErr = e.message ?: "彻底删除失败"
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { purgeTarget = null }) { Text("取消", fontSize = 12.sp) }
            },
        )
    }

    // 网页剪藏弹窗：输入 URL → 服务端抓取净化正文预览 → 一键存为草稿或进编辑器继续完善
    if (clipDlgOpen) {
        KbDialog(
            onDismissRequest = { if (!clipFetching && !clipSaving) clipDlgOpen = false },
            title = { Text("网页剪藏", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = {
                Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("粘贴文章或网页链接，服务端将自动提取标题与正文供你预览后存入知识库：", fontSize = 12.sp, color = KbTextSub)
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = clipUrl,
                            onValueChange = { clipUrl = it; clipErr = null },
                            singleLine = true,
                            placeholder = { Text("https://…", fontSize = 12.sp, color = KbTextSub) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(9.dp),
                        )
                        KbPrimaryAction(if (clipFetching) "抓取中…" else "抓取预览", enabled = clipUrl.isNotBlank() && !clipFetching && !clipSaving) {
                            clipFetching = true
                            clipErr = null
                            scope.launch {
                                try {
                                    val p = api.previewWebClip(session.token, clipUrl.trim())
                                    clipPreview = p
                                    clipTitleDraft = p.title.ifBlank { p.site.ifBlank { "网页剪藏" } }
                                } catch (e: Exception) {
                                    e.rethrowCancel()
                                    if (!e.canceled()) clipErr = e.message ?: "网页抓取失败"
                                } finally {
                                    clipFetching = false
                                }
                            }
                        }
                    }
                    clipErr?.let {
                        Text(it, fontSize = 11.5.sp, color = Color(0xFFDC2626))
                    }
                    clipPreview?.let { p ->
                        OutlinedTextField(
                            value = clipTitleDraft,
                            onValueChange = { if (it.length <= 120) clipTitleDraft = it },
                            singleLine = true,
                            label = { Text("保存标题", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(9.dp),
                        )
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color(0xFFF8FAFC))
                                .border(1.dp, KbBorder, RoundedCornerShape(9.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (p.site.isNotBlank()) {
                                Text("来源：${p.site}", fontSize = 11.sp, color = KbPrimary, fontWeight = FontWeight.Medium)
                            }
                            Text(
                                p.excerpt.ifBlank { p.content.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").take(360) },
                                fontSize = 12.sp,
                                color = KbTextSub,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                val p = clipPreview
                if (p != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KbGhostAction(if (clipSaving) "保存中…" else "存为草稿并编辑", enabled = !clipSaving && clipTitleDraft.isNotBlank()) {
                            clipSaving = true
                            clipErr = null
                            scope.launch {
                                try {
                                    val newId = api.createOwnArticleDraft(session.token, clipTitleDraft, p.content, p.url)
                                    clipDlgOpen = false
                                    refresh++
                                    if (newId > 0L) {
                                        editTarget = newId
                                        editing = true
                                    } else {
                                        mode = "mine"
                                    }
                                } catch (e: Exception) {
                                    e.rethrowCancel()
                                    if (!e.canceled()) clipErr = e.message ?: "保存失败"
                                } finally {
                                    clipSaving = false
                                }
                            }
                        }
                        KbPrimaryAction(if (clipSaving) "保存中…" else "存入我的帖子草稿", enabled = !clipSaving && clipTitleDraft.isNotBlank()) {
                            clipSaving = true
                            clipErr = null
                            scope.launch {
                                try {
                                    api.createOwnArticleDraft(session.token, clipTitleDraft, p.content, p.url)
                                    clipDlgOpen = false
                                    mode = "mine"
                                    refresh++
                                } catch (e: Exception) {
                                    e.rethrowCancel()
                                    if (!e.canceled()) clipErr = e.message ?: "保存失败"
                                } finally {
                                    clipSaving = false
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!clipFetching && !clipSaving) clipDlgOpen = false }) { Text("关闭", fontSize = 12.sp) }
            },
        )
    }
}

@Composable
private fun DocsUnderlineTab(label: String, sel: Boolean, badge: Long? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .fillMaxHeight()
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                label,
                fontSize = 13.sp,
                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                color = if (sel) KbPrimary else if (hovered) KbTextMain else KbTextSub,
            )
            if (badge != null) {
                Text(
                    "$badge",
                    fontSize = 10.5.sp,
                    color = if (sel) KbPrimary else KbTextSub,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (sel) KbPrimary.copy(alpha = 0.1f) else KbBg)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
        if (sel) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .width(26.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(KbPrimary),
            )
        }
    }
}

@Composable
private fun QuietCatPill(label: String, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        label,
        fontSize = 11.5.sp,
        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
        color = when {
            sel -> KbPrimary
            hovered -> KbTextMain
            else -> KbTextSub
        },
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(
                when {
                    sel -> KbPrimary.copy(alpha = 0.11f)
                    hovered -> Color(0xFF111827).copy(alpha = 0.05f)
                    else -> Color.Transparent
                }
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** 封面色调（克制浅色版画风，避免高饱和渐变刺眼） */
private fun coverPalette(seed: String): Pair<Color, Color> {
    val palettes = listOf(
        Color(0xFFEEF2FF) to Color(0xFF4F46E5),
        Color(0xFFECFDF5) to Color(0xFF059669),
        Color(0xFFEFF6FF) to Color(0xFF2563EB),
        Color(0xFFFFFBEB) to Color(0xFFD97706),
        Color(0xFFF5F3FF) to Color(0xFF7C3AED),
        Color(0xFFECFEFF) to Color(0xFF0891B2),
    )
    val idx = ((seed.hashCode() % palettes.size) + palettes.size) % palettes.size
    return palettes[idx]
}

@Composable
private fun ArticleGridCard(d: DocSummary, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val showCover = DesktopPrefs.showArticleCovers
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var coverBmp by remember(d.coverUrl, showCover) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(d.coverUrl, showCover) {
        if (!showCover) { coverBmp = null; return@LaunchedEffect }
        val url = d.coverUrl ?: return@LaunchedEffect
        coverBmp = withContext(Dispatchers.IO) { loadDocImgCached(url) }
    }
    val (coverBg, coverFg) = coverPalette(d.category?.takeIf { it.isNotBlank() } ?: d.id.toString())
    val catText = d.category?.takeIf { it.isNotBlank() }

    Column(
        modifier
            .height(if (showCover) 316.dp else 148.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(
                1.dp,
                if (hovered) KbPrimary.copy(alpha = 0.45f) else KbBorder,
                RoundedCornerShape(14.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick),
    ) {
        // 顶部封面区：受偏好设置「文章列表显示封面图」控制；174dp 比例更接近 16:9，减少人物插画上下裁切
        if (showCover) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(174.dp)
                    .background(coverBg),
            ) {
                val bmp = coverBmp
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = d.title,
                        contentScale = ContentScale.Crop,
                        alignment = BiasAlignment(0f, -0.22f),
                        modifier = Modifier.fillMaxSize(),
                    )
                    // 顶部轻压暗仅在有置顶/热门角标时衬托文字可读性
                    if (d.pinned || d.hot) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .background(Color.Black.copy(alpha = 0.14f)),
                        )
                    }
                } else {
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(
                            color = coverFg.copy(alpha = 0.08f),
                            radius = size.height * 0.72f,
                            center = Offset(size.width * 0.86f, size.height * 0.22f),
                        )
                        drawCircle(
                            color = coverFg.copy(alpha = 0.05f),
                            radius = size.height * 0.50f,
                            center = Offset(size.width * 0.15f, size.height * 0.92f),
                        )
                    }
                    Column(
                        Modifier.align(Alignment.Center).padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (catText != null) {
                            Text(
                                catText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = coverFg,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.78f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            Spacer(Modifier.height(7.dp))
                        }
                        Text(
                            d.title.ifBlank { "无标题" }.take(14),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = coverFg.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                if (d.pinned || d.hot) {
                    Text(
                        if (d.pinned) "置顶" else "热门",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (d.pinned) Color(0xFFD97706) else Color(0xFFDC2626))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            // 细分隔线：防止白底思维导图/插画与白底正文区粘连
            Box(Modifier.fillMaxWidth().height(0.6.dp).background(KbBorder.copy(alpha = 0.75f)))
        }

        // 正文摘要区
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            if (catText != null || (!showCover && (d.pinned || d.hot))) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(bottom = 5.dp),
                ) {
                    if (!showCover && (d.pinned || d.hot)) {
                        Text(
                            if (d.pinned) "置顶" else "热门",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (d.pinned) Color(0xFFB45309) else Color(0xFFDC2626),
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (d.pinned) Color(0xFFFEF3C7) else Color(0xFFFEE2E2))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    if (catText != null) {
                        Text(
                            catText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = coverFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(coverBg)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                d.title.ifBlank { "（无标题）" },
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (hovered) KbPrimary else KbTextMain,
                maxLines = if (showCover) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 20.sp,
            )
            if (!d.snippet.isNullOrBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    d.snippet,
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val author = d.ownerName.ifBlank { "成员" }
                Box(
                    Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(coverFg.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(author.take(1).uppercase(), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = coverFg)
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    listOfNotNull(
                        d.ownerName.takeIf { it.isNotBlank() },
                        fmtTime(d.updatedAt).take(10).takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    fontSize = 10.5.sp,
                    color = KbTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (d.views > 0) {
                    Text("${d.views} 浏览", fontSize = 10.5.sp, color = KbTextSub)
                }
                if (d.likes > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text("${d.likes} 赞", fontSize = 10.5.sp, color = KbTextSub)
                }
            }
        }
    }
}

@Composable
private fun SubWideCard(s: SubscriptionItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .border(1.dp, if (hovered && !s.deleted) KbPrimary.copy(alpha = 0.4f) else KbBorder, RoundedCornerShape(12.dp))
            .hoverable(interaction)
            .let { if (!s.deleted) it.pointerHoverIcon(PointerIcon.Hand) else it }
            .clickable(enabled = !s.deleted, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val cat = s.category?.takeIf { it.isNotBlank() }
                if (cat != null) KbTag(cat, KbTone.Primary)
                Text(
                    s.title.ifBlank { "（无标题）" },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (s.deleted) Color(0xFF9CA3AF) else KbTextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(
                    "订阅于 ${fmtTime(s.subscribedAt)}".takeIf { s.subscribedAt.isNotBlank() },
                    "文档已删除".takeIf { s.deleted },
                ).joinToString(" · ").ifBlank { "已订阅" },
                fontSize = 11.5.sp,
                color = KbTextSub,
            )
        }
        if (!s.deleted) {
            Text("阅读 ›", fontSize = 12.sp, color = KbPrimary)
        }
    }
}

@Composable
private fun MineWideCard(
    item: AdminDocItem,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onSubmit: () -> Unit,
    onWithdraw: () -> Unit,
    onDelete: () -> Unit,
) {
    val (statusText, tone) = when (item.status) {
        "PUBLISHED" -> "已发布" to KbTone.Success
        "PENDING_REVIEW", "PENDING" -> "待审核" to KbTone.Warning
        "BLOCKED" -> "已封禁" to KbTone.Danger
        "DRAFT" -> "草稿" to KbTone.Neutral
        else -> (item.status.ifBlank { "—" }) to KbTone.Neutral
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (hovered) KbHoverBg else Color.White)
            .border(1.dp, if (hovered) KbCardBorderHover else KbBorder, RoundedCornerShape(12.dp))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onOpen)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KbTag(statusText, tone)
                Text(
                    item.title.ifBlank { "（无标题）" },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = KbTextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(
                    item.category?.takeIf { it.isNotBlank() },
                    item.updatedAt.replace('T', ' ').take(16).takeIf { it.isNotBlank() }?.let { "更新 $it" },
                    "${item.views} 浏览",
                ).joinToString(" · "),
                fontSize = 11.5.sp,
                color = KbTextSub,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("编辑", fontSize = 11.5.sp)
            }
            if (item.status == "DRAFT") {
                TextButton(onClick = onSubmit, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("提交审核", fontSize = 11.5.sp)
                }
            }
            if (item.status == "PENDING_REVIEW" || item.status == "PENDING") {
                TextButton(onClick = onWithdraw, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("撤回", fontSize = 11.5.sp)
                }
            }
            TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("删除", fontSize = 11.5.sp, color = Color(0xFFDC2626))
            }
        }
    }
}

@Composable
internal fun SearchBox(
    value: String,
    onValue: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索标题或正文",
) {
    var focused by remember { mutableStateOf(false) }
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val icoColor = if (focused) KbPrimary else KbTextSub
    Row(
        modifier
            .height(32.dp)
            .hoverable(hoverSource)
            .clip(shape)
            .background(if (focused) Color.White else Color(0xFFF9FAFB))
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = when {
                    focused -> KbPrimary
                    hovered -> KbCardBorderHover
                    else -> KbBorder
                },
                shape = shape,
            )
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(12.dp)) {
            val r = size.minDimension * 0.30f
            drawCircle(
                color = icoColor,
                radius = r,
                center = Offset(size.width * 0.44f, size.height * 0.44f),
                style = Stroke(width = 1.4f),
            )
            drawLine(
                icoColor,
                Offset(size.width * 0.66f, size.height * 0.66f),
                Offset(size.width * 0.94f, size.height * 0.94f),
                strokeWidth = 1.4f,
                cap = StrokeCap.Round,
            )
        }
        Spacer(Modifier.width(7.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, fontSize = 11.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value,
                onValueChange = onValue,
                singleLine = true,
                textStyle = TextStyle(fontSize = 11.5.sp, color = KbTextMain),
                cursorBrush = SolidColor(KbPrimary),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            )
        }
        if (value.isNotEmpty()) {
            Text(
                "×",
                fontSize = 14.sp,
                color = KbTextSub,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onValue("") }
                    .padding(start = 5.dp, end = 1.dp),
            )
        }
    }
}

@Composable
internal fun SortChip(label: String, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        label,
        fontSize = 10.5.sp,
        color = if (sel || hovered) KbPrimary else KbTextSub,
        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (sel) KbSidebarSelected else if (hovered) KbHoverBg else Color.Transparent)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

@Composable
private fun ModeChip(label: String, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        label,
        fontSize = 11.sp,
        color = if (sel) Color.White else if (hovered) KbPrimary else KbTextSub,
        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (sel) KbPrimary else if (hovered) KbAccentSoft else Color.Transparent)
            .border(1.dp, if (sel) KbPrimary else if (hovered) KbCardBorderHover else KbBorder, RoundedCornerShape(6.dp))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun FilesPanel(
    session: Session,
    onWebViewActiveChange: (Boolean) -> Unit = {},
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val awtFrame = LocalAwtWindow.current as? Frame
    val cachedFiles = remember(session.server, session.token) { SwrCache.get<List<FileItem>>(session, "files") }
    var files by remember(session.server, session.token) { mutableStateOf(cachedFiles ?: emptyList()) }
    var loading by remember(session.server, session.token) { mutableStateOf(cachedFiles == null) }
    var error by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var uploading by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var pendingDel by remember { mutableStateOf<Long?>(null) }
    // 右侧预览选中项 + 列表可收起进入全宽预览
    var sel by remember(session.server, session.token) { mutableStateOf<FileItem?>(null) }
    var listCollapsed by remember { mutableStateOf(false) }
    var copiedId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(copiedId) {
        if (copiedId != null) {
            delay(1600)
            copiedId = null
        }
    }
    LaunchedEffect(sel) {
        if (sel == null) listCollapsed = false
        val usesWebView = sel != null && !isImageFile(sel!!)
        onWebViewActiveChange(usesWebView)
    }
    DisposableEffect(Unit) {
        onDispose { onWebViewActiveChange(false) }
    }
    var fileQ by remember(session.server, session.token) { mutableStateOf("") }
    var fileKind by remember(session.server, session.token) { mutableStateOf("all") }
    val filteredFiles = remember(files, fileQ, fileKind) {
        val kw = fileQ.trim().lowercase()
        files.filter { f ->
            val okKw = kw.isEmpty() || f.name.lowercase().contains(kw)
            val ct = f.contentType.orEmpty().lowercase()
            val ext = f.name.substringAfterLast('.', "").lowercase()
            val okKind = when (fileKind) {
                "img" -> ct.startsWith("image/") || ext in FILE_IMG_EXTS
                "pdf" -> ct == "application/pdf" || ext == "pdf"
                "media" -> ct.startsWith("audio/") || ct.startsWith("video/") || ext in FILE_MEDIA_EXTS
                else -> true
            }
            okKw && okKind
        }
    }
    val totalFileBytes = remember(filteredFiles) { filteredFiles.sumOf { it.size ?: 0L } }

    LaunchedEffect(session.server, session.token, refresh) {
        loading = files.isEmpty()
        error = null
        try {
            files = api.myFiles(session.token)
            SwrCache.put(session, "files", files)
        } catch (e: Exception) {
            if (!e.canceled() && files.isEmpty()) error = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    // 上传：系统文件选择器（模态）→ multipart POST /api/files/mine
    fun pickAndUpload() {
        val frame = awtFrame ?: run { msg = "无法打开文件选择器"; return }
        val fd = FileDialog(frame, "选择要上传的文件", FileDialog.LOAD)
        fd.isMultipleMode = false
        fd.isVisible = true
        val f = fd.files.firstOrNull() ?: return
        // 后端只收图片 / 音频 / 视频 / PDF（FileService.ALLOWED + 魔数嗅探），
        // 这里先按扩展名拦一道并直接给出 MIME：guessContentTypeFromName 对部分扩展名会返回空，
        // 落成 octet-stream 会被后端拒，用户只看到一句莫名其妙的失败。
        val ext = f.extension.lowercase()
        val mime = UPLOAD_EXT_MIME[ext]
        if (mime == null) {
            msg = "仅支持图片 / 音频 / 视频 / PDF（单个 ≤ 50MB）"
            return
        }
        uploading = true
        msg = ""
        scope.launch {
            try {
                api.uploadMyFile(session.token, f, mime)
                msg = "上传成功：${f.name}"
                refresh++
            } catch (e: Exception) {
                if (!e.canceled()) msg = e.message ?: "上传失败"
            } finally {
                uploading = false
            }
        }
    }

    fun copyFileUrl(f: FileItem) {
        val full = if (f.url.startsWith("http")) f.url else session.server.trimEnd('/') + f.url
        if (copyToSystemClipboard(full)) {
            copiedId = f.id
            msg = "已复制文件链接：${f.name}"
        } else {
            msg = "复制链接失败"
        }
    }

    fun requestDeleteFile(f: FileItem) {
        if (pendingDel == f.id) {
            pendingDel = null
            scope.launch {
                runCatching { api.deleteMyFile(session.token, f.id) }
                    .onSuccess {
                        if (sel?.id == f.id) sel = null
                        msg = "已删除：${f.name}"
                        refresh++
                    }
                    .onFailure { msg = it.message ?: "删除失败" }
            }
        } else {
            pendingDel = f.id
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (files.isEmpty()) "全部文件" else "共 ${filteredFiles.size} 个 · ${fmtMb(totalFileBytes)}",
                fontSize = 11.5.sp,
                color = KbTextSub,
            )
            Spacer(Modifier.weight(1f))
            SearchBox(fileQ, { fileQ = it }, Modifier.width(210.dp), placeholder = "按文件名筛选")
            KbPrimaryAction(if (uploading) "上传中…" else "+ 上传") {
                if (!uploading) pickAndUpload()
            }
            KbGhostAction("刷新") { refresh++ }
        }
        Row(
            Modifier.fillMaxWidth().background(KbRailBg).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QuietCatPill("全部", fileKind == "all") { fileKind = "all" }
            QuietCatPill("图片", fileKind == "img") { fileKind = "img" }
            QuietCatPill("PDF", fileKind == "pdf") { fileKind = "pdf" }
            QuietCatPill("音视频", fileKind == "media") { fileKind = "media" }
            Spacer(Modifier.weight(1f))
            if (msg.isNotEmpty()) {
                Text(
                    msg, fontSize = 11.sp, color = KbPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 360.dp),
                )
            }
        }
        HorizontalDivider()
        Row(Modifier.weight(1f)) {
            // 左：文件列表（点一下即选中并在右侧预览；支持全宽预览时收起）
            if (!listCollapsed) {
                Column(Modifier.width(310.dp).fillMaxHeight()) {
                    Box(Modifier.weight(1f)) {
                        when {
                            loading -> KbSkeletonList(rows = 5)
                            error != null -> Column(
                                Modifier.fillMaxSize().padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(error ?: "", fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(8.dp))
                                TextButton(onClick = { refresh++ }) { Text("重试", fontSize = 12.sp) }
                            }
                            files.isEmpty() -> KbEmptyState(MenuKind.FILES, "暂无文件", "上传的图片、PDF 与音视频会出现在这里")
                            filteredFiles.isEmpty() -> PanelHint("没有匹配的文件")
                            else -> {
                                val filesListState = rememberLazyListState()
                                Box(Modifier.fillMaxSize()) {
                                    LazyColumn(
                                        Modifier.fillMaxSize().padding(end = 8.dp),
                                        state = filesListState,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        items(filteredFiles, key = { it.id }) { f ->
                                            FileRow(
                                                f = f,
                                                selected = sel?.id == f.id,
                                                copied = copiedId == f.id,
                                                confirming = pendingDel == f.id,
                                                onSelect = { sel = f; pendingDel = null },
                                                onCopy = { copyFileUrl(f) },
                                                onDelete = { requestDeleteFile(f) },
                                            )
                                        }
                                    }
                                    VerticalScrollbar(
                                        adapter = rememberScrollbarAdapter(filesListState),
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .fillMaxHeight()
                                            .padding(end = 2.dp, top = 4.dp, bottom = 4.dp),
                                        style = defaultScrollbarStyle().copy(
                                            thickness = 5.dp,
                                            unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.30f),
                                            hoverColor = Color(0xFF475569).copy(alpha = 0.60f),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
            }
            // 右：预览（含专属文件顶栏：文件名/类型/大小 + 全宽切换/复制链接/浏览器打开/删除）
            Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFF8FAFC))) {
                val cur = sel
                if (cur == null) {
                    KbEmptyState(
                        MenuKind.FILES,
                        "选择左侧文件查看预览",
                        "图片支持点击放大灯箱预览，PDF 与音视频支持原生内嵌查看",
                    )
                } else {
                    val badge = fileTypeBadge(cur)
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Color.White)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KbGhostAction(if (listCollapsed) "» 展开列表" else "« 全宽预览") {
                                listCollapsed = !listCollapsed
                            }
                            Box(Modifier.width(1.dp).height(16.dp).background(KbBorder))
                            KbTag(badge.first, badge.third)
                            SelectionContainer(Modifier.weight(1f)) {
                                Column {
                                    Text(
                                        cur.name.ifBlank { "（未命名文件）" },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = KbTextMain,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        listOfNotNull(
                                            humanSize(cur.size).takeIf { it.isNotBlank() },
                                            fmtTime(cur.createdAt).takeIf { it.isNotBlank() },
                                        ).joinToString(" · "),
                                        fontSize = 10.5.sp,
                                        color = KbTextSub,
                                        maxLines = 1,
                                    )
                                }
                            }
                            KbGhostAction(if (copiedId == cur.id) "已复制 ✓" else "复制链接") {
                                copyFileUrl(cur)
                            }
                            KbGhostAction("浏览器打开") { openInBrowser(session.server, cur.url) }
                            TextButton(
                                onClick = { requestDeleteFile(cur) },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text(
                                    if (pendingDel == cur.id) "确认删除?" else "删除",
                                    fontSize = 11.5.sp,
                                    color = if (pendingDel == cur.id) Color(0xFFDC2626) else KbTextSub,
                                )
                            }
                        }
                        HorizontalDivider()
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            FilePreview(session, cur)
                        }
                    }
                }
            }
        }
    }
}

private fun fileTypeBadge(f: FileItem): Triple<String, Pair<Color, Color>, KbTone> {
    val ct = f.contentType.orEmpty().lowercase()
    val ext = f.name.substringAfterLast('.', "").lowercase()
    return when {
        ct.startsWith("image/") || ext in FILE_IMG_EXTS -> Triple(ext.uppercase().ifBlank { "IMG" }, KbTileBlue, KbTone.Primary)
        ct == "application/pdf" || ext == "pdf" -> Triple("PDF", KbTileRose, KbTone.Danger)
        ct.startsWith("video/") || ext in setOf("mp4", "webm", "mov") -> Triple(ext.uppercase().ifBlank { "MP4" }, KbTileTeal, KbTone.Success)
        ct.startsWith("audio/") || ext in setOf("mp3", "wav", "ogg", "m4a", "flac", "aac") -> Triple(ext.uppercase().ifBlank { "AUDIO" }, KbTileViolet, KbTone.Primary)
        else -> Triple(ext.uppercase().ifBlank { "FILE" }, KbTileAmber, KbTone.Warning)
    }
}

@Composable
private fun FileRow(
    f: FileItem,
    selected: Boolean = false,
    copied: Boolean = false,
    confirming: Boolean = false,
    onSelect: () -> Unit = {},
    onCopy: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val badge = remember(f.id, f.name, f.contentType) { fileTypeBadge(f) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(
                when {
                    selected -> KbSidebarSelected
                    hovered -> KbHoverBg
                    else -> Color.Transparent
                }
            )
            .border(
                width = 1.dp,
                color = if (selected) KbPrimary.copy(alpha = 0.25f) else Color.Transparent,
                shape = RoundedCornerShape(9.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(KbIconGradient(badge.second.first, badge.second.second)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                badge.first.take(3),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                f.name.ifBlank { "（未命名）" },
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = KbTextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                listOfNotNull(
                    humanSize(f.size).takeIf { it.isNotBlank() },
                    fmtTime(f.createdAt).takeIf { it.isNotBlank() },
                ).joinToString(" · "),
                fontSize = 10.5.sp,
                color = KbTextSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hovered || selected || copied || confirming) {
            TextButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 5.dp)) {
                Text(
                    if (copied) "已复制" else "链接",
                    fontSize = 10.5.sp,
                    color = if (copied) KbTileGreen.second else KbPrimary,
                )
            }
            TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 5.dp)) {
                Text(
                    if (confirming) "确认?" else "删",
                    fontSize = 10.5.sp,
                    color = if (confirming) Color(0xFFDC2626) else KbTextSub,
                )
            }
        }
    }
}

private val BLANK_READER =
    "<html><head><meta charset=\"utf-8\"><style>html,body{margin:0;background:#fff}</style></head><body></body></html>"

/** 上传白名单：扩展名 → MIME（与后端 FileService.ALLOWED 对齐，兼做本地拦截与类型推断） */
private val UPLOAD_EXT_MIME = mapOf(
    "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif",
    "webp" to "image/webp", "bmp" to "image/bmp",
    "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg", "m4a" to "audio/mp4",
    "flac" to "audio/flac", "aac" to "audio/aac",
    "mp4" to "video/mp4", "webm" to "video/webm",
    "pdf" to "application/pdf",
)

/** 预览判定：图片原生渲染更清晰，其余（PDF / 文本 / 压缩包）交给 WebView 或系统 */
private fun isImageFile(f: FileItem): Boolean {
    val ct = f.contentType.orEmpty().lowercase()
    if (ct.startsWith("image/")) return true
    val ext = f.name.substringAfterLast('.', "").lowercase()
    return ext in FILE_IMG_EXTS
}

@Composable
private fun FilePreview(session: Session, f: FileItem) {
    if (isImageFile(f)) {
        var lightboxImg by remember(f.id) { mutableStateOf<Pair<ImageBitmap, String>?>(null) }
        DocImage(
            src = f.url,
            server = session.server,
            modifier = Modifier.fillMaxSize().padding(12.dp),
            onImageClick = { bmp, url -> lightboxImg = bmp to url },
        )
        lightboxImg?.let { (bmp, url) ->
            DocImageLightbox(bitmap = bmp, url = url, onDismiss = { lightboxImg = null })
        }
    } else {
        val full = session.server.trimEnd('/') + f.url
        val st = remember(full) {
            WebViewState(WebContent.Url(full)).apply {
                webSettings.backgroundColor = Color.White
                webSettings.desktopWebSettings.transparent = false
            }
        }
        WebView(
            state = st,
            modifier = Modifier.fillMaxSize().background(Color.White),
            onCreated = { panel: io.github.kdroidfilter.webview.wry.WryWebViewPanel ->
                panel.background = java.awt.Color.WHITE
                panel.isOpaque = true
            },
        )
    }
}

/** "2026-08-14T12:34:56" → "2026-08-14 12:34" */
private fun fmtTime(raw: String): String = raw.replace("T", " ").take(16)

private fun humanSize(bytes: Long?): String {
    val b = bytes ?: return ""
    if (b < 1024) return "$b B"
    val kb = b / 1024.0
    // Locale.ROOT：默认 locale 会把小数点写成逗号（德语 "12,3 MB"），各处展示口径不一致
    if (kb < 1024) return String.format(java.util.Locale.ROOT, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(java.util.Locale.ROOT, "%.1f MB", mb)
    return String.format(java.util.Locale.ROOT, "%.2f GB", mb / 1024.0)
}

internal fun openInBrowser(server: String, url: String) {
    val full = when {
        url.startsWith("http://") || url.startsWith("https://") -> url
        else -> server.trimEnd('/') + (if (url.startsWith("/")) url else "/$url")
    }
    runCatching { java.awt.Desktop.getDesktop().browse(URI(full)) }
}

private const val WV2_KEY = "{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}"

/** 检测系统 WebView2 运行时（Evergreen，查注册表 pv 值），Windows Server 不一定自带。 */
/** WebView2 运行时检测（共享文档内嵌编辑器也用它做前置判断，故 internal） */
internal fun hasWebView2Runtime(): Boolean {
    val roots = listOf(
        "HKLM\\SOFTWARE\\WOW6432Node\\Microsoft\\EdgeUpdate\\Clients\\$WV2_KEY",
        "HKLM\\SOFTWARE\\Microsoft\\EdgeUpdate\\Clients\\$WV2_KEY",
        "HKCU\\Software\\Microsoft\\EdgeUpdate\\Clients\\$WV2_KEY",
    )
    for (root in roots) {
        val out = runCatching {
            ProcessBuilder("reg", "query", root, "/v", "pv")
                .redirectErrorStream(true)
                .start().inputStream.readBytes().toString(Charsets.UTF_8)
        }.getOrNull() ?: continue
        val v = Regex("pv\\s+REG_SZ\\s+(\\S+)").find(out)?.groupValues?.get(1)
        if (!v.isNullOrBlank() && v != "0.0.0.0") return true
    }
    return false
}

/**
 * 菜单双色实心圆角图标（WPS / 飞书风格：纯白主体 + 半透明次层 + 镂空负形）。
 * 配合侧栏彩色渐变圆角瓦片，告别原先 1.8px 细线多边形在小尺寸下的生硬线条感。
 */
@Composable
fun MenuGlyph(kind: MenuKind, tint: Color, modifier: Modifier, secondary: Color = tint.copy(alpha = 0.48f)) {
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val u = size.width / 24f
        fun cutLine(x1: Float, y1: Float, x2: Float, y2: Float, w: Float = 1.9f) =
            drawLine(Color.Black, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w * u, StrokeCap.Round, blendMode = BlendMode.Clear)
        fun cutCircle(cx: Float, cy: Float, r: Float) =
            drawCircle(Color.Black, r * u, Offset(cx * u, cy * u), blendMode = BlendMode.Clear)
        fun cutRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float) =
            drawRoundRect(Color.Black, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u), blendMode = BlendMode.Clear)

        when (kind) {
            MenuKind.HOME -> {
                // 实心圆润小屋 + 镂空拱门
                val house = Path().apply {
                    moveTo(11.1f * u, 3.8f * u)
                    quadraticTo(12f * u, 3.1f * u, 12.9f * u, 3.8f * u)
                    lineTo(20.5f * u, 10.1f * u)
                    quadraticTo(21.2f * u, 10.8f * u, 20.6f * u, 11.7f * u)
                    lineTo(19f * u, 11.7f * u)
                    lineTo(19f * u, 18.6f * u)
                    quadraticTo(19f * u, 20.2f * u, 17.4f * u, 20.2f * u)
                    lineTo(6.6f * u, 20.2f * u)
                    quadraticTo(5f * u, 20.2f * u, 5f * u, 18.6f * u)
                    lineTo(5f * u, 11.7f * u)
                    lineTo(3.4f * u, 11.7f * u)
                    quadraticTo(2.8f * u, 10.8f * u, 3.5f * u, 10.1f * u)
                    close()
                }
                drawPath(house, tint)
                cutRoundRect(9.8f, 13.4f, 4.4f, 7.2f, 2.2f)
            }
            MenuKind.DOCS -> {
                // 实心圆角文档页 + 三条清爽镂空文字条
                drawRoundRect(tint, Offset(5f * u, 3.2f * u), Size(14f * u, 17.6f * u), CornerRadius(3.2f * u))
                cutLine(8.6f, 8.6f, 15.4f, 8.6f, 1.7f)
                cutLine(8.6f, 12.2f, 15.4f, 12.2f, 1.7f)
                cutLine(8.6f, 15.8f, 12.8f, 15.8f, 1.7f)
            }
            MenuKind.SHARES -> {
                // 双层叠页（后页半透明 + 前页纯白实心）
                drawRoundRect(secondary, Offset(8.6f * u, 3.2f * u), Size(11.6f * u, 14.2f * u), CornerRadius(2.8f * u))
                drawRoundRect(tint, Offset(3.8f * u, 6.6f * u), Size(11.6f * u, 14.2f * u), CornerRadius(2.8f * u))
                cutLine(6.8f, 11.6f, 12.4f, 11.6f, 1.6f)
                cutLine(6.8f, 15.2f, 11f, 15.2f, 1.6f)
            }
            MenuKind.COURSES -> {
                // 双色实心展开书本（左页纯白，右页柔和半透明）
                val leftPage = Path().apply {
                    moveTo(11.5f * u, 6.2f * u)
                    cubicTo(9.2f * u, 4.9f * u, 5.8f * u, 4.8f * u, 3.8f * u, 5.6f * u)
                    quadraticTo(3.2f * u, 5.9f * u, 3.2f * u, 6.7f * u)
                    lineTo(3.2f * u, 17.4f * u)
                    quadraticTo(3.2f * u, 18.2f * u, 4f * u, 18.1f * u)
                    cubicTo(6.2f * u, 17.5f * u, 9.2f * u, 17.7f * u, 11.5f * u, 19.2f * u)
                    close()
                }
                val rightPage = Path().apply {
                    moveTo(12.5f * u, 6.2f * u)
                    cubicTo(14.8f * u, 4.9f * u, 18.2f * u, 4.8f * u, 20.2f * u, 5.6f * u)
                    quadraticTo(20.8f * u, 5.9f * u, 20.8f * u, 6.7f * u)
                    lineTo(20.8f * u, 17.4f * u)
                    quadraticTo(20.8f * u, 18.2f * u, 20f * u, 18.1f * u)
                    cubicTo(17.8f * u, 17.5f * u, 14.8f * u, 17.7f * u, 12.5f * u, 19.2f * u)
                    close()
                }
                drawPath(leftPage, tint)
                drawPath(rightPage, tint.copy(alpha = 0.72f))
            }
            MenuKind.EXAMS -> {
                // 实心考试题板 + 顶部书夹 + 镂空对勾
                drawRoundRect(tint, Offset(4.8f * u, 4.8f * u), Size(14.4f * u, 16f * u), CornerRadius(3f * u))
                drawRoundRect(tint.copy(alpha = 0.65f), Offset(8.6f * u, 2.8f * u), Size(6.8f * u, 3.2f * u), CornerRadius(1.6f * u))
                val tick = Path().apply {
                    moveTo(8.5f * u, 12.8f * u)
                    lineTo(11f * u, 15.3f * u)
                    lineTo(15.8f * u, 10.3f * u)
                }
                drawPath(tick, Color.Black, style = Stroke(2.1f * u, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Clear)
            }
            MenuKind.FAVORITES -> {
                // 实心圆润五角星（比细线书签更醒目柔和）
                drawPath(starPath(12f * u, 12.2f * u, 8.4f * u, 3.8f * u), tint)
            }
            MenuKind.RANKING -> {
                // 三根实心圆角柱（错落领奖台，深浅层次分明）
                drawRoundRect(tint.copy(alpha = 0.66f), Offset(3.8f * u, 11.4f * u), Size(4.6f * u, 8.8f * u), CornerRadius(2f * u))
                drawRoundRect(tint, Offset(9.7f * u, 5.2f * u), Size(4.6f * u, 15f * u), CornerRadius(2f * u))
                drawRoundRect(tint.copy(alpha = 0.82f), Offset(15.6f * u, 8.6f * u), Size(4.6f * u, 11.6f * u), CornerRadius(2f * u))
            }
            MenuKind.BADGES -> {
                // 双色实心奖章（半透明飘带 + 实心圆章 + 镂空五星）
                val leftRib = Path().apply {
                    moveTo(7.4f * u, 13.5f * u); lineTo(5.6f * u, 20.6f * u)
                    lineTo(8.8f * u, 19.2f * u); lineTo(11f * u, 20.6f * u); lineTo(11.4f * u, 14.2f * u); close()
                }
                val rightRib = Path().apply {
                    moveTo(16.6f * u, 13.5f * u); lineTo(18.4f * u, 20.6f * u)
                    lineTo(15.2f * u, 19.2f * u); lineTo(13f * u, 20.6f * u); lineTo(12.6f * u, 14.2f * u); close()
                }
                drawPath(leftRib, secondary)
                drawPath(rightRib, secondary)
                drawCircle(tint, 6.4f * u, Offset(12f * u, 9.8f * u))
                drawPath(starPath(12f * u, 9.8f * u, 3.4f * u, 1.5f * u), Color.Black, blendMode = BlendMode.Clear)
            }
            MenuKind.POINTS -> {
                // 实心积分金币 + 居中镂空菱形高光
                drawCircle(tint, 8.2f * u, Offset(12f * u, 12f * u))
                val diamond = Path().apply {
                    moveTo(12f * u, 7.6f * u); lineTo(15.6f * u, 12f * u)
                    lineTo(12f * u, 16.4f * u); lineTo(8.4f * u, 12f * u); close()
                }
                drawPath(diamond, Color.Black, blendMode = BlendMode.Clear)
            }
            MenuKind.DM -> {
                // 双层错落圆润气泡（后气泡半透明 + 前气泡纯白实心 + 两点镂空）
                drawRoundRect(secondary, Offset(9.2f * u, 8.8f * u), Size(11.4f * u, 8.8f * u), CornerRadius(3.8f * u))
                val backTail = Path().apply {
                    moveTo(16.2f * u, 17f * u); lineTo(19.2f * u, 19.8f * u); lineTo(18.6f * u, 16.4f * u); close()
                }
                drawPath(backTail, secondary)
                drawRoundRect(tint, Offset(3.4f * u, 4.6f * u), Size(12.2f * u, 9.4f * u), CornerRadius(4f * u))
                val frontTail = Path().apply {
                    moveTo(6.2f * u, 13.4f * u); lineTo(4.6f * u, 16.6f * u); lineTo(9f * u, 13.8f * u); close()
                }
                drawPath(frontTail, tint)
                cutCircle(7.6f, 9.3f, 1.15f)
                cutCircle(11.4f, 9.3f, 1.15f)
            }
            MenuKind.CARDS -> {
                // 双层闪卡（底卡半透明错位 + 主卡纯白圆角 + 镂空卡面）
                drawRoundRect(secondary, Offset(7.8f * u, 3.8f * u), Size(12.2f * u, 13.6f * u), CornerRadius(3f * u))
                drawRoundRect(tint, Offset(4f * u, 6.8f * u), Size(12.4f * u, 13.6f * u), CornerRadius(3f * u))
                cutLine(7.2f, 11.4f, 13.2f, 11.4f, 1.8f)
                cutLine(7.2f, 15.2f, 11.4f, 15.2f, 1.6f)
            }
            MenuKind.CHAT -> {
                // 实心圆润 AI 对话气泡 + 居中镂空四角星芒
                drawRoundRect(tint, Offset(3.4f * u, 4.2f * u), Size(17.2f * u, 13f * u), CornerRadius(4.6f * u))
                val tail = Path().apply {
                    moveTo(7.4f * u, 16.6f * u); lineTo(5.2f * u, 20.2f * u); lineTo(11.2f * u, 17f * u); close()
                }
                drawPath(tail, tint)
                val spark = Path().apply {
                    val cx = 12f * u; val cy = 10.7f * u
                    moveTo(cx, cy - 4.1f * u)
                    quadraticTo(cx + 0.7f * u, cy - 0.7f * u, cx + 4.1f * u, cy)
                    quadraticTo(cx + 0.7f * u, cy + 0.7f * u, cx, cy + 4.1f * u)
                    quadraticTo(cx - 0.7f * u, cy + 0.7f * u, cx - 4.1f * u, cy)
                    quadraticTo(cx - 0.7f * u, cy - 0.7f * u, cx, cy - 4.1f * u)
                    close()
                }
                drawPath(spark, Color.Black, blendMode = BlendMode.Clear)
            }
            MenuKind.FILES -> {
                // 双色实心文件夹（后耳半透明 + 主体纯白圆角）
                val tab = Path().apply {
                    moveTo(3.6f * u, 7.6f * u)
                    quadraticTo(3.6f * u, 5.2f * u, 6f * u, 5.2f * u)
                    lineTo(9.8f * u, 5.2f * u)
                    lineTo(11.8f * u, 7.6f * u)
                    lineTo(18.6f * u, 7.6f * u)
                    quadraticTo(20.4f * u, 7.6f * u, 20.4f * u, 9.4f * u)
                    lineTo(20.4f * u, 12f * u); lineTo(3.6f * u, 12f * u); close()
                }
                drawPath(tab, secondary)
                drawRoundRect(tint, Offset(3.4f * u, 8.6f * u), Size(17.2f * u, 10.6f * u), CornerRadius(3f * u))
            }
            MenuKind.MAIL -> {
                // 实心圆角信封 + 流畅镂空 V 形折痕
                drawRoundRect(tint, Offset(3.4f * u, 5.6f * u), Size(17.2f * u, 12.8f * u), CornerRadius(3f * u))
                val flap = Path().apply {
                    moveTo(5.4f * u, 8.2f * u)
                    lineTo(12f * u, 13f * u)
                    lineTo(18.6f * u, 8.2f * u)
                }
                drawPath(flap, Color.Black, style = Stroke(1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Clear)
            }
            MenuKind.NOTIFICATIONS -> {
                // 圆润实心铃铛（贝塞尔弧形钟罩 + 半透明底部铃舌）
                drawCircle(secondary, 2.2f * u, Offset(12f * u, 18.8f * u))
                val bell = Path().apply {
                    moveTo(12f * u, 3.4f * u)
                    cubicTo(8.2f * u, 3.4f * u, 6.2f * u, 6.2f * u, 6.2f * u, 10.2f * u)
                    lineTo(6.2f * u, 13.8f * u)
                    quadraticTo(6.2f * u, 15.2f * u, 4.6f * u, 16.2f * u)
                    quadraticTo(4.1f * u, 17.2f * u, 5.2f * u, 17.4f * u)
                    lineTo(18.8f * u, 17.4f * u)
                    quadraticTo(19.9f * u, 17.2f * u, 19.4f * u, 16.2f * u)
                    quadraticTo(17.8f * u, 15.2f * u, 17.8f * u, 13.8f * u)
                    lineTo(17.8f * u, 10.2f * u)
                    cubicTo(17.8f * u, 6.2f * u, 15.8f * u, 3.4f * u, 12f * u, 3.4f * u)
                    close()
                }
                drawPath(bell, tint)
            }
            MenuKind.SOFTWARE -> {
                // 2×2 圆角方块：应用/软件库意象
                val s = 6.6f * u
                val gap = 1.6f * u
                // 整体居中：2s+gap = 14.8u，起点应为 (24-14.8)/2 = 4.6u（原来 3.4u 会明显偏左上）
                val o = 4.6f * u
                for (r in 0..1) for (c in 0..1) {
                    drawRoundRect(tint, Offset(o + c * (s + gap), o + r * (s + gap)), Size(s, s), CornerRadius(1.9f * u))
                }
            }
            MenuKind.ADMIN -> {
                // 饱满实心 8 齿圆角齿轮 + 居中镂空轴孔（彻底告别断开的蜘蛛腿线）
                val cx = 12f * u; val cy = 12f * u
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val tx = cx + (7.2f * u * kotlin.math.cos(a)).toFloat()
                    val ty = cy + (7.2f * u * kotlin.math.sin(a)).toFloat()
                    drawCircle(tint, 2.35f * u, Offset(tx, ty))
                }
                drawCircle(tint, 6.2f * u, Offset(cx, cy))
                cutCircle(12f, 12f, 2.7f)
            }
            MenuKind.SETTINGS -> {
                // 三道柔和滑轨 + 纯白实心滑钮（滑钮外圈镂空，轨线不再贯穿圆心）
                val tracks = listOf(7f to 15f, 12f to 9f, 17f to 15.5f)
                for ((y, kx) in tracks) {
                    drawLine(secondary, Offset(4.2f * u, y * u), Offset(19.8f * u, y * u), 2.1f * u, StrokeCap.Round)
                    cutCircle(kx, y, 3.1f)
                    drawCircle(tint, 2.2f * u, Offset(kx * u, y * u))
                }
            }
        }
    }
}

/** 侧栏品牌小图标（双色叠书圆角徽标） */
@Composable
private fun BrandGlyphMini(tint: Color, modifier: Modifier) {
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val u = size.width / 24f
        drawRoundRect(tint.copy(alpha = 0.5f), Offset(4.5f * u, 3.8f * u), Size(13f * u, 15.4f * u), CornerRadius(3f * u))
        drawRoundRect(tint, Offset(7.2f * u, 5.4f * u), Size(12.6f * u, 15.4f * u), CornerRadius(3f * u))
        drawLine(Color.Black, Offset(10.5f * u, 10.6f * u), Offset(16.6f * u, 10.6f * u), 1.8f * u, StrokeCap.Round, blendMode = BlendMode.Clear)
        drawLine(Color.Black, Offset(10.5f * u, 14.4f * u), Offset(14.8f * u, 14.4f * u), 1.8f * u, StrokeCap.Round, blendMode = BlendMode.Clear)
    }
}

/** 字节 → MB 文本（应用内更新下载进度用） */
private fun fmtMb(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(java.util.Locale.ROOT, "%.1f MB", mb)
}

/** 五角星路径：cx/cy 为中心，outer/inner 为外/内半径（调用方已乘绘图缩放 u）。收藏图标与徽章镂空共用。 */
private fun starPath(cx: Float, cy: Float, outer: Float, inner: Float): Path {
    val p = Path()
    for (i in 0 until 10) {
        val a = Math.toRadians(-90.0 + i * 36.0)
        val r = if (i % 2 == 0) outer else inner
        val x = cx + (r * kotlin.math.cos(a)).toFloat()
        val y = cy + (r * kotlin.math.sin(a)).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

private data class FavSnap(
    val rows: List<DocSummary>,
    val groups: List<Pair<String, Int>>,
    val groupMap: Map<Long, String>,
)

/** 我的收藏 & 我的摘录 & 浏览历史：收藏（GET /api/favorites/mine）+ 文档摘录（GET /api/doc-shares/annotations/mine）+ 本机浏览历史 */
@Composable
private fun FavoritesPanel(
    session: Session,
    onOpenDoc: (Long) -> Unit,
    onOpenSharedDoc: (Long, Long) -> Unit = { _, _ -> },
) {
    val api = remember(session) { ApiClient(session.server) }
    val studyClient = remember(session) { StudySelfClient(session.server) }
    val scope = rememberCoroutineScope()
    var favSubTab by remember(session.server, session.token) { mutableStateOf("favs") }
    val cachedFav = remember(session.server, session.token) { SwrCache.get<FavSnap>(session, "favs") }
    var rows by remember(session.server, session.token) { mutableStateOf(cachedFav?.rows ?: emptyList()) }
    var loading by remember(session.server, session.token) { mutableStateOf(cachedFav == null) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var busyId by remember { mutableStateOf<Long?>(null) }
    // 单条操作（取消收藏）失败只提示这一行，不能写进 err——err 一非空整个列表就被「加载失败」替掉
    var actErr by remember { mutableStateOf<String?>(null) }
    var q by remember(session.server, session.token) { mutableStateOf("") }
    var favOrder by remember(session.server, session.token) { mutableStateOf("time") }
    var groups by remember(session.server, session.token) { mutableStateOf(cachedFav?.groups ?: emptyList()) }
    var groupMap by remember(session.server, session.token) { mutableStateOf(cachedFav?.groupMap ?: emptyMap()) }
    var activeGroup by remember(session.server, session.token) { mutableStateOf("") }   // "" = 全部；GROUP_NONE = 未分组
    var groupDlgFor by remember { mutableStateOf<DocSummary?>(null) }
    var groupInput by remember { mutableStateOf("") }
    var groupBusy by remember { mutableStateOf(false) }
    val shown = remember(rows, q, favOrder, activeGroup, groupMap) {
        val kw = q.trim()
        var list = if (kw.isEmpty()) rows else rows.filter {
            it.title.contains(kw, ignoreCase = true) ||
                it.snippet.orEmpty().contains(kw, ignoreCase = true) ||
                it.category.orEmpty().contains(kw, ignoreCase = true)
        }
        if (activeGroup.isNotEmpty()) {
            list = if (activeGroup == GROUP_NONE) list.filter { groupMap[it.id].isNullOrBlank() }
            else list.filter { groupMap[it.id] == activeGroup }
        }
        when (favOrder) {
            "title" -> list.sortedBy { it.title.lowercase() }
            "views" -> list.sortedByDescending { it.views }
            else -> list.sortedByDescending { it.updatedAt }
        }
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = rows.isEmpty()
        err = null
        actErr = null
        try {
            // 三个接口互不依赖：并发拉取（少等 2 个 RTT）
            val rowsJob = async { api.favoriteDocs(session.token) }
            val grpJob = async { runCatching { api.favoriteGroups(session.token) }.getOrDefault(emptyList()) }
            val mapJob = async { runCatching { api.favoriteGroupMap(session.token) }.getOrDefault(emptyMap()) }
            rows = rowsJob.await()
            groups = grpJob.await()
            groupMap = mapJob.await()
            SwrCache.put(session, "favs", FavSnap(rows, groups, groupMap))
            if (activeGroup.isNotEmpty() && activeGroup != GROUP_NONE &&
                groups.none { it.first == activeGroup }) activeGroup = ""
        } catch (e: Exception) {
            if (!e.canceled() && rows.isEmpty()) err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 20.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SortChip("我的收藏", favSubTab == "favs") { favSubTab = "favs" }
            SortChip("我的摘录", favSubTab == "notes") { favSubTab = "notes" }
            SortChip("浏览历史", favSubTab == "history") { favSubTab = "history" }
            if (favSubTab == "favs") {
                Spacer(Modifier.width(6.dp))
                Text("共 ${shown.size} 篇", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
                Spacer(Modifier.width(4.dp))
                SortChip("最近更新", favOrder == "time") { favOrder = "time" }
                SortChip("标题", favOrder == "title") { favOrder = "title" }
                SortChip("最热", favOrder == "views") { favOrder = "views" }
                Spacer(Modifier.weight(1f))
                SearchBox(q, { q = it }, Modifier.width(230.dp), placeholder = "搜索收藏标题 / 摘要 / 分类")
                KbGhostAction("刷新") { tick++ }
            }
        }
        HorizontalDivider()
        if (favSubTab == "notes") {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                DesktopMyAnnotationsBody(session = session, client = studyClient)
            }
            return
        }
        if (favSubTab == "history") {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                DesktopHistoryBody(
                    session = session,
                    onOpenArticle = onOpenDoc,
                    onOpenSharedDoc = onOpenSharedDoc,
                )
            }
            return
        }
        if (actErr != null) {
            Text(
                actErr.orEmpty(),
                fontSize = 11.5.sp,
                color = AdminErrRed,
                modifier = Modifier.fillMaxWidth().background(Color(0xFFFEF2F2)).padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        // 分组筛选条：沿用文章页 QuietCatPill 轻胶囊风格
        if (groups.isNotEmpty() || rows.any { !groupMap[it.id].isNullOrBlank() }) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(KbRailBg)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                QuietCatPill("全部", activeGroup.isEmpty()) { activeGroup = "" }
                QuietCatPill("未分组", activeGroup == GROUP_NONE) { activeGroup = GROUP_NONE }
                groups.forEach { (name, count) ->
                    QuietCatPill("$name $count", activeGroup == name) {
                        activeGroup = if (activeGroup == name) "" else name
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(KbBorder.copy(alpha = 0.7f)))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> Box(Modifier.padding(20.dp)) { KbSkeletonList(rows = 6) }
                err != null -> Column(
                    Modifier.fillMaxSize().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("收藏加载失败：${err ?: ""}", fontSize = 12.5.sp, color = KbTextSub, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { tick++ }) { Text("重试", fontSize = 12.sp) }
                }
                rows.isEmpty() -> KbEmptyState(MenuKind.FAVORITES, "还没有收藏文章", "打开任意文章点击「收藏」后会集中展示在这里")
                shown.isEmpty() -> KbEmptyState(MenuKind.FAVORITES, "没有匹配的收藏", "换个关键词或切换分组试试")
                else -> {
                    val favListState = rememberLazyListState()
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = favListState,
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(shown, key = { it.id }) { d ->
                                val favGroup = groupMap[d.id]?.takeIf { it.isNotBlank() }
                                val cat = d.category?.takeIf { it.isNotBlank() }
                                val snippet = d.snippet?.trim()?.takeIf { it.isNotEmpty() }
                                val cardSrc = remember { MutableInteractionSource() }
                                val cardHovered by cardSrc.collectIsHoveredAsState()
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Row(
                                        Modifier
                                            .widthIn(max = 920.dp)
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (cardHovered) Color(0xFFFAFBFD) else Color.White)
                                            .border(
                                                1.dp,
                                                if (cardHovered) KbCardBorderHover else KbBorder,
                                                RoundedCornerShape(12.dp),
                                            )
                                            .hoverable(cardSrc)
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .clickable { onOpenDoc(d.id) }
                                            .padding(horizontal = 18.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        SelectionContainer(Modifier.weight(1f)) {
                                            Column {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                ) {
                                                    if (favGroup != null) KbTag(favGroup, KbTone.Primary)
                                                    if (cat != null) KbTag(cat, KbTone.Neutral)
                                                    Text(
                                                        d.title.ifBlank { "（无标题）" },
                                                        fontSize = 14.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (cardHovered) KbPrimary else KbTextMain,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                }
                                                if (snippet != null) {
                                                    Spacer(Modifier.height(5.dp))
                                                    Text(
                                                        snippet,
                                                        fontSize = 12.sp,
                                                        lineHeight = 18.sp,
                                                        color = KbTextSub,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    listOfNotNull(
                                                        d.ownerName.takeIf { it.isNotBlank() },
                                                        fmtTime(d.updatedAt).takeIf { it.isNotBlank() },
                                                        if (d.views > 0) "${d.views} 浏览" else null,
                                                        if (d.likes > 0) "${d.likes} 赞" else null,
                                                    ).joinToString(" · ").ifBlank { "—" },
                                                    fontSize = 11.sp,
                                                    color = KbTextSub,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            KbGhostAction("打开") { onOpenDoc(d.id) }
                                            KbGhostAction(if (favGroup == null) "归组" else "改分组") {
                                                groupInput = groupMap[d.id].orEmpty()
                                                groupDlgFor = d
                                            }
                                            TextButton(
                                                enabled = busyId != d.id,
                                                onClick = {
                                                    busyId = d.id
                                                    scope.launch {
                                                        try {
                                                            api.unfavoriteDoc(session.token, d.id)
                                                            rows = rows.filterNot { it.id == d.id }
                                                            SwrCache.put(session, "favs", FavSnap(rows, groups, groupMap))
                                                            actErr = null
                                                        } catch (e: Exception) {
                                                            if (!e.canceled()) actErr = e.message ?: "取消收藏失败"
                                                        } finally {
                                                            busyId = null
                                                        }
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp),
                                            ) { Text("取消收藏", fontSize = 11.5.sp, color = Color(0xFFDC2626)) }
                                        }
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(favListState),
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .padding(end = 3.dp, top = 6.dp, bottom = 6.dp),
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

    // 归组对话框（使用原生 DialogWindow，避免被 WebView 遮挡且支持自由拖动）
    val dlgDoc = groupDlgFor
    if (dlgDoc != null) {
        val groupDlgState = androidx.compose.ui.window.rememberDialogState(
            position = androidx.compose.ui.window.WindowPosition(Alignment.Center),
            size = androidx.compose.ui.unit.DpSize(440.dp, 280.dp),
        )
        androidx.compose.ui.window.DialogWindow(
            onCloseRequest = { if (!groupBusy) groupDlgFor = null },
            state = groupDlgState,
            title = "归入分组",
            resizable = true,
            onPreviewKeyEvent = { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && !groupBusy) {
                    groupDlgFor = null
                    true
                } else false
            },
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .padding(20.dp),
            ) {
                Text("归入分组", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                Spacer(Modifier.height(4.dp))
                Text(
                    dlgDoc.title.ifBlank { "文档 #${dlgDoc.id}" },
                    fontSize = 11.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = groupInput, onValueChange = { groupInput = it },
                    placeholder = { Text("如「培训资料」，留空 = 移出分组", fontSize = 12.sp) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                // 已有分组一键复用，省得手打
                if (groups.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        groups.forEach { (name, _) ->
                            ModeChip(name, groupInput == name) { groupInput = name }
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { if (!groupBusy) groupDlgFor = null }) { Text("取消", fontSize = 11.sp) }
                    Spacer(Modifier.width(6.dp))
                    TextButton(enabled = !groupBusy, onClick = {
                        groupBusy = true
                        scope.launch {
                            try {
                                val g = groupInput.trim()
                                api.setFavoriteGroup(session.token, dlgDoc.id, g)
                                groupMap = if (g.isEmpty()) groupMap - dlgDoc.id else groupMap + (dlgDoc.id to g)
                                groups = runCatching { api.favoriteGroups(session.token) }.getOrDefault(groups)
                                SwrCache.put(session, "favs", FavSnap(rows, groups, groupMap))
                                actErr = null
                                groupDlgFor = null
                            } catch (e: Exception) {
                                if (!e.canceled()) actErr = e.message ?: "设置分组失败"
                            } finally {
                                groupBusy = false
                            }
                        }
                    }) { Text(if (groupBusy) "保存中…" else "保存", fontSize = 11.sp) }
                }
            }
        }
    }
}

/** 「未分组」在 chip 里的哨兵值：真实分组名不会以它开头 */
private const val GROUP_NONE = "\u0000none"

/** 后端只给 2 分钟撤回窗口；本地按同样的口径隐藏按钮（时间解析失败就不显示） */
private fun canRecall(createdAt: String): Boolean = try {
    java.time.LocalDateTime.parse(createdAt.take(19)).isAfter(java.time.LocalDateTime.now().minusMinutes(2))
} catch (e: Exception) { false }

/** 消息流签名：id + 类型 + 内容 + 已读，任一变化都要重绘（撤回会改 kind/content 但条数不变） */
private fun dmSig(list: List<ApiClient.DmMsg>): String =
    list.joinToString("|") { "${it.id}:${it.kind}:${it.read}:${it.content.hashCode()}" }

private val DM_EMOJI_RE = Regex("""\[\[(e|t):([A-Za-z0-9_-]+)]]""")

/** 将 [[t:1f604]] 转为真实 Unicode 表情字符，[[e:name]] 折叠为 [表情] 供列表预览或复制 */
private fun dmTwemojiToUnicode(code: String): String = runCatching {
    val sb = StringBuilder()
    code.split('-').forEach { hex ->
        val cp = hex.toIntOrNull(16) ?: return "[表情]"
        sb.append(Character.toChars(cp))
    }
    sb.toString().ifBlank { "[表情]" }
}.getOrDefault("[表情]")

private fun dmFoldEmoji(s: String): String = DM_EMOJI_RE.replace(s) { m ->
    if (m.groupValues[1] == "t") dmTwemojiToUnicode(m.groupValues[2]) else "[表情]"
}

private val dmImgHttp: java.net.http.HttpClient = java.net.http.HttpClient.newBuilder()
    .connectTimeout(java.time.Duration.ofSeconds(6))
    .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
    .build()

private val dmNetImgCache = java.util.Collections.synchronizedMap(
    object : LinkedHashMap<String, ImageBitmap>(120, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > 180
    }
)

private fun resolveDmUrl(url: String, server: String): String {
    val u = url.trim()
    if (u.isEmpty()) return ""
    if (u.startsWith("http://") || u.startsWith("https://") || u.startsWith("data:")) return u
    val base = server.trimEnd('/')
    return if (u.startsWith("/")) base + u else "$base/$u"
}

private fun loadDmPublicBitmap(resolvedUrl: String): ImageBitmap? = try {
    if (resolvedUrl.isBlank()) null
    else if (resolvedUrl.startsWith("data:image/")) {
        val comma = resolvedUrl.indexOf(',')
        if (comma < 0) null
        else {
            val raw = java.util.Base64.getDecoder().decode(resolvedUrl.substring(comma + 1))
            if (raw.size > 3 * 1024 * 1024) null else loadImageBitmap(java.io.ByteArrayInputStream(raw))
        }
    } else if (resolvedUrl.lowercase().endsWith(".svg")) {
        null
    } else {
        val req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(resolvedUrl))
            .GET()
            .timeout(java.time.Duration.ofSeconds(10))
            .header("User-Agent", "Mozilla/5.0 KbDesktop")
            .build()
        val resp = dmImgHttp.send(req, java.net.http.HttpResponse.BodyHandlers.ofByteArray())
        if (resp.statusCode() !in 200..299) null
        else {
            val bytes = resp.body()
            if (bytes.isEmpty() || bytes.size > 3 * 1024 * 1024) null
            else loadImageBitmap(java.io.ByteArrayInputStream(bytes))
        }
    }
} catch (_: Throwable) {
    null
}

@Composable
private fun rememberDmPublicBitmap(url: String, server: String): ImageBitmap? {
    val resolved = remember(url, server) { resolveDmUrl(url, server) }
    var bmp by remember(resolved) { mutableStateOf(if (resolved.isBlank()) null else dmNetImgCache[resolved]) }
    LaunchedEffect(resolved) {
        if (resolved.isBlank() || bmp != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { loadDmPublicBitmap(resolved) }
        if (loaded != null) {
            dmNetImgCache[resolved] = loaded
            bmp = loaded
        }
    }
    return bmp
}

private fun dmDayKey(iso: String): String = iso.take(10)

private fun dmDayLabel(iso: String): String {
    val key = iso.take(10)
    if (key.length < 10) return ""
    return runCatching {
        val d = java.time.LocalDate.parse(key)
        val today = java.time.LocalDate.now()
        when (d) {
            today -> "今天"
            today.minusDays(1) -> "昨天"
            else -> "${d.monthValue}月${d.dayOfMonth}日"
        }
    }.getOrDefault(key)
}

private val DM_AVATAR_COLORS = listOf(
    Color(0xFF2563EB), Color(0xFF0891B2), Color(0xFF059669),
    Color(0xFFD97706), Color(0xFF7C3AED), Color(0xFFDB2777),
)

/** 私信头像：优先渲染用户真实头像图（带内存缓存），无头像或 SVG 回落清爽首字圆标 */
@Composable
private fun DmAvatar(
    name: String,
    id: Long,
    size: androidx.compose.ui.unit.Dp = 34.dp,
    avatarUrl: String = "",
    server: String = "",
) {
    val bmp = if (avatarUrl.isNotBlank() && server.isNotBlank()) rememberDmPublicBitmap(avatarUrl, server) else null
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .border(0.8.dp, KbBorder, CircleShape),
        )
    } else {
        // 用 floorMod：Long.MIN_VALUE 的 abs 仍是负数，取模后会得到负下标直接越界
        val bg = DM_AVATAR_COLORS[Math.floorMod(id, DM_AVATAR_COLORS.size.toLong()).toInt()]
        Box(
            Modifier.size(size).clip(CircleShape).background(bg.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.ifBlank { "?" }.take(1).uppercase(),
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.SemiBold,
                color = bg,
            )
        }
    }
}

/** 渲染含 [[e:id]] 自定义表情图与 [[t:code]] Twemoji 的私信正文 */
@Composable
private fun DmRichText(
    raw: String,
    server: String,
    color: Color,
) {
    val matches = remember(raw) { DM_EMOJI_RE.findAll(raw).toList() }
    if (matches.isEmpty()) {
        Text(raw, fontSize = 13.sp, color = color, lineHeight = 20.sp)
        return
    }
    val customIds = remember(matches) {
        matches.filter { it.groupValues[1] == "e" }.map { it.groupValues[2] }.distinct()
    }
    val annotated = remember(raw) {
        buildAnnotatedString {
            var cursor = 0
            for (m in DM_EMOJI_RE.findAll(raw)) {
                if (m.range.first > cursor) append(raw.substring(cursor, m.range.first))
                val kind = m.groupValues[1]
                val id = m.groupValues[2]
                if (kind == "t") {
                    append(dmTwemojiToUnicode(id))
                } else {
                    appendInlineContent("e:$id", "[表情]")
                }
                cursor = m.range.last + 1
            }
            if (cursor < raw.length) append(raw.substring(cursor))
        }
    }
    val inlineMap = remember(customIds, server) {
        customIds.associate { id ->
            "e:$id" to InlineTextContent(
                Placeholder(width = 22.sp, height = 22.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)
            ) {
                val bmp = rememberDmPublicBitmap("/emojis/$id.png", server)
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "表情",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("🙂", fontSize = 15.sp)
                    }
                }
            }
        }
    }
    Text(
        text = annotated,
        inlineContent = inlineMap,
        fontSize = 13.sp,
        color = color,
        lineHeight = 22.sp,
    )
}

/** 合并远端最新一页消息到当前已翻页历史中（避免 30s 轮询覆盖已向上翻出的更早记录） */
private fun mergeDmMessages(existing: List<ApiClient.DmMsg>, fresh: List<ApiClient.DmMsg>): List<ApiClient.DmMsg> {
    if (existing.isEmpty()) return fresh
    if (fresh.isEmpty()) return existing
    val byId = LinkedHashMap<Long, ApiClient.DmMsg>(existing.size + fresh.size)
    existing.forEach { byId[it.id] = it }
    fresh.forEach { byId[it.id] = it }
    return byId.values.sortedBy { it.id }
}

private val DM_QUICK_EMOJIS = listOf(
    "😀", "😄", "😂", "😊", "😉", "😍", "🤔", "😅", "😭", "😮",
    "👍", "👌", "👏", "🙏", "🎉", "🔥", "❤️", "✅", "⚡", "📌",
)

private val DM_IMG_EXT_MIME = mapOf(
    "png" to "image/png",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "gif" to "image/gif",
    "webp" to "image/webp",
    "bmp" to "image/bmp",
)

/** 私信：左会话列表 + 右消息流（双方头像 / 可拖滚动条 / 聊天记录检索 / 历史翻页 / 引用回复 / 表情与图片收发） */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun DmPanel(
    session: Session,
    jumpPeer: Pair<Long, String>? = null,
    onJumpPeerConsumed: () -> Unit = {},
    onOpenUserProfile: (Long) -> Unit = {},
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val awtFrame = LocalAwtWindow.current as? Frame
    var uploadingImg by remember { mutableStateOf(false) }
    var myProfile by remember(session.server, session.token) {
        mutableStateOf(ApiClient.DmMeProfile(0L, session.username.ifBlank { "我" }, ""))
    }
    LaunchedEffect(session.server, session.token) {
        api.dmMeProfile(session.token)?.let { myProfile = it }
    }

    val cachedConvs = remember(session.server, session.token) { SwrCache.get<List<ApiClient.DmConv>>(session, "dm-convs") }
    var convs by remember(session.server, session.token) { mutableStateOf(cachedConvs ?: emptyList()) }
    var convLoading by remember(session.server, session.token) { mutableStateOf(cachedConvs == null) }
    var convErr by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var convFilter by remember(session.server, session.token) { mutableStateOf("") }
    val convListState = rememberLazyListState()
    var tick by remember { mutableStateOf(0) }
    var peer by remember(session.server, session.token) { mutableStateOf<Long?>(null) }
    var peerNameOverride by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var msgs by remember(session.server, session.token) { mutableStateOf<List<ApiClient.DmMsg>>(emptyList()) }
    val msgListState = rememberLazyListState()
    var msgLoading by remember { mutableStateOf(false) }
    var loadingOlder by remember { mutableStateOf(false) }
    var hasMoreOlder by remember { mutableStateOf(false) }
    var recallTick by remember { mutableStateOf(0) }
    var draft by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<ApiClient.DmMsg?>(null) }
    var showEmojiBar by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var recalling by remember { mutableStateOf(false) }
    var recallTarget by remember { mutableStateOf<ApiClient.DmMsg?>(null) }
    var copiedMsgId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(copiedMsgId) {
        if (copiedMsgId != null) {
            delay(1600)
            copiedMsgId = null
        }
    }
    // 聊天记录内检索（Ctrl+F 或点顶栏「查找」）
    var searchOpen by remember { mutableStateOf(false) }
    var searchQ by remember { mutableStateOf("") }
    var searchCursor by remember { mutableStateOf(0) }
    val searchFocus = remember { FocusRequester() }
    // 私信图片按需解码缓存（msgId → ImageBitmap）与大图预览
    var dmImageMap by remember(session.server, session.token) { mutableStateOf<Map<Long, ImageBitmap>>(emptyMap()) }
    var dmImgLoading by remember(session.server, session.token) { mutableStateOf<Set<Long>>(emptySet()) }
    var dmImgFailed by remember(session.server, session.token) { mutableStateOf<Set<Long>>(emptySet()) }
    var previewImg by remember { mutableStateOf<ImageBitmap?>(null) }

    var note by remember { mutableStateOf<String?>(null) }
    var newDlg by remember { mutableStateOf(false) }
    var newQ by remember { mutableStateOf("") }
    var picks by remember { mutableStateOf<List<ApiClient.UserPick>>(emptyList()) }
    var picking by remember { mutableStateOf(false) }
    var jumpToEnd by remember { mutableStateOf(false) }
    var msgTick by remember { mutableStateOf(0) }

    LaunchedEffect(jumpPeer) {
        val jp = jumpPeer ?: return@LaunchedEffect
        peer = jp.first
        peerNameOverride = jp.second
        jumpToEnd = true
        onJumpPeerConsumed()
    }

    val filteredConvs = remember(convs, convFilter) {
        val q = convFilter.trim().lowercase()
        if (q.isEmpty()) convs
        else convs.filter { it.name.lowercase().contains(q) || it.lastMessage.lowercase().contains(q) }
    }

    // 聊天内命中的消息下标列表（正序），切换关键词时默认跳到最新命中项
    val matchIndices = remember(msgs, searchOpen, searchQ) {
        val kw = searchQ.trim()
        if (!searchOpen || kw.isEmpty()) emptyList()
        else msgs.mapIndexedNotNull { idx, m ->
            if (m.kind != "RECALL" && m.kind != "IMAGE" && dmFoldEmoji(m.content).contains(kw, ignoreCase = true)) idx else null
        }
    }
    val safeSearchCursor = if (matchIndices.isEmpty()) 0 else searchCursor.coerceIn(0, matchIndices.lastIndex)
    val activeMatchMsgId = matchIndices.getOrNull(safeSearchCursor)?.let { msgs.getOrNull(it)?.id }

    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            runCatching { searchFocus.requestFocus() }
        } else {
            searchQ = ""
            searchCursor = 0
        }
    }
    // 仅在新一轮搜索时跳到最新命中；收发消息或上翻加载历史只收敛游标，不拽动阅读位置
    LaunchedEffect(searchOpen, searchQ) {
        if (matchIndices.isNotEmpty()) {
            searchCursor = matchIndices.lastIndex
            // +1 补偿列表顶部「加载更早消息」占位 item
            runCatching { msgListState.animateScrollToItem(matchIndices.last() + 1) }
        } else {
            searchCursor = 0
        }
    }
    LaunchedEffect(matchIndices.size) {
        if (searchCursor !in matchIndices.indices) {
            searchCursor = matchIndices.lastIndex.coerceAtLeast(0)
        }
    }

    // 是否已上翻离开底部：用于浮出「↓ 回到底部」按钮
    val showScrollToBottom by remember {
        derivedStateOf {
            val total = msgListState.layoutInfo.totalItemsCount
            val lastVis = msgListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVis < total - 2
        }
    }

    LaunchedEffect(jumpToEnd) {
        if (!jumpToEnd) return@LaunchedEffect
        if (msgs.isNotEmpty()) {
            androidx.compose.runtime.withFrameNanos { }
            // +1 补偿顶部「加载更早」头 item
            runCatching { msgListState.animateScrollToItem(msgs.size) }
        }
        jumpToEnd = false
    }

    fun fetchDmImage(msgId: Long, ref: String) {
        if (msgId <= 0L || dmImageMap.containsKey(msgId) || msgId in dmImgLoading) return
        dmImgLoading = dmImgLoading + msgId
        dmImgFailed = dmImgFailed - msgId
        scope.launch {
            try {
                val bytes = api.dmAttachmentBytes(session.token, ref)
                val bmp = withContext(Dispatchers.IO) { loadImageBitmap(java.io.ByteArrayInputStream(bytes)) }
                dmImageMap = dmImageMap + (msgId to bmp)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
                dmImgFailed = dmImgFailed + msgId
            } finally {
                dmImgLoading = dmImgLoading - msgId
            }
        }
    }

    LaunchedEffect(msgs) {
        msgs.forEach { m ->
            if (m.kind == "IMAGE" && m.id > 0L && !dmImageMap.containsKey(m.id) && m.id !in dmImgLoading && m.id !in dmImgFailed) {
                fetchDmImage(m.id, m.content)
            }
        }
    }

    fun loadOlderMessages() {
        val p = peer ?: return
        if (loadingOlder || !hasMoreOlder || msgs.isEmpty()) return
        val oldestId = msgs.first().id
        loadingOlder = true
        scope.launch {
            try {
                val older = api.dmMessages(session.token, p, oldestId, 30)
                if (older.isEmpty()) {
                    hasMoreOlder = false
                } else {
                    hasMoreOlder = older.size >= 30
                    val merged = mergeDmMessages(older, msgs)
                    val added = (merged.size - msgs.size).coerceAtLeast(0)
                    msgs = merged
                    if (added > 0) {
                        // 保持阅读位置大致不变，避免加载后直接跳到最顶
                        runCatching { msgListState.scrollToItem(added + 1) }
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!e.canceled()) note = e.message ?: "加载更早消息失败"
            } finally {
                loadingOlder = false
            }
        }
    }

    LaunchedEffect(newQ) {
        if (newQ.isBlank()) { picks = emptyList(); return@LaunchedEffect }
        delay(200)
        picking = true
        try {
            picks = api.searchUsers(session.token, newQ.trim())
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            picks = emptyList()
            if (!e.canceled()) note = e.message ?: "搜索用户失败"
        } finally { picking = false }
    }

    LaunchedEffect(session.server, session.token) {
        peer = null
        msgs = emptyList()
        draft = ""
        replyTarget = null
        searchOpen = false
        searchQ = ""
        note = null
    }

    var showArchivedConvs by remember(session.server, session.token) { mutableStateOf(false) }
    var deleteConvTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var convActionBusy by remember { mutableStateOf(false) }

    LaunchedEffect(session.server, session.token, tick, showArchivedConvs) {
        convLoading = convs.isEmpty()
        convErr = null
        try {
            val loaded = api.dmConversations(session.token, archived = showArchivedConvs)
            convs = loaded
            if (!showArchivedConvs) SwrCache.put(session, "dm-convs", loaded)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (!e.canceled() && convs.isEmpty()) convErr = e.message ?: "会话加载失败"
        } finally {
            convLoading = false
        }
    }

    LaunchedEffect(session.server, session.token, msgTick, peer) {
        val p = peer ?: return@LaunchedEffect
        draft = ""
        replyTarget = null
        searchOpen = false
        searchQ = ""
        val cachedMsgs = SwrCache.get<List<ApiClient.DmMsg>>(session, "dm-msgs:$p")
        msgs = cachedMsgs ?: emptyList()
        msgLoading = cachedMsgs == null
        hasMoreOlder = false
        try {
            val fresh = api.dmMessages(session.token, p, null, 30)
            msgs = fresh
            hasMoreOlder = fresh.size >= 30
            SwrCache.put(session, "dm-msgs:$p", fresh)
            if (fresh.any { it.fromId == p && !it.read }) {
                runCatching { api.dmMarkRead(session.token, p) }
                tick++
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (!e.canceled() && msgs.isEmpty()) note = e.message ?: "消息加载失败"
        } finally {
            msgLoading = false
        }
        jumpToEnd = true
        while (true) {
            kotlinx.coroutines.delay(30_000)
            val fresh = try {
                api.dmMessages(session.token, p, null, 30)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                continue
            }
            val merged = mergeDmMessages(msgs, fresh)
            if (dmSig(merged) != dmSig(msgs)) {
                val atBottom = msgListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                    ?.let { it >= msgListState.layoutInfo.totalItemsCount - 2 } ?: true
                msgs = merged
                if (atBottom && fresh.isNotEmpty()) jumpToEnd = true
                if (fresh.any { it.fromId == p && !it.read }) {
                    runCatching { api.dmMarkRead(session.token, p) }
                    tick++
                }
            }
            recallTick++
        }
    }

    fun send() {
        val p = peer ?: return
        val text = draft.trim()
        if (text.isEmpty() || sending) return
        val replyId = replyTarget?.id
        sending = true
        scope.launch {
            try {
                api.dmSend(session.token, p, text, replyId = replyId)
                if (peer == p) {
                    draft = ""
                    replyTarget = null
                    showEmojiBar = false
                    note = null
                    val fresh = api.dmMessages(session.token, p, null, 30)
                    msgs = mergeDmMessages(msgs, fresh)
                    jumpToEnd = true
                }
                tick++
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!e.canceled()) note = e.message ?: "发送失败"
            } finally {
                sending = false
            }
        }
    }

    fun pickAndSendImage() {
        val p = peer ?: return
        if (sending || uploadingImg) return
        val frame = awtFrame ?: run { note = "无法打开文件选择器"; return }
        val fd = FileDialog(frame, "选择要发送的图片", FileDialog.LOAD)
        fd.isMultipleMode = false
        fd.setFilenameFilter { _, fname ->
            fname.substringAfterLast('.', "").lowercase() in DM_IMG_EXT_MIME
        }
        fd.isVisible = true
        val f = fd.files.firstOrNull() ?: return
        val mime = DM_IMG_EXT_MIME[f.extension.lowercase()]
        if (mime == null) {
            note = "仅支持 PNG / JPG / GIF / WebP / BMP 图片"
            return
        }
        if (f.length() > 8L * 1024 * 1024) {
            note = "图片大小不能超过 8MB"
            return
        }
        val replyId = replyTarget?.id
        uploadingImg = true
        note = null
        scope.launch {
            try {
                val ref = api.dmUploadAttachment(session.token, f, mime)
                api.dmSend(session.token, p, ref, kind = "IMAGE", replyId = replyId)
                if (peer == p) {
                    replyTarget = null
                    showEmojiBar = false
                    note = null
                    val fresh = api.dmMessages(session.token, p, null, 30)
                    msgs = mergeDmMessages(msgs, fresh)
                    jumpToEnd = true
                }
                tick++
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!e.canceled()) note = e.message ?: "图片发送失败"
            } finally {
                uploadingImg = false
            }
        }
    }

    if (newDlg) {
        KbDialog(
            onDismissRequest = { newDlg = false },
            title = { Text("发起私信", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = {
                Column(Modifier.widthIn(min = 340.dp).fillMaxWidth()) {
                    SearchBox(
                        value = newQ,
                        onValue = { newQ = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = "输入用户名或昵称搜索",
                    )
                    Spacer(Modifier.height(10.dp))
                    when {
                        picking -> KbSkeletonList(rows = 3)
                        newQ.isBlank() -> Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                            Text("输入关键词搜索同事", fontSize = 12.sp, color = KbTextSub)
                        }
                        picks.isEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                            Text("没有找到匹配的用户", fontSize = 12.sp, color = KbTextSub)
                        }
                        else -> LazyColumn(Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(picks, key = { it.id }) { u ->
                                KbSelectCard(
                                    selected = false,
                                    onClick = {
                                        peer = u.id
                                        peerNameOverride = u.name
                                        note = null
                                        newDlg = false
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        DmAvatar(u.name.ifBlank { "U" }, u.id, size = 30.dp)
                                        Text(u.name.ifBlank { "用户 ${u.id}" }, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { newDlg = false }) { Text("关闭", fontSize = 12.sp) }
            },
        )
    }

    deleteConvTarget?.let { (targetPeerId, targetPeerName) ->
        KbDialog(
            onDismissRequest = { if (!convActionBusy) deleteConvTarget = null },
            title = { Text("删除私信会话", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = {
                Text(
                    "确定从你的列表里移除与「$targetPeerName」的会话吗？（仅在你的视角隐藏，不影响对方聊天记录）",
                    fontSize = 13.sp,
                    color = KbTextSub,
                    lineHeight = 20.sp,
                )
            },
            confirmButton = {
                KbPrimaryAction(if (convActionBusy) "删除中…" else "确认删除", enabled = !convActionBusy) {
                    convActionBusy = true
                    scope.launch {
                        try {
                            api.dmDeleteConv(session.token, targetPeerId)
                            convs = convs.filterNot { it.peerId == targetPeerId }
                            if (peer == targetPeerId) peer = null
                            deleteConvTarget = null
                            tick++
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            if (!e.canceled()) note = e.message ?: "删除会话失败"
                            deleteConvTarget = null
                        } finally {
                            convActionBusy = false
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!convActionBusy) deleteConvTarget = null }) { Text("取消", fontSize = 12.sp) }
            },
        )
    }

    recallTarget?.let { target ->
        val p = peer
        KbDialog(
            onDismissRequest = { if (!recalling) recallTarget = null },
            title = { Text("撤回消息", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = { Text("撤回后双方聊天记录中都将不再显示该消息，确定撤回？", fontSize = 13.sp, color = KbTextSub, lineHeight = 20.sp) },
            confirmButton = {
                KbPrimaryAction(if (recalling) "撤回中…" else "确认撤回", enabled = !recalling) {
                    if (p == null) { recallTarget = null; return@KbPrimaryAction }
                    recalling = true
                    scope.launch {
                        try {
                            api.dmRecall(session.token, target.id)
                            note = null
                            val fresh = api.dmMessages(session.token, p, null, 30)
                            msgs = mergeDmMessages(msgs, fresh)
                            tick++
                            recallTarget = null
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            if (!e.canceled()) note = e.message ?: "撤回失败"
                            recallTarget = null
                        } finally {
                            recalling = false
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!recalling) recallTarget = null }) { Text("取消", fontSize = 12.sp) }
            },
        )
    }

    previewImg?.let { bmp ->
        KbDialog(
            onDismissRequest = { previewImg = null },
            title = { Text("图片预览", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Box(
                    Modifier.widthIn(max = 680.dp).heightIn(max = 520.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "图片大图",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { previewImg = null }) { Text("关闭") } },
        )
    }

    Row(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.F && (ev.isCtrlPressed || ev.isMetaPressed) && peer != null) {
                    searchOpen = !searchOpen
                    true
                } else false
            }
    ) {
        Column(Modifier.width(276.dp).fillMaxHeight().background(KbRailBg)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("私信", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { newDlg = true; newQ = ""; picks = emptyList() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("+ 新建", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }
                TextButton(
                    onClick = { tick++ },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("刷新", fontSize = 11.5.sp)
                }
            }
            SearchBox(
                value = convFilter,
                onValue = { convFilter = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                placeholder = "搜索会话或消息",
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SortChip("活跃会话", sel = !showArchivedConvs) {
                    if (showArchivedConvs) {
                        showArchivedConvs = false
                        peer = null
                    }
                }
                SortChip("已归档", sel = showArchivedConvs) {
                    if (!showArchivedConvs) {
                        showArchivedConvs = true
                        peer = null
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                when {
                    convLoading -> KbSkeletonList(rows = 5)
                    convErr != null -> PanelHint(convErr ?: "")
                    filteredConvs.isEmpty() -> PanelHint(
                        when {
                            convFilter.isNotBlank() -> "没有匹配的会话"
                            showArchivedConvs -> "暂无已归档会话"
                            else -> "还没有私信会话"
                        }
                    )
                    else -> {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = convListState,
                            contentPadding = PaddingValues(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            items(filteredConvs, key = { it.peerId }) { c ->
                                val sel = c.peerId == peer
                                KbSelectCard(
                                    selected = sel,
                                    onClick = { peer = c.peerId; peerNameOverride = c.name; note = null },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        DmAvatar(c.name.ifBlank { "U" }, c.peerId, size = 36.dp, avatarUrl = c.avatar, server = session.server)
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    c.name.ifBlank { "用户 ${c.peerId}" },
                                                    fontSize = 13.sp,
                                                    fontWeight = if (sel || c.unread > 0) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = KbTextMain,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    fmtTime(c.lastAt),
                                                    fontSize = 10.sp,
                                                    color = KbTextSub,
                                                )
                                            }
                                            Spacer(Modifier.height(3.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                val lastPreview = if (c.lastMessage.startsWith("dm:")) "[图片]"
                                                else dmFoldEmoji(c.lastMessage).replace("\n", " ")
                                                Text(
                                                    (if (c.lastFromMe) "我：" else "") + lastPreview,
                                                    fontSize = 11.5.sp,
                                                    color = if (c.unread > 0) KbTextMain else KbTextSub,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (c.unread > 0) {
                                                    Spacer(Modifier.width(6.dp))
                                                    KbTag(if (c.unread > 99) "99+" else "${c.unread}", KbTone.Danger)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(convListState),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp, top = 4.dp, bottom = 4.dp),
                            style = defaultScrollbarStyle().copy(
                                thickness = 6.dp,
                                unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.28f),
                                hoverColor = Color(0xFF64748B).copy(alpha = 0.55f),
                            ),
                        )
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
        Column(Modifier.weight(1f).fillMaxHeight().background(KbBg)) {
            val p = peer
            if (p == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        KbVectorTile(MenuKind.DM, KbTileBlue, size = 48, corner = 13)
                        Text("选择左侧会话开始聊天", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                        Text("或搜索同事发起一对一私信", fontSize = 12.sp, color = KbTextSub)
                        Spacer(Modifier.height(4.dp))
                        KbPrimaryAction("发起私信") { newDlg = true; newQ = ""; picks = emptyList() }
                    }
                }
                return@Column
            }
            val curConv = convs.firstOrNull { it.peerId == p }
            val name = curConv?.name?.ifBlank { null } ?: peerNameOverride.orEmpty()
            val peerAvatar = curConv?.avatar.orEmpty()
            Row(
                Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val peerHeadHover = remember { MutableInteractionSource() }
                val peerHeadHovered by peerHeadHover.collectIsHoveredAsState()
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (peerHeadHovered) Color(0xFFF8FAFC) else Color.Transparent)
                        .hoverable(peerHeadHover)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onOpenUserProfile(p) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DmAvatar(name.ifBlank { "U" }, p, size = 30.dp, avatarUrl = peerAvatar, server = session.server)
                    Text(name.ifBlank { "用户 $p" }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    Text(
                        "查看主页 ›",
                        fontSize = 11.sp,
                        color = if (peerHeadHovered) KbPrimary else Color(0xFF94A3B8),
                    )
                }
                note?.let {
                    Text(it, fontSize = 11.sp, color = Color(0xFFDC2626), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { note = null; msgTick++ }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("重试", fontSize = 11.5.sp)
                    }
                }
                TextButton(
                    onClick = { searchOpen = !searchOpen },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(if (searchOpen) "关闭查找" else "查找记录", fontSize = 11.5.sp)
                }
                TextButton(
                    enabled = !convActionBusy,
                    onClick = {
                        convActionBusy = true
                        val targetArchived = !showArchivedConvs
                        scope.launch {
                            try {
                                api.dmArchiveConv(session.token, p, archived = targetArchived)
                                convs = convs.filterNot { it.peerId == p }
                                peer = null
                                tick++
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                if (!e.canceled()) note = e.message ?: "归档操作失败"
                            } finally {
                                convActionBusy = false
                            }
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(if (showArchivedConvs) "移出归档" else "归档", fontSize = 11.5.sp)
                }
                TextButton(
                    enabled = !convActionBusy,
                    onClick = { deleteConvTarget = p to name.ifBlank { "用户 $p" } },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("删除会话", fontSize = 11.5.sp, color = Color(0xFFDC2626))
                }
                TextButton(onClick = { msgTick++ }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("刷新", fontSize = 11.5.sp)
                }
            }
            // 内嵌聊天记录搜索栏（支持关键词定位、上下条跳转与继续拉取更早记录）
            if (searchOpen) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF8FAFC))
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SearchBox(
                        value = searchQ,
                        onValue = { searchQ = it },
                        modifier = Modifier.weight(1f).focusRequester(searchFocus),
                        placeholder = "搜索当前会话聊天记录…（Ctrl+F）",
                    )
                    if (searchQ.isNotBlank()) {
                        Text(
                            if (matchIndices.isEmpty()) "0 条匹配" else "${safeSearchCursor + 1} / ${matchIndices.size}",
                            fontSize = 11.5.sp,
                            color = if (matchIndices.isEmpty()) KbTextSub else KbPrimary,
                            fontWeight = FontWeight.Medium,
                        )
                        KbGhostAction("↑", enabled = matchIndices.isNotEmpty()) {
                            val next = if (searchCursor <= 0) matchIndices.lastIndex else searchCursor - 1
                            searchCursor = next
                            scope.launch { runCatching { msgListState.animateScrollToItem(matchIndices[next] + 1) } }
                        }
                        KbGhostAction("↓", enabled = matchIndices.isNotEmpty()) {
                            val next = if (searchCursor >= matchIndices.lastIndex) 0 else searchCursor + 1
                            searchCursor = next
                            scope.launch { runCatching { msgListState.animateScrollToItem(matchIndices[next] + 1) } }
                        }
                    }
                    if (hasMoreOlder) {
                        TextButton(
                            enabled = !loadingOlder,
                            onClick = { loadOlderMessages() },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Text(if (loadingOlder) "加载中…" else "载入更早再找", fontSize = 11.sp)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(KbBorder))
            @Suppress("UNUSED_VARIABLE") val recallClock = recallTick
            Box(Modifier.weight(1f)) {
                when {
                    msgLoading -> KbSkeletonList(rows = 5)
                    msgs.isEmpty() -> PanelHint("还没有消息，打个招呼吧")
                    else -> {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = msgListState,
                            contentPadding = PaddingValues(start = 20.dp, end = 24.dp, top = 12.dp, bottom = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "dm_header_load_more") {
                                Box(Modifier.fillMaxWidth().padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
                                    when {
                                        loadingOlder -> Text("正在加载更早的消息…", fontSize = 11.5.sp, color = KbTextSub)
                                        hasMoreOlder -> TextButton(
                                            onClick = { loadOlderMessages() },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                                        ) {
                                            Text("↑ 加载更早的消息", fontSize = 11.5.sp, color = KbPrimary)
                                        }
                                        else -> Text("已显示全部聊天记录", fontSize = 10.5.sp, color = KbTextSub.copy(alpha = 0.7f))
                                    }
                                }
                            }
                            itemsIndexed(msgs, key = { _, it -> it.id }) { idx, m ->
                                val prevDay = if (idx > 0) dmDayKey(msgs[idx - 1].createdAt) else ""
                                val curDay = dmDayKey(m.createdAt)
                                if (curDay.isNotEmpty() && curDay != prevDay) {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                                        Box(
                                            Modifier.clip(RoundedCornerShape(999.dp))
                                                .background(KbHoverBg)
                                                .padding(horizontal = 10.dp, vertical = 3.dp),
                                        ) {
                                            Text(dmDayLabel(m.createdAt), fontSize = 10.5.sp, color = KbTextSub)
                                        }
                                    }
                                }
                                val mine = m.fromId != p
                                val isMatched = activeMatchMsgId == m.id
                                if (m.kind == "RECALL") {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                                        Box(
                                            Modifier.clip(RoundedCornerShape(8.dp))
                                                .background(KbHoverBg)
                                                .padding(horizontal = 10.dp, vertical = 3.dp),
                                        ) {
                                            Text(
                                                if (m.fromId == p) "对方撤回了一条消息" else "你撤回了一条消息",
                                                fontSize = 11.sp, color = KbTextSub,
                                            )
                                        }
                                    }
                                } else {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (isMatched) Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(KbPrimary.copy(alpha = 0.08f))
                                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                                else Modifier
                                            ),
                                        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        if (!mine) {
                                            DmAvatar(name.ifBlank { "U" }, p, size = 30.dp, avatarUrl = peerAvatar, server = session.server)
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                                            val bubbleShape = if (mine) RoundedCornerShape(14.dp, 4.dp, 14.dp, 14.dp)
                                            else RoundedCornerShape(4.dp, 14.dp, 14.dp, 14.dp)
                                            val hasQuote = m.replyId > 0L && m.replyText.isNotBlank()
                                            val displayPlain = when {
                                                m.kind == "IMAGE" -> "[图片]"
                                                m.content.isBlank() -> "（非文本消息）"
                                                else -> dmFoldEmoji(m.content)
                                            }
                                            Column(
                                                Modifier
                                                    .widthIn(max = 460.dp)
                                                    .clip(bubbleShape)
                                                    .background(if (mine) KbPrimary else Color.White)
                                                    .then(
                                                        if (isMatched) Modifier.border(1.5.dp, Color(0xFFF59E0B), bubbleShape)
                                                        else if (!mine) Modifier.border(1.dp, KbBorder, bubbleShape)
                                                        else Modifier
                                                    )
                                                    .padding(
                                                        horizontal = if (m.kind == "IMAGE" && !hasQuote) 5.dp else 12.dp,
                                                        vertical = if (m.kind == "IMAGE" && !hasQuote) 5.dp else 8.dp,
                                                    ),
                                            ) {
                                                if (hasQuote) {
                                                    Column(
                                                        Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(if (mine) Color.White.copy(alpha = 0.16f) else Color(0xFFF1F5F9))
                                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                                    ) {
                                                        Text(
                                                            if (m.replyFrom == p) name.ifBlank { "对方" } else "我",
                                                            fontSize = 10.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (mine) Color.White else KbPrimary,
                                                        )
                                                        Text(
                                                            dmFoldEmoji(m.replyText),
                                                            fontSize = 11.5.sp,
                                                            color = if (mine) Color.White.copy(alpha = 0.88f) else KbTextSub,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                    Spacer(Modifier.height(6.dp))
                                                }
                                                if (m.kind == "IMAGE") {
                                                    val bmp = dmImageMap[m.id]
                                                    val failed = m.id in dmImgFailed
                                                    if (bmp != null) {
                                                        Image(
                                                            bitmap = bmp,
                                                            contentDescription = "图片消息",
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier
                                                                .widthIn(max = 260.dp)
                                                                .heightIn(max = 260.dp)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .pointerHoverIcon(PointerIcon.Hand)
                                                                .clickable { previewImg = bmp },
                                                        )
                                                    } else {
                                                        Box(
                                                            Modifier
                                                                .size(width = 180.dp, height = 110.dp)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .background(if (mine) Color.White.copy(alpha = 0.16f) else Color(0xFFF1F5F9))
                                                                .clickable(enabled = failed) { fetchDmImage(m.id, m.content) },
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            Text(
                                                                if (failed) "图片加载失败，点击重试" else "图片加载中…",
                                                                fontSize = 11.5.sp,
                                                                color = if (mine) Color.White.copy(alpha = 0.9f) else KbTextSub,
                                                            )
                                                        }
                                                    }
                                                } else if (m.content.isBlank()) {
                                                    Text(
                                                        "（非文本消息）",
                                                        fontSize = 13.sp,
                                                        color = if (mine) Color.White else KbTextMain,
                                                    )
                                                } else {
                                                    SelectionContainer {
                                                        DmRichText(
                                                            raw = m.content,
                                                            server = session.server,
                                                            color = if (mine) Color.White else KbTextMain,
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(3.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(fmtTime(m.createdAt), fontSize = 10.sp, color = KbTextSub)
                                                if (m.kind != "IMAGE" && m.content.isNotBlank()) {
                                                    val copied = copiedMsgId == m.id
                                                    Text(
                                                        if (copied) "已复制" else "复制",
                                                        fontSize = 10.sp,
                                                        color = if (copied) Color(0xFF059669) else KbTextSub,
                                                        modifier = Modifier
                                                            .pointerHoverIcon(PointerIcon.Hand)
                                                            .clickable {
                                                                if (copyToSystemClipboard(displayPlain)) copiedMsgId = m.id
                                                            },
                                                    )
                                                }
                                                Text(
                                                    "引用",
                                                    fontSize = 10.sp,
                                                    color = KbTextSub,
                                                    modifier = Modifier
                                                        .pointerHoverIcon(PointerIcon.Hand)
                                                        .clickable { replyTarget = m },
                                                )
                                                if (mine) {
                                                    Text(
                                                        if (m.read) "已读" else "未读",
                                                        fontSize = 10.sp,
                                                        color = if (m.read) KbPrimary else KbTextSub,
                                                    )
                                                }
                                                if (mine && canRecall(m.createdAt)) {
                                                    Text(
                                                        "撤回",
                                                        fontSize = 10.sp,
                                                        color = KbPrimary,
                                                        modifier = Modifier
                                                            .pointerHoverIcon(PointerIcon.Hand)
                                                            .clickable { if (!recalling) recallTarget = m },
                                                    )
                                                }
                                            }
                                        }
                                        if (mine) {
                                            Spacer(Modifier.width(8.dp))
                                            DmAvatar(
                                                name = myProfile.name.ifBlank { session.username.ifBlank { "我" } },
                                                id = myProfile.id.takeIf { it > 0L } ?: session.username.hashCode().toLong(),
                                                size = 30.dp,
                                                avatarUrl = myProfile.avatar,
                                                server = session.server,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        // 可拖拽纵向滚动条（桌面端翻看长历史消息必备）
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(msgListState),
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .padding(end = 3.dp, top = 6.dp, bottom = 6.dp),
                            style = defaultScrollbarStyle().copy(
                                thickness = 7.dp,
                                unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.35f),
                                hoverColor = Color(0xFF475569).copy(alpha = 0.65f),
                            ),
                        )
                        // 上翻历史时浮出「↓ 回到底部」快捷胶囊
                        if (showScrollToBottom) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 20.dp, bottom = 12.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.White)
                                    .border(1.dp, KbBorder, RoundedCornerShape(999.dp))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { jumpToEnd = true }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("↓ 回到底部", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = KbPrimary)
                            }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(KbBorder))
            Column(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 14.dp, vertical = 9.dp)) {
                replyTarget?.let { rt ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFF1F5F9))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "引用 ${if (rt.fromId == p) name.ifBlank { "对方" } else "我"}：" +
                                (if (rt.kind == "IMAGE") "[图片]" else dmFoldEmoji(rt.content).replace("\n", " ")),
                            fontSize = 11.5.sp,
                            color = KbTextSub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "取消",
                            fontSize = 11.sp,
                            color = KbPrimary,
                            modifier = Modifier
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { replyTarget = null }
                                .padding(start = 8.dp),
                        )
                    }
                }
                if (showEmojiBar) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DM_QUICK_EMOJIS.forEach { emo ->
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFFF8FAFC))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { draft += emo }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                            ) {
                                Text(emo, fontSize = 16.sp)
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    KbGhostAction(if (showEmojiBar) "收起" else "表情") { showEmojiBar = !showEmojiBar }
                    Spacer(Modifier.width(6.dp))
                    KbGhostAction(if (uploadingImg) "上传中…" else "图片", enabled = !sending && !uploadingImg) { pickAndSendImage() }
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier
                            .weight(1f)
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown &&
                                    (ev.key == Key.Enter || ev.key == Key.NumPadEnter) &&
                                    (ev.isCtrlPressed || ev.isMetaPressed)
                                ) {
                                    send()
                                    true
                                } else false
                            },
                        minLines = 1,
                        maxLines = 4,
                        placeholder = { Text("输入消息…（Ctrl/⌘+Enter 发送，Enter 换行）", fontSize = 12.sp, color = KbTextSub) },
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KbPrimary,
                            unfocusedBorderColor = KbBorder,
                        ),
                    )
                    Spacer(Modifier.width(10.dp))
                    KbPrimaryAction(if (sending) "发送中…" else "发送", enabled = !sending && draft.isNotBlank()) { send() }
                }
            }
        }
    }
}
