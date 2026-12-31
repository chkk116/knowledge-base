package com.kb.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI

/**
 * 把文本编码成二维码 PNG（zxing，纯 Java 无原生依赖）。
 * 桌面端不引入二维码控件，直接把矩阵画成图片交给 Compose 显示。
 */
private fun qrPng(text: String, size: Int = 480): ByteArray? = runCatching {
    val hints = mapOf(
        com.google.zxing.EncodeHintType.MARGIN to 1,
        com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8",
        com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
    )
    val m = com.google.zxing.qrcode.QRCodeWriter()
        .encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, hints)
    // 按矩阵实际尺寸画，再整体放大到 size：QRCodeWriter 在 size 小于模块数时会返回更大的矩阵，
    // 直接按 size 循环会把右侧/底部模块裁掉，生成的码扫不出来
    val img = java.awt.image.BufferedImage(m.width, m.height, java.awt.image.BufferedImage.TYPE_INT_RGB)
    for (x in 0 until m.width) for (y in 0 until m.height) {
        img.setRGB(x, y, if (m[x, y]) 0x1E2A3F else 0xFFFFFF)
    }
    java.io.ByteArrayOutputStream().use { baos ->
        javax.imageio.ImageIO.write(img, "png", baos)
        baos.toByteArray()
    }
}.getOrNull()

// 滑块验证码几何（与后端/登录页一致）：基准图 320×160，拼块 45×45
private const val CAP_BASE_W = 320
private const val CAP_BASE_H = 160
private const val CAP_PIECE = 45
private const val CAP_HANDLE = 40
private val CAP_PIECE_MAX = (CAP_BASE_W - CAP_PIECE).toFloat()

/** 用户名里要当场挡掉的字符：路径分隔符 + 服务端 UsernamePolicy 拒掉的竖线 */
private val USERNAME_BLOCKED = Regex("[\\\\/|]")

// 登录页配色（对齐飞书/钉钉桌面端：品牌渐变 + 白底表单）
// 黛青 + 月白 + 一点金：书院气，避开「AI 紫」
private val BrandStart = Color(0xFF1E3A3C)   // 深黛
private val BrandEnd = Color(0xFF2E5C55)     // 黛青
private val Accent = Color(0xFF2F6F63)       // 松绿（按钮/链接/聚焦）
private val Gold = Color(0xFFC9A96A)         // 点缀金
private val PageBg = Color(0xFFF7F5EF)       // 月白
private val FieldFill = Color(0xFFF8F7F2)
private val FieldBorder = Color(0xFFE5E1D6)
private val Placeholder = Color(0xFFA7A69D)
private val InkBtn = Color(0xFF26292F)      // 验证码滑块把手（深色）
private val ErrRed = Color(0xFFDC2626)
private val LinkColor = Accent

/**
 * 统一的点击入口：依赖版本对齐（foundation / material3 同为 1.13.0-beta02）后，
 * material3 提供的 LocalIndication 已是 IndicationNodeFactory，标准 clickable 可以直接用。
 * 保留这个函数只是为了让登录页各处调用点保持一致的 enabled 写法。
 */
@Composable
private fun Modifier.kbClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this
        .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
        .clickable(enabled = enabled, onClick = onClick)

