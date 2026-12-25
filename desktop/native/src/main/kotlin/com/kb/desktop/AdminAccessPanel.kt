package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * 用户与权限组的两个原生页签（2026-12-02）：
 *  - 角色管理：GET/POST/PUT/DELETE /api/admin/roles（需 USER_MANAGE，后端还会校验「只能授予自己拥有的权限」）
 *  - 黑名单：GET /api/admin/docs/blocked（Spring Page）+ POST /api/admin/docs/{id}/unblock
 *
 * 为什么原来没有：桌面管理台定位「日常运维轻操作」，这类页面一直留 Web。用户明确要求对齐后补上。
 */

/** 权限码清单：与 `frontend/src/utils/permCodes.js` 和 `backend Perm.WHITELIST` 三方同步 */
private val PERM_GROUPS: List<Pair<String, List<Pair<String, String>>>> = listOf(
    "内容与审核" to listOf(
        "DOC_REVIEW" to "文章审核",
        "POST_MANAGE" to "帖子管理",
        "TAXONOMY_MANAGE" to "分类标签管理",
        "BANNED_WORDS_MANAGE" to "违禁词管理",
        "AVATAR_REVIEW" to "头像审核",
    ),
    "共享文档" to listOf(
        "SHARE_CREATE" to "创建团队空间",
        "SHARE_VIEW" to "共享空间（查看）",
        "SHARE_DELETE" to "共享空间（删除）",
        "SHARE_CAPACITY" to "共享空间（容量分配）",
    ),
    "培训与考核" to listOf(
        "COURSE_MANAGE" to "培训管理",
        "EXAM_MANAGE" to "考试管理",
    ),
    "站点设置" to listOf(
        "SITE_FEATURE_MANAGE" to "功能开关",
        "SITE_SETTINGS_MANAGE" to "站点配置（水印/外观/页脚/登录二维码/通知外发/客户端下载）",
        "SSO_MANAGE" to "企业登录（LDAP/OIDC/微信等）",
        "SYSTEM_STATUS_VIEW" to "系统状态",
    ),
    "系统与运营" to listOf(
        "USER_MANAGE" to "用户管理",
        "STATS_VIEW" to "数据看板",
        "ANNOUNCEMENT_MANAGE" to "公告管理",
        "DOC_EXPORT" to "文档导出",
        "ASSET_MANAGE" to "资产管理",
        "SOFTWARE_MANAGE" to "软件库管理",
        "BLACKLIST_MANAGE" to "黑名单管理",
        "CORE_MAINTAIN" to "站点设置（全部）",
        "AI_MANAGE" to "AI 模型管理",
        "AUDIT_VIEW" to "操作审计",
        "LOGIN_LOG_VIEW" to "登录日志",
    ),
    "演示与约束" to listOf(
        "ADMIN_VIEW" to "后台只读浏览",
        "DEMO_MODE" to "演示权限（只读，禁止改动数据）",
    ),
)

