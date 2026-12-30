package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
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
 * 管理 → 功能开关 / 系统状态（App，2026-12-09）。
 *
 * 功能开关：GET /api/admin/features、PUT /{key}（enabled 切换；closeMode/维护公告/预计恢复）。
 * 系统状态：GET /api/admin/system/redis、POST /redis/toggle（热开关，不重启）。
 */

/** org.json 的 optString 对 JSONObject.NULL 会返回字面量 "null"（N155 同类坑），统一过滤。 */
private fun safeStr(o: JSONObject, key: String): String {
    if (!o.has(key) || o.isNull(key)) return ""
    return o.optString(key, "").takeUnless { it == "null" } ?: ""
}

@Composable
fun FeaturesScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var flags by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var editTarget by remember { mutableStateOf<JSONObject?>(null) }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try { flags = KbApi.adminFeatures().objects() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载失败" } finally { loading = false }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "功能开关", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = if (msgErr) KbRed else KbGreen,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("功能开关加载失败：$err", onRetry = { tick++ })
            flags.isEmpty() -> KbEmpty("🔧", "暂无功能开关")
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(flags, key = { i, f -> safeStr(f, "featureKey").ifBlank { "#$i" } }) { _, f ->
                    val key = safeStr(f, "featureKey")
                    val enabled = f.optBoolean("enabled", true)
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(safeStr(f, "label").ifBlank { key }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text("$key · ${safeStr(f, "groupKey").ifBlank { "core" }}", fontSize = 11.sp, color = KbTextDim)
                                }
                                Switch(checked = enabled, onCheckedChange = { on ->
                                    scope.launch {
                                        try {
                                            KbApi.adminFeatureUpdate(key, on)
                                            msg = if (on) "已开启「${safeStr(f, "label")}」" else "已关闭「${safeStr(f, "label")}」"; msgErr = false
                                            tick++
                                        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "操作失败：" + (e.message ?: ""); msgErr = true }
                                    }
                                })
                            }
                            val desc = safeStr(f, "description")
                            if (desc.isNotBlank()) Text(desc, fontSize = 11.5.sp, color = KbTextDim, modifier = Modifier.padding(top = 2.dp))
                            val cm = safeStr(f, "closeMode").ifBlank { "HIDDEN" }
                            val mm = safeStr(f, "maintenanceMsg")
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                                Text("关闭模式：$cm", fontSize = 11.sp, color = KbTextDim)
                                if (mm.isNotBlank()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "公告：$mm",
                                        fontSize = 11.sp,
                                        color = KbTextDim,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                TextButton(onClick = { editTarget = f }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("维护信息", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }
    }

    editTarget?.let { f ->
        var closeMode by remember { mutableStateOf(safeStr(f, "closeMode").ifBlank { "HIDDEN" }) }
        var mMsg by remember { mutableStateOf(safeStr(f, "maintenanceMsg")) }
        var restoreAt by remember { mutableStateOf(safeStr(f, "expectedRestoreAt")) }
        var saving by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("维护信息 · ${safeStr(f, "label")}") },
            text = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("关闭模式", fontSize = 12.sp)
                        KbChip("HIDDEN", selected = closeMode == "HIDDEN", onClick = { closeMode = "HIDDEN" })
                        KbChip("MAINTENANCE", selected = closeMode == "MAINTENANCE", onClick = { closeMode = "MAINTENANCE" })
                    }
                    OutlinedTextField(value = mMsg, onValueChange = { mMsg = it }, label = { Text("维护公告（关闭时展示）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(value = restoreAt, onValueChange = { restoreAt = it }, singleLine = true, label = { Text("预计恢复 yyyy-MM-ddTHH:mm", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        try {
                            KbApi.adminFeatureUpdate(
                                f.optString("featureKey"),
                                // 用列表里的当前值：对话框里的快照可能是几分钟前的，会把别人刚做的切换覆盖回去
                                flags.firstOrNull { it.optString("featureKey") == f.optString("featureKey") }
                                    ?.optBoolean("enabled", f.optBoolean("enabled", true))
                                    ?: f.optBoolean("enabled", true),
                                closeMode = closeMode, maintenanceMsg = mMsg,
                                expectedRestoreAt = restoreAt.ifBlank { null },
                            )
                            msg = "已保存维护信息"; msgErr = false; editTarget = null; tick++
                        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "保存失败：" + (e.message ?: ""); msgErr = true } finally { saving = false }
                    }
                }) { Text(if (saving) "保存中…" else "保存") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("取消") } },
        )
    }
}

