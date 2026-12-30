package com.kb.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// 管理模块（2026-11-16）：看板 / 审核 / 用户 / 部门 / 公告 / 审计 / 登录日志
//   权限全部由后端判定（ADMIN 或细粒度码），403 文案原样透出；
//   只做日常运维能闭环的轻操作，重配置（外观/水印/SSO/AI 模型…）仍回 Web 端。
//   列表均取第一页 50 条（不做翻页），避免客户端变成半个后台。




// ---------------- 用户 ----------------

@Composable
internal fun UsersTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(0) }
    var size by remember { mutableStateOf(20) }
    var users by remember { mutableStateOf<List<AdminUserItem>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    // 「管理」对话框的目标用户（改角色 / 调积分 / 重置密码）
    var acting by remember { mutableStateOf<AdminUserItem?>(null) }
    // 「资料」对话框：昵称/邮箱/职位/工号/个人空间
    var profileTarget by remember { mutableStateOf<AdminUserItem?>(null) }
    // 批量启用 / 停用：后端只有单个 toggle，逐个调用后汇总
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var batchBusy by remember { mutableStateOf(false) }

    fun runBatch(enabled: Boolean) {
        val ids = selected.toList()
        if (ids.isEmpty() || batchBusy) return
        batchBusy = true
        scope.launch {
            var ok = 0
            var fail = 0
            var firstErr: String? = null
            for (id in ids) {
                try {
                    api.setUserEnabled(session.token, id, enabled)
                    ok++
                } catch (e: java.util.concurrent.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail++
                    if (firstErr == null) firstErr = e.message
                }
            }
            selected = emptySet()
            batchBusy = false
            toast = if (fail == 0) "已${if (enabled) "启用" else "停用"} $ok 人"
            else "成功 $ok 人，失败 $fail 人（${firstErr ?: "未知原因"}）"
            tick++
        }
    }

    LaunchedEffect(session.server, session.token, tick, q, page, size) {
        selected = emptySet()   // 换页 / 搜索 / 刷新 / 换账号后清空选择，避免批量到看不见的人
        loading = true
        err = null
        try {
            val box = api.adminUsersPage(session.token, q.trim(), page, size)
            users = box.items
            total = box.total
            // 当前页被删空（或搜索后总量变小）时自动退回最后一页，避免空列表假象
            if (users.isEmpty() && page > 0 && box.total > 0) {
                page = ((box.total - 1) / size).toInt().coerceAtLeast(0)
            }
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2400); toast = null } }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("用户管理", "共 $total 人 · 支持资料编辑、角色积分调整与批量启停", onRefresh = { tick++ })
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchBox(q, { q = it; page = 0 }, Modifier.width(280.dp), "搜索用户名 / 姓名 / 工号")
            Spacer(Modifier.weight(1f))
            if (selected.isEmpty() && users.isNotEmpty()) {
                val adminOnPage = users.count { it.role.equals("ADMIN", true) }
                val disabledOnPage = users.count { !it.enabled }
                AdminChip("本页 ${users.size} 人", KbBg, KbTextSub)
                if (adminOnPage > 0) AdminChip("管理员 $adminOnPage", KbPrimary.copy(alpha = 0.1f), KbPrimary)
                if (disabledOnPage > 0) AdminChip("已停用 $disabledOnPage", Color(0xFFFEF2F2), Color(0xFFB91C1C))
            }
        }
        HorizontalDivider(color = KbBorder)
        if (selected.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(KbPrimary.copy(alpha = 0.08f))
                    .border(1.dp, KbPrimary.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已选 ${selected.size} 人", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = KbPrimary)
                Spacer(Modifier.width(12.dp))
                AdminButton("全选本页", enabled = !batchBusy) { selected = users.map { it.id }.toSet() }
                Spacer(Modifier.width(6.dp))
                AdminButton(if (batchBusy) "处理中…" else "批量停用", danger = true, enabled = !batchBusy) { runBatch(false) }
                Spacer(Modifier.width(6.dp))
                AdminButton(if (batchBusy) "处理中…" else "批量启用", enabled = !batchBusy) { runBatch(true) }
                Spacer(Modifier.weight(1f))
                AdminButton("取消选择", enabled = !batchBusy) { selected = emptySet() }
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = if (selected.isNotEmpty()) 0.dp else 12.dp, bottom = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
        ) {
            KbTableHead(listOf("" to 0.4f, "用户" to 2.7f, "角色" to 0.85f, "积分" to 0.75f, "注册时间" to 1.35f, "操作" to 2.25f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList()
                    err != null -> AdminError(err ?: "", { tick++ })
                    users.isEmpty() -> AdminHint("没有匹配的用户")
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(users, key = { it.id }) { u ->
                            KbTableRow {
                                val checked = u.id in selected
                                Box(
                                    Modifier
                                        .size(16.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (checked) KbAccent else Color.Transparent)
                                        .border(1.dp, if (checked) KbAccent else KbBorder, RoundedCornerShape(4.dp))
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable {
                                            selected = if (checked) selected - u.id else selected + u.id
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (checked) Text("✓", fontSize = 10.sp, color = Color.White)
                                }
                                Row(Modifier.weight(2.7f), verticalAlignment = Alignment.CenterVertically) {
                                    val isAdminUser = u.role.equals("ADMIN", true)
                                    val avatarTint = when {
                                        !u.enabled -> Color(0xFF94A3B8)
                                        isAdminUser -> KbPrimary
                                        else -> Color(0xFF2563EB)
                                    }
                                    val nameLabel = u.displayName.ifBlank { u.username }
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(avatarTint.copy(alpha = 0.12f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            nameLabel.take(1).uppercase(),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = avatarTint,
                                        )
                                    }
                                    Spacer(Modifier.width(9.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                nameLabel,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (u.enabled) KbTextMain else Color(0xFF9CA3AF),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (!u.enabled) {
                                                Spacer(Modifier.width(6.dp))
                                                KbTag("已停用", KbTone.Danger)
                                            }
                                        }
                                        Spacer(Modifier.height(1.dp))
                                        val subMeta = buildString {
                                            append("@").append(u.username)
                                            if (u.position.isNotBlank()) append(" · ").append(u.position)
                                            if (u.employeeNo.isNotBlank()) append(" · 工号 ").append(u.employeeNo)
                                        }
                                        Text(
                                            subMeta,
                                            fontSize = 10.5.sp,
                                            color = KbTextSub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Box(Modifier.weight(0.85f)) {
                                    KbTag(
                                        if (u.role.equals("ADMIN", true)) "管理员" else "用户",
                                        if (u.role.equals("ADMIN", true)) KbTone.Primary else KbTone.Neutral,
                                    )
                                }
                                Text(
                                    "${u.points}",
                                    modifier = Modifier.weight(0.75f),
                                    fontSize = 12.sp,
                                    color = KbTextMain,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    fmtAdminTime(u.createdAt),
                                    modifier = Modifier.weight(1.35f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(Modifier.weight(2.25f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AdminButton("资料", enabled = !busy) { profileTarget = u }
                                    AdminButton("管理", enabled = !busy) { acting = u }
                                    AdminButton(if (u.enabled) "停用" else "启用", danger = u.enabled, enabled = !busy) {
                                        scope.launch {
                                            busy = true
                                            try {
                                                api.setUserEnabled(session.token, u.id, !u.enabled)
                                                users = users.map { if (it.id == u.id) it.copy(enabled = !u.enabled) else it }
                                                toast = if (u.enabled) "已停用 ${u.username}" else "已启用 ${u.username}"
                                            } catch (e: Exception) {
                                                e.rethrowCancel()
                                                toast = e.message ?: "操作失败"
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = KbBorder)
            KbPager(
                total = total,
                page = page,
                size = size,
                onPage = { page = it },
                onSize = { size = it; page = 0 },
            )
            Text(
                "提示：「资料」可改昵称/邮箱/职位/工号/部门/配额/个人空间；「管理」可改角色/调积分/重置密码。自定义角色请前往「角色管理」。",
                fontSize = 10.5.sp,
                color = KbTextSub,
                modifier = Modifier.fillMaxWidth().background(AdminRailBg).padding(horizontal = 16.dp, vertical = 7.dp),
            )
        }
    }
    acting?.let { u ->
        UserActionDialog(
            session = session,
            user = u,
            onClose = { acting = null },
            onChanged = { tick++ },
        )
    }
    profileTarget?.let { u ->
        UserProfileDialog(
            session = session,
            user = u,
            onClose = { profileTarget = null },
            onSaved = { tick++; toast = "已更新 ${u.username} 的资料" },
        )
    }
    AdminToast(toast)
}

/**
 * 用户管理对话框：改角色 / 调积分 / 重置密码。
 *
 * 这三件事以前必须开 Web —— 后端接口早已就绪（PUT /users/{id}、POST /points、POST /reset-password），
 * 只是桌面端没做 UI。按「点一下即生效」设计，不弹二次确认：都可撤销，且后端都会写审计日志。
 */
@Composable
private fun UserActionDialog(
    session: Session,
    user: AdminUserItem,
    onClose: () -> Unit,
    onChanged: () -> Unit,
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var role by remember { mutableStateOf(user.role.uppercase().ifBlank { "USER" }) }
    var delta by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("管理员调整") }
    var note by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }

    KbDialog(
        onDismissRequest = onClose,
        title = {
            Text(
                "管理 · ${user.displayName.ifBlank { user.username }}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(Modifier.width(420.dp)) {
                Text(
                    "${user.username} · 当前 ${user.points} 积分 · ${if (user.enabled) "正常" else "已停用"}",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
                if (note.isNotEmpty()) {
                    Text(note, fontSize = 11.5.sp, color = AdminErrRed, modifier = Modifier.padding(top = 4.dp))
                }

                Spacer(Modifier.height(14.dp))
                Text("角色（点一下即生效，会写审计日志）", fontSize = 11.5.sp, color = KbTextSub)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in listOf("USER", "ADMIN")) {
                        val selected = role == r
                        AdminButton(
                            (if (r == "ADMIN") "管理员" else "普通用户") + if (selected) " ✓" else "",
                            enabled = !busy && !selected,
                        ) {
                            busy = true
                            scope.launch {
                                try {
                                    api.setUserRole(session.token, user.id, r)
                                    role = r
                                    note = "已改为「${if (r == "ADMIN") "管理员" else "普通用户"}」"
                                    onChanged()
                                } catch (e: Exception) {
                                    e.rethrowCancel()
                                    note = e.message ?: "改角色失败"
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("调整积分（可填负数扣分）", fontSize = 11.5.sp, color = KbTextSub)
                Row(
                    Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = delta,
                        onValueChange = { delta = it.filter { ch -> ch.isDigit() || ch == '-' } },
                        modifier = Modifier.width(100.dp),
                        singleLine = true,
                        placeholder = { Text("±积分", fontSize = 11.5.sp, color = KbTextSub) },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("原因（写入积分明细）", fontSize = 11.5.sp, color = KbTextSub) },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                    )
                    AdminButton("提交", enabled = !busy && (delta.toIntOrNull() ?: 0) != 0) {
                        val d = delta.toIntOrNull() ?: return@AdminButton
                        busy = true
                        scope.launch {
                            try {
                                api.adjustUserPoints(session.token, user.id, d, reason.trim().ifBlank { "管理员调整" })
                                note = "已${if (d > 0) "加" else "扣"} ${kotlin.math.abs(d)} 积分"
                                delta = ""
                                onChanged()
                            } catch (e: Exception) {
                                e.rethrowCancel()
                                note = e.message ?: "调整失败"
                            } finally {
                                busy = false
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("重置密码", fontSize = 11.5.sp, color = KbTextSub)
                Spacer(Modifier.height(6.dp))
                if (newPwd.isEmpty()) {
                    AdminButton("生成新密码", danger = true, enabled = !busy) {
                        busy = true
                        scope.launch {
                            try {
                                val pwd = api.resetUserPassword(session.token, user.id)
                                if (pwd.isBlank()) note = "后端未返回新密码" else newPwd = pwd
                            } catch (e: Exception) {
                                e.rethrowCancel()
                                note = e.message ?: "重置失败"
                            } finally {
                                busy = false
                            }
                        }
                    }
                } else {
                    Text(newPwd, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    Text(
                        "只显示这一次，请立即转告用户并让其自行修改",
                        fontSize = 10.5.sp,
                        color = Color(0xFFB45309),
                    )
                }
            }
        },
        dismissButton = { AdminButton("关闭") { onClose() } },
    )
}

// ---------------- 部门（只读树） ----------------

@Composable
internal fun DepartmentsTab(session: Session, canManageStructure: Boolean = true) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var depts by remember { mutableStateOf<List<DeptItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var editOpen by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<DeptItem?>(null) }
    var memberTarget by remember { mutableStateOf<DeptItem?>(null) }
    var confirmDelete by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var deptQ by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("all") }   // all / enabled / disabled
    var collapsedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    LaunchedEffect(toast) { if (toast != null) { delay(2400); toast = null } }

    // 切换服务器/账号：部门树与各个弹窗目标都属于上一个会话，清掉后再拉（旧部门 id 不能带着删除）
    LaunchedEffect(session.server, session.token) {
        depts = emptyList()
        editOpen = false
        editTarget = null
        memberTarget = null
        confirmDelete = null
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            depts = api.adminDepartments(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    // 扁平 → 树（记录是否有子部门、支持折叠与关键词筛选）
    val childMap = remember(depts) { depts.groupBy { it.parentId } }
    val roots = remember(depts) {
        depts.filter { it.parentId == null || depts.none { p -> p.id == it.parentId } }
    }
    val rootCount = roots.size
    val disabledCount = remember(depts) { depts.count { it.status.equals("DISABLED", ignoreCase = true) } }
    val totalPeople = remember(roots) { roots.sumOf { it.totalCount } }

    val rows = remember(depts, childMap, roots, deptQ, statusFilter, collapsedIds) {
        val kw = deptQ.trim().lowercase()
        val filtering = kw.isNotEmpty() || statusFilter != "all"
        val out = ArrayList<Pair<DeptItem, Int>>(depts.size)
        val seen = HashSet<Long>()
        fun matches(d: DeptItem): Boolean {
            val isDis = d.status.equals("DISABLED", ignoreCase = true)
            val okStatus = when (statusFilter) {
                "enabled" -> !isDis
                "disabled" -> isDis
                else -> true
            }
            val okKw = kw.isEmpty() ||
                d.name.lowercase().contains(kw) ||
                (d.code?.lowercase()?.contains(kw) == true) ||
                (d.leaderName?.lowercase()?.contains(kw) == true)
            return okStatus && okKw
        }
        fun walk(d: DeptItem, depth: Int) {
            if (!seen.add(d.id) || depth > 20) return
            if (!filtering || matches(d)) out.add(d to depth)
            if (filtering || d.id !in collapsedIds) {
                childMap[d.id].orEmpty().sortedBy { it.sortOrder }.forEach { walk(it, depth + 1) }
            }
        }
        roots.sortedBy { it.sortOrder }.forEach { walk(it, 0) }
        depts.filterNot { it.id in seen }.forEach { if (!filtering || matches(it)) out.add(it to 0) }
        out
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            "部门管理",
            if (canManageStructure) "组织架构树 · 支持增删改与成员调配" else "部门负责人视图 · 所辖部门管理",
            onRefresh = { tick++ },
            actions = {
                if (canManageStructure) {
                    AdminButton("+ 新建部门", enabled = !busy, primary = true) { editTarget = null; editOpen = true }
                }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> Box(Modifier.padding(20.dp)) { KbSkeletonList(rows = 6) }
                err != null -> AdminError(err ?: "", { tick++ })
                depts.isEmpty() -> AdminHint(
                    if (canManageStructure) "还没有部门\n点右上角「+ 新建部门」添加根部门"
                    else "当前没有你负责的部门",
                )
                else -> Column(
                    Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 顶部 KPI 概览卡：一眼掌握组织规模
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DeptKpiCard("全部部门", "${depts.size}", Color(0xFF4F46E5), Modifier.weight(1f))
                        DeptKpiCard("一级部门", "$rootCount", Color(0xFF2563EB), Modifier.weight(1f))
                        DeptKpiCard("在编人次", "$totalPeople", Color(0xFF059669), Modifier.weight(1f))
                        DeptKpiCard(
                            "已停用",
                            "$disabledCount",
                            if (disabledCount > 0) Color(0xFFD97706) else Color(0xFF6B7280),
                            Modifier.weight(1f),
                        )
                    }

                    // 筛选栏
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SearchBox(deptQ, { deptQ = it }, Modifier.width(240.dp), "搜索名称 / 编码 / 负责人")
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(KbBg)
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            SortChip("全部", statusFilter == "all") { statusFilter = "all" }
                            SortChip("启用中", statusFilter == "enabled") { statusFilter = "enabled" }
                            SortChip("已停用", statusFilter == "disabled") { statusFilter = "disabled" }
                        }
                        Spacer(Modifier.weight(1f))
                        val parentIds = depts.filter { !childMap[it.id].isNullOrEmpty() }.map { it.id }.toSet()
                        if (parentIds.isNotEmpty() && deptQ.isBlank() && statusFilter == "all") {
                            val allCollapsed = parentIds.all { it in collapsedIds }
                            TextButton(
                                onClick = { collapsedIds = if (allCollapsed) emptySet() else parentIds },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) {
                                Text(if (allCollapsed) "展开全部" else "收起全部", fontSize = 11.5.sp, color = KbTextSub)
                            }
                        }
                    }

                    // 组织树白卡容器
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
                    ) {
                        if (rows.isEmpty()) {
                            AdminHint("没有符合筛选条件的部门")
                        } else {
                            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                                items(rows.size, key = { rows[it].first.id }) { i ->
                                    val (d, depth) = rows[i]
                                    val hasChildren = !childMap[d.id].isNullOrEmpty()
                                    val isCollapsed = d.id in collapsedIds
                                    val disabled = d.status.equals("DISABLED", ignoreCase = true)
                                    val rowInteraction = remember { MutableInteractionSource() }
                                    val rowHovered by rowInteraction.collectIsHoveredAsState()
                                    if (i > 0) {
                                        Box(
                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                                .height(1.dp).background(KbBorder.copy(alpha = 0.65f)),
                                        )
                                    }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(54.dp)
                                            .background(if (rowHovered) Color(0xFF111827).copy(alpha = 0.025f) else Color.Transparent)
                                            .hoverable(rowInteraction)
                                            .padding(start = 16.dp, end = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        // 缩进树形引导线（Canvas L 型连线）
                                        if (depth > 0) {
                                            val indentWidth = (depth * 22).dp
                                            Canvas(Modifier.width(indentWidth).fillMaxHeight()) {
                                                val step = 22.dp.toPx()
                                                val lineX = (depth - 1) * step + step * 0.5f
                                                val midY = size.height / 2f
                                                val lineColor = Color(0xFFE2E8F0)
                                                for (lvl in 0 until depth - 1) {
                                                    val x = lvl * step + step * 0.5f
                                                    drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.2f)
                                                }
                                                drawLine(lineColor, Offset(lineX, 0f), Offset(lineX, midY), strokeWidth = 1.2f)
                                                drawLine(lineColor, Offset(lineX, midY), Offset(size.width - 2.dp.toPx(), midY), strokeWidth = 1.2f)
                                            }
                                        }
                                        // 折叠箭头
                                        Box(
                                            Modifier
                                                .size(20.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .let { m ->
                                                    if (hasChildren && deptQ.isBlank() && statusFilter == "all") {
                                                        m.pointerHoverIcon(PointerIcon.Hand).clickable {
                                                            collapsedIds = if (isCollapsed) collapsedIds - d.id else collapsedIds + d.id
                                                        }
                                                    } else m
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (hasChildren && deptQ.isBlank() && statusFilter == "all") {
                                                AdminChevron(
                                                    KbTextSub,
                                                    Modifier.size(10.dp).rotate(if (isCollapsed) -90f else 0f),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(4.dp))
                                        // 部门节点色块徽章
                                        val nodeColor = when {
                                            disabled -> Color(0xFF94A3B8)
                                            depth == 0 -> KbPrimary
                                            depth == 1 -> Color(0xFF2563EB)
                                            else -> Color(0xFF0891B2)
                                        }
                                        Box(
                                            Modifier
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(nodeColor.copy(alpha = 0.11f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                d.name.ifBlank { "部" }.take(1),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = nodeColor,
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        // 名称 + 编码 + 状态 + 负责人
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            ) {
                                                Text(
                                                    d.name.ifBlank { "（未命名）" },
                                                    fontSize = if (depth == 0) 13.5.sp else 13.sp,
                                                    fontWeight = if (depth == 0) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = if (disabled) KbTextSub else KbTextMain,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                val code = d.code
                                                if (!code.isNullOrBlank()) {
                                                    AdminChip(code, Color(0xFFF1F5F9), Color(0xFF475569))
                                                }
                                                if (disabled) {
                                                    KbTag("已停用", KbTone.Neutral)
                                                }
                                            }
                                            if (!d.leaderName.isNullOrBlank()) {
                                                Spacer(Modifier.height(2.dp))
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    Box(
                                                        Modifier
                                                            .size(14.dp)
                                                            .clip(CircleShape)
                                                            .background(KbPrimary.copy(alpha = 0.14f)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(
                                                            d.leaderName.take(1).uppercase(),
                                                            fontSize = 8.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = KbPrimary,
                                                        )
                                                    }
                                                    Text(
                                                        "负责人：${d.leaderName}",
                                                        fontSize = 11.sp,
                                                        color = KbTextSub,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                        // 人数胶囊
                                        val countLabel = if (d.totalCount != d.directCount) {
                                            "直属 ${d.directCount} / 共 ${d.totalCount} 人"
                                        } else {
                                            "${d.directCount} 人"
                                        }
                                        AdminChip(countLabel, Color(0xFFEFF6FF), Color(0xFF1D4ED8))
                                        Spacer(Modifier.width(12.dp))
                                        // 右侧操作区
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (canManageStructure) {
                                                AdminButton("编辑", enabled = !busy) { editTarget = d; editOpen = true }
                                            }
                                            AdminButton("成员", enabled = !busy) { memberTarget = d }
                                            if (canManageStructure) {
                                                if (confirmDelete == d.id) {
                                                    AdminButton("确认删除", danger = true, enabled = !busy) {
                                                        busy = true
                                                        scope.launch {
                                                            try {
                                                                api.deleteDepartment(session.token, d.id)
                                                                confirmDelete = null
                                                                toast = "已删除「${d.name}」"
                                                                tick++
                                                            } catch (e: Exception) {
                                                                e.rethrowCancel()
                                                                toast = e.message ?: "删除失败"
                                                            } finally {
                                                                busy = false
                                                            }
                                                        }
                                                    }
                                                    AdminButton("取消", enabled = !busy) { confirmDelete = null }
                                                } else {
                                                    AdminButton("删除", danger = true, enabled = !busy) { confirmDelete = d.id }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(KbBorder.copy(alpha = 0.7f)))
                        Text(
                            if (canManageStructure) "提示：支持新建/编辑部门（含上级部门与负责人指定）、删除、搜索折叠与成员调配。"
                            else "部门负责人视图：可在所辖部门范围内查看、调入或移出成员。",
                            fontSize = 11.sp,
                            color = KbTextSub,
                            modifier = Modifier.fillMaxWidth().background(AdminRailBg).padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
    if (editOpen && canManageStructure) {
        DeptEditDialog(
            session = session,
            target = editTarget,
            allDepts = depts,
            onClose = { editOpen = false },
            onSaved = { msg -> toast = msg; editOpen = false; tick++ },
        )
    }
    memberTarget?.let { d ->
        DeptMemberDialog(
            session = session,
            dept = d,
            allDepts = depts,
            canManageStructure = canManageStructure,
            onClose = { memberTarget = null },
            onSaved = { msg -> toast = msg; memberTarget = null; tick++ },
        )
    }
    AdminToast(toast)
}

@Composable
private fun DeptKpiCard(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(accent),
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, fontSize = 11.sp, color = KbTextSub)
            Spacer(Modifier.height(2.dp))
            Text(
                value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = KbTextMain,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

/**
 * 新建 / 编辑部门：支持名称、编码、排序、上级部门（自动排除自身及子孙防成环）与部门负责人指定。
 */
@Composable
private fun DeptEditDialog(
    session: Session,
    target: DeptItem?,
    allDepts: List<DeptItem>,
    onClose: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(target?.name.orEmpty()) }
    var code by remember { mutableStateOf(target?.code.orEmpty()) }
    var sort by remember { mutableStateOf((target?.sortOrder ?: 0).toString()) }
    var pickedParentId by remember { mutableStateOf<Long?>(target?.parentId) }
    var parentMenuOpen by remember { mutableStateOf(false) }

    var pickedLeaderId by remember { mutableStateOf<Long?>(target?.leaderId) }
    var pickedLeaderLabel by remember {
        mutableStateOf(
            when {
                target?.leaderId == null -> ""
                !target.leaderName.isNullOrBlank() -> target.leaderName
                !target.leaderUsername.isNullOrBlank() -> "@${target.leaderUsername}"
                else -> "用户 #${target.leaderId}"
            }
        )
    }
    var leaderQ by remember { mutableStateOf("") }
    var leaderSearching by remember { mutableStateOf(false) }
    var leaderCandidates by remember { mutableStateOf<List<AdminUserItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val creating = target == null

    // 计算可选上级部门（排除自身与所有后代部门，避免成环）
    val validParents = remember(allDepts, target?.id) {
        val blocked = HashSet<Long>()
        if (target != null) {
            blocked.add(target.id)
            var changed = true
            while (changed) {
                changed = false
                for (d in allDepts) {
                    if (d.parentId != null && d.parentId in blocked && blocked.add(d.id)) {
                        changed = true
                    }
                }
            }
        }
        val childMap = allDepts.groupBy { it.parentId }
        val ordered = ArrayList<Pair<DeptItem, Int>>()
        val seen = HashSet<Long>()
        fun walk(d: DeptItem, depth: Int) {
            if (d.id in blocked || !seen.add(d.id) || depth > 20) return
            ordered.add(d to depth)
            childMap[d.id].orEmpty().sortedBy { it.sortOrder }.forEach { walk(it, depth + 1) }
        }
        allDepts.filter { it.parentId == null || allDepts.none { p -> p.id == it.parentId } }
            .sortedBy { it.sortOrder }
            .forEach { walk(it, 0) }
        ordered
    }
    val parentLabel = if (pickedParentId == null) {
        "顶级（根部门）"
    } else {
        validParents.firstOrNull { it.first.id == pickedParentId }?.first?.name
            ?: allDepts.firstOrNull { it.id == pickedParentId }?.name
            ?: "部门 #$pickedParentId"
    }

    LaunchedEffect(leaderQ) {
        val kw = leaderQ.trim()
        if (kw.isEmpty()) {
            leaderCandidates = emptyList()
            leaderSearching = false
            return@LaunchedEffect
        }
        leaderSearching = true
        delay(250)
        try {
            leaderCandidates = api.adminUsersPage(session.token, kw, 0, 10).items
        } catch (e: Exception) {
            e.rethrowCancel()
            leaderCandidates = emptyList()
        } finally {
            leaderSearching = false
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = {
            Text(
                if (creating) "新建部门" else "编辑部门 · ${target.name}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(Modifier.width(420.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "可设置名称、编码、排序、所属上级部门与负责人（服务端自动校验防成环与层级上限）",
                    fontSize = 11.sp,
                    color = KbTextSub,
                )
                if (note.isNotEmpty()) {
                    Text(note, fontSize = 11.5.sp, color = AdminErrRed, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("部门名称", fontSize = 11.5.sp) },
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("编码（可空）", fontSize = 11.5.sp) },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                    )
                    OutlinedTextField(
                        value = sort,
                        onValueChange = { sort = it.filter { ch -> ch.isDigit() || ch == '-' } },
                        modifier = Modifier.width(110.dp),
                        singleLine = true,
                        label = { Text("排序", fontSize = 11.5.sp) },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("上级部门", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
                Spacer(Modifier.height(4.dp))
                Box {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFF8FAFC))
                            .border(1.dp, KbBorder, RoundedCornerShape(8.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { parentMenuOpen = true }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(parentLabel, fontSize = 12.5.sp, color = KbTextMain, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("▾", fontSize = 11.sp, color = KbTextSub)
                    }
                    DropdownMenu(
                        expanded = parentMenuOpen,
                        onDismissRequest = { parentMenuOpen = false },
                        modifier = Modifier.heightIn(max = 260.dp),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    (if (pickedParentId == null) "● " else "") + "顶级（根部门）",
                                    fontSize = 12.sp,
                                    color = if (pickedParentId == null) KbPrimary else KbTextMain,
                                )
                            },
                            onClick = { pickedParentId = null; parentMenuOpen = false },
                        )
                        validParents.forEach { (pd, depth) ->
                            val indent = "　".repeat(depth.coerceAtMost(6))
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        (if (pickedParentId == pd.id) "● " else "") + indent + pd.name,
                                        fontSize = 12.sp,
                                        color = if (pickedParentId == pd.id) KbPrimary else KbTextMain,
                                    )
                                },
                                onClick = { pickedParentId = pd.id; parentMenuOpen = false },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "部门负责人",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = KbTextSub,
                        modifier = Modifier.weight(1f),
                    )
                    if (pickedLeaderId != null) {
                        Text(
                            "清除",
                            fontSize = 11.sp,
                            color = AdminErrRed,
                            modifier = Modifier
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { pickedLeaderId = null; pickedLeaderLabel = "" },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                if (pickedLeaderId != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(KbPrimary.copy(alpha = 0.08f))
                            .border(1.dp, KbPrimary.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("当前负责人：$pickedLeaderLabel", fontSize = 12.sp, color = KbPrimary, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                OutlinedTextField(
                    value = leaderQ,
                    onValueChange = { leaderQ = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("输入用户名或昵称搜索以指派负责人…", fontSize = 11.5.sp, color = KbTextSub) },
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                )
                if (leaderQ.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFF8FAFC))
                            .border(1.dp, KbBorder, RoundedCornerShape(8.dp))
                            .padding(vertical = 4.dp),
                    ) {
                        when {
                            leaderSearching -> Text("搜索中…", fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                            leaderCandidates.isEmpty() -> Text("未找到匹配用户", fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                            else -> leaderCandidates.forEach { u ->
                                val uLabel = u.displayName.ifBlank { u.username }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable {
                                            pickedLeaderId = u.id
                                            pickedLeaderLabel = "$uLabel（@${u.username}）"
                                            leaderQ = ""
                                            leaderCandidates = emptyList()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(uLabel, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                                    Spacer(Modifier.width(6.dp))
                                    Text("@${u.username}", fontSize = 11.sp, color = KbTextSub)
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { AdminButton("取消", enabled = !busy) { onClose() } },
        confirmButton = {
            AdminButton(if (busy) "保存中…" else "保存", enabled = !busy && name.isNotBlank()) {
                busy = true
                note = ""
                scope.launch {
                    try {
                        val order = sort.toIntOrNull()
                        val codeOrNull = code.trim().ifBlank { if (target == null) null else "" }
                        if (target == null) {
                            api.createDepartment(
                                session.token,
                                name.trim(),
                                codeOrNull,
                                pickedParentId,
                                order,
                                null,
                                leaderId = pickedLeaderId,
                            )
                            onSaved("已新建「${name.trim()}」")
                        } else {
                            val clearParent = target.parentId != null && pickedParentId == null
                            val clearLeader = target.leaderId != null && pickedLeaderId == null
                            api.updateDepartment(
                                session.token,
                                target.id,
                                name.trim(),
                                codeOrNull,
                                if (clearParent) null else pickedParentId,
                                order,
                                null,
                                null,
                                clearParent = clearParent,
                                leaderId = if (clearLeader) null else pickedLeaderId,
                                clearLeader = clearLeader,
                            )
                            onSaved("已保存「${name.trim()}」")
                        }
                    } catch (e: Exception) {
                        e.rethrowCancel()
                        note = e.message ?: "保存失败"
                    } finally {
                        busy = false
                    }
                }
            }
        },
    )
}

/**
 * 部门成员管理：支持「当前直属成员查看 / 移出」与「按需搜索候选用户并调入」（管理员与部门负责人同源可用）。
 */
@Composable
private fun DeptMemberDialog(
    session: Session,
    dept: DeptItem,
    allDepts: List<DeptItem>,
    canManageStructure: Boolean,
    onClose: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val deptNameMap = remember(allDepts) { allDepts.associate { it.id to it.name } }
    var mode by remember { mutableStateOf(0) }   // 0=当前成员, 1=添加成员
    var q by remember { mutableStateOf("") }
    var loadingMembers by remember { mutableStateOf(true) }
    var loadingCandidates by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var members by remember { mutableStateOf<List<DeptMemberItem>>(emptyList()) }
    var candidates by remember { mutableStateOf<List<DeptMemberItem>>(emptyList()) }
    var memberTick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(false) }
    // 调动目标成员（null = 未打开调动对话框）
    var transferUser by remember { mutableStateOf<DeptMemberItem?>(null) }

    LaunchedEffect(session.server, session.token, dept.id, memberTick) {
        loadingMembers = true
        err = null
        try {
            members = api.deptMembers(session.token, dept.id)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "成员加载失败"
        } finally {
            loadingMembers = false
        }
    }

    LaunchedEffect(session.server, session.token, dept.id, mode, q, memberTick) {
        if (mode != 1) return@LaunchedEffect
        loadingCandidates = true
        err = null
        kotlinx.coroutines.delay(250)
        try {
            candidates = api.deptCandidates(session.token, dept.id, q.trim())
                .filter { it.departmentId != dept.id }
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "候选用户加载失败"
        } finally {
            loadingCandidates = false
        }
    }

    KbDialog(
        onDismissRequest = { if (changed) onSaved("部门成员已更新") else onClose() },
        title = { Text("部门成员 · ${dept.name}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(480.dp)) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFF1F5F9))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    listOf(0 to "当前成员（${members.size}）", 1 to "＋ 添加成员").forEach { (idx, label) ->
                        val active = mode == idx
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) Color.White else Color.Transparent)
                                .border(
                                    width = if (active) 0.5.dp else 0.dp,
                                    color = if (active) KbBorder else Color.Transparent,
                                    shape = RoundedCornerShape(6.dp),
                                )
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { if (!active) { mode = idx; q = "" } }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) KbPrimary else KbTextSub,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SearchBox(
                    q,
                    { q = it },
                    Modifier.fillMaxWidth(),
                    if (mode == 0) "筛选本部门成员（姓名 / 账号 / 职位 / 工号）" else "搜索姓名 / 账号 / 工号",
                )
                if (mode == 1) {
                    Text(
                        if (canManageStructure) "已在其他部门的用户将被调入本部门"
                        else "可调入无部门（未分配）或你所辖下级部门内的成员",
                        fontSize = 10.5.sp,
                        color = KbTextSub,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (err != null) {
                    Text(err ?: "", fontSize = 11.5.sp, color = AdminErrRed, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.heightIn(min = 200.dp, max = 340.dp)) {
                    if (mode == 0) {
                        val filtered = remember(members, q) {
                            val kw = q.trim().lowercase()
                            if (kw.isEmpty()) members else members.filter {
                                it.username.lowercase().contains(kw) ||
                                    it.displayName.lowercase().contains(kw) ||
                                    it.position.lowercase().contains(kw) ||
                                    it.employeeNo.lowercase().contains(kw)
                            }
                        }
                        when {
                            loadingMembers -> KbSkeletonList(rows = 4)
                            filtered.isEmpty() -> AdminHint(if (q.isBlank()) "该部门暂无直属成员" else "没有匹配的成员")
                            else -> LazyColumn(Modifier.fillMaxWidth()) {
                                items(filtered, key = { it.id }) { u ->
                                    KbTableRow {
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    u.displayName.ifBlank { u.username },
                                                    fontSize = 12.5.sp,
                                                    color = KbTextMain,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (dept.leaderId != null && dept.leaderId == u.id) {
                                                    Spacer(Modifier.width(6.dp))
                                                    KbTag("负责人", KbTone.Primary)
                                                }
                                            }
                                            val meta = buildString {
                                                append("@").append(u.username)
                                                if (u.position.isNotBlank()) append(" · ").append(u.position)
                                                if (u.employeeNo.isNotBlank()) append(" · ").append(u.employeeNo)
                                            }
                                            Text(meta, fontSize = 10.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        AdminButton("调动", enabled = !busy) { transferUser = u; err = null }
                                        AdminButton("移出", danger = true, enabled = !busy) {
                                            busy = true
                                            scope.launch {
                                                try {
                                                    api.removeDeptMember(session.token, dept.id, u.id)
                                                    changed = true
                                                    memberTick++
                                                } catch (e: Exception) {
                                                    e.rethrowCancel()
                                                    err = e.message ?: "移出失败"
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        when {
                            loadingCandidates -> KbSkeletonList(rows = 4)
                            candidates.isEmpty() -> AdminHint("没有可调入的匹配用户")
                            else -> LazyColumn(Modifier.fillMaxWidth()) {
                                items(candidates, key = { it.id }) { u ->
                                    KbTableRow {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                u.displayName.ifBlank { u.username },
                                                fontSize = 12.5.sp,
                                                color = KbTextMain,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val curDept = u.departmentId?.let { deptNameMap[it] }
                                            val meta = buildString {
                                                append("@").append(u.username)
                                                if (u.position.isNotBlank()) append(" · ").append(u.position)
                                                if (u.employeeNo.isNotBlank()) append(" · ").append(u.employeeNo)
                                                append(" · ").append(if (curDept.isNullOrBlank()) "无部门" else "现属：$curDept")
                                            }
                                            Text(meta, fontSize = 10.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        AdminButton("加入", enabled = !busy) {
                                            busy = true
                                            scope.launch {
                                                try {
                                                    api.addDeptMembers(session.token, dept.id, listOf(u.id))
                                                    changed = true
                                                    memberTick++
                                                } catch (e: Exception) {
                                                    e.rethrowCancel()
                                                    err = e.message ?: "加入失败"
                                                } finally {
                                                    busy = false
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
        },
        dismissButton = {
            AdminButton("完成") {
                if (changed) onSaved("部门成员已更新") else onClose()
            }
        },
    )

    // 调动对话框：选目标部门
    val moving = transferUser
    if (moving != null) {
        // 停用部门不能作为调入目标（后端也会拒，但别先让人选了再报错）
        val targets = remember(allDepts, dept.id) {
            allDepts.filter { it.id != dept.id && !"DISABLED".equals(it.status, ignoreCase = true) }
        }
        KbDialog(
            onDismissRequest = { if (!busy) transferUser = null },
            title = { Text("调动成员 · ${moving.displayName.ifBlank { moving.username }}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(380.dp)) {
                    Text("从「${dept.name}」调到：", fontSize = 11.sp, color = KbTextSub)
                    Spacer(Modifier.height(6.dp))
                    if (err != null) {
                        Text(err ?: "", fontSize = 11.5.sp, color = AdminErrRed, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    if (targets.isEmpty()) {
                        AdminHint("没有可调动的目标部门")
                    } else {
                        LazyColumn(Modifier.heightIn(max = 300.dp)) {
                            items(targets, key = { it.id }) { t ->
                                KbTableRow {
                                    Text(
                                        t.path?.ifBlank { t.name } ?: t.name,
                                        fontSize = 12.sp,
                                        color = KbTextMain,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    AdminButton("调到这", enabled = !busy) {
                                        busy = true
                                        scope.launch {
                                            try {
                                                api.transferDeptMember(session.token, dept.id, moving.id, t.id)
                                                changed = true
                                                memberTick++
                                                transferUser = null
                                            } catch (e: Exception) {
                                                e.rethrowCancel()
                                                err = e.message ?: "调动失败"
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = { AdminButton("取消", enabled = !busy) { transferUser = null } },
        )
    }
}

/**
 * 编辑用户资料：昵称 / 邮箱 / 职位 / 工号 / 个人空间。与 App「编辑资料」同一后端字段口径。
 * 只走 PUT /admin/users/{id} 的资料字段，不碰角色、密码、部门。
 */
@Composable
private fun UserProfileDialog(
    session: Session,
    user: AdminUserItem,
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var displayName by remember { mutableStateOf(user.displayName) }
    var email by remember { mutableStateOf("") }
    var position by remember { mutableStateOf(user.position) }
    var employeeNo by remember { mutableStateOf(user.employeeNo) }
    var personalSpace by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    // 组织归属与配额
    var depts by remember { mutableStateOf<List<DeptItem>>(emptyList()) }
    var deptId by remember { mutableStateOf(user.departmentId ?: 0L) }
    var origDeptId by remember { mutableStateOf(user.departmentId ?: 0L) }
    var quotaGb by remember { mutableStateOf("") }
    var origQuotaGb by remember { mutableStateOf("") }
    var deptMenu by remember { mutableStateOf(false) }
    var deptLoadFailed by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }

    LaunchedEffect(session.server, session.token, user.id) {
        try {
            val (d, deptRes) = coroutineScope {
                val dDef = async { api.adminUserDetail(session.token, user.id) }
                val deptDef = async { runCatching { api.adminDepartments(session.token) } }
                dDef.await() to deptDef.await()
            }
            loadFailed = d == null
            if (d == null) note = "读取资料失败，未保存任何修改"
            if (d != null) {
                email = (d["email"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                personalSpace = (d["personalSpaceEnabled"] as? JsonPrimitive)
                    ?.contentOrNull?.toBooleanStrictOrNull() ?: true
                val did = (d["departmentId"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
                deptId = did
                origDeptId = did
                val quota = (d["storageQuota"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
                quotaGb = if (quota > 0) String.format(java.util.Locale.US, "%.2f", quota / 1024.0 / 1024.0 / 1024.0)
                    .trimEnd('0').trimEnd('.') else ""
                origQuotaGb = quotaGb
            }
            deptLoadFailed = deptRes.isFailure
            depts = deptRes.getOrDefault(emptyList())
        } catch (e: Exception) {
            e.rethrowCancel()
            loadFailed = true
            note = e.message ?: "读取资料失败"
        } finally {
            loading = false
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = {
            Text("资料 · ${user.displayName.ifBlank { user.username }}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(Modifier.width(440.dp)) {
                if (loading) {
                    Text("加载中…", fontSize = 11.5.sp, color = KbTextSub)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = displayName, onValueChange = { displayName = it }, singleLine = true,
                            label = { Text("昵称", fontSize = 11.sp) }, modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = email, onValueChange = { email = it }, singleLine = true,
                            label = { Text("邮箱（留空即清空）", fontSize = 11.sp) }, modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = position, onValueChange = { position = it }, singleLine = true,
                            label = { Text("职位", fontSize = 11.sp) }, modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = employeeNo, onValueChange = { employeeNo = it }, singleLine = true,
                            label = { Text("工号", fontSize = 11.sp) }, modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("个人空间", fontSize = 12.5.sp)
                            Text("开启后自动创建只属于自己的协作空间", fontSize = 10.5.sp, color = KbTextSub)
                        }
                        Switch(checked = personalSpace, onCheckedChange = { personalSpace = it })
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("所属部门", fontSize = 12.5.sp)
                            val dn = depts.firstOrNull { it.id == deptId }?.name.orEmpty()
                            Text(
                                when {
                                    deptLoadFailed -> if (deptId > 0L) "部门 #$deptId（列表加载失败）" else "部门列表加载失败"
                                    deptId > 0L && dn.isNotBlank() -> dn
                                    else -> "未分配"
                                },
                                fontSize = 10.5.sp, color = KbTextSub,
                            )
                        }
                        Box {
                            AdminButton("选择", enabled = !deptLoadFailed) { deptMenu = true }
                            DropdownMenu(expanded = deptMenu, onDismissRequest = { deptMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("未分配", fontSize = 12.sp) },
                                    onClick = { deptId = 0L; deptMenu = false },
                                )
                                depts.forEach { d ->
                                    DropdownMenuItem(
                                        text = { Text(d.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        onClick = { deptId = d.id; deptMenu = false },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = quotaGb,
                        onValueChange = { quotaGb = it.filter { c -> c.isDigit() || c == '.' } },
                        singleLine = true,
                        label = { Text("存储配额 GB（留空或填 0 = 恢复系统默认）", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (note.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(note, fontSize = 11.sp, color = Color(0xFFB91C1C))
                    }
                }
            }
        },
        confirmButton = {
            Row {
                AdminButton("取消", enabled = !busy) { onClose() }
                Spacer(Modifier.width(8.dp))
                AdminButton(if (busy) "保存中…" else "保存", enabled = !busy && !loading && !loadFailed) {
                    busy = true
                    note = ""
                    scope.launch {
                        try {
                            val deptChanged = deptId != origDeptId
                            val gb = quotaGb.trim()
                            // 只有用户改过配额才提交；留空或填 0 均视作恢复系统默认（0L），非法小数拦截
                            val parsedGb = if (gb.isEmpty()) 0.0 else gb.toDoubleOrNull()
                            if (gb != origQuotaGb.trim() && parsedGb == null) {
                                note = "存储配额填写不合法"; return@launch
                            }
                            val mail = email.trim()
                            if (mail.isNotEmpty() && !mail.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                                note = "邮箱格式不正确"; return@launch
                            }
                            val quotaBytes = if (gb == origQuotaGb.trim()) null
                            else ((parsedGb ?: 0.0) * 1024.0 * 1024.0 * 1024.0).toLong()
                            api.updateUserProfile(
                                token = session.token,
                                id = user.id,
                                displayName = displayName.trim(),
                                email = mail,
                                position = position.trim(),
                                employeeNo = employeeNo.trim(),
                                personalSpaceEnabled = personalSpace,
                                departmentId = if (deptChanged) deptId else null,
                                clearDepartment = deptChanged && deptId == 0L,
                                storageQuota = quotaBytes,
                            )
                            onSaved()
                            onClose()
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            note = e.message ?: "保存失败"
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        },
    )
}
