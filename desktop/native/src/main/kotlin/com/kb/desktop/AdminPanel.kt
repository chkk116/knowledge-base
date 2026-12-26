package com.kb.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope


// 管理模块（2026-11-16）：看板 / 审核 / 用户 / 部门 / 公告 / 审计 / 登录日志
//   权限全部由后端判定（ADMIN 或细粒度码），403 文案原样透出；
//   日常运维的轻操作都在这里。站点级重配置里「站点信息 / 水印 / 外观 / 登录二维码 / AI 费用守护」
//   已用动态表单原生化（AdminSettingsPanel.kt，与网页端后台读写同一份 KV），
//   SSO / 邮件 / 页脚 items 这类嵌套或敏感配置仍回 Web 端。
//   列表均取第一页 50 条（不做翻页），避免客户端变成半个后台。

internal val AdminRailBg = Color(0xFFFAFBFC)
internal val AdminErrRed = Color(0xFFDC2626)

private val ADMIN_TABS = listOf(
    "review" to "审核队列",
    "grading" to "阅卷",
    "reports" to "举报",
    "avatar-review" to "头像审核",
    "users" to "用户",
    "roles" to "角色管理",
    "user-import" to "批量导入",
    "system" to "系统状态",
    "notify" to "通知外发",
    "features" to "功能开关",
    "scene" to "场景模板",
    "integration" to "集成中心",
    "download" to "客户端下载",
    "mail" to "邮件设置",
    "sso" to "企业登录",
    "depts" to "部门",
    "announce" to "公告",
    "banned" to "违禁词",
    "blacklist" to "黑名单",
    "taxonomy" to "分类标签",
    "docs" to "帖子",
    "spaces" to "空间申请",
    "recycle" to "回收站",
    "stats" to "看板",
    "audit" to "操作审计",
    "logins" to "登录日志",
    "files" to "孤儿附件",
    "settings" to "站点设置",
    "search-test" to "检索测试",
    "doc-share-manage" to "共享文档管理",
    "exam-manage" to "题库试卷",
    "course-manage" to "培训管理",
    "asset-manage" to "资产管理",
    "software-manage" to "软件库",
    "ai-manage" to "AI 管理",
)

/**
 * 管理侧栏分组（2026-12-12）。33 个页签平铺在 150dp 窄栏里很难扫读：
 * 按「审核/内容/用户/AI/系统」归类，只加分组小标题，配色与控件一律沿用现有 KbSelectCard（PREFERENCE_1）。
 * 新增页签务必同步登记到这里，否则侧栏不显示（ADMIN_TABS 保留给标签查找）。
 */
private val LABEL_OF = ADMIN_TABS.toMap()

private val ADMIN_GROUPS = listOf(
    "审核与运营" to listOf("review", "grading", "reports", "avatar-review", "stats", "audit", "logins"),
    "内容管理" to listOf("docs", "announce", "banned", "blacklist", "taxonomy", "recycle", "files", "spaces", "software-manage"),
    "教学与资产" to listOf("search-test", "doc-share-manage", "exam-manage", "course-manage", "asset-manage"),
    "用户与权限" to listOf("users", "roles", "user-import", "depts"),
    "AI" to listOf("ai-manage"),
    "系统设置" to listOf("system", "notify", "features", "scene", "integration", "download", "mail", "sso", "settings"),
)

/** 取一个待办数量：没有权限（403）当 0；协程取消照常抛，不当作「数量为 0」 */
private suspend fun nOf(block: suspend () -> Int): Int = try {
    block()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    0
}

