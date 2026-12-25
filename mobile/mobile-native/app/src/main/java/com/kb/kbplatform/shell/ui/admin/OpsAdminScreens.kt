package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 管理 → 集成中心（TRTC）/ 客户端下载（App，2026-12-12）。
 *
 * 集成中心：`GET/PUT /api/admin/integrations/trtc-chat` + `POST …/test`，**仅 ADMIN**；SecretKey 脱敏、留空不改。
 * 客户端下载：读 `GET /api/public/download-config`（默认全开），写 `PUT /api/admin/settings/download_center`（settings KV）。
 */

@Composable
fun IntegrationScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var configured by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var lastSavedEnabled by remember { mutableStateOf(false) }
    var sdkAppId by remember { mutableStateOf("") }
    var secretKey by remember { mutableStateOf("") }
    var adminId by remember { mutableStateOf("administrator") }
    var maskedKey by remember { mutableStateOf("") }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try {
            val c = KbApi.adminTrtcConfig()
            configured = c.optBoolean("configured", false)
            enabled = c.optBoolean("enabled", false)
            lastSavedEnabled = enabled
            sdkAppId = c.str("sdkAppId")
            adminId = c.str("adminId").ifBlank { "administrator" }
            maskedKey = c.str("secretKey")
            secretKey = ""
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载集成配置失败" } finally { loading = false }
    }

    fun save() {
        val sid = sdkAppId.trim()
        if (sid.isEmpty() || !sid.all { it.isDigit() }) { msg = "SDKAppID 是控制台分配的一串纯数字"; return }
        if (adminId.trim().isEmpty()) { msg = "管理员账号不能为空（TRTC 登录签名要用）"; return }
        if (!configured && secretKey.isBlank()) { msg = "首次配置必须填写 SecretKey"; return }
        if (saving) return
        saving = true; msg = ""
        scope.launch {
            try {
                KbApi.adminSaveTrtc(enabled, sid, secretKey.trim(), adminId.trim())
                msg = "已保存"; tick++
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }
    fun test() {
        if (testing) return
        testing = true; msg = ""
        scope.launch {
            try {
                val uid = KbApi.adminTestTrtc()
                msg = "测试消息已发送，TRTC 账号 $uid"
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "测试失败：" + (e.message ?: "") } finally { testing = false }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "集成中心", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("集成配置加载失败：$err", onRetry = { tick++ })
            else -> Column(Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("TRTC Chat 离线推送（可选）。消息本体永远走本站后端；开启后 App 用户离线时经腾讯厂商通道收「你有新私信」。未配置不启用时完全无影响。", fontSize = 11.5.sp, color = KbTextDim)
                Spacer(Modifier.height(8.dp))
                KbCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("腾讯云 Chat（TRTC）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(8.dp))
                            val status = when {
                                !configured -> "未配置"
                                enabled != lastSavedEnabled -> "有改动未保存"
                                lastSavedEnabled -> "已启用"
                                else -> "未启用"
                            }
                            Text(status, fontSize = 11.5.sp, color = if (configured && lastSavedEnabled) KbGreen else KbTextDim)
                            Spacer(Modifier.weight(1f))
                            Text("启用", fontSize = 12.sp)
                            Switch(checked = enabled, onCheckedChange = { enabled = it })
                        }
                        OutlinedTextField(value = sdkAppId, onValueChange = { sdkAppId = it }, singleLine = true,
                            label = { Text("SDKAppID（纯数字）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = secretKey, onValueChange = { secretKey = it }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text(if (configured) "SecretKey（当前 ${maskedKey.ifBlank { "已配置" }}，留空不改）" else "SecretKey（首次必填）", fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = adminId, onValueChange = { adminId = it }, singleLine = true,
                            label = { Text("管理员账号（TRTC 登录签名）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 13.sp) }
                            TextButton(onClick = { test() }, enabled = !testing && configured) { Text(if (testing) "测试中…" else "测试连接", fontSize = 13.sp) }
                        }
                    }
                }
                if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp,
                    color = if (msg.startsWith("已") || msg.contains("已发送")) KbGreen else KbRed,
                    modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(8.dp))
                Text("测试会给当前管理员的 TRTC 账号发一条自定义消息（发送前请先保存）。密钥 AES 加密存储，回显仅尾 4 位。", fontSize = 11.sp, color = KbTextDim)
            }
        }
    }
}

@Composable
fun DownloadCenterScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(true) }
    var showApp by remember { mutableStateOf(true) }
    var showDesktop by remember { mutableStateOf(true) }
    var title by remember { mutableStateOf("客户端下载") }
    var desc by remember { mutableStateOf("下载知识库客户端，随时随地使用") }
    var nativeVer by remember { mutableStateOf<JSONObject?>(null) }
    var desktopVer by remember { mutableStateOf<JSONObject?>(null) }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try {
            val (c, nv, dv) = coroutineScope {
                val cfgJob = async { KbApi.downloadCenterConfig() }
                val nvJob = async {
                    try { KbApi.appVersionOf("native") } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                }
                val dvJob = async {
                    try { KbApi.appVersionOf("desktop") } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                }
                Triple(cfgJob.await(), nvJob.await(), dvJob.await())
            }
            enabled = c.optBoolean("enabled", true)
            showApp = c.optBoolean("app", true)
            showDesktop = c.optBoolean("desktop", true)
            title = c.str("title", "客户端下载").ifBlank { "客户端下载" }
            desc = c.str("desc").ifBlank { "下载知识库客户端，随时随地使用" }
            nativeVer = nv
            desktopVer = dv
        } catch (e: Exception) { if (e is CancellationException) throw e; err = e.message ?: "加载下载配置失败" } finally { loading = false }
    }

    fun save() {
        if (saving) return
        saving = true; msg = ""
        scope.launch {
            try {
                KbApi.adminSaveDownloadCenter(enabled, showApp, showDesktop, title.trim(), desc.trim())
                msg = "已保存，全站生效"; tick++
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }

    fun verText(v: JSONObject?): String {
        if (v == null) return "未获取"
        val code = v.optInt("versionCode", 0)
        if (code == 0) return "未发布"
        val name = v.str("versionName")
        return "v$name（Build $code）"
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "客户端下载", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("重新读取", fontSize = 13.sp) }
        }
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("下载配置加载失败：$err", onRetry = { tick++ })
            else -> Column(Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("控制页脚「客户端下载」入口与 /download 下载页；版本与安装包由各版本通道决定，这里只读展示。", fontSize = 11.5.sp, color = KbTextDim)
                KbCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("启用下载中心", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("关闭后页脚入口与 /download 页一起隐藏（不影响已安装用户）", fontSize = 11.sp, color = KbTextDim)
                        }
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                }
                KbCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("展示平台与文案", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Android App", fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = showApp, onCheckedChange = { showApp = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Windows 桌面端", fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = showDesktop, onCheckedChange = { showDesktop = it })
                        }
                        OutlinedTextField(value = title, onValueChange = { if (it.length <= 30) title = it }, singleLine = true,
                            label = { Text("下载页标题（≤30）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = desc, onValueChange = { if (it.length <= 120) desc = it }, minLines = 2,
                            label = { Text("下载页说明（≤120）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存配置", fontSize = 13.sp) }
                    }
                }
                KbCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("当前版本（只读）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text("Windows 桌面端", fontSize = 12.sp, color = KbTextDim, modifier = Modifier.width(110.dp))
                            Text(verText(desktopVer), fontSize = 12.sp)
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text("Android App", fontSize = 12.sp, color = KbTextDim, modifier = Modifier.width(110.dp))
                            Text(verText(nativeVer), fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("发新版请在 app_version_desktop / app_version_native 更新 versionCode/url/checksum，本页刷新即可看到。", fontSize = 10.5.sp, color = KbTextDim)
                    }
                }
                if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = if (msg.startsWith("已")) KbGreen else KbRed)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}