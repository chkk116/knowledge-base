package com.kb.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.roundToInt

/**
 * 桌面端复习卡片（SM-2 间隔重复）：
 * - 双视图：「开始复习」沉浸式 3D 翻面学习台 + 「全部卡片」搜索/筛选/新建/编辑/删除管理库；
 * - 键盘流：复习台支持 `Space / Enter` 翻面、`1 / 2 / 3 / 4` 快速评分；
 * - 实时 SM-2 下次间隔预估：四档按钮直接显示「10 分钟 / N 天」，口碑对齐 Anki；
 * - 本轮结束给出完整记忆率统计卡片，全部自绘矢量图标，零 emoji 豆腐块。
 */
private data class CardsSnap(
    val due: List<ApiClient.CardItem>,
    val all: List<ApiClient.CardItem>,
    val summary: ApiClient.CardSummary?,
)

private enum class CardsTab { STUDY, LIBRARY }
private enum class CardFilter(val label: String) { ALL("全部"), DUE("待复习"), LEARNED("已学"), NEW("新卡") }
private enum class CardSort(val label: String) { DUE("按到期"), REPS("按复习次数"), RECENT("按最新创建") }

private data class RoundStats(
    val again: Int = 0,
    val hard: Int = 0,
    val good: Int = 0,
    val easy: Int = 0,
) {
    val total: Int get() = again + hard + good + easy
    val remembered: Int get() = good + easy
    val ratePct: Int get() = if (total == 0) 0 else ((remembered * 100f) / total).roundToInt()
}

private val CardAccentRose = Color(0xFFDC2626)
private val CardAccentAmber = Color(0xFFD97706)
private val CardAccentEmerald = Color(0xFF059669)
private val CardAccentIndigo = KbPrimary