@Composable
fun LoginScreen(initialServer: String, onLogin: (Session) -> Unit) {
    val server = initialServer.trim() // 界面不再暴露服务器地址：从配置/环境变量来
    var username by remember { mutableStateOf(ConfigStore.read()["username"] ?: "") }
    var password by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<CaptchaImg?>(null) } // 非 null = 验证码浮层展开
    var pendingU by remember { mutableStateOf("") }
    var pendingP by remember { mutableStateOf("") }
    var pieceLeft by remember { mutableStateOf(0f) }
    var capMsg by remember { mutableStateOf("") }
    var capErr by remember { mutableStateOf(false) }
    var capBusy by remember { mutableStateOf(false) }
    val trace = remember { mutableStateListOf<Pair<Int, Long>>() }
    val scope = rememberCoroutineScope()
    val userFocus = remember { FocusRequester() }
    val pwdFocus = remember { FocusRequester() }

    // App 扫一扫登录（2026-11-29）：桌面申请一次性票据 → App 扫码/输码确认 → 这里轮询换 token。
    // 桌面端不引入二维码库：二维码交给系统浏览器里的登录页渲染（浏览器只当"显示器"，不做登录），
    // 票据与 token 都只在桌面进程里流转。
    var qrTicket by remember { mutableStateOf<String?>(null) }
    // 票据密钥：只在桌面进程里流转，不进二维码，别人拿到 ticket 也换不到会话
    var qrSecret by remember { mutableStateOf("") }
    // 桌面端自己画二维码：不依赖系统浏览器（Wine / 无浏览器环境里浏览器可能压根打不开）
    var qrImage by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var qrCode by remember { mutableStateOf("") }
    var qrHint by remember { mutableStateOf("") }
    var qrBusy by remember { mutableStateOf(false) }

    // 域账号（AD/LDAP）快捷登录：与 Web 登录页同一个入口。接口 POST /api/auth/sso/ldap/login
    // 直接返回会话，不需要浏览器、也不弹滑块（域控自己会锁号，后端再做 IP/账号限流）。
    var ldapEnabled by remember { mutableStateOf(false) }
    var ldapMode by remember { mutableStateOf(false) }
    // 原生注册账号 & 令牌重置密码（受服务端 auth_policy.allowRegister 控制，默认关闭）
    var allowRegister by remember { mutableStateOf(false) }
    var registerMode by remember { mutableStateOf(false) }
    var regDisplayName by remember { mutableStateOf("") }
    var regConfirmPwd by remember { mutableStateOf("") }
    var successTip by remember { mutableStateOf("") }
    var resetDlgOpen by remember { mutableStateOf(false) }
    var resetTokenInput by remember { mutableStateOf("") }
    var resetNewPwd by remember { mutableStateOf("") }
    var resetConfirmPwd by remember { mutableStateOf("") }
    var resetBusy by remember { mutableStateOf(false) }
    var resetMsg by remember { mutableStateOf("") }

    LaunchedEffect(server) {
        allowRegister = false
        if (server.isNotBlank()) {
            runCatching { ApiClient(server).ssoOptions() }.onSuccess { ldapEnabled = it["ldap"] == true }
            runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val base = server.trimEnd('/')
                    val cli = java.net.http.HttpClient.newBuilder()
                        .connectTimeout(java.time.Duration.ofSeconds(6))
                        .build()
                    val req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("$base/api/public/login-config"))
                        .timeout(java.time.Duration.ofSeconds(6))
                        .header("User-Agent", "KbDesktop/1.1")
                        .GET()
                        .build()
                    val resp = cli.send(req, java.net.http.HttpResponse.BodyHandlers.ofString())
                    if (resp.statusCode() in 200..299) {
                        val obj = kotlinx.serialization.json.Json.parseToJsonElement(resp.body()) as? kotlinx.serialization.json.JsonObject
                        (obj?.get("allowRegister") as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
                    } else false
                }
            }.onSuccess { allowed ->
                allowRegister = allowed
                if (!allowed && registerMode) registerMode = false
            }
        }
    }

    fun closeCaptcha() {
        captcha = null
        trace.clear()
    }

    suspend fun loadCaptcha() {
        val api = ApiClient(server)
        pieceLeft = 0f
        trace.clear()
        capMsg = "拖动滑块完成拼图"
        capErr = false
        try {
            captcha = api.captcha()
        } catch (e: Exception) {
            e.rethrowCancel()
            captcha = null
            error = e.message ?: "验证码加载失败"
        }
    }

    suspend fun submitCaptcha() {
        val cap = captcha ?: return
        capBusy = true
        capMsg = "验证中…"
        try {
            val api = ApiClient(server)
            api.verifySlide(cap.token, pieceLeft.toInt(), trace.toList())
            if (registerMode) {
                capMsg = "验证通过，正在创建账号…"
                api.register(pendingU, pendingP, regDisplayName.trim().ifBlank { pendingU }, cap.token)
                closeCaptcha()
                capBusy = false
                registerMode = false
                regConfirmPwd = ""
                val autoToken = runCatching { api.login(pendingU, pendingP, "") }.getOrNull()
                if (!autoToken.isNullOrBlank()) {
                    ConfigStore.write(server, pendingU)
                    onLogin(Session(server, autoToken, pendingU))
                } else {
                    successTip = "账号「$pendingU」注册成功，请直接点击登录"
                }
            } else {
                capMsg = "验证通过，正在登录…"
                val token = api.login(pendingU, pendingP, cap.token)
                ConfigStore.write(server, pendingU)
                closeCaptcha()
                onLogin(Session(server, token, pendingU))
            }
        } catch (e: Exception) {
            e.rethrowCancel()
            capMsg = e.message ?: "验证失败"
            capErr = true
            capBusy = false
            loadCaptcha()
        }
    }

    fun tryRegister() {
        if (busy || captcha != null) return
        val u = username.trim()
        val regKinds = listOf(password.any { it.isLetter() }, password.any { it.isDigit() }, password.any { !it.isLetterOrDigit() }).count { it }
        when {
            u.length < 2 -> { error = "用户名至少 2 个字符"; return }
            password.length < 8 -> { error = "密码长度至少 8 位"; return }
            regKinds < 2 -> { error = "密码需包含字母、数字、符号中的至少两类"; return }
            password != regConfirmPwd -> { error = "两次输入的密码不一致"; return }
        }
        error = ""
        successTip = ""
        pendingU = u
        pendingP = password
        scope.launch {
            try {
                ApiClient(server)
            } catch (e: Exception) {
                e.rethrowCancel()
                error = "服务器地址无效"
                return@launch
            }
            loadCaptcha()
        }
    }

    fun tryLogin() {
        if (busy || captcha != null) return
        val u = username.trim()
        if (u.isEmpty() || password.isEmpty()) {
            error = "请输入用户名和密码"
            return
        }
        error = ""
        busy = true
        // 域账号登录：走 LDAP 接口，不做本地滑块（失败原因直接透出）
        if (ldapMode) {
            scope.launch {
                try {
                    val token = ApiClient(server).ldapLogin(u, password)
                    ConfigStore.write(server, u)
                    onLogin(Session(server, token, u))
                } catch (e: Exception) {
                    e.rethrowCancel()
                    error = e.message ?: "域账号登录失败"
                } finally {
                    busy = false
                }
            }
            return
        }
        scope.launch {
            // 服务器地址只校验一次，顺手把 client 留到后面复用（构造时会因 URI 非法抛异常）
            val api = try {
                ApiClient(server)
            } catch (e: Exception) {
                e.rethrowCancel()
                error = "服务器地址无效"
                busy = false
                return@launch
            }
            pendingU = u
            pendingP = password
            // 默认直接账密登录：服务端只在同 IP / 同账号近期失败过时才要求滑块，
            // 正常用户不必每登录一次都拖一遍拼图（失败会提示需要验证，再弹滑块）。
            try {
                val token = api.login(u, password, "")
                ConfigStore.write(server, u)
                onLogin(Session(server, token, u))
            } catch (e: Exception) {
                e.rethrowCancel()
                val msg = e.message ?: "登录失败"
                // 优先认服务端错误码，文案匹配只作兜底：改一次提示语就弹不出滑块太脆
                val needCaptcha = (e as? ApiError)?.code == "CAPTCHA_REQUIRED" || msg.contains("滑动验证")
                if (needCaptcha) {
                    loadCaptcha()
                } else {
                    error = msg
                }
            } finally {
                busy = false
            }
        }
    }

    /** 申请票据并把二维码开在浏览器里；桌面自己轮询（浏览器页面只显示，不参与登录） */
    fun startQr() {
        if (qrBusy) return
        qrBusy = true
        qrHint = "正在准备登录码…"
        scope.launch {
            try {
                val t = ApiClient(server).qrTicket()
                qrImage = null
                qrTicket = t.ticket
                qrSecret = t.secret
                qrCode = t.code
                qrHint = "用 App「扫一扫」扫码或输入下方登录码，扫完请在手机上确认登录"
                // 浏览器只负责把二维码画出来（桌面端没有二维码库），会话仍然只落在桌面进程
                // 480×480 的像素循环 + PNG 编码有几十毫秒，放到 IO 线程，别卡住登录页
                val img = withContext(Dispatchers.IO) {
                    runCatching { qrPng("KBQR:${t.ticket}")?.decodeToImageBitmap() }.getOrNull()
                }
                qrImage = img
                if (img == null) qrHint = "二维码生成失败，请把下面的登录码输进 App"
            } catch (e: Exception) {
                e.rethrowCancel()
                qrHint = e.message ?: "获取登录码失败，请稍后重试"
                qrTicket = null
            } finally {
                qrBusy = false
            }
        }
    }

    // 轮询票据：CONFIRMED 时服务端一次性下发 token，直接进主界面；过期就提示重新获取
    LaunchedEffect(qrTicket) {
        val t = qrTicket ?: return@LaunchedEffect
        val api = ApiClient(server)
        while (true) {
            kotlinx.coroutines.delay(1500)
            val st = try { api.qrStatus(t, qrSecret) } catch (e: Exception) { continue }
            when (st.status) {
                "CONFIRMED" -> {
                    val tk = st.token
                    if (!tk.isNullOrBlank()) {
                        val name = st.username?.takeIf { it.isNotBlank() } ?: username.ifBlank { "用户" }
                        ConfigStore.write(server, name)
                        qrTicket = null
                        onLogin(Session(server, tk, name))
                    }
                    return@LaunchedEffect
                }
                "SCANNED" -> {
                    qrHint = "已在手机上扫描，请在手机上点击「确认登录」"
                }
                "REJECTED" -> {
                    qrTicket = null
                    qrImage = null
                    qrCode = ""
                    qrHint = "已在手机上拒绝本次登录，请点「重新获取」"
                    return@LaunchedEffect
                }
                "EXPIRED", "UNKNOWN" -> {
                    qrTicket = null
                    qrCode = ""
                    qrHint = "登录码已过期，请点「重新获取」"
                    return@LaunchedEffect
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(PageBg)
            .onPreviewKeyEvent { e ->
                // 账号已填但密码为空时按回车先跳密码框；都填好按回车直接提交（验证码浮层开着时不抢）
                if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && captcha == null && !busy) {
                    if (username.isNotBlank() && password.isEmpty()) {
                        // 已经在密码框里按回车时再 requestFocus 是空操作：改成明确提示，
                        // 否则这一次回车被吞掉、用户看不到任何反馈（原来回车总会走 tryLogin 弹校验）
                        runCatching { pwdFocus.requestFocus() }
                        if (error.isBlank()) error = "请输入密码"
                    } else {
                        tryLogin()
                    }
                    true
                } else false
            },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 820.dp
            val narrow = !wide

            // 表单内容（宽屏放右侧白底区，窄屏放居中白卡里）
            val fields: @Composable ColumnScope.() -> Unit = {
                if (narrow) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(11.dp))
                                .background(Brush.linearGradient(listOf(BrandStart, BrandEnd))),
                            contentAlignment = Alignment.Center,
                        ) { BrandGlyph(Color.White, Modifier.size(22.dp)) }
                        Spacer(Modifier.width(10.dp))
                        Text("知识库", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                    }
                    Spacer(Modifier.height(22.dp))
                }

                Text("欢迎回来", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                Spacer(Modifier.height(8.dp))
                Text("登录知识库，继续整理与查阅", fontSize = 13.sp, color = KbTextSub)
                Spacer(Modifier.height(26.dp))

                LoginField(
                    value = username,
                    onChange = { raw ->
                        // 拖入文件时窗口会把整条路径当文本插进焦点框。原来只把 `/` `\` 删掉，
                        // `/data/home/kbtest/a.png` 就变成 `datahomekbtesta.png` 混进用户名（N118）。
                        // 这里改成：整段带路径分隔符的输入直接丢弃（不更新 state），保留原值并提示。
                        if (raw.contains('/') || raw.contains('\\')) {
                            error = "不支持拖入文件，请手动输入账号"
                        } else {
                            username = raw.replace(USERNAME_BLOCKED, "").take(64)
                            error = ""
                        }
                    },
                    hint = "请输入用户名",
                    focusRequester = userFocus,
                    leading = { focused -> FieldGlyph(FieldIconKind.USER, if (focused) Accent else Placeholder, Modifier.size(17.dp)) },
                    trailing = if (username.isNotEmpty()) {
                        {
                            Box(
                                Modifier.size(24.dp).clip(CircleShape)
                                    .kbClickable { username = ""; error = ""; runCatching { userFocus.requestFocus() } },
                                contentAlignment = Alignment.Center,
                            ) { CloseGlyph(Placeholder, Modifier.size(9.dp)) }
                        }
                    } else null,
                )
                Spacer(Modifier.height(14.dp))
                LoginField(
                    value = password,
                    onChange = { raw ->
                        // 焦点在密码框时拖入文件，整条路径同样会被塞进来（N118 只挡了用户名框）
                        if (raw.contains('/') || raw.contains('\\')) {
                            error = "不支持拖入文件，请手动输入密码"
                        } else {
                            password = raw
                            error = ""
                        }
                    },
                    hint = "请输入密码",
                    obscure = !showPwd,
                    focusRequester = pwdFocus,
                    leading = { focused -> FieldGlyph(FieldIconKind.LOCK, if (focused) Accent else Placeholder, Modifier.size(17.dp)) },
                    trailing = {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape)
                                .kbClickable { showPwd = !showPwd },
                            contentAlignment = Alignment.Center,
                        ) { EyeGlyph(showPwd, if (showPwd) Accent else Placeholder, Modifier.size(18.dp)) }
                    },
                )

                if (registerMode) {
                    Spacer(Modifier.height(12.dp))
                    LoginField(
                        value = regDisplayName,
                        onChange = { regDisplayName = it.take(32); error = "" },
                        hint = "显示昵称（选填，默认同用户名）",
                        leading = { focused -> FieldGlyph(FieldIconKind.USER, if (focused) Accent else Placeholder, Modifier.size(17.dp)) },
                    )
                    Spacer(Modifier.height(12.dp))
                    LoginField(
                        value = regConfirmPwd,
                        onChange = { regConfirmPwd = it; error = "" },
                        hint = "确认密码（至少 8 位，含两类字符）",
                        obscure = !showPwd,
                        leading = { focused -> FieldGlyph(FieldIconKind.LOCK, if (focused) Accent else Placeholder, Modifier.size(17.dp)) },
                    )
                }

                if (ldapEnabled && !registerMode) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (ldapMode) "← 返回普通登录" else "使用域账号（AD/LDAP）登录",
                        fontSize = 12.sp, color = LinkColor,
                        modifier = Modifier.kbClickable { ldapMode = !ldapMode; error = "" },
                    )
                    if (ldapMode) {
                        Text("密码由域控校验，本站不保存", fontSize = 11.sp, color = Placeholder)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (allowRegister || registerMode) {
                        Text(
                            if (registerMode) "← 已有账号？返回登录" else "没有账号？立即注册",
                            fontSize = 12.sp,
                            color = LinkColor,
                            modifier = Modifier.kbClickable {
                                registerMode = !registerMode
                                ldapMode = false
                                error = ""
                                successTip = ""
                            },
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    if (!registerMode) {
                        Text(
                            "忘记密码？",
                            fontSize = 12.sp,
                            color = LinkColor,
                            modifier = Modifier.kbClickable {
                                resetTokenInput = ""
                                resetNewPwd = ""
                                resetConfirmPwd = ""
                                resetMsg = ""
                                resetDlgOpen = true
                            },
                        )
                    }
                }
                if (successTip.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFECFDF5))
                            .border(1.dp, Color(0xFFA7F3D0), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(successTip, color = Color(0xFF047857), fontSize = 12.sp)
                    }
                }
                if (error.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ErrRed.copy(alpha = 0.07f))
                            .border(1.dp, ErrRed.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(error, color = ErrRed, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))

                // 主按钮：品牌渐变（大厂桌面端常见）
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brush.horizontalGradient(listOf(BrandStart, BrandEnd)))
                        .alpha(if (busy || capBusy) 0.55f else 1f)
                        .kbClickable(enabled = !busy && !capBusy) {
                            if (registerMode) tryRegister() else tryLogin()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when {
                            busy -> "连接中…"
                            registerMode -> "注 册 账 号"
                            ldapMode -> "域账号登录"
                            else -> "登 录"
                        },
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    )
                }

                // ---- App 扫一扫登录（App 已登录时扫一扫即可完成桌面登录）----
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(1.dp).background(FieldBorder))
                    Text("或", fontSize = 11.5.sp, color = Placeholder, modifier = Modifier.padding(horizontal = 10.dp))
                    Box(Modifier.weight(1f).height(1.dp).background(FieldBorder))
                }
                Spacer(Modifier.height(12.dp))
                if (qrTicket == null) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(Accent.copy(alpha = 0.08f))
                            .alpha(if (qrBusy) 0.55f else 1f)
                            .kbClickable(enabled = !qrBusy) { startQr() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (qrBusy) "准备中…" else "用 App 扫一扫登录",
                            fontSize = 13.5.sp, color = Accent,
                        )
                    }
                } else {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        qrImage?.let { img ->
                            androidx.compose.foundation.Image(
                                img, "扫码登录二维码",
                                Modifier.size(148.dp).padding(bottom = 8.dp),
                            )
                        }
                        Text("或在 App 里输入登录码", fontSize = 11.5.sp, color = Placeholder)
                        Text(
                            qrCode, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = KbTextMain,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                        Text(qrHint, fontSize = 11.5.sp, color = KbTextSub, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "重新获取", fontSize = 12.sp, color = LinkColor,
                            modifier = Modifier.kbClickable { startQr() },
                        )
                    }
                }

                Spacer(Modifier.height(22.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("登录即表示同意", fontSize = 11.5.sp, color = Placeholder)
                    Text(
                        "《隐私政策》", fontSize = 11.5.sp, color = LinkColor,
                        modifier = Modifier.kbClickable { openWeb(server, "/privacy") },
                    )
                    Text("与", fontSize = 11.5.sp, color = Placeholder)
                    Text(
                        "《免责声明》", fontSize = 11.5.sp, color = LinkColor,
                        modifier = Modifier.kbClickable { openWeb(server, "/disclaimer") },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("v${AppInfo.versionName} · 桌面端", fontSize = 11.sp, color = Placeholder)
            }

            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    BrandPanel(Modifier.weight(0.46f).fillMaxHeight())
                    Box(
                        Modifier.weight(0.54f).fillMaxHeight().background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(Modifier.width(376.dp), content = fields)
                    }
                }
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            Modifier
                                .width(400.dp)
                                .shadow(18.dp, RoundedCornerShape(20.dp), clip = false)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.White)
                                .padding(horizontal = 34.dp, vertical = 32.dp),
                            content = fields,
                        )
                    }
                }
            }

            if (resetDlgOpen) {
                var showResetNew by remember { mutableStateOf(false) }
                var showResetConfirm by remember { mutableStateOf(false) }
                val hasLen = resetNewPwd.length >= 8
                val kinds = listOf(
                    resetNewPwd.any { it.isLetter() },
                    resetNewPwd.any { it.isDigit() },
                    resetNewPwd.any { !it.isLetterOrDigit() },
                ).count { it }
                val hasKinds = kinds >= 2
                val strengthLevel = when {
                    resetNewPwd.isEmpty() -> 0
                    resetNewPwd.length >= 10 && kinds >= 3 -> 3
                    hasLen && hasKinds -> 2
                    else -> 1
                }
                val strengthColor = when (strengthLevel) {
                    3 -> Color(0xFF059669)
                    2 -> KbPrimary
                    1 -> Color(0xFFD97706)
                    else -> Color(0xFFE2E8F0)
                }
                val strengthLabel = when (strengthLevel) {
                    3 -> "强"; 2 -> "中"; 1 -> "偏弱"; else -> ""
                }
                val confirmMismatch = resetConfirmPwd.isNotEmpty() && resetConfirmPwd != resetNewPwd
                val confirmOk = resetConfirmPwd.isNotEmpty() && resetNewPwd.isNotEmpty() && resetConfirmPwd == resetNewPwd

                KbDialog(
                    onDismissRequest = { if (!resetBusy) resetDlgOpen = false },
                    title = {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("重置登录密码", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            Text("重置后全部设备需使用新密码重新登录", fontSize = 11.5.sp, fontWeight = FontWeight.Normal, color = KbTextSub)
                        }
                    },
                    text = {
                        Column(Modifier.widthIn(min = 380.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "粘贴管理员生成或邮件收到的重置链接 / 令牌；也可在网页端登录页用已验证邮箱自助找回。",
                                fontSize = 12.sp,
                                color = KbTextSub,
                                lineHeight = 18.sp,
                            )
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("重置链接或令牌", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                                BasicTextField(
                                    value = resetTokenInput,
                                    onValueChange = { resetTokenInput = it; resetMsg = "" },
                                    singleLine = true,
                                    textStyle = TextStyle(fontSize = 13.sp, color = KbTextMain),
                                    cursorBrush = SolidColor(KbPrimary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Color(0xFFF8FAFC))
                                        .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(9.dp)),
                                    decorationBox = { inner ->
                                        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                                            if (resetTokenInput.isEmpty()) Text("粘贴完整链接或 token 参数", fontSize = 12.5.sp, color = Color(0xFF94A3B8))
                                            inner()
                                        }
                                    },
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                DesktopPasswordField(
                                    label = "新密码",
                                    value = resetNewPwd,
                                    onValueChange = { resetNewPwd = it; resetMsg = "" },
                                    placeholder = "至少 8 位，含字母/数字/符号中两类",
                                    visible = showResetNew,
                                    onToggleVisible = { showResetNew = !showResetNew },
                                )
                                if (resetNewPwd.isNotEmpty()) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        for (i in 1..3) {
                                            Box(
                                                Modifier.weight(1f).height(4.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(if (i <= strengthLevel) strengthColor else Color(0xFFE2E8F0)),
                                            )
                                        }
                                        Text(
                                            strengthLabel,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = strengthColor,
                                            modifier = Modifier.width(26.dp),
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        (if (hasLen) "✓ " else "· ") + "至少 8 位",
                                        fontSize = 11.sp,
                                        color = if (hasLen) Color(0xFF059669) else KbTextSub,
                                    )
                                    Text(
                                        (if (hasKinds) "✓ " else "· ") + "含字母/数字/符号中两类",
                                        fontSize = 11.sp,
                                        color = if (hasKinds) Color(0xFF059669) else KbTextSub,
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                DesktopPasswordField(
                                    label = "确认新密码",
                                    value = resetConfirmPwd,
                                    onValueChange = { resetConfirmPwd = it; resetMsg = "" },
                                    placeholder = "请再次输入新密码",
                                    visible = showResetConfirm,
                                    onToggleVisible = { showResetConfirm = !showResetConfirm },
                                    isError = confirmMismatch,
                                )
                                if (confirmMismatch) {
                                    Text("两次输入的新密码不一致", fontSize = 11.sp, color = ErrRed)
                                } else if (confirmOk) {
                                    Text("✓ 两次输入一致", fontSize = 11.sp, color = Color(0xFF059669))
                                }
                            }
                            if (resetMsg.isNotEmpty()) {
                                Box(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFFFEF2F2))
                                        .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                ) {
                                    Text(resetMsg, fontSize = 11.5.sp, color = ErrRed)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KbGhostAction("网页端找回") {
                                openWeb(server, "/login")
                            }
                            KbPrimaryAction(if (resetBusy) "提交中…" else "确认重置", enabled = !resetBusy) {
                                when {
                                    resetTokenInput.isBlank() -> { resetMsg = "请粘贴重置链接或令牌"; return@KbPrimaryAction }
                                    resetNewPwd.length < 8 -> { resetMsg = "新密码长度至少 8 位"; return@KbPrimaryAction }
                                    kinds < 2 -> { resetMsg = "新密码需包含字母、数字、符号中的至少两类"; return@KbPrimaryAction }
                                    resetNewPwd != resetConfirmPwd -> { resetMsg = "两次输入的新密码不一致"; return@KbPrimaryAction }
                                }
                                resetBusy = true
                                resetMsg = ""
                                scope.launch {
                                    try {
                                        ApiClient(server).resetPasswordByToken(resetTokenInput, resetNewPwd)
                                        resetDlgOpen = false
                                        successTip = "密码已重置，请使用新密码登录"
                                    } catch (e: Exception) {
                                        e.rethrowCancel()
                                        resetMsg = e.message ?: "重置失败"
                                    } finally {
                                        resetBusy = false
                                    }
                                }
                            }
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { if (!resetBusy) resetDlgOpen = false }) {
                            Text("取消", fontSize = 12.sp, color = KbTextSub)
                        }
                    },
                )
            }

        // 验证码浮层（安全验证卡：头部标题 + 关闭，舞台右上角换一张）
        if (captcha != null) {
            val scrimInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Box(
                Modifier.fillMaxSize().background(Color(0x66000000))
                    .clickable(interactionSource = scrimInteraction, indication = null) {},
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .border(1.dp, FieldBorder, RoundedCornerShape(16.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        Modifier.width(CAP_BASE_W.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("安全验证", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .kbClickable(enabled = !capBusy) { closeCaptcha() },
                            contentAlignment = Alignment.Center,
                        ) { CloseGlyph(KbTextSub, Modifier.size(11.dp)) }
                    }
                    Spacer(Modifier.height(12.dp))
                    Box {
                        CaptchaStage(
                            captcha = captcha!!,
                            pieceLeft = pieceLeft,
                            onDrag = { dx ->
                                if (capBusy) return@CaptchaStage
                                val before = pieceLeft
                                pieceLeft = (pieceLeft + dx).coerceIn(0f, CAP_PIECE_MAX)
                                if (pieceLeft != before) trace.add(pieceLeft.toInt() to System.currentTimeMillis())
                            },
                            onRelease = {
                                if (!capBusy && captcha != null) scope.launch { submitCaptcha() }
                            },
                        )
                        // 换一张：舞台右上角小圆钮
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color(0xF2FFFFFF))
                                .border(1.dp, FieldBorder, CircleShape)
                                .kbClickable(enabled = !capBusy) { scope.launch { loadCaptcha() } },
                            contentAlignment = Alignment.Center,
                        ) { RefreshGlyph(KbTextMain, Modifier.size(13.dp)) }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        capMsg,
                        fontSize = 12.sp,
                        color = if (capErr) ErrRed else KbTextSub,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(CAP_BASE_W.dp),
                    )
                }
            }
        }
    }

    LaunchedEffect(Unit) { runCatching { userFocus.requestFocus() } }
}

