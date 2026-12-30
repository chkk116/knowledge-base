package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/** 用户私有自定义 AI 模型（GET /api/ai/my-models）。 */
data class UserAiModelDto(
    val id: Long,
    val provider: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val enabled: Boolean,
    val keySet: Boolean,
    val keyMasked: String,
)

/** 错题关联的知识库文档（GET /api/exams/wrong/{qid}/related-docs）。 */
data class WrongRelatedDocDto(
    val shareId: Long,
    val docId: Long,
    val title: String,
    val snippet: String,
)

/** 错题一键转复习卡结果（POST /api/exams/wrong/to-cards）。 */
data class WrongToCardsResult(
    val created: Int,
    val skipped: Int,
)

/** 空间回收站条目（GET /api/doc-shares/trash）。 */
data class SpaceTrashItemDto(
    val id: Long,
    val name: String,
    val ownerName: String,
    val status: String,
    val deletedAt: String,
)

/**
 * 桌面端「我的 AI 模型」与「错题 → 关联文档 / 复习卡闭环」独立客户端。
 */
class UserAiAndWrongLoopClient(private val base: String) {

    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(12))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private fun uri(path: String): URI {
        val b = base.trimEnd('/')
        val p = if (path.startsWith("/")) path else "/$path"
        return URI.create(b + p)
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

    private fun extractErr(body: String, status: Int): String {
        val obj = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val msg = (obj?.get("error") as? JsonPrimitive)?.contentOrNull
            ?: (obj?.get("message") as? JsonPrimitive)?.contentOrNull
        return msg?.takeIf { it.isNotBlank() } ?: "请求失败（HTTP $status）"
    }

    private suspend fun req(method: String, path: String, token: String, body: String? = null): String =
        withContext(Dispatchers.IO) {
            val builder = HttpRequest.newBuilder(uri(path))
                .header("User-Agent", "KbDesktop/1.1")
                .header("Authorization", "Bearer $token")
                .timeout(Duration.ofSeconds(20))
            if (body != null) {
                builder.header("Content-Type", "application/json")
                builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody())
            }
            val resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            if (resp.statusCode() !in 200..299) {
                throw ApiError(extractErr(resp.body(), resp.statusCode()))
            }
            val obj = runCatching { Json.parseToJsonElement(resp.body()) as? JsonObject }.getOrNull()
            if ((obj?.get("ok") as? JsonPrimitive)?.booleanOrNull == false) {
                throw ApiError(extractErr(resp.body(), 200))
            }
            resp.body()
        }

    private fun parseModel(o: JsonObject): UserAiModelDto? {
        val id = (o["id"] as? JsonPrimitive)?.longOrNull ?: return null
        return UserAiModelDto(
            id = id,
            provider = (o["provider"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { "CUSTOM" },
            name = (o["name"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            baseUrl = (o["baseUrl"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            model = (o["model"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            enabled = (o["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
            keySet = (o["keySet"] as? JsonPrimitive)?.booleanOrNull ?: false,
            keyMasked = (o["keyMasked"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }

    suspend fun listMyAiModels(token: String): List<UserAiModelDto> {
        val raw = req("GET", "/api/ai/my-models", token)
        val arr = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { (it as? JsonObject)?.let(::parseModel) }
    }

    suspend fun saveMyAiModel(
        token: String,
        id: Long?,
        name: String,
        provider: String,
        baseUrl: String,
        model: String,
        apiKey: String,
        enabled: Boolean,
    ): UserAiModelDto {
        val payload = buildString {
            append("{")
            append("\"name\":").append(escJson(name.trim())).append(",")
            append("\"provider\":").append(escJson(provider.trim().ifBlank { "CUSTOM" })).append(",")
            append("\"baseUrl\":").append(escJson(baseUrl.trim())).append(",")
            append("\"model\":").append(escJson(model.trim())).append(",")
            if (apiKey.trim().isNotEmpty()) {
                append("\"apiKey\":").append(escJson(apiKey.trim())).append(",")
            }
            append("\"enabled\":").append(enabled)
            append("}")
        }
        val raw = if (id == null) req("POST", "/api/ai/my-models", token, payload)
        else req("PUT", "/api/ai/my-models/$id", token, payload)
        val o = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw ApiError("保存模型响应异常")
        return parseModel(o) ?: throw ApiError("保存模型响应异常")
    }

    suspend fun deleteMyAiModel(token: String, id: Long) {
        req("DELETE", "/api/ai/my-models/$id", token)
    }

    suspend fun wrongToCards(token: String, ids: List<Long>): WrongToCardsResult {
        val arr = ids.joinToString(",", prefix = "[", postfix = "]")
        val raw = req("POST", "/api/exams/wrong/to-cards", token, """{"ids":$arr}""")
        val o = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        return WrongToCardsResult(
            created = (o?.get("created") as? JsonPrimitive)?.intOrNull ?: 0,
            skipped = (o?.get("skipped") as? JsonPrimitive)?.intOrNull ?: 0,
        )
    }

    suspend fun wrongRelatedDocs(token: String, questionId: Long): List<WrongRelatedDocDto> {
        val raw = req("GET", "/api/exams/wrong/$questionId/related-docs", token)
        val arr = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val sid = (o["shareId"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val did = (o["docId"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            WrongRelatedDocDto(
                shareId = sid,
                docId = did,
                title = (o["title"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { "文档 #$did" },
                snippet = (o["snippet"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            )
        }
    }

    suspend fun listShareTrash(token: String): List<SpaceTrashItemDto> {
        val raw = req("GET", "/api/doc-shares/trash", token)
        val arr = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = (o["id"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            SpaceTrashItemDto(
                id = id,
                name = (o["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { "未命名空间" },
                ownerName = (o["ownerName"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                status = (o["status"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { "ACTIVE" },
                deletedAt = (o["deletedAt"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            )
        }
    }

    suspend fun restoreShareSpace(token: String, shareId: Long) {
        req("POST", "/api/doc-shares/$shareId/restore", token)
    }
}

private data class AiProviderPreset(
    val code: String,
    val label: String,
    val defaultBaseUrl: String,
    val sampleModel: String,
)

private val AI_PROVIDER_PRESETS = listOf(
    AiProviderPreset("DEEPSEEK", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    AiProviderPreset("DASHSCOPE", "阿里百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
    AiProviderPreset("ZHIPU", "智谱", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
    AiProviderPreset("OPENAI", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    AiProviderPreset("CUSTOM", "自定义兼容", "", "model-name"),
)

/** 桌面设置页「我的 AI 模型」卡片（与 Web 端 /my/ai-models 对齐，仅本人可见，最多 10 个）。 */
@Composable
internal fun DesktopMyAiModelsCard(session: Session) {
    val client = remember(session.server) { UserAiAndWrongLoopClient(session.server) }
    val scope = rememberCoroutineScope()
    var list by remember(session.server, session.token) { mutableStateOf<List<UserAiModelDto>>(emptyList()) }
    var loading by remember(session.server, session.token) { mutableStateOf(false) }
    var loaded by remember(session.server, session.token) { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var msgOk by remember { mutableStateOf(true) }

    // 编辑 / 新建弹窗状态
    var dialogOpen by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<Long?>(null) }
    var fName by remember { mutableStateOf("") }
    var fProvider by remember { mutableStateOf("DEEPSEEK") }
    var fBaseUrl by remember { mutableStateOf("https://api.deepseek.com/v1") }
    var fModel by remember { mutableStateOf("") }
    var fApiKey by remember { mutableStateOf("") }
    var fEnabled by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var formErr by remember { mutableStateOf("") }
    var confirmDel by remember { mutableStateOf<UserAiModelDto?>(null) }

    fun load() {
        if (loading) return
        loading = true
        scope.launch {
            try {
                list = client.listMyAiModels(session.token)
                loaded = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                msg = e.message ?: "加载自定义模型失败"
                msgOk = false
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(session.server, session.token) { load() }

    fun openCreate() {
        editingId = null
        fName = ""
        fProvider = "DEEPSEEK"
        fBaseUrl = "https://api.deepseek.com/v1"
        fModel = ""
        fApiKey = ""
        fEnabled = true
        formErr = ""
        dialogOpen = true
    }

    fun openEdit(m: UserAiModelDto) {
        editingId = m.id
        fName = m.name
        fProvider = m.provider.ifBlank { "CUSTOM" }
        fBaseUrl = m.baseUrl
        fModel = m.model
        fApiKey = ""
        fEnabled = m.enabled
        formErr = ""
        dialogOpen = true
    }

    KbSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(KbPrimary.copy(alpha = 0.12f))
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                ) {
                    Text("AI", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = KbPrimary)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("我的 AI 模型", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    Text("绑定自己的 OpenAI 兼容模型与密钥（仅本人可见，AI 问答中可直接选用）", fontSize = 11.5.sp, color = KbTextSub)
                }
                KbTag(
                    when {
                        loaded -> "${list.count { it.enabled }} / ${list.size} 启用"
                        loading -> "加载中"
                        else -> "未加载"
                    },
                    if (list.any { it.enabled }) KbTone.Primary else KbTone.Neutral,
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = KbBorder)
            Spacer(Modifier.height(10.dp))

            if (list.isEmpty()) {
                Text(
                    if (loading) "正在加载自定义 AI 模型…"
                    else "还没有添加个人模型。配置后可在「AI 问答」顶部模型下拉里直接切换使用。",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    list.forEach { m ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(KbBg)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(m.name, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                    KbTag(m.provider, KbTone.Neutral)
                                    if (!m.enabled) KbTag("已停用", KbTone.Warning)
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "${m.model} · ${m.baseUrl}" + if (m.keySet) " · Key: ${m.keyMasked}" else "",
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = m.enabled,
                                onCheckedChange = { next ->
                                    scope.launch {
                                        try {
                                            val updated = client.saveMyAiModel(
                                                session.token, m.id, m.name, m.provider, m.baseUrl, m.model, "", next,
                                            )
                                            list = list.map { if (it.id == m.id) updated else it }
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            msg = e.message ?: "切换状态失败"
                                            msgOk = false
                                        }
                                    }
                                },
                            )
                            Spacer(Modifier.width(4.dp))
                            KbGhostAction("编辑") { openEdit(m) }
                            Spacer(Modifier.width(4.dp))
                            KbGhostAction("删除") { confirmDel = m }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                KbPrimaryAction("添加模型") { openCreate() }
                KbGhostAction(if (loading) "刷新中…" else "刷新", enabled = !loading) { load() }
            }
            if (msg.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(msg, fontSize = 11.5.sp, color = if (msgOk) Color(0xFF059669) else Color(0xFFDC2626))
            }
        }
    }

    if (dialogOpen) {
        val curPreset = AI_PROVIDER_PRESETS.firstOrNull { it.code == fProvider } ?: AI_PROVIDER_PRESETS.last()
        KbDialog(
            onDismissRequest = { if (!saving) dialogOpen = false },
            title = {
                Text(
                    if (editingId == null) "添加个人 AI 模型" else "编辑个人 AI 模型",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("平台预设", fontSize = 11.sp, color = KbTextSub)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AI_PROVIDER_PRESETS.forEach { p ->
                            SortChip(p.label, sel = fProvider == p.code) {
                                val prevDefault = AI_PROVIDER_PRESETS.firstOrNull { it.code == fProvider }?.defaultBaseUrl
                                fProvider = p.code
                                if (p.defaultBaseUrl.isNotBlank() && (fBaseUrl.isBlank() || fBaseUrl == prevDefault)) {
                                    fBaseUrl = p.defaultBaseUrl
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = fName,
                        onValueChange = { fName = it },
                        label = { Text("显示名称（如：我的 DeepSeek）", fontSize = 11.sp) },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = fBaseUrl,
                        onValueChange = { fBaseUrl = it },
                        label = { Text("接口地址（OpenAI 兼容公网 http/https）", fontSize = 11.sp) },
                        placeholder = { Text("https://api.deepseek.com/v1", fontSize = 11.sp) },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = fModel,
                        onValueChange = { fModel = it },
                        label = { Text("模型标识（如：${curPreset.sampleModel}）", fontSize = 11.sp) },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = fApiKey,
                        onValueChange = { fApiKey = it },
                        label = {
                            Text(
                                if (editingId == null) "API Key（服务端 AES-GCM 加密存储）"
                                else "API Key（留空保持原密钥不变）",
                                fontSize = 11.sp,
                            )
                        },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(KbBg)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(enabled = !saving) { fEnabled = !fEnabled }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("启用该模型（在 AI 问答模型列表中显示）", fontSize = 12.sp, color = KbTextMain)
                        Switch(checked = fEnabled, enabled = !saving, onCheckedChange = { fEnabled = it })
                    }
                    if (formErr.isNotBlank()) {
                        Text(formErr, fontSize = 11.5.sp, color = Color(0xFFDC2626))
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { dialogOpen = false }, enabled = !saving) { Text("取消", fontSize = 12.sp) }
                    TextButton(
                        enabled = !saving,
                        onClick = {
                            if (fName.trim().isEmpty()) { formErr = "请填写模型名称"; return@TextButton }
                            if (fBaseUrl.trim().isEmpty()) { formErr = "请填写接口地址"; return@TextButton }
                            if (fModel.trim().isEmpty()) { formErr = "请填写模型标识"; return@TextButton }
                            if (editingId == null && fApiKey.trim().isEmpty()) { formErr = "请填写 API Key"; return@TextButton }
                            saving = true
                            formErr = ""
                            scope.launch {
                                try {
                                    val saved = client.saveMyAiModel(
                                        session.token, editingId, fName, fProvider, fBaseUrl, fModel, fApiKey, fEnabled,
                                    )
                                    list = if (editingId == null) list + saved
                                    else list.map { if (it.id == saved.id) saved else it }
                                    loaded = true
                                    msg = if (editingId == null) "已添加模型「${saved.name}」" else "已更新模型「${saved.name}」"
                                    msgOk = true
                                    dialogOpen = false
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    formErr = e.message ?: "保存失败"
                                } finally {
                                    saving = false
                                }
                            }
                        },
                    ) { Text(if (saving) "保存中…" else "保存", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            },
        )
    }

    confirmDel?.let { target ->
        KbDialog(
            onDismissRequest = { confirmDel = null },
            title = { Text("删除个人模型", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("确定删除自定义模型「${target.name}」吗？加密存储的 API Key 也会一并清除。", fontSize = 12.5.sp) },
            confirmButton = {
                TextButton(onClick = {
                    val delId = target.id
                    val delName = target.name
                    confirmDel = null
                    scope.launch {
                        try {
                            client.deleteMyAiModel(session.token, delId)
                            list = list.filterNot { it.id == delId }
                            msg = "已删除「$delName」"
                            msgOk = true
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            msg = e.message ?: "删除失败"
                            msgOk = false
                        }
                    }
                }) { Text("确认删除", color = Color(0xFFDC2626), fontSize = 12.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDel = null }) { Text("取消", fontSize = 12.sp) }
            },
        )
    }
}

/** 桌面端「空间回收站」弹窗（30 天内恢复已软删协作空间）。 */
@Composable
internal fun DesktopSpaceTrashDialog(
    session: Session,
    onDismiss: () -> Unit,
    onRestored: (Long) -> Unit,
) {
    val client = remember(session.server) { UserAiAndWrongLoopClient(session.server) }
    val scope = rememberCoroutineScope()
    var items by remember(session.server, session.token) { mutableStateOf<List<SpaceTrashItemDto>>(emptyList()) }
    var loading by remember(session.server, session.token) { mutableStateOf(true) }
    var restoringId by remember { mutableStateOf<Long?>(null) }
    var err by remember { mutableStateOf("") }
    var okMsg by remember { mutableStateOf("") }

    fun load() {
        loading = true
        err = ""
        scope.launch {
            try {
                items = client.listShareTrash(session.token)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e.message ?: "加载空间回收站失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(session.server, session.token) { load() }

    KbDialog(
        onDismissRequest = onDismiss,
        title = { Text("空间回收站", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain) },
        text = {
            Column(Modifier.width(480.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "已删除的协作空间保留 30 天，恢复后文档、历史版本与成员权限一并还原。",
                    fontSize = 12.sp,
                    color = KbTextSub,
                )
                if (okMsg.isNotBlank()) {
                    Text(okMsg, fontSize = 12.sp, color = Color(0xFF047857))
                }
                if (err.isNotBlank()) {
                    Text(err, fontSize = 12.sp, color = Color(0xFFDC2626))
                }
                when {
                    loading -> Text("加载中…", fontSize = 12.5.sp, color = KbTextSub, modifier = Modifier.padding(vertical = 18.dp))
                    items.isEmpty() -> Text("回收站为空", fontSize = 12.5.sp, color = KbTextSub, modifier = Modifier.padding(vertical = 18.dp))
                    else -> Column(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items.forEach { t ->
                            val isRestoring = restoringId == t.id
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF8FAFC))
                                    .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            t.name,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KbTextMain,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (t.status.equals("ARCHIVED", ignoreCase = true)) {
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(Color(0xFFE2E8F0))
                                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                            ) {
                                                Text("已归档", fontSize = 10.sp, color = KbTextSub)
                                            }
                                        }
                                    }
                                    val delTime = t.deletedAt.replace('T', ' ').take(16).ifBlank { "—" }
                                    Text(
                                        "所有者：${t.ownerName.ifBlank { "—" }} · 删除于 $delTime",
                                        fontSize = 11.sp,
                                        color = KbTextSub,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                TextButton(
                                    enabled = restoringId == null,
                                    onClick = {
                                        restoringId = t.id
                                        err = ""
                                        okMsg = ""
                                        scope.launch {
                                            try {
                                                client.restoreShareSpace(session.token, t.id)
                                                items = items.filterNot { it.id == t.id }
                                                okMsg = "已恢复空间「${t.name}」"
                                                onRestored(t.id)
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                err = e.message ?: "恢复空间失败"
                                            } finally {
                                                restoringId = null
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        if (isRestoring) "恢复中…" else "恢复空间",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = KbPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", fontSize = 12.sp) }
        },
    )
}
