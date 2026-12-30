package com.kb.kbplatform.shell.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.ApiClient
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbChip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class AndroidAiPreset(
    val code: String,
    val label: String,
    val defaultUrl: String,
    val sampleModel: String,
)

private val ANDROID_AI_PRESETS = listOf(
    AndroidAiPreset("DEEPSEEK", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    AndroidAiPreset("DASHSCOPE", "阿里百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
    AndroidAiPreset("ZHIPU", "智谱", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
    AndroidAiPreset("OPENAI", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    AndroidAiPreset("CUSTOM", "自定义", "", "model-name"),
)

/**
 * 个人自定义 AI 模型管理弹窗（对标 Web 端 /my/ai-models，仅本人可见，最多 10 个）。
 * 配置后可在 App「AI 问答」与系统选词 AI 助手的模型选择中直接切换使用。
 */
@Composable
fun MyAiModelsDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf("") }
    var isErr by remember { mutableStateOf(false) }

    var editing by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<Long?>(null) }
    var fName by remember { mutableStateOf("") }
    var fProvider by remember { mutableStateOf("DEEPSEEK") }
    var fBaseUrl by remember { mutableStateOf("https://api.deepseek.com/v1") }
    var fModel by remember { mutableStateOf("") }
    var fApiKey by remember { mutableStateOf("") }
    var fEnabled by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var confirmDel by remember { mutableStateOf<JSONObject?>(null) }

    fun load() {
        loading = true
        msg = ""
        scope.launch {
            try {
                val arr = withContext(Dispatchers.IO) { ApiClient.getArray("/api/ai/my-models") }
                list = arr.objects()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                msg = e.message ?: "加载模型失败"
                isErr = true
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    fun startCreate() {
        editingId = null
        fName = ""
        fProvider = "DEEPSEEK"
        fBaseUrl = "https://api.deepseek.com/v1"
        fModel = ""
        fApiKey = ""
        fEnabled = true
        msg = ""
        editing = true
    }

    fun startEdit(m: JSONObject) {
        editingId = m.optLong("id", 0L).takeIf { it > 0L }
        fName = m.str("name")
        fProvider = m.str("provider").ifEmpty { "CUSTOM" }
        fBaseUrl = m.str("baseUrl")
        fModel = m.str("model")
        fApiKey = ""
        fEnabled = m.optBoolean("enabled", true)
        msg = ""
        editing = true
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                when {
                    !editing -> "我的 AI 模型"
                    editingId == null -> "添加个人 AI 模型"
                    else -> "编辑个人 AI 模型"
                },
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!editing) {
                    Text(
                        "仅本人可见（密钥经服务端 AES-GCM 加密存储），添加后可在 AI 问答中直接切换使用。",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (msg.isNotEmpty()) {
                        Text(
                            msg,
                            fontSize = 11.5.sp,
                            color = if (isErr) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                    when {
                        loading -> Text("加载中…", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        list.isEmpty() -> Text(
                            "还没有添加自定义模型，点击下方「添加模型」即可配置。",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> list.forEach { m ->
                            val id = m.optLong("id", 0L)
                            val enabled = m.optBoolean("enabled", true)
                            val masked = m.str("keyMasked")
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            m.str("name").ifEmpty { "未命名模型" },
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            m.str("provider") + " · " + m.str("model"),
                                            fontSize = 11.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (masked.isNotEmpty()) {
                                            Text(
                                                "Key：$masked",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = enabled,
                                        onCheckedChange = { next ->
                                            scope.launch {
                                                try {
                                                    val body = JSONObject()
                                                        .put("name", m.str("name"))
                                                        .put("provider", m.str("provider").ifEmpty { "CUSTOM" })
                                                        .put("baseUrl", m.str("baseUrl"))
                                                        .put("model", m.str("model"))
                                                        .put("enabled", next)
                                                    val saved = withContext(Dispatchers.IO) {
                                                        ApiClient.put("/api/ai/my-models/$id", body)
                                                    }
                                                    list = list.map { if (it.optLong("id") == id) saved else it }
                                                } catch (e: Exception) {
                                                    if (e is CancellationException) throw e
                                                    msg = e.message ?: "更新状态失败"
                                                    isErr = true
                                                }
                                            }
                                        },
                                    )
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = { startEdit(m) }) { Text("编辑", fontSize = 12.sp) }
                                    TextButton(onClick = { confirmDel = m }) {
                                        Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val preset = ANDROID_AI_PRESETS.firstOrNull { it.code == fProvider } ?: ANDROID_AI_PRESETS.last()
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ANDROID_AI_PRESETS.forEach { p ->
                            KbChip(
                                text = p.label,
                                selected = fProvider == p.code,
                                onClick = {
                                    val prevUrl = ANDROID_AI_PRESETS.firstOrNull { it.code == fProvider }?.defaultUrl
                                    fProvider = p.code
                                    if (p.defaultUrl.isNotEmpty() && (fBaseUrl.trim().isEmpty() || fBaseUrl == prevUrl)) {
                                        fBaseUrl = p.defaultUrl
                                    }
                                },
                            )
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
                        label = { Text("接口地址（公网 http/https）", fontSize = 11.sp) },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = fModel,
                        onValueChange = { fModel = it },
                        label = { Text("模型名（如：${preset.sampleModel}）", fontSize = 11.sp) },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = fApiKey,
                        onValueChange = { fApiKey = it },
                        label = {
                            Text(
                                if (editingId == null) "API Key" else "API Key（留空保持不变）",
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
                            .clickable(enabled = !saving) { fEnabled = !fEnabled }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("启用模型", fontSize = 13.sp)
                        Switch(checked = fEnabled, enabled = !saving, onCheckedChange = { fEnabled = it })
                    }
                    if (msg.isNotEmpty()) {
                        Text(msg, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            if (!editing) {
                TextButton(onClick = { startCreate() }) { Text("添加模型") }
            } else {
                TextButton(
                    enabled = !saving,
                    onClick = {
                        if (fName.trim().isEmpty()) { msg = "请填写显示名称"; isErr = true; return@TextButton }
                        if (fBaseUrl.trim().isEmpty()) { msg = "请填写接口地址"; isErr = true; return@TextButton }
                        if (fModel.trim().isEmpty()) { msg = "请填写模型名"; isErr = true; return@TextButton }
                        if (editingId == null && fApiKey.trim().isEmpty()) { msg = "请填写 API Key"; isErr = true; return@TextButton }
                        saving = true
                        msg = ""
                        scope.launch {
                            try {
                                val body = JSONObject()
                                    .put("name", fName.trim())
                                    .put("provider", fProvider.trim().ifEmpty { "CUSTOM" })
                                    .put("baseUrl", fBaseUrl.trim())
                                    .put("model", fModel.trim())
                                    .put("enabled", fEnabled)
                                if (fApiKey.trim().isNotEmpty()) body.put("apiKey", fApiKey.trim())
                                val targetId = editingId
                                val saved = withContext(Dispatchers.IO) {
                                    if (targetId == null) ApiClient.post("/api/ai/my-models", body)
                                    else ApiClient.put("/api/ai/my-models/$targetId", body)
                                }
                                list = if (targetId == null) list + saved
                                else list.map { if (it.optLong("id") == targetId) saved else it }
                                editing = false
                                msg = if (targetId == null) "已添加模型" else "已更新模型"
                                isErr = false
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                msg = e.message ?: "保存失败"
                                isErr = true
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) { Text(if (saving) "保存中…" else "保存") }
            }
        },
        dismissButton = {
            if (!editing) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            } else {
                TextButton(enabled = !saving, onClick = { editing = false; msg = "" }) { Text("返回列表") }
            }
        },
    )

    confirmDel?.let { target ->
        val id = target.optLong("id", 0L)
        val nm = target.str("name").ifEmpty { "该模型" }
        AlertDialog(
            onDismissRequest = { confirmDel = null },
            title = { Text("删除个人模型") },
            text = { Text("确定删除自定义模型「$nm」吗？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDel = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { ApiClient.delete("/api/ai/my-models/$id") }
                            list = list.filterNot { it.optLong("id") == id }
                            msg = "已删除「$nm」"
                            isErr = false
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            msg = e.message ?: "删除失败"
                            isErr = true
                        }
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDel = null }) { Text("取消") }
            },
        )
    }
}
