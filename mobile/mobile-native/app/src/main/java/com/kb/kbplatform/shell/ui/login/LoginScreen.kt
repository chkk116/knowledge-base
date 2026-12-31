/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.ui.captcha.SlideCaptcha
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import kotlinx.coroutines.launch

/**
 * 登录页 · UI 对标套壳 MobileLogin v3：
 * 品牌区（圆角徽标 + 字距拉开的「知识库」）→「欢迎回来」标题区 →
 * 胶囊输入框（52h，白色半透明 + 内描边 + 软影）→ 胶囊主按钮（发光投影）→
 * 底部滑出滑动验证码。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen() {
    val scope = rememberCoroutineScope()

    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showCaptcha by remember { mutableStateOf(false) }
    var loggingIn by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var successMsg by remember { mutableStateOf("") }
    // 注册模式 & 令牌重置密码弹窗（受服务端 auth_policy.allowRegister 控制，默认关闭）
    var allowRegister by remember { mutableStateOf(false) }
    var registerMode by rememberSaveable { mutableStateOf(false) }
    var regDisplayName by rememberSaveable { mutableStateOf("") }
    var regConfirmPwd by rememberSaveable { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }
    var resetTokenInput by remember { mutableStateOf("") }
    var resetNewPwd by remember { mutableStateOf("") }
    var resetConfirmPwd by remember { mutableStateOf("") }
    var resetBusy by remember { mutableStateOf(false) }
    var resetErr by remember { mutableStateOf("") }
    // 域账号（LDAP/AD）：后端 /auth/sso/options 开启时才显示切换入口，与 Web/桌面三端一致
    var ldapAvailable by remember { mutableStateOf(false) }
    var useLdap by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { KbApi.ssoOptions() }
            .onSuccess { ldapAvailable = it.optBoolean("ldap", false) }
        runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.kb.kbplatform.shell.data.ApiClient.get("/api/public/login-config").optBoolean("allowRegister", false)
            }
        }.onSuccess { allowed ->
            allowRegister = allowed
            if (!allowed && registerMode) registerMode = false
        }
    }
    val pwdFocus = remember { FocusRequester() }
    // 跟随应用内实际生效主题（KbTheme），严禁调 isSystemInDarkTheme()，否则系统深色+应用内浅色会出现白字压白底（N94/N132）
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val canSubmit = if (registerMode) {
        username.trim().length >= 2 && password.length >= 8 && regConfirmPwd.isNotBlank() && !loggingIn
    } else {
        username.isNotBlank() && password.isNotBlank() && !loggingIn
    }

    fun doRegister(captchaToken: String) {
        scope.launch {
            loggingIn = true
            errorMsg = ""
            successMsg = ""
            try {
                val u = username.trim()
                KbApi.register(u, password, regDisplayName.trim().ifBlank { u }, captchaToken)
                registerMode = false
                regConfirmPwd = ""
                // 注册成功后自动尝试直登
                val autoSession = runCatching { KbApi.login(u, password, "") }.getOrNull()
                if (autoSession != null) {
                    TokenStore.setUsername(autoSession.username)
                    TokenStore.setInfo(
                        org.json.JSONObject()
                            .put("id", autoSession.id)
                            .put("username", autoSession.username)
                            .put("displayName", autoSession.displayName)
                            .put("role", autoSession.role)
                            .put("permissions", autoSession.permissions)
                    )
                    TokenStore.set(autoSession.token)
                } else {
                    successMsg = "账号注册成功，请直接点击登录"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                errorMsg = e.message ?: "注册失败"
            } finally {
                loggingIn = false
            }
        }
    }

    fun doLogin(captchaToken: String) {
        scope.launch {
            loggingIn = true
            errorMsg = ""
            try {
                val s = if (useLdap) {
                    KbApi.ldapLogin(username.trim(), password)
                } else {
                    KbApi.login(username.trim(), password, captchaToken)
                }
                TokenStore.setUsername(s.username)
                // 身份缓存（角色/权限）：后台管理入口显隐用
                TokenStore.setInfo(
                    org.json.JSONObject()
                        .put("id", s.id)
                        .put("username", s.username)
                        .put("displayName", s.displayName)
                        .put("role", s.role)
                        .put("permissions", s.permissions)
                )
                TokenStore.set(s.token)   // AppRoot 观察到非空即进入主界面
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val msg = e.message ?: "登录失败"
                // 后端对 KbNativeShell UA 默认直登免滑块；仅在服务端明确要求滑动验证时才兜底唤出滑块面板
                if (!useLdap && captchaToken.isEmpty() && msg.contains("滑动验证")) {
                    showCaptcha = true
                } else {
                    errorMsg = msg
                }
            } finally {
                loggingIn = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .imePadding()
    ) {
        // —— 品牌区 ——
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 64.dp)
                // 品牌区先落位（自上轻落），表单紧随其后自下而上，形成先后节奏
                .kbItemEnter(index = 0, fromBottom = -14),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(86.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color(0xFF4C8DFF), Color(0xFF1677FF))
                        ),
                        RoundedCornerShape(24.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("知", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "知 识 库",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp
            )
        }

        // —— 表单区 ——
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 26.dp)
                .padding(top = 34.dp)
                .kbItemEnter(index = 2, fromBottom = 20)
        ) {
            Text(
                if (registerMode) "创建新账号" else "欢迎回来",
                fontSize = 25.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (registerMode) "填写账号信息并完成安全验证即可注册" else "登录你的账号，继续沉淀知识",
                fontSize = 13.sp,
                color = KbTextDim,
            )
            Spacer(Modifier.height(22.dp))

            // 登录方式切换：仅当后端开启 LDAP/AD 且非注册模式时出现
            if (ldapAvailable && !registerMode) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(false to "账号密码", true to "域账号 / AD").forEach { (v, label) ->
                        val on = useLdap == v
                        Text(
                            label,
                            fontSize = 12.5.sp,
                            color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .background(
                                    if (on) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    useLdap = v
                                    errorMsg = ""
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            LoginPill(
                icon = Icons.Filled.Person,
                value = username,
                onValueChange = { username = it; if (errorMsg.isNotEmpty()) errorMsg = "" },
                hint = "请输入用户名",
                dark = dark,
                imeAction = ImeAction.Next,
                onImeAction = { runCatching { pwdFocus.requestFocus() } },
                onClear = if (username.isNotEmpty()) ({ username = ""; errorMsg = "" }) else null
            )
            Spacer(Modifier.height(14.dp))
            LoginPill(
                icon = Icons.Filled.Lock,
                value = password,
                onValueChange = { password = it; if (errorMsg.isNotEmpty()) errorMsg = "" },
                hint = "请输入密码",
                dark = dark,
                isPassword = true,
                showPassword = showPassword,
                onToggleShow = { showPassword = !showPassword },
                focusRequester = pwdFocus,
                imeAction = if (registerMode) ImeAction.Next else ImeAction.Done,
                onImeAction = {
                    if (!registerMode && canSubmit) doLogin("")
                }
            )

            if (registerMode) {
                Spacer(Modifier.height(14.dp))
                LoginPill(
                    icon = Icons.Filled.Person,
                    value = regDisplayName,
                    onValueChange = { regDisplayName = it.take(32); if (errorMsg.isNotEmpty()) errorMsg = "" },
                    hint = "显示昵称（选填，默认同用户名）",
                    dark = dark,
                    imeAction = ImeAction.Next,
                )
                Spacer(Modifier.height(14.dp))
                LoginPill(
                    icon = Icons.Filled.Lock,
                    value = regConfirmPwd,
                    onValueChange = { regConfirmPwd = it; if (errorMsg.isNotEmpty()) errorMsg = "" },
                    hint = "确认密码（至少 8 位，含两类字符）",
                    dark = dark,
                    isPassword = true,
                    showPassword = showPassword,
                    onToggleShow = { showPassword = !showPassword },
                    imeAction = ImeAction.Done,
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (allowRegister || registerMode) {
                    Text(
                        if (registerMode) "← 已有账号？去登录" else "没有账号？立即注册",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable {
                            registerMode = !registerMode
                            useLdap = false
                            errorMsg = ""
                            successMsg = ""
                        }
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                if (!registerMode) {
                    Text(
                        "忘记密码？",
                        fontSize = 13.sp,
                        color = KbTextDim,
                        modifier = Modifier.clickable {
                            resetTokenInput = ""
                            resetNewPwd = ""
                            resetConfirmPwd = ""
                            resetErr = ""
                            showResetDialog = true
                        }
                    )
                }
            }

            if (successMsg.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFECFDF5))
                        .border(1.dp, Color(0xFFA7F3D0), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(successMsg, fontSize = 13.sp, color = Color(0xFF047857))
                }
            }

            if (errorMsg.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = if (dark) 0.16f else 0.08f))
                        .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(
                        errorMsg,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            // 主按钮：实心不透明禁用色避免阴影透出显脏，仅可提交态点亮蓝色发光投影；点击直登（免每次强制拼图）
            val ctaShape = RoundedCornerShape(14.dp)
            val disabledBg = if (dark) Color(0xFF28344B) else Color(0xFFB9D3FF)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .let { m ->
                        if (canSubmit) m.shadow(
                            14.dp, ctaShape,
                            ambientColor = Color(0x221C346C), spotColor = Color(0x551677FF)
                        ) else m
                    }
                    .clip(ctaShape)
                    .background(if (canSubmit) MaterialTheme.colorScheme.primary else disabledBg)
                    .clickable(enabled = canSubmit) {
                        if (registerMode) {
                            val regKinds = listOf(password.any { it.isLetter() }, password.any { it.isDigit() }, password.any { !it.isLetterOrDigit() }).count { it }
                            when {
                                username.trim().length < 2 -> errorMsg = "用户名至少 2 个字符"
                                password.length < 8 -> errorMsg = "密码长度至少 8 位"
                                regKinds < 2 -> errorMsg = "密码需包含字母、数字、符号中的至少两类"
                                password != regConfirmPwd -> errorMsg = "两次输入的密码不一致"
                                else -> {
                                    errorMsg = ""
                                    showCaptcha = true
                                }
                            }
                        } else {
                            doLogin("")
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (loggingIn) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text(
                        if (registerMode) "注  册" else "登  录",
                        color = if (canSubmit) Color.White else Color.White.copy(alpha = if (dark) 0.45f else 0.88f),
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = 6.sp
                    )
                }
            }

            Spacer(Modifier.height(22.dp))
        }
    }

    if (showCaptcha) {
        ModalBottomSheet(
            onDismissRequest = { showCaptcha = false },
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    "完成安全验证",
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                SlideCaptcha(
                    onVerified = { token ->
                        showCaptcha = false
                        if (registerMode) doRegister(token) else doLogin(token)
                    },
                    onDismiss = { showCaptcha = false }
                )
            }
        }
    }

    if (showResetDialog) {
        var showResetNew by remember { mutableStateOf(false) }
        var showResetConfirm by remember { mutableStateOf(false) }
        val hasLen = resetNewPwd.length >= 8
        val kinds = listOf(
            resetNewPwd.any { it.isLetter() },
            resetNewPwd.any { it.isDigit() },
            resetNewPwd.any { !it.isLetterOrDigit() },
        ).count { it }
        val hasKinds = kinds >= 2
        val strength = when {
            resetNewPwd.isEmpty() -> 0
            resetNewPwd.length >= 10 && kinds >= 3 -> 3
            hasLen && hasKinds -> 2
            else -> 1
        }
        val strengthColor = when (strength) {
            3 -> Color(0xFF059669)
            2 -> MaterialTheme.colorScheme.primary
            1 -> Color(0xFFD97706)
            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        }
        val mismatch = resetConfirmPwd.isNotEmpty() && resetConfirmPwd != resetNewPwd
        val fieldShape = RoundedCornerShape(12.dp)

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!resetBusy) showResetDialog = false },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("重置登录密码", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("重置后全部设备需使用新密码重新登录", fontSize = 12.sp, color = KbTextDim, fontWeight = FontWeight.Normal)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "粘贴管理员生成或邮件收到的重置链接 / 令牌；也可在网页端登录页用已验证邮箱自助找回。",
                        fontSize = 12.sp,
                        color = KbTextDim,
                    )
                    androidx.compose.material3.OutlinedTextField(
                        value = resetTokenInput,
                        onValueChange = { resetTokenInput = it; resetErr = "" },
                        label = { Text("重置链接或令牌", fontSize = 12.5.sp) },
                        singleLine = true,
                        shape = fieldShape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        androidx.compose.material3.OutlinedTextField(
                            value = resetNewPwd,
                            onValueChange = { resetNewPwd = it; resetErr = "" },
                            label = { Text("新密码", fontSize = 12.5.sp) },
                            placeholder = { Text("至少 8 位，含两类字符", fontSize = 12.sp) },
                            singleLine = true,
                            shape = fieldShape,
                            visualTransformation = if (showResetNew) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                androidx.compose.material3.TextButton(onClick = { showResetNew = !showResetNew }) {
                                    Text(if (showResetNew) "隐藏" else "显示", fontSize = 11.5.sp)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (resetNewPwd.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                for (i in 1..3) {
                                    Box(
                                        Modifier.weight(1f).height(3.5.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (i <= strength) strengthColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                    )
                                }
                                Text(
                                    when (strength) { 3 -> "强"; 2 -> "中"; else -> "偏弱" },
                                    fontSize = 10.5.sp, color = strengthColor, fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        Text(
                            (if (hasLen) "✓ " else "· ") + "至少 8 位   " + (if (hasKinds) "✓ " else "· ") + "字母/数字/符号至少两类",
                            fontSize = 11.sp,
                            color = if (hasLen && hasKinds) Color(0xFF059669) else KbTextDim,
                        )
                    }
                    androidx.compose.material3.OutlinedTextField(
                        value = resetConfirmPwd,
                        onValueChange = { resetConfirmPwd = it; resetErr = "" },
                        label = { Text("确认新密码", fontSize = 12.5.sp) },
                        singleLine = true,
                        shape = fieldShape,
                        isError = mismatch,
                        supportingText = if (mismatch) {
                            { Text("两次输入的新密码不一致", fontSize = 11.sp) }
                        } else if (resetConfirmPwd.isNotEmpty() && resetConfirmPwd == resetNewPwd) {
                            { Text("✓ 两次输入一致", fontSize = 11.sp, color = Color(0xFF059669)) }
                        } else null,
                        visualTransformation = if (showResetConfirm) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            androidx.compose.material3.TextButton(onClick = { showResetConfirm = !showResetConfirm }) {
                                Text(if (showResetConfirm) "隐藏" else "显示", fontSize = 11.5.sp)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (resetErr.isNotBlank()) {
                        Text(resetErr, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    enabled = !resetBusy,
                    onClick = {
                        when {
                            resetTokenInput.isBlank() -> { resetErr = "请输入重置链接或令牌"; return@TextButton }
                            resetNewPwd.length < 8 -> { resetErr = "新密码长度至少 8 位"; return@TextButton }
                            kinds < 2 -> { resetErr = "新密码需包含字母、数字、符号中的至少两类"; return@TextButton }
                            resetNewPwd != resetConfirmPwd -> { resetErr = "两次输入的新密码不一致"; return@TextButton }
                        }
                        resetBusy = true
                        resetErr = ""
                        scope.launch {
                            try {
                                KbApi.resetPasswordByToken(resetTokenInput, resetNewPwd)
                                showResetDialog = false
                                successMsg = "密码已重置，请使用新密码登录"
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                resetErr = e.message ?: "重置密码失败"
                            } finally {
                                resetBusy = false
                            }
                        }
                    },
                ) { Text(if (resetBusy) "提交中…" else "确认重置", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(enabled = !resetBusy, onClick = { showResetDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}
@Composable
private fun LoginPill(
    icon: ImageVector,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    dark: Boolean,
    isPassword: Boolean = false,
    showPassword: Boolean = false,
    onToggleShow: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    imeAction: ImeAction = ImeAction.Default,
    onImeAction: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    val outerShape = RoundedCornerShape(16.dp)
    val innerShape = RoundedCornerShape(14.dp)
    val fill = when {
        dark && focused -> Color(0xFF242730)
        dark -> Color(0xFF1F2127)
        focused -> Color.White
        else -> Color(0xFFF6F8FC)
    }
    val borderColor = if (focused) primary else MaterialTheme.colorScheme.outline
    // 外层留 2.5dp 柔和聚焦光环槽位，内部实心填充（消除原 0.85 半透明底透出灰黑投影发脏问题）
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (focused) primary.copy(alpha = if (dark) 0.20f else 0.12f) else Color.Transparent, outerShape)
            .padding(2.5.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(innerShape)
                .background(fill)
                .border(if (focused) 1.5.dp else 1.dp, borderColor, innerShape)
                .padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (focused) primary else KbTextDim,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.width(11.dp))
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                cursorBrush = SolidColor(primary),
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Text,
                    imeAction = imeAction
                ),
                keyboardActions = KeyboardActions(
                    onNext = { onImeAction?.invoke() },
                    onDone = { onImeAction?.invoke() }
                ),
                visualTransformation = if (isPassword && !showPassword) PasswordVisualTransformation()
                else VisualTransformation.None,
                modifier = Modifier
                    .weight(1f)
                    .let { m -> if (focusRequester != null) m.focusRequester(focusRequester) else m }
                    .onFocusChanged { focused = it.isFocused },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(hint, fontSize = 14.5.sp, color = KbTextDim)
                        }
                        inner()
                    }
                }
            )
            if (onClear != null) {
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClear),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "清空", tint = KbTextDim, modifier = Modifier.size(15.dp))
                }
            }
            if (isPassword && onToggleShow != null) {
                Text(
                    if (showPassword) "隐藏" else "显示",
                    fontSize = 12.5.sp,
                    color = primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleShow)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }
    }
}
