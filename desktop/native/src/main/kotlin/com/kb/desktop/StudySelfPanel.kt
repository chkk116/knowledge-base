package com.kb.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

private val StudyRailBg = Color(0xFFFAFBFC)
private val StudyErrRed = Color(0xFFDC2626)
private val StudyGreen = Color(0xFF059669)
private val StudyWarnBg = Color(0xFFFEF3C7)
private val StudyWarnText = Color(0xFFB45309)

private fun isPlanDue(remindAt: String): Boolean {
    if (remindAt.isBlank()) return false
    val norm = remindAt.trim().replace(' ', 'T')
    return runCatching {
        val dt = if (norm.length == 10) LocalDateTime.parse("${norm}T23:59:59")
        else LocalDateTime.parse(norm.take(19))
        !dt.isAfter(LocalDateTime.now())
    }.getOrDefault(false)
}

private fun fmtStudyTime(raw: String): String =
    if (raw.isBlank()) "" else raw.replace('T', ' ').take(16)

// ==================== 桌面端：个人学习计划工作台 ====================

@Composable
fun DesktopStudyPlanWorkspace(
    session: Session,
    client: StudySelfClient,
    courses: List<CourseItem>,
    onOpenCourse: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var plans by remember(session.server, session.token) { mutableStateOf<List<StudyPlanDto>>(emptyList()) }
    var selectedId by remember(session.server, session.token) { mutableStateOf<Long?>(null) }
    var loading by remember(session.server, session.token) { mutableStateOf(true) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }

    var editingPlan by remember { mutableStateOf<StudyPlanDto?>(null) }
    var creatingPlan by remember { mutableStateOf(false) }
    var deletingPlan by remember { mutableStateOf<StudyPlanDto?>(null) }
    var showCoursePicker by remember { mutableStateOf(false) }
    var newItemTitle by remember(selectedId) { mutableStateOf("") }
    var itemBusy by remember { mutableStateOf(false) }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2400)
            toast = null
        }
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = plans.isEmpty()
        err = null
        try {
            val list = client.listStudyPlans(session.token)
            plans = list
            if (selectedId == null || list.none { it.id == selectedId }) {
                selectedId = list.firstOrNull()?.id
            }
        } catch (e: Exception) {
            e.rethrowCancel()
            if (plans.isEmpty()) err = e.message ?: "加载学习计划失败"
        } finally {
            loading = false
        }
    }

    val selected = plans.firstOrNull { it.id == selectedId }
    val listState = rememberLazyListState()
    val detailListState = rememberLazyListState()

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            // 左栏：计划清单
            Column(Modifier.width(280.dp).fillMaxHeight().background(StudyRailBg)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("学习计划", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                    Text("${plans.size}", fontSize = 11.sp, color = KbTextSub, style = TextStyle(fontFeatureSettings = "tnum"))
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { creatingPlan = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("+ 新建", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("返回课程", fontSize = 11.sp)
                    }
                }
                HorizontalDivider(color = KbBorder)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        loading -> KbSkeletonList(rows = 5)
                        err != null -> Column(
                            Modifier.fillMaxSize().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(err.orEmpty(), fontSize = 12.sp, color = StudyErrRed)
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { tick++ }) { Text("重试", fontSize = 12.sp) }
                        }
                        plans.isEmpty() -> Column(
                            Modifier.fillMaxSize().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text("还没有学习计划", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                            Spacer(Modifier.height(6.dp))
                            Text("创建计划、设置提醒日期，并勾选每日学习清单", fontSize = 11.5.sp, color = KbTextSub)
                            Spacer(Modifier.height(12.dp))
                            KbPrimaryAction("+ 新建学习计划") { creatingPlan = true }
                        }
                        else -> {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                state = listState,
                                contentPadding = PaddingValues(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                items(plans, key = { it.id }) { p ->
                                    val sel = p.id == selectedId
                                    val total = p.items.size
                                    val done = p.items.count { it.done }
                                    val due = isPlanDue(p.remindAt) && (total == 0 || done < total)
                                    val interaction = remember { MutableInteractionSource() }
                                    val hovered by interaction.collectIsHoveredAsState()
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) KbSidebarSelected else if (hovered) Color.White else Color.White.copy(alpha = 0.78f))
                                            .border(
                                                if (sel) 1.2.dp else 1.dp,
                                                if (sel) KbPrimary.copy(alpha = 0.45f) else if (hovered) KbCardBorderHover else KbBorder.copy(alpha = 0.75f),
                                                RoundedCornerShape(10.dp),
                                            )
                                            .hoverable(interaction)
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .clickable { selectedId = p.id }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                p.title.ifBlank { "未命名计划" },
                                                fontSize = 13.sp,
                                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (sel) KbPrimary else KbTextMain,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (due) {
                                                Box(
                                                    Modifier.clip(RoundedCornerShape(4.dp))
                                                        .background(StudyWarnBg)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                ) {
                                                    Text("已到期", fontSize = 9.5.sp, color = StudyWarnText, fontWeight = FontWeight.Medium)
                                                }
                                            }
                                        }
                                        if (p.remindAt.isNotBlank()) {
                                            Text("提醒：${fmtStudyTime(p.remindAt)}", fontSize = 10.5.sp, color = if (due) StudyWarnText else KbTextSub)
                                        }
                                        if (total > 0) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Box(
                                                    Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFE5E7EB)),
                                                ) {
                                                    Box(
                                                        Modifier.fillMaxHeight()
                                                            .fillMaxWidth((done.toFloat() / total).coerceIn(0f, 1f))
                                                            .background(if (done == total) StudyGreen else KbPrimary),
                                                    )
                                                }
                                                Text(
                                                    "$done/$total",
                                                    fontSize = 10.5.sp,
                                                    color = if (done == total) StudyGreen else KbTextSub,
                                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                                )
                                            }
                                        } else {
                                            Text("暂无学习条目", fontSize = 10.5.sp, color = KbTextSub)
                                        }
                                    }
                                }
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(listState),
                                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp, top = 4.dp, bottom = 4.dp),
                                style = defaultScrollbarStyle().copy(
                                    thickness = 5.dp,
                                    unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.28f),
                                    hoverColor = Color(0xFF475569).copy(alpha = 0.58f),
                                ),
                            )
                        }
                    }
                }
            }

            Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))

            // 右栏：计划详情与学习清单
            Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFF8F9FC))) {
                val p = selected
                if (p == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("在左侧选择一个学习计划，或点击「+ 新建」创建", fontSize = 12.5.sp, color = KbTextSub)
                    }
                } else {
                    val total = p.items.size
                    val done = p.items.count { it.done }
                    val pct = if (total == 0) 0 else (done * 100 / total).coerceIn(0, 100)

                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                    ) {
                        // 头部卡片
                        KbSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        p.title.ifBlank { "未命名计划" },
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = KbTextMain,
                                        modifier = Modifier.weight(1f),
                                    )
                                    KbGhostAction("编辑计划") { editingPlan = p }
                                    TextButton(onClick = { deletingPlan = p }) {
                                        Text("删除", fontSize = 12.sp, color = StudyErrRed)
                                    }
                                }
                                if (p.note.isNotBlank()) {
                                    SelectionContainer {
                                        Text(p.note, fontSize = 13.sp, lineHeight = 20.sp, color = KbTextSub)
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    if (p.remindAt.isNotBlank()) {
                                        val due = isPlanDue(p.remindAt) && (total == 0 || done < total)
                                        Text(
                                            "提醒时间：${fmtStudyTime(p.remindAt)}" + if (due) "（已到期）" else "",
                                            fontSize = 12.sp,
                                            color = if (due) StudyWarnText else KbTextSub,
                                            fontWeight = if (due) FontWeight.Medium else FontWeight.Normal,
                                        )
                                    }
                                    Text(
                                        "完成进度：$done / $total ($pct%)",
                                        fontSize = 12.sp,
                                        color = if (total > 0 && done == total) StudyGreen else KbTextSub,
                                        fontWeight = FontWeight.Medium,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                                if (total > 0) {
                                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFE5E7EB))) {
                                        Box(
                                            Modifier.fillMaxHeight()
                                                .fillMaxWidth((done.toFloat() / total).coerceIn(0f, 1f))
                                                .background(if (done == total) StudyGreen else KbPrimary),
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        // 快速新增学习条目栏
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = newItemTitle,
                                onValueChange = { newItemTitle = it },
                                placeholder = { Text("输入新的学习任务（如：精读第 3 章并整理笔记）", fontSize = 12.5.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(9.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = Color.White,
                                    unfocusedContainerColor = Color.White,
                                    focusedBorderColor = KbPrimary,
                                    unfocusedBorderColor = KbBorder,
                                ),
                            )
                            KbPrimaryAction(if (itemBusy) "添加中…" else "添加任务", enabled = !itemBusy && newItemTitle.isNotBlank()) {
                                val t = newItemTitle.trim()
                                if (t.isEmpty() || itemBusy) return@KbPrimaryAction
                                itemBusy = true
                                scope.launch {
                                    try {
                                        client.addStudyPlanItem(session.token, p.id, "TEXT", t)
                                        newItemTitle = ""
                                        plans = client.listStudyPlans(session.token)
                                        toast = "已添加到学习清单"
                                    } catch (e: Exception) {
                                        e.rethrowCancel()
                                        toast = e.message ?: "添加失败"
                                    } finally {
                                        itemBusy = false
                                    }
                                }
                            }
                            if (courses.isNotEmpty()) {
                                KbGhostAction("+ 关联课程") { showCoursePicker = true }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // 清单列表
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (p.items.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("暂无学习条目，可在上方输入待办或关联一门课程", fontSize = 12.5.sp, color = KbTextSub)
                                }
                            } else {
                                LazyColumn(
                                    Modifier.fillMaxSize(),
                                    state = detailListState,
                                    contentPadding = PaddingValues(end = 12.dp, bottom = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(p.items, key = { it.id }) { item ->
                                        val typeLabel = when (item.type.uppercase()) {
                                            "COURSE" -> "课程"
                                            "DOC" -> "文档"
                                            else -> "待办"
                                        }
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
                                            Checkbox(
                                                checked = item.done,
                                                onCheckedChange = { checked ->
                                                    scope.launch {
                                                        try {
                                                            client.toggleStudyPlanItem(session.token, p.id, item.id, checked)
                                                            plans = client.listStudyPlans(session.token)
                                                        } catch (e: Exception) {
                                                            e.rethrowCancel()
                                                            toast = e.message ?: "更新状态失败"
                                                        }
                                                    }
                                                },
                                                colors = CheckboxDefaults.colors(checkedColor = StudyGreen),
                                            )
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (item.type.equals("COURSE", true)) KbAccentSoft else Color(0xFFF1F5F9))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            ) {
                                                Text(
                                                    typeLabel,
                                                    fontSize = 10.sp,
                                                    color = if (item.type.equals("COURSE", true)) KbPrimary else KbTextSub,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                            }
                                            Text(
                                                item.title.ifBlank { "未命名条目" },
                                                fontSize = 13.sp,
                                                color = if (item.done) KbTextSub else KbTextMain,
                                                textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (item.type.equals("COURSE", true) && item.refId != null) {
                                                TextButton(
                                                    onClick = { onOpenCourse(item.refId) },
                                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                                ) {
                                                    Text("去学习 →", fontSize = 11.5.sp)
                                                }
                                            }
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        try {
                                                            client.deleteStudyPlanItem(session.token, p.id, item.id)
                                                            plans = client.listStudyPlans(session.token)
                                                        } catch (e: Exception) {
                                                            e.rethrowCancel()
                                                            toast = e.message ?: "删除失败"
                                                        }
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 6.dp),
                                            ) {
                                                Text("移除", fontSize = 11.sp, color = KbTextSub)
                                            }
                                        }
                                    }
                                }
                                VerticalScrollbar(
                                    adapter = rememberScrollbarAdapter(detailListState),
                                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                                    style = defaultScrollbarStyle().copy(
                                        thickness = 5.dp,
                                        unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.28f),
                                        hoverColor = Color(0xFF475569).copy(alpha = 0.58f),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        toast?.let { msg ->
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF323232))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(msg, fontSize = 12.sp, color = Color.White)
            }
        }
    }

    if (creatingPlan || editingPlan != null) {
        val target = editingPlan
        StudyPlanFormDialog(
            initial = target,
            onDismiss = { creatingPlan = false; editingPlan = null },
            onSave = { title, note, remindAt ->
                scope.launch {
                    try {
                        val saved = if (target == null) {
                            client.createStudyPlan(session.token, title, note, remindAt)
                        } else {
                            client.updateStudyPlan(session.token, target.id, title, note, remindAt)
                        }
                        plans = client.listStudyPlans(session.token)
                        selectedId = saved.id
                        creatingPlan = false
                        editingPlan = null
                        toast = if (target == null) "学习计划已创建" else "学习计划已更新"
                    } catch (e: Exception) {
                        e.rethrowCancel()
                        toast = e.message ?: "保存失败"
                    }
                }
            },
        )
    }

    deletingPlan?.let { target ->
        KbDialog(
            onDismissRequest = { deletingPlan = null },
            title = { Text("删除学习计划", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = { Text("确定删除「${target.title}」及其全部清单条目吗？删除后无法恢复。", fontSize = 13.sp, color = KbTextSub) },
            confirmButton = {
                KbPrimaryAction("确认删除") {
                    scope.launch {
                        try {
                            client.deleteStudyPlan(session.token, target.id)
                            deletingPlan = null
                            plans = client.listStudyPlans(session.token)
                            if (selectedId == target.id) selectedId = plans.firstOrNull()?.id
                            toast = "已删除学习计划"
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            toast = e.message ?: "删除失败"
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { deletingPlan = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    if (showCoursePicker && selected != null) {
        KbDialog(
            onDismissRequest = { showCoursePicker = false },
            title = { Text("关联课程到「${selected.title}」", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = {
                Column(Modifier.width(420.dp).heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    courses.forEach { c ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(StudyRailBg)
                                .border(1.dp, KbBorder, RoundedCornerShape(8.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable {
                                    showCoursePicker = false
                                    scope.launch {
                                        try {
                                            client.addStudyPlanItem(
                                                token = session.token,
                                                planId = selected.id,
                                                type = "COURSE",
                                                title = c.title.ifBlank { "课程 #${c.id}" },
                                                refId = c.id,
                                            )
                                            plans = client.listStudyPlans(session.token)
                                            toast = "已关联课程「${c.title}」"
                                        } catch (e: Exception) {
                                            e.rethrowCancel()
                                            toast = e.message ?: "关联失败"
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(c.title, fontSize = 13.sp, color = KbTextMain, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("添加", fontSize = 11.5.sp, color = KbPrimary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCoursePicker = false }) { Text("关闭", fontSize = 12.sp) } },
        )
    }
}

@Composable
private fun StudyPlanFormDialog(
    initial: StudyPlanDto?,
    onDismiss: () -> Unit,
    onSave: (title: String, note: String, remindAt: String) -> Unit,
) {
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var note by remember(initial) { mutableStateOf(initial?.note.orEmpty()) }
    var remindAt by remember(initial) { mutableStateOf(initial?.remindAt?.take(16).orEmpty()) }

    KbDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建学习计划" else "编辑学习计划", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
        text = {
            Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("计划名称（必填）", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = remindAt,
                    onValueChange = { remindAt = it },
                    label = { Text("提醒时间（可选，如 2026-12-31 或 2026-12-31T09:00）", fontSize = 11.5.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("计划说明（可选）", fontSize = 12.sp) },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            KbPrimaryAction("保存", enabled = title.isNotBlank()) {
                onSave(title.trim(), note.trim(), remindAt.trim())
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", fontSize = 12.sp) } },
    )
}

@Composable
fun AddCourseToPlanDialog(
    session: Session,
    client: StudySelfClient,
    course: CourseItem,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var plans by remember { mutableStateOf<List<StudyPlanDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(course.id) {
        loading = true
        err = ""
        try {
            plans = client.listStudyPlans(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "读取学习计划失败"
        } finally {
            loading = false
        }
    }

    KbDialog(
        onDismissRequest = onDismiss,
        title = { Text("将《${course.title}》加入学习计划", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
        text = {
            Column(Modifier.width(400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    loading -> KbSkeletonList(rows = 3)
                    err.isNotEmpty() -> Text(err, fontSize = 12.sp, color = StudyErrRed)
                    plans.isEmpty() -> {
                        Text("你还没有学习计划，点击下方按钮将自动创建并加入本课程。", fontSize = 12.5.sp, color = KbTextSub)
                        Spacer(Modifier.height(4.dp))
                        KbPrimaryAction(if (busy) "创建中…" else "新建计划并加入", enabled = !busy) {
                            busy = true
                            scope.launch {
                                try {
                                    val p = client.createStudyPlan(session.token, "课程学习计划", "", "")
                                    client.addStudyPlanItem(session.token, p.id, "COURSE", course.title, refId = course.id)
                                    onDone("已新建学习计划并加入《${course.title}》")
                                } catch (e: Exception) {
                                    e.rethrowCancel()
                                    err = e.message ?: "操作失败"
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                    else -> {
                        Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            plans.forEach { p ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(StudyRailBg)
                                        .border(1.dp, KbBorder, RoundedCornerShape(8.dp))
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable(enabled = !busy) {
                                            busy = true
                                            scope.launch {
                                                try {
                                                    client.addStudyPlanItem(session.token, p.id, "COURSE", course.title, refId = course.id)
                                                    onDone("已加入计划「${p.title}」")
                                                } catch (e: Exception) {
                                                    e.rethrowCancel()
                                                    err = e.message ?: "加入失败"
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(p.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                                        Text("共 ${p.items.size} 条任务", fontSize = 11.sp, color = KbTextSub)
                                    }
                                    Text("加入", fontSize = 11.5.sp, color = KbPrimary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消", fontSize = 12.sp) } },
    )
}

// ==================== 桌面端：我的自建题库 & 个人刷题 ====================

@Composable
fun NativeSelfExamWorkspace(
    session: Session,
    client: StudySelfClient,
    onStartSelfPractice: (String) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var stats by remember(session.server, session.token) { mutableStateOf<SelfExamStatsDto?>(null) }
    var questions by remember(session.server, session.token) { mutableStateOf<List<SelfExamQuestionDto>>(emptyList()) }
    var loading by remember(session.server, session.token) { mutableStateOf(true) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }
    var kw by remember { mutableStateOf("") }
    var showAddSingle by remember { mutableStateOf(false) }
    var showBatchPaste by remember { mutableStateOf(false) }
    var deletingQ by remember { mutableStateOf<SelfExamQuestionDto?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2500)
            toast = null
        }
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = questions.isEmpty() && stats == null
        err = null
        try {
            stats = client.selfExamStats(session.token)
            questions = client.selfExamQuestions(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            if (stats == null) err = e.message ?: "加载自建题库失败"
        } finally {
            loading = false
        }
    }

    val filtered = remember(questions, kw) {
        val q = kw.trim().lowercase()
        if (q.isEmpty()) questions
        else questions.filter { it.content.lowercase().contains(q) || it.analysis.lowercase().contains(q) }
    }
    val listState = rememberLazyListState()

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 920.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            // 顶部操作条
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KbGhostAction("← 返回") { onBack() }
                Column(Modifier.weight(1f)) {
                    Text("我的自建题库", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                    val s = stats
                    if (s != null) {
                        Text(
                            "仅自己可见 · 已建 ${s.questions} / ${s.limit} 题",
                            fontSize = 11.sp,
                            color = KbTextSub,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
                KbGhostAction("+ 单题录入") { showAddSingle = true }
                KbGhostAction("批量粘贴导入") { showBatchPaste = true }
                val cat = stats?.category.orEmpty()
                KbPrimaryAction(
                    "开始刷我的题库",
                    enabled = cat.isNotBlank() && (stats?.questions ?: 0) > 0,
                ) {
                    onStartSelfPractice(cat)
                }
            }

            Spacer(Modifier.height(12.dp))

            // 搜索栏与配额条
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SearchBox(kw, { kw = it }, Modifier.weight(1f), placeholder = "搜索题干或解析关键字")
                val s = stats
                if (s != null && s.limit > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.width(120.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFE5E7EB))) {
                            Box(
                                Modifier.fillMaxHeight()
                                    .fillMaxWidth((s.questions.toFloat() / s.limit).coerceIn(0f, 1f))
                                    .background(if (s.questions >= s.limit) StudyErrRed else KbPrimary),
                            )
                        }
                        Text("${s.questions}/${s.limit}", fontSize = 11.sp, color = KbTextSub, style = TextStyle(fontFeatureSettings = "tnum"))
                    }
                }
                TextButton(onClick = { tick++ }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("刷新", fontSize = 11.5.sp)
                }
            }

            Spacer(Modifier.height(10.dp))

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> KbSkeletonList(rows = 5)
                    err != null -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(err.orEmpty(), fontSize = 12.5.sp, color = StudyErrRed)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { tick++ }) { Text("重试", fontSize = 12.sp) }
                    }
                    questions.isEmpty() -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("还没有自建题目", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        Spacer(Modifier.height(6.dp))
                        Text("支持单题录入或批量粘贴文本导入，随时开启个人专属刷题练习", fontSize = 12.sp, color = KbTextSub)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            KbPrimaryAction("+ 单题录入") { showAddSingle = true }
                            KbGhostAction("批量粘贴导入") { showBatchPaste = true }
                        }
                    }
                    filtered.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("没有匹配的题目", fontSize = 12.5.sp, color = KbTextSub)
                    }
                    else -> {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = listState,
                            contentPadding = PaddingValues(end = 12.dp, bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(filtered, key = { it.id }) { q ->
                                val typeLabel = when (q.type.uppercase()) {
                                    "MULTI" -> "多选题"
                                    "JUDGE" -> "判断题"
                                    else -> "单选题"
                                }
                                KbSurface(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            KbTag(typeLabel, KbTone.Primary)
                                            Text(fmtStudyTime(q.createdAt), fontSize = 11.sp, color = KbTextSub)
                                            Spacer(Modifier.weight(1f))
                                            TextButton(
                                                onClick = { deletingQ = q },
                                                contentPadding = PaddingValues(horizontal = 6.dp),
                                            ) {
                                                Text("删除", fontSize = 11.5.sp, color = StudyErrRed)
                                            }
                                        }
                                        SelectionContainer {
                                            Text(
                                                q.content.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim(),
                                                fontSize = 13.5.sp,
                                                lineHeight = 20.sp,
                                                color = KbTextMain,
                                            )
                                        }
                                        if (q.analysis.isNotBlank()) {
                                            Text(
                                                "解析：${q.analysis}",
                                                fontSize = 12.sp,
                                                lineHeight = 18.sp,
                                                color = KbTextSub,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(listState),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                            style = defaultScrollbarStyle().copy(
                                thickness = 6.dp,
                                unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.28f),
                                hoverColor = Color(0xFF475569).copy(alpha = 0.58f),
                            ),
                        )
                    }
                }
            }
        }

        toast?.let { msg ->
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF323232))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(msg, fontSize = 12.sp, color = Color.White)
            }
        }
    }

    if (showAddSingle) {
        SelfAddSingleQuestionDialog(
            onDismiss = { showAddSingle = false },
            onSubmit = { draft ->
                scope.launch {
                    try {
                        val n = client.selfExamBatchCreate(session.token, listOf(draft))
                        showAddSingle = false
                        tick++
                        toast = "已成功添加 $n 道题目"
                    } catch (e: Exception) {
                        e.rethrowCancel()
                        toast = e.message ?: "添加失败"
                    }
                }
            },
        )
    }

    if (showBatchPaste) {
        SelfBatchPasteDialog(
            onDismiss = { showBatchPaste = false },
            onImport = { drafts ->
                scope.launch {
                    try {
                        val n = client.selfExamBatchCreate(session.token, drafts.take(50))
                        showBatchPaste = false
                        tick++
                        toast = "已成功导入 $n 道题目"
                    } catch (e: Exception) {
                        e.rethrowCancel()
                        toast = e.message ?: "导入失败"
                    }
                }
            },
        )
    }

    deletingQ?.let { target ->
        KbDialog(
            onDismissRequest = { deletingQ = null },
            title = { Text("删除自建题目", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = { Text("确定从个人题库中移除这道题吗？", fontSize = 13.sp, color = KbTextSub) },
            confirmButton = {
                KbPrimaryAction("确认删除") {
                    scope.launch {
                        try {
                            client.selfExamDeleteQuestion(session.token, target.id)
                            deletingQ = null
                            tick++
                            toast = "已删除题目"
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            toast = e.message ?: "删除失败"
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { deletingQ = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }
}

@Composable
private fun SelfAddSingleQuestionDialog(
    onDismiss: () -> Unit,
    onSubmit: (DraftExamQuestion) -> Unit,
) {
    var qType by remember { mutableStateOf("SINGLE") }
    var stem by remember { mutableStateOf("") }
    var analysis by remember { mutableStateOf("") }
    val optTexts = remember { mutableStateListOf("", "", "", "") }
    var correctSet by remember { mutableStateOf(setOf("A")) }
    var judgeTrue by remember { mutableStateOf(true) }

    val labels = listOf("A", "B", "C", "D")
    val valid = stem.isNotBlank() && (
        qType == "JUDGE" ||
            (optTexts.count { it.isNotBlank() } >= 2 && correctSet.any { lb ->
                val idx = labels.indexOf(lb)
                idx in optTexts.indices && optTexts[idx].isNotBlank()
            })
        )

    KbDialog(
        onDismissRequest = onDismiss,
        title = { Text("录入个人题目", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
        text = {
            Column(
                Modifier.width(500.dp).heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("SINGLE" to "单选题", "MULTI" to "多选题", "JUDGE" to "判断题").forEach { (code, lb) ->
                        val active = qType == code
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) KbPrimary else Color(0xFFF1F5F9))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable {
                                    qType = code
                                    if (code == "SINGLE" && correctSet.size > 1) correctSet = setOf(correctSet.first())
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(lb, fontSize = 12.sp, color = if (active) Color.White else KbTextMain, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                OutlinedTextField(
                    value = stem,
                    onValueChange = { stem = it },
                    label = { Text("题干（必填）", fontSize = 12.sp) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (qType == "JUDGE") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("正确答案：", fontSize = 12.5.sp, color = KbTextMain)
                        listOf(true to "正确", false to "错误").forEach { (v, lb) ->
                            val active = judgeTrue == v
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) StudyGreen else Color(0xFFF1F5F9))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { judgeTrue = v }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text(lb, fontSize = 12.sp, color = if (active) Color.White else KbTextMain, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                } else {
                    Text(
                        if (qType == "MULTI") "选项（点击左侧字母勾选全部正确答案，至少 2 项）" else "选项（点击左侧字母指定唯一正确答案，至少 2 项）",
                        fontSize = 11.5.sp,
                        color = KbTextSub,
                    )
                    labels.forEachIndexed { idx, lb ->
                        val isAns = lb in correctSet
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(if (isAns) StudyGreen else Color(0xFFE5E7EB))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable {
                                        correctSet = if (qType == "MULTI") {
                                            if (isAns && correctSet.size > 1) correctSet - lb else correctSet + lb
                                        } else {
                                            setOf(lb)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(lb, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (isAns) Color.White else KbTextSub)
                            }
                            OutlinedTextField(
                                value = optTexts[idx],
                                onValueChange = { optTexts[idx] = it },
                                placeholder = { Text("选项 $lb 内容", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = analysis,
                    onValueChange = { analysis = it },
                    label = { Text("答案解析（可选）", fontSize = 12.sp) },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            KbPrimaryAction("保存到题库", enabled = valid) {
                val opts = if (qType == "JUDGE") {
                    listOf(
                        DraftExamOption("A", "正确", judgeTrue),
                        DraftExamOption("B", "错误", !judgeTrue),
                    )
                } else {
                    labels.mapIndexedNotNull { idx, lb ->
                        val txt = optTexts[idx].trim()
                        if (txt.isEmpty()) null else DraftExamOption(lb, txt, lb in correctSet)
                    }
                }
                onSubmit(DraftExamQuestion(qType, stem.trim(), analysis.trim(), opts))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", fontSize = 12.sp) } },
    )
}

@Composable
private fun SelfBatchPasteDialog(
    onDismiss: () -> Unit,
    onImport: (List<DraftExamQuestion>) -> Unit,
) {
    var raw by remember { mutableStateOf("") }
    val parsed = remember(raw) { parsePastedExamQuestions(raw) }

    KbDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量粘贴导入题目（单次最多 50 题）", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
        text = {
            Column(Modifier.width(540.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "每题之间空一行（或用 1. 2. 编号），支持单选/多选/判断：\n" +
                        "1. HTTP 401 表示什么？\nA. 未授权  B. 禁止访问\n答案：A\n解析：401 代表身份凭证缺失或失效",
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = KbTextSub,
                )
                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it },
                    placeholder = { Text("粘贴题目文本…", fontSize = 12.sp) },
                    minLines = 8,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (raw.isBlank()) "等待粘贴内容"
                        else if (parsed.isEmpty()) "暂未识别到有效题目，请检查选项与「答案：」行"
                        else "已实时解析出 ${parsed.size} 道题目" + if (parsed.size > 50) "（将导入前 50 题）" else "",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (parsed.isNotEmpty()) StudyGreen else KbTextSub,
                    )
                }
            }
        },
        confirmButton = {
            KbPrimaryAction("导入 ${parsed.size.coerceAtMost(50)} 题", enabled = parsed.isNotEmpty()) {
                onImport(parsed)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", fontSize = 12.sp) } },
    )
}

// ==================== 桌面端：团队空间邀请链接（生成/复制/撤销 + 凭链接加入） ====================

private fun copyDesktopClipboard(text: String) {
    runCatching {
        val sel = java.awt.datatransfer.StringSelection(text)
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
    }
}

@Composable
fun DesktopSpaceInviteSection(
    session: Session,
    spaceId: Long,
    client: StudySelfClient,
) {
    val scope = rememberCoroutineScope()
    var info by remember(spaceId) { mutableStateOf<SpaceInviteInfoDto?>(null) }
    var loading by remember(spaceId) { mutableStateOf(true) }
    var busy by remember(spaceId) { mutableStateOf(false) }
    var msg by remember(spaceId) { mutableStateOf("") }
    var expireDays by remember(spaceId) { mutableStateOf(7) }

    LaunchedEffect(session.server, session.token, spaceId) {
        loading = true
        runCatching { client.spaceInviteInfo(session.token, spaceId) }
            .onSuccess { info = it }
            .onFailure { it.rethrowCancel() }
        loading = false
    }

    val cur = info
    val fullUrl = remember(cur, session.server) {
        val u = cur?.url.orEmpty()
        if (u.isBlank()) ""
        else if (u.startsWith("http")) u
        else session.server.trimEnd('/') + "/" + u.trimStart('/')
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(StudyRailBg)
            .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("团队邀请链接", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
            Text("通过链接加入默认「只读」权限", fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.weight(1f))
            if (msg.isNotEmpty()) {
                Text(msg, fontSize = 11.sp, color = if (msg.contains("失败")) StudyErrRed else StudyGreen)
            }
        }
        when {
            loading -> Text("加载邀请链接状态…", fontSize = 11.5.sp, color = KbTextSub)
            cur != null && cur.active && fullUrl.isNotBlank() -> {
                SelectionContainer {
                    Text(
                        fullUrl,
                        fontSize = 11.5.sp,
                        color = KbPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    buildString {
                        if (cur.expiresAt.isNotBlank()) append("有效期至 ${fmtStudyTime(cur.expiresAt)}")
                        append(" · 已使用 ${cur.usedCount} 次")
                        if (cur.maxUses > 0) append(" / 上限 ${cur.maxUses} 次")
                    },
                    fontSize = 10.5.sp,
                    color = KbTextSub,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KbPrimaryAction("复制链接") {
                        copyDesktopClipboard(fullUrl)
                        msg = "已复制到剪贴板"
                    }
                    KbGhostAction(if (busy) "处理中…" else "重置链接", enabled = !busy) {
                        busy = true
                        msg = ""
                        scope.launch {
                            try {
                                info = client.createSpaceInvite(session.token, spaceId, expireDays, 0)
                                msg = "已生成新链接（旧链接失效）"
                            } catch (e: Exception) {
                                e.rethrowCancel()
                                msg = e.message ?: "重置失败"
                            } finally {
                                busy = false
                            }
                        }
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            msg = ""
                            scope.launch {
                                try {
                                    client.revokeSpaceInvite(session.token, spaceId)
                                    info = SpaceInviteInfoDto(active = false)
                                    msg = "已撤销邀请链接"
                                } catch (e: Exception) {
                                    e.rethrowCancel()
                                    msg = e.message ?: "撤销失败"
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) {
                        Text("撤销", fontSize = 11.5.sp, color = StudyErrRed)
                    }
                }
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("有效期：", fontSize = 11.5.sp, color = KbTextSub)
                    listOf(1 to "1天", 7 to "7天", 30 to "30天").forEach { (d, lb) ->
                        val on = expireDays == d
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (on) KbPrimary else Color.White)
                                .border(1.dp, if (on) KbPrimary else KbBorder, RoundedCornerShape(6.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { expireDays = d }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(lb, fontSize = 11.sp, color = if (on) Color.White else KbTextMain)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    KbPrimaryAction(if (busy) "生成中…" else "生成邀请链接", enabled = !busy) {
                        busy = true
                        msg = ""
                        scope.launch {
                            try {
                                info = client.createSpaceInvite(session.token, spaceId, expireDays, 0)
                                msg = "已生成邀请链接"
                            } catch (e: Exception) {
                                e.rethrowCancel()
                                msg = e.message ?: "生成失败"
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

@Composable
fun DesktopRedeemSpaceInviteDialog(
    session: Session,
    client: StudySelfClient,
    onJoined: (spaceId: Long, spaceName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var rawInput by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<SpaceInviteInfoDto?>(null) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    val token = remember(rawInput) { extractSpaceInviteToken(rawInput) }

    KbDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("凭邀请链接加入协作空间", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
        text = {
            Column(Modifier.width(440.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("粘贴管理员分享的邀请链接（如 https://.../join/...）或 43 位邀请令牌：", fontSize = 12.sp, color = KbTextSub)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = rawInput,
                        onValueChange = { rawInput = it; preview = null; err = "" },
                        placeholder = { Text("粘贴邀请链接或令牌", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    KbGhostAction(if (busy && preview == null) "查询中…" else "验证链接", enabled = token.isNotBlank() && !busy) {
                        busy = true
                        err = ""
                        scope.launch {
                            try {
                                preview = client.previewSpaceInvite(session.token, token)
                            } catch (e: Exception) {
                                e.rethrowCancel()
                                err = e.message ?: "邀请链接无效或已失效"
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
                if (err.isNotEmpty()) {
                    Text(err, fontSize = 11.5.sp, color = StudyErrRed)
                }
                preview?.let { p ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(StudyRailBg)
                            .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(p.spaceName.ifBlank { "团队空间 #${p.spaceId}" }, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                        Text(
                            "邀请人：${p.creatorName.ifBlank { "空间管理员" }}" +
                                if (p.expiresAt.isNotBlank()) " · 有效期至 ${fmtStudyTime(p.expiresAt)}" else "",
                            fontSize = 11.5.sp,
                            color = KbTextSub,
                        )
                        Text(
                            if (p.alreadyMember) "你已经是该空间成员，点击下方直接进入"
                            else "加入后将获得该空间的只读权限",
                            fontSize = 11.5.sp,
                            color = if (p.alreadyMember) StudyGreen else KbPrimary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            val p = preview
            KbPrimaryAction(
                if (busy && p != null) "加入中…" else if (p?.alreadyMember == true) "进入空间" else "确认加入",
                enabled = token.isNotBlank() && !busy,
            ) {
                busy = true
                err = ""
                scope.launch {
                    try {
                        val res = client.redeemSpaceInvite(session.token, token)
                        onJoined(res.spaceId, res.spaceName)
                    } catch (e: Exception) {
                        e.rethrowCancel()
                        err = e.message ?: "加入空间失败"
                    } finally {
                        busy = false
                    }
                }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消", fontSize = 12.sp) } },
    )
}

// ==================== 桌面端：我的文档摘录 / 批注 ====================

@Composable
fun DesktopMyAnnotationsBody(
    session: Session,
    client: StudySelfClient,
) {
    val scope = rememberCoroutineScope()
    var rows by remember(session.server, session.token) { mutableStateOf<List<DocAnnotationDto>>(emptyList()) }
    var loading by remember(session.server, session.token) { mutableStateOf(true) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var kw by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<DocAnnotationDto?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2200)
            toast = null
        }
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = rows.isEmpty()
        err = null
        try {
            rows = client.myAnnotations(session.token, 100)
        } catch (e: Exception) {
            e.rethrowCancel()
            if (rows.isEmpty()) err = e.message ?: "加载摘录失败"
        } finally {
            loading = false
        }
    }

    val filtered = remember(rows, kw) {
        val q = kw.trim().lowercase()
        if (q.isEmpty()) rows
        else rows.filter {
            it.quote.lowercase().contains(q) ||
                it.note.lowercase().contains(q) ||
                it.docTitle.lowercase().contains(q) ||
                it.spaceName.lowercase().contains(q)
        }
    }
    val listState = rememberLazyListState()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(StudyRailBg)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("共 ${filtered.size} 条文档摘录", fontSize = 12.sp, color = KbTextSub)
                Spacer(Modifier.weight(1f))
                SearchBox(kw, { kw = it }, Modifier.width(240.dp), placeholder = "搜索摘录原文 / 笔记 / 文档名")
                KbGhostAction("刷新") { tick++ }
            }
            HorizontalDivider(color = KbBorder)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> Box(Modifier.padding(20.dp)) { KbSkeletonList(rows = 5) }
                    err != null -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(err.orEmpty(), fontSize = 12.5.sp, color = StudyErrRed)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { tick++ }) { Text("重试", fontSize = 12.sp) }
                    }
                    rows.isEmpty() -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("还没有文档摘录", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                        Spacer(Modifier.height(4.dp))
                        Text("在文档阅读页划词摘录并记录笔记后，会统一汇总在这里", fontSize = 12.sp, color = KbTextSub)
                    }
                    filtered.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("没有匹配的摘录内容", fontSize = 12.5.sp, color = KbTextSub)
                    }
                    else -> {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(filtered, key = { it.id }) { item ->
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    KbSurface(Modifier.widthIn(max = 860.dp).fillMaxWidth()) {
                                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (item.spaceName.isNotBlank()) {
                                                    KbTag(item.spaceName, KbTone.Primary)
                                                }
                                                Text(
                                                    item.docTitle,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = KbTextSub,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text(fmtStudyTime(item.createdAt), fontSize = 11.sp, color = KbTextSub)
                                                TextButton(
                                                    onClick = { deleting = item },
                                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                                ) {
                                                    Text("删除", fontSize = 11.sp, color = StudyErrRed)
                                                }
                                            }
                                            SelectionContainer {
                                                Row(Modifier.fillMaxWidth()) {
                                                    Box(
                                                        Modifier
                                                            .width(3.dp)
                                                            .heightIn(min = 22.dp)
                                                            .clip(RoundedCornerShape(2.dp))
                                                            .background(KbPrimary.copy(alpha = 0.65f)),
                                                    )
                                                    Spacer(Modifier.width(10.dp))
                                                    Text(
                                                        item.quote.ifBlank { "（无引用片段）" },
                                                        fontSize = 13.5.sp,
                                                        lineHeight = 21.sp,
                                                        color = KbTextMain,
                                                    )
                                                }
                                            }
                                            if (item.note.isNotBlank()) {
                                                SelectionContainer {
                                                    Text(
                                                        "我的笔记：${item.note}",
                                                        fontSize = 12.5.sp,
                                                        lineHeight = 19.sp,
                                                        color = KbTextSub,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(listState),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 4.dp),
                            style = defaultScrollbarStyle().copy(
                                thickness = 6.dp,
                                unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.28f),
                                hoverColor = Color(0xFF475569).copy(alpha = 0.58f),
                            ),
                        )
                    }
                }
            }
        }

        toast?.let { m ->
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF323232))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(m, fontSize = 12.sp, color = Color.White)
            }
        }
    }

    deleting?.let { target ->
        KbDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除摘录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = { Text("确定删除这条摘录与笔记吗？删除后不会影响原文档内容。", fontSize = 13.sp, color = KbTextSub) },
            confirmButton = {
                KbPrimaryAction("确认删除") {
                    scope.launch {
                        try {
                            client.deleteAnnotation(session.token, target.shareId, target.docId, target.id)
                            deleting = null
                            rows = rows.filterNot { it.id == target.id }
                            toast = "已删除摘录"
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            toast = e.message ?: "删除失败"
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }
}

