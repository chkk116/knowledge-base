package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch

/**
 * 管理 → 邮件设置（SMTP，App，2026-12-12）。
 *
 * `GET/PUT /api/admin/mail/config`（password 空=不改）、`POST /api/admin/mail/test {to}`。
 * 权限 SITE_SETTINGS_MANAGE | CORE_MAINTAIN。模板编辑 / 密码重置仍是桌面或 Web 能力，本轮不做。
 */
@Composable
fun MailSettingsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("465") }
    var encryption by remember { mutableStateOf("SSL") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var fromName by remember { mutableStateOf("") }
    var fromAddress by remember { mutableStateOf("") }
    var passwordSet by remember { mutableStateOf(false) }
    var configured by remember { mutableStateOf(false) }
    var testTo by remember { mutableStateOf("") }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try {
            val c = KbApi.adminMailConfig()
            enabled = c.optBoolean("enabled", false)
            host = c.str("host")
            port = c.optInt("port", 465).takeIf { it > 0 }?.toString() ?: "465"
            encryption = c.str("encryption").ifBlank { "SSL" }
            username = c.str("username")
            fromName = c.str("fromName")
            fromAddress = c.str("fromAddress")
            passwordSet = c.optBoolean("passwordSet", false)
            configured = c.optBoolean("configured", false)
            password = ""
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载邮件配置失败" } finally { loading = false }
    }

    fun save() {
        if (saving) return
        val p = port.trim().toIntOrNull()
        if (p == null) { msg = "端口必须是数字"; return }
        saving = true; msg = ""
        scope.launch {
            try {
                KbApi.adminSaveMailConfig(enabled, host.trim(), p, encryption, username.trim(),
                    password, fromName.trim(), fromAddress.trim())
                msg = "已保存（密码留空则保持原值）"; password = ""; tick++
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }
    fun test() {
        if (testTo.trim().isEmpty()) { msg = "请填写测试收件地址"; return }
        if (testing) return
        testing = true; msg = ""
        scope.launch {
            try { KbApi.adminTestMail(testTo.trim()); msg = "测试邮件已发送至 ${testTo.trim()}" }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "发送失败：" + (e.message ?: "") } finally { testing = false }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(title = "邮件设置", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("邮件配置加载失败：$err", onRetry = { tick++ })
            else -> Column(Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("配置系统发信 SMTP（找回密码、通知等）。密码仅服务端加密保存，不回显明文。模板与密码重置请用桌面/Web 后台。", fontSize = 11.5.sp, color = KbTextDim)
                KbCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("启用邮件服务", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (configured) Text("已配置", fontSize = 11.5.sp, color = KbGreen)
                            Spacer(Modifier.width(6.dp))
                            Switch(checked = enabled, onCheckedChange = { enabled = it })
                        }
                        OutlinedTextField(value = host, onValueChange = { host = it }, singleLine = true,
                            label = { Text("SMTP 服务器", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = port, onValueChange = { port = it.filter { c -> c.isDigit() } }, singleLine = true,
                                label = { Text("端口", fontSize = 11.sp) }, modifier = Modifier.width(120.dp))
                            OutlinedTextField(value = username, onValueChange = { username = it }, singleLine = true,
                                label = { Text("登录账号", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("加密", fontSize = 11.sp, color = KbTextDim)
                            // 取值必须与后端一致：MailService 只识别 SSL / TLS / NONE。
                            // 写成 STARTTLS 会存进一个后端不认识的值 → 既不启用 SSL 也不启用 STARTTLS
                            for (e in listOf("SSL", "TLS", "NONE")) KbChip(e, selected = encryption == e, onClick = { encryption = e })
                        }
                        OutlinedTextField(value = password, onValueChange = { password = it }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text(if (passwordSet) "密码 / 授权码（已配置，留空不改）" else "密码 / 授权码", fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = fromName, onValueChange = { fromName = it }, singleLine = true,
                                label = { Text("发件人名称", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = fromAddress, onValueChange = { fromAddress = it }, singleLine = true,
                                label = { Text("发件地址", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        }
                        TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存配置", fontSize = 13.sp) }
                    }
                }
                KbCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("发送测试邮件", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(value = testTo, onValueChange = { testTo = it }, singleLine = true,
                                label = { Text("收件地址", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { test() }, enabled = !testing) { Text(if (testing) "发送中…" else "发送测试", fontSize = 13.sp) }
                        }
                    }
                }
                if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp,
                    color = if (msg.startsWith("已") || msg.contains("已发送")) KbGreen else KbRed)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}