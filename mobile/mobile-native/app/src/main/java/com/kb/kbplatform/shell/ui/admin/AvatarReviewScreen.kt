/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbAvatarContent
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 头像审核（AVATAR_REVIEW）。
 *
 * 业务背景（对齐 AdminAvatarController）：用户在「个人资料」换头像后，新图只是挂到
 * avatarPending，展示侧只读 avatar 字段 —— 也就是**未过审的新头像对外零暴露**。
 * 管理员在这里左右对比「当前生效 → 待审新图」，通过则转正，驳回则丢弃待审、原头像不动。
 *
 * 移动端价值：这类审核频次高、单条决策轻，适合手机上随手处理；表单/批量仍回 Web。
 */
@Composable
fun AdminAvatarReviewScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var busyId by remember { mutableLongStateOf(-1L) }
    var rejectTarget by remember { mutableStateOf<JSONObject?>(null) }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }

    fun load() {
        loading = true
        error = ""
        scope.launch {
            try {
                list = KbApi.adminPendingAvatars().objects()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "头像审核", onBack = onBack)
        if (msg.isNotEmpty()) {
            Text(msg, fontSize = 12.sp, color = if (msgErr) KbRed else KbGreen,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        when {
            loading -> KbSkeletonPage(count = 5)
            error.isNotEmpty() -> CenterHint(error)
            list.isEmpty() -> CenterHint("没有待审核的头像 🎉")
            else -> LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text("共 ${list.size} 位用户待审；通过后新头像立即对外生效，驳回则保留原头像",
                        fontSize = 12.sp, color = KbTextDim)
                }
                itemsIndexed(list, key = { i, u ->
                    u.optLong("id", -1L).let { if (it == -1L) "av-$i" else it }
                }) { i, u ->
                    // 没有 id 的条目没有可操作对象：用 0 会去请求 /avatars/0，还会把所有卡片一起禁用
                    val id = u.optLong("id", 0)
                    if (id <= 0L) {
                        KbCard { Text("这条数据缺少 id，已跳过", fontSize = 12.sp, color = KbTextDim,
                            modifier = Modifier.padding(12.dp)) }
                        return@itemsIndexed
                    }
                    KbCard(
                        modifier = Modifier.kbItemEnter(i),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AvatarSlot(
                                    url = u.str("avatar"),
                                    label = "当前",
                                    name = u.str("displayName").ifBlank { u.str("username") },
                                    strong = false
                                )
                                Text("›", fontSize = 20.sp, color = KbTextDim,
                                    modifier = Modifier.padding(horizontal = 10.dp))
                                AvatarSlot(
                                    url = u.str("avatarPending"),
                                    label = "待审",
                                    name = u.str("displayName").ifBlank { u.str("username") },
                                    strong = true
                                )
                                Spacer(Modifier.weight(1f))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        u.str("displayName").ifBlank { u.str("username") },
                                        fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    Text("@" + u.str("username"), fontSize = 11.sp, color = KbTextDim)
                                }
                            }
                            Row(
                                Modifier.padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        busyId = id
                                        scope.launch {
                                            // 别用 runCatching：它连 CancellationException 一起吞，
                                            // 也会把服务端的「该用户没有待审头像」这类关键文案变成一句空话
                                            try {
                                                KbApi.adminApproveAvatar(id)
                                                list = list.filter { it.optLong("id", 0) != id }
                                                msg = "已通过一位用户的新头像"; msgErr = false
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                msg = "通过失败：" + (e.message ?: "请重试"); msgErr = true
                                            } finally {
                                                busyId = -1L
                                            }
                                        }
                                    },
                                    enabled = busyId != id
                                ) { Text(if (busyId == id) "处理中…" else "通过", fontSize = 12.sp) }
                                OutlinedButton(
                                    onClick = { rejectTarget = u },
                                    enabled = busyId != id
                                ) { Text("驳回", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }
    }

    rejectTarget?.let { u ->
        val name = u.str("displayName").ifBlank { u.str("username") }
        AlertDialog(
            onDismissRequest = { rejectTarget = null },
            title = { Text("驳回该头像？") },
            text = {
                Text("将丢弃「$name」提交的新头像，原头像保持不变，并通知本人。此操作不可撤销。",
                    fontSize = 13.sp)
            },
            confirmButton = {
                Button(onClick = {
                    val id = u.optLong("id", 0)
                    rejectTarget = null
                    busyId = id
                    scope.launch {
                        try {
                            KbApi.adminRejectAvatar(id)
                            list = list.filter { it.optLong("id", 0) != id }
                            msg = "已驳回一位用户的新头像"; msgErr = false
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            msg = "驳回失败：" + (e.message ?: "请重试"); msgErr = true
                        } finally {
                            busyId = -1L
                        }
                    }
                }) { Text("确认驳回") }
            },
            dismissButton = { TextButton(onClick = { rejectTarget = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun AvatarSlot(url: String, label: String, name: String, strong: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(if (strong) 56.dp else 44.dp)
                .clip(CircleShape)
                .background(if (strong) accent.copy(alpha = 0.14f) else KbTextDim.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            KbAvatarContent(
                url = url,
                fallbackText = name,
                fontSize = if (strong) 20.sp else 16.sp,
                tint = if (strong) accent else KbTextDim,
                modifier = Modifier.fillMaxSize()
            )
        }
        Text(label, fontSize = 10.5.sp, color = if (strong) accent else KbTextDim,
            modifier = Modifier.padding(top = 4.dp))
    }
}
