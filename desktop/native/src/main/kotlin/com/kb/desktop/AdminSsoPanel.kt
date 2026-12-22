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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 企业登录（系统设置 → 企业登录，2026-12-02）。
 *
 * 7 个身份源，全部 `GET/PUT /api/admin/sso/{provider}`（脱敏回显，secret 空=不改），权限 SSO_MANAGE | ADMIN：
 *   - ldap  ：LDAP/AD 域账号（`POST /api/admin/sso/ldap/test` 试连）
 *   - oidc  ：标准 OIDC 授权码（Keycloak/Azure AD/企微/钉钉/飞书自建应用）
 *   - wps   ：WPS 365 OAuth2
 *   - wechat/qq/gitee/github：第三方扫码登录
 * 回调地址由前端按当前服务器域名拼：`{server}/api/auth/sso/{provider}/callback`（与第三方后台登记须完全一致）。
 */
private data class SsoField(val key: String, val label: String, val placeholder: String)

private data class SsoProviderDef(
    val key: String,
    val title: String,
    val tip: String,
    val fields: List<SsoField>,
    val secretField: String?,
    val secretFlag: String,
    val secretLabel: String,
    val supportsAuto: Boolean,
    val supportsTest: Boolean,
    val supportsCallback: Boolean,
)

private val SSO_PROVIDERS = listOf(
    SsoProviderDef(
        "ldap", "LDAP / AD 域账号",
        "启用后登录页出现「使用域账号登录」：服务账号先 bind → 按过滤条件搜出用户 DN → 用该 DN + 用户密码再 bind 验证。本站不保存域密码，只保存服务账号口令。",
        listOf(
            SsoField("url", "LDAP 地址", "ldap://dc.example.com:389 或 ldaps://…:636"),
            SsoField("baseDn", "Base DN", "DC=corp,DC=local"),
            SsoField("userFilter", "用户过滤", "(sAMAccountName={0})　AD 用这个；OpenLDAP 用 (uid={0})"),
            SsoField("bindDn", "服务账号 DN", "CN=svc-kb,OU=Service,DC=corp,DC=local（留空=匿名 bind）"),
            SsoField("attrName", "显示名属性", "displayName（AD）/ cn（OpenLDAP）"),
            SsoField("attrMail", "邮箱属性", "mail"),
        ),
        secretField = "bindPassword", secretFlag = "hasBindPassword", secretLabel = "服务账号密码",
        supportsAuto = false, supportsTest = true, supportsCallback = false,
    ),
    SsoProviderDef(
        "oidc", "OIDC / 单点登录",
        "标准 OIDC 授权码流程（Keycloak / Azure AD / 企业微信 / 钉钉 / 飞书 的自建应用均可）。",
        listOf(
            SsoField("authUrl", "授权页地址", "https://id.example.com/oauth2/authorize"),
            SsoField("tokenUrl", "Token 地址", "https://id.example.com/oauth2/token"),
            SsoField("userinfoUrl", "用户信息地址", "https://id.example.com/oauth2/userinfo"),
            SsoField("clientId", "Client ID", ""),
            SsoField("scopes", "Scopes", "openid profile email"),
            SsoField("userField", "用户标识字段", "preferred_username（企微 userid / 钉钉 nick）"),
            SsoField("buttonLabel", "按钮文案", "企业单点登录"),
        ),
        secretField = "clientSecret", secretFlag = "hasClientSecret", secretLabel = "Client Secret",
        supportsAuto = false, supportsTest = false, supportsCallback = true,
    ),
    SsoProviderDef(
        "wps", "WPS 365 登录",
        "WPS 开放平台 OAuth2 授权码登录（非标准 OIDC，用户信息需再调一次接口）。三个端点留空用默认值；回调地址须与后台登记完全一致。",
        listOf(
            SsoField("clientId", "AppID", "开放平台应用的 AppID"),
            SsoField("authorizeUrl", "授权页地址", "https://openapi.wps.cn/oauth2/authorize"),
            SsoField("tokenUrl", "Token 地址", "https://openapi.wps.cn/oauth2/token"),
            SsoField("userinfoUrl", "用户信息地址", "https://openapi.wps.cn/oauth2/userinfo"),
            SsoField("scope", "Scopes", "openid profile"),
            SsoField("buttonLabel", "登录按钮文案", "WPS 登录"),
        ),
        secretField = "clientSecret", secretFlag = "hasClientSecret", secretLabel = "AppKey",
        supportsAuto = true, supportsTest = false, supportsCallback = true,
    ),
    SsoProviderDef(
        "wechat", "微信扫码登录",
        "需微信开放平台「网站应用」（企业资质 + 认证 + 已备案域名）。扫码走 snsapi_login。",
        listOf(
            SsoField("appId", "AppID", "开放平台 → 网站应用 → AppID"),
            SsoField("buttonLabel", "登录按钮文案", "微信扫码登录"),
        ),
        secretField = "appSecret", secretFlag = "hasAppSecret", secretLabel = "AppSecret",
        supportsAuto = true, supportsTest = false, supportsCallback = true,
    ),
    SsoProviderDef(
        "qq", "QQ 登录",
        "需 QQ 互联（connect.qq.com）创建网站应用并审核通过。回调地址必须与登记完全一致。",
        listOf(
            SsoField("appId", "APP ID", "QQ互联 → 应用管理 → APP ID"),
            SsoField("buttonLabel", "登录按钮文案", "QQ 登录"),
        ),
        secretField = "appKey", secretFlag = "hasAppKey", secretLabel = "APP Key",
        supportsAuto = true, supportsTest = false, supportsCallback = true,
    ),
    SsoProviderDef(
        "gitee", "Gitee 登录",
        "国内门槛最低：gitee.com/oauth/applications 新建应用即可，个人账号就能申请，审核基本即时。",
        listOf(
            SsoField("clientId", "Client ID", "gitee.com/oauth/applications 里的 Client ID"),
            SsoField("buttonLabel", "登录按钮文案", "Gitee 登录"),
        ),
        secretField = "clientSecret", secretFlag = "hasClientSecret", secretLabel = "Client Secret",
        supportsAuto = true, supportsTest = false, supportsCallback = true,
    ),
    SsoProviderDef(
        "github", "GitHub 登录",
        "不需要备案与认证费。这里要填「Client ID」（形如 Iv23li…/Ov23li…，不是纯数字 App ID）；Client secret 是 40 位十六进制。",
        listOf(
            SsoField("clientId", "Client ID", "Iv23li… / Ov23li…（不是数字 App ID）"),
            SsoField("buttonLabel", "登录按钮文案", "GitHub 登录"),
        ),
        secretField = "clientSecret", secretFlag = "hasClientSecret", secretLabel = "Client Secret",
        supportsAuto = true, supportsTest = false, supportsCallback = true,
    ),
)