@Composable
internal fun RolesTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var roles by remember { mutableStateOf<List<ApiClient.RoleItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var creating by remember { mutableStateOf(false) }

    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var order by remember { mutableStateOf("0") }
    var perms by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            roles = api.adminRoles(session.token)
            if (selectedId != null && roles.none { it.id == selectedId }) selectedId = null
            if (selectedId == null && !creating) selectedId = roles.firstOrNull()?.id
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    val selected = roles.firstOrNull { it.id == selectedId }

    // 选中角色变化时回填表单（新建模式不回填，否则一点就丢输入）
    LaunchedEffect(selectedId, creating) {
        if (creating) return@LaunchedEffect
        val r = selected ?: return@LaunchedEffect
        name = r.name
        code = r.code
        desc = r.description
        order = r.sortOrder.toString()
        perms = r.permissions.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        note = ""
    }

    fun startCreate() {
        creating = true
        selectedId = null
        name = ""
        code = ""
        desc = ""
        order = "0"
        perms = emptySet()
        note = ""
    }

    fun save() {
        if (busy) return
        if (name.isBlank() || code.isBlank()) {
            note = "名称和编码不能为空"
            return
        }
        busy = true
        note = ""
        scope.launch {
            try {
                val orderVal = order.trim().toIntOrNull() ?: 0
                if (creating) {
                    api.createRole(session.token, name.trim(), code.trim(), desc.trim(), perms.toList(), orderVal)
                    note = "已创建"
                } else {
                    val id = selectedId ?: return@launch
                    api.updateRole(session.token, id, name.trim(), code.trim(), desc.trim(), perms.toList(), orderVal)
                    note = "已保存"
                }
                creating = false
                tick++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "保存失败"
            } finally {
                busy = false
            }
        }
    }

    fun remove() {
        val r = selected ?: return
        if (r.builtin) {
            note = "内置角色不能删除"
            return
        }
        busy = true
        note = ""
        scope.launch {
            try {
                api.deleteRole(session.token, r.id)
                note = "已删除"
                selectedId = null
                tick++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "删除失败"
            } finally {
                busy = false
            }
        }
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(204.dp).fillMaxHeight().background(AdminRailBg)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("角色列表", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                Spacer(Modifier.weight(1f))
                AdminButton("+ 新建", primary = true, enabled = !busy) { startCreate() }
            }
            HorizontalDivider(color = KbBorder.copy(alpha = 0.8f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList(rows = 5)
                    err != null -> AdminError(err ?: "", { tick++ })
                    roles.isEmpty() -> AdminHint("还没有角色")
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(roles, key = { it.id }) { r ->
                            val sel = r.id == selectedId
                            val interaction = remember { MutableInteractionSource() }
                            val hovered by interaction.collectIsHoveredAsState()
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        when {
                                            sel -> KbPrimary.copy(alpha = 0.09f)
                                            hovered -> Color(0xFF111827).copy(alpha = 0.04f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .hoverable(interaction)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { selectedId = r.id; creating = false },
                            ) {
                                if (sel) {
                                    Box(
                                        Modifier
                                            .align(Alignment.CenterStart)
                                            .width(2.5.dp)
                                            .height(22.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(KbPrimary),
                                    )
                                }
                                Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            r.name.ifBlank { r.code },
                                            fontSize = 12.5.sp,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (sel) KbPrimary else KbTextMain,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (r.builtin) KbTag("内置", KbTone.Neutral)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(r.code, fontSize = 10.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
        Column(Modifier.weight(1f).fillMaxHeight().background(KbBg)) {
            AdminHeader(
                if (creating) "新建角色" else (selected?.name ?: "角色管理"),
                if (creating) "配置名称、编码与权限后保存生效" else "权限只能授予自己拥有的（后端二次校验）",
                onRefresh = { tick++ },
            )
            if (!creating && selected == null && !loading) {
                AdminHint("左侧选择角色，或点「+ 新建」创建自定义角色")
                return@Column
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 基础信息白卡
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("基础信息", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("名称", fontSize = 11.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            label = { Text("编码（唯一，如 CONTENT_AUDITOR）", fontSize = 11.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            enabled = !(selected?.builtin == true),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = order,
                            onValueChange = { order = it.filter { c -> c.isDigit() || c == '-' } },
                            label = { Text("排序", fontSize = 11.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.width(84.dp),
                        )
                    }
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("描述", fontSize = 11.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // 权限配置白卡
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("权限配置", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        Spacer(Modifier.width(8.dp))
                        KbTag("已选 ${perms.size} 项", if (perms.isNotEmpty()) KbTone.Primary else KbTone.Neutral)
                    }
                    Text(
                        "「完全管理员」无需勾选权限（ADMIN 角色隐式全权）；CORE_MAINTAIN 已含站点设置三项。",
                        fontSize = 11.sp,
                        color = KbTextSub,
                    )
                    PERM_GROUPS.forEach { (groupTitle, items) ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(AdminRailBg)
                                .border(1.dp, KbBorder.copy(alpha = 0.7f), RoundedCornerShape(9.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(groupTitle, fontSize = 11.sp, color = KbPrimary, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(2.dp))
                            items.forEach { (permCode, label) ->
                                val checked = permCode in perms
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable {
                                            perms = if (checked) perms - permCode else perms + permCode
                                        }
                                        .padding(vertical = 4.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .widthIn(min = 16.dp)
                                            .height(16.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (checked) KbPrimary else Color.White)
                                            .border(1.dp, if (checked) KbPrimary else KbBorder, RoundedCornerShape(4.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (checked) Text("✓", fontSize = 10.sp, color = Color.White)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(label, fontSize = 12.sp, color = KbTextMain, modifier = Modifier.weight(1f))
                                    AdminChip(permCode, Color(0xFFF1F5F9), Color(0xFF475569))
                                }
                            }
                        }
                    }
                }

                if (note.isNotEmpty()) {
                    Text(
                        note,
                        fontSize = 11.5.sp,
                        color = if (note.startsWith("已")) KbPrimary else AdminErrRed,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AdminButton(if (busy) "保存中…" else (if (creating) "创建角色" else "保存修改"), primary = true, enabled = !busy) { save() }
                    if (!creating && selected != null) {
                        Spacer(Modifier.width(8.dp))
                        AdminButton("删除角色", danger = true, enabled = !busy && !selected.builtin) { remove() }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
internal fun BlacklistTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var rows by remember { mutableStateOf<List<DocSummary>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var page by remember { mutableStateOf(0) }
    val size = 15
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var busyId by remember { mutableStateOf<Long?>(null) }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(session.server, session.token, page, tick) {
        loading = true
        err = null
        try {
            val box = api.adminBlockedDocsPage(session.token, page, size)
            rows = box.items
            total = box.total
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun unblock(id: Long) {
        if (busyId != null) return
        busyId = id
        note = ""
        scope.launch {
            try {
                api.setDocBlocked(session.token, id, false)
                note = "已解封"
                // 末页最后一条解封后会停在空页，回退一页再拉
                if (rows.size == 1 && page > 0) page-- else tick++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "解封失败"
            } finally {
                busyId = null
            }
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("黑名单", "共 $total 篇被管理员封禁的帖子，可在此解封", onRefresh = { tick++ })
        if (note.isNotEmpty()) {
            val ok = note.startsWith("已")
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                    .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(note, fontSize = 12.sp, color = if (ok) Color(0xFF15803D) else AdminErrRed)
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
        ) {
            KbTableHead(listOf("标题" to 3f, "分类" to 1.2f, "更新时间" to 1.3f, "操作" to 1f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList(rows = 8)
                    err != null -> AdminError(err ?: "", { tick++ })
                    rows.isEmpty() -> AdminHint("黑名单是空的")
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(rows, key = { it.id }) { d ->
                            KbTableRow {
                                Text(
                                    d.title.ifBlank { "（无标题）" },
                                    modifier = Modifier.weight(3f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = KbTextMain,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                // 该接口不 join 作者（ownerName 为 null），Web 表格也是用「分类」这一列
                                Text(
                                    d.category?.takeIf { it.isNotBlank() } ?: "—",
                                    modifier = Modifier.weight(1.2f),
                                    fontSize = 11.5.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    d.updatedAt.replace('T', ' ').take(16).ifBlank { "—" },
                                    modifier = Modifier.weight(1.3f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(Modifier.weight(1f)) {
                                    AdminButton("解封", enabled = busyId != d.id) { unblock(d.id) }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = KbBorder)
            KbPager(total = total, page = page, size = size, onPage = { page = it })
        }
    }
}
// ================= 批量导入用户 =================

private val HEADER_WS = Regex("\\s+")

private fun normHeader(k: String) = k.trim().lowercase().replace(HEADER_WS, "")

private fun pickCell(map: Map<String, String>, keys: List<String>): String {
    for (k in keys) {
        val v = map[normHeader(k)]
        if (!v.isNullOrBlank()) return v.trim()
    }
    return ""
}

/** 极简 CSV 解析：支持双引号包裹、"" 转义、CRLF；返回非空行 */
private fun parseCsv(text: String): List<List<String>> {
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val cur = StringBuilder()
    var inQuotes = false
    val s = text.removePrefix("\uFEFF")
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            inQuotes -> if (c == '"') {
                if (i + 1 < s.length && s[i + 1] == '"') { cur.append('"'); i++ } else inQuotes = false
            } else cur.append(c)
            c == '"' -> inQuotes = true
            c == ',' -> { row.add(cur.toString()); cur.clear() }
            c == '\r' -> {}
            c == '\n' -> { row.add(cur.toString()); cur.clear(); rows.add(row); row = ArrayList() }
            else -> cur.append(c)
        }
        i++
    }
    if (cur.isNotEmpty() || row.isNotEmpty()) { row.add(cur.toString()); rows.add(row) }
    return rows.filter { r -> r.any { it.isNotBlank() } }
}

private fun csvToImportRows(text: String): List<ApiClient.ImportRow> {
    val table = parseCsv(text)
    if (table.size < 2) return emptyList()
    val header = table.first().map { normHeader(it) }
    val out = ArrayList<ApiClient.ImportRow>()
    for (r in table.drop(1)) {
        val map = HashMap<String, String>()
        header.forEachIndexed { idx, h -> map[h] = r.getOrElse(idx) { "" } }
        val username = pickCell(map, listOf("用户名", "账号", "username", "user", "登录名"))
        if (username.isBlank()) continue
        out.add(
            ApiClient.ImportRow(
                username = username,
                displayName = pickCell(map, listOf("姓名", "昵称", "displayName", "name", "真实姓名")),
                email = pickCell(map, listOf("邮箱", "email", "mail", "电子邮件")),
                password = pickCell(map, listOf("密码", "password", "pwd", "初始密码")),
                role = pickCell(map, listOf("角色", "role")),
                department = pickCell(map, listOf("部门", "所属部门", "部门名称", "部门编码", "department", "dept")),
                position = pickCell(map, listOf("职位", "岗位", "职务", "position", "title")),
                employeeNo = pickCell(map, listOf("工号", "员工编号", "编号", "employeeNo", "employee_no", "empno")),
            )
        )
    }
    return out
}

private fun importStatusText(s: String): String = when (s) {
    "created" -> "已创建"
    "ok" -> "校验通过"
    "skipped" -> "已跳过"
    "failed" -> "失败"
    else -> s
}

@Composable
internal fun UserImportTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<ApiClient.ImportRow>>(emptyList()) }
    var fileName by remember { mutableStateOf("") }
    var defaultPwd by remember { mutableStateOf("") }
    var createSpace by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf<ApiClient.ImportSummary?>(null) }

    fun chooseAndParse() {
        err = ""
        // AWT 原生文件对话框：模态、无第三方依赖；Compose Desktop 主线程即 EDT
        val dlg = java.awt.FileDialog(null as java.awt.Frame?, "选择用户 CSV", java.awt.FileDialog.LOAD)
        dlg.setFilenameFilter { _, name -> name.lowercase().endsWith(".csv") }
        dlg.isVisible = true
        val name = dlg.file ?: return
        val file = java.io.File(dlg.directory, name)
        // 读整份 CSV（网络盘/几千行）可能几百毫秒到几秒，放 IO 线程，别冻住界面
        busy = true
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val result = runCatching { csvToImportRows(file.readText(Charsets.UTF_8)) }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                busy = false
                result.onSuccess { parsed ->
                    if (parsed.isEmpty()) {
                        rows = emptyList()
                        err = "没有解析到有效行（至少要有「用户名」列，且文件是 UTF-8 CSV）"
                    } else {
                        rows = parsed
                        fileName = name
                        summary = null
                        note = "已解析 ${parsed.size} 行"
                    }
                }.onFailure { e ->
                    err = "读取文件失败：" + (e.message ?: "未知错误")
                }
            }
        }
    }

    fun downloadTemplate() {
        val csv = "\uFEFF用户名,姓名,邮箱,密码,角色,部门,职位,工号\nzhangsan,张三,zhangsan@example.com,Init@123456,USER,研发中心/后端组,后端工程师,HX1001\n"
        try {
            val home = java.nio.file.Paths.get(System.getProperty("user.home"))
            val dir = home.resolve("Downloads").takeIf { java.nio.file.Files.isDirectory(it) } ?: home
            val f = dir.resolve("用户导入模板.csv")
            f.toFile().writeText(csv, Charsets.UTF_8)
            note = "模板已保存：$f"
        } catch (e: Exception) {
            e.rethrowCancel()
            err = "保存模板失败：" + (e.message ?: "未知错误")
        }
    }

    fun run(dryRun: Boolean) {
        if (busy) return
        if (rows.isEmpty()) { err = "请先选择 CSV 文件"; return }
        busy = true
        err = ""
        note = ""
        scope.launch {
            try {
                val s = api.importUsers(session.token, rows, defaultPwd.trim(), dryRun, createSpace)
                summary = s
                note = if (dryRun) "校验完成：可创建 ${s.created}，跳过 ${s.skipped}，失败 ${s.failed}"
                else "导入完成：成功 ${s.created}，跳过 ${s.skipped}，失败 ${s.failed}"
                if (!dryRun && s.created > 0) { rows = emptyList(); fileName = "" }
            } catch (e: Exception) {
                e.rethrowCancel()
                err = e.message ?: "导入失败"
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            title = "批量导入用户",
            subtitle = "CSV（UTF-8）在前端解析后提交；可先校验再落库导入",
            onRefresh = {},
            actions = {
                AdminButton("下载 CSV 模板") { downloadTemplate() }
            },
        )
        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().widthIn(max = 920.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                        .padding(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AdminButton("选择 CSV 文件", primary = true) { chooseAndParse() }
                        Spacer(Modifier.width(12.dp))
                        Text(if (fileName.isBlank()) "未选择文件" else fileName, fontSize = 12.sp, color = if (fileName.isBlank()) KbTextSub else KbTextMain, fontWeight = FontWeight.Medium)
                        if (rows.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            AdminChip("共 ${rows.size} 行", KbPrimary.copy(alpha = 0.09f), KbPrimary)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = defaultPwd,
                        onValueChange = { defaultPwd = it },
                        label = { Text("默认密码（CSV 里没填密码的行用它）", fontSize = 11.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { createSpace = !createSpace }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(16.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (createSpace) KbPrimary else Color.Transparent)
                                .border(1.dp, if (createSpace) KbPrimary else KbBorder, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (createSpace) Text("✓", fontSize = 10.sp, color = Color.White)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "同时为导入用户创建个人空间（默认不建，避免大批量导入刷出大量空个人空间）",
                            fontSize = 11.5.sp,
                            color = KbTextMain,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "列名兼容：用户名/账号、姓名/昵称、邮箱、密码、角色（USER/ADMIN）、部门（编码、路径如 研发中心/后端组 或名称）、职位、工号。单次最多 1000 行。",
                        fontSize = 11.sp, color = KbTextSub,
                    )
                }

                if (rows.isNotEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "导入预览（前 ${minOf(rows.size, 20)} 行）",
                                fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain,
                            )
                        }
                        HorizontalDivider(color = KbBorder)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(AdminRailBg)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("用户名", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(110.dp))
                            Text("姓名", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(84.dp))
                            Text("角色", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(64.dp))
                            Text("部门", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.weight(1.3f))
                            Text("职位", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.weight(1f))
                            Text("工号", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(84.dp))
                        }
                        HorizontalDivider(color = KbBorder)
                        LazyColumn(Modifier.fillMaxWidth().height(210.dp)) {
                            items(rows.take(20)) { r ->
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(r.username, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain, modifier = Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(r.displayName.ifBlank { "—" }, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(84.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Box(Modifier.width(64.dp)) {
                                        KbTag(
                                            r.role.ifBlank { "USER" }.uppercase(),
                                            if (r.role.equals("ADMIN", ignoreCase = true)) KbTone.Primary else KbTone.Neutral,
                                        )
                                    }
                                    Text(r.department.ifBlank { "—" }, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.weight(1.3f).padding(end = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(r.position.ifBlank { "—" }, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.weight(1f).padding(end = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(r.employeeNo.ifBlank { "—" }, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(84.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                HorizontalDivider(color = Color(0xFFF1F5F9))
                            }
                        }
                    }
                }

                if (err.isNotEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFEF2F2))
                            .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(err, fontSize = 12.sp, color = AdminErrRed)
                    }
                }
                if (note.isNotEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFF0FDF4))
                            .border(1.dp, Color(0xFFBBF7D0), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(note, fontSize = 12.sp, color = Color(0xFF15803D))
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AdminButton(if (busy) "处理中…" else "先校验（不落库）", enabled = !busy && rows.isNotEmpty()) { run(true) }
                    AdminButton(if (busy) "导入中…" else "开始导入", primary = true, enabled = !busy && rows.isNotEmpty()) { run(false) }
                }

                val s = summary
                if (s != null) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                            .padding(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("处理结果", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            AdminChip("共 ${s.total} 行", Color(0xFFF1F5F9), KbTextSub)
                            AdminChip("成功 ${s.created}", Color(0xFFF0FDF4), Color(0xFF15803D))
                            AdminChip("跳过 ${s.skipped}", Color(0xFFF1F5F9), KbTextSub)
                            if (s.failed > 0) AdminChip("失败 ${s.failed}", Color(0xFFFEF2F2), AdminErrRed)
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(AdminRailBg)
                                .padding(10.dp),
                        ) {
                            LazyColumn(Modifier.fillMaxSize()) {
                                val issues = s.results.filter { it.status == "failed" || it.status == "skipped" }
                                if (issues.isEmpty()) {
                                    item { Text("全部成功，没有需要人工处理的行。", fontSize = 11.5.sp, color = Color(0xFF15803D)) }
                                } else {
                                    items(issues) { r ->
                                        Text(
                                            "第 ${r.line} 行 · ${r.username} · ${importStatusText(r.status)}" +
                                                if (r.message.isNotBlank()) "：" + r.message else "",
                                            fontSize = 11.sp,
                                            color = if (r.status == "failed") AdminErrRed else KbTextSub,
                                            modifier = Modifier.padding(vertical = 2.dp),
                                        )
                                    }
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