/** 左侧品牌区：品牌渐变 + 产品名 + 卖点（对齐飞书/钉钉桌面登录的左栏） */
@Composable
private fun BrandPanel(modifier: Modifier) {
    Box(modifier.background(Brush.linearGradient(listOf(BrandStart, BrandEnd)))) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color.White.copy(alpha = 0.07f), radius = size.minDimension * 0.62f,
                center = Offset(size.width * 0.92f, size.height * 0.08f))
            drawCircle(Color.White.copy(alpha = 0.05f), radius = size.minDimension * 0.46f,
                center = Offset(size.width * 0.02f, size.height * 0.94f))
            drawCircle(Color.White.copy(alpha = 0.045f), radius = size.minDimension * 0.22f,
                center = Offset(size.width * 0.74f, size.height * 0.78f))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 44.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(46.dp).clip(RoundedCornerShape(13.dp))
                        .background(Color.White.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) { BrandGlyph(Color.White, Modifier.size(26.dp)) }
                Spacer(Modifier.width(12.dp))
                Text("知识库", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }

            Spacer(Modifier.weight(1f))
            Box(Modifier.width(34.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Gold))
            Spacer(Modifier.height(18.dp))
            Text(
                "让知识有序沉淀", fontSize = 32.sp, fontWeight = FontWeight.Bold,
                color = Color.White, lineHeight = 42.sp,
            )
            Spacer(Modifier.height(12.dp))
            Text("一处检索，随时协作，多端同步", fontSize = 15.sp, color = Color.White.copy(alpha = 0.82f))
            Spacer(Modifier.height(30.dp))
            listOf(
                "统一检索 · 一处找到所有资料",
                "多人协作 · 实时同步编辑",
                "多端同步 · 桌面与手机无缝衔接",
            ).forEach {
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.75f)))
                    Spacer(Modifier.width(10.dp))
                    Text(it, fontSize = 13.5.sp, color = Color.White.copy(alpha = 0.9f))
                }
            }
        }
    }
}

