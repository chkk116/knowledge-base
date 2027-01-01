package com.kb.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.net.URI

// 培训（课程/章节）与考试（试卷/我的成绩）—— 2026-11-16 新增
//   ⚠️ 在线作答/练习会话涉及限时、服务端会话与判分（MATERIAL 见 exam 相关规则），
//   桌面端第一版只做「浏览 + 章节完成标记 + 成绩回看」，作答入口一律回 Web 端。

private val LearnRailBg = Color(0xFFFAFBFC)
private val LearnErrRed = Color(0xFFDC2626)

// ---------------- 培训 ----------------

private data class CourseDetailSnap(val detail: CourseDetail, val progress: List<ChapterProgress>)

@Composable
fun CoursesPanel(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val studyClient = remember(session) { StudySelfClient(session.server) }
    val scope = rememberCoroutineScope()

    val initCats = remember(session.server, session.token) { SwrCache.get<List<String>>(session, "learn-cats") }
    val initCourses = remember(session.server, session.token) { SwrCache.get<List<CourseItem>>(session, "learn-courses:") }
    var cats by remember(session.server, session.token) { mutableStateOf(initCats ?: emptyList()) }
    var cat by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var courses by remember(session.server, session.token) { mutableStateOf(initCourses ?: emptyList()) }
    var courseId by remember(session.server, session.token) { mutableStateOf(initCourses?.firstOrNull()?.id) }
    var detail by remember(session.server, session.token) { mutableStateOf<CourseDetail?>(null) }
    var progress by remember(session.server, session.token) { mutableStateOf<List<ChapterProgress>>(emptyList()) }
    var chapterId by remember(session.server, session.token) { mutableStateOf<Long?>(null) }

    var listLoading by remember(session.server, session.token) { mutableStateOf(initCourses == null) }
    var detailLoading by remember(session.server, session.token) { mutableStateOf(false) }
    var certDlgOpen by remember { mutableStateOf(false) }
    var certs by remember(session.server, session.token) { mutableStateOf<List<ApiClient.CertificateItem>>(emptyList()) }
    var certsLoading by remember { mutableStateOf(false) }
    var showPlans by remember(session.server, session.token) { mutableStateOf(false) }
    var duePlansCount by remember(session.server, session.token) { mutableStateOf(0) }
    var addCourseToPlanTarget by remember { mutableStateOf<CourseItem?>(null) }
    var listErr by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var detailErr by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var listTick by remember { mutableStateOf(0) }
    var detailTick by remember { mutableStateOf(0) }
    // 切账号后残留的 busy/toast 会按在新账号身上，跟着会话一起重置
    var busy by remember(session.server, session.token) { mutableStateOf(false) }
    var toast by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var courseQ by remember(session.server, session.token) { mutableStateOf("") }
    var catalogCollapsed by remember(session.server, session.token) { mutableStateOf(false) }

    LaunchedEffect(session.server, session.token) {
        runCatching { api.courseCategories(session.token) }.onSuccess {
            cats = it
            SwrCache.put(session, "learn-cats", it)
        }
    }

    LaunchedEffect(session.server, session.token, showPlans) {
        runCatching { studyClient.studyPlanSummary(session.token) }.onSuccess {
            duePlansCount = it.due
        }
    }

    LaunchedEffect(session.server, session.token, cat, listTick) {
        val slot = "learn-courses:${cat.orEmpty()}"
        val cached = SwrCache.get<List<CourseItem>>(session, slot)
        if (cached != null && listTick == 0) {
            courses = cached
            if (courseId == null || courses.none { it.id == courseId }) courseId = courses.firstOrNull()?.id
        }
        // 换分类且没有本地缓存时先清掉上一分类的列表：否则 loading=false 不闪骨架，
        // 拉取失败还会被 `if (courses.isEmpty())` 吞掉，界面停在旧分类上
        if (cached == null) courses = emptyList()
        listLoading = courses.isEmpty()
        listErr = null
        try {
            courses = api.courses(session.token, cat)
            SwrCache.put(session, slot, courses)
            if (courseId == null || courses.none { it.id == courseId }) courseId = courses.firstOrNull()?.id
        } catch (e: Exception) {
            e.rethrowCancel()
            if (courses.isEmpty()) listErr = e.message ?: "加载失败"
        } finally {
            listLoading = false
        }
    }

    LaunchedEffect(session.server, session.token, courseId, detailTick) {
        val cid = courseId ?: return@LaunchedEffect
        val slot = "learn-detail:$cid"
        val cached = SwrCache.get<CourseDetailSnap>(session, slot)
        if (cached != null && detailTick == 0) {
            detail = cached.detail
            progress = cached.progress
            if (chapterId == null || cached.detail.chapters.none { it.id == chapterId }) {
                chapterId = cached.detail.chapters.firstOrNull()?.id
            }
        } else if (detail?.course?.id != cid) {
            detail = null
            progress = emptyList()
            chapterId = null
        }
        detailLoading = detail == null
        detailErr = null
        try {
            // 课程详情与个人学习进度互不依赖：并发发请求，少等 1 个 RTT
            val detJob = async { api.courseDetail(session.token, cid) }
            val progJob = async { runCatching { api.courseProgress(session.token, cid) }.getOrDefault(emptyList()) }
            val det = detJob.await()
            val prog = progJob.await()
            detail = det
            progress = prog
            if (det != null) {
                SwrCache.put(session, slot, CourseDetailSnap(det, prog))
                if (chapterId == null || det.chapters.none { it.id == chapterId }) {
                    chapterId = det.chapters.firstOrNull()?.id
                }
            }
        } catch (e: Exception) {
            e.rethrowCancel()
            if (detail == null) detailErr = e.message ?: "加载失败"
        } finally {
            detailLoading = false
        }
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2600)
            toast = null
        }
    }

    val finished = progress.filter { it.finished }.map { it.chapterId }.toSet()
    val chs = detail?.chapters.orEmpty()
    val total = chs.size
    val done = chs.count { it.id in finished }
    val currentIdx = chs.indexOfFirst { it.id == chapterId }
    val current = chs.getOrNull(currentIdx)
    val filteredCourses = remember(courses, courseQ) {
        val kw = courseQ.trim().lowercase()
        if (kw.isEmpty()) courses
        else courses.filter {
            it.title.lowercase().contains(kw) ||
                it.category.orEmpty().lowercase().contains(kw) ||
                it.ownerName.orEmpty().lowercase().contains(kw)
        }
    }

    fun mark(finish: Boolean) {
        val cid = courseId ?: return
        val chid = chapterId ?: return
        if (busy) return
        scope.launch {
            busy = true
            try {
                api.setChapterFinished(session.token, cid, chid, finish)
                progress = api.courseProgress(session.token, cid)
                detail?.let { SwrCache.put(session, "learn-detail:$cid", CourseDetailSnap(it, progress)) }
                toast = if (finish) "已标记完成" else "已重置本章进度"
            } catch (e: Exception) {
                e.rethrowCancel()
                toast = e.message ?: "操作失败"
            } finally {
                busy = false
            }
        }
    }

    if (showPlans) {
        DesktopStudyPlanWorkspace(
            session = session,
            client = studyClient,
            courses = courses,
            onOpenCourse = { cid ->
                courseId = cid
                showPlans = false
            },
            onClose = { showPlans = false },
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            if (!catalogCollapsed) {
                // ---- 左：分类 + 课程 ----
                Column(Modifier.width(236.dp).fillMaxHeight().background(LearnRailBg)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("培训课程", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                        Spacer(Modifier.width(6.dp))
                        Text("${filteredCourses.size}", fontSize = 11.sp, color = KbTextSub, style = TextStyle(fontFeatureSettings = "tnum"))
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { listTick++ }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text("刷新", fontSize = 11.sp)
                        }
                    }
                    // 快捷双入口：学习计划 + 我的证书
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(8.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { showPlans = true }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (duePlansCount > 0) "学习计划 ($duePlansCount)" else "学习计划",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (duePlansCount > 0) Color(0xFFB45309) else KbTextMain,
                            )
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(8.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable {
                                    certDlgOpen = true
                                    certsLoading = true
                                    scope.launch {
                                        try {
                                            certs = api.myCertificates(session.token)
                                        } catch (e: Exception) {
                                            e.rethrowCancel()
                                        } finally {
                                            certsLoading = false
                                        }
                                    }
                                }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("我的证书", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    SearchBox(
                        courseQ,
                        { courseQ = it },
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                        placeholder = "搜索课程名称或讲师",
                    )
                    Spacer(Modifier.height(6.dp))
                    if (cats.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            item { LearnChip("全部", cat == null) { cat = null } }
                            items(cats) { c -> LearnChip(c, cat == c) { cat = c } }
                        }
                    }
                    HorizontalDivider(color = KbBorder)
                    Box(Modifier.weight(1f)) {
                        when {
                            listLoading -> KbSkeletonList(rows = 6)
                            listErr != null -> LearnError(listErr ?: "", onRetry = { listTick++ })
                            courses.isEmpty() -> LearnHint("还没有课程\n可在 Web 端创建课程")
                            filteredCourses.isEmpty() -> LearnHint("没有匹配的课程")
                            else -> {
                                val courseListState = rememberLazyListState()
                                LazyColumn(
                                    Modifier.fillMaxSize(),
                                    state = courseListState,
                                    contentPadding = PaddingValues(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    items(filteredCourses, key = { it.id }) { c ->
                                        CourseRow(c, sel = c.id == courseId) { courseId = c.id }
                                    }
                                }
                                VerticalScrollbar(
                                    adapter = rememberScrollbarAdapter(courseListState),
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

                // ---- 中：章节 ----
                Column(Modifier.width(232.dp).fillMaxHeight().background(Color.White)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                        val c = detail?.course
                        Text(
                            c?.title ?: "课程章节",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = KbTextMain,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (total > 0) {
                            Spacer(Modifier.height(6.dp))
                            val pct = (done * 100 / total).coerceIn(0, 100)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "已完成 $done / $total ($pct%)",
                                    fontSize = 10.5.sp,
                                    color = if (done == total) Color(0xFF059669) else KbTextSub,
                                    fontWeight = if (done == total) FontWeight.SemiBold else FontWeight.Normal,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            ProgressBar(
                                fraction = done.toFloat() / total,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    HorizontalDivider(color = KbBorder)
                    Box(Modifier.weight(1f)) {
                        when {
                            courseId == null -> LearnHint("先在左侧选择课程")
                            detailLoading -> KbSkeletonList(rows = 6)
                            detailErr != null -> LearnError(detailErr ?: "", onRetry = { detailTick++ })
                            chs.isEmpty() -> LearnHint("这门课程还没有章节")
                            else -> LazyColumn(
                                Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                items(chs.size, key = { chs[it].id }) { idx ->
                                    val ch = chs[idx]
                                    ChapterRow(
                                        index = idx + 1,
                                        title = ch.title,
                                        finished = ch.id in finished,
                                        sel = ch.id == chapterId,
                                    ) { chapterId = ch.id }
                                }
                            }
                        }
                    }
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
            }

            // ---- 右：章节正文 ----
            Column(Modifier.weight(1f).fillMaxHeight().background(Color.White)) {
                // 顶部精简导航条（支持一键收起/展开左侧课程与章节目录）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(LearnRailBg)
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LearnChip(if (catalogCollapsed) "» 展开目录" else "« 收起目录", catalogCollapsed) {
                        catalogCollapsed = !catalogCollapsed
                    }
                    detail?.course?.title?.takeIf { it.isNotBlank() }?.let { ct ->
                        Text(
                            ct,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = KbTextSub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } ?: Spacer(Modifier.weight(1f))
                    detail?.course?.let { curCourse ->
                        TextButton(
                            onClick = { addCourseToPlanTarget = curCourse },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("+ 加入学习计划", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (total > 0 && currentIdx >= 0) {
                        Text(
                            "第 ${currentIdx + 1} / $total 章",
                            fontSize = 11.sp,
                            color = KbTextSub,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
                HorizontalDivider(color = KbBorder)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val ch = current
                    when {
                        courseId == null -> LearnHint("选择课程与章节后在这里阅读")
                        chapterId == null -> LearnHint("在左侧列表选择章节")
                        detailLoading -> KbSkeletonList(rows = 6)
                        ch == null -> KbSkeletonList(rows = 6)
                        else -> Crossfade(targetState = ch, animationSpec = tween(140), label = "chapter-reader") { targetCh ->
                            val prevCh = chs.getOrNull(currentIdx - 1)
                            val nextCh = chs.getOrNull(currentIdx + 1)
                            CourseChapterReader(
                                chapter = targetCh,
                                finished = targetCh.id in finished,
                                busy = busy,
                                onFinish = { mark(true) },
                                onReset = { mark(false) },
                                server = session.server,
                                token = session.token,
                                onOpenWeb = { openLearnInBrowser(session.server, "/courses/${courseId}") },
                                onSave = { html -> api.updateCourseChapter(session.token, targetCh.id, html) },
                                onSaved = { detailTick++ },
                                onLoadNote = { studyClient.getChapterNote(session.token, targetCh.id) },
                                onSaveNote = { txt -> studyClient.saveChapterNote(session.token, targetCh.id, txt) },
                                prevTitle = prevCh?.title,
                                nextTitle = nextCh?.title,
                                onPrev = prevCh?.let { p -> { chapterId = p.id } },
                                onNext = nextCh?.let { nx -> { chapterId = nx.id } },
                            )
                        }
                    }
                }
            }
        }

        val t = toast
        if (t != null) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF323232))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) { Text(t, fontSize = 12.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }

    if (certDlgOpen) {
        val learnerName = SwrCache.get<ApiClient.DmMeProfile>(session, "sidebar-me")?.name?.takeIf { it.isNotBlank() }
            ?: session.username.ifBlank { "学员" }
        DesktopCertificatesDialog(
            learnerName = learnerName,
            loading = certsLoading,
            certs = certs,
            onClose = { certDlgOpen = false },
        )
    }

    addCourseToPlanTarget?.let { targetCourse ->
        AddCourseToPlanDialog(
            session = session,
            client = studyClient,
            course = targetCourse,
            onDone = { msg ->
                addCourseToPlanTarget = null
                toast = msg
            },
            onDismiss = { addCourseToPlanTarget = null },
        )
    }
}

@Composable
private fun CourseRow(c: CourseItem, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    sel -> KbSidebarSelected
                    hovered -> Color.White
                    else -> Color.White.copy(alpha = 0.72f)
                }
            )
            .border(
                if (sel) 1.2.dp else 1.dp,
                if (sel) KbPrimary.copy(alpha = 0.45f) else if (hovered) KbCardBorderHover else KbBorder.copy(alpha = 0.75f),
                RoundedCornerShape(10.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Text(
            c.title.ifBlank { "（无标题）" },
            fontSize = 12.5.sp,
            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
            color = if (sel) KbPrimary else KbTextMain,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            c.category?.takeIf { it.isNotBlank() }?.let { catName ->
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(KbPrimary.copy(alpha = 0.10f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(catName, fontSize = 9.5.sp, color = KbPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (c.examPaperId != null) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFFFEF3C7))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text("含考试", fontSize = 9.5.sp, color = Color(0xFFB45309), fontWeight = FontWeight.Medium)
                }
            }
            c.ownerName?.takeIf { it.isNotBlank() }?.let { owner ->
                Text(owner, fontSize = 10.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ChapterRow(index: Int, title: String, finished: Boolean, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(
                when {
                    sel -> KbSidebarSelected
                    hovered -> KbHoverBg
                    else -> Color.Transparent
                }
            )
            .border(
                if (sel) 1.dp else 0.dp,
                if (sel) KbPrimary.copy(alpha = 0.35f) else Color.Transparent,
                RoundedCornerShape(9.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (finished) Color(0xFFD1FAE5) else if (sel) KbPrimary.copy(alpha = 0.14f) else Color(0xFFF1F5F9)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (finished) "✓" else "$index",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (finished) Color(0xFF059669) else if (sel) KbPrimary else KbTextSub,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            title.ifBlank { "未命名章节" },
            fontSize = 12.5.sp,
            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
            color = if (sel) KbPrimary else KbTextMain,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CourseChapterReader(
    chapter: ChapterItem,
    finished: Boolean,
    busy: Boolean,
    onFinish: () -> Unit,
    onReset: () -> Unit,
    server: String,
    token: String = "",
    onOpenWeb: () -> Unit,
    onSave: suspend (String) -> Unit,
    onSaved: () -> Unit,
    onLoadNote: (suspend () -> String)? = null,
    onSaveNote: (suspend (String) -> String)? = null,
    prevTitle: String? = null,
    nextTitle: String? = null,
    onPrev: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var editing by remember(chapter.id) { mutableStateOf(false) }
    var draft by remember(chapter.id) { mutableStateOf(chapter.content) }
    // 按章节 id 记忆：中途切到别的章节时，旧章节的「保存中…」与错误提示不会串到新章节上
    // （在途请求写回的是已被丢弃的那份状态，无副作用）
    var saving by remember(chapter.id) { mutableStateOf(false) }
    var editNote by remember(chapter.id) { mutableStateOf("") }

    var noteOpen by remember(chapter.id) { mutableStateOf(false) }
    var noteDraft by remember(chapter.id) { mutableStateOf("") }
    var noteSaved by remember(chapter.id) { mutableStateOf("") }
    var noteSaving by remember(chapter.id) { mutableStateOf(false) }
    var noteMsg by remember(chapter.id) { mutableStateOf("") }

    LaunchedEffect(chapter.id) {
        val loader = onLoadNote ?: return@LaunchedEffect
        runCatching { loader() }.onSuccess { txt ->
            noteDraft = txt
            noteSaved = txt
        }
    }

    if (editing) {
        // 章节正文编辑：管理员直接在桌面改，不必再开 Web（后端 PUT /admin/courses/chapters/{id}）
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp)) {
            Text(
                "编辑章节正文 · ${chapter.title.ifBlank { "未命名章节" }}",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = KbTextMain,
            )
            Text(
                "与 Web 端同格式（简单 HTML）；其余字段不动",
                fontSize = 10.5.sp,
                color = KbTextSub,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (editNote.isNotEmpty()) {
                Text(editNote, fontSize = 11.sp, color = Color(0xFFB45309), modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = RoundedCornerShape(8.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KbPrimary,
                    unfocusedBorderColor = KbBorder,
                ),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LearnButton(if (saving) "保存中…" else "保存", primary = true) {
                    if (saving) return@LearnButton
                    saving = true
                    editNote = ""
                    scope.launch {
                        try {
                            onSave(draft)
                            editing = false
                            onSaved()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            // 离开页面/切课程会取消这个 scope：取消不是失败，继续向上抛，
                            // 否则会被当成「保存失败」写到已经销毁的状态里
                            throw e
                        } catch (e: Exception) {
                            editNote = e.message ?: "保存失败（需要「课程管理」权限）"
                        } finally {
                            saving = false
                        }
                    }
                }
                LearnButton("取消", primary = false) {
                    if (!saving) {
                        draft = chapter.content
                        editing = false
                        editNote = ""
                    }
                }
            }
        }
        return
    }

    val blocks = remember(chapter.id, chapter.content) { DocHtml.parse(chapter.content) }
    var lightboxImg by remember(chapter.id) { mutableStateOf<Pair<ImageBitmap, String>?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 22.dp, end = 24.dp, top = 16.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        chapter.title.ifBlank { "未命名章节" },
                        fontSize = 20.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = KbTextMain,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenWeb, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("在 Web 端打开", fontSize = 11.5.sp)
                    }
                    TextButton(
                        onClick = { draft = chapter.content; editNote = ""; editing = true },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("编辑正文", fontSize = 11.5.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (finished) {
                        // 状态与操作分开：标签只表示状态，重置是明确的按钮（避免把状态标签当按钮）
                        LearnChip("✓ 已完成", true, onClick = {})
                        LearnButton(if (busy) "提交中…" else "重置进度", primary = false) {
                            if (!busy) onReset()
                        }
                    } else {
                        LearnButton(if (busy) "提交中…" else "标记完成", primary = true) {
                            if (!busy) onFinish()
                        }
                    }
                    if (onSaveNote != null) {
                        val hasNote = noteSaved.isNotBlank()
                        LearnChip(
                            label = if (noteOpen) "收起笔记" else if (hasNote) "本章笔记 · 已记录" else "写本章笔记",
                            sel = noteOpen || hasNote,
                            onClick = { noteOpen = !noteOpen; noteMsg = "" },
                        )
                    }
                    if (chapter.articleId != null) {
                        Text("关联文章 #${chapter.articleId}", fontSize = 10.5.sp, color = KbTextSub)
                    }
                }
                if (noteOpen && onSaveNote != null) {
                    Spacer(Modifier.height(10.dp))
                    val dirty = noteDraft != noteSaved
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFFAF9F5))
                            .border(1.dp, Color(0xFFE7E2D4), RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("我的本章学习笔记", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            Text("仅自己可见", fontSize = 10.5.sp, color = KbTextSub)
                            if (dirty) {
                                Text("· 未保存", fontSize = 10.5.sp, color = Color(0xFFB45309), fontWeight = FontWeight.Medium)
                            }
                            Spacer(Modifier.weight(1f))
                            if (noteMsg.isNotEmpty()) {
                                Text(noteMsg, fontSize = 11.sp, color = if (noteMsg.contains("失败")) LearnErrRed else Color(0xFF059669))
                            }
                            LearnButton(if (noteSaving) "保存中…" else "保存笔记", primary = dirty) {
                                if (noteSaving) return@LearnButton
                                noteSaving = true
                                noteMsg = ""
                                scope.launch {
                                    try {
                                        val saved = onSaveNote(noteDraft)
                                        noteSaved = saved
                                        noteDraft = saved
                                        noteMsg = "已保存"
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        noteMsg = e.message ?: "保存失败"
                                    } finally {
                                        noteSaving = false
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = noteDraft,
                            onValueChange = { noteDraft = it; if (noteMsg == "已保存") noteMsg = "" },
                            placeholder = { Text("记录本章要点、疑问或复盘心得…", fontSize = 12.sp) },
                            minLines = 3,
                            maxLines = 8,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color.White,
                                focusedBorderColor = KbPrimary,
                                unfocusedBorderColor = KbBorder,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = KbBorder)
                Spacer(Modifier.height(14.dp))
            }
        }
        if (blocks.isEmpty()) {
            item {
                Text(
                    if (chapter.content.isBlank()) "本章暂无正文，可在 Web 端编辑。" else "正文暂不可解析，请在 Web 端查看。",
                    fontSize = 12.5.sp,
                    color = KbTextSub,
                )
            }
        } else {
            items(blocks.size) { i ->
                SelectionContainer {
                    DocBlockView(
                        b = blocks[i],
                        server = server,
                        modifier = Modifier.fillMaxWidth(),
                        token = token,
                        onImageClick = { bmp, url -> lightboxImg = bmp to url },
                        onOpenWeb = onOpenWeb,
                    )
                }
            }
        }
        if (onPrev != null || onNext != null) {
            item {
                Spacer(Modifier.height(22.dp))
                HorizontalDivider(color = KbBorder)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (onPrev != null) {
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(LearnRailBg)
                                .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(onClick = onPrev)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Text("← 上一章", fontSize = 10.5.sp, color = KbTextSub)
                            Spacer(Modifier.height(2.dp))
                            Text(prevTitle.orEmpty().ifBlank { "上一章" }, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (onNext != null) {
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(LearnRailBg)
                                .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(onClick = onNext)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            Text("下一章 →", fontSize = 10.5.sp, color = KbPrimary)
                            Spacer(Modifier.height(2.dp))
                            Text(nextTitle.orEmpty().ifBlank { "下一章" }, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
    lightboxImg?.let { (bmp, url) ->
        DocImageLightbox(bitmap = bmp, url = url, onDismiss = { lightboxImg = null })
    }
}

// ---------------- 考试（原生在线限时答题 + 模拟刷题 + 错题本） ----------------

private enum class ExamListFilter(val label: String) { ALL("全部"), PASSED("已通过"), TODO("待通过") }
private enum class ExamWorkMode { PAPER, TAKING, PRACTICE, WRONG_BOOK, SELF_BANK, SELF_PRACTICE }

private data class ExamsSnap(val papers: List<ExamPaperItem>, val records: List<ExamRecordItem>)

@Composable
fun ExamsPanel(
    session: Session,
    onOpenSharedDoc: (Long, Long) -> Unit = { _, _ -> },
) {
    val api = remember(session) { ApiClient(session.server) }
    val studyClient = remember(session) { StudySelfClient(session.server) }
    val cachedExams = remember(session.server, session.token) { SwrCache.get<ExamsSnap>(session, "exams") }
    var papers by remember(session.server, session.token) { mutableStateOf(cachedExams?.papers ?: emptyList()) }
    var records by remember(session.server, session.token) { mutableStateOf(cachedExams?.records ?: emptyList()) }
    var paperId by remember(session.server, session.token) { mutableStateOf(cachedExams?.papers?.firstOrNull()?.id) }
    var workMode by remember(session.server, session.token) { mutableStateOf(ExamWorkMode.PAPER) }
    var selfCategory by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var loading by remember(session.server, session.token) { mutableStateOf(cachedExams == null) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var kw by remember(session.server, session.token) { mutableStateOf("") }
    var filter by remember(session.server, session.token) { mutableStateOf(ExamListFilter.ALL) }

    LaunchedEffect(session.server, session.token, tick) {
        loading = papers.isEmpty()
        err = null
        try {
            val pJob = async { api.examPapers(session.token) }
            val rJob = async { runCatching { api.examRecords(session.token) }.getOrDefault(emptyList()) }
            papers = pJob.await()
            records = rJob.await()
            SwrCache.put(session, "exams", ExamsSnap(papers, records))
            if (paperId == null || papers.none { it.id == paperId }) paperId = papers.firstOrNull()?.id
        } catch (e: Exception) {
            e.rethrowCancel()
            if (papers.isEmpty()) err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    val recsByPaper = remember(records) { records.groupBy { it.paperId } }
    val filteredPapers = remember(papers, recsByPaper, kw, filter) {
        val q = kw.trim().lowercase()
        papers.filter { p ->
            val pRecs = recsByPaper[p.id].orEmpty()
            val passed = pRecs.any { it.passed }
            val fOk = when (filter) {
                ExamListFilter.ALL -> true
                ExamListFilter.PASSED -> passed
                ExamListFilter.TODO -> !passed
            }
            val qOk = q.isEmpty() || p.title.lowercase().contains(q)
            fOk && qOk
        }
    }
    val paper = papers.firstOrNull { it.id == paperId }
    val railListState = rememberLazyListState()

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(278.dp).fillMaxHeight().background(LearnRailBg)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("考试中心", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                Spacer(Modifier.width(6.dp))
                Text("${filteredPapers.size}", fontSize = 11.sp, color = KbTextSub, style = TextStyle(fontFeatureSettings = "tnum"))
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { tick++ }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("刷新", fontSize = 11.sp)
                }
            }
            // 原生「刷题 / 自建题库 / 错题本」快捷三入口
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val pracOn = workMode == ExamWorkMode.PRACTICE
                val selfOn = workMode == ExamWorkMode.SELF_BANK || workMode == ExamWorkMode.SELF_PRACTICE
                val wrongOn = workMode == ExamWorkMode.WRONG_BOOK
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (pracOn) KbSidebarSelected else Color.White)
                        .border(1.dp, if (pracOn) KbPrimary.copy(alpha = 0.5f) else KbBorder, RoundedCornerShape(8.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { workMode = if (pracOn) ExamWorkMode.PAPER else ExamWorkMode.PRACTICE }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("模拟刷题", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (pracOn) KbPrimary else KbTextMain)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selfOn) KbSidebarSelected else Color.White)
                        .border(1.dp, if (selfOn) KbPrimary.copy(alpha = 0.5f) else KbBorder, RoundedCornerShape(8.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { workMode = if (selfOn) ExamWorkMode.PAPER else ExamWorkMode.SELF_BANK }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("自建题库", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (selfOn) KbPrimary else KbTextMain)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (wrongOn) KbSidebarSelected else Color.White)
                        .border(1.dp, if (wrongOn) KbPrimary.copy(alpha = 0.5f) else KbBorder, RoundedCornerShape(8.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { workMode = if (wrongOn) ExamWorkMode.PAPER else ExamWorkMode.WRONG_BOOK }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("错题本", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (wrongOn) KbPrimary else KbTextMain)
                }
            }
            Spacer(Modifier.height(6.dp))
            SearchBox(
                kw,
                { kw = it },
                Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                placeholder = "搜索试卷标题",
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (f in ExamListFilter.entries) {
                    LearnChip(f.label, filter == f) { filter = f }
                }
            }
            HorizontalDivider(color = KbBorder)
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList(rows = 6)
                    err != null -> LearnError(err ?: "", onRetry = { tick++ })
                    papers.isEmpty() -> LearnHint("暂无已发布的试卷")
                    filteredPapers.isEmpty() -> LearnHint("没有匹配的试卷")
                    else -> {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = railListState,
                            contentPadding = PaddingValues(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(filteredPapers, key = { it.id }) { p ->
                                ExamRow(
                                    p = p,
                                    recs = recsByPaper[p.id].orEmpty(),
                                    sel = workMode == ExamWorkMode.PAPER && p.id == paperId || workMode == ExamWorkMode.TAKING && p.id == paperId,
                                ) {
                                    paperId = p.id
                                    workMode = ExamWorkMode.PAPER
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(railListState),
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
        Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFF8F9FC))) {
            when (workMode) {
                ExamWorkMode.PRACTICE -> NativePracticeWorkspace(
                    session = session,
                    api = api,
                    onOpenWrongBook = { workMode = ExamWorkMode.WRONG_BOOK },
                    onBack = { workMode = ExamWorkMode.PAPER },
                )
                ExamWorkMode.SELF_BANK -> NativeSelfExamWorkspace(
                    session = session,
                    client = studyClient,
                    onStartSelfPractice = { cat ->
                        selfCategory = cat
                        workMode = ExamWorkMode.SELF_PRACTICE
                    },
                    onBack = { workMode = ExamWorkMode.PAPER },
                )
                ExamWorkMode.SELF_PRACTICE -> NativePracticeWorkspace(
                    session = session,
                    api = api,
                    category = selfCategory,
                    studyClient = studyClient,
                    onOpenWrongBook = { workMode = ExamWorkMode.WRONG_BOOK },
                    onBack = { workMode = ExamWorkMode.SELF_BANK },
                )
                ExamWorkMode.WRONG_BOOK -> NativeWrongBookWorkspace(
                    session = session,
                    api = api,
                    onStartPractice = { workMode = ExamWorkMode.PRACTICE },
                    onOpenSharedDoc = onOpenSharedDoc,
                    onBack = { workMode = ExamWorkMode.PAPER },
                )
                ExamWorkMode.TAKING -> {
                    val p = paper
                    if (p == null) {
                        workMode = ExamWorkMode.PAPER
                    } else {
                        NativeExamTakeWorkspace(
                            session = session,
                            api = api,
                            paper = p,
                            onFinished = {
                                tick++
                                workMode = ExamWorkMode.PAPER
                            },
                            onCancel = { workMode = ExamWorkMode.PAPER },
                        )
                    }
                }
                ExamWorkMode.PAPER -> {
                    val p = paper
                    when {
                        paperId == null -> LearnHint("选择一份试卷查看详情与成绩记录")
                        loading -> KbSkeletonList(rows = 6)
                        p == null -> LearnHint("试卷不存在")
                        else -> Crossfade(targetState = p, animationSpec = tween(140), label = "exam-detail") { targetPaper ->
                            ExamDetail(
                                paper = targetPaper,
                                records = recsByPaper[targetPaper.id].orEmpty(),
                                onStartNativeExam = { workMode = ExamWorkMode.TAKING },
                                onStartNativePractice = { workMode = ExamWorkMode.PRACTICE },
                                onOpenWrongBook = { workMode = ExamWorkMode.WRONG_BOOK },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamRow(p: ExamPaperItem, recs: List<ExamRecordItem>, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val passed = recs.any { it.passed }
    val bestScore = recs.maxOfOrNull { it.score }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    sel -> KbSidebarSelected
                    hovered -> Color.White
                    else -> Color.White.copy(alpha = 0.78f)
                }
            )
            .border(
                if (sel) 1.2.dp else 1.dp,
                if (sel) KbPrimary.copy(alpha = 0.45f) else if (hovered) KbCardBorderHover else KbBorder.copy(alpha = 0.75f),
                RoundedCornerShape(10.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                p.title.ifBlank { "考试 #${p.id}" },
                fontSize = 12.5.sp,
                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                color = if (sel) KbPrimary else KbTextMain,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (recs.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (passed) Color(0xFFECFDF5) else Color(0xFFFEF2F2))
                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                ) {
                    Text(
                        if (passed) "通过 ${bestScore ?: 0}" else "最高 ${bestScore ?: 0}",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (passed) Color(0xFF059669) else LearnErrRed,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            listOf(
                "${p.questionCount} 题",
                if (p.durationMin > 0) "${p.durationMin} 分钟" else "不限时",
                "及格 ${p.passScore}/${p.totalScore}",
            ).joinToString(" · "),
            fontSize = 10.5.sp,
            color = KbTextSub,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun ExamDetail(
    paper: ExamPaperItem,
    records: List<ExamRecordItem>,
    onStartNativeExam: () -> Unit,
    onStartNativePractice: () -> Unit,
    onOpenWrongBook: () -> Unit,
) {
    val passed = records.any { it.passed }
    val bestScore = records.maxOfOrNull { it.score }
    val recListState = rememberLazyListState()

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 920.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            // 顶部试卷概览 Hero 卡
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFFEEF2FF), Color(0xFFF8FAFF), Color.White)
                        )
                    )
                    .border(1.dp, KbPrimary.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        paper.title.ifBlank { "考试 #${paper.id}" },
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = KbTextMain,
                        modifier = Modifier.weight(1f),
                    )
                    if (records.isNotEmpty()) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (passed) Color(0xFFECFDF5) else Color(0xFFFEF2F2))
                                .border(0.8.dp, if (passed) Color(0xFF10B981).copy(alpha = 0.45f) else LearnErrRed.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            Text(
                                if (passed) "已通过 · 最高 ${bestScore ?: 0} 分" else "待通过 · 最高 ${bestScore ?: 0} 分",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (passed) Color(0xFF059669) else LearnErrRed,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFFF1F5F9))
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            Text("未参加", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
                        }
                    }
                }
                if (paper.description.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        paper.description.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim(),
                        fontSize = 12.5.sp,
                        color = KbTextSub,
                        lineHeight = 19.sp,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    LearnButton("开始在线考试", primary = true, onClick = onStartNativeExam)
                    if (paper.practiceEnabled) {
                        LearnButton("模拟刷题", primary = false, onClick = onStartNativePractice)
                    }
                    LearnButton("查看错题本", primary = false, onClick = onOpenWrongBook)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "支持客户端原生限时答题、即时判分与错题沉淀",
                        fontSize = 11.sp,
                        color = KbTextSub,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 4 格指标卡
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExamMetric("题目数量", "${paper.questionCount} 题", Color(0xFF4F46E5), Modifier.weight(1f))
                ExamMetric("试卷总分", "${paper.totalScore} 分", Color(0xFF0EA5E9), Modifier.weight(1f))
                ExamMetric("及格分数", "${paper.passScore} 分", Color(0xFF059669), Modifier.weight(1f))
                ExamMetric("考试时长", if (paper.durationMin > 0) "${paper.durationMin} 分钟" else "不限时", Color(0xFFD97706), Modifier.weight(1f))
            }

            Spacer(Modifier.height(16.dp))

            // 我的成绩记录卡
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(14.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(LearnRailBg)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("我的成绩记录", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                    Spacer(Modifier.width(8.dp))
                    Text("共 ${records.size} 次作答", fontSize = 11.sp, color = KbTextSub, style = TextStyle(fontFeatureSettings = "tnum"))
                }
                HorizontalDivider(color = KbBorder)
                if (records.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        KbEmptyState(glyph = "✓", title = "还没有参加过本场考试", desc = "点击上方「开始在线考试」即可直接在客户端内开始作答")
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), state = recListState) {
                            items(records, key = { it.id }) { r ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "${r.score} 分",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (r.passed) Color(0xFF059669) else LearnErrRed,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                        modifier = Modifier.width(68.dp),
                                    )
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (r.passed) Color(0xFFECFDF5) else Color(0xFFFEF2F2))
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            if (r.passed) "通过" else "未通过",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (r.passed) Color(0xFF059669) else LearnErrRed,
                                        )
                                    }
                                    if (r.pendingCount > 0) {
                                        Spacer(Modifier.width(8.dp))
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xFFFEF3C7))
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                        ) {
                                            Text("待阅卷 ${r.pendingCount} 题", fontSize = 10.5.sp, color = Color(0xFFB45309))
                                        }
                                    }
                                    Text(
                                        listOf(fmtLearnTime(r.submittedAt), "${r.questionCount} 题").joinToString(" · "),
                                        fontSize = 11.5.sp,
                                        color = KbTextSub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.End,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                HorizontalDivider(color = Color(0xFFF3F4F6))
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(recListState),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp, top = 4.dp, bottom = 4.dp),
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
    }
}

private fun stripExamHtml(raw: String): String =
    raw.replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
        .replace(Regex("\\s+"), " ")
        .trim()

private fun parseExamDeadlineMillis(iso: String): Long {
    if (iso.isBlank()) return 0L
    return runCatching {
        val clean = iso.trim().replace(' ', 'T').take(19)
        val ldt = java.time.LocalDateTime.parse(clean)
        ldt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrDefault(0L)
}

private fun fmtExamCountdown(sec: Int): String {
    val m = sec / 60
    val s = sec % 60
    return String.format(java.util.Locale.US, "%02d:%02d", m, s)
}

@Composable
private fun NativeExamTakeWorkspace(
    session: Session,
    api: ApiClient,
    paper: ExamPaperItem,
    onFinished: () -> Unit,
    onCancel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var stage by remember(paper.id) { mutableStateOf("loading") } // loading / intro / doing / result
    var detail by remember(paper.id) { mutableStateOf<ApiClient.ExamTakeDetailDto?>(null) }
    var err by remember(paper.id) { mutableStateOf<String?>(null) }
    var recordId by remember(paper.id) { mutableStateOf(0L) }
    var deadlineMs by remember(paper.id) { mutableStateOf(0L) }
    var remainingSec by remember(paper.id) { mutableStateOf(0) }
    var idx by remember(paper.id) { mutableStateOf(0) }
    var answers by remember(paper.id) { mutableStateOf<Map<Long, Set<String>>>(emptyMap()) }
    var textAnswers by remember(paper.id) { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var starting by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var confirmSubmit by remember { mutableStateOf(false) }
    var confirmAbort by remember { mutableStateOf(false) }
    var submitRes by remember(paper.id) { mutableStateOf<ApiClient.ExamSubmitResultDto?>(null) }

    val questions = detail?.questions.orEmpty()

    fun buildSubmitItems(): List<Pair<Long, List<String>>> =
        questions.mapNotNull { q ->
            val t = q.type.uppercase()
            val manual = t == "FILL" || t == "ESSAY"
            val ans = if (manual) {
                textAnswers[q.id]?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
            } else {
                answers[q.id]?.toList() ?: emptyList()
            }
            if (ans.isEmpty()) null else q.id to ans
        }

    fun doSubmit() {
        if (submitting || recordId <= 0L) return
        submitting = true
        confirmSubmit = false
        err = null
        scope.launch {
            try {
                submitRes = api.submitExam(session.token, paper.id, recordId, buildSubmitItems())
                stage = "result"
            } catch (e: Exception) {
                e.rethrowCancel()
                err = e.message ?: "交卷失败"
            } finally {
                submitting = false
            }
        }
    }

    LaunchedEffect(paper.id) {
        stage = "loading"
        err = null
        try {
            detail = api.examTakeDetail(session.token, paper.id)
            stage = "intro"
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载试卷失败"
        }
    }

    LaunchedEffect(stage, deadlineMs) {
        if (stage == "doing" && deadlineMs > 0L) {
            while (true) {
                val left = ((deadlineMs - System.currentTimeMillis()) / 1000L).toInt()
                remainingSec = left.coerceAtLeast(0)
                if (left <= 0) {
                    doSubmit()
                    break
                }
                delay(1000)
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 880.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            // 顶部工作条
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KbGhostAction("← 返回试卷") {
                    if (stage == "doing") confirmAbort = true else onCancel()
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    detail?.title?.ifBlank { paper.title } ?: paper.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (stage == "doing") {
                    if (deadlineMs > 0L) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (remainingSec < 60) Color(0xFFFEF2F2) else KbAccentSoft)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                "剩余 " + fmtExamCountdown(remainingSec),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (remainingSec < 60) LearnErrRed else KbPrimary,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    KbPrimaryAction(if (submitting) "交卷中…" else "提交试卷", enabled = !submitting) {
                        confirmSubmit = true
                    }
                }
            }

            if (err != null) {
                Spacer(Modifier.height(8.dp))
                Text(err ?: "", fontSize = 12.sp, color = LearnErrRed)
            }

            Spacer(Modifier.height(14.dp))

            when (stage) {
                "loading" -> KbSkeletonList(rows = 6)
                "intro" -> {
                    KbSurface(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(detail?.title?.ifBlank { paper.title } ?: paper.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "共 ${questions.size} 题  ·  总分 ${detail?.totalScore ?: paper.totalScore} 分  ·  及格 ${detail?.passScore ?: paper.passScore} 分  ·  " +
                                    if ((detail?.durationMin ?: paper.durationMin) > 0) "限时 ${detail?.durationMin ?: paper.durationMin} 分钟" else "不限时",
                                fontSize = 12.5.sp,
                                color = KbTextSub,
                            )
                            Spacer(Modifier.height(22.dp))
                            KbPrimaryAction(if (starting) "正在开启考场…" else "确认开始作答", enabled = !starting && questions.isNotEmpty()) {
                                starting = true
                                err = null
                                scope.launch {
                                    try {
                                        val s = api.startExam(session.token, paper.id)
                                        recordId = s.recordId
                                        deadlineMs = parseExamDeadlineMillis(s.deadlineAt)
                                        idx = 0
                                        stage = "doing"
                                    } catch (e: Exception) {
                                        e.rethrowCancel()
                                        err = e.message ?: "无法开启考试"
                                    } finally {
                                        starting = false
                                    }
                                }
                            }
                        }
                    }
                }
                "result" -> {
                    val res = submitRes
                    KbSurface(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val ok = res?.passed == true
                            Text(
                                if (ok) "恭喜，考试已通过" else "试卷已提交",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (ok) Color(0xFF059669) else KbTextMain,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "本次得分：${res?.score ?: 0.0} 分",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = KbPrimary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text("如包含填空或问答题，人工评阅完成后总分将自动更新。", fontSize = 12.sp, color = KbTextSub)
                            Spacer(Modifier.height(22.dp))
                            KbPrimaryAction("完成并查看记录") { onFinished() }
                        }
                    }
                }
                else -> {
                    val q = questions.getOrNull(idx) ?: return@Column
                    val t = q.type.uppercase()
                    val manual = t == "FILL" || t == "ESSAY"
                    val multi = t.contains("MULTI")
                    val typeLabel = when {
                        multi -> "多选题"
                        t == "JUDGE" || t == "TRUE_FALSE" -> "判断题"
                        t == "FILL" -> "填空题"
                        t == "ESSAY" -> "问答题"
                        else -> "单选题"
                    }

                    // 题号快捷跳转条
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        questions.forEachIndexed { qi, item ->
                            val done = (answers[item.id]?.isNotEmpty() == true) || !textAnswers[item.id].isNullOrBlank()
                            val cur = qi == idx
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        when {
                                            cur -> KbPrimary
                                            done -> KbAccentSoft
                                            else -> Color.White
                                        }
                                    )
                                    .border(1.dp, if (cur) KbPrimary else KbBorder, RoundedCornerShape(8.dp))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { idx = qi },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "${qi + 1}",
                                    fontSize = 11.5.sp,
                                    fontWeight = if (cur || done) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        cur -> Color.White
                                        done -> KbPrimary
                                        else -> KbTextSub
                                    },
                                )
                            }
                        }
                    }

                    val qScroll = rememberScrollState()
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(qScroll)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            KbSurface(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(18.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        KbTag(typeLabel, KbTone.Primary)
                                        Text("第 ${idx + 1} / ${questions.size} 题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                        Text("（${q.score} 分）", fontSize = 12.sp, color = KbTextSub)
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    SelectionContainer {
                                        Text(stripExamHtml(q.content), fontSize = 14.5.sp, lineHeight = 22.sp, color = KbTextMain)
                                    }
                                }
                            }

                            if (manual) {
                                KbSurface(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp)) {
                                        OutlinedTextField(
                                            value = textAnswers[q.id].orEmpty(),
                                            onValueChange = { textAnswers = textAnswers + (q.id to it) },
                                            minLines = if (t == "ESSAY") 5 else 2,
                                            maxLines = 10,
                                            placeholder = { Text("在此输入你的答案…", fontSize = 12.5.sp, color = KbTextSub) },
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = KbPrimary,
                                                unfocusedBorderColor = KbBorder,
                                            ),
                                        )
                                    }
                                }
                            } else {
                                q.options.forEach { opt ->
                                    val selected = answers[q.id]?.contains(opt.label) == true
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(if (selected) KbAccentSoft else Color.White)
                                            .border(
                                                if (selected) 1.4.dp else 1.dp,
                                                if (selected) KbPrimary else KbBorder,
                                                RoundedCornerShape(11.dp),
                                            )
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .clickable {
                                                val curSet = answers[q.id].orEmpty()
                                                val nextSet = if (multi) {
                                                    if (selected) curSet - opt.label else curSet + opt.label
                                                } else {
                                                    setOf(opt.label)
                                                }
                                                answers = answers + (q.id to nextSet)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(if (selected) KbPrimary else Color(0xFFF1F5F9)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                opt.label,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (selected) Color.White else KbTextSub,
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Text(stripExamHtml(opt.content), fontSize = 13.5.sp, color = KbTextMain, lineHeight = 20.sp)
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(qScroll),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                            style = defaultScrollbarStyle().copy(
                                thickness = 6.dp,
                                unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.28f),
                                hoverColor = Color(0xFF475569).copy(alpha = 0.58f),
                            ),
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KbGhostAction("上一题", enabled = idx > 0) { idx -= 1 }
                        val answeredCount = questions.count { item ->
                            (answers[item.id]?.isNotEmpty() == true) || !textAnswers[item.id].isNullOrBlank()
                        }
                        Text("已答 $answeredCount / ${questions.size} 题", fontSize = 12.sp, color = KbTextSub)
                        if (idx < questions.lastIndex) {
                            KbPrimaryAction("下一题") { idx += 1 }
                        } else {
                            KbPrimaryAction("确认交卷", enabled = !submitting) { confirmSubmit = true }
                        }
                    }
                }
            }
        }
    }

    if (confirmSubmit) {
        val unanswered = questions.count { item ->
            answers[item.id].isNullOrEmpty() && textAnswers[item.id].isNullOrBlank()
        }
        KbDialog(
            onDismissRequest = { confirmSubmit = false },
            title = { Text("提交试卷", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = {
                Text(
                    if (unanswered > 0) "还有 $unanswered 道题尚未作答，确定现在交卷吗？"
                    else "已完成全部题目，确定提交试卷吗？",
                    fontSize = 13.sp,
                    color = KbTextSub,
                )
            },
            confirmButton = { KbPrimaryAction("立即交卷") { doSubmit() } },
            dismissButton = { TextButton(onClick = { confirmSubmit = false }) { Text("继续检查", fontSize = 12.sp) } },
        )
    }

    if (confirmAbort) {
        KbDialog(
            onDismissRequest = { confirmAbort = false },
            title = { Text("退出当前考试？", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
            text = { Text("离开后当前未提交的作答内容不会保存，确定离开考场吗？", fontSize = 13.sp, color = KbTextSub) },
            confirmButton = {
                KbPrimaryAction("离开考场") {
                    confirmAbort = false
                    onCancel()
                }
            },
            dismissButton = { TextButton(onClick = { confirmAbort = false }) { Text("继续作答", fontSize = 12.sp) } },
        )
    }
}

@Composable
private fun NativePracticeWorkspace(
    session: Session,
    api: ApiClient,
    category: String? = null,
    studyClient: StudySelfClient? = null,
    onOpenWrongBook: () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var sessionId by remember { mutableStateOf("") }
    var questions by remember { mutableStateOf<List<ApiClient.ExamQuestionDto>>(emptyList()) }
    var idx by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var checkRes by remember { mutableStateOf<ApiClient.PracticeCheckDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var checking by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var answeredCount by remember { mutableStateOf(0) }
    var correctCount by remember { mutableStateOf(0) }

    fun loadBatch() {
        loading = true
        err = null
        idx = 0
        selected = emptySet()
        checkRes = null
        answeredCount = 0
        correctCount = 0
        scope.launch {
            try {
                val s = if (!category.isNullOrBlank() && studyClient != null) {
                    studyClient.startCategoryPractice(session.token, category, 10)
                } else {
                    api.startPractice(session.token, 10)
                }
                sessionId = s.sessionId
                questions = s.questions
            } catch (e: Exception) {
                e.rethrowCancel()
                err = e.message ?: "开启模拟刷题失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(session.server, session.token, category) { loadBatch() }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 860.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KbGhostAction("← 返回") { onBack() }
                Text(
                    if (!category.isNullOrBlank()) "个人自建题库刷题（仅自己可见）" else "模拟刷题（不计入正式考试成绩）",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                    modifier = Modifier.weight(1f),
                )
                if (answeredCount > 0) {
                    KbTag("正确 $correctCount / $answeredCount", KbTone.Success)
                }
                KbGhostAction("错题本") { onOpenWrongBook() }
                KbGhostAction("换一组") { loadBatch() }
            }

            Spacer(Modifier.height(14.dp))

            when {
                loading -> KbSkeletonList(rows = 5)
                err != null -> LearnError(err ?: "", onRetry = { loadBatch() })
                questions.isEmpty() -> LearnHint("题库暂无可练习题目")
                else -> {
                    val q = questions.getOrNull(idx) ?: return@Column
                    val t = q.type.uppercase()
                    val multi = t.contains("MULTI")
                    val manual = t == "FILL" || t == "ESSAY"
                    val scroll = rememberScrollState()

                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KbSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KbTag(if (multi) "多选" else if (manual) "主观题" else "单选/判断", KbTone.Primary)
                                    Text("第 ${idx + 1} / ${questions.size} 题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                }
                                Spacer(Modifier.height(10.dp))
                                SelectionContainer {
                                    Text(stripExamHtml(q.content), fontSize = 14.5.sp, lineHeight = 22.sp, color = KbTextMain)
                                }
                            }
                        }

                        if (manual) {
                            KbSurface(Modifier.fillMaxWidth()) {
                                Text(
                                    "该题为主观题（填空/问答），练习模式不做自动判分，可直接点「下一题」继续。",
                                    fontSize = 12.5.sp,
                                    color = KbTextSub,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        } else {
                            q.options.forEach { opt ->
                                val on = opt.label in selected
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(if (on) KbAccentSoft else Color.White)
                                        .border(if (on) 1.4.dp else 1.dp, if (on) KbPrimary else KbBorder, RoundedCornerShape(11.dp))
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable(enabled = checkRes == null && !checking) {
                                            selected = if (multi) {
                                                if (on) selected - opt.label else selected + opt.label
                                            } else {
                                                setOf(opt.label)
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier.size(26.dp).clip(CircleShape).background(if (on) KbPrimary else Color(0xFFF1F5F9)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(opt.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.White else KbTextSub)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(stripExamHtml(opt.content), fontSize = 13.5.sp, color = KbTextMain)
                                }
                            }
                        }

                        checkRes?.let { cr ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (cr.correct) Color(0xFFECFDF5) else Color(0xFFFEF2F2))
                                    .border(1.dp, if (cr.correct) Color(0xFFA7F3D0) else Color(0xFFFECACA), RoundedCornerShape(12.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    if (cr.correct) "✓ 回答正确" else "✗ 回答有误（已自动加入错题本）",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (cr.correct) Color(0xFF047857) else LearnErrRed,
                                )
                                if (cr.correctText.isNotBlank()) {
                                    Text("正确答案：${cr.correctText}", fontSize = 12.5.sp, color = KbTextMain)
                                }
                                if (cr.analysis.isNotBlank()) {
                                    Text("解析：${cr.analysis}", fontSize = 12.sp, color = KbTextSub, lineHeight = 18.sp)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        if (!manual && checkRes == null) {
                            KbPrimaryAction(if (checking) "判题中…" else "提交答案", enabled = selected.isNotEmpty() && !checking) {
                                checking = true
                                scope.launch {
                                    try {
                                        val r = api.practiceCheck(session.token, sessionId, q.id, selected.toList())
                                        checkRes = r
                                        answeredCount += 1
                                        if (r.correct) correctCount += 1
                                    } catch (e: Exception) {
                                        e.rethrowCancel()
                                        err = e.message ?: "判题失败"
                                    } finally {
                                        checking = false
                                    }
                                }
                            }
                        } else if (idx < questions.lastIndex) {
                            KbPrimaryAction("下一题") {
                                idx += 1
                                selected = emptySet()
                                checkRes = null
                            }
                        } else {
                            KbPrimaryAction("本组完成，再来一组") { loadBatch() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NativeWrongBookWorkspace(
    session: Session,
    api: ApiClient,
    onStartPractice: () -> Unit,
    onOpenSharedDoc: (Long, Long) -> Unit = { _, _ -> },
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val loopClient = remember(session.server) { UserAiAndWrongLoopClient(session.server) }
    var items by remember { mutableStateOf<List<ApiClient.WrongQuestionDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var bannerMsg by remember { mutableStateOf("") }
    var bannerOk by remember { mutableStateOf(true) }
    var convertingAll by remember { mutableStateOf(false) }
    var convertingIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var convertedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var expandedRelatedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var relatedLoadingIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var relatedMap by remember { mutableStateOf<Map<Long, List<WrongRelatedDocDto>>>(emptyMap()) }
    val listState = rememberLazyListState()

    fun reload() {
        loading = true
        err = null
        scope.launch {
            try {
                items = api.wrongBook(session.token)
            } catch (e: Exception) {
                e.rethrowCancel()
                err = e.message ?: "加载错题本失败"
            } finally {
                loading = false
            }
        }
    }

    fun convertToCards(ids: List<Long>, batch: Boolean) {
        if (ids.isEmpty()) return
        if (batch) convertingAll = true else convertingIds = convertingIds + ids
        bannerMsg = ""
        scope.launch {
            try {
                val res = loopClient.wrongToCards(session.token, ids)
                convertedIds = convertedIds + ids
                bannerOk = true
                bannerMsg = if (res.created > 0 && res.skipped > 0) {
                    "已新增 ${res.created} 张复习卡（跳过已存在 ${res.skipped} 张）"
                } else if (res.created > 0) {
                    "已转为 ${res.created} 张复习卡，可在「复习卡」模块按遗忘曲线复习"
                } else {
                    "所选错题已在复习卡中（跳过 ${res.skipped} 张）"
                }
            } catch (e: Exception) {
                e.rethrowCancel()
                bannerOk = false
                bannerMsg = e.message ?: "转复习卡失败"
            } finally {
                if (batch) convertingAll = false else convertingIds = convertingIds - ids.toSet()
            }
        }
    }

    fun toggleRelatedDocs(qid: Long) {
        if (qid in expandedRelatedIds) {
            expandedRelatedIds = expandedRelatedIds - qid
            return
        }
        expandedRelatedIds = expandedRelatedIds + qid
        if (relatedMap.containsKey(qid) || qid in relatedLoadingIds) return
        relatedLoadingIds = relatedLoadingIds + qid
        scope.launch {
            try {
                val docs = loopClient.wrongRelatedDocs(session.token, qid)
                relatedMap = relatedMap + (qid to docs)
            } catch (e: Exception) {
                e.rethrowCancel()
                relatedMap = relatedMap + (qid to emptyList())
            } finally {
                relatedLoadingIds = relatedLoadingIds - qid
            }
        }
    }

    LaunchedEffect(session.server, session.token) { reload() }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 880.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KbGhostAction("← 返回") { onBack() }
                Text("我的错题本（共 ${items.size} 题）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain, modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) {
                    KbGhostAction(
                        if (convertingAll) "转卡中…" else "全部转复习卡",
                        enabled = !convertingAll,
                    ) {
                        convertToCards(items.map { it.id }, batch = true)
                    }
                }
                KbGhostAction("去刷题巩固") { onStartPractice() }
                KbGhostAction("刷新") { reload() }
            }

            if (bannerMsg.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (bannerOk) Color(0xFFECFDF5) else Color(0xFFFEF2F2))
                        .border(1.dp, if (bannerOk) Color(0xFFA7F3D0) else Color(0xFFFECACA), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        bannerMsg,
                        fontSize = 12.sp,
                        color = if (bannerOk) Color(0xFF047857) else LearnErrRed,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "关闭",
                        fontSize = 11.5.sp,
                        color = KbTextSub,
                        modifier = Modifier
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { bannerMsg = "" }
                            .padding(horizontal = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> KbSkeletonList(rows = 5)
                    err != null -> LearnError(err ?: "", onRetry = { reload() })
                    items.isEmpty() -> KbEmptyState(glyph = "✓", title = "错题本为空", desc = "刷题答错的题目会自动收录在这里，答对或标记掌握后移出")
                    else -> {
                        LazyColumn(
                            Modifier.fillMaxSize().padding(end = 10.dp),
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp),
                        ) {
                            items(items, key = { it.id }) { w ->
                                val isConverting = w.id in convertingIds
                                val isConverted = w.id in convertedIds
                                val isExpanded = w.id in expandedRelatedIds
                                val isRelLoading = w.id in relatedLoadingIds
                                val relDocs = relatedMap[w.id]
                                KbSurface(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        SelectionContainer {
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(w.content, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = KbTextMain, lineHeight = 21.sp)
                                                if (w.correctText.isNotBlank()) {
                                                    Text("正确答案：${w.correctText}", fontSize = 12.5.sp, color = Color(0xFF059669), fontWeight = FontWeight.Medium)
                                                }
                                                if (w.lastAnswer.isNotBlank()) {
                                                    Text("上次误选：${w.lastAnswer}", fontSize = 12.sp, color = LearnErrRed)
                                                }
                                                if (w.analysis.isNotBlank()) {
                                                    Text("解析：${w.analysis}", fontSize = 12.sp, color = KbTextSub, lineHeight = 18.sp)
                                                }
                                            }
                                        }
                                        Row(
                                            Modifier.fillMaxWidth().padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            KbGhostAction(if (isExpanded) "收起关联文档" else "关联知识库文档") {
                                                toggleRelatedDocs(w.id)
                                            }
                                            KbGhostAction(
                                                when {
                                                    isConverting -> "转卡中…"
                                                    isConverted -> "✓ 已转复习卡"
                                                    else -> "转复习卡"
                                                },
                                                enabled = !isConverting,
                                            ) {
                                                convertToCards(listOf(w.id), batch = false)
                                            }
                                            KbGhostAction("标记已掌握") {
                                                scope.launch {
                                                    runCatching { api.clearWrong(session.token, w.id) }
                                                        .onSuccess { items = items.filterNot { it.id == w.id } }
                                                }
                                            }
                                        }
                                        if (isExpanded) {
                                            Column(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 4.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color(0xFFF8FAFC))
                                                    .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                                    .padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text("关联知识库文档", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub)
                                                when {
                                                    isRelLoading -> Text("正在检索关联文档…", fontSize = 12.sp, color = KbTextSub)
                                                    relDocs.isNullOrEmpty() -> Text("未匹配到相关知识库文档", fontSize = 12.sp, color = KbTextSub)
                                                    else -> relDocs.forEach { doc ->
                                                        Column(
                                                            Modifier
                                                                .fillMaxWidth()
                                                                .clip(RoundedCornerShape(8.dp))
                                                                .background(Color.White)
                                                                .border(1.dp, KbBorder.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                                                                .pointerHoverIcon(PointerIcon.Hand)
                                                                .clickable { onOpenSharedDoc(doc.shareId, doc.docId) }
                                                                .padding(horizontal = 12.dp, vertical = 9.dp),
                                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                                        ) {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                Text(
                                                                    doc.title,
                                                                    fontSize = 12.5.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = KbPrimary,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                    modifier = Modifier.weight(1f),
                                                                )
                                                                Spacer(Modifier.width(8.dp))
                                                                Text("打开文档 →", fontSize = 11.sp, color = KbPrimary)
                                                            }
                                                            if (doc.snippet.isNotBlank()) {
                                                                Text(
                                                                    doc.snippet,
                                                                    fontSize = 11.5.sp,
                                                                    color = KbTextSub,
                                                                    maxLines = 2,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                    lineHeight = 17.sp,
                                                                )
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
    }
}

@Composable
private fun ExamMetric(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(13.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(13.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
            Text(label, fontSize = 11.sp, color = KbTextSub)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            value,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = KbTextMain,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun LearnButton(label: String, primary: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        label,
        fontSize = 12.sp,
        color = if (primary) Color.White else KbPrimary,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    primary && hovered -> KbAccentHover
                    primary -> KbPrimary
                    hovered -> KbAccentSoft
                    else -> Color.White
                }
            )
            .border(1.dp, if (primary) KbPrimary else KbPrimary.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

// ---------------- 通用小件 ----------------

@Composable
private fun LearnChip(label: String, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        label,
        fontSize = 10.5.sp,
        color = if (sel || hovered) KbPrimary else KbTextSub,
        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            // 单独限宽：超长分类名自己省略，不要把整行推出面板右缘（N97）
            .widthIn(max = 132.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (sel) KbSidebarSelected else if (hovered) KbAccentSoft else Color(0xFFF1F5F9))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFE5E7EB))) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(KbPrimary),
        )
    }
}

@Composable
private fun LearnHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 12.sp, color = KbTextSub, textAlign = TextAlign.Center, lineHeight = 19.sp)
    }
}

@Composable
private fun LearnError(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, fontSize = 12.sp, color = LearnErrRed, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRetry) { Text("重试", fontSize = 12.sp) }
    }
}

private fun fmtLearnTime(raw: String?): String {
    if (raw.isNullOrBlank()) return "—"
    return raw.replace('T', ' ').take(16)
}

private fun openLearnInBrowser(server: String, path: String) {
    val base = server.trimEnd('/')
    val url = if (path.startsWith("http")) path else "$base/${path.trimStart('/')}"
    runCatching { Desktop.getDesktop().browse(URI.create(url)) }
}

@Composable
private fun DesktopCertificatesDialog(
    learnerName: String,
    loading: Boolean,
    certs: List<ApiClient.CertificateItem>,
    onClose: () -> Unit,
) {
    var activeCert by remember(certs) { mutableStateOf(certs.firstOrNull()) }
    KbDialog(
        onDismissRequest = onClose,
        title = { Text("我的结业证书", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
        text = {
            Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    loading -> KbSkeletonList(rows = 3)
                    certs.isEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                        Text("暂未获得结业证书（完成课程全部章节并通过对应考试后自动颁发）", fontSize = 12.5.sp, color = KbTextSub)
                    }
                    else -> {
                        if (certs.size > 1) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                certs.forEach { c ->
                                    LearnChip(c.courseTitle, activeCert?.certNo == c.certNo) { activeCert = c }
                                }
                            }
                        }
                        val cur = activeCert ?: certs.first()
                        SelectionContainer {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Brush.verticalGradient(listOf(Color(0xFFFDF9EE), Color(0xFFF6ECD2))))
                                    .border(2.dp, Color(0xFFB08D3E), RoundedCornerShape(12.dp))
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("结 业 证 书", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A6A1D))
                                Box(Modifier.width(140.dp).height(1.dp).background(Color(0xFFC9A94E)))
                                Text("兹 证 明", fontSize = 12.5.sp, color = Color(0xFF6B5A38))
                                Text(learnerName, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2D2018))
                                Text(
                                    "已完成课程《${cur.courseTitle}》全部章节学习，并通过结业考试",
                                    fontSize = 13.5.sp,
                                    color = Color(0xFF4A3A24),
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    "成绩 ${cur.score} 分，成绩合格，特发此证。",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF8A1F1F),
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column {
                                        Text("证书编号：${cur.certNo.ifBlank { "—" }}", fontSize = 11.5.sp, color = Color(0xFF6B5A38))
                                        Text("颁发日期：${fmtLearnTime(cur.issuedAt)}", fontSize = 11.5.sp, color = Color(0xFF6B5A38))
                                    }
                                    Text("知识库培训中心", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF8A6A1D))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("关闭", fontSize = 12.sp) }
        },
    )
}