@Composable
fun SystemStatusScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try { info = KbApi.adminSystemRedis() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载失败" } finally { loading = false }
    }

    fun s(o: JSONObject, k: String): String = if (!o.has(k) || o.isNull(k)) "" else o.optString(k, "")

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "系统状态", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = if (msgErr) KbRed else KbGreen,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("系统状态加载失败：$err", onRetry = { tick++ })
            info == null -> KbEmpty("🖥️", "暂无系统状态")
            else -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val o = info!!
                val enabled = o.optBoolean("enabled", false)
                KbCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Redis 键值存储", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("后端：${s(o, "backend")} · 已连接：${o.optBoolean("connected", false)}", fontSize = 11.5.sp, color = KbTextDim)
                        }
                        Text(if (enabled) "已启用" else "已停用", fontSize = 11.5.sp, color = if (enabled) KbGreen else KbRed)
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = enabled, onCheckedChange = { on ->
                            scope.launch {
                                try { KbApi.adminToggleRedis(on); msg = if (on) "已启用 Redis" else "已停用 Redis"; msgErr = false; tick++ }
                                catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "切换失败：" + (e.message ?: ""); msgErr = true }
                            }
                        })
                    }
                }
                InfoCard("运行信息", listOf(
                    "版本" to s(o, "version"),
                    "模式" to s(o, "mode"),
                    "运行天数" to s(o, "uptimeDays"),
                    "已用内存" to s(o, "usedMemory"),
                    "峰值内存" to s(o, "peakMemory"),
                    "内存上限" to s(o, "maxMemory"),
                    "键数量" to s(o, "dbSize"),
                    "错误" to s(o, "error"),
                    "说明" to s(o, "message"),
                    "更新时间" to formatDateTime(s(o, "updatedAt")),
                ))
                o.optJSONObject("keys")?.let { keys ->
                    val rows = ArrayList<Pair<String, String>>()
                    keys.keys().forEach { k -> rows.add(k to keys.optString(k, "")) }
                    InfoCard("键分布", rows)
                }
                Text("关掉 Redis 后，限流 / 登录态 / 练习会话改为进程内存，不跨重启保留；缓存退化直查数据库。旧键不删，重开可用。", fontSize = 11.sp, color = KbTextDim)
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, rows: List<Pair<String, String>>) {
    val nonEmpty = rows.filter { it.second.isNotBlank() }
    if (nonEmpty.isEmpty()) return
    KbCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            nonEmpty.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                    Text(k, fontSize = 11.5.sp, color = KbTextDim, modifier = Modifier.width(90.dp))
                    Text(v, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun NotifyWebhookScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var type by remember { mutableStateOf("wecom") }
    var url by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try {
            val c = KbApi.adminNotifyWebhook()
            config = c
            enabled = c.optBoolean("enabled", false)
            type = c.optString("type", "wecom")
            // url / secret 后端只回脱敏标记，绝不明文回填：留空 = 不改原值
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载失败" } finally { loading = false }
    }

    fun save() {
        if (saving) return
        saving = true; msg = ""
        scope.launch {
            try {
                KbApi.adminSaveNotifyWebhook(enabled, type.trim(), url.trim(), secret.trim())
                msg = "已保存（地址/密钥留空则保持原值）"; url = ""; secret = ""; tick++
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "保存失败：" + (e.message ?: ""); msgErr = true } finally { saving = false }
        }
    }
    fun test() {
        if (testing) return
        testing = true; msg = ""
        scope.launch {
            try {
                val r = KbApi.adminTestNotifyWebhook()
                msg = if (r.optBoolean("ok", false)) "测试消息已发送"
                else "测试失败：" + r.optString("error", r.optString("message", "未知原因"))
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "测试失败：" + (e.message ?: "") } finally { testing = false }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "通知外发", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = if (msgErr) KbRed else KbGreen,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("通知外发加载失败：$err", onRetry = { tick++ })
            else -> {
                val c = config
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KbCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("启用 Webhook", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Switch(checked = enabled, onCheckedChange = { enabled = it })
                            }
                            Text("把评论 / 私信 / 公告等通知外发到企业微信、飞书等 Webhook；仅完全管理员可配置。", fontSize = 11.sp, color = KbTextDim)
                        }
                    }
                    OutlinedTextField(value = type, onValueChange = { type = it }, singleLine = true,
                        label = { Text("类型（wecom / feishu …）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    val masked = c?.let { safeStr(it, "urlMasked") }.orEmpty()
                    val hasUrl = c?.optBoolean("hasUrl", false) == true
                    val hasSecret = c?.optBoolean("hasSecret", false) == true
                    OutlinedTextField(value = url, onValueChange = { url = it }, singleLine = true,
                        label = { Text(if (hasUrl) "Webhook 地址（当前 ${masked}，留空不改）" else "Webhook 地址（http/https）", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = secret, onValueChange = { secret = it }, singleLine = true,
                        label = { Text(if (hasSecret) "签名密钥（已配置，留空不改）" else "签名密钥（可选）", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 13.sp) }
                        TextButton(onClick = { test() }, enabled = !testing) { Text(if (testing) "测试中…" else "发送测试消息", fontSize = 13.sp) }
                    }
                }
            }
        }
    }
}