private enum class FieldIconKind { USER, LOCK }

/** 输入框前置线性图标（自绘，免引入 material-icons-extended） */
@Composable
private fun FieldGlyph(kind: FieldIconKind, tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h)
        val stroke = Stroke(width = s * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            FieldIconKind.USER -> {
                drawCircle(tint, radius = s * 0.2f, center = Offset(w / 2, h * 0.33f), style = stroke)
                val p = Path()
                p.moveTo(w * 0.2f, h * 0.87f)
                p.quadraticBezierTo(w / 2, h * 0.52f, w * 0.8f, h * 0.87f)
                drawPath(p, tint, style = stroke)
            }
            FieldIconKind.LOCK -> {
                drawRoundRect(
                    tint, topLeft = Offset(w * 0.22f, h * 0.46f),
                    size = Size(w * 0.56f, h * 0.4f),
                    cornerRadius = CornerRadius(s * 0.1f), style = stroke,
                )
                val p = Path()
                p.moveTo(w * 0.34f, h * 0.46f)
                p.lineTo(w * 0.34f, h * 0.34f)
                p.quadraticBezierTo(w / 2, h * 0.12f, w * 0.66f, h * 0.34f)
                p.lineTo(w * 0.66f, h * 0.46f)
                drawPath(p, tint, style = stroke)
            }
        }
    }
}

