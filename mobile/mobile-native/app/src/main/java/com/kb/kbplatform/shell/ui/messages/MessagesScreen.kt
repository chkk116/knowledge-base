/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.messages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.AppSwrCache
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.NotificationRoute
import com.kb.kbplatform.shell.data.SseClient
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.common.kbPress
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 消息 Tab（2026-12-27 视觉与交互统一）：
 * - 对齐首页极简中性画布 + 细边框设计语言，去掉杂色渐变方砖；
 * - 点击通知同时标记已读并直达目标页面（`NotificationRoute.of(n)`：共享文档 / 文章 / 私信 / 徽章等）；
 * - 左滑标已读、右滑删除，手势流畅且静止态零背景透字。
 */
private data class MsgTabSnap(val items: List<JSONObject>, val dmUnread: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(openRoute: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val cachedMsg = remember { AppSwrCache.get<MsgTabSnap>("tab-messages") }
    var items by remember { mutableStateOf(cachedMsg?.items ?: emptyList()) }
    var loading by remember { mutableStateOf(cachedMsg == null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var refreshKey by remember { mutableIntStateOf(0) }
    var dmUnread by remember { mutableIntStateOf(cachedMsg?.dmUnread ?: 0) }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hairline = BorderStroke(0.65.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.72f))

    suspend fun load(userRefresh: Boolean = false) {
        if (userRefresh) refreshing = true
        loading = !userRefresh && items.isEmpty()
        error = ""
        try {
            coroutineScope {
                val listJob = async { KbApi.notifications().objects() }
                val unreadJob = async { runCatching { KbApi.unreadCount() }.getOrNull() }
                val dmJob = async { runCatching { KbApi.dmUnread() }.getOrDefault(0) }
                items = listJob.await()
                unreadJob.await()?.let { SseClient.setUnread(it) }
                dmUnread = dmJob.await()
                AppSwrCache.put("tab-messages", MsgTabSnap(items, dmUnread))
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (items.isEmpty()) error = e.message ?: "加载失败"
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) { load(false) }
    LaunchedEffect(Unit) { SseClient.events.collect { refreshKey++ } }
    LaunchedEffect(refreshKey) { if (refreshKey > 0) load(userRefresh = false) }

    fun markRead(id: Long) {
        val wasUnread = items.any { it.optLong("id", 0) == id && !it.optBoolean("read", true) }
        if (!wasUnread) return
        items = items.map {
            if (it.optLong("id", 0) == id) JSONObject(it.toString()).put("read", true) else it
        }
        AppSwrCache.put("tab-messages", MsgTabSnap(items, dmUnread))
        SseClient.decrementUnread()
        scope.launch { runCatching { KbApi.markNotificationRead(id) } }
    }

    fun deleteOne(id: Long) {
        val wasUnread = items.any { it.optLong("id", 0) == id && !it.optBoolean("read", true) }
        items = items.filter { it.optLong("id", 0) != id }
        AppSwrCache.put("tab-messages", MsgTabSnap(items, dmUnread))
        if (wasUnread) SseClient.decrementUnread()
        scope.launch {
            val r = runCatching { KbApi.deleteNotification(id) }
            if (r.isFailure) refreshKey++
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        com.kb.kbplatform.shell.ui.common.KbPageHeader(title = "消息") {
            IconButton(
                enabled = items.any { !it.optBoolean("read", true) },
                onClick = {
                    items = items.map { JSONObject(it.toString()).put("read", true) }
                    SseClient.setUnread(0)
                    scope.launch {
                        val r = runCatching { KbApi.markAllNotificationsRead() }
                        if (r.isFailure) refreshKey++
                    }
                }
            ) {
                Icon(Icons.Filled.Done, contentDescription = "全部已读")
            }
            IconButton(onClick = { refreshKey++ }) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新")
            }
        }

        // 私信 & 邮箱极简入口卡（中性白卡 + 细边 + 单色墨标）
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ChannelQuickCard(
                icon = Icons.AutoMirrored.Filled.Chat,
                title = "私信",
                subtitle = if (dmUnread > 0) "$dmUnread 条未读" else "团队私密对话",
                badge = if (dmUnread > 0) (if (dmUnread > 99) "99+" else "$dmUnread") else null,
                border = hairline,
                modifier = Modifier.weight(1f),
                onClick = { openRoute("dm") }
            )
            ChannelQuickCard(
                icon = Icons.Filled.Email,
                title = "邮箱",
                subtitle = "站内收发与草稿",
                badge = null,
                border = hairline,
                modifier = Modifier.weight(1f),
                onClick = { openRoute("mail") }
            )
        }

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { if (!refreshing) scope.launch { load(userRefresh = true) } },
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (loading && items.isEmpty()) {
                com.kb.kbplatform.shell.ui.common.KbSkeletonList(count = 6)
            } else if (error.isNotEmpty() && items.isEmpty()) {
                KbError(error, onRetry = { scope.launch { load(userRefresh = true) } })
            } else if (items.isEmpty()) {
                com.kb.kbplatform.shell.ui.common.KbEmpty("🔔", "暂无消息，有人 @ 你或审核进展会出现在这里")
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(items, key = { idx, n -> "noti_${n.optLong("id", 0)}_$idx" }) { _, n ->
                        val id = n.optLong("id", 0)
                        val read = n.optBoolean("read", true)
                        val targetRoute = remember(n) { NotificationRoute.of(n) }

                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { v ->
                                when (v) {
                                    SwipeToDismissBoxValue.StartToEnd -> deleteOne(id)
                                    SwipeToDismissBoxValue.EndToStart -> markRead(id)
                                    else -> Unit
                                }
                                false
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            modifier = Modifier.fillMaxWidth(),
                            enableDismissFromStartToEnd = true,
                            enableDismissFromEndToStart = !read,
                            backgroundContent = {
                                if (dismissState.dismissDirection != SwipeToDismissBoxValue.Settled) {
                                    val del = dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                                    Row(
                                        Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                if (del) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                            )
                                            .padding(horizontal = 18.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = if (del) Arrangement.Start else Arrangement.End
                                    ) {
                                        Icon(
                                            if (del) Icons.Filled.Delete else Icons.Filled.MarkEmailRead,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (del) "删除" else "标已读",
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = hairline,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (read) 0.68f else 1f)
                                    .clickable {
                                        if (!read) markRead(id)
                                        if (!targetRoute.isNullOrBlank()) openRoute(targetRoute)
                                    }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 15.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!read) {
                                        Box(
                                            Modifier
                                                .size(7.dp)
                                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                        )
                                        Spacer(Modifier.width(11.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                n.str("actor").ifBlank { "系统通知" },
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                formatDateTime(n.optString("createdAt")),
                                                fontSize = 11.sp,
                                                color = KbTextDim
                                            )
                                        }
                                        val summary = n.str("summary")
                                        if (summary.isNotEmpty()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                summary,
                                                fontSize = 13.sp,
                                                lineHeight = 19.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (!targetRoute.isNullOrBlank()) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(
                                            Icons.Filled.ChevronRight,
                                            contentDescription = "查看详情",
                                            tint = KbTextDim.copy(alpha = 0.7f),
                                            modifier = Modifier.size(17.dp)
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

@Composable
private fun ChannelQuickCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badge: String?,
    border: BorderStroke,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        modifier = modifier.kbPress(scaleDown = 0.98f, onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    subtitle,
                    fontSize = 11.5.sp,
                    color = if (badge != null) KbRed else KbTextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (badge != null) {
                Box(
                    Modifier
                        .background(KbRed, CircleShape)
                        .padding(horizontal = 6.dp, vertical = 1.5.dp)
                ) {
                    Text(badge, fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
