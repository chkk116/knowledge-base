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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 邮件设置（系统设置 → 邮件设置，2026-12-02）。
 *
 * 四个子区（与 Web `MailSettings.vue` 一致）：
 *   1. SMTP 配置 `GET/PUT /api/admin/mail/config`（密码加密存储、只回 passwordSet，password 空=不改）
 *   2. 发送邮件 `POST /api/admin/mail/send {to,subject,body}`
 *   3. 邮件模板 `GET/PUT /api/admin/mail/templates`（reset/verify/notify 各 subject+body，未配置用默认补全）
 *   4. 密码重置 `POST /api/admin/mail/reset-mail {account}` → {emailed,sendError,email,link,expiresAt}
 * 权限 SITE_SETTINGS_MANAGE | CORE_MAINTAIN。
 */
private val MAIL_TPL_META = listOf(
    "reset" to "密码重置",
    "verify" to "邮箱验证码",
    "notify" to "通知抄送",
)

@Composable
internal fun MailTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var subtab by remember { mutableStateOf("smtp") }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    // ---- SMTP ----
    var enabled by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("465") }
    var encryption by remember { mutableStateOf("SSL") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var fromName by remember { mutableStateOf("") }
    var fromAddress by remember { mutableStateOf("") }
    var passwordSet by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var testTo by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var smtpNote by remember { mutableStateOf("") }
    var smtpNoteOk by remember { mutableStateOf(false) }

    // ---- 发送 ----
    var sendTo by remember { mutableStateOf("") }
    var sendSubject by remember { mutableStateOf("") }
    var sendBody by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sendNote by remember { mutableStateOf("") }
    var sendNoteOk by remember { mutableStateOf(false) }

    // ---- 模板 ----
    var tpls by remember { mutableStateOf<Map<String, ApiClient.MailTemplate>>(emptyMap()) }
    var defaults by remember { mutableStateOf<Map<String, ApiClient.MailTemplate>>(emptyMap()) }
    var tplVars by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var tplTab by remember { mutableStateOf("reset") }
    var savingTpl by remember { mutableStateOf(false) }
    var tplNote by remember { mutableStateOf("") }
    var tplNoteOk by remember { mutableStateOf(false) }
    /** 模板是否真的从服务端取到过：没取到就不许保存，否则会把空模板写回覆盖原内容 */
    var tplReady by remember { mutableStateOf(false) }

    // ---- 重置 ----
    var resetAccount by remember { mutableStateOf("") }
    var resetting by remember { mutableStateOf(false) }
    var resetNote by remember { mutableStateOf("") }
    var resetNoteOk by remember { mutableStateOf(false) }
    var resetLink by remember { mutableStateOf("") }

    LaunchedEffect(session.server, session.token, reload) {
        loading = true
        err = null
        try {
            val (c, t) = coroutineScope {
                val cfgDef = async { api.adminMailConfig(session.token) }
                val tplDef = async { runCatching { api.adminMailTemplates(session.token) }.getOrNull() }
                cfgDef.await() to tplDef.await()
            }
            enabled = c.enabled; host = c.host; port = c.port.toString(); encryption = c.encryption
            username = c.username; fromName = c.fromName; fromAddress = c.fromAddress
            passwordSet = c.passwordSet; password = ""
            if (t != null) {
                tpls = t.templates; defaults = t.defaults; tplVars = t.vars
                tplReady = true
                if (tpls.isEmpty()) {
                    // 服务端没有自定义模板时用默认模板当草稿，别拿空串顶上
                    tpls = MAIL_TPL_META.associate { it.first to (defaults[it.first] ?: ApiClient.MailTemplate("", "")) }
                }
            } else {
                // 模板没取到就不能用空模板兜底：保存会把空内容整份 PUT 回服务端，覆盖掉真实模板
                tplReady = false
                tplNote = "模板未加载，暂时不能保存，请稍后刷新重试"
                tplNoteOk = false
            }
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载邮件配置失败"
        } finally {
            loading = false
        }
    }

    fun saveSmtp() {
        if (saving) return
        val p = port.trim().toIntOrNull()
        if (p == null || p <= 0) { smtpNote = "端口需为数字"; smtpNoteOk = false; return }
        if (host.trim().isEmpty()) { smtpNote = "请填写 SMTP 主机"; smtpNoteOk = false; return }
        saving = true; smtpNote = ""
        scope.launch {
            try {
                api.adminSaveMailConfig(
                    session.token, enabled, host.trim(), p, encryption, username.trim(),
                    password, fromName.trim(), fromAddress.trim(),
                )
                if (password.isNotEmpty()) passwordSet = true
                password = ""
                smtpNote = "邮件配置已保存"; smtpNoteOk = true
            } catch (e: Exception) {
                e.rethrowCancel()
                smtpNote = "保存失败：" + (e.message ?: "请检查网络"); smtpNoteOk = false
            } finally { saving = false }
        }
    }

    fun testMail() {
        val to = testTo.trim()
        if (to.isEmpty()) { smtpNote = "请先填写测试收件人"; smtpNoteOk = false; return }
        if (testing) return
        testing = true; smtpNote = ""
        scope.launch {
            try {
                api.adminTestMail(session.token, to)
                smtpNote = "测试邮件已发送，请检查收件箱（含垃圾邮件）"; smtpNoteOk = true
            } catch (e: Exception) {
                e.rethrowCancel()
                smtpNote = "测试发送失败：" + (e.message ?: ""); smtpNoteOk = false
            } finally { testing = false }
        }
    }

    fun doSend() {
        val to = sendTo.trim(); val subj = sendSubject.trim()
        if (to.isEmpty()) { sendNote = "请填写收件人"; sendNoteOk = false; return }
        if (subj.isEmpty()) { sendNote = "请填写主题"; sendNoteOk = false; return }
        if (sendBody.trim().isEmpty()) { sendNote = "请填写正文"; sendNoteOk = false; return }
        if (sending) return
        sending = true; sendNote = ""
        scope.launch {
            try {
                api.adminSendMail(session.token, to, subj, sendBody)
                sendNote = "邮件已发送"; sendNoteOk = true
            } catch (e: Exception) {
                e.rethrowCancel()
                sendNote = "发送失败：" + (e.message ?: ""); sendNoteOk = false
            } finally { sending = false }
        }
    }

    fun saveTpls() {
        if (savingTpl) return
        if (!tplReady) {
            tplNote = "模板未加载，请先刷新再保存（避免用空模板覆盖原内容）"
            tplNoteOk = false
            return
        }
        savingTpl = true; tplNote = ""
        scope.launch {
            try {
                api.adminSaveMailTemplates(session.token, tpls)
                tplNote = "模板已保存"; tplNoteOk = true
            } catch (e: Exception) {
                e.rethrowCancel()
                tplNote = "保存失败：" + (e.message ?: ""); tplNoteOk = false
            } finally { savingTpl = false }
        }
    }

    fun doReset() {
        val acc = resetAccount.trim()
        if (acc.isEmpty()) { resetNote = "请填写用户名或邮箱"; resetNoteOk = false; return }
        if (resetting) return
        resetting = true; resetNote = ""; resetLink = ""
        scope.launch {
            try {
                val r = api.adminResetMail(session.token, acc)
                resetLink = r.link
                if (!r.emailed) {
                    resetNote = "邮件发送失败" + (r.sendError?.let { "：$it" } ?: "") + "；已生成备用链接，可复制给用户"
                    resetNoteOk = false
                } else {
                    resetNote = "重置邮件已发送至 " + r.email.ifBlank { "用户邮箱" }
                    resetNoteOk = true
                }
            } catch (e: Exception) {
                e.rethrowCancel()
                resetNote = "发送失败：" + (e.message ?: ""); resetNoteOk = false
            } finally { resetting = false }
        }
    }

    fun copyText(text: String): Boolean = runCatching {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard
            .setContents(java.awt.datatransfer.StringSelection(text), null)
        true
    }.getOrDefault(false)

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("邮件设置", "配置 SMTP 后可发送密码重置、邮箱验证与通知邮件；支持手动发送与自定义模板", onRefresh = { reload++ })
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SortChip("SMTP 配置", subtab == "smtp") { subtab = "smtp" }
            SortChip("发送邮件", subtab == "send") { subtab = "send" }
            SortChip("邮件模板", subtab == "templates") { subtab = "templates" }
            SortChip("密码重置", subtab == "reset") { subtab = "reset" }
            Spacer(Modifier.weight(1f))
            if (!loading && err == null) {
                AdminChip(
                    if (enabled) "SMTP 已启用" else "SMTP 未启用",
                    if (enabled) Color(0xFFF0FDF4) else Color(0xFFF1F5F9),
                    if (enabled) Color(0xFF15803D) else KbTextSub,
                )
            }
        }
        HorizontalDivider(color = KbBorder)

        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 8) }
            err != null -> AdminError(err ?: "", { reload++ })
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(Modifier.fillMaxWidth().widthIn(max = 880.dp)) {
                    when (subtab) {
                        "smtp" -> MailCard("SMTP 配置") {
                            LabeledRow("启用邮件发送") { Switch(checked = enabled, onCheckedChange = { enabled = it }) }
                            FieldRow("SMTP 主机") {
                                OutlinedTextField(
                                    value = host, onValueChange = { host = it }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("如 smtp.qq.com / smtp.163.com", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FieldRow("端口") {
                                OutlinedTextField(
                                    value = port, onValueChange = { port = it.filter { c -> c.isDigit() } }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("465 / 587", fontSize = 11.sp) },
                                    modifier = Modifier.width(180.dp),
                                )
                            }
                            FieldRow("加密方式") {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SortChip("SSL（465）", encryption == "SSL") { encryption = "SSL" }
                                    SortChip("TLS（587）", encryption == "TLS") { encryption = "TLS" }
                                    SortChip("无加密（25）", encryption == "NONE") { encryption = "NONE" }
                                }
                            }
                            FieldRow("用户名") {
                                OutlinedTextField(
                                    value = username, onValueChange = { username = it }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("通常为发件邮箱或登录账号", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FieldRow("密码 / 授权码") {
                                OutlinedTextField(
                                    value = password, onValueChange = { password = it }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    visualTransformation = PasswordVisualTransformation(),
                                    placeholder = { Text(if (passwordSet) "已设置，留空表示不修改" else "邮箱服务商提供的授权码", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FieldRow("发件人名称") {
                                OutlinedTextField(
                                    value = fromName, onValueChange = { fromName = it }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("如 知识库", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FieldRow("发件人地址") {
                                OutlinedTextField(
                                    value = fromAddress, onValueChange = { fromAddress = it }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("留空则使用用户名", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            HorizontalDivider(color = KbBorder.copy(alpha = 0.7f))
                            Spacer(Modifier.height(10.dp))
                            FieldRow("测试收件人") {
                                OutlinedTextField(
                                    value = testTo, onValueChange = { testTo = it }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("填写一个邮箱以验证配置", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AdminButton(if (saving) "保存中…" else "保存配置", primary = true, enabled = !saving) { saveSmtp() }
                                AdminButton(if (testing) "发送中…" else "发送测试邮件", enabled = !testing && testTo.isNotBlank()) { testMail() }
                            }
                            if (smtpNote.isNotEmpty()) NoteText(smtpNote, smtpNoteOk)
                        }

                        "send" -> MailCard("发送邮件") {
                            FieldRow("收件人") {
                                OutlinedTextField(
                                    value = sendTo, onValueChange = { sendTo = it }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("someone@example.com，多个用逗号分隔", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FieldRow("主题") {
                                OutlinedTextField(
                                    value = sendSubject, onValueChange = { if (it.length <= 120) sendSubject = it }, singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("邮件主题", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FieldRow("正文") {
                                OutlinedTextField(
                                    value = sendBody, onValueChange = { sendBody = it }, minLines = 8,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("纯文本正文，换行会原样保留", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AdminButton(if (sending) "发送中…" else "发送邮件", primary = true, enabled = !sending) { doSend() }
                                Text("正文按纯文本发送，HTML 会被转义，不会被执行", fontSize = 11.sp, color = KbTextSub)
                            }
                            if (sendNote.isNotEmpty()) NoteText(sendNote, sendNoteOk)
                        }

                        "templates" -> MailCard("邮件模板") {
                            if (tplVars.isNotEmpty()) {
                                Text("可用变量", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    tplVars.entries.take(6).forEach { (k, d) ->
                                        AdminChip("{$k} $d", Color(0xFFF1F5F9), KbTextSub)
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MAIL_TPL_META.forEach { (key, label) ->
                                    SortChip(label, tplTab == key) { tplTab = key }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            val cur = tpls[tplTab] ?: ApiClient.MailTemplate("", "")
                            FieldRow("主题") {
                                OutlinedTextField(
                                    value = cur.subject,
                                    onValueChange = { if (it.length <= 120) tpls = tpls + (tplTab to cur.copy(subject = it)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FieldRow("正文") {
                                OutlinedTextField(
                                    value = cur.body,
                                    onValueChange = { tpls = tpls + (tplTab to cur.copy(body = it)) },
                                    minLines = 11,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text("正文直接写文字即可，换行会自动保留；只有想自定义排版时才需要写 HTML，外层会自动套统一页脚。", fontSize = 11.sp, color = KbTextSub)
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AdminButton(if (savingTpl) "保存中…" else "保存模板", primary = true, enabled = !savingTpl) { saveTpls() }
                                TextButton(onClick = {
                                    defaults[tplTab]?.let { tpls = tpls + (tplTab to it); tplNote = "已恢复默认，记得点「保存模板」生效"; tplNoteOk = true }
                                }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                                    Text("恢复默认", fontSize = 12.sp)
                                }
                            }
                            if (tplNote.isNotEmpty()) NoteText(tplNote, tplNoteOk)
                        }

                        "reset" -> MailCard("密码重置") {
                            Text("给用户发送密码重置邮件：链接 30 分钟内有效、仅可使用一次。用户点开链接自己设置新密码，管理员不接触新密码。", fontSize = 11.5.sp, color = KbTextSub)
                            Spacer(Modifier.height(10.dp))
                            FieldRow("用户名 / 邮箱") {
                                OutlinedTextField(
                                    value = resetAccount,
                                    onValueChange = {
                                        resetAccount = it
                                        // 换了账号，上一条重置链接属于别人；留在页面上容易被复制给错误的人
                                        if (resetLink.isNotEmpty()) { resetLink = ""; resetNote = "" }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    placeholder = { Text("输入用户名或邮箱", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            AdminButton(if (resetting) "发送中…" else "发送重置邮件", primary = true, enabled = !resetting) { doReset() }
                            if (resetNote.isNotEmpty()) NoteText(resetNote, resetNoteOk)
                            if (resetLink.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                Text("备用链接（邮件失败时可直接复制给用户）：", fontSize = 11.sp, color = KbTextSub)
                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = resetLink, onValueChange = {}, readOnly = true, singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                    )
                                    AdminButton("复制链接", enabled = true) {
                                        val ok = copyText(resetLink)
                                        resetNote = if (ok) "已复制到剪贴板" else "复制失败，请手动选择复制"
                                        resetNoteOk = ok
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MailCard(title: String, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Color.White).border(1.dp, KbBorder, shape).padding(16.dp)) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun LabeledRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(110.dp))
        content()
    }
}

@Composable
private fun FieldRow(label: String, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Text(label, fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(110.dp).padding(top = 14.dp))
        content()
    }
}

@Composable
private fun NoteText(text: String, ok: Boolean) {
    Spacer(Modifier.height(10.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
            .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(text, fontSize = 12.sp, color = if (ok) Color(0xFF15803D) else AdminErrRed)
    }
}