@Composable
fun CardsPanel(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val cached = remember(session.server, session.token) { SwrCache.get<CardsSnap>(session, "cards-v2") }

    var due by remember(session.server, session.token) { mutableStateOf(cached?.due ?: emptyList()) }
    var allCards by remember(session.server, session.token) { mutableStateOf(cached?.all ?: emptyList()) }
    var summary by remember(session.server, session.token) { mutableStateOf(cached?.summary) }
    var loading by remember(session.server, session.token) { mutableStateOf(cached == null) }
    var err by remember(session.server, session.token) { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }

    var tab by remember(session.server, session.token) { mutableStateOf(CardsTab.STUDY) }
    var idx by remember(session.server, session.token) { mutableStateOf(0) }
    var flipped by remember(session.server, session.token) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var roundDone by remember(session.server, session.token) { mutableStateOf(false) }
    var roundStats by remember(session.server, session.token) { mutableStateOf(RoundStats()) }
    var toast by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // (text, isError)

    // 卡片库筛选/搜索/排序
    var keyword by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(CardFilter.ALL) }
    var sort by remember { mutableStateOf(CardSort.DUE) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    var flippedPreviewIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    // 新建 / 编辑弹窗
    var editorOpen by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<ApiClient.CardItem?>(null) }

    val studyFocus = remember { FocusRequester() }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2400)
            toast = null
        }
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = due.isEmpty() && allCards.isEmpty() && summary == null
        err = null
        try {
            coroutineScope {
                val dueJob = async { api.flashcardsDue(session.token) }
                val allJob = async { api.flashcardsAll(session.token) }
                val sumJob = async { api.flashcardSummary(session.token) }
                due = dueJob.await()
                allCards = allJob.await()
                summary = sumJob.await()
            }
            SwrCache.put(session, "cards-v2", CardsSnap(due, allCards, summary))
            idx = 0
            flipped = false
            roundDone = false
            roundStats = RoundStats()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (due.isEmpty() && allCards.isEmpty() && summary == null) {
                err = e.message ?: "加载失败"
            } else {
                toast = (e.message ?: "刷新失败") to true
            }
        } finally {
            loading = false
        }
    }

    // 切回学习台且未打开弹窗时聚焦，保证 Space / 1~4 键盘快捷键立刻可用
    LaunchedEffect(tab, editorOpen, loading, due.size, roundDone) {
        if (tab == CardsTab.STUDY && !editorOpen && !loading && !roundDone && due.isNotEmpty()) {
            runCatching { studyFocus.requestFocus() }
        }
    }

    fun grade(g: String) {
        val card = due.getOrNull(idx) ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                api.reviewFlashcard(session.token, card.id, g)
                SwrCache.invalidate(session, "cards-v2")
                roundStats = when (g) {
                    "again" -> roundStats.copy(again = roundStats.again + 1)
                    "hard" -> roundStats.copy(hard = roundStats.hard + 1)
                    "good" -> roundStats.copy(good = roundStats.good + 1)
                    "easy" -> roundStats.copy(easy = roundStats.easy + 1)
                    else -> roundStats
                }
                // 静默同步最新统计与全量卡片（不阻塞切下一张）
                runCatching { summary = api.flashcardSummary(session.token) }
                runCatching { allCards = api.flashcardsAll(session.token) }
                flipped = false
                if (idx + 1 < due.size) {
                    idx += 1
                } else {
                    roundDone = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast = (e.message ?: "提交评分失败") to true
            } finally {
                busy = false
            }
        }
    }

    fun deleteCard(card: ApiClient.CardItem) {
        scope.launch {
            try {
                api.deleteFlashcard(session.token, card.id)
                SwrCache.invalidate(session, "cards-v2")
                allCards = allCards.filterNot { it.id == card.id }
                due = due.filterNot { it.id == card.id }
                if (idx >= due.size) idx = (due.size - 1).coerceAtLeast(0)
                flipped = false
                pendingDeleteId = null
                runCatching { summary = api.flashcardSummary(session.token) }
                toast = "已删除卡片" to false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast = (e.message ?: "删除失败") to true
            }
        }
    }

    val filteredLibrary = remember(allCards, keyword, filter, sort) {
        val kw = keyword.trim().lowercase()
        val now = LocalDateTime.now()
        val list = allCards.filter { c ->
            val kwOk = kw.isEmpty() ||
                c.front.lowercase().contains(kw) ||
                c.back.lowercase().contains(kw) ||
                c.source.lowercase().contains(kw)
            val fOk = when (filter) {
                CardFilter.ALL -> true
                CardFilter.DUE -> isCardDue(c.dueAt, now)
                CardFilter.LEARNED -> c.reps > 0
                CardFilter.NEW -> c.reps == 0
            }
            kwOk && fOk
        }
        when (sort) {
            CardSort.DUE -> list.sortedBy { it.dueAt }
            CardSort.REPS -> list.sortedByDescending { it.reps }
            CardSort.RECENT -> list.sortedByDescending { it.createdAt.ifBlank { it.dueAt } }
        }
    }

    val dueCount = summary?.due ?: due.size
    val totalCount = summary?.total ?: allCards.size
    val learnedCount = summary?.learned ?: allCards.count { it.reps > 0 }
    val newCount = summary?.newCount ?: (totalCount - learnedCount).coerceAtLeast(0)

    Box(Modifier.fillMaxSize().background(Color(0xFFF8F9FC))) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            // ---- 顶部标题栏 + 视图切换 + 快捷操作 ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("复习卡片", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(KbSidebarSelected)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("SM-2 间隔重复", fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = KbPrimary)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "先回忆再翻面评分，系统按记忆曲线自动排期 · 复习台支持 Space 翻面、1~4 快速评分",
                        fontSize = 11.5.sp,
                        color = KbTextSub,
                    )
                }

                // 视图分段切换
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFEFF1F5))
                        .padding(3.dp),
                ) {
                    CardsSegTab(
                        label = if (dueCount > 0) "开始复习（$dueCount）" else "开始复习",
                        selected = tab == CardsTab.STUDY,
                    ) { tab = CardsTab.STUDY }
                    CardsSegTab(
                        label = "全部卡片（$totalCount）",
                        selected = tab == CardsTab.LIBRARY,
                    ) { tab = CardsTab.LIBRARY }
                }

                Spacer(Modifier.width(10.dp))
                KbPrimaryAction("＋ 新建卡片") {
                    editingCard = null
                    editorOpen = true
                }
                Spacer(Modifier.width(6.dp))
                KbGhostAction("↻ 刷新") { tick++ }
            }

            Spacer(Modifier.height(14.dp))

            // ---- 四格统计概览卡 ----
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CardKpiTile(
                    title = "今日待复习",
                    value = dueCount.toString(),
                    sub = if (dueCount > 0) "到期卡片待巩固" else "今日已全部清空",
                    accent = if (dueCount > 0) CardAccentIndigo else CardAccentEmerald,
                    kind = CardGlyph.DUE,
                    modifier = Modifier.weight(1f),
                    onClick = { tab = CardsTab.STUDY },
                )
                CardKpiTile(
                    title = "已学习卡片",
                    value = learnedCount.toString(),
                    sub = if (totalCount > 0) "占比 ${(learnedCount * 100 / totalCount)}%" else "暂无卡片",
                    accent = CardAccentEmerald,
                    kind = CardGlyph.LEARNED,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = CardFilter.LEARNED; tab = CardsTab.LIBRARY },
                )
                CardKpiTile(
                    title = "全新未学",
                    value = newCount.toString(),
                    sub = "首次记忆排入 1 天",
                    accent = CardAccentAmber,
                    kind = CardGlyph.SPARK,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = CardFilter.NEW; tab = CardsTab.LIBRARY },
                )
                CardKpiTile(
                    title = "卡片库总量",
                    value = totalCount.toString(),
                    sub = "仅本人私有可见",
                    accent = Color(0xFF6366F1),
                    kind = CardGlyph.STACK,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = CardFilter.ALL; tab = CardsTab.LIBRARY },
                )
            }

            Spacer(Modifier.height(14.dp))

            // ---- 主内容区 ----
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> KbSkeletonList(rows = 6)
                    err != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            KbEmptyState(glyph = "!", title = "复习卡片加载失败", desc = err ?: "")
                            Spacer(Modifier.height(10.dp))
                            KbPrimaryAction("重新加载") { tick++ }
                        }
                    }
                    tab == CardsTab.STUDY -> StudyDeckArea(
                        due = due,
                        allCards = allCards,
                        idx = idx,
                        flipped = flipped,
                        busy = busy,
                        roundDone = roundDone,
                        roundStats = roundStats,
                        focusRequester = studyFocus,
                        onFlip = { flipped = !flipped },
                        onGrade = ::grade,
                        onEditCurrent = { card ->
                            editingCard = card
                            editorOpen = true
                        },
                        onDeleteCurrent = ::deleteCard,
                        onNewCard = {
                            editingCard = null
                            editorOpen = true
                        },
                        onGoLibrary = { tab = CardsTab.LIBRARY },
                        onRefresh = { tick++ },
                    )
                    else -> LibraryArea(
                        cards = filteredLibrary,
                        totalCount = allCards.size,
                        keyword = keyword,
                        onKeyword = { keyword = it },
                        filter = filter,
                        onFilter = { filter = it },
                        sort = sort,
                        onSort = { sort = it },
                        flippedIds = flippedPreviewIds,
                        onToggleFlip = { id ->
                            flippedPreviewIds = if (id in flippedPreviewIds) flippedPreviewIds - id else flippedPreviewIds + id
                        },
                        pendingDeleteId = pendingDeleteId,
                        onRequestDelete = { pendingDeleteId = it },
                        onConfirmDelete = ::deleteCard,
                        onEdit = { c ->
                            editingCard = c
                            editorOpen = true
                        },
                        onNewCard = {
                            editingCard = null
                            editorOpen = true
                        },
                    )
                }
            }
        }

        // 底部轻提示胶囊
        toast?.let { (msg, isErr) ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isErr) Color(0xFF991B1B) else Color(0xFF1F2937))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(msg, fontSize = 12.sp, color = Color.White)
            }
        }
    }

    // 新建 / 编辑卡片弹窗（原生 DialogWindow，支持自由拖动与连续添加）
    if (editorOpen) {
        CardEditorDialog(
            api = api,
            token = session.token,
            initial = editingCard,
            onDismiss = { editorOpen = false },
            onSaved = { saved, keepOpen ->
                SwrCache.invalidate(session, "cards-v2")
                if (editingCard == null) {
                    allCards = listOf(saved) + allCards
                    due = due + saved
                    roundDone = false
                } else {
                    allCards = allCards.map { if (it.id == saved.id) saved else it }
                    due = due.map { if (it.id == saved.id) saved else it }
                }
                scope.launch {
                    runCatching { summary = api.flashcardSummary(session.token) }
                }
                toast = (if (editingCard == null) "已创建新卡片" else "卡片已更新") to false
                if (!keepOpen) editorOpen = false
            },
        )
    }
}

