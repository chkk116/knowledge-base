package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 题库 / 试卷（内容与运营，2026-12-02）。
 *
 * 题库：`GET /api/admin/exams/questions?category=`、`GET /{id}`（含 options）、
 *       `POST|PUT /questions` body `{question:{type,content,analysis,difficulty,category},options:[{label,content,isCorrect}]}`、
 *       `DELETE /questions/{id}`、`POST /questions/batch-delete {ids}`。
 * 试卷：`GET /papers`、`POST|PUT /papers`、`DELETE /papers/{id}`、`POST /papers/batch-delete`、
 *       `POST /papers/{id}/mock {enabled}`、`POST /papers/{id}/assemble {items:[{questionId,score}]}`。
 * 阅卷已有独立 `grading` tab（ExamGrading），此处不重复。Excel 导入/模板下载暂未接入桌面（见交接）。
 */
private val Q_TYPES = listOf("SINGLE" to "单选", "MULTI" to "多选", "JUDGE" to "判断", "FILL" to "填空", "ESSAY" to "简答")
private fun qTypeText(t: String) = Q_TYPES.firstOrNull { it.first == t }?.second ?: t
private fun hasOptionsType(t: String) = t == "SINGLE" || t == "MULTI" || t == "JUDGE"

@Composable
internal fun ExamManageTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var subtab by remember { mutableStateOf("bank") }
    var qSearch by remember { mutableStateOf("") }
    var questions by remember { mutableStateOf<List<ApiClient.ExamQuestion>>(emptyList()) }
    var papers by remember { mutableStateOf<List<ApiClient.AdminPaperItem>>(emptyList()) }
    var qCat by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var qSel by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pSel by remember { mutableStateOf<Set<Long>>(emptySet()) }

    // 题目弹窗
    var qOpen by remember { mutableStateOf(false) }
    var qEditId by remember { mutableStateOf<Long?>(null) }
    var fType by remember { mutableStateOf("SINGLE") }
    var fContent by remember { mutableStateOf("") }
    var fAnalysis by remember { mutableStateOf("") }
    var fDiff by remember { mutableStateOf("1") }
    var fCat by remember { mutableStateOf("") }
    var fOpts by remember { mutableStateOf<List<ApiClient.ExamOption>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }

    // 试卷弹窗
    var pOpen by remember { mutableStateOf(false) }
    var pEditId by remember { mutableStateOf<Long?>(null) }
    var pTitle by remember { mutableStateOf("") }
    var pDesc by remember { mutableStateOf("") }
    var pPass by remember { mutableStateOf("60") }
    var pDuration by remember { mutableStateOf("0") }
    var pStatus by remember { mutableStateOf("PUBLISHED") }
    var pPractice by remember { mutableStateOf(true) }
    var pMock by remember { mutableStateOf(false) }

    // 组卷弹窗
    var aOpen by remember { mutableStateOf(false) }
    // 删除确认：题库/试卷都是硬删除（题目会连带清组卷关联并重算总分，试卷会连作答记录一起清），
    // 点一下就删太危险，统一走一次确认
    var delText by remember { mutableStateOf<String?>(null) }
    var delAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var aPaper by remember { mutableStateOf<ApiClient.AdminPaperItem?>(null) }
    var aTotal by remember { mutableStateOf("100") }
    var aPass by remember { mutableStateOf("60") }
    var aSearch by remember { mutableStateOf("") }
    var aPick by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var aScores by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }

    // 分类 chips 不能只从「当前过滤后的列表」派生：选中某类后列表只剩该类，chips 会塌缩成一个，
    // 想换类得先点「全部」。这里累积见过的分类
    var knownCats by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 题库与试卷改为并发拉取，首开少等 1 个 RTT
    LaunchedEffect(session.server, session.token, qCat, reload) {
        loading = true; err = null
        try {
            val (qs, ps) = coroutineScope {
                val qDef = async { api.adminQuestions(session.token, qCat) }
                val pDef = async { api.adminPapers(session.token) }
                qDef.await() to pDef.await()
            }
            questions = qs
            knownCats = knownCats + qs.map { it.category.trim() }.filter { it.isNotEmpty() }
            papers = ps
            // 切分类/删完之后，勾选集合里可能还留着不在列表里的 id，
            // 「删除所选(N)」就会对着看不见的题目提交
            qSel = qSel.intersect(qs.map { it.id }.toSet())
            pSel = pSel.intersect(ps.map { it.id }.toSet())
        } catch (e: Exception) { e.rethrowCancel(); err = e.message ?: "加载失败" }
        finally { loading = false }
    }

    val categories = remember(knownCats) { knownCats.sorted() }

    fun openNewQuestion() {
        qEditId = null; fType = "SINGLE"; fContent = ""; fAnalysis = ""; fDiff = "1"; fCat = qCat
        fOpts = listOf(ApiClient.ExamOption("A", "", false))
        qOpen = true
    }
    fun openEditQuestion(row: ApiClient.ExamQuestion) {
        qEditId = row.id; fType = row.type; fContent = row.content; fAnalysis = row.analysis
        fDiff = row.difficulty.toString(); fCat = row.category
        fOpts = emptyList()
        qOpen = true
        scope.launch {
            // 取详情失败不能装作没事：原来 getOrNull 吞掉后弹窗只剩空选项，
            // 管理员以为题目本来就没选项，保存时还会把选项清空
            runCatching { api.adminQuestionDetail(session.token, row.id) }
                .onSuccess { d ->
                    if (qEditId == row.id) {
                        fType = d.type; fContent = d.content; fAnalysis = d.analysis
                        fDiff = d.difficulty.toString(); fCat = d.category
                        fOpts = if (d.options.isEmpty()) listOf(ApiClient.ExamOption("A", "", false)) else d.options
                    }
                }
                .onFailure {
                    note = "题目详情加载失败：" + (it.message ?: "请稍后重试")
                    qOpen = false
                }
        }
    }

    fun saveQuestion() {
        val content = fContent.trim()
        if (content.isEmpty()) { note = "题干不能为空"; return }
        val opts = fOpts.mapIndexed { i, o -> ApiClient.ExamOption(('A' + i).toString(), o.content.trim(), o.isCorrect) }
        if (hasOptionsType(fType)) {
            if (opts.size < 2) { note = "客观题至少需要 2 个选项"; return }
            if (opts.any { it.content.isEmpty() }) { note = "存在空选项，请补全或删除"; return }
            val correct = opts.count { it.isCorrect }
            if ((fType == "SINGLE" || fType == "JUDGE") && correct != 1) { note = "单选/判断必须有且只有 1 个正确项"; return }
            if (fType == "MULTI" && correct < 2) { note = "多选题至少要有 2 个正确项"; return }
        }
        if (saving) return
        saving = true; note = ""
        scope.launch {
            try {
                api.adminSaveQuestion(session.token, qEditId, fType, content, fAnalysis, fDiff.trim().toIntOrNull() ?: 1, fCat.trim(), if (hasOptionsType(fType)) opts else emptyList())
                note = "已保存题目"; qOpen = false; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }

    fun delQuestion(row: ApiClient.ExamQuestion) {
        scope.launch {
            try { api.adminDeleteQuestion(session.token, row.id); note = "已删除题目"; reload++ }
            catch (e: Exception) { e.rethrowCancel(); note = "删除失败：" + (e.message ?: "") }
        }
    }

    fun delQuestionsBatch() {
        if (qSel.isEmpty()) return
        scope.launch {
            try { api.adminBatchDeleteQuestions(session.token, qSel.toList()); note = "已删除 ${qSel.size} 道题目"; qSel = emptySet(); reload++ }
            catch (e: Exception) { e.rethrowCancel(); note = "批量删除失败：" + (e.message ?: "") }
        }
    }

    fun openNewPaper() {
        pEditId = null; pTitle = ""; pDesc = ""; pPass = "60"; pDuration = "0"; pStatus = "PUBLISHED"; pPractice = true; pMock = false
        pOpen = true
    }
    fun openEditPaper(row: ApiClient.AdminPaperItem) {
        pEditId = row.id; pTitle = row.title; pDesc = row.description; pPass = row.passScore.toString()
        pDuration = row.durationMin.toString(); pStatus = row.status; pPractice = row.practiceEnabled; pMock = row.mockEnabled
        pOpen = true
    }
    fun savePaper() {
        if (pTitle.trim().isEmpty()) { note = "标题不能为空"; return }
        if (saving) return
        saving = true; note = ""
        scope.launch {
            try {
                api.adminSavePaper(session.token, pEditId, pTitle.trim(), pDesc, pPass.trim().toIntOrNull() ?: 60,
                    pDuration.trim().toIntOrNull() ?: 0, pStatus, pPractice, pMock, null)
                note = "已保存试卷"; pOpen = false; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }
    fun delPaper(row: ApiClient.AdminPaperItem) {
        scope.launch {
            try { api.adminDeletePaper(session.token, row.id); note = "已删除试卷"; reload++ }
            catch (e: Exception) { e.rethrowCancel(); note = "删除失败：" + (e.message ?: "") }
        }
    }
    fun delPapersBatch() {
        if (pSel.isEmpty()) return
        scope.launch {
            try { api.adminBatchDeletePapers(session.token, pSel.toList()); note = "已删除 ${pSel.size} 份试卷"; pSel = emptySet(); reload++ }
            catch (e: Exception) { e.rethrowCancel(); note = "批量删除失败：" + (e.message ?: "") }
        }
    }
    fun toggleMock(row: ApiClient.AdminPaperItem, v: Boolean) {
        scope.launch {
            try { api.adminSetPaperMock(session.token, row.id, v); note = if (v) "已设为模拟卷" else "已取消模拟卷"; reload++ }
            catch (e: Exception) { e.rethrowCancel(); note = "保存失败：" + (e.message ?: "") }
        }
    }

    fun openAssemble(row: ApiClient.AdminPaperItem) {
        aPaper = row; aTotal = (if (row.totalScore > 0) row.totalScore else 100).toString()
        aPass = row.passScore.toString(); aSearch = ""; aPick = emptySet(); aScores = emptyMap(); aOpen = true
    }
    fun applyTotal() {
        if (aPick.isEmpty()) { note = "先勾选题目"; return }
        val total = aTotal.trim().toIntOrNull() ?: 0
        if (total < 1) { note = "总分需 ≥1"; return }
        val base = total / aPick.size; var rem = total % aPick.size
        val m = HashMap(aScores)
        aPick.forEach { id -> m[id] = (base + if (rem > 0) 1 else 0).toString(); if (rem > 0) rem -= 1 }
        aScores = m
    }
    fun doAssemble() {
        val p = aPaper ?: return
        // 分值留空不会被拦（总分可能仍然够及格线），会静默按 0 分入库，学员考完才发现这题白答
        val blank = aPick.filter { (aScores[it] ?: "").isBlank() || aScores[it]?.toIntOrNull() == null }
        if (blank.isNotEmpty()) { note = "有 ${blank.size} 道勾选的题还没填分值"; return }
        val items = aPick.map { it to (aScores[it]?.toIntOrNull() ?: 0) }
        if (items.isEmpty()) { note = "请至少勾选一题"; return }
        val sum = items.sumOf { it.second }
        val pass = aPass.trim().toIntOrNull() ?: 0
        if (pass > sum) { note = "及格分（$pass）不能高于总分（$sum）"; return }
        if (saving) return
        saving = true; note = ""
        scope.launch {
            try {
                api.adminAssemble(session.token, p.id, items)
                var passWritten = true
                if (p.passScore != pass) {
                    runCatching {
                        api.adminSavePaper(session.token, p.id, p.title, p.description, pass, p.durationMin, p.status, p.practiceEnabled, p.mockEnabled, null)
                    }.onFailure {
                        passWritten = false
                        note = "组卷已生效，但及格分回写失败：${it.message ?: ""}"
                    }
                }
                // 回写失败时不能再盖一句「组卷成功」，否则管理员以为及格分也存上了
                if (passWritten) note = "组卷成功"
                aOpen = false; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "组卷失败：" + (e.message ?: "") } finally { saving = false }
        }
    }

    val shownQuestions = remember(questions, qSearch) {
        val kw = qSearch.trim()
        if (kw.isEmpty()) questions
        else questions.filter {
            it.content.contains(kw, ignoreCase = true) || it.category.contains(kw, ignoreCase = true)
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            "题库 / 试卷",
            "共 ${questions.size} 道题目 · ${papers.size} 份试卷（阅卷见「阅卷」页签）",
            onRefresh = { reload++ },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SortChip("题库 (${questions.size})", subtab == "bank") { subtab = "bank" }
            SortChip("试卷 (${papers.size})", subtab == "papers") { subtab = "papers" }
            Spacer(Modifier.weight(1f))
            if (note.isNotEmpty()) {
                val ok = note.startsWith("已") || note.startsWith("组卷成功")
                AdminChip(
                    note,
                    if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2),
                    if (ok) Color(0xFF15803D) else AdminErrRed,
                )
            }
        }
        HorizontalDivider(color = KbBorder)

        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 8) }
            err != null -> AdminError(err ?: "", { reload++ })
            else -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                if (subtab == "bank") {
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
                        AdminButton("+ 新建题目", primary = true, enabled = true) { openNewQuestion() }
                        SearchBox(qSearch, { qSearch = it }, Modifier.width(220.dp), "搜索题干 / 分类")
                        SortChip("全部", qCat == "") { qCat = "" }
                        categories.forEach { c -> SortChip(c, qCat == c) { qCat = c } }
                        Spacer(Modifier.weight(1f))
                        if (qSel.isNotEmpty()) {
                            AdminButton("删除所选 (${qSel.size})", danger = true, enabled = true) {
                                delText = "确定删除选中的 ${qSel.size} 道题目？已发布试卷若引用这些题，总分会被重算，操作不可撤销。"
                                delAction = { delQuestionsBatch() }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (shownQuestions.isEmpty()) AdminHint(if (qSearch.isNotBlank()) "没有匹配的题目" else "题库为空")
                    else Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(AdminRailBg)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Spacer(Modifier.width(42.dp))
                            Text("ID", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(46.dp))
                            Text("题型", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(62.dp))
                            Text("题干", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.weight(1f))
                            Text("难度", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(56.dp))
                            Text("分类", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(96.dp))
                            Text("操作", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(116.dp))
                        }
                        HorizontalDivider(color = KbBorder)
                        shownQuestions.forEachIndexed { idx, row ->
                            if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.65f))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = row.id in qSel, onCheckedChange = { c -> qSel = if (c) qSel + row.id else qSel - row.id })
                                Text("${row.id}", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(46.dp))
                                Box(Modifier.width(62.dp)) {
                                    AdminChip(qTypeText(row.type), KbPrimary.copy(alpha = 0.09f), KbPrimary)
                                }
                                Text(row.content, fontSize = 12.5.sp, color = KbTextMain, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("L${row.difficulty}", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(56.dp))
                                Text(row.category.ifBlank { "—" }, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(Modifier.width(116.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AdminButton("编辑") { openEditQuestion(row) }
                                    AdminButton("删除", danger = true) {
                                        delText = "确定删除这道题？已发布试卷若引用它，总分会被重算；题目与组卷关联一并清除，不可撤销"
                                        delAction = { delQuestion(row) }
                                    }
                                }
                            }
                        }
                    }
                } else {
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
                        AdminButton("+ 新建试卷", primary = true, enabled = true) { openNewPaper() }
                        if (pSel.isNotEmpty()) {
                            AdminButton("删除所选 (${pSel.size})", danger = true, enabled = true) {
                                delText = "确定删除选中的 ${pSel.size} 份试卷？试卷的作答明细与考试记录会一并清除，不可撤销。"
                                delAction = { delPapersBatch() }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text("「模拟卷」全站固定一份，学员「模拟练习」进入该卷", fontSize = 11.sp, color = KbTextSub)
                    }
                    Spacer(Modifier.height(12.dp))
                    if (papers.isEmpty()) AdminHint("还没有试卷")
                    else Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(AdminRailBg)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Spacer(Modifier.width(42.dp))
                            Text("ID", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(44.dp))
                            Text("试卷名称", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.weight(1f))
                            Text("题量 / 分值", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(136.dp))
                            Text("模拟卷", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(62.dp))
                            Text("状态", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(64.dp))
                            Text("操作", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub, modifier = Modifier.width(168.dp))
                        }
                        HorizontalDivider(color = KbBorder)
                        papers.forEachIndexed { idx, row ->
                            if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.65f))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = row.id in pSel, onCheckedChange = { c -> pSel = if (c) pSel + row.id else pSel - row.id })
                                Text("${row.id}", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(44.dp))
                                Text(row.title, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${row.questionCount}题 · ${row.totalScore}分 / 及格${row.passScore}",
                                    fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(136.dp),
                                )
                                Box(Modifier.width(62.dp)) {
                                    Switch(checked = row.mockEnabled, enabled = row.status == "PUBLISHED", onCheckedChange = { toggleMock(row, it) })
                                }
                                Box(Modifier.width(64.dp)) {
                                    KbTag(if (row.status == "PUBLISHED") "已发布" else "草稿", if (row.status == "PUBLISHED") KbTone.Success else KbTone.Neutral)
                                }
                                Row(Modifier.width(168.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AdminButton("组卷") { openAssemble(row) }
                                    AdminButton("编辑") { openEditPaper(row) }
                                    AdminButton("删除", danger = true) {
                                        delText = "确定删除试卷「${row.title}」？作答明细与考试记录会一并清除，不可撤销"
                                        delAction = { delPaper(row) }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // ---- 题目弹窗 ----
    if (qOpen) {
        KbDialog(
            onDismissRequest = { qOpen = false },
            title = { Text(if (qEditId == null) "新建题目" else "编辑题目", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(640.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("题型", fontSize = 12.sp, modifier = Modifier.width(52.dp))
                        Q_TYPES.forEach { (k, label) -> SortChip(label, fType == k) { fType = k; if (hasOptionsType(k) && fOpts.isEmpty()) fOpts = listOf(ApiClient.ExamOption("A", "", false)) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = fContent, onValueChange = { fContent = it }, minLines = 3, label = { Text("题干", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = fAnalysis, onValueChange = { fAnalysis = it }, minLines = 2, label = { Text("解析", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = fDiff, onValueChange = { fDiff = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("难度 1-5", fontSize = 11.sp) }, modifier = Modifier.width(120.dp))
                        OutlinedTextField(value = fCat, onValueChange = { fCat = it }, singleLine = true, label = { Text("分类", fontSize = 11.sp) }, placeholder = { Text("如：网络安全", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    }
                    if (hasOptionsType(fType)) {
                        Spacer(Modifier.height(10.dp))
                        Text("选项（勾选正确项）", fontSize = 11.5.sp, color = KbTextSub)
                        fOpts.forEachIndexed { i, o ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(('A' + i).toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                                OutlinedTextField(value = o.content, onValueChange = { v -> fOpts = fOpts.toMutableList().also { it[i] = o.copy(content = v) } },
                                    singleLine = true, placeholder = { Text("选项内容", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                                Checkbox(checked = o.isCorrect, onCheckedChange = { c -> fOpts = fOpts.toMutableList().also { it[i] = o.copy(isCorrect = c) } })
                                if (fOpts.size > 2) TextButton(onClick = { fOpts = fOpts.toMutableList().also { it.removeAt(i) } }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("删", fontSize = 11.sp, color = AdminErrRed) }
                            }
                        }
                        TextButton(onClick = { fOpts = fOpts + ApiClient.ExamOption(('A' + fOpts.size).toString(), "", false) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("+ 添加选项", fontSize = 12.sp) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { saveQuestion() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { qOpen = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---- 试卷弹窗 ----
    if (pOpen) {
        KbDialog(
            onDismissRequest = { pOpen = false },
            title = { Text(if (pEditId == null) "新建试卷" else "编辑试卷", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(520.dp)) {
                    OutlinedTextField(value = pTitle, onValueChange = { pTitle = it }, singleLine = true, label = { Text("标题", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = pDesc, onValueChange = { pDesc = it }, minLines = 2, label = { Text("说明", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = pPass, onValueChange = { pPass = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("及格分", fontSize = 11.sp) }, modifier = Modifier.width(120.dp))
                        OutlinedTextField(value = pDuration, onValueChange = { pDuration = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("时长(分)", fontSize = 11.sp) }, modifier = Modifier.width(120.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("允许练习", fontSize = 12.sp, modifier = Modifier.width(90.dp)); Switch(checked = pPractice, onCheckedChange = { pPractice = it })
                        Spacer(Modifier.width(16.dp))
                        Text("状态", fontSize = 12.sp)
                        Spacer(Modifier.width(8.dp))
                        SortChip("已发布", pStatus == "PUBLISHED") { pStatus = "PUBLISHED" }
                        SortChip("草稿", pStatus == "DRAFT") { pStatus = "DRAFT" }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { savePaper() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { pOpen = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---- 组卷弹窗 ----
    if (aOpen) {
        val p = aPaper
        val filtered = remember(aSearch, questions) { questions.filter { aSearch.isBlank() || it.content.contains(aSearch) } }
        KbDialog(
            onDismissRequest = { aOpen = false },
            title = { Text("组卷 · ${p?.title ?: ""}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(700.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = aSearch, onValueChange = { aSearch = it }, singleLine = true, placeholder = { Text("筛选题干关键词", fontSize = 11.sp) }, modifier = Modifier.width(240.dp))
                        OutlinedTextField(value = aTotal, onValueChange = { aTotal = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("总分", fontSize = 11.sp) }, modifier = Modifier.width(100.dp))
                        AdminButton("按总分分配", enabled = true) { applyTotal() }
                        OutlinedTextField(value = aPass, onValueChange = { aPass = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("及格", fontSize = 11.sp) }, modifier = Modifier.width(100.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("已选 ${aPick.size} 题", fontSize = 11.sp, color = KbTextSub)
                    Spacer(Modifier.height(4.dp))
                    Column(Modifier.height(360.dp).verticalScroll(rememberScrollState())) {
                        filtered.forEach { q ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = q.id in aPick, onCheckedChange = { c -> aPick = if (c) aPick + q.id else aPick - q.id })
                                Text(qTypeText(q.type), fontSize = 10.5.sp, color = KbAccent, modifier = Modifier.width(44.dp))
                                Text(q.content, fontSize = 12.sp, color = KbTextMain, modifier = Modifier.weight(1f), maxLines = 1)
                                OutlinedTextField(
                                    value = aScores[q.id].orEmpty(),
                                    onValueChange = { v -> aScores = aScores + (q.id to v.filter { c -> c.isDigit() }) },
                                    singleLine = true, enabled = q.id in aPick,
                                    placeholder = { Text("分值", fontSize = 10.5.sp) }, modifier = Modifier.width(90.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { doAssemble() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存组卷", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { aOpen = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    val dt = delText
    if (dt != null) {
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