@Composable
fun AdminPanel(
    session: Session,
    access: AdminAccess = AdminAccess(canSeeAdmin = true, isAdmin = true),
    onOpenDoc: (Long) -> Unit = {},
) {
    var tab by remember(access.pureDeptLeader) {
        mutableStateOf(if (access.pureDeptLeader) "depts" else "review")
    }

    // 侧栏待办角标：进管理台与切换页签时并发刷新（审核完成后切回即可立刻清零），失败/无权限静默忽略；
    // 纯部门负责人无任何审核权限，直接跳过三次无谓请求
    var pendingBadges by remember(session) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(session, tab, access.pureDeptLeader) {
        if (access.pureDeptLeader) {
            pendingBadges = emptyMap()
            return@LaunchedEffect
        }
        val api = ApiClient(session.server)
        // 三个角标互不依赖：并发取，侧栏总延迟 = 最慢那个而不是三者相加。
        // 每个都单独兜异常（没权限的接口会 403），但 CancellationException 必须往外抛，
        // 否则 runCatching 会把「已离开页面」吞掉、接着再发下一个请求。
        val (a1, a2, a3) = coroutineScope {
            val d = async { nOf { api.adminPendingDocs(session.token).size } }
            val v = async { nOf { api.adminPendingAvatars(session.token).size } }
            val g = async { nOf { api.gradingPending(session.token).size } }
            Triple(d.await(), v.await(), g.await())
        }
        pendingBadges = mapOf("review" to a1, "avatar-review" to a2, "grading" to a3)
    }

    Row(Modifier.fillMaxSize()) {
        // 35 个页签按 6 大分组可折叠收起（搜索时自动展开命中组，折叠时组头汇总待办角标）
        var collapsedGroups by remember { mutableStateOf(setOf<String>()) }

        Column(Modifier.width(184.dp).fillMaxHeight().background(AdminRailBg)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "管理控制台",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                    modifier = Modifier.weight(1f),
                )
                if (!access.pureDeptLeader) {
                    Text(
                        if (collapsedGroups.size >= ADMIN_GROUPS.size) "展开" else "收起",
                        fontSize = 10.5.sp,
                        color = KbPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable {
                                collapsedGroups = if (collapsedGroups.size >= ADMIN_GROUPS.size) emptySet()
                                else ADMIN_GROUPS.map { it.first }.toSet()
                            }
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
            var q by remember { mutableStateOf("") }
            if (!access.pureDeptLeader) {
                SearchBox(
                    value = q,
                    onValue = { q = it },
                    placeholder = "搜索管理项…",
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(4.dp))
            }
            HorizontalDivider(color = KbBorder.copy(alpha = 0.8f))
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                val query = q.trim()
                var anyShown = false
                val visibleGroups = if (access.pureDeptLeader) {
                    listOf("部门管理" to listOf("depts"))
                } else {
                    ADMIN_GROUPS
                }
                for ((group, keys) in visibleGroups) {
                    val shown = keys.filter { k -> query.isEmpty() || (LABEL_OF[k] ?: k).contains(query, ignoreCase = true) }
                    if (shown.isEmpty()) continue
                    anyShown = true
                    val isCollapsed = query.isEmpty() && group in collapsedGroups
                    val groupBadge = shown.sumOf { pendingBadges[it] ?: 0 }
                    val chevronDeg by animateFloatAsState(
                        targetValue = if (isCollapsed) -90f else 0f,
                        animationSpec = tween(150),
                        label = "admin-group-chevron-$group",
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .pointerHoverIcon(if (query.isEmpty()) PointerIcon.Hand else PointerIcon.Default)
                            .clickable(enabled = query.isEmpty()) {
                                collapsedGroups = if (group in collapsedGroups) collapsedGroups - group else collapsedGroups + group
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            group,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = KbTextSub.copy(alpha = 0.9f),
                            modifier = Modifier.weight(1f),
                        )
                        if (isCollapsed && groupBadge > 0) {
                            AdminCountPill(groupBadge, danger = true)
                            Spacer(Modifier.width(4.dp))
                        } else if (isCollapsed) {
                            Text("${shown.size}", fontSize = 9.5.sp, color = KbTextSub.copy(alpha = 0.7f), modifier = Modifier.padding(end = 4.dp))
                        }
                        AdminChevron(KbTextSub.copy(alpha = 0.7f), Modifier.size(10.dp).rotate(chevronDeg))
                    }
                    val displayKeys = when {
                        !isCollapsed -> shown
                        tab in shown -> listOf(tab)
                        else -> emptyList()
                    }
                    for (key in displayKeys) {
                        val label = LABEL_OF[key] ?: key
                        val sel = tab == key
                        val badge = pendingBadges[key] ?: 0
                        AdminNavItem(
                            label = label,
                            selected = sel,
                            badge = badge,
                            onClick = { tab = key },
                        )
                    }
                }
                if (!anyShown && query.isNotEmpty()) {
                    Text(
                        "没有匹配的页签",
                        fontSize = 11.sp,
                        color = KbTextSub,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    )
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            // tab 切换淡入淡出：避免列表整块瞬移，切换时更容易看出「换页了」
            Crossfade(targetState = tab, animationSpec = tween(160), label = "admin-tab") { t ->
                when (t) {
                    "review" -> ReviewTab(session)
                    "grading" -> GradingTab(session)
                    "reports" -> ReportsTab(session)
                    "avatar-review" -> AvatarReviewTab(session)
                    "software-manage" -> SoftwareAdminTab(session)
                    "users" -> UsersTab(session)
                    "roles" -> RolesTab(session)
                    "user-import" -> UserImportTab(session)
                    "system" -> SystemStatusTab(session)
                    "notify" -> NotifyWebhookTab(session)
                    "features" -> FeaturesTab(session)
                    "scene" -> ScenePackTab(session)
                    "integration" -> IntegrationTab(session)
                    "download" -> DownloadTab(session)
                    "mail" -> MailTab(session)
                    "sso" -> SsoTab(session)
                    "depts" -> DepartmentsTab(session, canManageStructure = access.canManageDeptStructure)
                    "announce" -> AnnouncementsTab(session)
                    "banned" -> BannedWordsTab(session)
                    "blacklist" -> BlacklistTab(session)
                    "taxonomy" -> TaxonomyTab(session)
                    "docs" -> DocManageTab(session)
                    "spaces" -> SpacesTab(session)
                    "recycle" -> RecycleTab(session)
                    "files" -> OrphanFilesTab(session)
                    "stats" -> StatsTab(session, onOpenDoc)
                    "audit" -> AuditTab(session)
                    "logins" -> LoginLogsTab(session)
                    "settings" -> SiteSettingsTab(session)
                    "search-test" -> SearchTestTab(session, onOpenDoc)
                    "doc-share-manage" -> DocShareTab(session)
                    "exam-manage" -> ExamManageTab(session)
                    "course-manage" -> CourseTab(session)
                    "asset-manage" -> AssetManageTab(session)
                    "ai-manage" -> AiTab(session)
                    else -> AdminHint("未知的管理面板：$t")
                }
            }
        }
    }
}


// ---------------- 小件 ----------------

@Composable
internal fun AdminChevron(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.36f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.78f, h * 0.36f)
        }
        drawPath(path, color, style = Stroke(width = w * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun AdminCountPill(count: Int, danger: Boolean = false) {
    val fg = if (danger) AdminErrRed else KbTextSub
    val bg = if (danger) AdminErrRed.copy(alpha = 0.12f) else KbBg
    Box(
        Modifier
            .height(17.dp)
            .widthIn(min = 17.dp)
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 99) "99+" else "$count",
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            style = TextStyle(fontFeatureSettings = "tnum"),
            lineHeight = 11.sp,
        )
    }
}

@Composable
private fun AdminNavItem(label: String, selected: Boolean, badge: Int = 0, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> KbPrimary.copy(alpha = 0.09f)
        hovered -> Color(0xFF111827).copy(alpha = 0.04f)
        else -> Color.Transparent
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(31.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick),
    ) {
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(2.5.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(KbPrimary),
            )
        }
        Row(
            Modifier.fillMaxSize().padding(start = 11.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                fontSize = 12.sp,
                color = if (selected) KbPrimary else if (hovered) KbTextMain else KbTextSub,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badge > 0) {
                Spacer(Modifier.width(4.dp))
                AdminCountPill(badge, danger = true)
            }
        }
    }
}

