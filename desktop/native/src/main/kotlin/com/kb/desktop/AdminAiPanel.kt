package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import kotlinx.coroutines.launch

/**
 * AI 三件套（2026-12-03）：模型管理 / 能力配置（文生图·视频·OCR）/ 反馈工作台。
 *
 * 对应后端 AdminAiModelController（写操作仅完全管理员）、AdminAiCapabilityController（AI_MANAGE）、
 * AdminAiFeedbackController（AI_MANAGE）。对话模型 CRUD 与「能力」的独立端点/密钥互不影响。
 */
@Composable
internal fun AiTab(session: Session) {
    var sub by remember { mutableStateOf("models") }
    var refreshKey by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("AI 管理", "模型池 · 生图 / 视频 / OCR 能力 · 反馈工作台 · 用量统计", onRefresh = { refreshKey++ })
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SortChip("模型管理", sub == "models") { sub = "models" }
            SortChip("能力配置", sub == "caps") { sub = "caps" }
            SortChip("反馈工作台", sub == "feedback") { sub = "feedback" }
            SortChip("用量统计", sub == "usage") { sub = "usage" }
        }
        HorizontalDivider(color = KbBorder)
        when (sub) {
            "models" -> AiModelsSub(session, refreshKey)
            "caps" -> AiCapsSub(session, refreshKey)
            "usage" -> AiUsageSub(session, refreshKey)
            // 其余（含 feedback 与未知值）都落到反馈工作台
            else -> AiFeedbackSub(session, refreshKey)
        }
    }
}

// ---------------- 模型管理 ----------------

