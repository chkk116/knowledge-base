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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 共享文档管理（内容与运营，2026-12-02）。
 *
 * 三个子区：
 *   1. 空间列表 `GET /api/admin/doc-shares?type=` + 设容量 `PUT /{id}/capacity {capacity}`（0=不限）+ 删除 `DELETE /{id}`
 *   2. 扩容审批 `GET/POST /api/admin/doc-shares/capacity-requests[/{id}/approve|reject]`
 *   3. 创建审批 `GET/POST /api/admin/doc-shares/create-requests[/{id}/approve|reject]`
 * 权限：查看需 SHARE_VIEW；设容量/审批/删除后端再校验（删除 SHARE_DELETE，审批 ADMIN）。
 */
private const val GB = 1024L * 1024L * 1024L

@Composable
internal fun DocShareTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val officeApi = remember(session) { ShareOfficeClient(session.server) }
    val scope = rememberCoroutineScope()

    var subtab by remember { mutableStateOf("spaces") }
    var spaceType by remember { mutableStateOf("TEAM") }
    var q by remember { mutableStateOf("") }
    var shares by remember { mutableStateOf<List<ApiClient.AdminShareItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var note by remember { mutableStateOf("") }

    var capReq by remember { mutableStateOf<List<SpaceCapacityRequestItem>>(emptyList()) }
    var createReq by remember { mutableStateOf<List<SpaceCreateRequestItem>>(emptyList()) }
    var reqLoading by remember { mutableStateOf(false) }

    // 容量弹窗
    var capTarget by remember { mutableStateOf<ApiClient.AdminShareItem?>(null) }
    var capGb by remember { mutableStateOf("0") }
    var capUsed by remember { mutableStateOf<Long?>(null) }
    var capSaving by remember { mutableStateOf(false) }
    // 空间安全属性弹窗
    var secTarget by remember { mutableStateOf<ApiClient.AdminShareItem?>(null) }
    var secNoCopy by remember { mutableStateOf(false) }
    var secNoCapture by remember { mutableStateOf(false) }
    var secWatermark by remember { mutableStateOf(false) }
    var secNoExport by remember { mutableStateOf(false) }
    var secSaving by remember { mutableStateOf(false) }
    // 删除确认
    var delTarget by remember { mutableStateOf<ApiClient.AdminShareItem?>(null) }
    var deleting by remember { mutableStateOf(false) }
    // 驳回弹窗（扩容/创建共用）
    var rejectCapId by remember { mutableStateOf<Long?>(null) }
    var rejectCreateId by remember { mutableStateOf<Long?>(null) }
    var rejectComment by remember { mutableStateOf("") }
    var rejecting by remember { mutableStateOf(false) }

    // 切换服务器/账号：清空旧空间、待审申请与打开的弹窗，避免跨账号误操作
    LaunchedEffect(session.server, session.token) {
        shares = emptyList()
        capReq = emptyList()
        createReq = emptyList()
        capTarget = null
        secTarget = null
        delTarget = null
        rejectCapId = null
        rejectCreateId = null
        note = ""
    }

    LaunchedEffect(session.server, session.token, spaceType, reload) {
        loading = true; err = null
        try {
            val (list, caps, creates) = coroutineScope {
                val listDef = async { api.adminListShares(session.token, spaceType) }
                val capDef = async { runCatching { api.spaceCapacityRequests(session.token) }.getOrNull() }
                val crDef = async { runCatching { api.spaceCreateRequests(session.token) }.getOrNull() }
                Triple(listDef.await(), capDef.await(), crDef.await())
            }
            shares = list
            if (caps != null) capReq = caps
            if (creates != null) createReq = creates
        } catch (e: Exception) {
            e.rethrowCancel(); err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun loadReqs() {
        if (reqLoading) return
        reqLoading = true
        scope.launch {
            try {
                val (caps, creates) = coroutineScope {
                    val capDef = async { api.spaceCapacityRequests(session.token) }
                    val crDef = async { api.spaceCreateRequests(session.token) }
                    capDef.await() to crDef.await()
                }
                capReq = caps
                createReq = creates
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "加载审批列表失败：" + (e.message ?: "")
            } finally { reqLoading = false }
        }
    }
    LaunchedEffect(session.server, session.token, subtab) { if (subtab != "spaces") loadReqs() }

    fun openSec(row: ApiClient.AdminShareItem) {
        secTarget = row
        secNoCopy = row.noCopy
        secNoCapture = row.noCapture
        secWatermark = row.watermark
        secNoExport = row.noExport
    }

    fun saveSec() {
        val t = secTarget ?: return
        if (secSaving) return
        secSaving = true
        scope.launch {
            try {
                officeApi.adminUpdateSpaceSecurity(
                    session.token,
                    t.id,
                    DocSecurityAttrs(secNoCopy, secNoCapture, secWatermark, secNoExport),
                )
                note = "已更新「${t.name}」安全属性"
                secTarget = null
                reload++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "保存安全属性失败：" + (e.message ?: "")
            } finally {
                secSaving = false
            }
        }
    }

    fun openCap(row: ApiClient.AdminShareItem) {
        capTarget = row
        // 必须锁 Locale：默认区域用逗号小数点时回填成 "2,0"，保存时 toDoubleOrNull 按 . 解析会直接报错
        capGb = if (row.capacity > 0) String.format(java.util.Locale.ROOT, "%.1f", row.capacity.toDouble() / GB) else "0"
        capUsed = null
        scope.launch {
            runCatching { api.spaceStorage(session.token, row.id) }.getOrNull()?.let { capUsed = it.used }
        }
    }

    fun saveCap() {
        val t = capTarget ?: return
        val gb = capGb.trim().toDoubleOrNull()
        if (gb == null || gb < 0) { note = "容量需为不小于 0 的数字"; return }
        // 上界兜一下：Math.round(gb * GB) 对超大值会饱和成 Long.MAX_VALUE，
        // 后端 update 也不校验，等于把「无限配额」写进库
        if (gb > 4096) { note = "容量上限最多 4096 GB（0 = 不限）"; return }
        if (capSaving) return
        capSaving = true
        scope.launch {
            try {
                api.adminSetShareCapacity(session.token, t.id, Math.round(gb * GB))
                note = if (gb > 0) "已设置空间容量" else "已取消空间容量上限"
                capTarget = null; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "设置失败：" + (e.message ?: "") } finally { capSaving = false }
        }
    }

    fun doDelete() {
        val t = delTarget ?: return
        if (deleting) return
        deleting = true
        scope.launch {
            try {
                api.adminDeleteShare(session.token, t.id)
                note = "已删除「${t.name}」"; delTarget = null; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "删除失败：" + (e.message ?: "") } finally { deleting = false }
        }
    }

    fun approveCap(id: Long) {
        scope.launch {
            try { api.approveSpaceCapacityRequest(session.token, id); note = "已批准并生效"; loadReqs() }
            catch (e: Exception) { e.rethrowCancel(); note = "审批失败：" + (e.message ?: "") }
        }
    }
    fun approveCreate(id: Long) {
        scope.launch {
            try { api.approveSpaceCreateRequest(session.token, id); note = "已批准并创建"; loadReqs() }
            catch (e: Exception) { e.rethrowCancel(); note = "审批失败：" + (e.message ?: "") }
        }
    }
    fun doReject() {
        val capId = rejectCapId; val crId = rejectCreateId
        if (rejecting) return
        rejecting = true
        scope.launch {
            try {
                if (capId != null) api.rejectSpaceCapacityRequest(session.token, capId, rejectComment.trim())
                if (crId != null) api.rejectSpaceCreateRequest(session.token, crId, rejectComment.trim())
                note = "已驳回"
                rejectCapId = null; rejectCreateId = null; rejectComment = ""
                loadReqs()
            } catch (e: Exception) { e.rethrowCancel(); note = "驳回失败：" + (e.message ?: "") } finally { rejecting = false }
        }
    }

    fun fmtSize(n: Long?): String = when {
        n == null -> "—"
        n == 0L -> "不限"
        else -> String.format(java.util.Locale.ROOT, "%.1f GB", n.toDouble() / GB)
    }

    /** 已用字节：0 就是 0，不能走 fmtSize（那里 0 = 不限，是配额语义） */
    fun fmtUsed(n: Long?): String = when {
        n == null -> "—"
        n < 1024L * 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.0f MB", n.toDouble() / (1024 * 1024))
        else -> String.format(java.util.Locale.ROOT, "%.1f GB", n.toDouble() / GB)
    }

    fun fmtTime(s: String): String = if (s.length >= 16) s.substring(0, 10) + " " + s.substring(11, 16) else s.ifBlank { "—" }

    val shownShares = remember(shares, q) {
        val kw = q.trim()
        if (kw.isEmpty()) shares
        else shares.filter {
            it.name.contains(kw, ignoreCase = true) ||
                it.ownerName.contains(kw, ignoreCase = true) ||
                it.description.contains(kw, ignoreCase = true)
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            "共享文档管理",
            "共 ${shares.size} 个空间 · 待批扩容 ${capReq.size} · 待批创建 ${createReq.size}",
            onRefresh = { reload++; if (subtab != "spaces") loadReqs() },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SortChip("空间列表 (${shares.size})", subtab == "spaces") { subtab = "spaces" }
            SortChip("扩容审批" + if (capReq.isNotEmpty()) " (${capReq.size})" else "", subtab == "approval") { subtab = "approval" }
            SortChip("创建审批" + if (createReq.isNotEmpty()) " (${createReq.size})" else "", subtab == "createApproval") { subtab = "createApproval" }
            Spacer(Modifier.weight(1f))
            if (note.isNotEmpty()) {
                val ok = note.startsWith("已")
                AdminChip(
                    note,
                    if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2),
                    if (ok) Color(0xFF15803D) else AdminErrRed,
                )
            }
        }
        HorizontalDivider(color = KbBorder)

        when (subtab) {
            "spaces" -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SearchBox(q, { q = it }, Modifier.width(240.dp), "搜索空间名称 / 所有者")
                    SortChip("团队空间", spaceType == "TEAM") { spaceType = "TEAM" }
                    SortChip("个人空间", spaceType == "PERSONAL") { spaceType = "PERSONAL" }
                    SortChip("全部", spaceType == "") { spaceType = "" }
                }
                Spacer(Modifier.height(12.dp))
                when {
                    loading -> Box(Modifier.fillMaxWidth()) { KbSkeletonList(rows = 8) }
                    err != null -> AdminError(err ?: "", { reload++ })
                    shownShares.isEmpty() -> AdminHint(if (q.isNotBlank()) "没有匹配的空间" else "没有空间")
                    else -> Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(AdminRailBg)
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HCell("ID", 56); HCell("空间名称", 0, weight = 2f); HCell("所有者", 110)
                            HCell("状态", 70); HCell("类型", 66); HCell("容量上限", 94); HCell("操作", 204)
                        }
                        HorizontalDivider(color = KbBorder)
                        shownShares.forEachIndexed { idx, row ->
                            if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.65f))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${row.id}", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(56.dp))
                                Column(Modifier.weight(2f)) {
                                    Text(
                                        if (row.type == "PERSONAL") (row.ownerName.ifBlank { "未知用户" }) + " 的个人空间" else row.name,
                                        fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain,
                                    )
                                    if (row.description.isNotBlank()) Text(row.description, fontSize = 10.5.sp, color = KbTextSub)
                                    if (row.hasSecurity) {
                                        Row(
                                            Modifier.padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (row.noCopy) KbTag("禁复制", KbTone.Warning)
                                            if (row.noCapture) KbTag("防截屏", KbTone.Danger)
                                            if (row.watermark) KbTag("水印", KbTone.Primary)
                                            if (row.noExport) KbTag("禁导出", KbTone.Warning)
                                        }
                                    }
                                }
                                Text(row.ownerName.ifBlank { "-" }, fontSize = 11.5.sp, color = KbTextMain, modifier = Modifier.width(110.dp))
                                Box(Modifier.width(70.dp)) { KbTag(if (row.status == "ACTIVE") "正常" else "归档", if (row.status == "ACTIVE") KbTone.Success else KbTone.Neutral) }
                                Box(Modifier.width(66.dp)) { KbTag(if (row.type == "PERSONAL") "个人" else "团队") }
                                Text(
                                    if (row.capacity > 0) String.format(java.util.Locale.ROOT, "%.1f GB", row.capacity.toDouble() / GB) else "不限",
                                    fontSize = 11.5.sp, color = KbTextMain, modifier = Modifier.width(94.dp),
                                )
                                Row(Modifier.width(204.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AdminButton("安全") { openSec(row) }
                                    AdminButton("设容量") { openCap(row) }
                                    AdminButton("删除", danger = true) { delTarget = row }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }

            "approval" -> Box(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(Modifier.fillMaxWidth().widthIn(max = 920.dp)) {
                    if (reqLoading) KbSkeletonList(rows = 4)
                    else if (capReq.isEmpty()) AdminHint("暂无待审批的扩容申请")
                    else capReq.forEach { r ->
                        ReqCard(
                            title = r.shareName.ifBlank { "空间#${r.shareId}" },
                            lines = listOf(
                                "申请人" to r.applicantName,
                                "当前容量" to fmtSize(r.currentCapacity),
                                "申请扩容至" to fmtSize(r.requestedCapacity),
                            ) + (if (r.reason.isNotBlank()) listOf("理由" to r.reason) else emptyList()) + listOf("时间" to fmtTime(r.createdAt)),
                            onApprove = { approveCap(r.id) },
                            onReject = { rejectCapId = r.id; rejectComment = "" },
                            approveText = "批准并扩容",
                        )
                    }
                }
            }

            "createApproval" -> Box(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(Modifier.fillMaxWidth().widthIn(max = 920.dp)) {
                    if (reqLoading) KbSkeletonList(rows = 4)
                    else if (createReq.isEmpty()) AdminHint("暂无待审批的创建申请")
                    else createReq.forEach { r ->
                        ReqCard(
                            title = r.requestedName.ifBlank { "未命名空间" },
                            lines = listOf("申请人" to r.applicantName) +
                                (if (r.requestedDescription.isNotBlank()) listOf("描述" to r.requestedDescription) else emptyList()) +
                                (if (r.reason.isNotBlank()) listOf("理由" to r.reason) else emptyList()) +
                                listOf("时间" to fmtTime(r.createdAt)),
                            onApprove = { approveCreate(r.id) },
                            onReject = { rejectCreateId = r.id; rejectComment = "" },
                            approveText = "批准并创建",
                        )
                    }
                }
            }
        }
    }

    // ---- 空间安全属性弹窗 ----
    val st = secTarget
    if (st != null) {
        KbDialog(
            onDismissRequest = { secTarget = null },
            title = { Text("空间安全属性 · ${st.name}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "开启后立即对本空间内全部现有与新建文档生效，并与单文档安全属性叠加。",
                        fontSize = 11.5.sp,
                        color = KbTextSub,
                    )
                    SecurityToggleRow("空间禁止复制正文", "禁止本空间文档的选中与复制", secNoCopy, !secSaving) { secNoCopy = it }
                    SecurityToggleRow("空间防截屏 / 防录屏", "桌面与 App 启用系统级防截屏，Web 开启失焦遮罩与水印", secNoCapture, !secSaving) { secNoCapture = it }
                    SecurityToggleRow("空间强制个人水印", "所有文档画布平铺查看者姓名与时间戳水印", secWatermark, !secSaving) { secWatermark = it }
                    SecurityToggleRow("空间禁止导出与外部打开", "屏蔽普通成员的 Word/Excel/WPS 打开与单篇/整库导出", secNoExport, !secSaving) { secNoExport = it }
                }
            },
            confirmButton = { TextButton(onClick = { saveSec() }, enabled = !secSaving) { Text(if (secSaving) "保存中…" else "保存", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { secTarget = null }, enabled = !secSaving) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---- 容量弹窗 ----
    val ct = capTarget
    if (ct != null) {
        KbDialog(
            onDismissRequest = { capTarget = null },
            title = { Text("空间容量 · ${ct.name}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(380.dp)) {
                    Text("当前已用：${fmtUsed(capUsed)}", fontSize = 12.sp, color = KbTextMain)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = capGb, onValueChange = { capGb = it.filter { c -> c.isDigit() || c == '.' } },
                        singleLine = true, label = { Text("容量上限（GB，0 = 不限）", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("新建团队空间默认 2GB；0 表示仅受用户总配额约束。", fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.padding(top = 6.dp))
                }
            },
            confirmButton = { TextButton(onClick = { saveCap() }, enabled = !capSaving) { Text(if (capSaving) "保存中…" else "保存", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { capTarget = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---- 删除确认 ----
    val dt = delTarget
    if (dt != null) {
        KbDialog(
            onDismissRequest = { delTarget = null },
            title = { Text("删除空间", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("确定删除「${dt.name}」？该空间下所有文档将被一并删除，操作不可撤销。", fontSize = 12.sp) },
            confirmButton = { TextButton(onClick = { doDelete() }, enabled = !deleting) { Text(if (deleting) "删除中…" else "确认删除", fontSize = 12.sp, color = AdminErrRed) } },
            dismissButton = { TextButton(onClick = { delTarget = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---- 驳回弹窗 ----
    if (rejectCapId != null || rejectCreateId != null) {
        KbDialog(
            onDismissRequest = { rejectCapId = null; rejectCreateId = null },
            title = { Text("驳回申请", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(380.dp)) {
                    OutlinedTextField(
                        value = rejectComment, onValueChange = { if (it.length <= 200) rejectComment = it },
                        minLines = 3, label = { Text("驳回理由（选填）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { doReject() }, enabled = !rejecting) { Text(if (rejecting) "提交中…" else "确认驳回", fontSize = 12.sp, color = AdminErrRed) } },
            dismissButton = { TextButton(onClick = { rejectCapId = null; rejectCreateId = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.HCell(text: String, w: Int, weight: Float = 0f) {
    Text(
        text, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextSub,
        modifier = if (weight > 0f) Modifier.weight(weight) else Modifier.width(w.dp),
    )
}

@Composable
private fun ReqCard(
    title: String,
    lines: List<Pair<String, String>>,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    approveText: String,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, KbBorder, shape)
            .padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain, modifier = Modifier.weight(1f))
            KbTag("待审批", KbTone.Warning)
        }
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(AdminRailBg)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            lines.forEach { (k, v) ->
                Row {
                    Text(k, fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.width(86.dp))
                    Text(v, fontSize = 11.5.sp, color = KbTextMain)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AdminButton(approveText, primary = true, enabled = true) { onApprove() }
            AdminButton("驳回", danger = true, enabled = true) { onReject() }
        }
    }
}