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
    // 域账号（LDAP/AD）：后端 /auth/sso/options 开启时才显示切换入口，与 Web/桌面三端一致
    var ldapAvailable by remember { mutableStateOf(false) }
    var useLdap by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { KbApi.ssoOptions() }
            .onSuccess { ldapAvailable = it.optBoolean("ldap", false) }
    }
    val pwdFocus = remember { FocusRequester() }
    // 跟随应用内实际生效主题（KbTheme），严禁调 isSystemInDarkTheme()，否则系统深色+应用内浅色会出现白字压白底（N94/N132）
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val canSubmit = username.isNotBlank() && password.isNotBlank() && !loggingIn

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
                "欢迎回来",
                fontSize = 25.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(6.dp))
            Text("登录你的账号，继续沉淀知识", fontSize = 13.sp, color = KbTextDim)
            Spacer(Modifier.height(22.dp))

            // 登录方式切换：仅当后端开启 LDAP/AD 时出现（企业内网部署常见）
            if (ldapAvailable) {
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
                imeAction = ImeAction.Done,
                onImeAction = { if (canSubmit) doLogin("") }
            )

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
                        doLogin("")
                    },
                contentAlignment = Alignment.Center
            ) {
                if (loggingIn) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text(
                        "登  录",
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
                        doLogin(token)
                    },
                    onDismiss = { showCaptcha = false }
                )
            }
        }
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
