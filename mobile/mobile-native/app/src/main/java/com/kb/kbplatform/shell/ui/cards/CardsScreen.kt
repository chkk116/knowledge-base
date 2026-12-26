/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.cards

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.AppSwrCache
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbSkeleton
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.common.kbPress
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbWarn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

private data class MobileCardsSnap(
    val due: List<JSONObject>,
    val all: List<JSONObject>,
    val summary: JSONObject?,
)

private data class MobileRoundStats(
    val again: Int = 0,
    val hard: Int = 0,
    val good: Int = 0,
    val easy: Int = 0,
) {
    val total: Int get() = again + hard + good + easy
    val remembered: Int get() = good + easy
    val ratePct: Int get() = if (total == 0) 0 else ((remembered * 100f) / total).roundToInt()
}

/**
 * 原生复习卡片（对齐桌面端 CardsPanel）：
 * - 双视图：「开始复习」3D 翻面学习台 + 「全部卡片」搜索/筛选/翻看/编辑/删除管理库；
 * - 实时 SM-2 下次间隔预估、背面顶部问题回显、长按自由选词复制、本轮记忆率结算卡；
 * - 支持新建/编辑卡片及「保存并继续」快速录卡。
 */
@Composable
fun CardsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val cached = remember { AppSwrCache.get<MobileCardsSnap>("cards-v2") }
    var queue by remember { mutableStateOf(cached?.due ?: emptyList()) }
    var allCards by remember { mutableStateOf(cached?.all ?: emptyList()) }
    var summary by remember { mutableStateOf(cached?.summary) }
    var loading by remember { mutableStateOf(cached == null) }
    var error by remember { mutableStateOf("") }
    var refreshKey by remember { mutableIntStateOf(0) }

    var tab by remember { mutableIntStateOf(0) } // 0=复习 1=全部卡片
    var pos by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    var grading by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var roundStats by remember { mutableStateOf(MobileRoundStats()) }

    // 卡片库状态
    var query by remember { mutableStateOf("") }
    var libFilter by remember { mutableStateOf("all") } // all / due / learned / new
    var expandedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }

    // 新建/编辑弹窗
    var editorOpen by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<JSONObject?>(null) }

    LaunchedEffect(refreshKey) {
        loading = queue.isEmpty() && allCards.isEmpty() && summary == null
        error = ""
        try {
            coroutineScope {
                val dueJob = async { KbApi.dueCards().objects() }
                val allJob = async { KbApi.allCards().objects() }
                val sumJob = async { KbApi.cardsSummary() }
                queue = dueJob.await()
                allCards = allJob.await()
                summary = sumJob.await()
            }
            AppSwrCache.put("cards-v2", MobileCardsSnap(queue, allCards, summary))
            pos = 0
            revealed = false
            done = false
            roundStats = MobileRoundStats()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (queue.isEmpty() && allCards.isEmpty()) error = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun grade(id: Long, g: String) {
        if (grading) return
        grading = true
        scope.launch {
            try {
                KbApi.reviewCard(id, g)
                AppSwrCache.invalidate("cards-v2")
                AppSwrCache.invalidate("due-cards")
                AppSwrCache.invalidate("tab-home")
                roundStats = when (g) {
                    "again" -> roundStats.copy(again = roundStats.again + 1)
                    "hard" -> roundStats.copy(hard = roundStats.hard + 1)
                    "good" -> roundStats.copy(good = roundStats.good + 1)
                    "easy" -> roundStats.copy(easy = roundStats.easy + 1)
                    else -> roundStats
                }
                runCatching { summary = KbApi.cardsSummary() }
                runCatching { allCards = KbApi.allCards().objects() }
                revealed = false
                if (pos + 1 >= queue.size) done = true else pos += 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "提交评分失败", Toast.LENGTH_SHORT).show()
            } finally {
                grading = false
            }
        }
    }

    fun removeCard(id: Long) {
        scope.launch {
            try {
                KbApi.deleteCard(id)
                AppSwrCache.invalidate("cards-v2")
                AppSwrCache.invalidate("tab-home")
                allCards = allCards.filterNot { it.optLong("id", 0) == id }
                val oldIdx = queue.indexOfFirst { it.optLong("id", 0) == id }
                queue = queue.filterNot { it.optLong("id", 0) == id }
                if (oldIdx in 0 until pos) pos -= 1
                if (pos >= queue.size) pos = (queue.size - 1).coerceAtLeast(0)
                revealed = false
                pendingDeleteId = null
                runCatching { summary = KbApi.cardsSummary() }
                Toast.makeText(ctx, "已删除卡片", Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "删除失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val dueCount = summary?.optInt("due", queue.size) ?: queue.size
    val totalCount = summary?.optInt("total", allCards.size) ?: allCards.size
    val learnedCount = summary?.optInt("learned", 0) ?: allCards.count { it.optInt("reps", 0) > 0 }
    val newCount = summary?.optInt("new", (totalCount - learnedCount).coerceAtLeast(0))
        ?: (totalCount - learnedCount).coerceAtLeast(0)

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(
            title = "复习卡片",
            actions = {
                IconButton(onClick = { editingCard = null; editorOpen = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "新建卡片", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { refreshKey++ }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新", modifier = Modifier.size(19.dp))
                }
            },
        )

        // 顶部 4 格统计条
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiniStatCell("待复习", dueCount, MaterialTheme.colorScheme.primary, Modifier.weight(1f)) { tab = 0 }
            MiniStatCell("已学", learnedCount, KbGreen, Modifier.weight(1f)) { libFilter = "learned"; tab = 1 }
            MiniStatCell("新卡", newCount, KbWarn, Modifier.weight(1f)) { libFilter = "new"; tab = 1 }
            MiniStatCell("总数", totalCount, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f)) { libFilter = "all"; tab = 1 }
        }

        // 双视图分段切换
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                .padding(3.dp),
        ) {
            SegItem(
                label = if (dueCount > 0) "开始复习 ($dueCount)" else "开始复习",
                selected = tab == 0,
                modifier = Modifier.weight(1f),
            ) { tab = 0 }
            SegItem(
                label = "全部卡片 ($totalCount)",
                selected = tab == 1,
                modifier = Modifier.weight(1f),
            ) { tab = 1 }
        }

        when {
            loading -> KbSkeleton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .height(260.dp),
                shape = RoundedCornerShape(20.dp),
            )
            error.isNotEmpty() -> CenterHint(error)
            tab == 0 -> StudyTabContent(
                queue = queue,
                allCards = allCards,
                pos = pos,
                revealed = revealed,
                grading = grading,
                done = done,
                roundStats = roundStats,
                onFlip = { revealed = !revealed },
                onGrade = ::grade,
                onEditCard = { c -> editingCard = c; editorOpen = true },
                onNewCard = { editingCard = null; editorOpen = true },
                onGoLibrary = { tab = 1 },
                onRefresh = { refreshKey++ },
            )
            else -> LibraryTabContent(
                allCards = allCards,
                query = query,
                onQuery = { query = it },
                filter = libFilter,
                onFilter = { libFilter = it },
                expandedIds = expandedIds,
                onToggleExpand = { id ->
                    expandedIds = if (id in expandedIds) expandedIds - id else expandedIds + id
                },
                pendingDeleteId = pendingDeleteId,
                onRequestDelete = { pendingDeleteId = it },
                onConfirmDelete = ::removeCard,
                onEditCard = { c -> editingCard = c; editorOpen = true },
                onNewCard = { editingCard = null; editorOpen = true },
            )
        }
    }

    if (editorOpen) {
        MobileCardEditorDialog(
            initial = editingCard,
            onDismiss = { editorOpen = false },
            onSaved = { saved, keepOpen ->
                AppSwrCache.invalidate("cards-v2")
                AppSwrCache.invalidate("tab-home")
                val sid = saved.optLong("id", 0)
                if (editingCard == null) {
                    allCards = listOf(saved) + allCards
                    queue = queue + saved
                    pos = (queue.size - 1).coerceAtLeast(0)
                    revealed = false
                    done = false
                } else {
                    allCards = allCards.map { if (it.optLong("id", 0) == sid) saved else it }
                    queue = queue.map { if (it.optLong("id", 0) == sid) saved else it }
                }
                scope.launch { runCatching { summary = KbApi.cardsSummary() } }
                Toast.makeText(ctx, if (editingCard == null) "卡片已创建" else "已保存修改", Toast.LENGTH_SHORT).show()
                if (!keepOpen) editorOpen = false
            },
        )
    }
}

