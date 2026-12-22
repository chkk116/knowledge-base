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
import androidx.compose.foundation.verticalScroll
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
 * 集成中心 · TRTC Chat 离线推送（2026-12-02）。
 *
 * `GET/PUT /api/admin/integrations/trtc-chat` + `POST …/test`，**仅 ADMIN**。
 * 消息本体走自有后端；开启后 App 离线时经腾讯厂商通道发「你有新私信」。
 * 未配置 / 未启用对主流程零影响。密钥 AES 加密、回显脱敏（`****尾4位`），保存时传空 = 保留原值。
 */
@Composable
internal fun IntegrationTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var configured by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    /** 服务端当前保存的启停状态：用来区分「已启用」和「改了还没保存」 */
    var lastSavedEnabled by remember { mutableStateOf(false) }
    var sdkAppId by remember { mutableStateOf("") }
    var secretKey by remember { mutableStateOf("") }
    var adminId by remember { mutableStateOf("administrator") }
    var maskedKey by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(session.server, session.token, reload) {
        loading = true
        err = null
        try {
            val c = api.adminTrtcConfig(session.token)
            configured = c.configured
            enabled = c.enabled
            lastSavedEnabled = c.enabled
            sdkAppId = c.sdkAppId
            adminId = c.adminId.ifBlank { "administrator" }
            maskedKey = c.secretKey
            secretKey = ""
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载集成配置失败"
        } finally {
            loading = false
        }
    }

    fun save() {
        if (saving) return
        val sid = sdkAppId.trim()
        if (sid.isEmpty() || !sid.all { it.isDigit() }) {
            note = "SDKAppID 是控制台分配的一串纯数字"; return
        }
        val aid = adminId.trim()
        if (aid.isEmpty()) { note = "管理员账号不能为空（TRTC 登录签名要用）"; return }
        if (!configured && secretKey.isBlank()) { note = "首次配置必须填写 SecretKey"; return }
        saving = true
        note = ""
        scope.launch {
            try {
                api.adminSaveTrtc(session.token, enabled, sid, secretKey.trim(), aid)
                note = "已保存"
                reload++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "保存失败：" + (e.message ?: "请检查网络")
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
                val uid = api.adminTestTrtc(session.token)
                note = "测试消息已发送，TRTC 账号 $uid"
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "测试失败：" + (e.message ?: "详见后端日志")
            } finally {
                testing = false
            }
        }
    }

    val shape = RoundedCornerShape(12.dp)
    // 标签说的是「服务端现在是什么状态」：开关只是本地未保存的值，没保存就不该显示绿字。
    // configured 为假时即使开关拨到开也不能算启用（没有 SecretKey 根本发不出去）
    val savedEnabled = if (configured) lastSavedEnabled else false
    val statusText = when {
        !configured -> "未配置"
        enabled != lastSavedEnabled -> if (savedEnabled) "已启用 · 有改动未保存" else "未启用 · 有改动未保存"
        savedEnabled -> "已启用"
        else -> "未启用"
    }
    val statusTone = if (savedEnabled) KbTone.Success else KbTone.Neutral

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("集成中心", "可选第三方能力；未配置或私有部署不启用时对主流程零影响", onRefresh = { reload++ })
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 6) }
            err != null -> AdminError(err ?: "", { reload++ })
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.fillMaxWidth().widthIn(max = 840.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 说明条
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(KbPrimary.copy(alpha = 0.06f))
                            .border(1.dp, KbPrimary.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Column {
                            Text("TRTC Chat 离线推送（可选集成）", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            Text(
                                "消息本体永远走本站后端。开启后，App 用户离线时通过腾讯厂商通道收到「你有新私信」的系统通知；未配置时不启用即完全无影响。",
                                fontSize = 11.sp, color = KbTextSub, modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Color.White)
                            .border(1.dp, KbBorder, shape)
                            .padding(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("腾讯云 Chat（TRTC）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            Spacer(Modifier.width(8.dp))
                            KbTag(statusText, statusTone)
                            Spacer(Modifier.weight(1f))
                            Text("免费版：1000 月活 / 每日 1000 条 REST", fontSize = 10.5.sp, color = KbTextSub)
                        }
                        Spacer(Modifier.height(14.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("启用推送", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(96.dp))
                            Switch(checked = enabled, onCheckedChange = { enabled = it })
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("SDKAppID", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(96.dp))
                            OutlinedTextField(
                                value = sdkAppId,
                                onValueChange = { sdkAppId = it },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                placeholder = { Text("控制台应用信息页的一串数字", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("SecretKey", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(96.dp))
                            OutlinedTextField(
                                value = secretKey,
                                onValueChange = { secretKey = it },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                visualTransformation = PasswordVisualTransformation(),
                                placeholder = {
                                    Text(
                                        if (configured) "留空 = 不修改原值（当前 ${maskedKey.ifBlank { "已配置" }}）"
                                        else "控制台「显示密钥」，首次必填",
                                        fontSize = 11.sp,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("管理员账号", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(96.dp))
                            OutlinedTextField(
                                value = adminId,
                                onValueChange = { adminId = it },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                placeholder = { Text("administrator（默认）", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AdminButton(if (saving) "保存中…" else "保存配置", primary = true, enabled = !saving) { save() }
                            AdminButton(
                                label = if (testing) "测试中…" else "测试连接",
                                enabled = !testing && configured,
                            ) { test() }
                            Text("测试会给当前管理员的 TRTC 账号发一条自定义消息（发送前请先保存）", fontSize = 10.5.sp, color = KbTextSub)
                        }
                        if (note.isNotEmpty()) {
                            val ok = note.startsWith("已") || note.contains("已发送")
                            Spacer(Modifier.height(12.dp))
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
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}