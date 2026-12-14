package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 管理 → AI 能力配置 / AI 反馈工作台（App，2026-12-09）。
 *
 * 能力：文生图 / 文生视频 / 图片 OCR 各自独立端点与密钥（GET/PUT /api/admin/ai/capabilities）。
 * 反馈：命中率与高频未命中（GET /api/admin/ai/feedback + POST /actions，动作 key="m:"+问法前120字）。
 */

private fun js(o: JSONObject?, key: String): String {
    if (o == null || !o.has(key) || o.isNull(key)) return ""
    return o.optString(key, "").takeUnless { it == "null" } ?: ""
}

@Composable
fun AiCapabilitiesScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    var iProv by remember { mutableStateOf("") }
    var iBase by remember { mutableStateOf("") }
    var iModel by remember { mutableStateOf("") }
    var iKey by remember { mutableStateOf("") }
    var iOn by remember { mutableStateOf(false) }
    var iClear by remember { mutableStateOf(false) }

    var vProv by remember { mutableStateOf("") }
    var vBase by remember { mutableStateOf("") }
    var vModel by remember { mutableStateOf("") }
    var vKey by remember { mutableStateOf("") }
    var vOn by remember { mutableStateOf(false) }
    var vClear by remember { mutableStateOf(false) }

    var oProv by remember { mutableStateOf("") }
    var oBase by remember { mutableStateOf("") }
    var oModel by remember { mutableStateOf("") }
    var oKey by remember { mutableStateOf("") }
    var oOn by remember { mutableStateOf(false) }
    var oClear by remember { mutableStateOf(false) }

    fun apply(resp: JSONObject) {
        resp.optJSONObject("image")?.let {
            iProv = js(it, "provider"); iBase = js(it, "baseUrl"); iModel = js(it, "model")
            iOn = it.optBoolean("enabled", false); iClear = false
        }
        resp.optJSONObject("video")?.let {
            vProv = js(it, "provider"); vBase = js(it, "baseUrl"); vModel = js(it, "model")
            vOn = it.optBoolean("enabled", false); vClear = false
        }
        resp.optJSONObject("ocr")?.let {
            oProv = js(it, "provider"); oBase = js(it, "baseUrl"); oModel = js(it, "model")
            oOn = it.optBoolean("enabled", false); oClear = false
        }
    }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try { apply(KbApi.adminAiCapabilities()) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载失败" } finally { loading = false }
    }

    fun cap(prov: String, base: String, model: String, key: String, on: Boolean, clear: Boolean): JSONObject =
        JSONObject().put("provider", prov).put("baseUrl", base).put("model", model)
            .put("apiKey", if (key.isBlank()) JSONObject.NULL else key)
            .put("enabled", on).put("clearKey", clear)

    fun save() {
        if (saving) return
        saving = true; msg = ""
        val body = JSONObject()
            .put("image", cap(iProv, iBase, iModel, iKey, iOn, iClear))
            .put("video", cap(vProv, vBase, vModel, vKey, vOn, vClear))
            .put("ocr", cap(oProv, oBase, oModel, oKey, oOn, oClear))
        scope.launch {
            try {
                apply(KbApi.adminAiSaveCapabilities(body))
                msg = "已保存能力配置"; msgErr = false
                // 明文密钥留在输入框里没意义：后端空值表示「不改」，下次保存还会把旧值再传一遍
                iKey = ""; vKey = ""; oKey = ""
                iClear = false; vClear = false; oClear = false
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "保存失败：" + (e.message ?: ""); msgErr = true } finally { saving = false }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "AI 能力配置", onBack = onBack) {
            TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 13.sp) }
        }
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("能力配置加载失败：$err", onRetry = { tick++ })
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("文生图 / 文生视频 / OCR 各自独立的端点与密钥；与「AI 模型管理」的对话模型池互不影响。开关打开时必须填模型名与 API Key。", fontSize = 11.5.sp, color = KbTextDim)
                Spacer(Modifier.height(8.dp))
                CapSection("文生图", iProv, iBase, iModel, iKey, iOn, iClear,
                    { iProv = it }, { iBase = it }, { iModel = it }, { iKey = it }, { iOn = it }, { iClear = it })
                CapSection("文生视频", vProv, vBase, vModel, vKey, vOn, vClear,
                    { vProv = it }, { vBase = it }, { vModel = it }, { vKey = it }, { vOn = it }, { vClear = it })
                CapSection("图片 OCR", oProv, oBase, oModel, oKey, oOn, oClear,
                    { oProv = it }, { oBase = it }, { oModel = it }, { oKey = it }, { oOn = it }, { oClear = it })
                if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = if (msgErr) KbRed else KbGreen,
                    modifier = Modifier.padding(vertical = 4.dp))
                TextButton(onClick = { save() }, enabled = !saving) { Text("保存全部", fontSize = 13.sp) }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun CapSection(
    label: String, prov: String, base: String, model: String, key: String, on: Boolean, clear: Boolean,
    onProv: (String) -> Unit, onBase: (String) -> Unit, onModel: (String) -> Unit, onKey: (String) -> Unit,
    onEnabled: (Boolean) -> Unit, onClear: (Boolean) -> Unit,
) {
    KbCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                if (model.isNotBlank()) Text("已配置", fontSize = 11.sp, color = KbGreen)
                Spacer(Modifier.weight(1f))
                Text("启用", fontSize = 12.sp)
                Switch(checked = on, onCheckedChange = onEnabled)
            }
            OutlinedTextField(value = prov, onValueChange = onProv, singleLine = true, label = { Text("provider", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = base, onValueChange = onBase, singleLine = true, label = { Text("baseUrl", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = model, onValueChange = onModel, singleLine = true, label = { Text("模型名", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = key, onValueChange = onKey, singleLine = true,
                    label = { Text(if (clear) "将清空密钥" else "API Key（留空不改）", fontSize = 11.sp) },
                    modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                KbChip("清空密钥", selected = clear, onClick = { onClear(!clear) })
            }
        }
    }
}

@Composable
fun AiFeedbackScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var days by remember { mutableIntStateOf(7) }
    var stats by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(tick, days) {
        loading = true; err = ""
        try { stats = KbApi.adminAiFeedback(days) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载失败" } finally { loading = false }
    }

    fun mark(question: String, status: String) {
        // 必须和服务端 missKey 逐字一致：Java 的 String.trim() 只去 <= U+0020 的字符，
        // Kotlin 的 trim() 连不间断空格 / 全角空格一起去，两边算出的 key 会对不上、点了没反应
        val key = "m:" + question.trim { it <= ' ' }.take(120)
        scope.launch {
            try {
                KbApi.adminAiSaveFeedbackAction(key, status, "")
                msg = if (status.isEmpty()) "已重开" else "已标记"
                tick++
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "操作失败：" + (e.message ?: "") }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "AI 反馈工作台", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (d in listOf(7, 30, 90)) KbChip("${d}天", selected = days == d, onClick = { days = d })
        }
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = if (msgErr) KbRed else KbGreen,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        when {
            loading && stats == null -> KbLoading()
            err.isNotEmpty() -> KbError("反馈统计加载失败：$err", onRetry = { tick++ })
            stats == null -> KbEmpty("🤖", "暂无反馈统计")
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                // 用 ?: return@Column 兜住：stats 是委托状态，!! 在分支顺序调整后会直接崩
                val st = stats ?: return@Column
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Kpi("反馈总数", "${st.optInt("total", 0)}", Modifier.weight(1f))
                    Kpi("知识库问答", "${st.optInt("kbTotal", 0)}", Modifier.weight(1f))
                    Kpi("命中率", "${st.optInt("hitRate", 0)}%", Modifier.weight(1f))
                    Kpi("赞 / 踩", "${st.optInt("positive", 0)} / ${st.optInt("negative", 0)}", Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Text("高频未命中问题（近 ${st.optInt("days", days)} 天）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                val top = st.optJSONArray("topMissed")
                if (top == null || top.length() == 0) Text("暂无未命中记录", fontSize = 12.sp, color = KbTextDim, modifier = Modifier.padding(vertical = 6.dp))
                if (top != null) for (idx in 0 until top.length()) {
                    val m = top.optJSONObject(idx) ?: continue
                    val q = js(m, "question")
                    val status = js(m, "status")
                    val count = m.optLong("count", 0)
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(q, fontSize = 13.sp, maxLines = 2)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("命中失败 ${count} 次", fontSize = 11.sp, color = KbTextDim)
                            Spacer(Modifier.width(8.dp))
                            if (status.isNotEmpty()) Text(if (status == "done") "已处理" else "已忽略", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            if (m.optBoolean("recurred", false)) Text("处理后仍复现", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                            else if (m.optBoolean("verified", false)) Text("已生效", fontSize = 11.sp, color = KbGreen)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { mark(q, "done") }) { Text("已处理", fontSize = 12.sp) }
                            TextButton(onClick = { mark(q, "ignored") }) { Text("忽略", fontSize = 12.sp) }
                            if (status.isNotEmpty()) TextButton(onClick = { mark(q, "") }) { Text("重开", fontSize = 12.sp) }
                        }
                    }
                    HorizontalDivider()
                }
                Spacer(Modifier.height(10.dp))
                Text("最近未命中（原始问法）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                val recent = st.optJSONArray("recentMissed")
                if (recent == null || recent.length() == 0) Text("暂无", fontSize = 12.sp, color = KbTextDim, modifier = Modifier.padding(vertical = 6.dp))
                if (recent != null) for (idx in 0 until recent.length()) {
                    val r = recent.optJSONObject(idx) ?: continue
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(formatDateTime(js(r, "createdAt")), fontSize = 11.sp, color = KbTextDim, modifier = Modifier.width(96.dp))
                        Text(js(r, "question"), fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        val mode = js(r, "mode"); if (mode.isNotEmpty()) Text(mode, fontSize = 10.5.sp, color = KbTextDim)
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun Kpi(label: String, value: String, modifier: Modifier = Modifier) {
    KbCard(modifier) {
        Column(Modifier.padding(10.dp)) {
            Text(label, fontSize = 10.5.sp, color = KbTextDim)
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}