// =========================================================================
//  模式一：沉浸式 3D 翻面复习台
// =========================================================================

@Composable
private fun StudyDeckArea(
    due: List<ApiClient.CardItem>,
    allCards: List<ApiClient.CardItem>,
    idx: Int,
    flipped: Boolean,
    busy: Boolean,
    roundDone: Boolean,
    roundStats: RoundStats,
    focusRequester: FocusRequester,
    onFlip: () -> Unit,
    onGrade: (String) -> Unit,
    onEditCurrent: (ApiClient.CardItem) -> Unit,
    onDeleteCurrent: (ApiClient.CardItem) -> Unit,
    onNewCard: () -> Unit,
    onGoLibrary: () -> Unit,
    onRefresh: () -> Unit,
) {
    var confirmDelete by remember(idx, due.size) { mutableStateOf(false) }

    when {
        roundDone -> RoundCompleteCard(
            stats = roundStats,
            onGoLibrary = onGoLibrary,
            onNewCard = onNewCard,
            onRefresh = onRefresh,
        )
        due.isEmpty() -> {
            val nextUpcoming = remember(allCards) {
                allCards.mapNotNull { c -> parseCardTime(c.dueAt)?.let { c to it } }
                    .minByOrNull { it.second }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier
                        .widthIn(max = 480.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(18.dp))
                        .padding(horizontal = 36.dp, vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(if (allCards.isEmpty()) KbSidebarSelected else Color(0xFFECFDF5)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CardVectorIcon(
                            if (allCards.isEmpty()) CardGlyph.STACK else CardGlyph.CHECK,
                            if (allCards.isEmpty()) KbPrimary else CardAccentEmerald,
                            Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        if (allCards.isEmpty()) "还没有任何复习卡片" else "今日到期卡片已全部复习完毕",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = KbTextMain,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            allCards.isEmpty() -> "把容易遗忘的概念、命令或考点做成问答卡片，按 SM-2 曲线定期提醒复习。"
                            nextUpcoming != null -> "库中共有 ${allCards.size} 张卡片，下一张预计 ${fmtDueLabel(nextUpcoming.first.dueAt)}到期。"
                            else -> "库中共有 ${allCards.size} 张卡片，系统会在到期时自动排入待复习队列。"
                        },
                        fontSize = 12.5.sp,
                        lineHeight = 20.sp,
                        color = KbTextSub,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KbPrimaryAction(if (allCards.isEmpty()) "＋ 创建第一张卡片" else "＋ 新建卡片", onClick = onNewCard)
                        if (allCards.isNotEmpty()) {
                            KbGhostAction("浏览全部卡片", onClick = onGoLibrary)
                        }
                    }
                }
            }
        }
        else -> {
            val safeIdx = idx.coerceIn(0, due.lastIndex)
            val card = due[safeIdx]
            val progress by animateFloatAsState(
                targetValue = (safeIdx.toFloat() / due.size.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
                animationSpec = tween(260),
                label = "cards-progress",
            )
            val flipDeg by animateFloatAsState(
                targetValue = if (flipped) 180f else 0f,
                animationSpec = tween(340),
                label = "card-flip-y",
            )
            val density = LocalDensity.current.density

            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(focusRequester)
                    .focusable()
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown || busy) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.Spacebar, Key.Enter, Key.NumPadEnter -> {
                                onFlip()
                                true
                            }
                            Key.One, Key.NumPad1 -> if (flipped) { onGrade("again"); true } else false
                            Key.Two, Key.NumPad2 -> if (flipped) { onGrade("hard"); true } else false
                            Key.Three, Key.NumPad3 -> if (flipped) { onGrade("good"); true } else false
                            Key.Four, Key.NumPad4 -> if (flipped) { onGrade("easy"); true } else false
                            else -> false
                        }
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier
                        .widthIn(max = 780.dp)
                        .fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 进度条 + 当前卡元信息 + 快捷编辑/删除
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "第 ${safeIdx + 1} / ${due.size} 张",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = KbTextMain,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                        if (roundStats.total > 0) {
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "本轮已评 ${roundStats.total} 张 · 记得率 ${roundStats.ratePct}%",
                                fontSize = 11.5.sp,
                                color = KbTextSub,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        KbGhostAction("编辑此卡") { onEditCurrent(card) }
                        Spacer(Modifier.width(4.dp))
                        TextButton(
                            onClick = {
                                if (confirmDelete) {
                                    confirmDelete = false
                                    onDeleteCurrent(card)
                                } else {
                                    confirmDelete = true
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                if (confirmDelete) "确认删除?" else "删除",
                                fontSize = 11.5.sp,
                                color = if (confirmDelete) CardAccentRose else KbTextSub,
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    // 平滑进度轨道
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFFE5E7EB)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.coerceAtLeast(0.02f))
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    Brush.horizontalGradient(listOf(KbPrimary, KbPrimaryLight))
                                ),
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // 3D 翻面卡片主体
                    val showBack = flipDeg > 90f
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .graphicsLayer {
                                rotationY = flipDeg
                                cameraDistance = 14f * density
                            }
                            .shadow(
                                elevation = 8.dp,
                                shape = RoundedCornerShape(18.dp),
                                ambientColor = Color(0x160F172A),
                                spotColor = Color(0x1E0F172A),
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White)
                            .border(
                                1.dp,
                                if (showBack) CardAccentEmerald.copy(alpha = 0.35f) else KbPrimary.copy(alpha = 0.25f),
                                RoundedCornerShape(18.dp),
                            )
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onFlip,
                            ),
                    ) {
                        // 背面镜像旋转 180° 保证文字正向可读
                        Column(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    rotationY = if (showBack) 180f else 0f
                                }
                                .padding(horizontal = 28.dp, vertical = 22.dp),
                        ) {
                            // 卡片顶栏标签
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (showBack) Color(0xFFECFDF5) else KbSidebarSelected)
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        if (showBack) "答案 · 背面" else "问题 · 正面",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (showBack) CardAccentEmerald else KbPrimary,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (card.reps == 0) "全新卡片"
                                    else "已复习 ${card.reps} 次 · 当前间隔 ${card.intervalDays} 天" +
                                        if (card.lapses > 0) " · 遗忘 ${card.lapses} 次" else "",
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                                Spacer(Modifier.weight(1f))
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFFF3F4F6))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        if (showBack) "按 Space 翻回问题" else "按 Space 翻看答案",
                                        fontSize = 10.5.sp,
                                        color = KbTextSub,
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))
                            HorizontalDivider(color = Color(0xFFF1F5F9))

                            // 背面顶部回显问题摘要，看长答案时不忘原题
                            if (showBack) {
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFFF8FAFC))
                                        .border(0.6.dp, Color(0xFFE2E8F0), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("问：", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = KbPrimary)
                                    Text(
                                        card.front.replace('\n', ' '),
                                        fontSize = 12.5.sp,
                                        color = KbTextSub,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            // 正文滚动区（支持划词复制）
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                SelectionContainer {
                                    val body = (if (showBack) card.back else card.front).ifBlank { "（空）" }
                                    val shortText = body.length <= 60 && !body.contains('\n')
                                    Text(
                                        text = body,
                                        fontSize = if (showBack) 16.5.sp else 21.sp,
                                        lineHeight = if (showBack) 28.sp else 33.sp,
                                        fontWeight = if (showBack) FontWeight.Normal else FontWeight.SemiBold,
                                        color = KbTextMain,
                                        textAlign = if (shortText) TextAlign.Center else TextAlign.Start,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            // 来源摘录条（选填）
                            if (card.source.isNotBlank()) {
                                DisableSelection {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFFF9FAFB))
                                            .border(0.6.dp, Color(0xFFE5E7EB), RoundedCornerShape(8.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("来源：", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
                                        Text(
                                            card.source.replace('\n', ' '),
                                            fontSize = 11.sp,
                                            color = KbTextSub,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            // 底部引导文字
                            Text(
                                if (showBack) "回忆得顺畅吗？请在下方评分（快捷键 1 ~ 4）" else "先在脑中默念答案，点击卡片任意处翻面核对",
                                fontSize = 11.5.sp,
                                color = KbTextSub.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // 底部交互操作区：未翻面 → 大主按钮；已翻面 → Anki 四档评分卡（含实时 SM-2 下次间隔）
                    AnimatedContent(
                        targetState = flipped,
                        transitionSpec = { fadeIn(tween(180)).togetherWith(fadeOut(tween(120))) },
                        label = "cards-grade-bar",
                    ) { isFlipped ->
                        if (!isFlipped) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Button(
                                    onClick = onFlip,
                                    enabled = !busy,
                                    modifier = Modifier
                                        .widthIn(min = 240.dp)
                                        .height(46.dp)
                                        .pointerHoverIcon(PointerIcon.Hand),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = KbPrimary,
                                        contentColor = Color.White,
                                    ),
                                ) {
                                    Text("显示答案", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.width(10.dp))
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(Color.White.copy(alpha = 0.2f))
                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                    ) {
                                        Text("Space", fontSize = 10.5.sp, color = Color.White)
                                    }
                                }
                            }
                        } else {
                            val preview = remember(card.id, card.intervalDays, card.easeFactor) {
                                previewSm2Intervals(card.intervalDays, card.easeFactor)
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                GradeChoiceCard(
                                    shortcut = "1",
                                    label = "重来",
                                    hint = preview.again,
                                    fg = CardAccentRose,
                                    bg = Color(0xFFFEF2F2),
                                    hoverBg = Color(0xFFFEE2E2),
                                    borderColor = Color(0xFFFECACA),
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                ) { onGrade("again") }
                                GradeChoiceCard(
                                    shortcut = "2",
                                    label = "模糊",
                                    hint = preview.hard,
                                    fg = CardAccentAmber,
                                    bg = Color(0xFFFFFBEB),
                                    hoverBg = Color(0xFFFEF3C7),
                                    borderColor = Color(0xFFFDE68A),
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                ) { onGrade("hard") }
                                GradeChoiceCard(
                                    shortcut = "3",
                                    label = "记得",
                                    hint = preview.good,
                                    fg = CardAccentIndigo,
                                    bg = Color(0xFFEEF2FF),
                                    hoverBg = Color(0xFFE0E7FF),
                                    borderColor = KbPrimary.copy(alpha = 0.5f),
                                    emphasized = true,
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                ) { onGrade("good") }
                                GradeChoiceCard(
                                    shortcut = "4",
                                    label = "太简单",
                                    hint = preview.easy,
                                    fg = CardAccentEmerald,
                                    bg = Color(0xFFECFDF5),
                                    hoverBg = Color(0xFFD1FAE5),
                                    borderColor = Color(0xFFA7F3D0),
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                ) { onGrade("easy") }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun GradeChoiceCard(
    shortcut: String,
    label: String,
    hint: String,
    fg: Color,
    bg: Color,
    hoverBg: Color,
    borderColor: Color,
    emphasized: Boolean = false,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (!enabled) Color(0xFFF3F4F6) else if (hovered) hoverBg else bg)
            .border(
                if (emphasized || hovered) 1.4.dp else 1.dp,
                if (!enabled) KbBorder else if (hovered) fg else borderColor,
                RoundedCornerShape(12.dp),
            )
            .hoverable(interaction)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(fg.copy(alpha = if (enabled) 0.14f else 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    shortcut,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) fg else KbTextSub,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            Text(
                label,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) fg else KbTextSub,
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            hint,
            fontSize = 11.sp,
            color = if (enabled) fg.copy(alpha = 0.85f) else KbTextSub,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun RoundCompleteCard(
    stats: RoundStats,
    onGoLibrary: () -> Unit,
    onNewCard: () -> Unit,
    onRefresh: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(20.dp))
                .padding(horizontal = 36.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFECFDF5)),
                contentAlignment = Alignment.Center,
            ) {
                CardVectorIcon(CardGlyph.CHECK, CardAccentEmerald, Modifier.size(30.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("本轮复习完成！", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
            Spacer(Modifier.height(4.dp))
            Text(
                "共复习 ${stats.total} 张卡片 · 综合记忆率 ${stats.ratePct}%",
                fontSize = 13.sp,
                color = KbTextSub,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RoundStatPill("记得 / 简单", stats.remembered, CardAccentEmerald, Color(0xFFECFDF5), Modifier.weight(1f))
                RoundStatPill("模糊", stats.hard, CardAccentAmber, Color(0xFFFFFBEB), Modifier.weight(1f))
                RoundStatPill("重来", stats.again, CardAccentRose, Color(0xFFFEF2F2), Modifier.weight(1f))
            }
            if (stats.again > 0) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "「重来」的 ${stats.again} 张卡片已排期在 10 分钟后再次提醒。",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
            }
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KbPrimaryAction("刷新检查新到期", onClick = onRefresh)
                KbGhostAction("管理全部卡片", onClick = onGoLibrary)
                KbGhostAction("＋ 新建卡片", onClick = onNewCard)
            }
        }
    }
}

@Composable
private fun RoundStatPill(label: String, count: Int, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            count.toString(),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = fg.copy(alpha = 0.85f))
    }
}

// =========================================================================
//  模式二：全部卡片管理库（检索 / 筛选 / 排序 / 翻面预览 / 增删改）
// =========================================================================

@Composable
private fun LibraryArea(
    cards: List<ApiClient.CardItem>,
    totalCount: Int,
    keyword: String,
    onKeyword: (String) -> Unit,
    filter: CardFilter,
    onFilter: (CardFilter) -> Unit,
    sort: CardSort,
    onSort: (CardSort) -> Unit,
    flippedIds: Set<Long>,
    onToggleFlip: (Long) -> Unit,
    pendingDeleteId: Long?,
    onRequestDelete: (Long?) -> Unit,
    onConfirmDelete: (ApiClient.CardItem) -> Unit,
    onEdit: (ApiClient.CardItem) -> Unit,
    onNewCard: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        // 检索 + 筛选 + 排序工具条
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = onKeyword,
                placeholder = { Text("搜索正面问题、背面答案或来源…", fontSize = 12.sp, color = KbTextSub) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.widthIn(min = 200.dp, max = 300.dp).height(46.dp),
                textStyle = TextStyle(fontSize = 12.5.sp, color = KbTextMain),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KbPrimary,
                    unfocusedBorderColor = KbBorder,
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color(0xFFF9FAFB),
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (f in CardFilter.entries) {
                    CardsFilterChip(f.label, filter == f) { onFilter(f) }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("排序：", fontSize = 11.sp, color = KbTextSub)
                for (s in CardSort.entries) {
                    CardsFilterChip(s.label, sort == s) { onSort(s) }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (cards.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    KbEmptyState(
                        glyph = if (totalCount == 0) "+" else "?",
                        title = if (totalCount == 0) "卡片库还是空的" else "没有符合条件的卡片",
                        desc = if (totalCount == 0) "点击下方按钮新建第一张复习卡片" else "尝试清空关键词或切换筛选状态",
                    )
                    Spacer(Modifier.height(10.dp))
                    if (totalCount == 0) {
                        KbPrimaryAction("＋ 新建卡片", onClick = onNewCard)
                    } else {
                        KbGhostAction("重置筛选") { onKeyword(""); onFilter(CardFilter.ALL) }
                    }
                }
            }
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val cols = if (maxWidth >= 760.dp) 2 else 1
                val rows = remember(cards, cols) { cards.chunked(cols) }
                val now = remember(cards) { LocalDateTime.now() }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(rows, key = { row -> row.joinToString("-") { it.id.toString() } }) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (c in row) {
                                LibraryCardTile(
                                    card = c,
                                    isDue = isCardDue(c.dueAt, now),
                                    showBack = c.id in flippedIds,
                                    confirmingDelete = pendingDeleteId == c.id,
                                    modifier = Modifier.weight(1f),
                                    onToggleFlip = { onToggleFlip(c.id) },
                                    onEdit = { onEdit(c) },
                                    onDelete = {
                                        if (pendingDeleteId == c.id) onConfirmDelete(c)
                                        else onRequestDelete(c.id)
                                    },
                                )
                            }
                            if (row.size < cols) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryCardTile(
    card: ApiClient.CardItem,
    isDue: Boolean,
    showBack: Boolean,
    confirmingDelete: Boolean,
    modifier: Modifier = Modifier,
    onToggleFlip: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(
                1.dp,
                if (hovered) KbPrimary.copy(alpha = 0.45f) else KbBorder,
                RoundedCornerShape(14.dp),
            )
            .hoverable(interaction)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        // 顶部状态条
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isDue) Color(0xFFEEF2FF) else Color(0xFFF3F4F6))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    fmtDueLabel(card.dueAt),
                    fontSize = 10.5.sp,
                    fontWeight = if (isDue) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isDue) KbPrimary else KbTextSub,
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                if (card.reps == 0) "新卡" else "已评 ${card.reps} 次 · 间隔 ${card.intervalDays} 天",
                fontSize = 10.5.sp,
                color = KbTextSub,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (showBack) "看正面" else "看答案",
                fontSize = 11.sp,
                color = KbPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onToggleFlip)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Text(
                "编辑",
                fontSize = 11.sp,
                color = KbTextSub,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onEdit)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Text(
                if (confirmingDelete) "确认删除?" else "删除",
                fontSize = 11.sp,
                color = if (confirmingDelete) CardAccentRose else KbTextSub,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        Spacer(Modifier.height(10.dp))

        // 问题 & 答案展示
        Text(
            card.front.ifBlank { "（无问题）" },
            fontSize = 14.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.SemiBold,
            color = KbTextMain,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(if (showBack) Color(0xFFF0FDF4) else Color(0xFFF9FAFB))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onToggleFlip)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            if (showBack) {
                SelectionContainer {
                    Text(
                        card.back.ifBlank { "（无答案）" },
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        color = Color(0xFF1F2937),
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    "点击展开背面答案（${card.back.length} 字）",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
            }
        }

        if (card.source.isNotBlank()) {
            Spacer(Modifier.height(7.dp))
            Text(
                "来源：${card.source.replace('\n', ' ')}",
                fontSize = 10.5.sp,
                color = KbTextSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// =========================================================================
//  新建 / 编辑卡片弹窗（原生 DialogWindow，支持 Ctrl+Enter 提交与连续添加）
// =========================================================================

@Composable
private fun CardEditorDialog(
    api: ApiClient,
    token: String,
    initial: ApiClient.CardItem?,
    onDismiss: () -> Unit,
    onSaved: (ApiClient.CardItem, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var front by remember(initial?.id) { mutableStateOf(initial?.front.orEmpty()) }
    var back by remember(initial?.id) { mutableStateOf(initial?.back.orEmpty()) }
    var source by remember(initial?.id) { mutableStateOf(initial?.source.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    fun submit(keepOpen: Boolean) {
        val f = front.trim()
        val b = back.trim()
        if (f.isEmpty()) { err = "请填写正面问题"; return }
        if (b.isEmpty()) { err = "请填写背面答案"; return }
        if (saving) return
        saving = true
        err = null
        scope.launch {
            try {
                val saved = if (initial == null) {
                    api.createFlashcard(token, f, b, source.trim())
                } else {
                    api.updateFlashcard(token, initial.id, f, b, source.trim())
                }
                if (keepOpen && initial == null) {
                    front = ""
                    back = ""
                    source = ""
                }
                onSaved(saved, keepOpen && initial == null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e.message ?: "保存失败"
            } finally {
                saving = false
            }
        }
    }

    KbDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        width = 560.dp,
        title = {
            Text(
                if (initial == null) "新建复习卡片" else "编辑复习卡片",
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = KbTextMain,
            )
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown &&
                            (e.isCtrlPressed || e.isMetaPressed) &&
                            (e.key == Key.Enter || e.key == Key.NumPadEnter)
                        ) {
                            submit(keepOpen = false)
                            true
                        } else false
                    },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("正面问题 *", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${front.length} / 500",
                            fontSize = 10.5.sp,
                            color = KbTextSub,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    OutlinedTextField(
                        value = front,
                        onValueChange = { if (it.length <= 500) { front = it; err = null } },
                        placeholder = { Text("输入需要回忆的问题、术语或命令…", fontSize = 12.5.sp, color = KbTextSub) },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KbPrimary,
                            unfocusedBorderColor = KbBorder,
                        ),
                    )
                }

                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("背面答案 *", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${back.length} / 5000",
                            fontSize = 10.5.sp,
                            color = KbTextSub,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    OutlinedTextField(
                        value = back,
                        onValueChange = { if (it.length <= 5000) { back = it; err = null } },
                        placeholder = { Text("输入完整解释、步骤或记忆要点…", fontSize = 12.5.sp, color = KbTextSub) },
                        minLines = 4,
                        maxLines = 8,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KbPrimary,
                            unfocusedBorderColor = KbBorder,
                        ),
                    )
                }

                Column {
                    Text("来源 / 备注（选填）", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                    Spacer(Modifier.height(5.dp))
                    OutlinedTextField(
                        value = source,
                        onValueChange = { if (it.length <= 500) source = it },
                        placeholder = { Text("例如：某篇知识库文章标题或摘录出处", fontSize = 12.5.sp, color = KbTextSub) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KbPrimary,
                            unfocusedBorderColor = KbBorder,
                        ),
                    )
                }

                if (err != null) {
                    Text(err ?: "", fontSize = 11.5.sp, color = CardAccentRose)
                } else {
                    Text("提示：按 Ctrl+Enter 快速保存", fontSize = 11.sp, color = KbTextSub)
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(enabled = !saving, onClick = onDismiss) {
                    Text("取消", fontSize = 12.5.sp, color = KbTextSub)
                }
                if (initial == null) {
                    KbGhostAction(if (saving) "保存中…" else "保存并继续添加", enabled = !saving) {
                        submit(keepOpen = true)
                    }
                }
            }
        },
        confirmButton = {
            KbPrimaryAction(if (saving) "保存中…" else "保存", enabled = !saving) {
                submit(keepOpen = false)
            }
        },
    )
}

// =========================================================================
//  小组件与 SM-2 间隔预估（与后端 FlashcardService 算法严格对齐）
// =========================================================================

@Composable
private fun CardsSegTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    selected -> Color.White
                    hovered -> Color.White.copy(alpha = 0.65f)
                    else -> Color.Transparent
                }
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) KbPrimary else KbTextSub,
        )
    }
}

@Composable
private fun CardsFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(
                when {
                    selected -> KbSidebarSelected
                    hovered -> Color(0xFFF3F4F6)
                    else -> Color.Transparent
                }
            )
            .border(
                0.8.dp,
                if (selected) KbPrimary.copy(alpha = 0.45f) else Color.Transparent,
                RoundedCornerShape(7.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) KbPrimary else KbTextSub,
        )
    }
}

@Composable
private fun CardKpiTile(
    title: String,
    value: String,
    sub: String,
    accent: Color,
    kind: CardGlyph,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier
            .clip(RoundedCornerShape(13.dp))
            .background(Color.White)
            .border(1.dp, if (hovered) accent.copy(alpha = 0.45f) else KbBorder, RoundedCornerShape(13.dp))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.11f)),
            contentAlignment = Alignment.Center,
        ) {
            CardVectorIcon(kind, accent, Modifier.size(18.dp))
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 11.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    value,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = KbTextMain,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Text(
                    sub,
                    fontSize = 10.5.sp,
                    color = KbTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

private enum class CardGlyph { DUE, LEARNED, SPARK, STACK, CHECK }

@Composable
private fun CardVectorIcon(kind: CardGlyph, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            CardGlyph.DUE -> {
                drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
                drawLine(tint, Offset(w * 0.5f, h * 0.28f), Offset(w * 0.5f, h * 0.52f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.5f, h * 0.52f), Offset(w * 0.67f, h * 0.61f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            CardGlyph.LEARNED -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.36f)
                    lineTo(w * 0.50f, h * 0.18f)
                    lineTo(w * 0.86f, h * 0.36f)
                    lineTo(w * 0.50f, h * 0.54f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                val cap = Path().apply {
                    moveTo(w * 0.27f, h * 0.44f)
                    lineTo(w * 0.27f, h * 0.70f)
                    quadraticTo(w * 0.50f, h * 0.84f, w * 0.73f, h * 0.70f)
                    lineTo(w * 0.73f, h * 0.44f)
                }
                drawPath(cap, tint, style = stroke)
            }
            CardGlyph.SPARK -> {
                val star = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    quadraticTo(w * 0.55f, h * 0.45f, w * 0.88f, h * 0.50f)
                    quadraticTo(w * 0.55f, h * 0.55f, w * 0.50f, h * 0.88f)
                    quadraticTo(w * 0.45f, h * 0.55f, w * 0.12f, h * 0.50f)
                    quadraticTo(w * 0.45f, h * 0.45f, w * 0.50f, h * 0.12f)
                    close()
                }
                drawPath(star, tint, style = stroke)
            }
            CardGlyph.STACK -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.54f, h * 0.46f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                val backCard = Path().apply {
                    moveTo(w * 0.30f, h * 0.74f)
                    lineTo(w * 0.76f, h * 0.74f)
                    cubicTo(w * 0.82f, h * 0.74f, w * 0.84f, h * 0.70f, w * 0.84f, h * 0.64f)
                    lineTo(w * 0.84f, h * 0.34f)
                }
                drawPath(backCard, tint, style = stroke)
            }
            CardGlyph.CHECK -> {
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.72f)
                    lineTo(w * 0.78f, h * 0.30f)
                }
                drawPath(p, tint, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

private data class Sm2Preview(val again: String, val hard: String, val good: String, val easy: String)

/** 与后端 FlashcardService.review 完全同公式，提前告知四档评分对应的下次复习间隔 */
private fun previewSm2Intervals(intervalDays: Int, easeFactor: Double): Sm2Preview {
    val ease = easeFactor.coerceIn(1.3, 3.0)
    val hardDays = maxOf(1, (maxOf(intervalDays, 1) * 1.2).roundToInt()).coerceAtMost(365)
    val goodDays = when {
        intervalDays <= 0 -> 1
        intervalDays == 1 -> 3
        else -> (intervalDays * ease).roundToInt()
    }.coerceAtMost(365)
    val easyDays = when {
        intervalDays <= 0 -> 2
        else -> (intervalDays * ease * 1.3).roundToInt()
    }.coerceAtMost(365)
    return Sm2Preview(
        again = "10 分钟后",
        hard = fmtDays(hardDays),
        good = fmtDays(goodDays),
        easy = fmtDays(easyDays),
    )
}

private fun fmtDays(days: Int): String = when {
    days <= 0 -> "1 天后"
    days < 30 -> "$days 天后"
    days < 365 -> "${String.format(java.util.Locale.ROOT, "%.1f", days / 30.0)} 个月后"
    else -> "1 年后"
}

private fun parseCardTime(raw: String): LocalDateTime? {
    if (raw.isBlank()) return null
    val normalized = raw.trim().replace(' ', 'T').take(19)
    return runCatching { LocalDateTime.parse(normalized) }.getOrNull()
}

private fun isCardDue(dueAt: String, now: LocalDateTime = LocalDateTime.now()): Boolean {
    val t = parseCardTime(dueAt) ?: return true
    return !t.isAfter(now)
}

private fun fmtDueLabel(dueAt: String): String {
    val t = parseCardTime(dueAt) ?: return "现在可复习"
    val now = LocalDateTime.now()
    if (!t.isAfter(now)) return "现在可复习"
    val mins = Duration.between(now, t).toMinutes()
    if (mins < 60) return "${mins.coerceAtLeast(1)} 分钟后"
    val hours = (mins + 30) / 60
    if (hours < 24) return "$hours 小时后"
    val days = ((hours + 12) / 24).coerceAtLeast(1)
    return if (days == 1L) "明天复习" else "$days 天后复习"
}
