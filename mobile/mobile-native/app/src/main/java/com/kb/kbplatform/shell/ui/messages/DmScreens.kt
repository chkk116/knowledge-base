/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.messages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import coil.compose.AsyncImage
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.ui.common.KbAvatarContent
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.ImageDecode
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Image
import androidx.core.content.FileProvider
import android.graphics.Bitmap
import java.io.File
import com.kb.kbplatform.shell.ui.common.KbBitmapLightbox
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.misc.L2
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * 私信（对标 Web 端 /dm）：会话列表 + 单会话聊天。
 *
 * 后端口径（DmController）：
 *   会话按 peer 聚合（`lastMessage/lastAt/unread`），未互关时有条数限制（`quota.remaining`）；
 *   消息按 id 游标分页（`beforeId` 向上翻），撤回仅限自己 2 分钟内的消息。
 * 图片私信走 `/dm/attachment`（私有目录 + 需要登录校验），本屏先只做文本，图片入口留给 Web。
 */

private val DM_EMOJI_RE = Regex("""\[\[(e|t):([A-Za-z0-9_-]+)]]""")
private fun twemojiCodeToUnicode(code: String): String = runCatching {
    val sb = StringBuilder()
    code.split('-').forEach { hex ->
        val cp = hex.toIntOrNull(16) ?: return@runCatching "[表情]"
        sb.append(Character.toChars(cp))
    }
    sb.toString().ifBlank { "[表情]" }
}.getOrDefault("[表情]")

private fun foldDmEmoji(s: String): String = DM_EMOJI_RE.replace(s) { m ->
    if (m.groupValues[1] == "t") twemojiCodeToUnicode(m.groupValues[2]) else "[表情]"
}

private val DM_AVATAR_PALETTE = listOf(
    Color(0xFF2563EB), Color(0xFF0891B2), Color(0xFF059669),
    Color(0xFFD97706), Color(0xFF7C3AED), Color(0xFFDB2777),
)

private fun dmAvatarFullUrl(raw: String): String {
    val a = raw.trim().takeIf { it.isNotEmpty() && it != "null" } ?: return ""
    return if (a.startsWith("http", ignoreCase = true)) a
        else AppConfig.effectiveBaseUrl.trimEnd('/') + "/" + a.trimStart('/')
}

@Composable
private fun DmAvatar(name: String, id: Long, size: Dp = 38.dp, avatarUrl: String = "") {
    val tint = DM_AVATAR_PALETTE[(abs(id) % DM_AVATAR_PALETTE.size).toInt()]
    Box(
        Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        val resolvedAvatar = remember(avatarUrl) { dmAvatarFullUrl(avatarUrl) }
        if (resolvedAvatar.isNotBlank()) {
            KbAvatarContent(
                url = resolvedAvatar,
                fallbackText = name.ifBlank { "?" },
                fontSize = (size.value * 0.42f).sp,
                tint = tint,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                name.ifBlank { "?" }.take(1).uppercase(),
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Bold,
                color = tint,
            )
        }
    }
}