private fun jstr(o: JsonObject?, k: String): String {
    val p = o?.get(k) as? JsonPrimitive ?: return ""
    return if (p is JsonNull) "" else p.content
}

private fun jbool(o: JsonObject?, k: String): Boolean = (o?.get(k) as? JsonPrimitive)?.content == "true"

@Composable
internal fun SsoTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf("ldap") }
    var cfgs by remember { mutableStateOf<Map<String, JsonObject>>(emptyMap()) }

    var values by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var pEnabled by remember { mutableStateOf(false) }
    var secret by remember { mutableStateOf("") }
    var pHasSecret by remember { mutableStateOf(false) }
    var pAuto by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var noteOk by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf("") }
    var testOk by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }

    fun def(): SsoProviderDef = SSO_PROVIDERS.first { it.key == selected }

    fun applyForm(key: String) {
        val d = SSO_PROVIDERS.first { it.key == key }
        val o = cfgs[key]
        values = d.fields.associate { it.key to jstr(o, it.key) }
        pEnabled = jbool(o, "enabled")
        pHasSecret = jbool(o, d.secretFlag)
        pAuto = jbool(o, "autoRegister")
        secret = ""
        note = ""
        testMsg = ""
    }

    // 7 个身份源并发拉取，首开少等 6 个 RTT
    LaunchedEffect(session.server, session.token, reload) {
        loading = true
        err = null
        try {
            val map = coroutineScope {
                val defs = SSO_PROVIDERS.map { d -> d.key to async { api.adminSsoGet(session.token, d.key) } }
                LinkedHashMap<String, JsonObject>(defs.size).apply {
                    defs.forEach { (k, def) -> put(k, def.await()) }
                }
            }
            cfgs = map
            applyForm(selected)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载企业登录配置失败"
        } finally {
            loading = false
        }
    }

    fun save() {
        if (saving) return
        val d = def()
        saving = true
        note = ""
        scope.launch {
            try {
                val body = buildJsonObject {
                    put("enabled", JsonPrimitive(pEnabled))
                    d.fields.forEach { f -> put(f.key, JsonPrimitive(values[f.key].orEmpty())) }
                    if (d.supportsAuto) put("autoRegister", JsonPrimitive(pAuto))
                    if (d.secretField != null) {
                        put(d.secretField!!, if (secret.isBlank()) JsonNull else JsonPrimitive(secret))
                    }
                }
                val ret = api.adminSsoSave(session.token, d.key, body.toString())
                cfgs = cfgs + (d.key to ret)
                pHasSecret = jbool(ret, d.secretFlag) || pHasSecret
                pEnabled = jbool(ret, "enabled")
                secret = ""
                note = "已保存"; noteOk = true
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "保存失败：" + (e.message ?: "请检查网络"); noteOk = false
            } finally {
                saving = false
            }
        }
    }

    fun ldapTest() {
        if (testing) return
        testing = true
        testMsg = ""
        scope.launch {
            try {
                val r = api.adminSsoLdapTest(session.token)
                testMsg = r.message.ifBlank { if (r.ok) "连接成功" else "连接失败" }
                testOk = r.ok
            } catch (e: Exception) {
                e.rethrowCancel()
                testMsg = "测试失败：" + (e.message ?: ""); testOk = false
            } finally { testing = false }
        }
    }

    fun copyText(text: String): Boolean = runCatching {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard
            .setContents(java.awt.datatransfer.StringSelection(text), null)
        true
    }.getOrDefault(false)

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("企业登录", "LDAP/AD、OIDC 单点登录、WPS 365 与第三方扫码登录的身份源配置", onRefresh = { reload++ })
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SSO_PROVIDERS.forEach { d ->
                val isOn = jbool(cfgs[d.key], "enabled")
                val chipLabel = d.title.substringBefore(" / ") + if (isOn) " · 开" else ""
                SortChip(chipLabel, selected == d.key) {
                    selected = d.key
                    applyForm(d.key)
                }
            }
        }
        HorizontalDivider(color = KbBorder)

        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 8) }
            err != null -> AdminError(err ?: "", { reload++ })
            else -> {
                val d = def()
                val cbUrl = session.server.trimEnd('/') + "/api/auth/sso/${d.key}/callback"
                Box(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .widthIn(max = 880.dp)
                            .clip(shape)
                            .background(Color.White)
                            .border(1.dp, KbBorder, shape)
                            .padding(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            Spacer(Modifier.width(8.dp))
                            KbTag(if (pEnabled) "已启用" else "未启用", if (pEnabled) KbTone.Success else KbTone.Neutral)
                        }
                        Text(d.tip, fontSize = 11.5.sp, color = KbTextSub, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
                        HorizontalDivider(color = KbBorder.copy(alpha = 0.7f))
                        Spacer(Modifier.height(6.dp))

                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("启用此方式", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(130.dp))
                            Switch(checked = pEnabled, onCheckedChange = { pEnabled = it })
                        }

                        d.fields.forEach { f ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                                Text(f.label, fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(130.dp).padding(top = 14.dp))
                                OutlinedTextField(
                                    value = values[f.key].orEmpty(),
                                    onValueChange = { values = values + (f.key to it) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text(f.placeholder, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        if (d.secretField != null) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                                Text(d.secretLabel, fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(130.dp).padding(top = 14.dp))
                                OutlinedTextField(
                                    value = secret,
                                    onValueChange = { secret = it },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    visualTransformation = PasswordVisualTransformation(),
                                    placeholder = { Text(if (pHasSecret) "已配置（留空则不改）" else "请输入", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        if (d.supportsAuto) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("首次登录自动注册", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(130.dp))
                                Switch(checked = pAuto, onCheckedChange = { pAuto = it })
                                Spacer(Modifier.width(8.dp))
                                Text("关闭时只有已绑定账号能登录；开启时授权后自动开 USER 账号", fontSize = 11.sp, color = KbTextSub)
                            }
                        }

                        if (d.supportsCallback) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("回调地址", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(130.dp))
                                OutlinedTextField(
                                    value = cbUrl, onValueChange = {}, readOnly = true, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                AdminButton("复制", enabled = true) {
                                    note = if (copyText(cbUrl)) "已复制回调地址" else cbUrl
                                    noteOk = true
                                }
                            }
                            Text(
                                "必须与第三方后台登记的「授权回调地址」完全一致，含 http/https 与路径，差一个字符就会 redirect_uri_mismatch。",
                                fontSize = 11.sp,
                                color = KbTextSub,
                                modifier = Modifier.padding(start = 130.dp, top = 2.dp),
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AdminButton(if (saving) "保存中…" else "保存配置", primary = true, enabled = !saving) { save() }
                            if (d.supportsTest) {
                                AdminButton(if (testing) "测试中…" else "测试连接", enabled = !testing) { ldapTest() }
                            }
                        }
                        if (note.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (noteOk) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                                    .border(1.dp, if (noteOk) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(note, fontSize = 12.sp, color = if (noteOk) Color(0xFF15803D) else AdminErrRed)
                            }
                        }
                        if (testMsg.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (testOk) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                                    .border(1.dp, if (testOk) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(testMsg, fontSize = 12.sp, color = if (testOk) Color(0xFF15803D) else AdminErrRed)
                            }
                        }
                    }
                }
            }
        }
    }
}