@Composable
private fun AiModelsSub(session: Session, refreshKey: Int) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf<List<ApiClient.AiAdminModel>>(emptyList()) }
    var platforms by remember { mutableStateOf<List<ApiClient.AiPlatformItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var kindFilter by remember { mutableStateOf("ALL") }

    var open by remember { mutableStateOf(false) }
    var editId by remember { mutableStateOf<Long?>(null) }
    var fProvider by remember { mutableStateOf("") }
    var fName by remember { mutableStateOf("") }
    var fBase by remember { mutableStateOf("") }
    var fModel by remember { mutableStateOf("") }
    var fKind by remember { mutableStateOf("CHAT") }
    var fCtx by remember { mutableStateOf("") }
    var fKey by remember { mutableStateOf("") }
    var fKeyMasked by remember { mutableStateOf("") }
    var fEnabled by remember { mutableStateOf(true) }
    var fVision by remember { mutableStateOf(false) }
    var fDefault by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    var delTarget by remember { mutableStateOf<ApiClient.AiAdminModel?>(null) }

    LaunchedEffect(session.server, session.token, refreshKey, reload) {
        loading = true; err = null
        try { models = api.adminAiModels(session.token) }
        catch (e: Exception) { e.rethrowCancel(); err = e.message ?: "加载失败" }
        finally { loading = false }
    }
    LaunchedEffect(session.server, session.token, refreshKey) {
        runCatching { api.adminAiPlatforms(session.token) }
            .onSuccess { platforms = it }
            // 平台清单拿不到时下拉是空的，保存会把 provider 写成空串：必须让管理员看到原因
            .onFailure { note = "平台清单加载失败（点刷新重试）：" + (it.message ?: "") }
    }

    fun openNew() {
        editId = null; fProvider = platforms.firstOrNull()?.key ?: ""; fName = ""; fBase = platforms.firstOrNull()?.baseUrl ?: ""
        fModel = platforms.firstOrNull()?.defaultModel ?: ""; fKind = "CHAT"; fCtx = ""; fKey = ""; fKeyMasked = ""
        fEnabled = true; fVision = false; fDefault = false; open = true
    }
    fun openEdit(m: ApiClient.AiAdminModel) {
        editId = m.id; fProvider = m.provider; fName = m.name; fBase = m.baseUrl; fModel = m.model; fKind = m.kind
        fCtx = m.contextWindow?.toString() ?: ""; fKey = ""; fKeyMasked = if (m.hasKey) m.keyMasked else ""
        fEnabled = m.enabled; fVision = m.vision; fDefault = m.isDefault; open = true
    }
    fun save() {
        if (fName.trim().isEmpty()) { note = "请填写配置名称"; return }
        if (fModel.trim().isEmpty()) { note = "请填写模型名"; return }
        if (saving) return
        saving = true; note = ""
        scope.launch {
            try {
                api.adminAiSaveModel(session.token, editId, fProvider.trim(), fName.trim(), fBase.trim(), fModel.trim(),
                    fKind, fCtx.trim().toIntOrNull(), fKey.trim(), fEnabled, fVision, fDefault)
                note = "已保存模型"; open = false; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }

    val shownModels = remember(models, kindFilter) {
        if (kindFilter == "ALL") models
        else models.filter { (it.kind.ifBlank { "CHAT" }).equals(kindFilter, ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AdminButton("+ 新增模型", primary = true) { openNew() }
            AdminButton("重建向量索引") {
                scope.launch {
                    try { note = api.adminAiReindex(session.token) }
                    catch (e: Exception) { e.rethrowCancel(); note = "重建失败：" + (e.message ?: "") }
                }
            }
            Spacer(Modifier.width(4.dp))
            for ((k, label) in listOf("ALL" to "全部", "CHAT" to "对话", "IMAGE" to "生图", "VIDEO" to "视频", "EMBEDDING" to "向量")) {
                SortChip(label, kindFilter == k) { kindFilter = k }
            }
            Spacer(Modifier.weight(1f))
            AdminChip("共 ${models.size} 个配置", Color(0xFFF1F5F9), KbTextSub)
        }
        HorizontalDivider(color = KbBorder)
        when {
            loading && models.isEmpty() -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 6) }
            err != null -> AdminError(err ?: "", { reload++ })
            shownModels.isEmpty() -> AdminHint(if (models.isEmpty()) "还没有 AI 模型配置，点「+ 新增模型」添加" else "当前分类下没有模型配置")
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.fillMaxWidth().widthIn(max = 980.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (note.isNotEmpty()) AiNoteBanner(note)
                    shownModels.forEach { m ->
                        val shape = RoundedCornerShape(12.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(Color.White)
                                .border(1.dp, KbBorder, shape)
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(m.name.ifBlank { m.provider }, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                    if (m.isDefault) KbTag("默认", KbTone.Success)
                                    if (!m.enabled) KbTag("已停用", KbTone.Neutral)
                                    if (m.vision) AdminChip("OCR", KbPrimary.copy(alpha = 0.09f), KbPrimary)
                                    if (m.kind.isNotBlank() && m.kind != "CHAT") KbTag(m.kind, KbTone.Neutral)
                                }
                                Spacer(Modifier.height(3.dp))
                                Text("${m.provider} · ${m.model}", fontSize = 11.sp, color = KbTextSub)
                                if (m.baseUrl.isNotBlank()) {
                                    Text(m.baseUrl, fontSize = 10.5.sp, color = KbTextSub, maxLines = 1)
                                }
                                Spacer(Modifier.height(2.dp))
                                if (m.hasKey) Text("Key：${m.keyMasked}", fontSize = 10.5.sp, color = KbTextSub)
                                else Text("未配置 Key", fontSize = 10.5.sp, color = AdminErrRed)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AdminButton("编辑") { openEdit(m) }
                                AdminButton("测试") {
                                    scope.launch {
                                        try {
                                            val r = api.adminAiTestModel(session.token, m.id)
                                            note = "${m.name}：" + r.message
                                        } catch (e: Exception) {
                                            e.rethrowCancel()
                                            note = "${m.name} 测试失败：" + (e.message ?: "请检查网络")
                                        }
                                    }
                                }
                                AdminButton(if (m.enabled) "停用" else "启用") {
                                    scope.launch {
                                        try { api.adminAiToggleModel(session.token, m.id, !m.enabled); reload++ }
                                        catch (e: Exception) { e.rethrowCancel(); note = "操作失败：" + (e.message ?: "") }
                                    }
                                }
                                if (!m.isDefault) {
                                    AdminButton("设默认") {
                                        scope.launch {
                                            try { api.adminAiSetDefaultModel(session.token, m.id); note = "已设为默认"; reload++ }
                                            catch (e: Exception) { e.rethrowCancel(); note = "设置失败：" + (e.message ?: "") }
                                        }
                                    }
                                }
                                AdminButton("删除", danger = true) { delTarget = m }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }

    if (open) {
        KbDialog(
            onDismissRequest = { open = false },
            title = { Text(if (editId == null) "新增 AI 模型" else "编辑 AI 模型", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(720.dp).height(520.dp).verticalScroll(rememberScrollState())) {
                    AiDropdown("平台", (platforms.firstOrNull { it.key == fProvider }?.label ?: fProvider.ifBlank { "选择平台" }),
                        platforms.map { it.key to it.label }) { k ->
                        fProvider = k
                        platforms.firstOrNull { it.key == k }?.let { p -> fBase = p.baseUrl; if (fModel.isBlank()) fModel = p.defaultModel }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiField(fName, "配置名称 *", Modifier.weight(1f)) { fName = it }
                        AiField(fBase, "接口地址 baseUrl", Modifier.weight(1.4f)) { fBase = it }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val p = platforms.firstOrNull { it.key == fProvider }
                        if (p != null && p.models.isNotEmpty()) {
                            AiDropdown("模型版本", fModel.ifBlank { "选择" }, p.models.map { it.id to it.label }) { fModel = it }
                        } else {
                            AiField(fModel, "模型名 *", Modifier.weight(1f)) { fModel = it }
                        }
                        AiField(fCtx, "上下文窗口", Modifier.width(140.dp)) { fCtx = it.filter { c -> c.isDigit() } }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("用途", fontSize = 11.sp, color = KbTextSub)
                        for (k in listOf("CHAT", "IMAGE", "VIDEO", "EMBEDDING")) SortChip(k, fKind == k) { fKind = k }
                    }
                    Spacer(Modifier.height(8.dp))
                    AiField(fKey, if (fKeyMasked.isNotBlank()) "API Key（当前 ${fKeyMasked}，留空不改）" else "API Key", Modifier.fillMaxWidth()) { fKey = it }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Text("启用", fontSize = 11.5.sp); Switch(checked = fEnabled, onCheckedChange = { fEnabled = it }) }
                        Row(verticalAlignment = Alignment.CenterVertically) { Text("用于图片 OCR", fontSize = 11.5.sp); Switch(checked = fVision, onCheckedChange = { fVision = it }) }
                        Row(verticalAlignment = Alignment.CenterVertically) { Text("设为默认", fontSize = 11.5.sp); Switch(checked = fDefault, onCheckedChange = { fDefault = it }) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    delTarget?.let { m ->
        KbDialog(
            onDismissRequest = { delTarget = null },
            title = { Text("删除模型配置", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("确定删除「${m.name}」（${m.model}）？删除后该配置不可恢复。", fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    val id = m.id; delTarget = null
                    scope.launch {
                        try { api.adminAiDeleteModel(session.token, id); note = "已删除"; reload++ }
                        catch (e: Exception) { e.rethrowCancel(); note = "删除失败：" + (e.message ?: "") }
                    }
                }) { Text("确认删除", fontSize = 12.sp, color = AdminErrRed) }
            },
            dismissButton = { TextButton(onClick = { delTarget = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }
}

// ---------------- 能力配置（文生图 / 视频 / OCR） ----------------

private data class EditCap(val provider: String, val baseUrl: String, val model: String, val apiKey: String, val enabled: Boolean, val clearKey: Boolean)

@Composable
private fun AiCapsSub(session: Session, refreshKey: Int) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var caps by remember { mutableStateOf<Map<String, EditCap>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    var capConfigured by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    // 重试计数：refreshKey 是外层传进来的参数（val），子面板不能自己 ++
    var retry by remember { mutableStateOf(0) }

    fun apply(map: Map<String, ApiClient.AiCapItem>) {
        capConfigured = map.mapValues { it.value.configured }
        caps = listOf("image", "video", "ocr").associateWith { k ->
            val c = map[k]
            EditCap(c?.provider ?: "", c?.baseUrl ?: "", c?.model ?: "", "", c?.enabled ?: false, false)
        }
    }
    LaunchedEffect(session.server, session.token, refreshKey, retry) {
        loading = true; err = null
        try { apply(api.adminAiCapabilities(session.token)) }
        catch (e: Exception) { e.rethrowCancel(); err = e.message ?: "加载失败" }
        finally { loading = false }
    }
    fun upd(key: String, t: (EditCap) -> EditCap) { caps[key]?.let { caps = caps + (key to t(it)) } }
    fun save() {
        val i = caps["image"] ?: EditCap("", "", "", "", false, false)
        val v = caps["video"] ?: EditCap("", "", "", "", false, false)
        val o = caps["ocr"] ?: EditCap("", "", "", "", false, false)
        if (saving) return
        saving = true; note = ""
        scope.launch {
            try {
                val res = api.adminAiSaveCapabilities(session.token,
                    i.provider, i.baseUrl, i.model, i.apiKey, i.enabled, i.clearKey,
                    v.provider, v.baseUrl, v.model, v.apiKey, v.enabled, v.clearKey,
                    o.provider, o.baseUrl, o.model, o.apiKey, o.enabled, o.clearKey)
                apply(res); note = "已保存能力配置"
            } catch (e: Exception) { e.rethrowCancel(); note = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }

    val meta = listOf("image" to "文生图", "video" to "文生视频", "ocr" to "图片 OCR")
    when {
        loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 5) }
        err != null -> AdminError(err ?: "", { retry++ })
        else -> Box(
            Modifier
                .fillMaxSize()
                .background(KbBg)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().widthIn(max = 900.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(KbPrimary.copy(alpha = 0.06f))
                        .border(1.dp, KbPrimary.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        "文生图 / 文生视频 / OCR 各自独立的端点与密钥；与「模型管理」的对话模型池互不影响。开关打开时必须填模型名与 API Key。",
                        fontSize = 11.5.sp, color = KbTextSub,
                    )
                }
                meta.forEach { (key, label) ->
                    val c = caps[key] ?: EditCap("", "", "", "", false, false)
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Color.White)
                            .border(1.dp, KbBorder, shape)
                            .padding(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            Spacer(Modifier.width(8.dp))
                            if (capConfigured[key] == true) KbTag("已配置", KbTone.Success) else KbTag("未配置", KbTone.Neutral)
                            Spacer(Modifier.weight(1f))
                            Text("启用", fontSize = 11.5.sp, color = KbTextSub)
                            Spacer(Modifier.width(6.dp))
                            Switch(checked = c.enabled, onCheckedChange = { v -> upd(key) { it.copy(enabled = v) } })
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AiField(c.provider, "provider", Modifier.width(170.dp)) { v -> upd(key) { it.copy(provider = v) } }
                            AiField(c.baseUrl, "baseUrl", Modifier.weight(1f)) { v -> upd(key) { it.copy(baseUrl = v) } }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AiField(c.model, "模型名", Modifier.weight(1f)) { v -> upd(key) { it.copy(model = v) } }
                            AiField(c.apiKey, if (c.clearKey) "将清空密钥" else "API Key（留空不改）", Modifier.weight(1.4f)) { v -> upd(key) { it.copy(apiKey = v) } }
                            SortChip("清空密钥", c.clearKey) { upd(key) { it.copy(clearKey = !c.clearKey) } }
                        }
                    }
                }
                if (note.isNotEmpty()) AiNoteBanner(note)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AdminButton(if (saving) "保存中…" else "保存全部配置", primary = true, enabled = !saving) { save() }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

// ---------------- 反馈工作台 ----------------

@Composable
private fun AiFeedbackSub(session: Session, refreshKey: Int) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var days by remember { mutableStateOf(7) }
    var stats by remember { mutableStateOf<ApiClient.AiFeedbackStats?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var kindFilter by remember { mutableStateOf("ALL") }

    LaunchedEffect(session.server, session.token, refreshKey, reload, days) {
        loading = true; err = null
        try { stats = api.adminAiFeedback(session.token, days) }
        catch (e: Exception) { e.rethrowCancel(); err = e.message ?: "加载失败" }
        finally { loading = false }
    }
    fun mark(item: ApiClient.AiMissedItem, status: String) {
        val key = "m:" + item.question.trim().take(120)
        // 后端保存时无条件覆写 note：这里传空串会把之前写过的备注（比如「已创建草稿 #12」）抹掉，
        // 所以沿用这一行现有的备注
        val keepNote = item.actionNote
        scope.launch {
            try {
                api.adminAiSaveFeedbackAction(session.token, key, status, keepNote)
                note = if (status.isEmpty()) "已重开" else "已标记"
                reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "操作失败：" + (e.message ?: "") }
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("统计周期", fontSize = 11.5.sp, color = KbTextSub)
            for (d in listOf(7, 30, 90)) SortChip("${d}天", days == d) { days = d }
            Spacer(Modifier.weight(1f))
            if (note.isNotEmpty()) {
                val ok = note.startsWith("已")
                AdminChip(note, if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2), if (ok) Color(0xFF15803D) else AdminErrRed)
            }
        }
        HorizontalDivider(color = KbBorder)
        when {
            loading && stats == null -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 6) }
            err != null -> AdminError(err ?: "", { reload++ })
            stats != null -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                val st = stats!!
                Column(
                    Modifier.fillMaxWidth().widthIn(max = 980.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AiKpi("反馈总数", "${st.total}", Modifier.weight(1f))
                        AiKpi("知识库问答", "${st.kbTotal}", Modifier.weight(1f))
                        AiKpi("命中率", "${st.hitRate}%", Modifier.weight(1f))
                        AiKpi("点赞 / 点踩", "${st.positive} / ${st.negative}", Modifier.weight(1.3f))
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                            .padding(16.dp),
                    ) {
                        Text("高频未命中问题（近 ${st.days} 天）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        Spacer(Modifier.height(8.dp))
                        if (st.topMissed.isEmpty()) {
                            Text("暂无未命中记录", fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.padding(vertical = 8.dp))
                        } else {
                            st.topMissed.forEachIndexed { idx, m ->
                                if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.65f))
                                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(m.question, fontSize = 12.5.sp, color = KbTextMain, maxLines = 2)
                                        Spacer(Modifier.height(4.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            AdminChip("未命中 ${m.count} 次", Color(0xFFFFFBEB), Color(0xFFB45309))
                                            if (m.status.isNotBlank()) KbTag(if (m.status == "done") "已处理" else "已忽略", KbTone.Neutral)
                                            if (m.status == "done" && (m.verified || m.recurred)) {
                                                Text(
                                                    if (m.recurred) "处理后仍复现" else "已生效",
                                                    fontSize = 10.5.sp,
                                                    color = if (m.recurred) AdminErrRed else Color(0xFF059669),
                                                )
                                            }
                                            if (m.actionNote.isNotBlank()) Text(m.actionNote, fontSize = 10.5.sp, color = KbTextSub)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        AdminButton("已处理") { mark(m, "done") }
                                        AdminButton("忽略") { mark(m, "ignored") }
                                        if (m.status.isNotBlank()) AdminButton("重开") { mark(m, "") }
                                    }
                                }
                            }
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                            .padding(16.dp),
                    ) {
                        Text("最近未命中（原始问法）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        Spacer(Modifier.height(8.dp))
                        if (st.recentMissed.isEmpty()) {
                            Text("暂无", fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.padding(vertical = 6.dp))
                        } else {
                            st.recentMissed.forEachIndexed { idx, r ->
                                if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.55f))
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(fmtAdminTime(r.createdAt), fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(120.dp))
                                    Text(r.question, fontSize = 11.5.sp, color = KbTextMain, modifier = Modifier.weight(1f), maxLines = 1)
                                    if (r.mode.isNotBlank()) {
                                        Spacer(Modifier.width(8.dp))
                                        AdminChip(r.mode, Color(0xFFF1F5F9), KbTextSub)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

// ---------------- 小件 ----------------

@Composable
private fun AiNoteBanner(note: String) {
    val ok = !note.contains("失败") && !note.contains("请填写")
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
            .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(note, fontSize = 12.sp, color = if (ok) Color(0xFF15803D) else AdminErrRed)
    }
}

@Composable
private fun AiKpi(label: String, value: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.clip(shape).background(Color.White).border(1.dp, KbBorder, shape).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(label, fontSize = 11.sp, color = KbTextSub)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
    }
}

@Composable
private fun AiField(value: String, label: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        shape = RoundedCornerShape(10.dp),
        label = { Text(label, fontSize = 10.5.sp) }, modifier = modifier,
    )
}

@Composable
private fun AiDropdown(label: String, display: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.width(220.dp)) {
        OutlinedTextField(
            value = display, onValueChange = {}, readOnly = true,
            label = { Text(label, fontSize = 10.5.sp) },
            trailingIcon = { KbDropdownArrow(open) { open = true } },
            modifier = Modifier.fillMaxWidth().clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (k, l) ->
                DropdownMenuItem(text = { Text(l, fontSize = 12.sp) }, onClick = { onPick(k); open = false })
            }
        }
    }
}

// ---------------- 用量统计 ----------------

@Composable
private fun AiUsageSub(session: Session, refreshKey: Int) {
    val api = remember(session) { ApiClient(session.server) }
    var days by remember { mutableStateOf(30) }
    var usage by remember { mutableStateOf<ApiClient.AiUsage?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(session.server, session.token, refreshKey, reload, days) {
        loading = true; err = null
        try {
            usage = api.adminAiUsage(session.token, days)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e   // 切周期/离开页面：别把取消当成「加载失败」显示出来
        } catch (e: Exception) {
            err = e.message ?: "加载失败"
        } finally { loading = false }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("统计周期", fontSize = 11.5.sp, color = KbTextSub)
            for (d in listOf(7, 30, 90)) SortChip("${d}天", days == d) { days = d }
        }
        HorizontalDivider(color = KbBorder)
        when {
            loading && usage == null -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 6) }
            err != null -> AdminError(err ?: "", { reload++ })
            usage != null -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                val u = usage ?: return@Box
                Column(
                    Modifier.fillMaxWidth().widthIn(max = 980.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AiKpi("请求总数", "${u.requests}", Modifier.weight(1f))
                        AiKpi("成功 / 失败", "${u.success} / ${u.failed}", Modifier.weight(1f))
                        AiKpi("总 Tokens", "${u.tokens}", Modifier.weight(1f))
                        AiKpi("平均延迟", "${u.avgLatencyMs}ms", Modifier.weight(1f))
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                            .padding(16.dp),
                    ) {
                        Text("日请求趋势（近 ${u.days} 天）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        Spacer(Modifier.height(10.dp))
                        val maxReq = u.daily.maxOfOrNull { it.requests } ?: 0L
                        u.daily.forEach { d ->
                            val frac = if (maxReq <= 0L) 0f else (d.requests.toFloat() / maxReq.toFloat()).coerceIn(0.02f, 1f)
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(d.date, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(96.dp))
                                Box(Modifier.weight(1f)) {
                                    Box(Modifier.fillMaxWidth(frac).height(8.dp).clip(RoundedCornerShape(4.dp)).background(KbPrimary.copy(alpha = 0.65f)))
                                }
                                Spacer(Modifier.width(10.dp))
                                Text("${d.requests}", fontSize = 11.sp, color = KbTextMain, modifier = Modifier.width(56.dp))
                            }
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                            .padding(16.dp),
                    ) {
                        Text("按模型分组", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        Spacer(Modifier.height(8.dp))
                        if (u.models.isEmpty()) {
                            Text("暂无调用记录", fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.padding(vertical = 8.dp))
                        } else {
                            u.models.take(20).forEachIndexed { idx, m ->
                                if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.55f))
                                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    // 显示优先级反过来：modelName 是管理员起的可读名，model 是 gpt-… 这种原始 id
                                    Text(m.modelName.ifBlank { m.model }, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain, modifier = Modifier.weight(1f), maxLines = 1)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        AdminChip("请求 ${m.requests}", KbPrimary.copy(alpha = 0.09f), KbPrimary)
                                        AdminChip("tok ${m.tokens}", Color(0xFFF1F5F9), KbTextSub)
                                        AdminChip("${m.avgLatencyMs}ms", Color(0xFFF1F5F9), KbTextSub)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}
