/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.messages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.misc.L2
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * 私信（对标 Web 端 /dm）：会话列表 + 单会话聊天。
 *
 * 后端口径（DmController）：
 *   会话按 peer 聚合（`lastMessage/lastAt/unread`），未互关时有条数限制（`quota.remaining`）；
 *   消息按 id 游标分页（`beforeId` 向上翻），撤回仅限自己 2 分钟内的消息。
 * 图片私信走 `/dm/attachment`（私有目录 + 需要登录校验），本屏先只做文本，图片入口留给 Web。
 */

private val DM_EMOJI_RE = Regex("""\[\[(e|t):[A-Za-z0-9_-]+]]""")
private fun foldDmEmoji(s: String): String = DM_EMOJI_RE.replace(s, "[表情]")

private val DM_AVATAR_PALETTE = listOf(
    Color(0xFF2563EB), Color(0xFF0891B2), Color(0xFF059669),
    Color(0xFFD97706), Color(0xFF7C3AED), Color(0xFFDB2777),
)

@Composable
private fun DmAvatar(name: String, id: Long, size: Dp = 38.dp) {
    val tint = DM_AVATAR_PALETTE[(abs(id) % DM_AVATAR_PALETTE.size).toInt()]
    Box(
        Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.ifBlank { "?" }.take(1).uppercase(),
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.Bold,
            color = tint,
        )
    }
}

private fun dmDayKey(raw: String): String = raw.take(10)

private fun dmDayLabel(raw: String): String {
    val key = raw.take(10)
    if (key.length < 10) return ""
    return runCatching {
        val d = LocalDate.parse(key)
        val today = LocalDate.now()
        when (d) {
            today -> "今天"
            today.minusDays(1) -> "昨天"
            else -> "${d.monthValue}月${d.dayOfMonth}日"
        }
    }.getOrDefault(key)
}