@Composable
private fun StudyTabContent(
    queue: List<JSONObject>,
    allCards: List<JSONObject>,
    pos: Int,
    revealed: Boolean,
    grading: Boolean,
    done: Boolean,
    roundStats: MobileRoundStats,
    onFlip: () -> Unit,
    onGrade: (Long, String) -> Unit,
    onEditCard: (JSONObject) -> Unit,
    onNewCard: () -> Unit,
    onGoLibrary: () -> Unit,
    onRefresh: () -> Unit,
) {
    when {
        done -> Column(
            Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(KbGreen.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = KbGreen, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("本轮复习完成！", fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "共复习 ${roundStats.total} 张 · 记忆率 ${roundStats.ratePct}%",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundCell("记得/简单", roundStats.remembered, KbGreen, Modifier.weight(1f))
                RoundCell("模糊", roundStats.hard, KbWarn, Modifier.weight(1f))
                RoundCell("重来", roundStats.again, KbRed, Modifier.weight(1f))
            }
            if (roundStats.again > 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "「重来」的卡片将在 10 分钟后再次出现",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onRefresh) { Text("刷新检查") }
                OutlinedButton(onClick = onGoLibrary) { Text("管理卡片") }
            }
        }
        queue.isEmpty() -> Column(
            Modifier
                .fillMaxSize()
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (allCards.isEmpty()) "还没有复习卡片" else "今天没有到期卡片了",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (allCards.isEmpty()) "把容易遗忘的知识点做成卡片，按 SM-2 记忆曲线定期复习"
                else "库中共 ${allCards.size} 张卡片，到期会自动排入复习队列",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onNewCard) { Text("＋ 新建卡片") }
                if (allCards.isNotEmpty()) {
                    OutlinedButton(onClick = onGoLibrary) { Text("查看全部") }
                }
            }
        }
        else -> {
            val safePos = pos.coerceIn(0, queue.lastIndex)
            val card = queue[safePos]
            val cardId = card.optLong("id", 0)
            val front = card.str("front")
            val back = card.str("back")
            val source = card.str("source")
            val reps = card.optInt("reps", 0)
            val intervalDays = card.optInt("intervalDays", 0)
            val easeFactor = card.optDouble("easeFactor", 2.5).let { if (it.isNaN() || it <= 0) 2.5 else it }

            Column(Modifier.fillMaxSize()) {
                // 进度条 + 当前卡编辑入口
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .kbItemEnter(0),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "第 ${safePos + 1} / ${queue.size} 张",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (roundStats.total > 0) {
                            Text(
                                "已评 ${roundStats.total} · 记得 ${roundStats.ratePct}%",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        TextButton(
                            onClick = { onEditCard(card) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        ) { Text("编辑", fontSize = 12.sp) }
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { safePos.toFloat() / queue.size.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }

                // 3D 翻面卡片
                val flip by animateFloatAsState(
                    targetValue = if (revealed) 180f else 0f,
                    animationSpec = tween(360),
                    label = "cardFlip",
                )
                KbCard(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .kbPress { onFlip() },
                ) {
                    Box(Modifier.fillMaxSize().padding(22.dp)) {
                        CardFace(
                            visible = flip <= 90f,
                            rotation = flip,
                            tag = if (reps == 0) "问题 · 新卡" else "问题 · 第 ${reps + 1} 次",
                            tagColor = MaterialTheme.colorScheme.primary,
                        ) {
                            FaceContent(front.ifBlank { "（空）" }, 20.sp, FontWeight.SemiBold)
                            if (source.isNotBlank()) {
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    "来源：$source",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                "点击卡片翻面查看答案",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        CardFace(
                            visible = flip > 90f,
                            rotation = flip + 180f,
                            tag = "答案",
                            tagColor = KbGreen,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    "问：${front.replace('\n', ' ')}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            FaceContent(back.ifBlank { "（空）" }, 16.5.sp, FontWeight.Normal)
                            if (source.isNotBlank()) {
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    "来源：$source",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                "回忆流畅吗？在下方评分",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                AnimatedVisibility(
                    visible = revealed,
                    enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(180)),
                ) {
                    val sm2 = remember(cardId, intervalDays, easeFactor) {
                        previewSm2Mobile(intervalDays, easeFactor)
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GradeButton("重来", sm2.again, KbRed, solid = false, enabled = !grading) { onGrade(cardId, "again") }
                        GradeButton("模糊", sm2.hard, KbWarn, solid = false, enabled = !grading) { onGrade(cardId, "hard") }
                        GradeButton("记得", sm2.good, MaterialTheme.colorScheme.primary, solid = true, enabled = !grading) {
                            onGrade(cardId, "good")
                        }
                        GradeButton("简单", sm2.easy, KbGreen, solid = false, enabled = !grading) { onGrade(cardId, "easy") }
                    }
                }
                if (!revealed) {
                    Button(
                        onClick = onFlip,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(46.dp),
                    ) {
                        Text("显示答案", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun LibraryTabContent(
    allCards: List<JSONObject>,
    query: String,
    onQuery: (String) -> Unit,
    filter: String,
    onFilter: (String) -> Unit,
    expandedIds: Set<Long>,
    onToggleExpand: (Long) -> Unit,
    pendingDeleteId: Long?,
    onRequestDelete: (Long?) -> Unit,
    onConfirmDelete: (Long) -> Unit,
    onEditCard: (JSONObject) -> Unit,
    onNewCard: () -> Unit,
) {
    val nowMs = System.currentTimeMillis()
    val shown = remember(allCards, query, filter) {
        val kw = query.trim().lowercase(Locale.ROOT)
        allCards.filter { c ->
            val kwOk = kw.isEmpty() ||
                c.str("front").lowercase(Locale.ROOT).contains(kw) ||
                c.str("back").lowercase(Locale.ROOT).contains(kw) ||
                c.str("source").lowercase(Locale.ROOT).contains(kw)
            val reps = c.optInt("reps", 0)
            val dueMs = parseIsoMillis(c.str("dueAt"))
            val fOk = when (filter) {
                "due" -> dueMs == null || dueMs <= nowMs
                "learned" -> reps > 0
                "new" -> reps == 0
                else -> true
            }
            kwOk && fOk
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text("搜索问题、答案或来源…", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KbChip("全部", selected = filter == "all", onClick = { onFilter("all") })
            KbChip("待复习", selected = filter == "due", onClick = { onFilter("due") })
            KbChip("已学", selected = filter == "learned", onClick = { onFilter("learned") })
            KbChip("新卡", selected = filter == "new", onClick = { onFilter("new") })
        }
        Spacer(Modifier.height(6.dp))

        if (shown.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (allCards.isEmpty()) "卡片库还是空的" else "没有匹配的卡片",
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (allCards.isEmpty()) {
                    Button(onClick = onNewCard) { Text("＋ 新建第一张卡片") }
                } else {
                    TextButton(onClick = { onQuery(""); onFilter("all") }) { Text("清空筛选") }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown, key = { it.optLong("id", it.hashCode().toLong()) }) { c ->
                    val id = c.optLong("id", 0)
                    val front = c.str("front")
                    val back = c.str("back")
                    val source = c.str("source")
                    val reps = c.optInt("reps", 0)
                    val intervalDays = c.optInt("intervalDays", 0)
                    val dueLabel = fmtDueMillisLabel(c.str("dueAt"))
                    val expanded = id in expandedIds
                    val confirming = pendingDeleteId == id

                    KbCard(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth().clickable { onToggleExpand(id) },
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (dueLabel == "现在可复习") MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Text(
                                        dueLabel,
                                        fontSize = 10.5.sp,
                                        color = if (dueLabel == "现在可复习") MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (reps == 0) "新卡" else "已评 $reps 次 · ${intervalDays}天",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onEditCard(c) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Filled.Edit, contentDescription = "编辑", modifier = Modifier.size(16.dp))
                                }
                                if (confirming) {
                                    TextButton(
                                        onClick = { onConfirmDelete(id) },
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                    ) { Text("确认删", fontSize = 11.5.sp, color = KbRed) }
                                } else {
                                    IconButton(onClick = { onRequestDelete(id) }, modifier = Modifier.size(30.dp)) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "删除",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            SelectionContainer {
                                Text(
                                    front.ifBlank { "（空）" },
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 22.sp,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (expanded) KbGreen.copy(alpha = 0.08f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                if (expanded) {
                                    SelectionContainer {
                                        Text(
                                            back.ifBlank { "（空）" },
                                            fontSize = 13.5.sp,
                                            lineHeight = 21.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                } else {
                                    Text(
                                        "点开查看答案（${back.length} 字）",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (source.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "来源：$source",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileCardEditorDialog(
    initial: JSONObject?,
    onDismiss: () -> Unit,
    onSaved: (JSONObject, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var front by remember(initial) { mutableStateOf(initial?.str("front").orEmpty()) }
    var back by remember(initial) { mutableStateOf(initial?.str("back").orEmpty()) }
    var source by remember(initial) { mutableStateOf(initial?.str("source").orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    fun save(keepOpen: Boolean) {
        val f = front.trim()
        val b = back.trim()
        if (f.isEmpty()) { err = "请填写正面问题"; return }
        if (b.isEmpty()) { err = "请填写背面答案"; return }
        if (saving) return
        saving = true
        err = ""
        scope.launch {
            try {
                val res = if (initial == null) {
                    KbApi.createCard(f, b, source.trim())
                } else {
                    KbApi.updateCard(initial.optLong("id", 0), f, b, source.trim())
                }
                if (keepOpen && initial == null) {
                    front = ""
                    back = ""
                    source = ""
                }
                onSaved(res, keepOpen && initial == null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e.message ?: "保存失败"
            } finally {
                saving = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (initial == null) "新建复习卡片" else "编辑复习卡片", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = front,
                    onValueChange = { if (it.length <= 500) { front = it; err = "" } },
                    label = { Text("正面问题 (${front.length}/500)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = back,
                    onValueChange = { if (it.length <= 5000) { back = it; err = "" } },
                    label = { Text("背面答案 (${back.length}/5000)") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = source,
                    onValueChange = { if (it.length <= 500) source = it },
                    label = { Text("来源 / 备注（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (err.isNotEmpty()) {
                    Text(err, fontSize = 12.sp, color = KbRed)
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(enabled = !saving, onClick = onDismiss) { Text("取消") }
                if (initial == null) {
                    TextButton(enabled = !saving, onClick = { save(keepOpen = true) }) { Text("存并续添") }
                }
            }
        },
        confirmButton = {
            Button(enabled = !saving, onClick = { save(keepOpen = false) }) {
                Text(if (saving) "保存中…" else "保存")
            }
        },
    )
}

@Composable
private fun MiniStatCell(label: String, value: Int, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(0.6.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value.toString(), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color)
        Text(label, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SegItem(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RoundCell(label: String, value: Int, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value.toString(), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = color)
        Text(label, fontSize = 11.sp, color = color)
    }
}

/** 单面：卡片整面统一包装（标签 + 居中内容），超出屏幕的 3D 旋转由 graphicsLayer 完成 */
@Composable
private fun CardFace(
    visible: Boolean,
    rotation: Float,
    tag: String,
    tagColor: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    val face = Modifier
        .fillMaxSize()
        .graphicsLayer {
            rotationY = rotation
            cameraDistance = 16f * density
            alpha = if (rotation % 360f in 90f..270f) 0f else 1f
        }
    if (!visible) return
    Column(
        face
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = tagColor.copy(alpha = 0.12f),
        ) {
            Text(
                tag,
                fontSize = 11.sp,
                color = tagColor,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        content()
    }
}

@Composable
private fun ColumnScope.FaceContent(
    text: String,
    fontSize: TextUnit,
    weight: FontWeight,
) {
    SelectionContainer {
        Text(
            text,
            fontSize = fontSize,
            fontWeight = weight,
            textAlign = if (text.length <= 50 && !text.contains('\n')) TextAlign.Center else TextAlign.Start,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = if (fontSize.value > 18) 30.sp else 26.sp,
        )
    }
}

@Composable
private fun RowScope.GradeButton(
    label: String,
    hint: String,
    color: Color,
    solid: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        colors = if (solid) {
            ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
        } else {
            ButtonDefaults.buttonColors(
                containerColor = color.copy(alpha = 0.14f),
                contentColor = color,
            )
        },
        modifier = Modifier.weight(1f).height(54.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(
                hint,
                fontSize = 10.sp,
                maxLines = 1,
                color = if (solid) Color.White.copy(alpha = 0.88f) else color.copy(alpha = 0.82f),
            )
        }
    }
}

private data class MobileSm2Preview(val again: String, val hard: String, val good: String, val easy: String)

private fun previewSm2Mobile(intervalDays: Int, easeFactor: Double): MobileSm2Preview {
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
    fun fmt(d: Int) = when {
        d <= 0 -> "1天"
        d < 30 -> "${d}天"
        d < 365 -> "${String.format(Locale.ROOT, "%.1f", d / 30.0)}月"
        else -> "1年"
    }
    return MobileSm2Preview("10分", fmt(hardDays), fmt(goodDays), fmt(easyDays))
}

private fun parseIsoMillis(raw: String): Long? {
    if (raw.isBlank()) return null
    val norm = raw.trim().replace('T', ' ').take(19)
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).parse(norm)?.time
    }.getOrNull()
}

private fun fmtDueMillisLabel(raw: String): String {
    val t = parseIsoMillis(raw) ?: return "现在可复习"
    val diff = t - System.currentTimeMillis()
    if (diff <= 0L) return "现在可复习"
    val mins = (diff / 60_000L).coerceAtLeast(1L)
    if (mins < 60L) return "${mins}分钟后"
    val hours = (mins + 30L) / 60L
    if (hours < 24L) return "${hours}小时后"
    val days = ((hours + 12L) / 24L).coerceAtLeast(1L)
    return if (days == 1L) "明天复习" else "${days}天后复习"
}
