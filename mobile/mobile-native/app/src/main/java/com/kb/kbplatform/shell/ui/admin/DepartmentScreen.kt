/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 部门管理（USER_MANAGE）：组织架构树 + 新建/改名/删除 + 批量加成员。
 *
 * 后端 AdminDepartmentController 返回**扁平数组**（parentId + sortOrder 已排好序，且实体自带
 * `directCount` 直属人数 / `totalCount` 含子部门人数），所以移动端只需按 parentId 自组装成树，
 * 不用额外查成员列表（后端也没有“按部门查成员”的 GET 接口，列表用计数代替）。
 *
 * 移动端定位：查看组织、临时建部门/改名、把新同事塞进部门。拖拽改层级（需要精确拖拽与成环提示）
 * 仍留 Web 端，此处不做。
 */
@Composable
fun AdminDepartmentScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var raw by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val collapsed = remember { mutableStateListOf<Long>() }

    var menuDept by remember { mutableStateOf<JSONObject?>(null) }
    var createParent by remember { mutableStateOf<JSONObject?>(null) }
    var createOpen by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var renameId by remember { mutableStateOf(0L) }
    var renameName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<JSONObject?>(null) }
    var memberDept by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun load() {
        loading = true
        error = ""
        scope.launch {
            try {
                raw = KbApi.adminDepartments().objects()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    // parentId 为 null 的一律归到 0（顶级）
    fun pid(d: JSONObject): Long = if (d.isNull("parentId")) 0L else d.optLong("parentId", 0L)

    fun childrenOf(id: Long): List<JSONObject> = raw.filter { pid(it) == id }

    // 展平树：collapsed 记录被折叠的节点，折叠时跳过其子树
    fun flatten(): List<Pair<JSONObject, Int>> {
        val out = ArrayList<Pair<JSONObject, Int>>()
        fun walk(parent: Long, depth: Int) {
            for (d in childrenOf(parent)) {
                out.add(d to depth)
                val id = d.optLong("id", 0)
                if (id !in collapsed && childrenOf(id).isNotEmpty()) walk(id, depth + 1)
            }
        }
        walk(0L, 0)
        return out
    }

    fun openCreate(parent: JSONObject?) {
        createParent = parent
        createName = ""
        createOpen = true
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "部门管理", onBack = onBack)
        if (msg.isNotEmpty()) {
            Text(msg, fontSize = 12.sp,
                color = if (msg.startsWith("已")) KbGreen else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("共 ${raw.size} 个部门", fontSize = 12.sp, color = KbTextDim)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { openCreate(null) }) { Text("＋ 新建部门", fontSize = 13.sp) }
        }
        when {
            loading -> KbSkeletonPage(count = 6)
            error.isNotEmpty() -> CenterHint(error)
            raw.isEmpty() -> CenterHint("还没有部门，点右上「新建部门」开始")
            else -> {
                val nodes = flatten()
                LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(nodes, key = { i, n -> n.first.optLong("id", -1L).let { if (it == -1L) "d-$i" else it } }) { i, node ->
                        val d = node.first
                        val depth = node.second
                        DeptRow(
                            index = i,
                            dept = d,
                            depth = depth,
                            hasChildren = childrenOf(d.optLong("id", 0)).isNotEmpty(),
                            collapsed = d.optLong("id", 0) in collapsed,
                            onToggle = {
                                val id = d.optLong("id", 0)
                                if (id in collapsed) collapsed.remove(id) else collapsed.add(id)
                            },
                            onMenu = { menuDept = d }
                        )
                    }
                }
            }
        }
    }

    // ---- 部门操作菜单 ----
    menuDept?.let { d ->
        val id = d.optLong("id", 0)
        val dName = d.str("name").ifBlank { "未命名部门" }
        AlertDialog(
            onDismissRequest = { menuDept = null },
            title = { Text(dName) },
            text = {
                Column {
                    val total = d.optInt("totalCount", 0)
                    val direct = d.optInt("directCount", 0)
                    Text("直属 $direct 人 · 含子部门 $total 人", fontSize = 12.sp, color = KbTextDim)
                    Spacer(Modifier.height(6.dp))
                    DeptAction("新建子部门") { menuDept = null; openCreate(d) }
                    DeptAction("重命名") {
                        menuDept = null
                        renameId = id
                        renameName = d.str("name")
                    }
                    DeptAction("添加成员") { menuDept = null; memberDept = d }
                    DeptAction("删除部门", danger = true) { menuDept = null; deleteTarget = d }
                }
            },
            confirmButton = { TextButton(onClick = { menuDept = null }) { Text("关闭") } }
        )
    }

    // ---- 新建部门 ----
    if (createOpen) {
        val trimmedCreate = createName.trim()
        AlertDialog(
            onDismissRequest = { if (!busy) createOpen = false },
            title = { Text(if (createParent == null) "新建顶级部门" else "在「${createParent?.str("name")}」下新建子部门") },
            text = {
                OutlinedTextField(
                    value = createName,
                    onValueChange = { createName = it },
                    singleLine = true,
                    label = { Text("部门名称", fontSize = 12.sp) },
                    placeholder = { Text("请输入部门名称", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = trimmedCreate.isNotEmpty() && !busy,
                    onClick = {
                        val name = trimmedCreate
                        busy = true
                        scope.launch {
                            try {
                                // 父部门对象缺 id 时不能兜底成 0：后端原样存 parentId，会留下一个谁也认不出的
                                // 幽灵父级（既不是 null 顶级、也不是真实部门）。缺 id 就按顶级建，并说明原因
                                val parent = createParent?.let { p -> p.optLong("id", 0).takeIf { it > 0L } }
                                if (createParent != null && parent == null) msg = "上级部门数据缺少 id，已按顶级部门创建"
                                KbApi.adminCreateDepartment(name, parent)
                                msg = "已创建部门「$name」"
                                createOpen = false
                                load()
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                msg = "创建失败：" + (e.message ?: "")
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text(if (busy) "创建中…" else "创建") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { createOpen = false }) { Text("取消") } }
        )
    }

    // ---- 重命名 ----
    if (renameId > 0) {
        val trimmedRename = renameName.trim()
        AlertDialog(
            onDismissRequest = { if (!busy) renameId = 0L },
            title = { Text("重命名部门") },
            text = {
                OutlinedTextField(
                    value = renameName,
                    onValueChange = { renameName = it },
                    singleLine = true,
                    label = { Text("部门名称", fontSize = 12.sp) },
                    placeholder = { Text("请输入新名称", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = trimmedRename.isNotEmpty() && !busy,
                    onClick = {
                        val name = trimmedRename
                        busy = true
                        val id = renameId
                        scope.launch {
                            try {
                                KbApi.adminRenameDepartment(id, name)
                                msg = "已重命名"
                                renameId = 0L
                                load()
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                msg = "重命名失败：" + (e.message ?: "")
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text(if (busy) "保存中…" else "保存") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { renameId = 0L }) { Text("取消") } }
        )
    }

    // ---- 删除确认 ----
    deleteTarget?.let { d ->
        AlertDialog(
            // 与新建/改名/加成员同一套 busy 守卫：请求在途时不允许重复提交或误关弹窗
            onDismissRequest = { if (!busy) deleteTarget = null },
            title = { Text("删除部门？") },
            text = { Text("将删除「${d.str("name")}」。存在子部门或仍有成员时后端会拒绝，需先清空。", fontSize = 13.sp) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    if (busy) return@TextButton
                    val id = d.optLong("id", 0)
                    busy = true
                    scope.launch {
                        try {
                            KbApi.adminDeleteDepartment(id)
                            msg = "已删除部门"
                            deleteTarget = null
                            load()
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            msg = "删除失败：" + (e.message ?: "")
                            deleteTarget = null
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "删除中…" else "删除", color = KbRed) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { deleteTarget = null }) { Text("取消") } }
        )
    }

    // ---- 添加成员 ----
    memberDept?.let { d ->
        AddMembersDialog(
            deptName = d.str("name"),
            submitting = busy,
            onDismiss = { if (!busy) memberDept = null },
            onSubmit = { ids ->
                val id = d.optLong("id", 0)
                busy = true
                scope.launch {
                    try {
                        KbApi.adminAddDeptMembers(id, ids)
                        msg = "已加入 ${ids.size} 位成员"
                        memberDept = null
                        load()
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        msg = "添加失败：" + (e.message ?: "")
                    } finally {
                        busy = false
                    }
                }
            }
        )
    }
}

@Composable
private fun DeptRow(
    index: Int,
    dept: JSONObject,
    depth: Int,
    hasChildren: Boolean,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onMenu: () -> Unit
) {
    KbCard(
        modifier = Modifier.kbItemEnter(index),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            // 嵌套过深时限制最大缩进，避免窄屏把部门名挤成一两个字
            Modifier.fillMaxWidth().padding(start = (8 + depth.coerceAtMost(5) * 18).dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(24.dp).clickable(enabled = hasChildren, onClick = onToggle),
                contentAlignment = Alignment.Center
            ) {
                if (hasChildren) {
                    Text(if (collapsed) "▸" else "▾", fontSize = 13.sp, color = KbTextDim)
                }
            }
            Box(
                Modifier.size(6.dp).background(if (hasChildren) KbBlue else KbTextDim.copy(alpha = 0.5f), CircleShape)
            )
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(
                    dept.str("name").ifBlank { "未命名部门" },
                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                val status = dept.str("status")
                val sub = buildString {
                    append("直属 ${dept.optInt("directCount", 0)} · 含子 ${dept.optInt("totalCount", 0)}")
                    if (status.isNotBlank() && status != "ACTIVE") append(" · 已停用")
                }
                Text(sub, fontSize = 11.sp, color = KbTextDim,
                    modifier = Modifier.padding(top = 1.dp))
            }
            TextButton(onClick = onMenu) { Text("管理", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun DeptAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Text(label, fontSize = 13.sp, color = if (danger) KbRed else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth())
    }
}

/**
 * 添加成员：从全站用户里按关键词挑选。这里只做单选/多选提交，不展示“已在某部门”的归属
 * （后端没有按部门列成员的接口，加了反而误导）。
 */
@Composable
private fun AddMembersDialog(
    deptName: String,
    submitting: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (List<Long>) -> Unit
) {
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }
    var users by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var usersTruncated by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val selected = remember { mutableStateListOf<Long>() }

    fun search() {
        loading = true
        scope.launch {
            try {
                val page = KbApi.adminUsers(0, 50, keyword.trim())
                users = page.optJSONArray("content")?.objects().orEmpty()
                // 只有前 50 条：打满时提示用关键词精确查找，否则会以为「系统里没有这个人」
                usersTruncated = users.size >= 50
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                users = emptyList()
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(Unit) { search() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加成员到「$deptName」") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        singleLine = true,
                        placeholder = { Text("搜索用户名", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { search() }) { Text("搜索", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(6.dp))
                Text("已选 ${selected.size} 人" + if (usersTruncated) " · 只显示前 50 个，可输入关键词精确查找" else "",
                    fontSize = 11.sp, color = KbTextDim)
                Spacer(Modifier.height(4.dp))
                when {
                    loading -> Text("加载中…", fontSize = 12.sp, color = KbTextDim,
                        modifier = Modifier.padding(vertical = 12.dp))
                    users.isEmpty() -> Text("没有匹配的用户", fontSize = 12.sp, color = KbTextDim,
                        modifier = Modifier.padding(vertical = 12.dp))
                    else -> Column(
                        Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())
                    ) {
                        users.forEach { u ->
                            val uid = u.optLong("id", 0)
                            val checked = uid in selected
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (checked) selected.remove(uid) else selected.add(uid)
                                }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = {
                                    if (it) { if (uid !in selected) selected.add(uid) } else selected.remove(uid)
                                })
                                Column(Modifier.weight(1f)) {
                                    Text(u.str("displayName").ifBlank { u.str("username") },
                                        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("@" + u.str("username"), fontSize = 11.sp, color = KbTextDim)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty() && !submitting,
                onClick = { onSubmit(selected.toList()) }
            ) {
                Text(if (submitting) "加入中…" else "加入（${selected.size}）")
            }
        },
        dismissButton = { TextButton(enabled = !submitting, onClick = onDismiss) { Text("取消") } }
    )
}
