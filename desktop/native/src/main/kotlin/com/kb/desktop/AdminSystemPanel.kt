package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * 系统设置组（第 1 部分）：系统状态 + 通知外发（2026-12-02）。
 *
 * - 系统状态：`GET /api/admin/system/redis`（需 SYSTEM_STATUS_VIEW / CORE_MAINTAIN / ADMIN）
 *   + `POST /api/admin/system/redis/toggle` 热开关。
 * - 通知外发：`GET/PUT /api/admin/notify/webhook`（**仅完全管理员**）+ `POST .../test`。
 *   url / secret 传空表示「不改原值」（后端约定），界面要明确提示这一点。
 */

@Composable
private fun SysRow(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.width(110.dp))
        Text(value.ifBlank { "—" }, fontSize = 12.sp, color = valueColor ?: KbTextMain)
    }
}

@Composable
internal fun SystemStatusTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<ApiClient.RedisStatus?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var toggling by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            st = api.adminRedisStatus(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun toggle(enabled: Boolean) {
        if (toggling) return
        toggling = true
        note = ""
        scope.launch {
            try {
                api.adminToggleRedis(session.token, enabled)
                note = if (enabled) "已启用 Redis（热生效）" else "已关闭 Redis，降级为内存存储（热生效）"
                tick++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "切换失败：" + (e.message ?: "未知错误")
            } finally {
                toggling = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AdminHeader("系统状态", "键值存储（Redis / 内存）与运行信息", onRefresh = { tick++ })
        when {
            loading -> Box(Modifier.fillMaxWidth()) { KbSkeletonList(rows = 6) }
            err != null -> AdminError(err ?: "", { tick++ })
            else -> {
                val s = st ?: return@Column
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(AdminRailBg)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Redis 开关", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (s.enabled) "已启用" else "已关闭",
                                fontSize = 11.sp,
                                color = if (s.enabled) KbPrimary else KbTextSub,
                            )
                            Spacer(Modifier.weight(1f))
                            Switch(checked = s.enabled, enabled = !toggling, onCheckedChange = { toggle(it) })
                        }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = KbBorder)
                        SysRow("当前后端", s.backend.ifBlank { "—" })
                        SysRow(
                            "连接状态",
                            if (s.connected) "已连接" else "未连接",
                            if (s.connected) KbPrimary else AdminErrRed,
                        )
                        if (s.message.isNotBlank()) SysRow("说明", s.message)
                        if (s.error.isNotBlank()) SysRow("错误", s.error, AdminErrRed)
                        if (s.connected) {
                            SysRow("版本 / 模式", listOf(s.version, s.mode).filter { it.isNotBlank() }.joinToString(" / "))
                            SysRow("运行天数", s.uptimeDays)
                            SysRow("内存（已用 / 峰值 / 上限）", listOf(s.usedMemory, s.peakMemory, s.maxMemory).joinToString(" / "))
                            SysRow("键数量", s.dbSize?.toString() ?: "—")
                            if (s.keys.isNotEmpty()) {
                                SysRow(
                                    "键分类",
                                    "限流 ${s.keys["rateLimit"] ?: 0} · 登录态 ${s.keys["loginState"] ?: 0} · 练习 ${s.keys["practiceSession"] ?: 0} · 其他 ${s.keys["other"] ?: 0}",
                                )
                            } else if (s.keysNote.isNotBlank()) {
                                SysRow("键分类", s.keysNote)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (note.isNotEmpty()) {
                        Text(
                            note,
                            fontSize = 11.5.sp,
                            color = if (note.startsWith("已")) KbPrimary else AdminErrRed,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        "关闭 Redis 后：限流、第三方登录 state、练习会话退化为进程内存，重启即丢；缓存查询直接回源数据库。Redis 里的旧键不会被删，重新打开还能用。",
                        fontSize = 10.5.sp,
                        color = KbTextSub,
                    )
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
internal fun NotifyWebhookTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var cfg by remember { mutableStateOf<ApiClient.WebhookConfig?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }

    var enabled by remember { mutableStateOf(false) }
    var type by remember { mutableStateOf("wecom") }
    var url by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            val c = api.adminWebhookConfig(session.token)
            cfg = c
            enabled = c.enabled
            type = c.type.ifBlank { "wecom" }
            // url / secret 只显示占位提示，不回填原值（后端也只回脱敏）
            url = ""
            secret = ""
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun save() {
        if (saving) return
        saving = true
        note = ""
        scope.launch {
            try {
                api.adminSaveWebhook(session.token, enabled, type, url.trim(), secret.trim())
                note = "已保存"
                tick++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "保存失败：" + (e.message ?: "未知错误")
            } finally {
                saving = false
            }
        }
    }

    fun test() {
        if (testing) return
        testing = true
        note = ""
        scope.launch {
            try {
                val r = api.adminTestWebhook(session.token)
                note = (if (r.ok) "测试成功：" else "测试失败：") + r.message
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "测试失败：" + (e.message ?: "未知错误")
            } finally {
                testing = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AdminHeader("通知外发", "企业微信群机器人 / 钉钉群机器人（仅完全管理员）", onRefresh = { tick++ })
        when {
            loading -> Box(Modifier.fillMaxWidth()) { KbSkeletonList(rows = 5) }
            err != null -> AdminError(err ?: "", { tick++ })
            else -> {
                val c = cfg
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("启用通知外发", fontSize = 12.5.sp, color = KbTextMain)
                        Spacer(Modifier.width(10.dp))
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("类型", fontSize = 11.sp, color = KbTextSub)
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SortChip("企业微信群机器人", type == "wecom") { type = "wecom" }
                        SortChip("钉钉群机器人", type == "dingtalk") { type = "dingtalk" }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("Webhook 地址", fontSize = 11.sp) },
                        placeholder = {
                            Text(
                                if (c?.hasUrl == true) "已配置：${c.urlMasked}（留空不改）" else "https://…",
                                fontSize = 11.sp,
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = secret,
                        onValueChange = { secret = it },
                        label = { Text("加签密钥（钉钉需要；留空不改）", fontSize = 11.sp) },
                        placeholder = {
                            Text(if (c?.hasSecret == true) "已配置（留空不改）" else "可选", fontSize = 11.sp)
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "url / 密钥留空表示保持原值；两项都填了才有意义。「测试」会用当前已保存的配置发一条消息，请先保存。",
                        fontSize = 10.5.sp, color = KbTextSub,
                    )
                    Spacer(Modifier.height(10.dp))
                    if (note.isNotEmpty()) {
                        Text(
                            note,
                            fontSize = 11.5.sp,
                            color = if (note.startsWith("已保存") || note.startsWith("测试成功")) KbPrimary else AdminErrRed,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KbPrimaryAction(if (saving) "保存中…" else "保存", enabled = !saving) { save() }
                        Spacer(Modifier.width(8.dp))
                        KbGhostAction(if (testing) "测试中…" else "发送测试消息", enabled = !testing) { test() }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}