/** 判断消息是否仍在 2 分钟可撤回窗口内（与后端校验口径一致） */
private fun canRecallDm(createdAt: String): Boolean {
    if (createdAt.isBlank()) return false
    val millis = runCatching { Instant.parse(createdAt).toEpochMilli() }.getOrNull()
        ?: runCatching {
            LocalDateTime.parse(createdAt.replace(" ", "T").take(19))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
        ?: return false
    return System.currentTimeMillis() - millis < 2 * 60 * 1000L
}

// ============ 会话列表 ============

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DmListScreen(onBack: () -> Unit, openChat: (Long, String) -> Unit) {
    val scope = rememberCoroutineScope()
    var archived by remember { mutableStateOf(false) }
    var kw by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var refreshed by remember { mutableStateOf(0) }
    var actionTarget by remember { mutableStateOf<JSONObject?>(null) }
    var confirmDelete by remember { mutableStateOf<JSONObject?>(null) }
    var newDmOpen by remember { mutableStateOf(false) }
    var newDmKw by remember { mutableStateOf("") }
    var newDmUsers by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var newDmLoading by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun load() {
        state = L2.Loading
        msg = ""
        scope.launch {
            try {
                items = KbApi.dmConversations(archived).objects()
                state = if (items.isEmpty()) L2.Empty else L2.Ok
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                msg = e.message ?: "加载失败"
                state = L2.Empty
            }
        }
    }
    LaunchedEffect(archived, refreshed) { load() }

    LaunchedEffect(newDmOpen, newDmKw) {
        if (!newDmOpen) return@LaunchedEffect
        delay(200)
        newDmLoading = true
        try {
            newDmUsers = KbApi.dmSearchUsers(newDmKw.trim()).objects()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            newDmUsers = emptyList()
        } finally {
            newDmLoading = false
        }
    }

    val filtered = remember(items, kw) {
        val q = kw.trim().lowercase()
        if (q.isEmpty()) items
        else items.filter {
            it.optString("name").lowercase().contains(q) ||
                it.optString("lastMessage").lowercase().contains(q)
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "私信", onBack = onBack, actions = {
            TextButton(onClick = { newDmKw = ""; newDmOpen = true }) { Text("新建", fontSize = 13.sp) }
            TextButton(onClick = { refreshed++ }) { Text("刷新", fontSize = 13.sp) }
        })
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    value = kw,
                    onValueChange = { kw = it },
                    placeholder = { Text("搜索会话或消息", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        if (kw.isNotEmpty()) {
                            TextButton(onClick = { kw = "" }) { Text("清除", fontSize = 11.sp) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    KbChip("收件箱", selected = !archived, onClick = { archived = false })
                    KbChip("归档", selected = archived, onClick = { archived = true })
                    Spacer(Modifier.weight(1f))
                    Text("长按会话可归档/删除", fontSize = 11.sp, color = KbTextDim)
                }
            }
        }
        if (msg.isNotEmpty()) {
            Text(
                msg, fontSize = 11.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when (state) {
                L2.Loading -> KbLoading()
                L2.Empty -> if (msg.isNotEmpty()) KbEmpty("⚠️", msg) else KbEmpty(
                    "💬",
                    if (archived) "归档里没有会话" else "还没有私信\n点右上角「新建」或在用户主页发起私信",
                )
                L2.Ok -> if (filtered.isEmpty()) {
                    KbEmpty("🔍", "没有匹配的会话")
                } else {
                    LazyColumn(
                        Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(
                            filtered,
                            key = { i, it -> it.optLong("peerId", -1L).let { id -> if (id <= 0) "conv-$i" else "conv-$id" } },
                        ) { _, c ->
                            val peerId = c.optLong("peerId", 0L)
                            val peerName = c.optString("name").ifBlank { "已注销用户" }
                            val unread = c.optInt("unread", 0)
                            KbCard(
                                Modifier.fillMaxWidth().combinedClickable(
                                    onClick = { openChat(peerId, peerName) },
                                    onLongClick = { if (peerId > 0) actionTarget = c },
                                ),
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    DmAvatar(peerName, peerId, size = 40.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                peerName,
                                                fontSize = 14.5.sp,
                                                fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(formatDateTime(c.optString("lastAt")), fontSize = 10.5.sp, color = KbTextDim)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                (if (c.optBoolean("lastFromMe", false)) "我：" else "") +
                                                    foldDmEmoji(c.optString("lastMessage")).replace("\n", " "),
                                                fontSize = 12.5.sp,
                                                color = if (unread > 0) MaterialTheme.colorScheme.onSurface else KbTextDim,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (unread > 0) {
                                                Spacer(Modifier.width(8.dp))
                                                Box(
                                                    Modifier.background(KbRed, CircleShape)
                                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                                ) {
                                                    Text(
                                                        if (unread > 99) "99+" else "$unread",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Color.White,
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

    // 长按会话操作菜单：归档/取消归档 + 删除
    actionTarget?.let { c ->
        val peerId = c.optLong("peerId", 0L)
        val peerName = c.optString("name").ifBlank { "用户 $peerId" }
        AlertDialog(
            onDismissRequest = { actionTarget = null },
            title = { Text(peerName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            actionTarget = null
                            scope.launch {
                                runCatching { KbApi.dmArchive(peerId, !archived) }
                                    .onSuccess { refreshed++ }
                                    .onFailure { msg = it.message ?: "操作失败" }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (archived) "移回收件箱（取消归档）" else "归档此会话", modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(
                        onClick = {
                            actionTarget = null
                            confirmDelete = c
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("删除会话", color = KbRed, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { actionTarget = null }) { Text("取消") } },
        )
    }

    confirmDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除会话") },
            text = { Text("将删除与「${c.optString("name")}」的会话（仅对你生效，对方不受影响）。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        if (runCatching { KbApi.dmDeleteConv(c.optLong("peerId", 0)) }.isSuccess) {
                            refreshed++
                        }
                        confirmDelete = null
                    }
                }) { Text("删除", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("取消") } },
        )
    }

    // 发起新私信弹窗
    if (newDmOpen) {
        AlertDialog(
            onDismissRequest = { newDmOpen = false },
            title = { Text("发起私信", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = newDmKw,
                        onValueChange = { newDmKw = it },
                        placeholder = { Text("搜索用户名或昵称", fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    when {
                        newDmLoading -> Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            Text("搜索中…", fontSize = 12.sp, color = KbTextDim)
                        }
                        newDmUsers.isEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            Text("没有匹配的用户", fontSize = 12.sp, color = KbTextDim)
                        }
                        else -> LazyColumn(Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(newDmUsers, key = { it.optLong("id", 0L) }) { u ->
                                val uid = u.optLong("id", 0L)
                                val uname = u.optString("displayName").ifBlank { u.optString("username").ifBlank { "用户 $uid" } }
                                val account = u.optString("username")
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            newDmOpen = false
                                            if (uid > 0) openChat(uid, uname)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    DmAvatar(uname, uid, size = 34.dp)
                                    Column(Modifier.weight(1f)) {
                                        Text(uname, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (account.isNotBlank()) {
                                            Text("@$account", fontSize = 11.sp, color = KbTextDim)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { newDmOpen = false }) { Text("关闭") } },
        )
    }
}

// ============ 单会话聊天 ============

@Composable
fun DmChatScreen(peerId: Long, peerName: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val me = TokenStore.info.value?.optLong("id", 0L) ?: 0L
    var msgs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf(L2.Loading) }
    var quotaText by remember { mutableStateOf("") }
    var inputBlocked by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    var menuTarget by remember { mutableStateOf<JSONObject?>(null) }
    var recallTarget by remember { mutableStateOf<JSONObject?>(null) }
    val listState = rememberLazyListState()

    fun load(silent: Boolean = false) {
        if (!silent) state = L2.Loading
        err = ""
        scope.launch {
            try {
                msgs = KbApi.dmHistory(peerId).objects()
                state = if (msgs.isEmpty()) L2.Empty else L2.Ok
                hasMore = msgs.size >= 30
                runCatching { KbApi.dmMarkRead(peerId) }
                runCatching { KbApi.dmQuota(peerId) }.onSuccess { q ->
                    val allow = q.optBoolean("peerAllowDm", true)
                    val limited = q.optBoolean("limited", false)
                    val remaining = q.optInt("remaining", -1)
                    inputBlocked = !allow || (limited && remaining == 0)
                    quotaText = when {
                        !allow -> "对方已关闭私信接收"
                        limited && remaining == 0 -> "未互关前最多发送 3 条，请等待对方回复后再继续"
                        limited && remaining > 0 -> "未互关，对方回复前还可发 $remaining 条"
                        else -> ""
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e.message ?: "加载失败"
                if (!silent) state = L2.Empty
            }
        }
    }
    LaunchedEffect(peerId) { load(silent = false) }
    // 新消息到来自动滚到底（列表是升序，末条即最新）
    // 只在「来了新消息」时滚到底；按 msgs.size 会让 loadMore 翻更早消息时也被拽回底部
    val newestId = msgs.lastOrNull()?.optLong("id", -1L) ?: -1L
    LaunchedEffect(newestId) {
        if (msgs.isNotEmpty()) runCatching { listState.animateScrollToItem(msgs.size - 1) }
    }

    fun loadMore() {
        if (loadingMore || !hasMore || msgs.isEmpty()) return
        val oldest = msgs.firstOrNull()?.optLong("id", 0) ?: return
        loadingMore = true
        scope.launch {
            runCatching { KbApi.dmHistory(peerId, beforeId = oldest).objects() }.onSuccess { older ->
                if (older.isEmpty()) hasMore = false
                else {
                    val known = msgs.map { it.optLong("id", 0) }.toSet()
                    msgs = older.filter { it.optLong("id", 0) !in known } + msgs
                }
            }
            loadingMore = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = peerName.ifBlank { "私信" }, onBack = onBack, actions = {
            TextButton(onClick = { load(silent = true) }) { Text("刷新", fontSize = 13.sp) }
        })
        if (quotaText.isNotEmpty()) {
            val warnTint = Color(0xFFD97706)
            Box(
                Modifier.fillMaxWidth()
                    .background(warnTint.copy(alpha = 0.14f))
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(quotaText, fontSize = 11.5.sp, color = warnTint)
            }
        }
        if (err.isNotEmpty()) {
            Text(
                err, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when (state) {
                L2.Loading -> KbLoading()
                L2.Empty -> KbEmpty("💬", "还没有消息，打个招呼吧")
                L2.Ok -> LazyColumn(
                    state = listState,
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        if (hasMore) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                TextButton(onClick = { loadMore() }, enabled = !loadingMore) {
                                    Text(if (loadingMore) "加载中…" else "加载更早的消息", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    // id 缺失或重复都不能让 LazyColumn 撞 key：一律拼上位置
                    itemsIndexed(msgs, key = { i, it -> "msg-" + it.optLong("id", -1L) + "-" + i }) { i, m ->
                        val prevDay = if (i > 0) dmDayKey(msgs[i - 1].optString("createdAt")) else ""
                        val curDay = dmDayKey(m.optString("createdAt"))
                        if (curDay.isNotEmpty() && curDay != prevDay) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                ) {
                                    Text(dmDayLabel(m.optString("createdAt")), fontSize = 10.5.sp, color = KbTextDim)
                                }
                            }
                        }

                        val mine = m.optLong("fromId", 0L) == me
                        val kind = m.optString("kind", "TEXT")
                        if (kind == "RECALL") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        if (mine) "你撤回了一条消息" else "对方撤回了一条消息",
                                        fontSize = 11.sp, color = KbTextDim,
                                    )
                                }
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                                verticalAlignment = Alignment.Top,
                            ) {
                                if (!mine) {
                                    DmAvatar(peerName.ifBlank { "?" }, peerId, size = 30.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                                    val bubbleShape = if (mine) RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
                                    else RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
                                    val replyId = m.optLong("replyId", 0L)
                                    val replyFrom = m.optLong("replyFrom", 0L)
                                    val replyText = m.optString("replyText")
                                    val displayText = when (kind) {
                                        "IMAGE" -> "[图片消息（请在 Web 端查看）]"
                                        else -> foldDmEmoji(m.optString("content"))
                                    }
                                    Column(
                                        Modifier
                                            .widthIn(max = 280.dp)
                                            .clip(bubbleShape)
                                            .background(if (mine) KbBlue else MaterialTheme.colorScheme.surfaceVariant)
                                            .clickable { menuTarget = m }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        if (replyId > 0L && replyText.isNotBlank()) {
                                            Column(
                                                Modifier.fillMaxWidth()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(
                                                        if (mine) Color.White.copy(alpha = 0.16f)
                                                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                            ) {
                                                Text(
                                                    if (replyFrom == me) "我" else peerName.ifBlank { "对方" },
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (mine) Color.White else KbBlue,
                                                )
                                                Text(
                                                    foldDmEmoji(replyText),
                                                    fontSize = 11.5.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = if (mine) Color.White.copy(alpha = 0.88f) else KbTextDim,
                                                )
                                            }
                                            Spacer(Modifier.height(6.dp))
                                        }
                                        Text(
                                            displayText,
                                            fontSize = 14.sp,
                                            lineHeight = 21.sp,
                                            color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(formatDateTime(m.optString("createdAt")), fontSize = 10.sp, color = KbTextDim)
                                        if (mine) {
                                            Spacer(Modifier.width(5.dp))
                                            val isRead = m.optBoolean("read", false)
                                            Text(
                                                if (isRead) "已读" else "未读",
                                                fontSize = 10.sp,
                                                color = if (isRead) KbBlue else KbTextDim,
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

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Surface(color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(
                    Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        enabled = !inputBlocked,
                        placeholder = { Text(if (inputBlocked) "当前不可发送消息" else "发消息…", fontSize = 14.sp) },
                        maxLines = 4,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = input.isNotBlank() && !sending && !inputBlocked,
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = KbBlue, contentColor = Color.White),
                        onClick = {
                            val text = input.trim()
                            if (text.isEmpty()) return@Button
                            sending = true
                            scope.launch {
                                runCatching { KbApi.dmSend(peerId, text) }
                                    .onSuccess {
                                        input = ""
                                        err = ""
                                        load(silent = true)
                                    }
                                    .onFailure { err = it.message ?: "发送失败" }
                                sending = false
                            }
                        },
                    ) { Text(if (sending) "…" else "发送", fontSize = 13.5.sp) }
                }
            }
        }
    }

    // 点击气泡后的操作菜单：复制 / 2分钟内撤回
    menuTarget?.let { m ->
        val mine = m.optLong("fromId", 0L) == me
        val kind = m.optString("kind", "TEXT")
        val canRecall = mine && kind != "RECALL" && canRecallDm(m.optString("createdAt"))
        AlertDialog(
            onDismissRequest = { menuTarget = null },
            title = { Text("消息操作", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (kind != "IMAGE") {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(foldDmEmoji(m.optString("content"))))
                                menuTarget = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("复制文本", modifier = Modifier.fillMaxWidth())
                        }
                    }
                    if (canRecall) {
                        TextButton(
                            onClick = {
                                menuTarget = null
                                recallTarget = m
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("撤回消息", color = KbRed, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { menuTarget = null }) { Text("关闭") } },
        )
    }

    recallTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { recallTarget = null },
            title = { Text("撤回消息") },
            text = { Text("撤回后双方都将不再显示此消息，确定撤回？") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching { KbApi.dmRecall(m.optLong("id", 0)) }
                            .onFailure { err = it.message ?: "撤回失败" }
                        recallTarget = null
                        load(silent = true)
                    }
                }) { Text("撤回", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { recallTarget = null }) { Text("取消") } },
        )
    }
}
