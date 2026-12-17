package com.kb.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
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
        // 36 个页签按 6 大分组可折叠收起（搜索时自动展开命中组，折叠时组头汇总待办角标）
        var collapsedGroups by remember { mutableStateOf(setOf<String>()) }

        Column(Modifier.width(174.dp).fillMaxHeight().background(AdminRailBg)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "管理与系统设置",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (collapsedGroups.size >= ADMIN_GROUPS.size) "展开" else "收起",
                    fontSize = 10.5.sp,
                    color = KbAccent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable {
                            collapsedGroups = if (collapsedGroups.size >= ADMIN_GROUPS.size) emptySet()
                            else ADMIN_GROUPS.map { it.first }.toSet()
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            HorizontalDivider(color = KbBorder)
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 7.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                var q by remember { mutableStateOf("") }
                SearchBox(
                    value = q,
                    onValue = { q = it },
                    placeholder = "搜索模块或设置",
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
                )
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
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 2.dp)
                            .clip(RoundedCornerShape(6.dp))
                            // 搜索时组被强制展开，点了折叠也没有可见效果；等清空搜索词再允许折叠
                            .pointerHoverIcon(if (query.isEmpty()) PointerIcon.Hand else PointerIcon.Default)
                            .clickable(enabled = query.isEmpty()) {
                                collapsedGroups = if (group in collapsedGroups) collapsedGroups - group else collapsedGroups + group
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            group,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = KbTextSub,
                            modifier = Modifier.weight(1f),
                        )
                        if (isCollapsed && groupBadge > 0) {
                            Box(
                                Modifier
                                    .padding(end = 4.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(AdminErrRed)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text("$groupBadge", fontSize = 9.sp, fontWeight = FontWeight.Medium, color = Color.White)
                            }
                        } else {
                            Text("${shown.size}", fontSize = 9.5.sp, color = KbTextSub, modifier = Modifier.padding(end = 3.dp))
                        }
                        Text(if (isCollapsed) "▸" else "▾", fontSize = 10.sp, color = KbTextSub)
                    }
                    val displayKeys = when {
                        !isCollapsed -> shown
                        tab in shown -> listOf(tab)
                        else -> emptyList()
                    }
                    for (key in displayKeys) {
                        val label = LABEL_OF[key] ?: key
                        val sel = tab == key
                        KbSelectCard(
                            selected = sel,
                            onClick = { tab = key },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 7.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    label,
                                    fontSize = 12.sp,
                                    color = if (sel) KbAccent else KbTextMain,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                val badge = pendingBadges[key] ?: 0
                                if (badge > 0) {
                                    Box(
                                        Modifier
                                            .padding(start = 4.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(AdminErrRed)
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            "$badge",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (!anyShown && query.isNotEmpty()) {
                    Text("没有匹配的页签", fontSize = 11.sp, color = KbTextSub,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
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
internal fun AdminHeader(title: String, subtitle: String, onRefresh: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
            if (subtitle.isNotBlank()) {
                Text(subtitle, fontSize = 11.sp, color = KbTextSub, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        // 原来是一个 24dp 的纯图标 ↻，外部测试反馈「点了不重载」——
        // 实测是命中区域太小（同一环境还有鼠标坐标漂移），加上点击后没有任何反馈，
        // 用户无法判断是没点上还是没刷新。改成带文字的小按钮 + 更大点击区。
        TextButton(
            onClick = onRefresh,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text("↻ 刷新", fontSize = 11.5.sp, color = KbAccent)
        }
    }
    HorizontalDivider(color = KbBorder)
}

@Composable
internal fun AdminChip(text: String, bg: Color, fg: Color) {
    Text(
        text,
        fontSize = 9.5.sp,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
internal fun AdminButton(label: String, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val fg = if (danger) Color(0xFFB91C1C) else KbPrimary
    Text(
        label,
        fontSize = 11.5.sp,
        color = if (enabled) fg else Color(0xFF9CA3AF),
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (!enabled) Color(0xFFF3F4F6) else if (danger) Color(0xFFFEF2F2) else Color(0xFFEEF2FF))
            .border(1.dp, if (enabled) fg.copy(alpha = 0.3f) else KbBorder, RoundedCornerShape(7.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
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
        Text(
            message, fontSize = 12.sp, color = AdminErrRed, textAlign = TextAlign.Center,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { expanded = true },
        )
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
        ) { Text(text, fontSize = 12.sp, color = Color.White, maxLines = 2) }
    }
}

/** 逐行渲染时每行都会调用，正则必须只编译一次 */
private val ADMIN_TIME_RE =
    Regex("^(\\d{4}-\\d{2}-\\d{2})T(\\d{2}:\\d{2})(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:?\\d{2})?$")

internal fun fmtAdminTime(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    // 只识别标准 ISO 时间戳；时区 / 毫秒只用于判定格式，不参与展示。
    // 其它形态（日期、已本地化文本、短串）原样返回，不再误伤任意位置的 'T'。
    val m = Regex("^(\\d{4}-\\d{2}-\\d{2})T(\\d{2}:\\d{2})(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:?\\d{2})?$")
        .matchEntire(raw)
    return if (m != null) "${m.groupValues[1]} ${m.groupValues[2]}" else raw
}
