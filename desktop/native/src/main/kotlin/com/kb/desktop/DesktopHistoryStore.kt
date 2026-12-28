package com.kb.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 桌面端本地浏览历史条目（文章 POST / 协作文档 SDOC）。 */
data class DesktopHistoryEntry(
    val kind: String,
    val docId: Long,
    val shareId: Long = 0L,
    val title: String,
    val subtitle: String = "",
    val viewedAt: Long,
) {
    val stableKey: String get() = "$kind:$shareId:$docId"
}

/**
 * 桌面端本地浏览历史存储：按 server + username 隔离落盘到 `~/.kb-desktop/history_<hash>.json`，
 * 最多保留 120 条，重复阅读自动去重置顶。
 */
object DesktopHistoryStore {
    private const val MAX_ITEMS = 120
    private val lock = Any()
    private val cache = mutableMapOf<String, MutableList<DesktopHistoryEntry>>()

    /** 全局变更版本号，供 UI 观察实时刷新。 */
    var revision by mutableIntStateOf(0)
        private set

    private fun accountKey(session: Session): String =
        session.server.trim().trimEnd('/').lowercase(Locale.ROOT) + "|" + session.username.trim().lowercase(Locale.ROOT)

    private fun storeFile(key: String): File {
        val dir = File(System.getProperty("user.home"), ".kb-desktop")
        if (!dir.exists()) runCatching { dir.mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(StandardCharsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return File(dir, "history_$hex.json")
    }

    private fun loadLocked(key: String): MutableList<DesktopHistoryEntry> {
        cache[key]?.let { return it }
        val list = mutableListOf<DesktopHistoryEntry>()
        val file = storeFile(key)
        if (file.isFile) {
            runCatching {
                val raw = file.readText(StandardCharsets.UTF_8)
                val arr = Json.parseToJsonElement(raw) as? JsonArray
                arr?.forEach { el ->
                    val o = el as? JsonObject ?: return@forEach
                    val kind = (o["kind"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                    val docId = (o["docId"] as? JsonPrimitive)?.longOrNull ?: return@forEach
                    val shareId = (o["shareId"] as? JsonPrimitive)?.longOrNull ?: 0L
                    val title = (o["title"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val subtitle = (o["subtitle"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val viewedAt = (o["viewedAt"] as? JsonPrimitive)?.longOrNull ?: 0L
                    if (docId > 0L && title.isNotBlank()) {
                        list += DesktopHistoryEntry(kind, docId, shareId, title, subtitle, viewedAt)
                    }
                }
            }
        }
        cache[key] = list
        return list
    }

    private fun persistLocked(key: String, list: List<DesktopHistoryEntry>) {
        runCatching {
            val sb = StringBuilder(list.size * 96)
            sb.append('[')
            list.forEachIndexed { i, it ->
                if (i > 0) sb.append(',')
                sb.append("{\"kind\":").append(escJson(it.kind))
                    .append(",\"docId\":").append(it.docId)
                    .append(",\"shareId\":").append(it.shareId)
                    .append(",\"title\":").append(escJson(it.title))
                    .append(",\"subtitle\":").append(escJson(it.subtitle))
                    .append(",\"viewedAt\":").append(it.viewedAt)
                    .append('}')
            }
            sb.append(']')
            val target = storeFile(key)
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(sb.toString(), StandardCharsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(sb.toString(), StandardCharsets.UTF_8)
                runCatching { tmp.delete() }
            }
        }
    }

    private fun escJson(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun recordArticle(session: Session, docId: Long, title: String, category: String = "") {
        if (docId <= 0L) return
        record(session, DesktopHistoryEntry("POST", docId, 0L, title.ifBlank { "文章 #$docId" }, category, System.currentTimeMillis()))
    }

    fun recordSharedDoc(session: Session, shareId: Long, docId: Long, title: String, spaceName: String = "") {
        if (shareId <= 0L || docId <= 0L) return
        record(session, DesktopHistoryEntry("SDOC", docId, shareId, title.ifBlank { "文档 #$docId" }, spaceName, System.currentTimeMillis()))
    }

    private fun record(session: Session, entry: DesktopHistoryEntry) {
        val key = accountKey(session)
        synchronized(lock) {
            val list = loadLocked(key)
            list.removeAll { it.kind == entry.kind && it.docId == entry.docId && it.shareId == entry.shareId }
            list.add(0, entry)
            while (list.size > MAX_ITEMS) list.removeAt(list.lastIndex)
            persistLocked(key, list)
        }
        revision++
    }

    fun list(session: Session): List<DesktopHistoryEntry> {
        val key = accountKey(session)
        synchronized(lock) { return loadLocked(key).toList() }
    }

    fun remove(session: Session, entry: DesktopHistoryEntry) {
        val key = accountKey(session)
        synchronized(lock) {
            val list = loadLocked(key)
            if (list.removeAll { it.stableKey == entry.stableKey }) {
                persistLocked(key, list)
            }
        }
        revision++
    }

    fun clear(session: Session) {
        val key = accountKey(session)
        synchronized(lock) {
            val list = loadLocked(key)
            list.clear()
            persistLocked(key, list)
        }
        revision++
    }
}

/** 桌面端「浏览历史 & 个人阅读概览」主体视图（嵌入收藏与摘录工作台）。 */
@Composable
internal fun DesktopHistoryBody(
    session: Session,
    onOpenArticle: (Long) -> Unit,
    onOpenSharedDoc: (Long, Long) -> Unit,
) {
    val rev = DesktopHistoryStore.revision
    val all = remember(session.server, session.username, rev) { DesktopHistoryStore.list(session) }
    var filterKind by remember(session.server, session.username) { mutableStateOf("ALL") }
    var query by remember(session.server, session.username) { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    val now = System.currentTimeMillis()
    val weekAgo = now - 7L * 86_400_000L
    val weekCount = remember(all) { all.count { it.viewedAt >= weekAgo } }
    val postCount = remember(all) { all.count { it.kind == "POST" } }
    val sdocCount = remember(all) { all.count { it.kind == "SDOC" } }

    val shown = remember(all, filterKind, query) {
        val kw = query.trim()
        all.filter { e ->
            (filterKind == "ALL" || e.kind == filterKind) &&
                (kw.isEmpty() || e.title.contains(kw, ignoreCase = true) || e.subtitle.contains(kw, ignoreCase = true))
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        // 个人阅读概览条
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HistoryMetricCard("本机浏览记录", "${all.size}", "最多保留 120 条", Modifier.weight(1f))
            HistoryMetricCard("近 7 天阅读", "$weekCount", "文章与协作文档", Modifier.weight(1f))
            HistoryMetricCard("阅读分布", "$postCount 篇 / $sdocCount 份", "文章 / 协作文档", Modifier.weight(1f))
        }

        // 筛选与清空栏
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SortChip("全部 (${all.size})", filterKind == "ALL") { filterKind = "ALL" }
            SortChip("文章 ($postCount)", filterKind == "POST") { filterKind = "POST" }
            SortChip("协作文档 ($sdocCount)", filterKind == "SDOC") { filterKind = "SDOC" }
            Spacer(Modifier.weight(1f))
            SearchBox(query, { query = it }, Modifier.width(220.dp), placeholder = "搜索历史标题 / 空间 / 分类")
            if (all.isNotEmpty()) {
                KbGhostAction("清空历史") { confirmClear = true }
            }
        }

        Spacer(Modifier.height(6.dp))

        if (shown.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (all.isEmpty()) "还没有本机浏览历史" else "没有匹配的浏览记录",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = KbTextMain,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (all.isEmpty()) "阅读过的文章与协作文档会自动记录在此，方便随时回头继续看"
                        else "换个关键词或切换筛选试试",
                        fontSize = 12.sp,
                        color = KbTextSub,
                    )
                }
            }
        } else {
            val listState = rememberLazyListState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 24.dp, top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(shown, key = { it.stableKey }) { entry ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable {
                                    if (entry.kind == "SDOC" && entry.shareId > 0L) {
                                        onOpenSharedDoc(entry.shareId, entry.docId)
                                    } else {
                                        onOpenArticle(entry.docId)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            KbTag(
                                if (entry.kind == "SDOC") "协作文档" else "文章",
                                if (entry.kind == "SDOC") KbTone.Primary else KbTone.Neutral,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.title,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = KbTextMain,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOfNotNull(
                                    entry.subtitle.takeIf { it.isNotBlank() },
                                    formatHistoryTime(entry.viewedAt),
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(meta, fontSize = 11.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            TextButton(
                                onClick = { DesktopHistoryStore.remove(session, entry) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Text("移除", fontSize = 11.5.sp, color = KbTextSub)
                            }
                        }
                    }
                }
                VerticalScrollbar(
                    adapter = rememberScrollbarAdapter(listState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 4.dp, top = 4.dp, bottom = 12.dp),
                )
            }
        }
    }

    if (confirmClear) {
        KbDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空本机浏览历史", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("确定清除当前账号在本机的全部 ${all.size} 条浏览记录？此操作不影响收藏与云端文档。", fontSize = 12.5.sp, color = KbTextSub) },
            confirmButton = {
                TextButton(onClick = {
                    DesktopHistoryStore.clear(session)
                    confirmClear = false
                }) { Text("确认清空", color = Color(0xFFDC2626)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun HistoryMetricCard(label: String, value: String, hint: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(label, fontSize = 11.5.sp, color = KbTextSub)
        Spacer(Modifier.height(3.dp))
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
        Text(hint, fontSize = 10.5.sp, color = KbTextSub)
    }
}

private fun formatHistoryTime(ts: Long): String {
    if (ts <= 0L) return ""
    val diff = System.currentTimeMillis() - ts
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${(diff / 60_000L).coerceAtLeast(1)} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        else -> SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
    }
}
