package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 管理：帖子管理（2026-11-16）
//   GET /api/admin/docs?keyword=（全部状态，取第一页 50 条）+ 封禁/解封（block|unblock）+ 删除进回收站（DELETE）。
//   批量操作与彻底删除留 Web（不可逆、误删代价高）。

private val DOC_STATUS_LABEL = mapOf(
    "PUBLISHED" to "已发布",
    "PENDING_REVIEW" to "待审核",
    "PENDING" to "待审核",
    "DRAFT" to "草稿",
    "BLOCKED" to "已封禁",
    "DELETED" to "回收站",
)

@Composable
internal fun DocManageTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<AdminDocItem>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var page by remember { mutableStateOf(0) }
    var size by remember { mutableStateOf(20) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var confirmingId by remember { mutableStateOf<Long?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    // 批量操作：多选后统一封禁 / 移入回收站（后端没有批量端点，逐个调用并汇总结果）
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var batchBusy by remember { mutableStateOf(false) }

    fun runBatch(block: suspend (Long) -> Unit) {
        val ids = selected.toList()
        if (ids.isEmpty() || batchBusy) return
        batchBusy = true
        scope.launch {
            var ok = 0
            var fail = 0
            var firstErr: String? = null
            for (id in ids) {
                try {
                    block(id)
                    ok++
                } catch (e: java.util.concurrent.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail++
                    if (firstErr == null) firstErr = e.message
                }
            }
            selected = emptySet()
            batchBusy = false
            toast = if (fail == 0) "已处理 $ok 篇" else "成功 $ok 篇，失败 $fail 篇（${firstErr ?: "未知原因"}）"
            tick++
        }
    }

    LaunchedEffect(session.server, session.token, tick, q, page, size) {
        // 输入防抖：每个字符都发请求并把列表替换成「加载中…」，会闪烁且丢滚动位置
        delay(300)
        loading = true
        err = null
        try {
            val box = api.adminDocsPage(session.token, q.trim(), page, size)
            rows = box.items
            total = box.total
            if (rows.isEmpty() && page > 0 && box.total > 0) {
                page = ((box.total - 1) / size).toInt().coerceAtLeast(0)
            }
        } catch (e: java.util.concurrent.CancellationException) {
            throw e   // 取消不是失败：q/tick 变化会取消上一次请求，不能弹错误也不能让旧结果落盘
        } catch (e: Exception) {
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }
    // 搜索、手动刷新、切换服务器/账号后，旧的「确认删除」与多选必须清掉，避免误触删错行
    LaunchedEffect(session.server, session.token, tick, q) {
        confirmingId = null
        selected = emptySet()   // 换页/搜索后旧选择已不在可视范围，留着会造成误批量
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2400); toast = null } }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("帖子管理", "共 $total 篇", onRefresh = { tick++ })
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchBox(q, { q = it; page = 0 }, Modifier.weight(1f), "搜索标题 / 正文")
        }
        HorizontalDivider(color = KbBorder)
        if (selected.isNotEmpty()) {
            // 批量栏：以浅蓝浮动条突出当前已选数量与批量操作
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(KbPrimary.copy(alpha = 0.08f))
                    .border(1.dp, KbPrimary.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已选 ${selected.size} 篇", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = KbPrimary)
                Spacer(Modifier.width(12.dp))
                AdminButton("全选本页", enabled = !batchBusy) { selected = rows.map { it.id }.toSet() }
                Spacer(Modifier.width(6.dp))
                AdminButton(if (batchBusy) "处理中…" else "批量封禁", danger = true, enabled = !batchBusy) {
                    runBatch { id -> api.setDocBlocked(session.token, id, true) }
                }
                Spacer(Modifier.width(6.dp))
                AdminButton(if (batchBusy) "处理中…" else "批量移入回收站", danger = true, enabled = !batchBusy) {
                    runBatch { id -> api.moveDocToRecycle(session.token, id) }
                }
                Spacer(Modifier.weight(1f))
                AdminButton("取消选择", enabled = !batchBusy) { selected = emptySet() }
            }
        }
        KbTableHead(listOf("" to 0.4f, "标题" to 3f, "分类" to 1f, "作者" to 1f, "状态" to 0.9f, "更新时间" to 1.1f, "操作" to 2.4f))
        Box(Modifier.weight(1f)) {
            when {
                loading -> KbSkeletonList()
                err != null -> AdminError(err ?: "", { tick++ })
                rows.isEmpty() -> AdminHint(if (q.isNotBlank()) "没有匹配的帖子" else "还没有帖子")
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(rows, key = { it.id }) { d ->
                        KbTableRow {
                            // 自绘小方块而不是 Material Checkbox：后者强制 48dp 触摸区，会把表格行撑高
                            val checked = d.id in selected
                            Box(
                                Modifier
                                    .size(16.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (checked) KbAccent else Color.Transparent)
                                    .border(1.dp, if (checked) KbAccent else KbBorder, RoundedCornerShape(4.dp))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable {
                                        selected = if (checked) selected - d.id else selected + d.id
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (checked) Text("✓", fontSize = 10.sp, color = Color.White)
                            }
                            Text(
                                d.title.ifBlank { "（无标题）" },
                                modifier = Modifier.weight(3f),
                                fontSize = 13.sp,
                                color = if (d.status == "BLOCKED") Color(0xFF9CA3AF) else KbTextMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                d.category?.takeIf { it.isNotBlank() } ?: "—",
                                modifier = Modifier.weight(1f),
                                fontSize = 11.sp,
                                color = KbTextSub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                d.ownerName.ifBlank { "—" },
                                modifier = Modifier.weight(1f),
                                fontSize = 11.sp,
                                color = KbTextSub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(Modifier.weight(0.9f)) {
                                val label = DOC_STATUS_LABEL[d.status] ?: d.status.ifBlank { "—" }
                                val tone = when (d.status) {
                                    "PUBLISHED" -> KbTone.Success
                                    "BLOCKED" -> KbTone.Danger
                                    "DELETED" -> KbTone.Neutral
                                    else -> KbTone.Warning
                                }
                                KbTag(label, tone)
                            }
                            Text(
                                fmtAdminTime(d.updatedAt),
                                modifier = Modifier.weight(1.1f),
                                fontSize = 11.sp,
                                color = KbTextSub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(Modifier.weight(2.4f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (d.status != "DELETED") {
                                    AdminButton(if (d.pinned) "取消置顶" else "置顶", enabled = !busy) {
                                        busy = true
                                        scope.launch {
                                            try {
                                                api.setDocPinned(session.token, d.id, !d.pinned)
                                                rows = rows.map { if (it.id == d.id) it.copy(pinned = !d.pinned) else it }
                                                toast = if (!d.pinned) "已置顶" else "已取消置顶"
                                            } catch (e: java.util.concurrent.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                toast = e.message ?: "操作失败"
                                            } finally { busy = false }
                                        }
                                    }
                                    AdminButton(if (d.status == "BLOCKED") "解封" else "封禁", enabled = !busy) {
                                        scope.launch {
                                            busy = true
                                            try {
                                                api.setDocBlocked(session.token, d.id, d.status != "BLOCKED")
                                                toast = if (d.status == "BLOCKED") "已解封" else "已封禁"
                                                tick++
                                            } catch (e: java.util.concurrent.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                toast = e.message ?: "操作失败"
                                            } finally { busy = false }
                                        }
                                    }
                                }
                                if (confirmingId == d.id) {
                                    AdminButton("确认删除", danger = true, enabled = !busy) {
                                        scope.launch {
                                            busy = true
                                            try {
                                                api.moveDocToRecycle(session.token, d.id)
                                                confirmingId = null
                                                toast = "已移入回收站（可在「回收站」恢复）"
                                                tick++   // 与封禁路径一致：刷新列表，让服务端第 51 条回填、计数不漂移
                                            } catch (e: java.util.concurrent.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                toast = e.message ?: "删除失败"
                                            } finally { busy = false }
                                        }
                                    }
                                    AdminButton("取消", enabled = !busy) { confirmingId = null }
                                } else {
                                    AdminButton("删除", danger = true, enabled = !busy) { confirmingId = d.id }
                                }
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = KbBorder)
        KbPager(
            total = total,
            page = page,
            size = size,
            onPage = { page = it },
            onSize = { size = it; page = 0 },
        )
        Text(
            "删除只移入回收站，可在「回收站」恢复；批量操作与彻底删除请在 Web 端进行",
            fontSize = 10.sp,
            color = KbTextSub,
            maxLines = 2,
            lineHeight = 15.sp,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
        )
    }
    AdminToast(toast)
}

// 管理：帖子回收站（2026-11-16）
//   GET /api/admin/docs/recycle（POST_MANAGE）→ 恢复 POST /api/admin/docs/{id}/restore。
//   桌面端只做「恢复」；彻底删除与批量操作留在 Web（不可逆，且回收站本就是为了防误删）。

@Composable
internal fun RecycleTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<AdminDocItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var purging by remember { mutableStateOf<Long?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    // 批量：多选后统一恢复 / 彻底删除（彻底删除不可恢复，批量入口必须二次确认）
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var batchBusy by remember { mutableStateOf(false) }
    var batchConfirm by remember { mutableStateOf(false) }

    fun runBatch(block: suspend (Long) -> Unit) {
        val ids = selected.toList()
        if (ids.isEmpty() || batchBusy) return
        batchBusy = true
        scope.launch {
            var ok = 0
            var fail = 0
            var firstErr: String? = null
            for (id in ids) {
                try {
                    block(id)
                    ok++
                } catch (e: java.util.concurrent.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail++
                    if (firstErr == null) firstErr = e.message
                }
            }
            selected = emptySet()
            batchConfirm = false
            batchBusy = false
            toast = if (fail == 0) "已处理 $ok 篇" else "成功 $ok 篇，失败 $fail 篇（${firstErr ?: "未知原因"}）"
            tick++
        }
    }

    // 切换服务器/账号：回收站列表与多选/批量确认都属于上一个会话，清掉后重拉
    LaunchedEffect(session.server, session.token) {
        rows = emptyList()
        selected = emptySet()
        batchConfirm = false
        purging = null
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            rows = api.recycleDocs(session.token)
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            err = e.message ?: "加载失败"
        } finally { loading = false }
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2400); toast = null } }

    var q by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(0) }
    var size by remember { mutableStateOf(20) }
    val filtered = remember(rows, q) {
        val kw = q.trim()
        if (kw.isEmpty()) rows
        else rows.filter {
            it.title.contains(kw, ignoreCase = true) ||
                it.ownerName.contains(kw, ignoreCase = true) ||
                (it.category?.contains(kw, ignoreCase = true) == true)
        }
    }
    // 回收站接口返回裸数组（后端不分页）：好在本地切片，恢复一条后页码自动回收
    val pages = if (filtered.isEmpty()) 1 else (filtered.size + size - 1) / size
    LaunchedEffect(filtered.size) { if (page > pages - 1) page = (pages - 1).coerceAtLeast(0) }
    val pageRows = remember(filtered, page, size) { filtered.drop(page * size).take(size) }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("回收站", "共 ${rows.size} 篇", onRefresh = { tick++ })
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 改搜索词会改变可见行，必须清掉勾选，否则批量恢复/删除会作用在已筛掉的行上
            SearchBox(q, { q = it; page = 0; selected = emptySet(); batchConfirm = false }, Modifier.width(240.dp), "搜索标题 / 作者 / 分类")
            Text(
                "恢复会按原状态放回列表；彻底删除不可恢复，需二次确认。",
                fontSize = 11.sp,
                color = Color(0xFFB45309),
            )
        }
        HorizontalDivider(color = KbBorder)
        if (selected.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(KbPrimary.copy(alpha = 0.08f))
                    .border(1.dp, KbPrimary.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已勾选 ${selected.size} 篇", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbPrimary)
                Spacer(Modifier.width(10.dp))
                AdminButton("全选本页", enabled = !batchBusy) { selected = pageRows.map { it.id }.toSet() }
                Spacer(Modifier.width(6.dp))
                AdminButton(if (batchBusy) "处理中…" else "批量恢复", primary = true, enabled = !batchBusy) {
                    runBatch { id -> api.restoreDoc(session.token, id) }
                }
                Spacer(Modifier.width(6.dp))
                if (batchConfirm) {
                    AdminButton("确认全部彻底删除", danger = true, enabled = !batchBusy) {
                        runBatch { id -> api.purgeDoc(session.token, id) }
                    }
                    Spacer(Modifier.width(6.dp))
                    AdminButton("取消", enabled = !batchBusy) { batchConfirm = false }
                } else {
                    AdminButton(if (batchBusy) "处理中…" else "批量彻底删除", danger = true, enabled = !batchBusy) {
                        batchConfirm = true
                    }
                }
                Spacer(Modifier.weight(1f))
                AdminButton("取消选择", enabled = !batchBusy) { selected = emptySet(); batchConfirm = false }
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
            KbTableHead(listOf("" to 0.4f, "标题" to 3f, "分类" to 1f, "作者" to 1f, "状态" to 0.9f, "更新时间" to 1.1f, "操作" to 1.8f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList()
                    err != null -> AdminError(err ?: "", { tick++ })
                    filtered.isEmpty() -> AdminHint(if (q.isNotBlank()) "没有匹配的已删帖子" else "回收站是空的")
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(pageRows, key = { it.id }) { d ->
                            KbTableRow {
                                val checked = d.id in selected
                                Box(Modifier.weight(0.4f)) {
                                    Box(
                                        Modifier
                                            .size(16.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (checked) KbPrimary else Color.Transparent)
                                            .border(1.dp, if (checked) KbPrimary else KbBorder, RoundedCornerShape(4.dp))
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .clickable {
                                                selected = if (checked) selected - d.id else selected + d.id
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (checked) Text("✓", fontSize = 10.sp, color = Color.White)
                                    }
                                }
                                Text(
                                    d.title.ifBlank { "（无标题）" },
                                    modifier = Modifier.weight(3f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = KbTextMain,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    d.category?.takeIf { it.isNotBlank() } ?: "—",
                                    modifier = Modifier.weight(1f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    d.ownerName.ifBlank { "—" },
                                    modifier = Modifier.weight(1f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Box(Modifier.weight(0.9f)) {
                                    KbTag(DOC_STATUS_LABEL[d.status] ?: d.status.ifBlank { "—" }, KbTone.Neutral)
                                }
                                Text(
                                    fmtAdminTime(d.updatedAt),
                                    modifier = Modifier.weight(1.1f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(Modifier.weight(1.8f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AdminButton("恢复", enabled = !busy) {
                                        scope.launch {
                                            busy = true
                                            try {
                                                api.restoreDoc(session.token, d.id)
                                                rows = rows.filterNot { it.id == d.id }
                                                toast = "已恢复「${d.title.ifBlank { "无标题" }}」"
                                            } catch (e: java.util.concurrent.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                toast = e.message ?: "恢复失败"
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                    if (purging == d.id) {
                                        AdminButton("确认彻底删除", danger = true, enabled = !busy) {
                                            scope.launch {
                                                busy = true
                                                try {
                                                    api.purgeDoc(session.token, d.id)
                                                    rows = rows.filterNot { it.id == d.id }
                                                    purging = null
                                                    toast = "已彻底删除（不可恢复）"
                                                } catch (e: java.util.concurrent.CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    toast = e.message ?: "彻底删除失败"
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        }
                                        AdminButton("取消", enabled = !busy) { purging = null }
                                    } else {
                                        AdminButton("彻底删除", danger = true, enabled = !busy) { purging = d.id }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = KbBorder)
            KbPager(
                total = filtered.size.toLong(),
                page = page,
                size = size,
                onPage = { page = it; selected = emptySet(); batchConfirm = false },
                onSize = { size = it; page = 0 },
            )
        }
    }
    AdminToast(toast)
}