/** 密码可见性眼睛（显示时无斜杠，隐藏时加一道斜杠） */
@Composable
private fun EyeGlyph(visible: Boolean, tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = Path()
        p.moveTo(0f, h / 2)
        p.quadraticBezierTo(w / 2, 0f, w, h / 2)
        p.quadraticBezierTo(w / 2, h, 0f, h / 2)
        drawPath(p, tint, style = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(tint, radius = w * 0.13f, center = Offset(w / 2, h / 2))
        if (!visible) {
            drawLine(tint, Offset(w * 0.14f, h * 0.86f), Offset(w * 0.86f, h * 0.14f), w * 0.08f, StrokeCap.Round)
        }
    }
}

/** 大厂式输入框：浅灰底、圆角、聚焦品牌描边、前后可带图标 */
@Composable
private fun LoginField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    obscure: Boolean = false,
    focusRequester: FocusRequester? = null,
    leading: (@Composable (Boolean) -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val outerShape = RoundedCornerShape(12.dp)
    val innerShape = RoundedCornerShape(10.dp)
    // 外层留 2.5dp 柔和聚焦光环槽位（不抖动布局），聚焦时白底 + 1.5dp 主色描边 + 淡光晕
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (focused) Accent.copy(alpha = 0.11f) else Color.Transparent, outerShape)
            .padding(2.5.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(fontSize = 14.sp, color = KbTextMain),
            visualTransformation = if (obscure) PasswordVisualTransformation() else VisualTransformation.None,
            cursorBrush = SolidColor(Accent),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .hoverable(hoverSource)
                .let { m -> if (focusRequester != null) m.focusRequester(focusRequester) else m }
                .onFocusChanged { focused = it.isFocused }
                .clip(innerShape)
                .background(
                    when {
                        focused -> Color.White
                        hovered -> Color(0xFFFCFBF8)
                        else -> FieldFill
                    }
                )
                .border(
                    width = if (focused) 1.5.dp else 1.dp,
                    color = when {
                        focused -> Accent
                        hovered -> Color(0xFFD2CEC0)
                        else -> FieldBorder
                    },
                    shape = innerShape,
                ),
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leading != null) { leading(focused); Spacer(Modifier.width(10.dp)) }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) Text(hint, fontSize = 13.5.sp, color = Placeholder)
                        inner()
                    }
                    if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
                }
            },
        )
    }
}

