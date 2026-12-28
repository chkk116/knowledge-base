/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.study

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbWarn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun isDueReminder(remindAt: String): Boolean {
    if (remindAt.isBlank()) return false
    val norm = remindAt.trim().replace('T', ' ')
    val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd")
    for (p in patterns) {
        val parsed = runCatching {
            SimpleDateFormat(p, Locale.US).apply { isLenient = false }.parse(norm.take(p.length))
        }.getOrNull()
        if (parsed != null) {
            return !parsed.after(Date())
        }
    }
    return false
}

/** 原生学习计划页：创建/编辑/删除计划、到期提醒、勾选/增删清单项、课程/文档直达。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyPlansScreen(
    onBack: () -> Unit,
    openRoute: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var plans by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var expandedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var draftItems by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }

    var creatingPlan by remember { mutableStateOf(false) }
    var editingPlan by remember { mutableStateOf<JSONObject?>(null) }
    var deletingPlan by remember { mutableStateOf<JSONObject?>(null) }

    suspend fun load(userRefresh: Boolean) {
        if (userRefresh) refreshing = true else loading = plans.isEmpty()
        error = ""
        try {
            val list = StudySelfApi.listStudyPlans()
            plans = list
            if (expandedIds.isEmpty() && list.isNotEmpty()) {
                val firstId = list.first().optLong("id", 0L)
                if (firstId > 0L) expandedIds = setOf(firstId)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (plans.isEmpty()) error = e.message ?: "加载失败"
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) { load(userRefresh = false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .navigationBarsPadding(),
    ) {
        TopBar(
            title = "学习计划",
            onBack = onBack,
            actions = {
                TextButton(onClick = { creatingPlan = true }) {
                    Text("+ 新建", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
            },
        )

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { load(userRefresh = true) } },
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when {
                loading -> KbLoading()
                error.isNotEmpty() -> KbError("加载学习计划失败：$error", onRetry = { scope.launch { load(false) } })
                plans.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    KbEmpty("📋", "还没有学习计划\n拆解每日目标并持续打卡")
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { creatingPlan = true }, shape = RoundedCornerShape(12.dp)) {
                        Text("新建学习计划")
                    }
                }
                else -> {
                    val border = BorderStroke(0.8.dp, cs.outline.copy(alpha = 0.7f))
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(plans, key = { it.optLong("id", 0L) }) { plan ->
                            val planId = plan.optLong("id", 0L)
                            val title = plan.str("title").ifBlank { "未命名计划" }
                            val note = plan.str("note")
                            val remindAt = plan.str("remindAt")
                            val itemsArr = plan.optJSONArray("items")
                            val itemsList = remember(itemsArr) {
                                if (itemsArr == null) emptyList()
                                else (0 until itemsArr.length()).mapNotNull { itemsArr.optJSONObject(it) }
                            }
                            val total = itemsList.size
                            val done = itemsList.count { it.optBoolean("done", false) }
                            val due = isDueReminder(remindAt) && (total == 0 || done < total)
                            val expanded = planId in expandedIds
                            val newTitle = draftItems[planId].orEmpty()

                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = cs.surface,
                                border = border,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                expandedIds = if (expanded) expandedIds - planId else expandedIds + planId
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text(
                                                    title,
                                                    fontSize = 15.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = cs.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                if (due) {
                                                    Box(
                                                        Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(KbWarn.copy(alpha = 0.14f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    ) {
                                                        Text("已到期", fontSize = 10.5.sp, color = KbWarn, fontWeight = FontWeight.Medium)
                                                    }
                                                }
                                            }
                                            if (remindAt.isNotBlank()) {
                                                Text(
                                                    "提醒：${remindAt.replace('T', ' ').take(16)}",
                                                    fontSize = 11.5.sp,
                                                    color = if (due) KbWarn else KbTextDim,
                                                )
                                            }
                                        }
                                        IconButton(onClick = { editingPlan = plan }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Filled.Edit, contentDescription = "编辑", tint = KbTextDim, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { deletingPlan = plan }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Filled.DeleteOutline, contentDescription = "删除", tint = KbRed.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                                        }
                                        Icon(
                                            if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                            contentDescription = null,
                                            tint = KbTextDim,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }

                                    if (note.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(note, fontSize = 12.5.sp, color = cs.onSurfaceVariant, lineHeight = 18.sp)
                                    }

                                    if (total > 0) {
                                        Spacer(Modifier.height(10.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Box(
                                                Modifier
                                                    .weight(1f)
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(cs.surfaceVariant),
                                            ) {
                                                Box(
                                                    Modifier
                                                        .fillMaxHeight()
                                                        .fillMaxWidth((done.toFloat() / total).coerceIn(0f, 1f))
                                                        .background(if (done == total) KbGreen else cs.primary),
                                                )
                                            }
                                            Text(
                                                "$done / $total",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (done == total) KbGreen else KbTextDim,
                                            )
                                        }
                                    }

                                    if (expanded) {
                                        Spacer(Modifier.height(12.dp))
                                        HorizontalDivider(color = cs.outline.copy(alpha = 0.55f))
                                        Spacer(Modifier.height(8.dp))

                                        if (itemsList.isEmpty()) {
                                            Text(
                                                "还没有学习条目，在下方输入第一条任务吧",
                                                fontSize = 12.sp,
                                                color = KbTextDim,
                                                modifier = Modifier.padding(vertical = 6.dp),
                                            )
                                        } else {
                                            itemsList.forEach { item ->
                                                val itemId = item.optLong("id", 0L)
                                                val itemDone = item.optBoolean("done", false)
                                                val itemType = item.str("type").uppercase()
                                                val itemTitle = item.str("title").ifBlank { "未命名条目" }
                                                val refId = item.optLong("refId", 0L)
                                                val refShareId = item.optLong("refShareId", 0L)
                                                val canJump = (itemType == "COURSE" && refId > 0L) ||
                                                    (itemType == "DOC" && refId > 0L)

                                                Row(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Checkbox(
                                                        checked = itemDone,
                                                        onCheckedChange = { checked ->
                                                            scope.launch {
                                                                runCatching {
                                                                    StudySelfApi.toggleStudyPlanItem(planId, itemId, checked)
                                                                    plans = StudySelfApi.listStudyPlans()
                                                                }.onFailure {
                                                                    Toast.makeText(ctx, it.message ?: "更新失败", Toast.LENGTH_SHORT).show()
                                                                }
                                                            }
                                                        },
                                                    )
                                                    Column(
                                                        Modifier
                                                            .weight(1f)
                                                            .let { m ->
                                                                if (canJump) {
                                                                    m.clickable {
                                                                        if (itemType == "COURSE") {
                                                                            openRoute("course/$refId?title=${Uri.encode(itemTitle)}")
                                                                        } else if (refShareId > 0L) {
                                                                            openRoute("reader/$refShareId/$refId?title=${Uri.encode(itemTitle)}")
                                                                        } else {
                                                                            openRoute("post/$refId?title=${Uri.encode(itemTitle)}")
                                                                        }
                                                                    }
                                                                } else m
                                                            }
                                                            .padding(vertical = 4.dp),
                                                    ) {
                                                        Text(
                                                            itemTitle,
                                                            fontSize = 13.5.sp,
                                                            color = if (itemDone) KbTextDim else cs.onSurface,
                                                            textDecoration = if (itemDone) TextDecoration.LineThrough else TextDecoration.None,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        if (canJump) {
                                                            Text(
                                                                if (itemType == "COURSE") "点击进入课程学习 →" else "点击打开关联文档 →",
                                                                fontSize = 11.sp,
                                                                color = cs.primary,
                                                            )
                                                        }
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            scope.launch {
                                                                runCatching {
                                                                    StudySelfApi.deleteStudyPlanItem(planId, itemId)
                                                                    plans = StudySelfApi.listStudyPlans()
                                                                }.onFailure {
                                                                    Toast.makeText(ctx, it.message ?: "删除失败", Toast.LENGTH_SHORT).show()
                                                                }
                                                            }
                                                        },
                                                        modifier = Modifier.size(32.dp),
                                                    ) {
                                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "移除", tint = KbTextDim, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            }
                                        }

                                        Spacer(Modifier.height(8.dp))
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedTextField(
                                                value = newTitle,
                                                onValueChange = { draftItems = draftItems + (planId to it) },
                                                placeholder = { Text("添加新任务…", fontSize = 13.sp) },
                                                singleLine = true,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(
                                                onClick = {
                                                    val t = newTitle.trim()
                                                    if (t.isEmpty()) return@IconButton
                                                    scope.launch {
                                                        runCatching {
                                                            StudySelfApi.addStudyPlanItem(planId, "TEXT", t)
                                                            draftItems = draftItems - planId
                                                            plans = StudySelfApi.listStudyPlans()
                                                        }.onFailure {
                                                            Toast.makeText(ctx, it.message ?: "添加失败", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(cs.primary),
                                            ) {
                                                Icon(Icons.Filled.Add, contentDescription = "添加", tint = cs.onPrimary)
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
    }

    if (creatingPlan || editingPlan != null) {
        val target = editingPlan
        var title by remember(target) { mutableStateOf(target?.str("title").orEmpty()) }
        var note by remember(target) { mutableStateOf(target?.str("note").orEmpty()) }
        var remindAt by remember(target) { mutableStateOf(target?.str("remindAt")?.take(16).orEmpty()) }
        var saving by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!saving) { creatingPlan = false; editingPlan = null } },
            title = { Text(if (target == null) "新建学习计划" else "编辑学习计划", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("计划名称（必填）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = remindAt,
                        onValueChange = { remindAt = it },
                        label = { Text("提醒时间（可选，如 2026-12-31）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("计划说明（可选）") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !saving && title.isNotBlank(),
                    onClick = {
                        saving = true
                        scope.launch {
                            runCatching {
                                if (target == null) {
                                    val created = StudySelfApi.createStudyPlan(title.trim(), note.trim(), remindAt.trim())
                                    val cid = created.optLong("id", 0L)
                                    if (cid > 0L) expandedIds = expandedIds + cid
                                } else {
                                    StudySelfApi.updateStudyPlan(target.optLong("id", 0L), title.trim(), note.trim(), remindAt.trim())
                                }
                                plans = StudySelfApi.listStudyPlans()
                                creatingPlan = false
                                editingPlan = null
                            }.onFailure {
                                Toast.makeText(ctx, it.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                            }
                            saving = false
                        }
                    },
                ) { Text(if (saving) "保存中…" else "保存") }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { creatingPlan = false; editingPlan = null }) { Text("取消") }
            },
        )
    }

    deletingPlan?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingPlan = null },
            title = { Text("删除学习计划") },
            text = { Text("确定删除「${target.str("title")}」及其所有清单条目吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            runCatching {
                                StudySelfApi.deleteStudyPlan(target.optLong("id", 0L))
                                deletingPlan = null
                                plans = StudySelfApi.listStudyPlans()
                            }.onFailure {
                                Toast.makeText(ctx, it.message ?: "删除失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                ) { Text("删除", color = KbRed) }
            },
            dismissButton = {
                TextButton(onClick = { deletingPlan = null }) { Text("取消") }
            },
        )
    }
}
