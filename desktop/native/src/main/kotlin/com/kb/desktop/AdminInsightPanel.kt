package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.contentOrNull
import kotlinx.coroutines.launch

// 管理模块（2026-11-16）：看板 / 审核 / 用户 / 部门 / 公告 / 审计 / 登录日志
//   权限全部由后端判定（ADMIN 或细粒度码），403 文案原样透出；
//   只做日常运维能闭环的轻操作，重配置（外观/水印/SSO/AI 模型…）仍回 Web 端。
//   列表均取第一页 50 条（不做翻页），避免客户端变成半个后台。




// ---------------- 看板 ----------------

@Composable
private fun InsightKpiCard(
    title: String,
    value: Int,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Spacer(Modifier.width(7.dp))
            Text(title, fontSize = 12.sp, color = KbTextSub, modifier = Modifier.weight(1f))
            if (sub.isNotBlank()) {
                AdminChip(sub, accent.copy(alpha = 0.1f), accent)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            value.toString(),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = KbTextMain,
        )
    }
}

@Composable
internal fun StatsTab(session: Session, onOpenDoc: (Long) -> Unit = {}) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    // 看板要图表数据：用原始 JSON（adminStats 会把数组折成「N 项」）
    var raw by remember { mutableStateOf<kotlinx.serialization.json.JsonObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            raw = api.adminStatsJson(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun prim(key: String) = (raw?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    fun num(key: String): Int = prim(key)?.toDoubleOrNull()?.toInt() ?: 0
    fun values(key: String): List<String> =
        (raw?.get(key) as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
            .orEmpty()
    fun nums(key: String): List<Int> = values(key).mapNotNull { it.toDoubleOrNull()?.toInt() }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("数据看板", "全站内容、用户与互动聚合统计（只读）", onRefresh = { tick++ })
        Box(Modifier.weight(1f)) {
            when {
                loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList() }
                err != null -> AdminError(err ?: "", { tick++ })
                raw == null -> AdminHint("没有可展示的统计数据（需要 STATS_VIEW 权限）")
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 第一行：四个核心指标
                    item {
                        val docToday = num("docToday")
                        val userToday = num("userToday")
                        val pending = num("docPending")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            InsightKpiCard(
                                title = "文章总数",
                                value = num("docTotal"),
                                sub = if (docToday > 0) "今日 +$docToday" else if (pending > 0) "待审 $pending" else "",
                                accent = KbPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            InsightKpiCard(
                                title = "用户总数",
                                value = num("userTotal"),
                                sub = if (userToday > 0) "今日 +$userToday" else "",
                                accent = Color(0xFF7C3AED),
                                modifier = Modifier.weight(1f),
                            )
                            InsightKpiCard(
                                title = "评论总数",
                                value = num("commentTotal"),
                                sub = "点赞 ${num("likeTotal")}",
                                accent = Color(0xFF10B981),
                                modifier = Modifier.weight(1f),
                            )
                            InsightKpiCard(
                                title = "总浏览",
                                value = num("viewsTotal"),
                                sub = "收藏 ${num("favTotal")}",
                                accent = Color(0xFFD97706),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    // 第二行：文档状态环形 + 互动总量柱状
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            DonutChart(
                                title = "文档状态",
                                segments = listOf(
                                    Triple("已发布", num("docPublished"), Color(0xFF10B981)),
                                    Triple("待审核", num("docPending"), Color(0xFFF59E0B)),
                                    Triple("草稿", num("docDraft"), Color(0xFF94A3B8)),
                                    Triple("已封禁", num("docBlocked"), Color(0xFFEF4444)),
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            BarChart(
                                title = "互动总量",
                                items = listOf(
                                    "评论" to num("commentTotal"),
                                    "点赞" to num("likeTotal"),
                                    "收藏" to num("favTotal"),
                                    "通知" to num("notiTotal"),
                                ),
                                tint = KbTileBlue,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    // 第三行：7 日趋势
                    val labels = values("trendLabels")
                    if (labels.isNotEmpty()) {
                        item {
                            LineChart(
                                title = "近 7 日趋势",
                                labels = labels,
                                series = listOf(
                                    Triple("文档", nums("docTrend7"), Color(0xFF4F46E5)),
                                    Triple("用户", nums("userTrend7"), Color(0xFF10B981)),
                                    Triple("评论", nums("commentTrend7"), Color(0xFFF59E0B)),
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    // 第四行：其余指标（收进双列白卡）
                    val rest = listOf(
                        "今日新增" to num("docToday"),
                        "昨日新增" to num("docYesterday"),
                        "今日注册" to num("userToday"),
                        "管理员" to num("userAdmin"),
                        "已停用" to num("userBlocked"),
                        "通知总数" to num("notiTotal"),
                    )
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (chunk in rest.chunked(3)) {
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White)
                                        .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                ) {
                                    chunk.forEachIndexed { idx, (label, v) ->
                                        if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.6f))
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(label, fontSize = 12.sp, color = KbTextSub, modifier = Modifier.weight(1f))
                                            Text(
                                                v.toString(),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = KbTextMain,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 第五行：热门文档 + 最近动态（对齐 Web 看板）
                    val topDocs = (raw?.get("topDocs") as? kotlinx.serialization.json.JsonArray)
                        ?.mapNotNull { it as? kotlinx.serialization.json.JsonObject }.orEmpty()
                    val activities = (raw?.get("activities") as? kotlinx.serialization.json.JsonArray)
                        ?.mapNotNull { it as? kotlinx.serialization.json.JsonObject }.orEmpty()
                    if (topDocs.isNotEmpty() || activities.isNotEmpty()) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (topDocs.isNotEmpty()) {
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.White)
                                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                            .padding(16.dp),
                                    ) {
                                        Text(
                                            "热门文档",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KbTextMain,
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        for ((i, d) in topDocs.take(5).withIndex()) {
                                            val title = (d["title"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty()
                                            val views = (d["views"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: "0"
                                            val hover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                            val isHover by hover.collectIsHoveredAsState()
                                            val rankColor = when (i) {
                                                0 -> Color(0xFFD97706)
                                                1 -> KbPrimary
                                                2 -> Color(0xFF0F766E)
                                                else -> KbTextSub
                                            }
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .hoverable(hover)
                                                    .pointerHoverIcon(if (title.isNotBlank()) PointerIcon.Hand else PointerIcon.Default)
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(if (isHover) KbHoverBg else Color.Transparent)
                                                    .let { if (title.isNotBlank()) it.pointerHoverIcon(PointerIcon.Hand) else it }
                                                    .clickable(enabled = title.isNotBlank()) {
                                                        scope.launch {
                                                            val hit = runCatching {
                                                                api.searchDocs(session.token, title)
                                                            }.getOrNull()?.firstOrNull { it.title == title }
                                                            if (hit != null) onOpenDoc(hit.id)
                                                            else openInBrowser(session.server, "/search?q=" + java.net.URLEncoder.encode(title, "UTF-8"))
                                                        }
                                                    }
                                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Box(
                                                    Modifier
                                                        .size(20.dp)
                                                        .clip(RoundedCornerShape(5.dp))
                                                        .background(rankColor.copy(alpha = 0.12f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        (i + 1).toString(),
                                                        fontSize = 10.5.sp,
                                                        color = rankColor,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    title.ifBlank { "（无标题）" },
                                                    fontSize = 12.sp,
                                                    color = KbTextMain,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text("$views 阅", fontSize = 11.sp, color = KbTextSub)
                                            }
                                        }
                                    }
                                }
                                if (activities.isNotEmpty()) {
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.White)
                                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                            .padding(16.dp),
                                    ) {
                                        Text(
                                            "最近动态",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KbTextMain,
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        activities.take(6).forEachIndexed { idx, a ->
                                            if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.55f))
                                            fun f(k: String) = (a[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty()
                                            Row(
                                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Box(
                                                    Modifier.size(6.dp).clip(CircleShape).background(KbPrimary)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        f("text").ifBlank { f("type") },
                                                        fontSize = 12.sp,
                                                        color = KbTextMain,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        listOf(f("author"), f("time")).filter { it.isNotBlank() }.joinToString(" · "),
                                                        fontSize = 10.5.sp,
                                                        color = KbTextSub,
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
        }
    }
}

private fun auditActionTone(action: String): KbTone {
    val a = action.uppercase()
    return when {
        a.contains("DELETE") || a.contains("REMOVE") || a.contains("BLOCK") || a.contains("REJECT") || a.contains("BAN") -> KbTone.Danger
        a.contains("CREATE") || a.contains("ADD") || a.contains("APPROVE") || a.contains("PUBLISH") -> KbTone.Success
        a.contains("UPDATE") || a.contains("EDIT") || a.contains("TOGGLE") || a.contains("SET") -> KbTone.Primary
        else -> KbTone.Neutral
    }
}

// ---------------- 操作审计 ----------------

@Composable
internal fun AuditTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    var rows by remember { mutableStateOf<List<AuditItem>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var page by remember { mutableStateOf(0) }
    var size by remember { mutableStateOf(20) }
    var q by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var copiedId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(copiedId) {
        if (copiedId != null) {
            delay(1600)
            copiedId = null
        }
    }

    LaunchedEffect(session.server, session.token) {
        rows = emptyList()
        total = 0L
        page = 0
        q = ""
    }

    LaunchedEffect(session.server, session.token, tick, page, size) {
        loading = true
        err = null
        try {
            val box = api.adminAuditPage(session.token, page, size)
            rows = box.items
            total = box.total
            if (rows.isEmpty() && page > 0 && box.total > 0) {
                page = ((box.total - 1) / size).toInt().coerceAtLeast(0)
            }
        } catch (e: Exception) { e.rethrowCancel(); err = e.message ?: "加载失败" } finally { loading = false }
    }

    val shown = remember(rows, q) {
        val kw = q.trim()
        if (kw.isEmpty()) rows
        else rows.filter {
            it.action.contains(kw, ignoreCase = true) ||
                it.actorName.contains(kw, ignoreCase = true) ||
                it.targetName.contains(kw, ignoreCase = true) ||
                it.detail.contains(kw, ignoreCase = true) ||
                it.ip.contains(kw, ignoreCase = true)
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("操作审计", "共 $total 条", onRefresh = { tick++ })
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchBox(q, { q = it }, Modifier.width(280.dp), "筛选本页：动作 / 操作人 / 对象 / IP")
            Spacer(Modifier.weight(1f))
            if (q.isNotBlank()) {
                AdminChip("匹配 ${shown.size} / ${rows.size}", KbPrimary.copy(alpha = 0.09f), KbPrimary)
            }
        }
        HorizontalDivider(color = KbBorder)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
        ) {
            KbTableHead(listOf("动作" to 1.15f, "操作人" to 1.0f, "对象" to 1.6f, "详情 / IP" to 2.25f, "时间" to 1.15f, "操作" to 0.55f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList()
                    err != null -> AdminError(err ?: "", { tick++ })
                    shown.isEmpty() -> AdminHint(if (q.isNotBlank()) "本页没有匹配的审计记录" else "暂无审计记录")
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(shown, key = { it.id }) { r ->
                            KbTableRow {
                                Box(Modifier.weight(1.15f)) {
                                    KbTag(r.action.ifBlank { "ACTION" }, auditActionTone(r.action))
                                }
                                Text(
                                    r.actorName.ifBlank { "—" },
                                    modifier = Modifier.weight(1.0f).padding(end = 6.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = KbTextMain,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    r.targetName.ifBlank { r.targetType },
                                    modifier = Modifier.weight(1.6f).padding(end = 6.dp),
                                    fontSize = 11.5.sp,
                                    color = KbTextSub,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOf(r.detail, r.ip).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "—" },
                                    modifier = Modifier.weight(2.25f).padding(end = 6.dp),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    fmtAdminTime(r.createdAt),
                                    modifier = Modifier.weight(1.15f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Box(Modifier.weight(0.55f), contentAlignment = Alignment.CenterEnd) {
                                    LogCopyAction(copied = copiedId == r.id) {
                                        val line = listOfNotNull(
                                            fmtAdminTime(r.createdAt).takeIf { it.isNotBlank() },
                                            r.action.ifBlank { "ACTION" },
                                            r.actorName.takeIf { it.isNotBlank() },
                                            r.targetName.ifBlank { r.targetType }.takeIf { it.isNotBlank() },
                                            r.detail.takeIf { it.isNotBlank() },
                                            r.ip.takeIf { it.isNotBlank() },
                                        ).joinToString(" | ")
                                        if (copyToSystemClipboard(line)) copiedId = r.id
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
        }
    }
}

// ---------------- 登录日志 ----------------

@Composable
internal fun LoginLogsTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    var rows by remember { mutableStateOf<List<LoginLogItem>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var page by remember { mutableStateOf(0) }
    var size by remember { mutableStateOf(20) }
    var q by remember { mutableStateOf("") }
    var resultFilter by remember { mutableStateOf("all") } // all | ok | fail
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var copiedId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(copiedId) {
        if (copiedId != null) {
            delay(1600)
            copiedId = null
        }
    }

    LaunchedEffect(session.server, session.token) {
        rows = emptyList()
        total = 0L
        page = 0
        q = ""
        resultFilter = "all"
    }

    LaunchedEffect(session.server, session.token, tick, page, size) {
        loading = true
        err = null
        try {
            val box = api.adminLoginLogsPage(session.token, page, size)
            rows = box.items
            total = box.total
            if (rows.isEmpty() && page > 0 && box.total > 0) {
                page = ((box.total - 1) / size).toInt().coerceAtLeast(0)
            }
        } catch (e: Exception) { e.rethrowCancel(); err = e.message ?: "加载失败" } finally { loading = false }
    }

    val failCount = remember(rows) { rows.count { !it.success } }
    val shown = remember(rows, q, resultFilter) {
        val kw = q.trim()
        rows.filter { r ->
            val okRes = when (resultFilter) {
                "ok" -> r.success
                "fail" -> !r.success
                else -> true
            }
            val okKw = kw.isEmpty() ||
                r.username.contains(kw, ignoreCase = true) ||
                r.ip.contains(kw, ignoreCase = true) ||
                r.reason.contains(kw, ignoreCase = true)
            okRes && okKw
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("登录日志", "共 $total 条", onRefresh = { tick++ })
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchBox(q, { q = it }, Modifier.width(240.dp), "筛选本页：账号 / IP / 原因")
            SortChip("全部 (${rows.size})", resultFilter == "all") { resultFilter = "all" }
            SortChip("成功 (${rows.size - failCount})", resultFilter == "ok") { resultFilter = "ok" }
            SortChip("失败 ($failCount)", resultFilter == "fail") { resultFilter = "fail" }
            Spacer(Modifier.weight(1f))
            if (failCount > 0) {
                AdminChip("本页异常 $failCount 条", Color(0xFFFEF2F2), AdminErrRed)
            }
        }
        HorizontalDivider(color = KbBorder)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
        ) {
            KbTableHead(listOf("结果" to 0.7f, "账号" to 1.35f, "IP / 原因" to 2.35f, "时间" to 1.2f, "操作" to 0.55f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList()
                    err != null -> AdminError(err ?: "", { tick++ })
                    shown.isEmpty() -> AdminHint(if (q.isNotBlank() || resultFilter != "all") "本页没有匹配的登录记录" else "暂无登录记录")
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(shown, key = { it.id }) { r ->
                            KbTableRow {
                                Box(Modifier.weight(0.7f)) {
                                    KbTag(if (r.success) "成功" else "失败", if (r.success) KbTone.Success else KbTone.Danger)
                                }
                                Text(
                                    r.username.ifBlank { "（未知账号）" },
                                    modifier = Modifier.weight(1.35f).padding(end = 6.dp),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = KbTextMain,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOf(r.ip, r.reason).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "—" },
                                    modifier = Modifier.weight(2.35f).padding(end = 6.dp),
                                    fontSize = 11.sp,
                                    color = if (r.success) KbTextSub else AdminErrRed.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    fmtAdminTime(r.createdAt),
                                    modifier = Modifier.weight(1.2f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Box(Modifier.weight(0.55f), contentAlignment = Alignment.CenterEnd) {
                                    LogCopyAction(copied = copiedId == r.id) {
                                        val line = listOfNotNull(
                                            fmtAdminTime(r.createdAt).takeIf { it.isNotBlank() },
                                            if (r.success) "成功" else "失败",
                                            r.username.ifBlank { "未知账号" },
                                            r.ip.takeIf { it.isNotBlank() },
                                            r.reason.takeIf { it.isNotBlank() },
                                        ).joinToString(" | ")
                                        if (copyToSystemClipboard(line)) copiedId = r.id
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
        }
    }
}

@Composable
private fun LogCopyAction(copied: Boolean, onClick: () -> Unit) {
    DisableSelection {
        Text(
            if (copied) "已复制" else "复制",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (copied) Color(0xFF059669) else KbPrimary,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (copied) Color(0xFFECFDF5) else KbPrimary.copy(alpha = 0.08f))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onClick)
                .padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}
