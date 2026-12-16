package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * 培训管理（内容与运营，2026-12-02）。
 *
 * 课程 `GET/POST/PUT/DELETE /api/admin/courses`；章节 `GET /courses/{id}/chapters`、`POST|PUT|DELETE /courses/chapters*`。
 * 课程正文/章节正文是富文本 HTML——桌面端以多行文本编辑（保留原 HTML），封面用图片 URL 文本，避免引入富文本/上传组件。
 */
@Composable
internal fun CourseTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var subtab by remember { mutableStateOf("courses") }
    var courses by remember { mutableStateOf<List<ApiClient.AdminCourseItem>>(emptyList()) }
    var chapters by remember { mutableStateOf<List<ApiClient.AdminChapterItem>>(emptyList()) }
    var papers by remember { mutableStateOf<List<ApiClient.AdminPaperItem>>(emptyList()) }
    var selCourse by remember { mutableStateOf<ApiClient.AdminCourseItem?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }

    var cOpen by remember { mutableStateOf(false) }
    var cEditId by remember { mutableStateOf<Long?>(null) }
    var cTitle by remember { mutableStateOf("") }
    var cSummary by remember { mutableStateOf("") }
    var cCategory by remember { mutableStateOf("") }
    var cMode by remember { mutableStateOf("FREE") }
    var cSort by remember { mutableStateOf("0") }
    var cFree by remember { mutableStateOf(true) }
    var cProgress by remember { mutableStateOf(true) }
    var cTags by remember { mutableStateOf("") }
    var cStatus by remember { mutableStateOf("PUBLISHED") }
    var cCover by remember { mutableStateOf("") }
    var cContent by remember { mutableStateOf("") }
    var cExamPaperId by remember { mutableStateOf<Long?>(null) }
    // 难度/等级不在表单里编辑，但保存时必须原样带回：原来靠回查列表，列表一空就被静默改写成 1
    var cLevel by remember { mutableStateOf(1) }
    var saving by remember { mutableStateOf(false) }
    // 删除确认（课程会连带硬删章节与学习进度，不能点一下就删）
    var delText by remember { mutableStateOf<String?>(null) }
    var delAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    // 行内二次确认的当前课程 id（N138：弹窗在某些环境下不渲染，行内确认兜底）
    var confirmDelId by remember { mutableStateOf<Long?>(null) }

    var chOpen by remember { mutableStateOf(false) }
    var chEditId by remember { mutableStateOf<Long?>(null) }
    var chTitle by remember { mutableStateOf("") }
    var chContent by remember { mutableStateOf("") }
    var chArticle by remember { mutableStateOf("") }
    var chSort by remember { mutableStateOf("0") }
    var chDuration by remember { mutableStateOf("0") }

    LaunchedEffect(session.server, session.token, reload) {
        loading = courses.isEmpty(); err = null
        try {
            val cJob = async { api.adminCourses(session.token) }
            val pJob = async { runCatching { api.adminPapers(session.token) }.getOrDefault(emptyList()) }
            courses = cJob.await()
            papers = pJob.await()
            // 刷新反馈放在请求**成功之后**：点下去就喊「已刷新」会在失败时和错误提示自相矛盾
            // 带上时间：只写「已刷新」时，数据没变化的话用户看不出到底刷没刷
            if (reload > 0) {
                note = "已刷新（" + java.time.LocalTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")) + "）"
            }
        } catch (e: Exception) { e.rethrowCancel(); err = e.message ?: "加载失败" } finally { loading = false }
    }

    fun loadChapters(c: ApiClient.AdminCourseItem) {
        scope.launch {
            try { chapters = api.adminChapters(session.token, c.id) }
            catch (e: Exception) { e.rethrowCancel(); note = "加载章节失败：" + (e.message ?: "") }
        }
    }

    fun openNewCourse() {
        cEditId = null; cTitle = ""; cSummary = ""; cCategory = ""; cMode = "FREE"; cSort = "0"
        cFree = true; cProgress = true; cTags = ""; cStatus = "PUBLISHED"; cCover = ""; cContent = ""; cExamPaperId = null
        cLevel = 1
        cOpen = true
    }
    fun openEditCourse(row: ApiClient.AdminCourseItem) {
        cEditId = row.id; cTitle = row.title; cSummary = row.summary; cCategory = row.category; cMode = row.learningMode
        cSort = row.sortOrder.toString(); cFree = row.freeLearn; cProgress = row.progressBar; cTags = row.tags
        cStatus = row.status; cCover = row.cover; cContent = row.content; cExamPaperId = row.examPaperId
        cLevel = row.level
        cOpen = true
    }
    fun saveCourse() {
        if (cTitle.trim().isEmpty()) { note = "请输入课程名称"; return }
        if (cCategory.trim().isEmpty()) { note = "请填写课程板块"; return }
        if (saving) return
        saving = true; note = ""
        scope.launch {
            try {
                api.adminSaveCourse(session.token, cEditId, cTitle.trim(), cCover.trim(), cSummary, cCategory.trim(),
                    cLevel,
                    cSort.trim().toIntOrNull() ?: 0, cMode, cFree, cProgress, cTags.trim(), cStatus, cContent, cExamPaperId)
                note = "已保存课程"; cOpen = false; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }
    fun delCourse(row: ApiClient.AdminCourseItem) {
        scope.launch {
            try {
                api.adminDeleteCourse(session.token, row.id)
                // 删的正好是当前选中的课程：不清掉的话右侧还挂着它的章节，
                // 「新建/编辑章节」会往已删除的课程 id 上发请求
                if (selCourse?.id == row.id) { selCourse = null; chapters = emptyList(); subtab = "courses" }
                note = "已删除课程"; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "删除失败：" + (e.message ?: "") }
        }
    }

    fun openNewChapter() {
        chEditId = null; chTitle = ""; chContent = ""; chArticle = ""; chSort = "0"; chDuration = "0"; chOpen = true
    }
    fun openEditChapter(row: ApiClient.AdminChapterItem) {
        chEditId = row.id; chTitle = row.title; chContent = row.content
        chArticle = row.articleId?.toString() ?: ""; chSort = row.sortOrder.toString(); chDuration = row.durationMin.toString(); chOpen = true
    }
    fun saveChapter() {
        val c = selCourse ?: return
        if (chTitle.trim().isEmpty()) { note = "请填写章节标题"; return }
        if (saving) return
        saving = true; note = ""
        scope.launch {
            try {
                api.adminSaveChapter(session.token, chEditId, c.id, chTitle.trim(), chContent,
                    chArticle.trim().toLongOrNull(), chSort.trim().toIntOrNull() ?: 0, chDuration.trim().toIntOrNull() ?: 0)
                note = "已保存章节"; chOpen = false; loadChapters(c); reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }
    fun delChapter(row: ApiClient.AdminChapterItem) {
        scope.launch {
            try { api.adminDeleteChapter(session.token, row.id); note = "已删除章节"; selCourse?.let { loadChapters(it) } }
            catch (e: Exception) { e.rethrowCancel(); note = "删除失败：" + (e.message ?: "") }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AdminHeader("培训管理", "课程发布与课时（章节）管理；结业试卷可选绑定", onRefresh = { reload++ })
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SortChip("课程", subtab == "courses") { subtab = "courses" }
            SortChip("章节" + (selCourse?.let { " · ${it.title}" } ?: ""), subtab == "chapters") { subtab = "chapters" }
        }
        if (note.isNotEmpty()) Text(note, fontSize = 11.5.sp, color = KbPrimary, modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp))
        HorizontalDivider(color = KbBorder)

        when {
            loading -> Box(Modifier.fillMaxWidth()) { KbSkeletonList(rows = 8) }
            err != null -> AdminError(err ?: "", { reload++ })
            subtab == "courses" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AdminButton("+ 新建课程", enabled = true) { openNewCourse() }
                    Spacer(Modifier.weight(1f))
                    Text("共 ${courses.size} 门", fontSize = 11.sp, color = KbTextSub)
                }
                Spacer(Modifier.height(6.dp))
                if (courses.isEmpty()) AdminHint("暂无课程")
                courses.forEach { c ->
                    val shape = RoundedCornerShape(8.dp)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(shape).background(Color.White).border(1.dp, KbBorder, shape).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(c.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                Spacer(Modifier.width(8.dp))
                                KbTag(if (c.status == "PUBLISHED") "已发布" else "草稿", if (c.status == "PUBLISHED") KbTone.Success else KbTone.Neutral)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (c.chapterCount > 0) Text("${c.chapterCount} 章", fontSize = 10.5.sp, color = KbTextSub)
                                if (c.totalDurationMin > 0) Text("${c.totalDurationMin} 分", fontSize = 10.5.sp, color = KbTextSub)
                                if (c.category.isNotBlank()) Text(c.category, fontSize = 10.5.sp, color = KbAccent)
                                Text(if (c.learningMode == "GUIDED") "引导学习" else "自由学习", fontSize = 10.5.sp, color = KbTextSub)
                                if (c.tags.isNotBlank()) Text(c.tags, fontSize = 10.5.sp, color = KbTextSub)
                            }
                            if (c.summary.isNotBlank()) Text(c.summary, fontSize = 10.5.sp, color = KbTextSub, maxLines = 1)
                        }
                        TextButton(onClick = { selCourse = c; subtab = "chapters"; loadChapters(c) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("章节", fontSize = 11.sp) }
                        TextButton(onClick = { openEditCourse(c) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("编辑", fontSize = 11.sp) }
                        // 行内二次确认：外部测试连续三个版本报「点删除没反应」（N138），
                        // 弹窗路径在这套环境里始终没渲染出来。这里改成按钮原地变「确认删除 / 取消」，
                        // 不依赖任何 Dialog，点得到就一定能删。
                        if (confirmDelId == c.id) {
                            TextButton(onClick = { confirmDelId = null; delCourse(c) },
                                contentPadding = PaddingValues(horizontal = 6.dp)) { Text("确认删除", fontSize = 11.sp, color = AdminErrRed, fontWeight = FontWeight.SemiBold) }
                            TextButton(onClick = { confirmDelId = null },
                                contentPadding = PaddingValues(horizontal = 6.dp)) { Text("取消", fontSize = 11.sp, color = KbTextSub) }
                        } else {
                            TextButton(onClick = {
                                // 只走行内确认：原来这里同时设置了 delText，导致行内确认和模态弹窗
                                // 一起弹出来（N154），而且两个「取消」语义还不一致。
                                // 级联范围（章节 + 学员进度）写在提示条里，别让人以为只删课程标题
                                note = "删除课程会连带删除其下全部章节与学员学习进度，不可撤销"
                                confirmDelId = c.id
                            }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("删除", fontSize = 11.sp, color = AdminErrRed) }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }

            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp)) {
                val c = selCourse
                if (c == null) { AdminHint("请先在「课程」里点某门课的「章节」"); return@Column }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AdminButton("新建章节", enabled = true) { openNewChapter() }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { loadChapters(c) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("刷新", fontSize = 12.sp) }
                    Spacer(Modifier.weight(1f))
                    Text(c.title, fontSize = 12.sp, color = KbTextSub)
                }
                Spacer(Modifier.height(6.dp))
                if (chapters.isEmpty()) AdminHint("还没有章节")
                chapters.forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${row.id}", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(46.dp))
                        Text(row.title, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain, modifier = Modifier.weight(1f))
                        Text("排序${row.sortOrder}", fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.width(64.dp))
                        Text("${row.durationMin}分", fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.width(56.dp))
                        Text(if (row.articleId != null) "文章#${row.articleId}" else "—", fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.width(80.dp))
                        TextButton(onClick = { openEditChapter(row) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("编辑", fontSize = 11.sp) }
                        TextButton(onClick = {
                            delText = "确定删除章节「${row.title}」？该章节的学习进度会一并清除，不可撤销"
                            delAction = { delChapter(row) }
                        }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("删除", fontSize = 11.sp, color = AdminErrRed) }
                    }
                    HorizontalDivider(color = KbBorder)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    // ---- 课程弹窗 ----
    if (cOpen) {
        KbDialog(
            onDismissRequest = { cOpen = false },
            title = { Text(if (cEditId == null) "新建课程" else "编辑课程", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(720.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = cTitle, onValueChange = { cTitle = it }, singleLine = true, label = { Text("课程名称 *", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = cCategory, onValueChange = { cCategory = it }, singleLine = true, label = { Text("课程板块 *", fontSize = 11.sp) }, modifier = Modifier.width(200.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = cSummary, onValueChange = { if (it.length <= 120) cSummary = it }, minLines = 2, label = { Text("课程简介（≤120）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("学习模式", fontSize = 12.sp)
                        SortChip("自由学习", cMode == "FREE") { cMode = "FREE" }
                        SortChip("引导学习", cMode == "GUIDED") { cMode = "GUIDED" }
                        Spacer(Modifier.width(12.dp))
                        Text("状态", fontSize = 12.sp)
                        SortChip("已发布", cStatus == "PUBLISHED") { cStatus = "PUBLISHED" }
                        SortChip("草稿", cStatus == "DRAFT") { cStatus = "DRAFT" }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(value = cSort, onValueChange = { cSort = it.filter { ch -> ch.isDigit() } }, singleLine = true, label = { Text("排序号", fontSize = 11.sp) }, modifier = Modifier.width(110.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) { Text("自由学习", fontSize = 11.5.sp); Switch(checked = cFree, onCheckedChange = { cFree = it }) }
                        Row(verticalAlignment = Alignment.CenterVertically) { Text("进度条", fontSize = 11.5.sp); Switch(checked = cProgress, onCheckedChange = { cProgress = it }) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = cTags, onValueChange = { cTags = it }, singleLine = true, label = { Text("课程标签（逗号分隔）", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = cCover, onValueChange = { cCover = it }, singleLine = true, label = { Text("封面图片地址", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    CoursePaperPicker(papers, cExamPaperId) { cExamPaperId = it }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = cContent, onValueChange = { cContent = it }, minLines = 6, label = { Text("课程正文（HTML 富文本，桌面以文本编辑，保留原 HTML）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = { saveCourse() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { cOpen = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---- 章节弹窗 ----
    if (chOpen) {
        KbDialog(
            onDismissRequest = { chOpen = false },
            title = { Text(if (chEditId == null) "新建章节" else "编辑章节", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(680.dp)) {
                    OutlinedTextField(value = chTitle, onValueChange = { chTitle = it }, singleLine = true, label = { Text("章节标题", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = chArticle, onValueChange = { chArticle = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("关联文章 ID（可选）", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = chSort, onValueChange = { chSort = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("排序", fontSize = 11.sp) }, modifier = Modifier.width(100.dp))
                        OutlinedTextField(value = chDuration, onValueChange = { chDuration = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("时长(分)", fontSize = 11.sp) }, modifier = Modifier.width(100.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = chContent, onValueChange = { chContent = it }, minLines = 8, label = { Text("章节正文（HTML，桌面以文本编辑）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = { saveChapter() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { chOpen = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // 删除确认必须放在 if (chOpen) 之外：原来它嵌在章节弹窗分支里，
    // 点「删除」只设置了 delText、章节弹窗没开 → 对话框永远不渲染，表现为「点了没反应」（N138，33 次点击无响应）
    delText?.let { dt ->
        KbDialog(
                onDismissRequest = { delText = null; delAction = null },
                title = { Text("确认删除", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
                text = { Text(dt, fontSize = 12.sp) },
                confirmButton = {
                    TextButton(onClick = {
                        val act = delAction
                        delText = null; delAction = null
                        act?.invoke()
                    }) { Text("确认删除", fontSize = 12.sp, color = AdminErrRed) }
                },
                dismissButton = { TextButton(onClick = { delText = null; delAction = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }
}

@Composable
private fun CoursePaperPicker(options: List<ApiClient.AdminPaperItem>, selectedId: Long?, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = options.firstOrNull { it.id == selectedId }?.let { "${it.title}（${it.totalScore}分·及格${it.passScore}）" } ?: "不绑定结业试卷"
    Box(Modifier.width(420.dp)) {
        OutlinedTextField(
            value = name, onValueChange = {}, readOnly = true,
            label = { Text("结业考试（可选）", fontSize = 11.sp) },
            trailingIcon = { KbDropdownArrow(open, fontSize = 12.sp) { open = true } },
            modifier = Modifier.fillMaxWidth().clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("不绑定", fontSize = 12.sp) }, onClick = { onPick(null); open = false })
            options.forEach { p ->
                DropdownMenuItem(text = { Text("${p.title}（${p.totalScore}分）", fontSize = 12.sp) }, onClick = { onPick(p.id); open = false })
            }
        }
    }
}