/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.admin

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Icon

import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.data.objects
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button

import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.common.kbPress
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbWarn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 后台管理（原生）：入口按权限码显隐，与 Web 移动壳 /manage/ 路径族对齐。
 * 用户管理(USER_MANAGE) / AI 模型管理(AI_MANAGE) / 文章审核(DOC_REVIEW) /
 * 公告管理(ANNOUNCEMENT_MANAGE)。模型的新建编辑等重表单仍在 Web 端（入口置底）。
 */

// ============ 管理首页 ============

/** 管理入口描述符：数据驱动便于统一搜索过滤与增删（标题+副标题参与检索） */
private class AdminEntrySpec(
    val title: String,
    val sub: String,
    val route: String,
    val badge: Int = 0,
    val accent: Boolean = false,
)

@Composable
fun AdminHomeScreen(
    onOpen: (String) -> Unit,
    onOpenWeb: (String, String) -> Unit,
    onBack: () -> Unit
) {
    // 权限码与后端各 Controller 的 requirePerm 一一对应；ADMIN 角色额外放行仅管理员可见的模块。
    // 冷启动时 TokenStore.info 还是空的（进程内存态），这里补拉一次 me() 再渲染入口。
    val info by TokenStore.info.collectAsState()
    LaunchedEffect(Unit) {
        runCatching { KbApi.me() }.onSuccess { TokenStore.setInfo(it) }
    }
    val isAdmin = info?.optString("role") == "ADMIN"
    val isDeptLeader = info?.optBoolean("deptLeader", false) == true
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hairline = BorderStroke(0.65.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.72f))
    fun perm(p: String) = TokenStore.hasPerm(p)

    val canStats = isAdmin || perm("STATS_VIEW")
    val canReview = perm("DOC_REVIEW")
    val canAvatar = isAdmin || perm("AVATAR_REVIEW")
    val canGrading = isAdmin || perm("EXAM_MANAGE")

    var pendingReview by remember { mutableIntStateOf(0) }
    var pendingAvatar by remember { mutableIntStateOf(0) }
    var pendingGrading by remember { mutableIntStateOf(0) }
    LaunchedEffect(info) {
        if (!canStats && !canAvatar && !canGrading) return@LaunchedEffect
        coroutineScope {
            val reviewJob = if (canStats) async {
                try { KbApi.adminStats().optInt("docPending", 0) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            } else null
            val avatarJob = if (canAvatar) async {
                try { KbApi.adminPendingAvatars().length() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            } else null
            val gradingJob = if (canGrading) async {
                try { KbApi.adminGradingPending().length() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            } else null
            reviewJob?.await()?.let { pendingReview = it }
            avatarJob?.await()?.let { pendingAvatar = it }
            gradingJob?.await()?.let { pendingGrading = it }
        }
    }

    var entryQuery by remember { mutableStateOf("") }
    // 低频系统/运维/资产/软件配置默认收起，保持主视图一眼扫完且不丢任何功能；搜索时自动展开
    var showSystemMore by remember { mutableStateOf(false) }

    val qn = entryQuery.trim()
    fun hit(e: AdminEntrySpec) = qn.isEmpty() ||
        e.title.contains(qn, ignoreCase = true) || e.sub.contains(qn, ignoreCase = true)

    val dailyOps = remember(info, pendingReview, pendingAvatar, pendingGrading) {
        buildList {
            if (canStats) add(AdminEntrySpec("运营看板", "核心数据、审计与登录日志", "admin-insight"))
            if (canReview) add(AdminEntrySpec("文章审核", "待审文章通过与驳回", "admin/review", pendingReview, accent = pendingReview > 0))
            if (canAvatar) add(AdminEntrySpec("头像审核", "新头像过审与驳回", "admin-avatars", pendingAvatar, accent = pendingAvatar > 0))
            if (canGrading) add(AdminEntrySpec("阅卷", "主观题逐题打分与评语", "admin-grading", pendingGrading, accent = pendingGrading > 0))
            if (perm("POST_MANAGE")) add(AdminEntrySpec("帖子管理", "全站文章封禁与删除", "admin-docs"))
            if (isAdmin) add(AdminEntrySpec("举报处理", "用户举报核实与处置", "admin-reports"))
            if (perm("ANNOUNCEMENT_MANAGE")) add(AdminEntrySpec("公告管理", "发布、置顶与启停", "admin/announce"))
        }
    }
    val contentAndPeople = remember(info) {
        buildList {
            if (perm("USER_MANAGE")) add(AdminEntrySpec("用户管理", "账号、角色与启停", "admin/users"))
            if (perm("USER_MANAGE") || isDeptLeader) add(
                AdminEntrySpec(
                    "部门管理",
                    if (perm("USER_MANAGE")) "组织架构、建部门与成员" else "所辖部门与成员调配",
                    "admin-depts"
                )
            )
            if (perm("USER_MANAGE")) add(AdminEntrySpec("角色管理", "角色与权限分配", "admin-roles"))
            if (isAdmin) add(AdminEntrySpec("空间申请", "创建与扩容审批", "admin-spaces"))
            if (perm("TAXONOMY_MANAGE")) add(AdminEntrySpec("分类与标签", "分类树与标签维护", "admin-taxonomy"))
            if (perm("BANNED_WORDS_MANAGE")) add(AdminEntrySpec("违禁词库", "词库启停与批量加词", "admin-words"))
            if (isAdmin || perm("POST_MANAGE")) add(AdminEntrySpec("文章回收站", "恢复或彻底删除", "admin-recycle"))
        }
    }
    val aiModules = remember(info) {
        buildList {
            if (perm("AI_MANAGE")) add(AdminEntrySpec("AI 模型管理", "启停、默认模型与连通测试", "admin/ai"))
            if (perm("AI_MANAGE")) add(AdminEntrySpec("AI 能力配置", "生图、视频与 OCR 密钥", "admin-ai-caps"))
            if (perm("AI_MANAGE")) add(AdminEntrySpec("AI 反馈工作台", "命中率与未命中处置", "admin-ai-feedback"))
        }
    }
    val systemAndMore = remember(info) {
        buildList {
            if (isAdmin || perm("CORE_MAINTAIN") || perm("SITE_FEATURE_MANAGE")) add(AdminEntrySpec("功能开关", "控制各模块对外开放或收起", "admin-features"))
            if (isAdmin || perm("CORE_MAINTAIN") || perm("SYSTEM_STATUS_VIEW")) add(AdminEntrySpec("系统状态", "Redis 键值存储运行状态", "admin-system"))
            if (isAdmin || perm("ADMIN_VIEW")) add(AdminEntrySpec("检索测试", "引擎、耗时与命中明细", "admin-search-test"))
            if (isAdmin || perm("ADMIN_VIEW")) add(AdminEntrySpec("孤儿附件", "清理未被引用的上传文件", "admin-files"))
            if (isAdmin || perm("CORE_MAINTAIN")) add(AdminEntrySpec("场景模板", "按行业切换菜单叫法", "admin-scene"))
            if (isAdmin || perm("CORE_MAINTAIN")) add(AdminEntrySpec("客户端下载", "下载页开关、文案与版本", "admin-download"))
            if (isAdmin) add(AdminEntrySpec("通知外发", "Webhook 通知外发配置", "admin-notify"))
            if (isAdmin) add(AdminEntrySpec("集成中心", "TRTC Chat 离线推送", "admin-integration"))
            if (isAdmin || perm("CORE_MAINTAIN") || perm("SITE_SETTINGS_MANAGE")) add(AdminEntrySpec("邮件设置", "SMTP 发信与测试邮件", "admin-mail"))
            if (isAdmin || perm("SSO_MANAGE") || perm("CORE_MAINTAIN")) add(AdminEntrySpec("企业登录", "LDAP / AD 域账号登录", "admin-sso"))
            if (perm("ASSET_MANAGE") || isAdmin) add(AdminEntrySpec("资产管理", "固定资产台账与借还", "admin-assets"))
            if (isAdmin || perm("SOFTWARE_MANAGE")) add(AdminEntrySpec("软件库管理", "上传、上下架与删除", "admin-software"))
        }
    }

    val coreSections = listOf(
        "日常运营" to dailyOps,
        "成员与内容" to contentAndPeople,
        "AI 管理" to aiModules,
    )
    val pendingTiles = buildList {
        if (canReview) add(Triple("文章审核", pendingReview, "admin/review"))
        if (canAvatar) add(Triple("头像审核", pendingAvatar, "admin-avatars"))
        if (canGrading) add(Triple("阅卷", pendingGrading, "admin-grading"))
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        TopBar(title = "后台管理", onBack = onBack)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // 简洁胶囊搜索条（与首页语言统一）
                item(key = "admin-search") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = hairline,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null, tint = KbTextDim, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.weight(1f)) {
                                if (entryQuery.isEmpty()) {
                                    Text("搜索模块（如：审核、部门、功能开关）", fontSize = 13.sp, color = KbTextDim)
                                }
                                BasicTextField(
                                    value = entryQuery,
                                    onValueChange = { entryQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (entryQuery.isNotEmpty()) {
                                TextButton(
                                    onClick = { entryQuery = "" },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp)
                                ) { Text("清空", fontSize = 12.sp) }
                            }
                        }
                    }
                }

                // 顶部待办概览条：只把真正需要管理员立刻处理的 1~3 项放最前面
                if (qn.isEmpty() && pendingTiles.isNotEmpty()) {
                    item(key = "admin-pending-strip") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = hairline,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                pendingTiles.forEachIndexed { idx, (label, count, route) ->
                                    if (idx > 0) {
                                        Box(
                                            Modifier.width(0.6.dp).height(26.dp)
                                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                        )
                                    }
                                    Column(
                                        Modifier.weight(1f)
                                            .kbPress(scaleDown = 0.96f) { onOpen(route) }
                                            .padding(vertical = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            "$count",
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (count > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(label, fontSize = 11.5.sp, color = KbTextDim)
                                    }
                                }
                            }
                        }
                    }
                }

                var matchedAny = false
                for ((groupTitle, all) in coreSections) {
                    val shown = all.filter(::hit)
                    if (shown.isEmpty()) continue
                    matchedAny = true
                    item(key = "sec-$groupTitle") {
                        AdminSectionLabel(groupTitle)
                    }
                    item(key = "card-$groupTitle") {
                        AdminGroupedCard(shown, hairline = hairline, onOpen = onOpen)
                    }
                }

                // 低频配置默认折叠为一行入口，保持清爽且一个功能都不丢；搜索时自动展开
                val shownMore = systemAndMore.filter(::hit)
                if (shownMore.isNotEmpty()) {
                    matchedAny = true
                    val expanded = qn.isNotEmpty() || showSystemMore
                    item(key = "sec-more-toggle") {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = hairline,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable(enabled = qn.isEmpty()) { showSystemMore = !showSystemMore }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.72f else 0.7f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Filled.ToggleOn, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("系统与低频配置", fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                                        Text(
                                            "功能开关、集成、邮件、企业登录、资产与软件（${shownMore.size} 项）",
                                            fontSize = 11.5.sp, color = KbTextDim,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = if (expanded) "收起" else "展开",
                                        tint = KbTextDim,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                AnimatedVisibility(visible = expanded) {
                                    Column {
                                        shownMore.forEach { spec ->
                                            Box(
                                                Modifier.fillMaxWidth().padding(start = 58.dp).height(0.55.dp)
                                                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                            )
                                            AdminListRow(spec, isDark = isDark, onClick = { onOpen(spec.route) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (qn.isNotEmpty() && !matchedAny) {
                    item(key = "admin-empty") {
                        Text(
                            "没有找到与「$qn」相关的管理模块",
                            fontSize = 13.sp, color = KbTextDim,
                            modifier = Modifier.padding(vertical = 24.dp, horizontal = 4.dp)
                        )
                    }
                }

                // 轻量的 Web 兜底链接，不抢视觉重心
                if (qn.isEmpty()) {
                    item(key = "admin-web-footer") {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenWeb("/m/manage/users", "后台管理") }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Filled.Public, null, tint = KbTextDim, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("打开完整后台（Web 端）", fontSize = 12.5.sp, color = KbTextDim)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminSectionLabel(title: String) {
    Text(
        title,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = KbTextDim,
        modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp)
    )
}

@Composable
private fun AdminGroupedCard(
    entries: List<AdminEntrySpec>,
    hairline: BorderStroke,
    onOpen: (String) -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = hairline,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            entries.forEachIndexed { idx, spec ->
                if (idx > 0) {
                    Box(
                        Modifier.fillMaxWidth().padding(start = 58.dp).height(0.55.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    )
                }
                AdminListRow(spec, isDark = isDark, onClick = { onOpen(spec.route) })
            }
        }
    }
}

/** 每个后台模块配独立图标（单色低噪设计，与首页视觉一致）。 */
private val ADMIN_ICONS: Map<String, androidx.compose.ui.graphics.vector.ImageVector> = mapOf(
    "运营看板" to Icons.Filled.Insights,
    "文章审核" to Icons.AutoMirrored.Filled.FactCheck,
    "头像审核" to Icons.Filled.People,
    "阅卷" to Icons.AutoMirrored.Filled.FactCheck,
    "帖子管理" to Icons.AutoMirrored.Filled.Article,
    "举报处理" to Icons.Filled.Report,
    "空间申请" to Icons.Filled.Groups,
    "违禁词库" to Icons.Filled.Block,
    "文章回收站" to Icons.Filled.DeleteSweep,
    "孤儿附件" to Icons.Filled.DeleteSweep,
    "分类与标签" to Icons.Filled.Sell,
    "用户管理" to Icons.Filled.People,
    "部门管理" to Icons.Filled.Groups,
    "AI 模型管理" to Icons.Filled.SmartToy,
    "AI 能力配置" to Icons.Filled.AutoAwesome,
    "AI 反馈工作台" to Icons.Filled.Feedback,
    "功能开关" to Icons.Filled.ToggleOn,
    "系统状态" to Icons.Filled.Storage,
    "通知外发" to Icons.Filled.NotificationsActive,
    "集成中心" to Icons.Filled.Hub,
    "客户端下载" to Icons.Filled.Download,
    "场景模板" to Icons.Filled.Dashboard,
    "检索测试" to Icons.Filled.Search,
    "邮件设置" to Icons.Filled.Email,
    "企业登录" to Icons.Filled.VpnKey,
    "公告管理" to Icons.Filled.Campaign,
    "角色管理" to Icons.Filled.AdminPanelSettings,
    "资产管理" to Icons.Filled.Inventory2,
    "软件库管理" to Icons.Filled.Inventory2,
    "完整后台（Web）" to Icons.Filled.Public,
)

@Composable
private fun AdminListRow(spec: AdminEntrySpec, isDark: Boolean, onClick: () -> Unit) {
    val iconBg = if (spec.accent) {
        MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.22f else 0.11f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.72f else 0.7f)
    }
    val iconFg = if (spec.accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .kbPress(scaleDown = 0.99f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            val icon = ADMIN_ICONS[spec.title]
            if (icon != null) Icon(icon, null, tint = iconFg, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                spec.title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                spec.sub,
                fontSize = 11.5.sp,
                color = KbTextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (spec.badge > 0) {
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .background(MaterialTheme.colorScheme.error, CircleShape)
                    .padding(horizontal = 7.dp, vertical = 1.5.dp)
            ) {
                Text("${spec.badge}", fontSize = 10.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = KbTextDim.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp)
        )
    }
}

// ============ 用户管理 ============

@Composable
fun AdminUsersScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    // 后端禁止调整自己/更高权限账号的积分，这里提前按 id 隐藏自己的入口，少一次无谓点错
    val myInfo by TokenStore.info.collectAsState()
    val myId = myInfo?.optLong("id", -1L) ?: -1L
    var users by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var roleTarget by remember { mutableStateOf<JSONObject?>(null) }
    var disableTarget by remember { mutableStateOf<JSONObject?>(null) }
    var actionMsg by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var resetTarget by remember { mutableStateOf<JSONObject?>(null) }
    var resetResult by remember { mutableStateOf("") }
    var pointsTarget by remember { mutableStateOf<JSONObject?>(null) }
    var pointsDelta by remember { mutableStateOf("") }
    var pointsReason by remember { mutableStateOf("") }
    var pointsTip by remember { mutableStateOf("") }
    var profileTarget by remember { mutableStateOf<JSONObject?>(null) }
    var showImport by remember { mutableStateOf(false) }

    fun load(p: Int) {
        loading = true
        error = ""
        scope.launch {
            try {
                val r = KbApi.adminUsers(p, 20, keyword)
                users = r.optJSONArray("content")?.objects() ?: emptyList()
                total = r.optInt("totalElements", users.size)
                page = p
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load(0) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "用户管理", onBack = onBack) {
            TextButton(onClick = { showImport = true }) { Text("导入", fontSize = 13.sp) }
            TextButton(onClick = { showCreate = true }) { Text("新建", fontSize = 13.sp) }
        }
        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            placeholder = { Text("搜索用户名 / 昵称") },
            singleLine = true,
            trailingIcon = {
                TextButton(onClick = { load(0) }) { Text("搜索") }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )
        if (actionMsg.isNotEmpty()) {
            Text(
                actionMsg,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }
        if (loading) {
            KbSkeletonPage(count = 6)
        } else if (error.isNotEmpty()) {
            CenterHint(error)
        } else {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(users, key = { _, u -> u.optLong("id", 0) }) { i, u ->
                    val id = u.optLong("id", 0)
                    val enabled = u.optBoolean("enabled", true)
                    KbCard(
                        modifier = Modifier.kbItemEnter(i),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        (u.optString("displayName").ifBlank { u.optString("username") })
                                            + "（${u.optString("username")}）",
                                        fontSize = 14.sp, fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        listOfNotNull(
                                            roleCn(u.optString("role")),
                                            if (enabled) "正常" else "已禁用",
                                            u.optString("position").takeIf { it.isNotBlank() },
                                            u.optString("employeeNo").takeIf { it.isNotBlank() }?.let { "工号 $it" },
                                            "积分 ${u.optInt("points", 0)}",
                                            formatDateTime(u.optString("createdAt"))
                                        ).joinToString(" · "),
                                        fontSize = 11.sp, color = KbTextDim
                                    )
                                }
                                Switch(checked = enabled, onCheckedChange = { on ->
                                    if (!on) {
                                        // 禁用是破坏性操作，先确认（误触一次就锁住别人账号）
                                        disableTarget = u
                                    } else {
                                        scope.launch {
                                            // 只有接口成功才改本地状态：原来 runCatching 吞掉失败后仍
                                            // 更新 UI，会出现「界面显示已启用、服务端其实没变」
                                            val ok = runCatching { KbApi.adminToggleUser(id, true) }.isSuccess
                                            if (ok) {
                                                actionMsg = ""
                                                users = users.map {
                                                    if (it.optLong("id", 0) == id) JSONObject(it.toString()).put("enabled", true) else it
                                                }
                                            } else {
                                                actionMsg = "启用失败，请重试"
                                            }
                                        }
                                    }
                                })
                            }
                            // 等宽小胶囊：四个操作一排不挤（360dp 窄屏也不会折行/溢出）
                            Row(
                                Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                UserActionChip("资料", Modifier.weight(1f), enabled = enabled) { profileTarget = u }
                                UserActionChip("改角色", Modifier.weight(1f), enabled = enabled) { roleTarget = u }
                                UserActionChip("调积分", Modifier.weight(1f), enabled = id != myId) {
                                    pointsTarget = u
                                    pointsDelta = ""
                                    pointsReason = ""
                                    pointsTip = ""
                                }
                                UserActionChip("重置密码", Modifier.weight(1f)) { resetTarget = u }
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (page > 0) {
                            TextButton(onClick = { load(page - 1) }) { Text("上一页") }
                        }
                        Text("共 $total 人 · 第 ${page + 1} 页", fontSize = 12.sp,
                            color = KbTextDim, modifier = Modifier.padding(vertical = 12.dp))
                        if ((page + 1) * 20 < total) {
                            TextButton(onClick = { load(page + 1) }) { Text("下一页") }
                        }
                    }
                }
            }
        }
    }

    // 禁用账号二次确认：开关一旦拨过去就直接调接口太危险
    disableTarget?.let { u ->
        val uid = u.optLong("id", 0)
        val name = u.optString("displayName").ifBlank { u.optString("username") }
        AlertDialog(
            onDismissRequest = { disableTarget = null },
            title = { Text("禁用账号") },
            text = { Text("确定禁用「$name」吗？禁用后该用户将无法登录。") },
            confirmButton = {
                Button(onClick = {
                    disableTarget = null
                    scope.launch {
                        val ok = runCatching { KbApi.adminToggleUser(uid, false) }.isSuccess
                        if (ok) {
                            actionMsg = ""
                            users = users.map {
                                if (it.optLong("id", 0) == uid) JSONObject(it.toString()).put("enabled", false) else it
                            }
                        } else {
                            actionMsg = "禁用失败，请重试"
                        }
                    }
                }) { Text("确认禁用") }
            },
            dismissButton = {
                TextButton(onClick = { disableTarget = null }) { Text("取消") }
            }
        )
    }

    roleTarget?.let { u ->
        var role by remember { mutableStateOf(u.optString("role")) }
        AlertDialog(
            onDismissRequest = { roleTarget = null },
            title = { Text("修改角色") },
            text = {
                Column {
                    listOf("USER" to "普通用户", "ADMIN" to "管理员").forEach { (v, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { role = v }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            androidx.compose.material3.RadioButton(selected = role == v, onClick = { role = v })
                            Text(label, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        if (runCatching { KbApi.adminSetRole(u.optLong("id", 0), role) }.isSuccess) {
                            users = users.map {
                                if (it.optLong("id", 0) == u.optLong("id", 0))
                                    JSONObject(it.toString()).put("role", role) else it
                            }
                            roleTarget = null
                        } else {
                            actionMsg = "角色修改失败，请重试"
                        }
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { roleTarget = null }) { Text("取消") } }
        )
    }

    // 批量导入用户（CSV → 解析 → dryRun 校验 → 导入）
    if (showImport) {
        ImportUsersDialog(
            onDismiss = { showImport = false },
            onDone = { showImport = false; actionMsg = ""; load(0) },
        )
    }

    // 编辑用户资料（昵称/邮箱/职位/工号/个人空间开关）：不动角色与密码
    profileTarget?.let { u ->
        UserProfileDialog(
            userId = u.optLong("id", 0),
            username = u.optString("username"),
            onDismiss = { profileTarget = null },
            onSaved = { profileTarget = null; actionMsg = ""; load(page) },
        )
    }

    // 新建用户
    if (showCreate) {
        var nu by remember { mutableStateOf("") }
        var nn by remember { mutableStateOf("") }
        var np by remember { mutableStateOf("") }
        var nrole by remember { mutableStateOf("USER") }
        var nEnabled by remember { mutableStateOf(true) }
        var nPosition by remember { mutableStateOf("") }
        var nEmployeeNo by remember { mutableStateOf("") }
        var nEmail by remember { mutableStateOf("") }
        var nPersonalSpace by remember { mutableStateOf(true) }
        var tip by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) showCreate = false },
            title = { Text("新建用户", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = nu, onValueChange = { nu = it.trim() },
                        label = { Text("用户名（登录用）", fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = nn, onValueChange = { nn = it },
                        label = { Text("昵称（留空用用户名）", fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = np, onValueChange = { np = it },
                        label = { Text("初始密码（至少 8 位，含两类字符）", fontSize = 11.sp) },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = nEmail, onValueChange = { nEmail = it },
                        label = { Text("邮箱（可选）", fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = nPosition, onValueChange = { nPosition = it },
                            label = { Text("职位（可选）", fontSize = 11.sp) },
                            singleLine = true, modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = nEmployeeNo, onValueChange = { nEmployeeNo = it },
                            label = { Text("工号（可选）", fontSize = 11.sp) },
                            singleLine = true, modifier = Modifier.weight(1f)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("创建个人空间", fontSize = 12.sp)
                            Text("新用户首次登录自动建一个只属于自己的协作空间", fontSize = 10.5.sp, color = KbTextDim)
                        }
                        Switch(checked = nPersonalSpace, onCheckedChange = { nPersonalSpace = it })
                    }
                    Text("角色", fontSize = 11.sp, color = KbTextDim)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("USER" to "普通用户", "ADMIN" to "管理员").forEach { (v, label) ->
                            val on = nrole == v
                            Text(
                                label, fontSize = 12.sp,
                                color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .background(
                                        if (on) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { nrole = v }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("立即启用", fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Switch(checked = nEnabled, onCheckedChange = { nEnabled = it })
                    }
                    if (tip.isNotEmpty()) {
                        Text(tip, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        if (nu.isBlank()) { tip = "请填写用户名"; return@Button }
                        if (np.length < 8) { tip = "密码长度至少 8 位"; return@Button }
                        val npKinds = listOf(np.any { it.isLetter() }, np.any { it.isDigit() }, np.any { !it.isLetterOrDigit() }).count { it }
                        if (npKinds < 2) { tip = "密码需包含字母、数字、符号中的至少两类"; return@Button }
                        busy = true
                        scope.launch {
                            val r = runCatching {
                                val body = JSONObject()
                                    .put("username", nu)
                                    .put("displayName", nn.trim().ifBlank { nu })
                                    .put("password", np)
                                    .put("role", nrole)
                                    .put("enabled", nEnabled)
                                    .put("personalSpaceEnabled", nPersonalSpace)
                                if (nEmail.isNotBlank()) body.put("email", nEmail.trim())
                                if (nPosition.isNotBlank()) body.put("position", nPosition.trim())
                                if (nEmployeeNo.isNotBlank()) body.put("employeeNo", nEmployeeNo.trim())
                                KbApi.adminCreateUser(body)
                            }
                            busy = false
                            if (r.isSuccess) {
                                showCreate = false
                                actionMsg = ""
                                load(0)
                            } else {
                                tip = "创建失败：" + (r.exceptionOrNull()?.message ?: "请重试")
                            }
                        }
                    }
                ) { Text(if (busy) "创建中…" else "创建") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("取消") } }
        )
    }

    // 重置密码：服务端生成随机密码，这里直接把新密码显示出来（只显示一次）
    resetTarget?.let { u ->
        val name = u.optString("displayName").ifBlank { u.optString("username") }
        AlertDialog(
            onDismissRequest = { resetTarget = null; resetResult = "" },
            title = { Text(if (resetResult.isEmpty()) "重置密码" else "新密码") },
            text = {
                if (resetResult.isEmpty()) {
                    Text("确定重置「$name」的密码？旧密码立即失效。", fontSize = 13.sp)
                } else {
                    Column {
                        Text("请把新密码发给该用户，关闭后无法再次查看：", fontSize = 12.sp, color = KbTextDim)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            resetResult, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = {
                if (resetResult.isEmpty()) {
                    Button(onClick = {
                        val uid = u.optLong("id", 0)
                        scope.launch {
                            val r = runCatching { KbApi.adminResetPassword(uid) }
                            r.fold(
                                onSuccess = { resp ->
                                    val pwd = resp.optString("password").ifBlank {
                                        resp.optString("newPassword").ifBlank { "（服务端未返回，请让用户走找回密码）" }
                                    }
                                    resetResult = pwd
                                },
                                onFailure = {
                                    resetTarget = null
                                    actionMsg = "重置失败：" + (it.message ?: "请重试")
                                }
                            )
                        }
                    }) { Text("确认重置") }
                } else {
                    Button(onClick = { resetTarget = null; resetResult = "" }) { Text("知道了") }
                }
            },
            dismissButton = if (resetResult.isEmpty()) {
                { TextButton(onClick = { resetTarget = null }) { Text("取消") } }
            } else null
        )
    }

    // 调积分：可正可负，必须填事由（后端会写一条 ADJUST 明细 + 审计）
    pointsTarget?.let { u ->
        val name = u.optString("displayName").ifBlank { u.optString("username") }
        AlertDialog(
            onDismissRequest = { pointsTarget = null },
            title = { Text("调整积分") },
            text = {
                Column {
                    Text("「$name」当前积分 ${u.optInt("points", 0)}", fontSize = 12.sp, color = KbTextDim)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pointsDelta,
                        onValueChange = { raw ->
                            // 只允许「可选的一个前导负号 + 数字」：'12-3'、'--5' 过得了过滤却解析不了，
                            // 最后报「请填写非 0 的整数」看起来像值的问题，其实是格式没挡住
                            val neg = raw.startsWith("-")
                            val digits = raw.filter { c -> c.isDigit() }
                            pointsDelta = (if (neg) "-" else "") + digits
                        },
                        singleLine = true,
                        label = { Text("变动值（正数加 / 负数减）", fontSize = 11.sp) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pointsReason,
                        onValueChange = { pointsReason = it },
                        singleLine = true,
                        label = { Text("事由（必填，会记录到积分明细）", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pointsTip.isNotEmpty()) {
                        Text(pointsTip, fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val delta = pointsDelta.trim().toIntOrNull()
                    if (delta == null || delta == 0) { pointsTip = "请填写非 0 的整数"; return@Button }
                    if (pointsReason.trim().isEmpty()) { pointsTip = "请填写事由"; return@Button }
                    val uid = u.optLong("id", 0)
                    // id 缺失时拿 0 去请求只会换回「调整失败，请重试」，掩盖了数据问题
                    if (uid <= 0L) { pointsTip = "这条用户数据缺少 id，请刷新后重试"; return@Button }
                    val reason = pointsReason.trim()
                    scope.launch {
                        val ok = runCatching { KbApi.adminAdjustPoints(uid, delta, reason) }.isSuccess
                        if (ok) {
                            actionMsg = ""
                            pointsTarget = null
                            load(page) // 重新拉当前页，拿到新积分
                        } else {
                            pointsTip = "调整失败，请重试"
                        }
                    }
                }) { Text("确认调整") }
            },
            dismissButton = { TextButton(onClick = { pointsTarget = null }) { Text("取消") } }
        )
    }
}

private fun roleCn(r: String) = when (r) {
    "ADMIN" -> "管理员"
    "USER" -> "用户"
    else -> r
}

// ============ AI 模型管理 ============

@Composable
fun AdminAiScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var platforms by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var testingId by remember { mutableStateOf<Long?>(null) }
    var actionMsg by remember { mutableStateOf("") }
    var showForm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var deleteTarget by remember { mutableStateOf<JSONObject?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun load() {
        loading = true
        error = ""
        scope.launch {
            try {
                models = KbApi.adminAiModels().objects()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        load()
        // 平台列表拿不到不影响主流程（表单里就只剩手动填）
        platforms = runCatching { KbApi.adminAiPlatforms().objects() }.getOrDefault(emptyList())
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "AI 模型管理", onBack = onBack) {
            TextButton(onClick = { editing = null; showForm = true }) { Text("添加", fontSize = 13.sp) }
        }
        if (actionMsg.isNotEmpty()) {
            Text(
                actionMsg, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }
        when {
            loading -> KbSkeletonPage(count = 6)
            error.isNotEmpty() -> CenterHint(error)
            models.isEmpty() -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("还没有模型", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text("添加一个后，AI 问答、出题、OCR 就能用上", fontSize = 12.sp, color = KbTextDim)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { editing = null; showForm = true }) { Text("添加模型") }
            }
            else -> LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(models, key = { _, m -> m.optLong("id", 0) }) { i, m ->
                    val id = m.optLong("id", 0)
                    val enabled = m.optBoolean("enabled", true)
                    val isDefault = m.optBoolean("isDefault", false)
                    KbCard(
                        modifier = Modifier.kbItemEnter(i),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            m.optString("name"),
                                            fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                            maxLines = 1
                                        )
                                        if (isDefault) {
                                            Spacer(Modifier.size(6.dp))
                                            Tag("默认", KbBlue)
                                        }
                                        if (m.optBoolean("vision", false)) {
                                            Spacer(Modifier.size(4.dp))
                                            Tag("OCR", KbGreen)
                                        }
                                    }
                                    Text(
                                        m.optString("provider") + " · " + m.optString("model"),
                                        fontSize = 11.sp, color = KbTextDim, maxLines = 1
                                    )
                                }
                                Switch(checked = enabled, onCheckedChange = { on ->
                                    scope.launch {
                                        val r = runCatching { KbApi.adminToggleAiModel(id, on) }
                                        if (r.isSuccess) {
                                            models = models.map {
                                                if (it.optLong("id", 0) == id) JSONObject(it.toString()).put("enabled", on) else it
                                            }
                                        } else {
                                            actionMsg = "切换失败：" + (r.exceptionOrNull()?.message ?: "请重试")
                                        }
                                    }
                                })
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                TextButton(
                                    enabled = testingId != id,
                                    onClick = {
                                        testingId = id
                                        actionMsg = ""
                                        scope.launch {
                                            val r = runCatching { KbApi.adminTestAiModel(id) }
                                            testingId = null
                                            actionMsg = r.fold(
                                                onSuccess = { resp ->
                                                    if (resp.optBoolean("ok", false) || resp.has("latencyMs"))
                                                        "✓「${m.optString("name")}」连通正常"
                                                    else "✗ " + resp.optString("error", "测试失败")
                                                },
                                                onFailure = { "✗ " + (it.message ?: "测试失败") }
                                            )
                                        }
                                    }
                                ) { Text(if (testingId == id) "测试中…" else "测试", fontSize = 12.sp) }
                                if (!isDefault && enabled) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            val r = runCatching { KbApi.adminDefaultAiModel(id) }
                                            if (r.isSuccess) load() else actionMsg = "设置默认失败"
                                        }
                                    }) { Text("设为默认", fontSize = 12.sp) }
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { editing = m; showForm = true }) {
                                    Text("编辑", fontSize = 12.sp)
                                }
                                TextButton(onClick = { deleteTarget = m }) {
                                    Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showForm) {
        AiModelFormDialog(
            platforms = platforms,
            initial = editing,
            saving = saving,
            onDismiss = { showForm = false },
            onSave = { body ->
                scope.launch {
                    saving = true
                    val r = runCatching { KbApi.adminSaveAiModel(body) }
                    saving = false
                    if (r.isSuccess) {
                        actionMsg = ""
                        showForm = false
                        load()
                    } else {
                        actionMsg = "保存失败：" + (r.exceptionOrNull()?.message ?: "请检查填写内容")
                    }
                }
            }
        )
    }

    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除模型", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "确定删除「" + t.optString("name") + "」？删除后 AI 功能会回退到其它可用模型。",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = t.optLong("id", 0)
                        deleteTarget = null
                        scope.launch {
                            val r = runCatching { KbApi.adminDeleteAiModel(id) }
                            if (r.isSuccess) load()
                            else actionMsg = "删除失败：" + (r.exceptionOrNull()?.message ?: "请重试")
                        }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } }
        )
    }
}

/** 小标签（默认 / OCR），统一圆角底色，避免每处手写一遍 */
@Composable
private fun Tag(text: String, color: Color) {
    Text(
        text, fontSize = 10.sp, color = color,
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/**
 * 新建 / 编辑模型表单。
 *
 * 字段对齐 Web 端「AI 模型管理」：平台、显示名称、模型 ID、接口地址（仅 CUSTOM）、
 * API Key、上下文窗口、用于 OCR、启用。
 * 编辑时 API Key 留空 = 不修改（后端拿到空值不会覆盖已存的密文）。
 */
@Composable
private fun AiModelFormDialog(
    platforms: List<JSONObject>,
    initial: JSONObject?,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (JSONObject) -> Unit
) {
    val editId = initial?.optLong("id", 0) ?: 0L
    var provider by remember { mutableStateOf(initial?.optString("provider").orEmpty().ifBlank { "DEEPSEEK" }) }
    var name by remember { mutableStateOf(initial?.optString("name").orEmpty()) }
    var model by remember { mutableStateOf(initial?.optString("model").orEmpty()) }
    var baseUrl by remember { mutableStateOf(initial?.optString("baseUrl").orEmpty()) }
    var apiKey by remember { mutableStateOf("") }
    var ctx by remember { mutableStateOf((initial?.optInt("contextWindow", 32000) ?: 32000).toString()) }
    var vision by remember { mutableStateOf(initial?.optBoolean("vision", false) ?: false) }
    var enabled by remember { mutableStateOf(initial?.optBoolean("enabled", true) ?: true) }
    var tip by remember { mutableStateOf("") }
    val isCustom = provider == "CUSTOM"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (editId > 0) "编辑模型" else "添加模型",
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("平台", fontSize = 11.sp, color = KbTextDim)
                if (platforms.isEmpty()) {
                    Text(provider, fontSize = 13.sp)
                } else {
                    // 平台一旦建好就不再改（换平台等于换接口协议），编辑时置灰
                    platforms.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { p ->
                                val key = p.optString("key")
                                val on = key == provider
                                Text(
                                    p.optString("label").ifBlank { key },
                                    fontSize = 12.sp,
                                    color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .background(
                                            if (on) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceVariant,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable(enabled = editId == 0L) { provider = key }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("显示名称（留空用模型 ID）", fontSize = 11.sp) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model, onValueChange = { model = it },
                    label = { Text("模型 ID（如 deepseek-chat）", fontSize = 11.sp) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                if (isCustom) {
                    OutlinedTextField(
                        value = baseUrl, onValueChange = { baseUrl = it },
                        label = { Text("接口地址（https://…/v1）", fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = apiKey, onValueChange = { apiKey = it },
                    label = { Text(if (editId > 0) "API Key（留空不修改）" else "API Key", fontSize = 11.sp) },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ctx,
                    onValueChange = { v -> ctx = v.filter { it.isDigit() }.take(7) },
                    label = { Text("上下文窗口（tokens）", fontSize = 11.sp) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("用于图片 OCR / 视觉识别", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = vision, onCheckedChange = { vision = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("启用", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                if (tip.isNotEmpty()) {
                    Text(tip, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !saving,
                onClick = {
                    if (model.isBlank()) { tip = "请填写模型 ID"; return@Button }
                    if (editId == 0L && apiKey.isBlank()) { tip = "新建时必须填写 API Key"; return@Button }
                    if (isCustom && baseUrl.isBlank()) { tip = "自定义平台要填接口地址"; return@Button }
                    val body = JSONObject()
                        .put("provider", provider)
                        .put("model", model.trim())
                        .put("name", name.trim().ifBlank { model.trim() })
                        .put("contextWindow", ctx.toIntOrNull() ?: 32000)
                        .put("vision", vision)
                        .put("enabled", enabled)
                    if (baseUrl.isNotBlank()) body.put("baseUrl", baseUrl.trim())
                    if (apiKey.isNotBlank()) body.put("apiKey", apiKey.trim())
                    if (editId > 0) body.put("id", editId)
                    onSave(body)
                }
            ) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ============ 文章审核 ============

@Composable
fun AdminReviewScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var docs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var rejectTarget by remember { mutableStateOf<JSONObject?>(null) }
    var msg by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf("") }

    fun load() {
        loading = true
        error = ""
        scope.launch {
            try {
                docs = KbApi.adminPendingDocs().objects()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "文章审核", onBack = onBack)
        if (msg.isNotEmpty()) {
            Text(msg, fontSize = 12.sp, color = KbGreen, modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (actionError.isNotEmpty()) {
            Text(actionError, fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (loading) {
            KbSkeletonPage(count = 6)
        } else if (error.isNotEmpty()) {
            CenterHint(error)
        } else if (docs.isEmpty()) {
            CenterHint("没有待审核的文章 🎉")
        } else {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(docs, key = { i, d -> d.optLong("id", -1L).let { if (it == -1L) "review-$i" else it } }) { i, d ->
                    val id = d.optLong("id", 0)
                    KbCard(
                        modifier = Modifier.kbItemEnter(i),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(d.optString("title").ifBlank { "未命名" }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                listOfNotNull(
                                    d.str("ownerName").takeIf { it.isNotEmpty() },
                                    formatDateTime(d.optString("createdAt"))
                                ).joinToString(" · "),
                                fontSize = 11.sp, color = KbTextDim
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                                Button(onClick = {
                                    scope.launch {
                                        if (runCatching { KbApi.adminApproveDoc(id) }.isSuccess) {
                                            docs = docs.filter { it.optLong("id", 0) != id }
                                            msg = "已通过一篇"
                                        } else {
                                            actionError = "通过失败，请重试"
                                        }
                                    }
                                }) { Text("通过", fontSize = 12.sp) }
                                OutlinedButton(onClick = { rejectTarget = d }) { Text("驳回", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }
    }

    rejectTarget?.let { d ->
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { rejectTarget = null },
            title = { Text("驳回文章") },
            text = {
                Column {
                    Text(d.optString("title"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        placeholder = { Text("驳回原因（将通知作者）") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        if (reason.isBlank()) { actionError = "请填写驳回原因"; return@launch }
                        if (runCatching { KbApi.adminRejectDoc(d.optLong("id", 0), reason.trim()) }.isSuccess) {
                            docs = docs.filter { it.optLong("id", 0) != d.optLong("id", 0) }
                            rejectTarget = null
                            msg = "已驳回一篇"
                        } else {
                            actionError = "驳回失败，请重试"
                        }
                    }
                }) { Text("确认驳回") }
            },
            dismissButton = { TextButton(onClick = { rejectTarget = null }) { Text("取消") } }
        )
    }
}

// ============ 公告管理 ============

@Composable
fun AdminAnnounceScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<JSONObject?>(null) }
    var actionMsg by remember { mutableStateOf("") }
    var editError by remember { mutableStateOf("") }

    fun load() {
        loading = true
        error = ""
        scope.launch {
            try {
                list = KbApi.adminAnnouncements().objects()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "公告管理", onBack = onBack, actions = {
            TextButton(onClick = { showCreate = true }) { Text("发布", fontSize = 14.sp) }
        })
        if (actionMsg.isNotEmpty()) {
            Text(actionMsg, fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        if (loading) {
            KbSkeletonPage(count = 6)
        } else if (error.isNotEmpty()) {
            CenterHint(error)
        } else if (list.isEmpty()) {
            CenterHint("暂无公告")
        } else {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(list, key = { i, a -> a.optLong("id", -1L).let { if (it == -1L) "ann-$i" else it } }) { i, a ->
                    val id = a.optLong("id", 0)
                    val enabled = a.optBoolean("enabled", true)
                    KbCard(
                        modifier = Modifier.kbItemEnter(i),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (a.optBoolean("pinned", false)) {
                                    Text("置顶", fontSize = 10.sp, color = KbWarn,
                                        modifier = Modifier
                                            .background(KbWarn.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp))
                                    Spacer(Modifier.size(6.dp))
                                }
                                Text(
                                    a.optString("title").ifBlank { "未命名公告" },
                                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(checked = enabled, onCheckedChange = { on ->
                                    scope.launch {
                                        if (!runCatching { KbApi.adminToggleAnnouncement(id, on) }.isSuccess) {
                                            actionMsg = "状态修改失败，请重试"; return@launch
                                        }
                                        list = list.map {
                                            if (it.optLong("id", 0) == id)
                                                JSONObject(it.toString()).put("enabled", on) else it
                                        }
                                    }
                                })
                            }
                            Text(
                                a.optString("content"),
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                            Row(Modifier.padding(top = 6.dp)) {
                                TextButton(onClick = { editTarget = a }) { Text("编辑", fontSize = 12.sp) }
                                TextButton(onClick = {
                                    scope.launch {
                                        if (runCatching { KbApi.adminPinAnnouncement(id) }.isSuccess) load()
                                        else actionMsg = "置顶操作失败"
                                    }
                                }) { Text("置顶/取消", fontSize = 12.sp) }
                                TextButton(onClick = {
                                    scope.launch {
                                        if (runCatching { KbApi.adminDeleteAnnouncement(id) }.isSuccess)
                                            list = list.filter { it.optLong("id", 0) != id }
                                        else actionMsg = "删除失败，请重试"
                                    }
                                }) { Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var title by remember { mutableStateOf("") }
        var content by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("发布公告") },
            text = {
                Column {
                    OutlinedTextField(value = title, onValueChange = { title = it },
                        placeholder = { Text("标题") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = content, onValueChange = { content = it },
                        placeholder = { Text("内容") }, minLines = 3,
                        modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank()) {
                        scope.launch {
                            if (runCatching { KbApi.adminCreateAnnouncement(title.trim(), content.trim()) }.isSuccess) {
                                showCreate = false
                                load()
                            } else {
                                actionMsg = "发布失败，请重试"
                            }
                        }
                    }
                }) { Text("发布") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("取消") } }
        )
    }

    // 编辑公告：与发布共用同一套字段，保存走 PUT
    editTarget?.let { a ->
        val id = a.optLong("id", 0)
        var title by remember { mutableStateOf(a.optString("title")) }
        var content by remember { mutableStateOf(a.optString("content")) }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) editTarget = null },
            title = { Text("编辑公告", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = title, onValueChange = { title = it },
                        placeholder = { Text("标题") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = content, onValueChange = { content = it },
                        placeholder = { Text("内容") }, minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (editError.isNotEmpty()) {
                        Text(editError, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy && title.isNotBlank(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val r = runCatching { KbApi.adminUpdateAnnouncement(id, title.trim(), content.trim()) }
                            busy = false
                            if (r.isSuccess) { editTarget = null; editError = ""; load() } else { editError = "保存失败，请重试" }
                        }
                    }
                ) { Text(if (busy) "保存中…" else "保存") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("取消") } }
        )
    }
}

/**
 * 编辑用户资料：昵称 / 邮箱 / 职位 / 工号 / 个人空间开关。
 * 只走 PUT /admin/users/{id} 的资料字段，避免和角色、密码、部门那些敏感链路混在一起。
 */
@Composable
private fun UserProfileDialog(
    userId: Long,
    username: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var position by remember { mutableStateOf("") }
    var employeeNo by remember { mutableStateOf("") }
    var personalSpace by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    // 组织归属与配额（与资料字段分开提交）
    var depts by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var deptId by remember { mutableStateOf(0L) }
    var origDeptId by remember { mutableStateOf(0L) }
    var quotaGb by remember { mutableStateOf("") }
    var deptPicker by remember { mutableStateOf(false) }

    LaunchedEffect(userId) {
        loading = true
        err = ""
        try {
            val (u, deptResult) = coroutineScope {
                val uJob = async { KbApi.adminUserDetail(userId) }
                val dJob = async {
                    try {
                        Result.success(KbApi.adminDepartments().objects())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
                uJob.await() to dJob.await()
            }
            displayName = u.str("displayName")
            email = u.str("email")
            position = u.str("position")
            employeeNo = u.str("employeeNo")
            personalSpace = u.optBoolean("personalSpaceEnabled", true)
            deptId = if (u.isNull("departmentId")) 0L else u.optLong("departmentId", 0L)
            origDeptId = deptId
            val quota = u.optLong("storageQuota", 0L)
            // 0 表示系统默认，展示为空（不填即不改）
            quotaGb = if (quota > 0) String.format(java.util.Locale.ROOT, "%.2f", quota / 1024.0 / 1024.0 / 1024.0)
                .trimEnd('0').trimEnd('.') else ""
            deptResult.onSuccess { depts = it }.onFailure {
                // 部门列表拉不到却显示「未分配」，会诱导管理员误清空部门
                err = "部门列表加载失败，请稍后再试"
                loadFailed = true
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            err = e.message ?: "加载失败"
            loadFailed = true   // 没读到原资料就保存会把空串写回去清掉用户信息
        } finally {
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("编辑「$username」资料") },
        text = {
            if (loading) {
                Text("加载中…", fontSize = 12.sp, color = KbTextDim,
                    modifier = Modifier.padding(vertical = 12.dp))
            } else {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = displayName, onValueChange = { displayName = it },
                        singleLine = true, label = { Text("昵称", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = email, onValueChange = { email = it },
                        singleLine = true, label = { Text("邮箱", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = position, onValueChange = { position = it },
                            singleLine = true, label = { Text("职位", fontSize = 12.sp) },
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedTextField(
                            value = employeeNo, onValueChange = { employeeNo = it },
                            singleLine = true, label = { Text("工号", fontSize = 12.sp) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("个人空间", fontSize = 13.sp)
                            Text("开启后自动创建只属于自己的协作空间", fontSize = 11.sp, color = KbTextDim)
                        }
                        Switch(checked = personalSpace, onCheckedChange = { personalSpace = it })
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("所属部门", fontSize = 13.sp)
                            val dn = depts.firstOrNull { it.optLong("id", 0) == deptId }?.str("name").orEmpty()
                            Text(
                                if (deptId > 0L && dn.isNotBlank()) dn else "未分配",
                                fontSize = 11.sp, color = KbTextDim,
                            )
                        }
                        TextButton(onClick = { deptPicker = true }) { Text("选择", fontSize = 12.sp) }
                    }
                    OutlinedTextField(
                        value = quotaGb,
                        onValueChange = { quotaGb = it.filter { c -> c.isDigit() || c == '.' } },
                        singleLine = true,
                        label = { Text("存储配额 GB（留空不改，0 = 系统默认）", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (err.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && !loading && !loadFailed,
                onClick = {
                    busy = true
                    err = ""
                    scope.launch {
                        try {
                            val body = JSONObject()
                                .put("displayName", displayName.trim())
                                .put("email", email.trim())
                                .put("position", position.trim())
                                .put("employeeNo", employeeNo.trim())
                                .put("personalSpaceEnabled", personalSpace)
                            // 部门只在变化时带（0 视为移出部门）
                            if (deptId != origDeptId) {
                                if (deptId > 0L) body.put("departmentId", deptId)
                                else body.put("clearDepartment", true)
                            }
                            // 配额：留空不改；0 = 系统默认；其它按 GB 换算字节
                            val gb = quotaGb.trim()
                            if (gb.isNotEmpty()) {
                                val parsed = gb.toDoubleOrNull()
                                if (parsed == null || parsed < 0) {
                                    err = "存储配额填写不合法"; return@launch
                                }
                                body.put("storageQuota", (parsed * 1024.0 * 1024.0 * 1024.0).toLong())
                            }
                            // 一次 PUT 提交：只产生一条 UPDATE_USER 审计
                            KbApi.adminUpdateUser(userId, body)
                            onSaved()
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            err = "保存失败：" + (e.message ?: "")
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(if (busy) "保存中…" else "保存") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } },
    )

    // 选择所属部门（扁平列表；未分配 = 0）
    if (deptPicker) {
        AlertDialog(
            onDismissRequest = { deptPicker = false },
            title = { Text("选择所属部门") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Row(
                        Modifier.fillMaxWidth().clickable { deptId = 0L; deptPicker = false }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = deptId == 0L, onClick = { deptId = 0L; deptPicker = false })
                        Text("未分配", fontSize = 13.sp)
                    }
                    depts.forEach { d ->
                        val did = d.optLong("id", 0)
                        Row(
                            Modifier.fillMaxWidth().clickable { deptId = did; deptPicker = false }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = deptId == did, onClick = { deptId = did; deptPicker = false })
                            Text(d.str("name").ifBlank { "未命名部门" }, fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { deptPicker = false }) { Text("完成") } },
        )
    }
}

/**
 * CSV 批量导入用户：选文件 → 本地解析 → 先 dryRun 校验 → 再正式导入。
 * 后端只收「解析好的行」，Excel 请先另存为 CSV。
 */
@Composable
private fun ImportUsersDialog(
    onDismiss: () -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var fileName by remember { mutableStateOf("") }
    // 密码策略要求 ≥8 位且至少两类字符，原来预填的 123456 必然被后端拒绝
    var defaultPwd by remember { mutableStateOf("Kb@123456") }
    var createSpace by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var importDone by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // SAF 提供端可能是远程文档，readBytes 放 IO 线程，避免主线程卡死触发 ANR
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                // Excel 在中文 Windows 上默认存 GBK/GB18030：按 UTF-8 解出大量替换字符时改用 GB18030
                var text = String(bytes, Charsets.UTF_8)
                if (text.contains('\uFFFD')) text = String(bytes, java.nio.charset.Charset.forName("GB18030"))
                rows = parseUserCsv(text)
                preview = null
                importDone = null
                err = ""
                fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "已选择文件"
            } catch (e: Exception) {
                rows = emptyList()
                err = "读取失败：" + (e.message ?: "")
            }
        }
    }

    fun submit(dry: Boolean) {
        if (busy || rows.isEmpty()) return
        busy = true
        err = ""
        scope.launch {
            try {
                val arr = org.json.JSONArray()
                rows.forEach { arr.put(it) }
                val r = KbApi.adminImportUsers(arr, dry, defaultPwd, createSpace)
                if (dry) {
                    preview = r
                } else {
                    // 后端真实导入也返回逐行结果：先展示成功/跳过/失败，别直接关窗让人以为全成功
                    importDone = r
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                err = (if (dry) "校验失败：" else "导入失败：") + (e.message ?: "")
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("批量导入用户（CSV）") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "表头需有 username / 用户名；可选：昵称、邮箱、密码、角色、部门（编码、路径如 研发中心/后端组 或名称）、职位、工号。Excel 请先另存为 CSV。",
                    fontSize = 11.sp, color = KbTextDim,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            picker.launch(arrayOf("text/*", "text/csv", "application/csv", "application/vnd.ms-excel"))
                        },
                    ) { Text("选择 CSV 文件", fontSize = 12.sp) }
                    Text(
                        if (fileName.isBlank()) "未选择" else "$fileName（${rows.size} 行）",
                        fontSize = 11.sp, color = KbTextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 6.dp),
                    )
                }
                OutlinedTextField(
                    value = defaultPwd, onValueChange = { defaultPwd = it; preview = null; importDone = null }, singleLine = true,
                    label = { Text("默认密码（行内没填密码时用）", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("为导入用户创建个人空间", fontSize = 12.sp)
                        Text("默认不建，避免批量导入刷出大量空空间", fontSize = 10.5.sp, color = KbTextDim)
                    }
                    Switch(checked = createSpace, onCheckedChange = { createSpace = it; preview = null; importDone = null })
                }
                preview?.let { p ->
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            "校验：共 ${p.optInt("total")} · 可导入 ${p.optInt("created")} · 跳过 ${p.optInt("skipped")} · 失败 ${p.optInt("failed")}",
                            fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary,
                        )
                        val results = p.optJSONArray("results")
                        if (results != null) {
                            var shown = 0
                            for (i in 0 until results.length()) {
                                val row = results.optJSONObject(i) ?: continue
                                if (row.optString("status") == "failed") {
                                    if (shown < 6) {
                                        Text("第 ${row.optInt("line")} 行：${row.optString("message")}",
                                            fontSize = 10.5.sp, color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.padding(top = 2.dp))
                                    }
                                    shown++
                                }
                            }
                            if (shown > 6) {
                                Text("…还有 ${shown - 6} 条失败，请修文件后重新校验", fontSize = 10.5.sp, color = KbTextDim,
                                    modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                }
                importDone?.let { p ->
                    Spacer(Modifier.height(8.dp))
                    val failCnt = p.optInt("failed")
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                (if (failCnt > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                    .copy(alpha = 0.10f)
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            "导入完成：成功 ${p.optInt("created")} · 跳过 ${p.optInt("skipped")} · 失败 $failCnt",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (failCnt > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (err.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = rows.isNotEmpty() && !busy && importDone == null,
                onClick = { if (preview == null) submit(true) else submit(false) },
            ) {
                Text(
                    if (busy) "处理中…"
                    else if (importDone != null) "已完成"
                    else if (preview == null) "校验"
                    else "确认导入（${rows.size} 行）"
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { if (importDone != null) onDone() else onDismiss() }) {
                Text(if (importDone != null) "完成" else "取消")
            }
        },
    )
}

/** 极简 CSV 解析：支持双引号包裹、"" 转义、CRLF；空行忽略。 */
private fun parseCsvRows(text: String): List<List<String>> {
    val out = ArrayList<List<String>>()
    var cur = ArrayList<String>()
    val sb = StringBuilder()
    var inQuotes = false
    var i = 0
    fun endCell() { cur.add(sb.toString()); sb.setLength(0) }
    fun endRow() {
        endCell()
        if (cur.any { it.isNotBlank() }) out.add(cur)
        cur = ArrayList()
    }
    while (i < text.length) {
        val c = text[i]
        when {
            inQuotes && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { sb.append('"'); i++ }
            inQuotes && c == '"' -> inQuotes = false
            inQuotes -> sb.append(c)
            c == '"' -> inQuotes = true
            c == ',' -> endCell()
            c == '\r' -> {}
            c == '\n' -> endRow()
            else -> sb.append(c)
        }
        i++
    }
    if (sb.isNotEmpty() || cur.isNotEmpty()) endRow()
    return out
}

/** 把 CSV 映射成后端 ImportRow 列表（username 必填，其余列为空就不传）。 */
private fun parseUserCsv(text: String): List<JSONObject> {
    val table = parseCsvRows(text)
    if (table.isEmpty()) throw IllegalArgumentException("文件是空的")
    val header = table.first().map { it.trim().trimStart('\uFEFF').lowercase() }
    fun idx(vararg keys: String): Int {
        // 精确匹配优先；只包含匹配时排除「备用邮箱」「部门ID」这类限定列，防止把错列当成目标字段
        val exact = header.indexOfFirst { h -> keys.any { h == it } }
        if (exact >= 0) return exact
        return header.indexOfFirst { h ->
            keys.any { h.contains(it) } && !h.startsWith("备用") && !h.endsWith("id")
        }
    }
    val iUser = idx("username", "用户名", "账号", "登录名")
    if (iUser < 0) throw IllegalArgumentException("表头缺少用户名列（username / 用户名）")
    val iName = idx("displayname", "昵称", "姓名")
    val iEmail = idx("email", "邮箱")
    val iPwd = idx("password", "密码")
    val iRole = idx("role", "角色")
    val iDept = idx("department", "部门")
    val iPos = idx("position", "职位", "岗位")
    val iNo = idx("employeeno", "工号")
    return table.drop(1).mapNotNull { cells ->
        fun cell(pos: Int) = if (pos >= 0 && pos < cells.size) cells[pos].trim() else ""
        val username = cell(iUser)
        if (username.isBlank()) return@mapNotNull null
        JSONObject().apply {
            put("username", username)
            if (iName >= 0 && cell(iName).isNotEmpty()) put("displayName", cell(iName))
            if (iEmail >= 0 && cell(iEmail).isNotEmpty()) put("email", cell(iEmail))
            if (iPwd >= 0 && cell(iPwd).isNotEmpty()) put("password", cell(iPwd))
            if (iRole >= 0 && cell(iRole).isNotEmpty()) put("role", cell(iRole).uppercase())
            if (iDept >= 0 && cell(iDept).isNotEmpty()) put("department", cell(iDept))
            if (iPos >= 0 && cell(iPos).isNotEmpty()) put("position", cell(iPos))
            if (iNo >= 0 && cell(iNo).isNotEmpty()) put("employeeNo", cell(iNo))
        }
    }
}

/** 用户卡片底部操作：等宽小胶囊（比 OutlinedButton 更矮更紧凑，四个一排不溢出）。 */
@Composable
private fun UserActionChip(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .border(
                1.dp,
                if (enabled) accent.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                RoundedCornerShape(9.dp),
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 11.5.sp,
            color = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
