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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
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
 * 部门管理（USER_MANAGE 或该部门负责人）：组织架构树 + 新建/改名/删除 +
 * 成员列表（含职位/工号，可移出）+ 设置/清除负责人 + 批量加成员。
 *
 * 后端 AdminDepartmentController 返回**扁平数组**（parentId + sortOrder 已排好序，且实体自带
 * `directCount` 直属人数 / `totalCount` 含子部门人数、`leaderName` 负责人姓名），移动端按 parentId 自组装成树。
 * 成员/候选人走部门级接口（/{id}/members、/{id}/candidates）：部门负责人没有 USER_MANAGE 也能管自己部门。
 *
 * 移动端定位：查看组织、临时建部门/改名、把新同事塞进部门。
 * 长按部门行可拖动调整层级/排序（2026-12-17 补）：拖到某行上，指针偏右（超过该行缩进）→ 成为其子部门，
 * 否则 → 排在该行后面（同级）。落库走 PUT /admin/departments/{id}/move，成环与层级上限由后端兜底。
 */
@Composable
fun AdminDepartmentScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    // 部门负责人（无 USER_MANAGE）仅可查看所辖子树并管理成员，不可新建/改名/删除/设负责人/拖拽调层级
    val canManageStructure = TokenStore.hasPerm("USER_MANAGE")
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
    var membersDept by remember { mutableStateOf<JSONObject?>(null) }
    var leaderDept by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }

    // ---- 长按拖动改层级 / 排序 ----
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    var dragId by remember { mutableStateOf(0L) }
    var dragStartIndex by remember { mutableStateOf(-1) }
    var dragStartOffsetX by remember { mutableStateOf(0f) }
    var dragStartOffsetY by remember { mutableStateOf(0f) }
    var dragOffsetX by remember { mutableStateOf(0f) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    var dropTargetIndex by remember { mutableStateOf(-1) }
    var dropAsChild by remember { mutableStateOf(false) }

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

    // 展平树：collapsed 记录被折叠的节点，折叠时跳过其子树。
    // 部门负责人拿到的只是自己负责的子树，其根节点 parentId 不在 raw 中，必须同样视为顶层渲染。
    fun flatten(): List<Pair<JSONObject, Int>> {
        val idSet = raw.mapNotNull { it.optLong("id", 0L).takeIf { id -> id > 0L } }.toSet()
        val roots = raw.filter {
            val p = pid(it)
            p == 0L || p !in idSet
        }
        val out = ArrayList<Pair<JSONObject, Int>>()
        val seen = HashSet<Long>()
        fun walk(d: JSONObject, depth: Int) {
            if (depth > 20) return
            val id = d.optLong("id", 0)
            // 先判深度再记 seen：超深层节点不该被标记成「见过」，否则尾部兜底也补不回来
            if (id > 0L && !seen.add(id)) return
            out.add(d to depth)
            if (id !in collapsed) {
                for (c in childrenOf(id)) walk(c, depth + 1)
            }
        }
        for (r in roots) walk(r, 0)
        // 兜底：异常成环时补在末尾，避免丢节点
        for (d in raw) {
            val id = d.optLong("id", 0)
            if (id > 0L && id !in seen) out.add(d to 0)
        }
        return out
    }

    /** candidateId 是否位于 ancestorId 之下（防把部门挂到自己的下级下） */
    fun isDescendantOfId(candidateId: Long, ancestorId: Long): Boolean {
        var cur = raw.firstOrNull { it.optLong("id", 0) == candidateId }
        var guard = 0
        while (cur != null && guard++ < 64) {
            val p = pid(cur)
            if (p == 0L) return false
            if (p == ancestorId) return true
            cur = raw.firstOrNull { it.optLong("id", 0) == p }
        }
        return false
    }

    fun openCreate(parent: JSONObject?) {
        createParent = parent
        createName = ""
        createOpen = true
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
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
            Text(
                if (canManageStructure) "共 ${raw.size} 个部门 · 长按拖动可调层级"
                else "部门负责人视图 · 共 ${raw.size} 个所辖部门",
                fontSize = 12.sp,
                color = KbTextDim
            )
            Spacer(Modifier.weight(1f))
            if (canManageStructure) {
                TextButton(onClick = { openCreate(null) }) { Text("＋ 新建部门", fontSize = 13.sp) }
            }
        }
        when {
            loading -> KbSkeletonPage(count = 6)
            error.isNotEmpty() -> CenterHint(error)
            raw.isEmpty() -> CenterHint(
                if (canManageStructure) "还没有部门，点右上「新建部门」开始"
                else "当前没有你负责的部门"
            )
            else -> {
                val nodes = flatten()
                // 拖动中：根据指针位置算落点（落在哪一行、是否作为子部门）
                fun updateDrop(pointerX: Float, pointerY: Float) {
                    val curNodes = flatten()
                    val info = listState.layoutInfo
                    var idx = -1
                    var best = Float.MAX_VALUE
                    for (vi in info.visibleItemsInfo) {
                        if (vi.index == dragStartIndex) continue
                        val top = vi.offset.toFloat()
                        val bottom = top + vi.size
                        if (pointerY >= top && pointerY <= bottom) { idx = vi.index; break }
                        val d = minOf(kotlin.math.abs(pointerY - top), kotlin.math.abs(pointerY - bottom))
                        if (d < best) { best = d; idx = vi.index }
                    }
                    dropTargetIndex = idx
                    if (idx in curNodes.indices) {
                        val targetDepth = curNodes[idx].second
                        // 指针越过该行缩进（再留 32dp 余量）视为「挂到它下面」，否则视为「排在它后面」
                        val indentPx = with(density) { (8 + targetDepth.coerceAtMost(5) * 18 + 32).dp.toPx() }
                        dropAsChild = pointerX > indentPx
                    } else {
                        dropAsChild = false
                    }
                }

                fun finishDrop() {
                    val from = dragStartIndex
                    val to = dropTargetIndex
                    val asChild = dropAsChild
                    val curNodes = flatten()
                    dragId = 0L
                    dragStartIndex = -1
                    dragOffsetX = 0f
                    dragOffsetY = 0f
                    dropTargetIndex = -1
                    dropAsChild = false
                    if (from !in curNodes.indices || to !in curNodes.indices || from == to) return
                    val dragDept = curNodes[from].first
                    val targetDept = curNodes[to].first
                    val dragDeptId = dragDept.optLong("id", 0)
                    val targetDeptId = targetDept.optLong("id", 0)
                    if (dragDeptId <= 0L || targetDeptId <= 0L) return
                    val newParent: Long?
                    val sortOrder: Int
                    if (asChild) {
                        if (targetDeptId == dragDeptId || isDescendantOfId(targetDeptId, dragDeptId)) {
                            msg = "不能把部门挂到自己的下级部门下"
                            return
                        }
                        newParent = targetDeptId
                        sortOrder = childrenOf(targetDeptId).size
                    } else {
                        val p = pid(targetDept)
                        if (p != 0L && (p == dragDeptId || isDescendantOfId(p, dragDeptId))) {
                            msg = "不能把部门挂到自己的下级部门下"
                            return
                        }
                        newParent = if (p == 0L) null else p
                        val siblings = childrenOf(p).filter { it.optLong("id", 0) != dragDeptId }
                        val pos = siblings.indexOfFirst { it.optLong("id", 0) == targetDeptId }
                        sortOrder = if (pos < 0) siblings.size else pos + 1
                    }
                    busy = true
                    scope.launch {
                        try {
                            KbApi.adminMoveDepartment(dragDeptId, newParent, sortOrder)
                            msg = "已移动「${dragDept.str("name").ifBlank { "部门" }}」"
                            load()
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            msg = "移动失败：" + (e.message ?: "")
                        } finally {
                            busy = false
                        }
                    }
                }

                if (dragId != 0L) {
                    val t = nodes.getOrNull(dropTargetIndex)
                    val hint = when {
                        t == null -> "拖动中…松手取消"
                        dropAsChild -> "松手：成为「${t.first.str("name")}」的子部门"
                        else -> "松手：排在「${t.first.str("name")}」之后"
                    }
                    Text(hint, fontSize = 12.sp, color = KbBlue,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                }
                LazyColumn(
                    state = listState,
                    userScrollEnabled = dragId == 0L,
                    modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(nodes, key = { i, n -> n.first.optLong("id", -1L).let { if (it == -1L) "d-$i" else it } }) { i, node ->
                        val d = node.first
                        val depth = node.second
                        val deptId = d.optLong("id", 0)
                        val dragging = dragId != 0L && dragId == deptId
                        val dropHint = if (dragId != 0L && dropTargetIndex == i) {
                            if (dropAsChild) "松手：成为「${d.str("name")}」的子部门" else "松手：排在「${d.str("name")}」之后"
                        } else null
                        DeptRow(
                            index = i,
                            dept = d,
                            depth = depth,
                            hasChildren = childrenOf(deptId).isNotEmpty(),
                            collapsed = deptId in collapsed,
                            dragging = dragging,
                            dragOffsetY = if (dragging) dragOffsetY else 0f,
                            dropHint = dropHint,
                            dragModifier = if (canManageStructure) Modifier.pointerInput(deptId) {
                                if (deptId <= 0L) return@pointerInput
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { offset ->
                                        dragId = deptId
                                        dragStartIndex = i
                                        dragStartOffsetX = offset.x
                                        dragStartOffsetY = offset.y
                                        dragOffsetX = 0f
                                        dragOffsetY = 0f
                                        dropTargetIndex = -1
                                        dropAsChild = false
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffsetX += dragAmount.x
                                        dragOffsetY += dragAmount.y
                                        val itemTop = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.index == dragStartIndex }?.offset?.toFloat() ?: 0f
                                        updateDrop(
                                            dragStartOffsetX + dragOffsetX,
                                            itemTop + dragStartOffsetY + dragOffsetY
                                        )
                                    },
                                    onDragEnd = { finishDrop() },
                                    onDragCancel = {
                                        dragId = 0L
                                        dragStartIndex = -1
                                        dragOffsetX = 0f
                                        dragOffsetY = 0f
                                        dropTargetIndex = -1
                                        dropAsChild = false
                                    },
                                )
                            } else Modifier,
                            onToggle = {
                                if (deptId in collapsed) collapsed.remove(deptId) else collapsed.add(deptId)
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
                    val leader = d.str("leaderName")
                    if (leader.isNotBlank()) {
                        Text("负责人：$leader", fontSize = 12.sp, color = KbTextDim,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    if (canManageStructure) {
                        DeptAction("新建子部门") { menuDept = null; openCreate(d) }
                    }
                    DeptAction("成员列表") { menuDept = null; membersDept = d }
                    if (canManageStructure) {
                        DeptAction(if (leader.isBlank()) "设置负责人" else "更换 / 清除负责人") {
                            menuDept = null
                            leaderDept = d
                        }
                        DeptAction("重命名") {
                            menuDept = null
                            renameId = id
                            renameName = d.str("name")
                        }
                    }
                    DeptAction("添加成员") { menuDept = null; memberDept = d }
                    if (canManageStructure) {
                        DeptAction("删除部门", danger = true) { menuDept = null; deleteTarget = d }
                    }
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
            deptId = d.optLong("id", 0),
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

    // ---- 成员列表（含职位/工号，可移出） ----
    membersDept?.let { d ->
        DeptMembersDialog(
            deptId = d.optLong("id", 0),
            deptName = d.str("name"),
            otherDepts = raw.filter { it.optLong("id", 0) != d.optLong("id", 0) },
            onDismiss = { membersDept = null },
            onAdd = { membersDept = null; memberDept = d },
            onChanged = { load() },
        )
    }

    // ---- 设置 / 清除负责人 ----
    leaderDept?.let { d ->
        DeptLeaderDialog(
            deptId = d.optLong("id", 0),
            deptName = d.str("name"),
            currentLeaderId = if (d.isNull("leaderId")) 0L else d.optLong("leaderId", 0),
            currentLeaderName = d.str("leaderName"),
            onDismiss = { leaderDept = null },
            onDone = { m -> msg = m; leaderDept = null; load() },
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
    dragging: Boolean = false,
    dragOffsetY: Float = 0f,
    dropHint: String? = null,
    dragModifier: Modifier = Modifier,
    onToggle: () -> Unit,
    onMenu: () -> Unit
) {
    KbCard(
        modifier = Modifier.kbItemEnter(index)
            .then(dragModifier)
            .graphicsLayer {
                translationY = if (dragging) dragOffsetY else 0f
                if (dragging) {
                    scaleX = 1.02f
                    scaleY = 1.02f
                    shadowElevation = 12f
                }
            },
        colors = CardDefaults.cardColors(
            containerColor = if (dropHint != null) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface
        )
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
                    val leader = dept.str("leaderName")
                    if (leader.isNotBlank()) append(" · 负责人 $leader")
                    if (status.isNotBlank() && status != "ACTIVE") append(" · 已停用")
                }
                Text(sub, fontSize = 11.sp, color = KbTextDim,
                    modifier = Modifier.padding(top = 1.dp))
                if (dropHint != null) {
                    Text(dropHint, fontSize = 11.sp, color = KbBlue,
                        modifier = Modifier.padding(top = 2.dp))
                }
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
    deptId: Long,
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
                // 走部门专用候选接口：部门负责人没有 USER_MANAGE，/admin/users 会 403；
                // 该接口还只返回「未分配部门/所辖子树内」的合法候选人
                users = KbApi.adminDeptCandidates(deptId, keyword.trim()).objects()
                // 打满 50 条时提示用关键词精确查找，否则会以为「系统里没有这个人」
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已选 ${selected.size} 人",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (selected.isNotEmpty()) KbBlue else KbTextDim,
                        modifier = Modifier
                            .background(
                                if (selected.isNotEmpty()) KbBlue.copy(alpha = 0.12f)
                                else MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(6.dp),
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    if (usersTruncated) {
                        Text(
                            " · 仅前 50 个，可按关键词精确查找",
                            fontSize = 11.sp,
                            color = KbTextDim,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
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
                                    val meta = buildList {
                                        val uname = u.str("username")
                                        if (uname.isNotBlank()) add("@$uname")
                                        val pos = u.str("position")
                                        if (pos.isNotBlank()) add(pos)
                                        val no = u.str("employeeNo")
                                        if (no.isNotBlank()) add("工号 $no")
                                    }.joinToString(" · ")
                                    Text(meta, fontSize = 11.sp, color = KbTextDim,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** 部门直属成员：显示职位/工号，可在手机上移出个别成员。 */
@Composable
private fun DeptMembersDialog(
    deptId: Long,
    deptName: String,
    otherDepts: List<JSONObject>,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var members by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var removingId by remember { mutableStateOf(0L) }
    // 调动：选人 + 目标部门
    var transferUser by remember { mutableStateOf<JSONObject?>(null) }
    var targetDeptId by remember { mutableStateOf(0L) }
    var transferBusy by remember { mutableStateOf(false) }
    var transferErr by remember { mutableStateOf("") }

    LaunchedEffect(deptId, reload) {
        loading = true
        err = ""
        try {
            members = KbApi.adminDeptMembers(deptId).objects()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    AlertDialog(
        // 移出请求在途时别让点遮罩关掉弹窗：协程被取消后 reload 不会执行，列表停在旧数据
        onDismissRequest = { if (removingId == 0L) onDismiss() },
        title = { Text("「$deptName」成员") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "共 ${members.size} 人",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = KbBlue,
                        modifier = Modifier
                            .background(KbBlue.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onAdd) { Text("＋ 添加成员", fontSize = 12.sp) }
                }
                if (err.isNotEmpty()) {
                    Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                when {
                    loading -> Text("加载中…", fontSize = 12.sp, color = KbTextDim,
                        modifier = Modifier.padding(vertical = 12.dp))
                    members.isEmpty() -> Text("该部门暂无直属成员", fontSize = 12.sp, color = KbTextDim,
                        modifier = Modifier.padding(vertical = 12.dp))
                    else -> Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                        members.forEach { u ->
                            val uid = u.optLong("id", 0)
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(u.str("displayName").ifBlank { u.str("username") },
                                        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val meta = buildList {
                                        val uname = u.str("username")
                                        if (uname.isNotBlank()) add("@$uname")
                                        val pos = u.str("position")
                                        if (pos.isNotBlank()) add(pos)
                                        val no = u.str("employeeNo")
                                        if (no.isNotBlank()) add("工号 $no")
                                    }.joinToString(" · ")
                                    Text(meta, fontSize = 11.sp, color = KbTextDim,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(
                                    enabled = removingId == 0L,
                                    onClick = { transferUser = u; targetDeptId = 0L; transferErr = "" },
                                ) { Text("调动", fontSize = 11.sp) }
                                TextButton(
                                    enabled = removingId == 0L,
                                    onClick = {
                                        removingId = uid
                                        scope.launch {
                                            try {
                                                KbApi.adminRemoveDeptMember(deptId, uid)
                                                reload++
                                                onChanged()
                                            } catch (e: Exception) {
                                                if (e is kotlinx.coroutines.CancellationException) throw e
                                                err = "移出失败：" + (e.message ?: "")
                                            } finally {
                                                removingId = 0L
                                            }
                                        }
                                    },
                                ) { Text(if (removingId == uid) "移出中…" else "移出", fontSize = 11.sp, color = KbRed) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )

    // 调动成员：选目标部门（源/目标都需要管理权限，后端会再校验一次）
    transferUser?.let { u ->
        val uid = u.optLong("id", 0)
        val name = u.str("displayName").ifBlank { u.str("username") }
        AlertDialog(
            onDismissRequest = { if (!transferBusy) transferUser = null },
            title = { Text("调动「$name」") },
            text = {
                Column {
                    Text("选择目标部门", fontSize = 12.sp, color = KbTextDim)
                    if (otherDepts.isEmpty()) {
                        Text("没有其它部门可选", fontSize = 12.sp, color = KbTextDim,
                            modifier = Modifier.padding(vertical = 12.dp))
                    } else {
                        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                            otherDepts.forEach { d ->
                                val did = d.optLong("id", 0)
                                Row(
                                    Modifier.fillMaxWidth().clickable { targetDeptId = did }.padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = targetDeptId == did, onClick = { targetDeptId = did })
                                    Text(d.str("name").ifBlank { "未命名部门" }, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (transferErr.isNotEmpty()) {
                        Text(transferErr, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = targetDeptId > 0L && !transferBusy,
                    onClick = {
                        transferBusy = true
                        transferErr = ""
                        scope.launch {
                            try {
                                KbApi.adminTransferDeptMember(deptId, uid, targetDeptId)
                                transferUser = null
                                reload++
                                onChanged()
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                transferErr = "调动失败：" + (e.message ?: "")
                            } finally {
                                transferBusy = false
                            }
                        }
                    },
                ) { Text(if (transferBusy) "调动中…" else "调动") }
            },
            dismissButton = { TextButton(enabled = !transferBusy, onClick = { transferUser = null }) { Text("取消") } },
        )
    }
}

/** 设置部门负责人：从该部门的合法候选用户里单选，或清除负责人。 */
@Composable
private fun DeptLeaderDialog(
    deptId: Long,
    deptName: String,
    currentLeaderId: Long,
    currentLeaderName: String,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }
    var users by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(currentLeaderId) }
    var busy by remember { mutableStateOf(false) }
    var searchTick by remember { mutableStateOf(0) }

    LaunchedEffect(deptId, searchTick) {
        loading = true
        err = ""
        try {
            users = KbApi.adminDeptCandidates(deptId, keyword.trim()).objects()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun save(leaderId: Long?, clear: Boolean) {
        if (busy) return
        busy = true
        err = ""
        scope.launch {
            try {
                KbApi.adminUpdateDepartment(deptId, leaderId = leaderId, clearLeader = clear)
                onDone(if (clear) "已清除负责人" else "负责人已更新")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                err = "保存失败：" + (e.message ?: "")
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("「$deptName」负责人") },
        text = {
            Column {
                Text(
                    if (currentLeaderName.isBlank()) "当前未设置负责人" else "当前负责人：$currentLeaderName",
                    fontSize = 11.sp, color = KbTextDim,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        singleLine = true,
                        placeholder = { Text("搜索姓名 / 用户名", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { searchTick++ }) { Text("搜索", fontSize = 12.sp) }
                }
                if (err.isNotEmpty()) {
                    Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                when {
                    loading -> Text("加载中…", fontSize = 12.sp, color = KbTextDim,
                        modifier = Modifier.padding(vertical = 12.dp))
                    users.isEmpty() -> Text("没有匹配的用户", fontSize = 12.sp, color = KbTextDim,
                        modifier = Modifier.padding(vertical = 12.dp))
                    else -> Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        users.forEach { u ->
                            val uid = u.optLong("id", 0)
                            Row(
                                Modifier.fillMaxWidth().clickable { picked = uid }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = picked == uid, onClick = { picked = uid })
                                Column(Modifier.weight(1f)) {
                                    Text(u.str("displayName").ifBlank { u.str("username") },
                                        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val meta = buildList {
                                        val uname = u.str("username")
                                        if (uname.isNotBlank()) add("@$uname")
                                        val pos = u.str("position")
                                        if (pos.isNotBlank()) add(pos)
                                        val no = u.str("employeeNo")
                                        if (no.isNotBlank()) add("工号 $no")
                                    }.joinToString(" · ")
                                    Text(meta, fontSize = 11.sp, color = KbTextDim,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                if (currentLeaderId > 0L) {
                    TextButton(enabled = !busy, onClick = { save(null, true) }) {
                        Text("清除负责人", fontSize = 12.sp, color = KbRed)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = picked > 0L && !busy, onClick = { save(picked, false) }) {
                Text(if (busy) "保存中…" else "保存")
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } },
    )
}
