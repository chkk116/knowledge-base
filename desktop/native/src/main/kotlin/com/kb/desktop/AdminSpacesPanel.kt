package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 管理 → 空间申请：团队空间**创建申请**与**扩容申请**审批。
 *
 * 后端：`GET /api/admin/doc-shares/create-requests`、`/capacity-requests`（都只回 PENDING），
 * `POST .../{rid}/approve|reject`（驳回要 `{comment}`；扩容通过后服务端自动调整容量）。
 * 测试报告 N12/N16 说「后台共享文档管理/成员表空」——这里是申请审批这条真实可用的补位。
 */
@Composable
internal fun SpacesTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf("create") }   // create | capacity
    var creates by remember { mutableStateOf<List<SpaceCreateRequestItem>>(emptyList()) }
    var capacities by remember { mutableStateOf<List<SpaceCapacityRequestItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var rejectTarget by remember { mutableStateOf<Pair<String, Long>?>(null) }  // (kind, id)
    var confirmTarget by remember { mutableStateOf<Pair<String, Long>?>(null) }

    // 切换服务器/账号：申请列表与待审批目标都属于上一个会话，清掉后再拉（旧申请 id 不能带着批）
    LaunchedEffect(session.server, session.token) {
        creates = emptyList()
        capacities = emptyList()
        rejectTarget = null
        confirmTarget = null
        msg = ""
    }

    // 并发拉取创建申请与扩容申请，避免未点中「扩容申请」前角标永远显示 0，且切页零延迟
    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            coroutineScope {
                val cDef = async { api.spaceCreateRequests(session.token) }
                val capDef = async { api.spaceCapacityRequests(session.token) }
                creates = cDef.await()
                capacities = capDef.await()
            }
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun approve(k: String, id: Long) {
        scope.launch {
            try {
                if (k == "create") api.approveSpaceCreateRequest(session.token, id)
                else api.approveSpaceCapacityRequest(session.token, id)
                msg = if (k == "create") "已通过，空间已创建" else "已通过，容量已调整"
                tick++
            } catch (e: Exception) {
                e.rethrowCancel()
                msg = e.message ?: "操作失败"
            }
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            title = "空间申请",
            subtitle = "待审批创建 ${creates.size} 条 · 待审批扩容 ${capacities.size} 条",
            onRefresh = { tick++ },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SortChip("创建申请 (${creates.size})", sel = kind == "create") { kind = "create" }
            SortChip("扩容申请 (${capacities.size})", sel = kind == "capacity") { kind = "capacity" }
            Spacer(Modifier.weight(1f))
            if (msg.isNotEmpty()) {
                val ok = msg.startsWith("已")
                AdminChip(
                    msg,
                    if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2),
                    if (ok) Color(0xFF15803D) else AdminErrRed,
                )
            }
        }
        HorizontalDivider(color = KbBorder)

        val count = if (kind == "create") creates.size else capacities.size
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList() }
            err != null -> AdminError(err ?: "加载失败", { tick++ })
            count == 0 -> AdminHint(if (kind == "create") "没有待审批的创建申请" else "没有待审批的扩容申请")
            kind == "create" -> {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    items(creates, key = { it.id }) { r ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .widthIn(max = 960.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                val initial = r.applicantName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "申"
                                Box(
                                    Modifier.size(30.dp).clip(CircleShape).background(KbPrimary.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(initial, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = KbPrimary)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            r.requestedName.ifBlank { "未命名空间" },
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KbTextMain,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        AdminChip("创建申请", KbPrimary.copy(alpha = 0.1f), KbPrimary)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "申请人：${r.applicantName.ifBlank { "—" }} · ${fmtAdminTime(r.createdAt)}",
                                        fontSize = 11.sp,
                                        color = KbTextSub,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AdminButton("通过", primary = true) { confirmTarget = "create" to r.id }
                                    AdminButton("驳回", danger = true) { rejectTarget = "create" to r.id }
                                }
                            }
                            val details = listOfNotNull(
                                r.requestedDescription.takeIf { it.isNotBlank() }?.let { "描述：$it" },
                                r.requestedMembers.takeIf { it.isNotBlank() }?.let { "成员：$it" },
                                r.reason.takeIf { it.isNotBlank() }?.let { "理由：$it" },
                            )
                            if (details.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AdminRailBg)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    details.forEach { line ->
                                        Text(line, fontSize = 11.5.sp, color = KbTextSub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    items(capacities, key = { it.id }) { r ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .widthIn(max = 960.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                val initial = r.applicantName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "扩"
                                Box(
                                    Modifier.size(30.dp).clip(CircleShape).background(Color(0xFF0F766E).copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(initial, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F766E))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            r.shareName.ifBlank { "空间 ${r.shareId}" },
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KbTextMain,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        AdminChip(
                                            "${formatBytes(r.currentCapacity)} → ${formatBytes(r.requestedCapacity)}",
                                            Color(0xFFF0FDFA),
                                            Color(0xFF0F766E),
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "申请人：${r.applicantName.ifBlank { "—" }} · ${fmtAdminTime(r.createdAt)}",
                                        fontSize = 11.sp,
                                        color = KbTextSub,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AdminButton("通过", primary = true) { confirmTarget = "capacity" to r.id }
                                    AdminButton("驳回", danger = true) { rejectTarget = "capacity" to r.id }
                                }
                            }
                            if (r.reason.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AdminRailBg)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text("理由：${r.reason}", fontSize = 11.5.sp, color = KbTextSub, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmTarget?.let { (k, id) ->
        KbDialog(
            onDismissRequest = { confirmTarget = null },
            title = { Text(if (k == "create") "通过创建申请？" else "通过扩容申请？") },
            text = {
                Text(
                    if (k == "create") "通过后会立即创建团队空间，申请人成为所有者。"
                    else "通过后会立即把空间容量调整到申请值。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmTarget = null
                    approve(k, id)
                }) { Text("通过") }
            },
            dismissButton = { TextButton(onClick = { confirmTarget = null }) { Text("取消") } },
        )
    }

    rejectTarget?.let { (k, id) ->
        RejectDialog(
            onDismiss = { rejectTarget = null },
            onSubmit = { reason ->
                rejectTarget = null
                scope.launch {
                    try {
                        if (k == "create") api.rejectSpaceCreateRequest(session.token, id, reason)
                        else api.rejectSpaceCapacityRequest(session.token, id, reason)
                        msg = "已驳回"
                        tick++
                    } catch (e: Exception) {
                        e.rethrowCancel()
                        msg = e.message ?: "驳回失败"
                    }
                }
            },
        )
    }
}

@Composable
private fun RejectDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var reason by remember { mutableStateOf("") }
    KbDialog(
        onDismissRequest = onDismiss,
        title = { Text("驳回申请") },
        text = {
            Column {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(70.dp)
                        .background(Color.White, RoundedCornerShape(6.dp))
                        .border(1.dp, KbBorder, RoundedCornerShape(6.dp))
                        .padding(8.dp),
                ) {
                    if (reason.isEmpty()) {
                        Text("驳回理由（会记录给申请人）", fontSize = 11.sp, color = KbTextSub.copy(alpha = 0.7f))
                    }
                    BasicTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        textStyle = TextStyle(fontSize = 11.5.sp, color = KbTextMain),
                        cursorBrush = SolidColor(KbPrimary),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = reason.isNotBlank(), onClick = { onSubmit(reason.trim()) }) {
                Text("确认驳回", color = KbTileRose.second)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 容量展示：0 = 不限；否则按 KB/MB/GB 取合适单位（与 SpaceQuota 口径一致，字节）。 */
private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "不限"
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1) String.format(java.util.Locale.ROOT, "%.1f GB", gb)
    else String.format(java.util.Locale.ROOT, "%.0f MB", bytes.toDouble() / (1024.0 * 1024.0))
}