@Composable
private fun DmRichTextMobile(raw: String, color: Color) {
    val matches = remember(raw) { DM_EMOJI_RE.findAll(raw).toList() }
    if (matches.isEmpty()) {
        Text(raw, fontSize = 14.sp, lineHeight = 21.sp, color = color)
        return
    }
    val base = AppConfig.effectiveBaseUrl.trimEnd('/')
    val customIds = remember(matches) {
        matches.filter { it.groupValues[1] == "e" }.map { it.groupValues[2] }.distinct()
    }
    val annotated = remember(raw) {
        buildAnnotatedString {
            var cursor = 0
            for (m in DM_EMOJI_RE.findAll(raw)) {
                if (m.range.first > cursor) append(raw.substring(cursor, m.range.first))
                val kind = m.groupValues[1]
                val id = m.groupValues[2]
                if (kind == "t") append(twemojiCodeToUnicode(id))
                else appendInlineContent("e:$id", "[表情]")
                cursor = m.range.last + 1
            }
            if (cursor < raw.length) append(raw.substring(cursor))
        }
    }
    val inlineMap = remember(customIds, base) {
        customIds.associate { id ->
            "e:$id" to InlineTextContent(
                Placeholder(width = 22.sp, height = 22.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)
            ) {
                AsyncImage(
                    model = "$base/emojis/$id.png",
                    contentDescription = "表情",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
    Text(text = annotated, inlineContent = inlineMap, fontSize = 14.sp, lineHeight = 22.sp, color = color)
}

private fun dmDayKey(raw: String): String = raw.take(10)

private fun dmDayLabel(raw: String): String {
    val key = raw.take(10)
    if (key.length < 10) return ""
    return runCatching {
        val parts = key.split('-')
        if (parts.size != 3) return@runCatching key
        val m = parts[1].toInt()
        val d = parts[2].toInt()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val todayKey = fmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterdayKey = fmt.format(cal.time)
        when (key) {
            todayKey -> "今天"
            yesterdayKey -> "昨天"
            else -> "${m}月${d}日"
        }
    }.getOrDefault(key)
}

/** 判断消息是否仍在 2 分钟可撤回窗口内（minSdk 24 兼容，禁用 java.time.*） */
private fun canRecallDm(createdAt: String): Boolean {
    if (createdAt.isBlank()) return false
    val s = createdAt.trim()
    val millis = runCatching {
        if (s.endsWith("Z")) {
            val base = s.removeSuffix("Z").substringBefore('.').replace(' ', 'T').take(19)
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(base)?.time
        } else {
            val base = s.replace(' ', 'T').take(19)
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(base)?.time
        }
    }.getOrNull() ?: return false
    return System.currentTimeMillis() - millis < 2 * 60 * 1000L
}

// ============ 会话列表 ============

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DmListScreen(onBack: () -> Unit, openChat: (Long, String, String) -> Unit) {
    val scope = rememberCoroutineScope()
    var archived by remember { mutableStateOf(false) }
    var loadedArchived by remember { mutableStateOf<Boolean?>(null) }
    var kw by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var state by remember { mutableStateOf(L2.Loading) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshed by remember { mutableStateOf(0) }
    var actionTarget by remember { mutableStateOf<JSONObject?>(null) }
    var confirmDelete by remember { mutableStateOf<JSONObject?>(null) }
    var newDmOpen by remember { mutableStateOf(false) }
    var newDmKw by remember { mutableStateOf("") }
    var newDmUsers by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var newDmLoading by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun load(userRefresh: Boolean = false) {
        val tabChanged = loadedArchived != archived
        if (tabChanged) {
            items = emptyList()
            loadedArchived = archived
        }
        if (userRefresh) {
            refreshing = true
        } else if (items.isEmpty()) {
            state = L2.Loading
        }
        msg = ""
        scope.launch {
            try {
                items = KbApi.dmConversations(archived).objects()
                state = if (items.isEmpty()) L2.Empty else L2.Ok
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                msg = e.message ?: "加载失败"
                if (items.isEmpty()) state = L2.Empty
            } finally {
                refreshing = false
            }
        }
    }
    LaunchedEffect(archived, refreshed) { load(userRefresh = false) }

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
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { load(userRefresh = true) },
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when (state) {
                L2.Loading -> KbLoading()
                L2.Empty -> if (msg.isNotEmpty()) {
                    KbError("私信加载失败：$msg", onRetry = { load(userRefresh = false) })
                } else KbEmpty(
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
                                    onClick = { openChat(peerId, peerName, c.optString("avatar")) },
                                    onLongClick = { if (peerId > 0) actionTarget = c },
                                ),
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    DmAvatar(peerName, peerId, size = 40.dp, avatarUrl = c.optString("avatar"))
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
                                            val rawLast = c.optString("lastMessage")
                                            val previewLast = if (rawLast.startsWith("dm:")) "[图片]"
                                                else foldDmEmoji(rawLast).replace("\n", " ")
                                            Text(
                                                (if (c.optBoolean("lastFromMe", false)) "我：" else "") + previewLast,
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
                        runCatching { KbApi.dmDeleteConv(c.optLong("peerId", 0)) }
                            .onSuccess { refreshed++ }
                            .onFailure { msg = it.message ?: "删除失败" }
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
                                            if (uid > 0) openChat(uid, uname, u.optString("avatar"))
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DmChatScreen(peerId: Long, peerName: String, initialAvatar: String = "", onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val meInfo = TokenStore.info.value
    val me = meInfo?.optLong("id", 0L) ?: 0L
    val myName = meInfo?.optString("displayName").orEmpty().ifBlank { TokenStore.username.value.ifBlank { "我" } }
    val myAvatar = meInfo?.optString("avatar").orEmpty()
    var peerAvatar by remember(peerId, initialAvatar) { mutableStateOf(dmAvatarFullUrl(initialAvatar)) }
    LaunchedEffect(peerId, initialAvatar) {
        // 列表/选人已把头像经路由传入时直接用；为空（对方未设头像或从名片页进入）再查一次名片兜底
        if (initialAvatar.isNotBlank() && initialAvatar != "null") return@LaunchedEffect
        try {
            val avatar = KbApi.userCard(peerId).optString("avatar")
            if (avatar.isNotBlank() && avatar != "null") peerAvatar = avatar
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            // 头像兜底失败保留字母头像
        }
    }
    var msgs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<JSONObject?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQ by remember { mutableStateOf("") }
    var searchCursor by remember { mutableStateOf(0) }
    var sending by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf(L2.Loading) }
    var quotaText by remember { mutableStateOf("") }
    var inputBlocked by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    var menuTarget by remember { mutableStateOf<JSONObject?>(null) }
    var selectTextTarget by remember { mutableStateOf<String?>(null) }
    var recallTarget by remember { mutableStateOf<JSONObject?>(null) }
    val listState = rememberLazyListState()
    val ctx = LocalContext.current
    // 已在手机上展示的私信图片（msgId → Bitmap）；鉴权图片只能带 token 拉字节，不能直接给 Coil URL
    var imageMap by remember { mutableStateOf<Map<Long, Bitmap>>(emptyMap()) }
    var loadingImgIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var failedImgIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var previewImg by remember { mutableStateOf<Bitmap?>(null) }
    var sendingImage by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    var savingOrSharing by remember { mutableStateOf(false) }

    fun runImageAction(bmp: Bitmap, save: Boolean, onBefore: (() -> Unit)? = null) {
        if (savingOrSharing) return
        onBefore?.invoke()
        savingOrSharing = true
        scope.launch {
            try {
                if (save) saveDmImage(ctx, bmp) else shareDmImage(ctx, bmp)
            } finally {
                savingOrSharing = false
            }
        }
    }

    fun load(silent: Boolean = false) {
        if (!silent) state = L2.Loading
        err = ""
        scope.launch {
            try {
                msgs = KbApi.dmHistory(peerId).objects()
                state = if (msgs.isEmpty()) L2.Empty else L2.Ok
                hasMore = msgs.size >= 30
                coroutineScope {
                    val markJob = async { runCatching { KbApi.dmMarkRead(peerId) } }
                    val quotaJob = async { runCatching { KbApi.dmQuota(peerId) }.getOrNull() }
                    quotaJob.await()?.let { q ->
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
                    markJob.await()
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

    // 统一处理「本地图片 Uri → 压缩 → 上传 → 发送 IMAGE」，解码与压缩放 IO 线程防大图卡顿/ANR，临时文件必清理
    fun sendImageUri(uri: android.net.Uri?, sourceFile: java.io.File? = null) {
        if (uri == null || sendingImage) return
        sendingImage = true
        err = ""
        scope.launch {
            var tmp: File? = null
            try {
                val fileToUpload = withContext(Dispatchers.IO) {
                    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                        ImageDecode.decodeScaled(it, ctx.cacheDir, 1600)
                    } ?: throw IllegalStateException("图片读取失败（可能格式不支持）")
                    val f = File(ctx.cacheDir, "dm_up_${System.currentTimeMillis()}.jpg")
                    try {
                        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                    f
                }
                tmp = fileToUpload
                val up = KbApi.dmUploadAttachment(fileToUpload, "image/jpeg")
                val ref = up.optString("ref")
                if (ref.trim().isEmpty()) throw IllegalStateException("上传失败")
                KbApi.dmSend(peerId, ref, kind = "IMAGE")
                load(silent = true)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                err = e.message ?: "发送图片失败"
            } finally {
                tmp?.let { runCatching { it.delete() } }
                sourceFile?.let { runCatching { it.delete() } }   // 拍照原图用完即删，别在 cache 里堆积
                sendingImage = false
            }
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        sendImageUri(uri)
    }

    // 拍照：写 FileProvider 的 cache/web_capture，交给系统相机 App（不自己开 Camera API）
    var pendingCameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingCameraFile by remember { mutableStateOf<java.io.File?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = pendingCameraUri
        val camFile = pendingCameraFile
        pendingCameraUri = null
        pendingCameraFile = null
        if (ok) sendImageUri(u, camFile) else camFile?.let { runCatching { it.delete() } }
    }
    fun launchCamera() {
        runCatching {
            val dir = File(ctx.cacheDir, "web_capture").apply { mkdirs() }
            val f = File(dir, "dm_cam_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = f
            val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            pendingCameraUri = u
            takePicture.launch(u)
        }.onFailure { err = "无法启动相机：" + (it.message ?: "") }
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) err = "没有相机权限，无法拍照" else launchCamera()
    }

    fun startCamera() {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            ctx, android.Manifest.permission.CAMERA,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) launchCamera() else askCamera.launch(android.Manifest.permission.CAMERA)
    }
    // 新消息到来自动滚到底（列表是升序，末条即最新）
    // 只在「来了新消息」时滚到底；按 msgs.size 会让 loadMore 翻更早消息时也被拽回底部
    val newestId = msgs.lastOrNull()?.optLong("id", -1L) ?: -1L
    LaunchedEffect(newestId) {
        if (msgs.isNotEmpty()) runCatching { listState.animateScrollToItem(msgs.size - 1) }
    }

    fun fetchImage(id: Long, ref: String) {
        if (id <= 0L || imageMap.containsKey(id) || id in loadingImgIds) return
        loadingImgIds = loadingImgIds + id
        failedImgIds = failedImgIds - id
        scope.launch {
            try {
                val bytes = KbApi.dmAttachment(ref)
                val bmp = withContext(Dispatchers.IO) { ImageDecode.decodeScaled(bytes, 1400) }
                if (bmp != null) imageMap = putBoundedImage(imageMap, id, bmp)
                else failedImgIds = failedImgIds + id
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                failedImgIds = failedImgIds + id
            } finally {
                loadingImgIds = loadingImgIds - id
            }
        }
    }

    // 图片消息按需拉取（带登录态；后端只允许会话双方读；去重在途请求并支持失败点击重试）
    LaunchedEffect(msgs) {
        msgs.forEach { m ->
            if (m.optString("kind") != "IMAGE") return@forEach
            val id = m.optLong("id", 0)
            if (id <= 0L || imageMap.containsKey(id) || id in loadingImgIds || id in failedImgIds) return@forEach
            fetchImage(id, m.optString("content"))
        }
    }

    fun loadMore() {
        if (loadingMore || !hasMore || msgs.isEmpty()) return
        val oldest = msgs.firstOrNull()?.optLong("id", 0) ?: return
        loadingMore = true
        scope.launch {
            try {
                val older = KbApi.dmHistory(peerId, beforeId = oldest).objects()
                if (older.isEmpty()) hasMore = false
                else {
                    val known = msgs.map { it.optLong("id", 0) }.toSet()
                    msgs = older.filter { it.optLong("id", 0) !in known } + msgs
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Exception) {
                // 加载更早消息失败保持现状，不打断当前聊天
            }
            loadingMore = false
        }
    }

    val matchIndices = remember(msgs, searchOpen, searchQ) {
        val kw = searchQ.trim()
        if (!searchOpen || kw.isEmpty()) emptyList()
        else msgs.mapIndexedNotNull { idx, m ->
            val kind = m.optString("kind", "TEXT")
            if (kind != "RECALL" && kind != "IMAGE" && foldDmEmoji(m.optString("content")).contains(kw, ignoreCase = true)) idx else null
        }
    }
    val safeSearchCursor = if (matchIndices.isEmpty()) 0 else searchCursor.coerceIn(0, matchIndices.lastIndex)
    val activeMatchId = matchIndices.getOrNull(safeSearchCursor)?.let { msgs.getOrNull(it)?.optLong("id", -1L) }
    // 仅在新一轮搜索（打开查找或关键词变化）时跳到最新匹配；收发消息/翻页只收敛游标，不拽动列表
    LaunchedEffect(searchOpen, searchQ) {
        if (matchIndices.isNotEmpty()) {
            searchCursor = matchIndices.lastIndex
            runCatching { listState.animateScrollToItem(matchIndices.last() + 1) }
        } else {
            searchCursor = 0
        }
    }
    LaunchedEffect(matchIndices.size) {
        if (searchCursor !in matchIndices.indices) {
            searchCursor = matchIndices.lastIndex.coerceAtLeast(0)
        }
    }
    val showJumpBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVis < total - 2
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(title = peerName.ifBlank { "私信" }, onBack = onBack, actions = {
            TextButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) searchQ = "" }) {
                Text(if (searchOpen) "关闭" else "查找", fontSize = 13.sp)
            }
            TextButton(onClick = { load(silent = true) }) { Text("刷新", fontSize = 13.sp) }
        })
        if (searchOpen) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = searchQ,
                    onValueChange = { searchQ = it },
                    placeholder = { Text("搜索聊天记录…", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                )
                if (searchQ.isNotBlank()) {
                    Text(
                        if (matchIndices.isEmpty()) "0" else "${safeSearchCursor + 1}/${matchIndices.size}",
                        fontSize = 11.5.sp,
                        color = if (matchIndices.isEmpty()) KbTextDim else KbBlue,
                    )
                    TextButton(
                        enabled = matchIndices.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        onClick = {
                            val next = if (searchCursor <= 0) matchIndices.lastIndex else searchCursor - 1
                            searchCursor = next
                            scope.launch { runCatching { listState.animateScrollToItem(matchIndices[next] + 1) } }
                        },
                    ) { Text("↑", fontSize = 14.sp) }
                    TextButton(
                        enabled = matchIndices.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        onClick = {
                            val next = if (searchCursor >= matchIndices.lastIndex) 0 else searchCursor + 1
                            searchCursor = next
                            scope.launch { runCatching { listState.animateScrollToItem(matchIndices[next] + 1) } }
                        },
                    ) { Text("↓", fontSize = 14.sp) }
                }
            }
        }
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
                            val isMatched = activeMatchId != null && activeMatchId == m.optLong("id", -2L)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isMatched) Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(KbBlue.copy(alpha = 0.08f))
                                            .padding(horizontal = 4.dp, vertical = 3.dp)
                                        else Modifier
                                    ),
                                horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                                verticalAlignment = Alignment.Top,
                            ) {
                                if (!mine) {
                                    DmAvatar(peerName.ifBlank { "?" }, peerId, size = 30.dp, avatarUrl = peerAvatar)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                                    val bubbleShape = if (mine) RoundedCornerShape(16.dp, 4.dp, 16.dp, 16.dp)
                                    else RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp)
                                    val replyId = m.optLong("replyId", 0L)
                                    val replyFrom = m.optLong("replyFrom", 0L)
                                    val replyText = m.optString("replyText")
                                    val hasReplyQuote = replyId > 0L && replyText.trim().isNotEmpty()
                                    val pureImage = kind == "IMAGE" && !hasReplyQuote
                                    Column(
                                        Modifier
                                            .widthIn(max = 264.dp)
                                            .clip(bubbleShape)
                                            .background(if (mine) KbBlue else MaterialTheme.colorScheme.surfaceVariant)
                                            .then(if (isMatched) Modifier.border(1.5.dp, Color(0xFFF59E0B), bubbleShape) else Modifier)
                                            .combinedClickable(
                                                onClick = { menuTarget = m },
                                                onLongClick = { menuTarget = m },
                                            )
                                            .padding(
                                                horizontal = if (pureImage) 4.dp else 12.dp,
                                                vertical = if (pureImage) 4.dp else 8.dp,
                                            ),
                                    ) {
                                        if (hasReplyQuote) {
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
                                        if (kind == "IMAGE") {
                                            val imgId = m.optLong("id", 0)
                                            val bmp = imageMap[imgId]
                                            val imgFailed = imgId in failedImgIds
                                            if (bmp != null) {
                                                Image(
                                                    bitmap = bmp.asImageBitmap(),
                                                    contentDescription = "图片消息",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .widthIn(max = 220.dp)
                                                        .heightIn(max = 280.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .combinedClickable(
                                                            onClick = { previewImg = bmp },
                                                            onLongClick = { menuTarget = m },
                                                        ),
                                                )
                                            } else {
                                                Box(
                                                    Modifier
                                                        .width(180.dp)
                                                        .height(120.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(
                                                            if (mine) Color.White.copy(alpha = 0.18f)
                                                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                                                        )
                                                        .combinedClickable(
                                                            onClick = {
                                                                if (imgFailed) fetchImage(imgId, m.optString("content"))
                                                                else menuTarget = m
                                                            },
                                                            onLongClick = { menuTarget = m },
                                                        ),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    if (imgFailed) {
                                                        Text(
                                                            "加载失败，点击重试", fontSize = 11.5.sp,
                                                            color = if (mine) Color.White.copy(alpha = 0.92f) else MaterialTheme.colorScheme.error,
                                                        )
                                                    } else {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        ) {
                                                            CircularProgressIndicator(
                                                                modifier = Modifier.size(14.dp),
                                                                strokeWidth = 2.dp,
                                                                color = if (mine) Color.White.copy(alpha = 0.85f) else KbBlue,
                                                            )
                                                            Text(
                                                                "图片加载中…", fontSize = 11.sp,
                                                                color = if (mine) Color.White.copy(alpha = 0.85f) else KbTextDim,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            DmRichTextMobile(
                                                raw = m.optString("content"),
                                                color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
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
                                if (mine) {
                                    Spacer(Modifier.width(8.dp))
                                    DmAvatar(myName, me, size = 30.dp, avatarUrl = myAvatar)
                                }
                            }
                        }
                    }
                }
            }
            if (showJumpBottom && state == L2.Ok) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 10.dp)
                        .clickable {
                            scope.launch {
                                if (msgs.isNotEmpty()) runCatching { listState.animateScrollToItem(msgs.size) }
                            }
                        }
                ) {
                    Text(
                        "↓ 回到底部",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = KbBlue,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                replyTarget?.let { rt ->
                    val rtMine = rt.optLong("fromId", 0L) == me
                    val rtKind = rt.optString("kind", "TEXT")
                    Row(
                        Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "引用 ${if (rtMine) "我" else peerName.ifBlank { "对方" }}：" +
                                (if (rtKind == "IMAGE") "[图片]" else foldDmEmoji(rt.optString("content")).replace("\n", " ")),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { replyTarget = null },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        ) { Text("取消", fontSize = 11.5.sp) }
                    }
                }
                Row(
                    Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    IconButton(
                        enabled = !inputBlocked && !sendingImage,
                        onClick = { attachMenu = true },
                    ) {
                        if (sendingImage) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = KbBlue)
                        } else {
                            Icon(
                                Icons.Filled.Image,
                                contentDescription = "发送图片",
                                tint = if (inputBlocked) KbTextDim else KbBlue,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        enabled = !inputBlocked,
                        placeholder = { Text(if (inputBlocked) "当前不可发送消息" else "发消息…", fontSize = 14.sp) },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KbBlue,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            disabledBorderColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(
                        enabled = input.isNotBlank() && !sending && !inputBlocked,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = KbBlue, contentColor = Color.White,
                        ),
                        onClick = {
                            if (sending) return@FilledIconButton
                            val text = input.trim()
                            if (text.isEmpty()) return@FilledIconButton
                            val replyId = replyTarget?.optLong("id", 0L)?.takeIf { it > 0L }
                            sending = true
                            scope.launch {
                                try {
                                    KbApi.dmSend(peerId, text, replyId = replyId)
                                    input = ""
                                    replyTarget = null
                                    err = ""
                                    load(silent = true)
                                } catch (ce: kotlinx.coroutines.CancellationException) {
                                    throw ce
                                } catch (e: Exception) {
                                    err = e.message ?: "发送失败"
                                } finally {
                                    sending = false
                                }
                            }
                        },
                    ) {
                        if (sending) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "发送",
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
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
                    TextButton(
                        onClick = {
                            replyTarget = m
                            menuTarget = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("引用回复", modifier = Modifier.fillMaxWidth())
                    }
                    if (kind != "IMAGE") {
                        val plain = foldDmEmoji(m.optString("content"))
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(plain))
                                android.widget.Toast.makeText(ctx, "已复制", android.widget.Toast.LENGTH_SHORT).show()
                                menuTarget = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("复制全文", modifier = Modifier.fillMaxWidth())
                        }
                        if (plain.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    menuTarget = null
                                    selectTextTarget = plain
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("自由选词复制", modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    if (kind == "IMAGE") {
                        val bmp = imageMap[m.optLong("id", 0)]
                        if (bmp != null) {
                            TextButton(
                                enabled = !savingOrSharing,
                                onClick = { runImageAction(bmp, save = false) { menuTarget = null } },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("分享图片", modifier = Modifier.fillMaxWidth())
                            }
                            TextButton(
                                enabled = !savingOrSharing,
                                onClick = { runImageAction(bmp, save = true) { menuTarget = null } },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("保存到相册", modifier = Modifier.fillMaxWidth())
                            }
                        } else if (!canRecall) {
                            Text("图片尚未加载完成", fontSize = 12.sp, color = KbTextDim,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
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

    selectTextTarget?.let { txt ->
        AlertDialog(
            onDismissRequest = { selectTextTarget = null },
            title = { Text("长按拖动选择文字", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                SelectionContainer {
                    Text(
                        txt,
                        fontSize = 14.5.sp,
                        lineHeight = 22.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(txt))
                    android.widget.Toast.makeText(ctx, "已复制全文", android.widget.Toast.LENGTH_SHORT).show()
                    selectTextTarget = null
                }) { Text("复制全部") }
            },
            dismissButton = { TextButton(onClick = { selectTextTarget = null }) { Text("关闭") } },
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

    // 图片来源：相册 / 拍照
    if (attachMenu) {
        AlertDialog(
            onDismissRequest = { attachMenu = false },
            title = { Text("发送图片") },
            text = {
                Column {
                    TextButton(
                        onClick = {
                            attachMenu = false
                            pickImage.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("从相册选择", modifier = Modifier.fillMaxWidth()) }
                    TextButton(
                        onClick = { attachMenu = false; startCamera() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("拍照", modifier = Modifier.fillMaxWidth()) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { attachMenu = false }) { Text("取消") } },
        )
    }

    // 图片预览：全屏可双指/双击缩放，支持分享到系统其它 App（微信/相册等）或保存到相册
    previewImg?.let { bmp ->
        KbBitmapLightbox(
            bitmap = bmp,
            busy = savingOrSharing,
            onShare = { runImageAction(bmp, save = false) },
            onSave = { runImageAction(bmp, save = true) },
            onDismiss = { previewImg = null },
        )
    }
}

/** 系统分享私信图片：在 IO 线程写 cache/web_capture，主线程唤起系统分享面板（失败有 Toast 提示）。 */
private suspend fun shareDmImage(ctx: android.content.Context, bmp: Bitmap) {
    val result = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(ctx.cacheDir, "web_capture").apply { mkdirs() }
            val f = File(dir, "dm_${System.currentTimeMillis()}.jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        }
    }
    result.onSuccess { uri ->
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("image/jpeg")
            .putExtra(android.content.Intent.EXTRA_STREAM, uri)
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching {
            ctx.startActivity(android.content.Intent.createChooser(intent, "分享图片"))
        }.onFailure {
            android.widget.Toast.makeText(ctx, "分享失败：" + (it.message ?: ""), android.widget.Toast.LENGTH_SHORT).show()
        }
    }.onFailure {
        android.widget.Toast.makeText(ctx, "准备图片失败：" + (it.message ?: ""), android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** 图片位图缓存有上限：每张解码后可达数 MB，无界 remember 会在长会话里把内存吃满 */
private fun putBoundedImage(
    map: Map<Long, android.graphics.Bitmap>,
    id: Long,
    bmp: android.graphics.Bitmap,
    max: Int = 20,
): Map<Long, android.graphics.Bitmap> {
    val m = map.toMutableMap()
    if (id !in m && m.size >= max) m.remove(m.keys.first())
    m[id] = bmp
    return m
}

/** 保存到相册：在 IO 线程写 MediaStore / Pictures，主线程提示结果。 */
private suspend fun saveDmImage(ctx: android.content.Context, bmp: Bitmap) {
    val name = "kb_dm_${System.currentTimeMillis()}.jpg"
    val result = withContext(Dispatchers.IO) {
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/知识库")
                }
                val uri = ctx.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("无法创建相册条目")
                ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    ?: throw IllegalStateException("无法写入相册")
            } else {
                val dir = File(ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES), "知识库")
                    .apply { mkdirs() }
                File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            }
        }
    }
    result.onSuccess {
        // API<29 只能写应用私有 Pictures 目录，系统相册看不到，别误报「已保存到相册」
        val msg = if (android.os.Build.VERSION.SDK_INT >= 29) "已保存到相册" else "已保存到应用图片目录（系统相册不可见）"
        android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
    }.onFailure {
        android.widget.Toast.makeText(ctx, "保存失败：" + (it.message ?: ""), android.widget.Toast.LENGTH_SHORT).show()
    }
}