@Composable
private fun CaptchaStage(
    captcha: CaptchaImg,
    pieceLeft: Float,
    onDrag: (Float) -> Unit,
    onRelease: () -> Unit,
) {
    val bgBmp = remember(captcha) { runCatching { captcha.bg.decodeToImageBitmap() }.getOrNull() }
    // 拖拽拿到的是像素增量，舞台尺寸与拼块坐标都是 dp：必须用密度折算，否则 125%/150% 缩放下位移比不是 1:1
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pieceBmp = remember(captcha) { runCatching { captcha.piece.decodeToImageBitmap() }.getOrNull() }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // 舞台：按基准 1:1 呈现（320×160 dp），拖拽坐标即基准坐标
        Box(
            Modifier
                .size(CAP_BASE_W.dp, CAP_BASE_H.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFEDEFF3)),
        ) {
            if (bgBmp != null) {
                Image(bgBmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            }
            if (pieceBmp != null) {
                Image(
                    pieceBmp,
                    null,
                    Modifier
                        .offset(x = pieceLeft.dp, y = captcha.pieceY.dp)   // pieceY 也是 320×160 基准坐标，按 dp 用
                        .size(CAP_PIECE.dp, CAP_PIECE.dp),
                    contentScale = ContentScale.FillBounds,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        // 滑条：全圆角药丸，墨色把手，提示文字随拖动淡出
        Box(
            Modifier
                .size(CAP_BASE_W.dp, 34.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(Color.White)
                .border(1.dp, FieldBorder, RoundedCornerShape(17.dp)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                "拖动滑块完成拼图",
                fontSize = 11.5.sp,
                color = Placeholder,
                modifier = Modifier
                    .align(Alignment.Center)
                    .alpha(1f - 0.85f * (pieceLeft / CAP_PIECE_MAX)),
            )
            Box(
                Modifier
                    .offset(x = (pieceLeft / CAP_PIECE_MAX * (CAP_BASE_W - CAP_HANDLE)).dp)
                    .size(CAP_HANDLE.dp, 26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (pieceLeft >= CAP_PIECE_MAX) Accent else InkBtn)
                    .pointerInput(captcha, density) {
                        detectDragGestures(
                            onDragEnd = { onRelease() },
                            // 取消（窗口失焦、手势被抢占）不代表用户滑完了：提交只会换一张新票据并报错
                            onDragCancel = { },
                        ) { change, dragAmount ->
                            change.consume()
                            // dragAmount 是像素，pieceLeft 按 dp 记（基准 320×160），不折算会让拼块走不到指定位置
                            onDrag(dragAmount.x / density.density)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                // 把手上三道横线
                Canvas(Modifier.size(14.dp, 10.dp)) {
                    val stroke = Stroke(width = 1.6f, cap = StrokeCap.Round)
                    for (i in 0..2) {
                        val y = size.height * (i + 1) / 4f
                        drawLine(Color.White, Offset(0f, y), Offset(size.width, y), stroke.width, StrokeCap.Round)
                    }
                }
            }
        }
    }
}

/** 关闭 × */
@Composable
private fun CloseGlyph(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        drawLine(tint, Offset(0f, 0f), Offset(w, w), 1.8f, StrokeCap.Round)
        drawLine(tint, Offset(w, 0f), Offset(0f, w), 1.8f, StrokeCap.Round)
    }
}

/** 换一张 ↻（270° 圆弧 + 箭头三角，顺时针到 9 点钟方向朝上） */
@Composable
private fun RefreshGlyph(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.width
        val r = s * 0.36f
        val c = s / 2f
        drawArc(
            color = tint,
            startAngle = -90f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(c - r, c - r),
            size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
            style = Stroke(width = s * 0.14f, cap = StrokeCap.Round),
        )
        // 弧末端在 9 点钟位置（x = c - r），顺时针运动方向朝上 → 箭头朝上
        val ex = c - r
        val path = Path()
        path.moveTo(ex, c - s * 0.24f)
        path.lineTo(ex - s * 0.13f, c + s * 0.02f)
        path.lineTo(ex + s * 0.13f, c + s * 0.02f)
        path.close()
        drawPath(path, tint)
    }
}

/** 品牌图标：三本抽象书块（与 Electron 版 build-icon 设计一致） */
@Composable
private fun BrandGlyph(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.width
        val path = Path()
        // 三本书块
        path.moveTo(s * 0.16f, s * 0.62f); path.lineTo(s * 0.42f, s * 0.28f); path.lineTo(s * 0.50f, s * 0.36f)
        path.moveTo(s * 0.34f, s * 0.80f); path.lineTo(s * 0.62f, s * 0.44f); path.lineTo(s * 0.72f, s * 0.54f)
        path.moveTo(s * 0.54f, s * 0.94f); path.lineTo(s * 0.80f, s * 0.62f); path.lineTo(s * 0.92f, s * 0.74f)
        drawPath(path, tint, style = Stroke(width = s * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        // 书架线
        drawLine(tint, Offset(s * 0.10f, s * 0.97f), Offset(s * 0.94f, s * 0.97f), s * 0.075f, StrokeCap.Round)
    }
}

/** 用系统浏览器打开站内页面（忘记密码 / 隐私 / 免责） */
private fun openWeb(server: String, path: String) {
    val base = server.trimEnd('/')
    // 只放行 http/https：配置里的 javascript:/file: 等协议交给 Desktop.browse 行为不可控
    if (!base.startsWith("http://", true) && !base.startsWith("https://", true)) return
    runCatching { Desktop.getDesktop().browse(URI(base + path)) }
}