@Composable
internal fun AdminHeader(
    title: String,
    subtitle: String,
    onRefresh: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color.White)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 11.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
        val refreshInteraction = remember { MutableInteractionSource() }
        val refreshHovered by refreshInteraction.collectIsHoveredAsState()
        DisableSelection {
            Text(
                "↻ 刷新",
                fontSize = 11.5.sp,
                color = if (refreshHovered) KbPrimary else KbTextSub,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (refreshHovered) KbPrimary.copy(alpha = 0.08f) else KbBg)
                    .border(1.dp, if (refreshHovered) KbPrimary.copy(alpha = 0.3f) else KbBorder, RoundedCornerShape(7.dp))
                    .hoverable(refreshInteraction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onRefresh)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
    HorizontalDivider(color = KbBorder)
}

@Composable
internal fun AdminChip(text: String, bg: Color, fg: Color) {
    Text(
        text,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
internal fun AdminButton(
    label: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fg = when {
        !enabled -> Color(0xFF9CA3AF)
        primary -> Color.White
        danger -> Color(0xFFB91C1C)
        else -> KbPrimary
    }
    val bg = when {
        !enabled -> Color(0xFFF3F4F6)
        primary -> if (hovered) KbAccentHover else KbPrimary
        danger -> if (hovered) Color(0xFFFEE2E2) else Color(0xFFFEF2F2)
        else -> if (hovered) Color(0xFFE0E7FF) else Color(0xFFEEF2FF)
    }
    val borderColor = when {
        !enabled -> KbBorder
        primary -> KbPrimary
        danger -> Color(0xFFDC2626).copy(alpha = 0.28f)
        else -> KbPrimary.copy(alpha = 0.28f)
    }
    DisableSelection {
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = if (primary) FontWeight.Medium else FontWeight.Normal,
            color = fg,
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(bg)
                .border(1.dp, borderColor, RoundedCornerShape(7.dp))
                .hoverable(interaction)
                .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 4.5.dp),
        )
    }
}

@Composable
internal fun AdminHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center, lineHeight = 19.sp)
    }
}

@Composable
internal fun AdminError(message: String, onRetry: () -> Unit) {
    // 后端 403 的原文是管理员排查权限的关键线索：默认折叠 4 行，点一下展开全文，不能被悄悄截断
    var expanded by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        SelectionContainer {
            Text(
                message, fontSize = 12.sp, color = AdminErrRed, textAlign = TextAlign.Center,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { expanded = true },
            )
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRetry) { Text("重试", fontSize = 12.sp) }
    }
}

@Composable
internal fun AdminToast(text: String?) {
    if (text == null) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .padding(top = 14.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF323232))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) { Text(text, fontSize = 12.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** 逐行渲染时每行都会调用，正则必须只编译一次 */
private val ADMIN_TIME_RE =
    Regex("^(\\d{4}-\\d{2}-\\d{2})T(\\d{2}:\\d{2})(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:?\\d{2})?$")

internal fun fmtAdminTime(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    // 只识别标准 ISO 时间戳；时区 / 毫秒只用于判定格式，不参与展示。
    // 其它形态（日期、已本地化文本、短串）原样返回，不再误伤任意位置的 'T'。
    val m = ADMIN_TIME_RE.matchEntire(raw)
    return if (m != null) "${m.groupValues[1]} ${m.groupValues[2]}" else raw
}
