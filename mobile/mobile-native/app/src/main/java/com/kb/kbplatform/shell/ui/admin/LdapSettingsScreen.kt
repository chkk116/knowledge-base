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
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch

/**
 * 管理 → 企业登录（LDAP/AD，App，2026-12-12）。
 *
 * `GET/PUT /api/admin/sso/ldap`（bindPassword 空=不改）+ `POST …/ldap/test`，仅完全管理员（ADMIN）。
 * OIDC / 微信 / QQ / GitHub / Gitee / WPS 依赖浏览器跳转 + 票据回跳，App 原生登录页无法完成，
 * 只在这里配置 LDAP；其余身份源请用桌面/Web 后台。
 */
@Composable
fun LdapSettingsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var baseDn by remember { mutableStateOf("") }
    var userFilter by remember { mutableStateOf("(sAMAccountName={0})") }
    var bindDn by remember { mutableStateOf("") }
    var bindPassword by remember { mutableStateOf("") }
    var hasBindPassword by remember { mutableStateOf(false) }
    var attrMail by remember { mutableStateOf("mail") }
    var attrName by remember { mutableStateOf("displayName") }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try {
            val c = KbApi.adminLdapConfig()
            enabled = c.optBoolean("enabled", false)
            url = c.str("url")
            baseDn = c.str("baseDn")
            userFilter = c.str("userFilter").ifBlank { "(sAMAccountName={0})" }
            bindDn = c.str("bindDn")
            hasBindPassword = c.optBoolean("hasBindPassword", false)
            attrMail = c.str("attrMail").ifBlank { "mail" }
            attrName = c.str("attrName").ifBlank { "displayName" }
            bindPassword = ""
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载 LDAP 配置失败" } finally { loading = false }
    }

    fun save() {
        if (saving) return
        saving = true; msg = ""
        scope.launch {
            try {
                KbApi.adminSaveLdap(enabled, url.trim(), baseDn.trim(), userFilter.trim(), bindDn.trim(),
                    bindPassword, attrMail.trim(), attrName.trim())
                msg = "已保存（绑定密码留空则保持原值）"; bindPassword = ""; tick++
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }
    fun test() {
        if (testing) return
        testing = true; msg = ""
        scope.launch {
            try {
                val r = KbApi.adminTestLdap()
                msg = if (r.optBoolean("ok", false)) "连接成功：" + r.str("message")
                else "连接失败：" + r.str("message", "未知原因")
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "测试失败：" + (e.message ?: "") } finally { testing = false }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(title = "企业登录", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("LDAP 配置加载失败：$err", onRetry = { tick++ })
            else -> Column(Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("LDAP / AD 域账号登录（App 原生登录页可用）。OIDC 与微信/QQ/GitHub/Gitee/WPS 走浏览器跳转，请在桌面或 Web 后台配置。", fontSize = 11.5.sp, color = KbTextDim)
                KbCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("启用域账号登录", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Switch(checked = enabled, onCheckedChange = { enabled = it })
                        }
                        OutlinedTextField(value = url, onValueChange = { url = it }, singleLine = true,
                            label = { Text("LDAP 地址（ldap://host:389）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = baseDn, onValueChange = { baseDn = it }, singleLine = true,
                            label = { Text("Base DN", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = userFilter, onValueChange = { userFilter = it }, singleLine = true,
                            label = { Text("用户过滤（{0} 为账号占位）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = bindDn, onValueChange = { bindDn = it }, singleLine = true,
                            label = { Text("服务账号 DN（可选）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = bindPassword, onValueChange = { bindPassword = it }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text(if (hasBindPassword) "服务账号密码（已配置，留空不改）" else "服务账号密码（可选）", fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = attrMail, onValueChange = { attrMail = it }, singleLine = true,
                                label = { Text("邮箱属性", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = attrName, onValueChange = { attrName = it }, singleLine = true,
                                label = { Text("姓名属性", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 13.sp) }
                            TextButton(onClick = { test() }, enabled = !testing) { Text(if (testing) "测试中…" else "测试连接", fontSize = 13.sp) }
                        }
                    }
                }
                if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp,
                    color = if (msg.startsWith("已") || msg.startsWith("连接成功")) KbGreen else KbRed)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}