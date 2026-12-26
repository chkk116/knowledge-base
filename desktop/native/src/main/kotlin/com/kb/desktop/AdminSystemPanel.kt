package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.Color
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
private fun SysRow(label: String, value: String, valueColor: Color? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = KbTextSub, modifier = Modifier.width(136.dp))
        SelectionContainer(Modifier.weight(1f)) {
            Text(value.ifBlank { "—" }, fontSize = 12.5.sp, color = valueColor ?: KbTextMain)
        }
    }
}

@Composable
private fun SysKpiCard(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(title, fontSize = 11.sp, color = KbTextSub)
        Spacer(Modifier.height(4.dp))
        Text(
            value.ifBlank { "—" },
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = KbTextMain,
        )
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

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("系统状态", "键值存储（Redis / 内存）与运行信息", onRefresh = { tick++ })
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 6) }
            err != null -> AdminError(err ?: "", { tick++ })
            else -> {
                val s = st ?: return@Column
                Box(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier.fillMaxWidth().widthIn(max = 880.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 顶部开关与连接状态总览卡
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Redis 键值存储", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                    Spacer(Modifier.width(10.dp))
                                    AdminChip(
                                        text = when {
                                            !s.enabled -> "已关闭（进程内存）"
                                            s.connected -> "已连接"
                                            else -> "未连接"
                                        },
                                        bg = when {
                                            !s.enabled -> Color(0xFFF1F5F9)
                                            s.connected -> Color(0xFFF0FDF4)
                                            else -> Color(0xFFFEF2F2)
                                        },
                                        fg = when {
                                            !s.enabled -> KbTextSub
                                            s.connected -> Color(0xFF15803D)
                                            else -> AdminErrRed
                                        },
                                    )
                                    if (s.backend.isNotBlank()) {
                                        Spacer(Modifier.width(6.dp))
                                        AdminChip(s.backend, KbPrimary.copy(alpha = 0.1f), KbPrimary)
                                    }
                                }
                                if (s.message.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(s.message, fontSize = 11.5.sp, color = KbTextSub)
                                }
                            }
                            Switch(checked = s.enabled, enabled = !toggling, onCheckedChange = { toggle(it) })
                        }

                        if (s.error.isNotBlank()) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFFEF2F2))
                                    .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text("错误：${s.error}", fontSize = 12.sp, color = AdminErrRed)
                            }
                        }

                        if (s.connected) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                SysKpiCard("运行天数", s.uptimeDays.ifBlank { "—" }, Modifier.weight(1f))
                                SysKpiCard("键总数", s.dbSize?.toString() ?: "—", Modifier.weight(1f))
                                SysKpiCard("已用内存", s.usedMemory.ifBlank { "—" }, Modifier.weight(1f))
                                SysKpiCard("峰值内存", s.peakMemory.ifBlank { "—" }, Modifier.weight(1f))
                            }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                                    .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 18.dp, vertical = 10.dp),
                            ) {
                                SysRow("版本 / 模式", listOf(s.version, s.mode).filter { it.isNotBlank() }.joinToString(" / "))
                                HorizontalDivider(color = KbBorder.copy(alpha = 0.6f))
                                SysRow("内存上限", s.maxMemory.ifBlank { "未限制" })
                                HorizontalDivider(color = KbBorder.copy(alpha = 0.6f))
                                if (s.keys.isNotEmpty()) {
                                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("键分类分布", fontSize = 12.sp, color = KbTextSub, modifier = Modifier.width(136.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            AdminChip("限流 ${s.keys["rateLimit"] ?: 0}", KbPrimary.copy(alpha = 0.1f), KbPrimary)
                                            AdminChip("登录态 ${s.keys["loginState"] ?: 0}", Color(0xFFF0FDFA), Color(0xFF0F766E))
                                            AdminChip("练习 ${s.keys["practiceSession"] ?: 0}", Color(0xFFFFFBEB), Color(0xFFB45309))
                                            AdminChip("其他 ${s.keys["other"] ?: 0}", Color(0xFFF1F5F9), KbTextSub)
                                        }
                                    }
                                } else if (s.keysNote.isNotBlank()) {
                                    SysRow("键分类", s.keysNote)
                                }
                            }
                        }

                        if (note.isNotEmpty()) {
                            val ok = note.startsWith("已")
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

                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFF8FAFC))
                                .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                "关闭 Redis 后：限流、第三方登录 state、练习会话退化为进程内存，重启即丢；缓存查询直接回源数据库。Redis 里的旧键不会被删，重新打开还能用。",
                                fontSize = 11.sp,
                                color = KbTextSub,
                                lineHeight = 17.sp,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }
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

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("通知外发", "企业微信群机器人 / 钉钉群机器人（仅完全管理员）", onRefresh = { tick++ })
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 5) }
            err != null -> AdminError(err ?: "", { tick++ })
            else -> {
                val c = cfg
                Box(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier.fillMaxWidth().widthIn(max = 820.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("启用通知外发", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                Spacer(Modifier.width(10.dp))
                                AdminChip(
                                    if (enabled) "已启用" else "未启用",
                                    if (enabled) Color(0xFFF0FDF4) else Color(0xFFF1F5F9),
                                    if (enabled) Color(0xFF15803D) else KbTextSub,
                                )
                                Spacer(Modifier.weight(1f))
                                Switch(checked = enabled, onCheckedChange = { enabled = it })
                            }
                            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = KbBorder.copy(alpha = 0.7f))
                            Text("机器人类型", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SortChip("企业微信群机器人", type == "wecom") { type = "wecom" }
                                SortChip("钉钉群机器人", type == "dingtalk") { type = "dingtalk" }
                            }
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = url,
                                onValueChange = { url = it },
                                label = { Text("Webhook 地址", fontSize = 11.5.sp) },
                                placeholder = {
                                    Text(
                                        if (c?.hasUrl == true) "已配置：${c.urlMasked}（留空不改）" else "https://…",
                                        fontSize = 11.5.sp,
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = secret,
                                onValueChange = { secret = it },
                                label = { Text("加签密钥（钉钉需要；留空不改）", fontSize = 11.5.sp) },
                                placeholder = {
                                    Text(if (c?.hasSecret == true) "已配置（留空不改）" else "可选", fontSize = 11.5.sp)
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "URL / 密钥留空表示保持原值；「发送测试消息」会使用当前已保存的配置，请先保存。",
                                fontSize = 11.sp,
                                color = KbTextSub,
                            )
                        }

                        if (note.isNotEmpty()) {
                            val ok = note.startsWith("已保存") || note.startsWith("测试成功")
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

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AdminButton(if (saving) "保存中…" else "保存配置", primary = true, enabled = !saving) { save() }
                            Spacer(Modifier.width(8.dp))
                            AdminButton(if (testing) "测试中…" else "发送测试消息", enabled = !testing) { test() }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}