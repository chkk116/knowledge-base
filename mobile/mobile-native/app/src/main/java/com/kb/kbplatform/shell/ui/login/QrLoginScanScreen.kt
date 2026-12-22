/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.login

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.view.PreviewView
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.ui.asset.ScanCameraHolder
import com.kb.kbplatform.shell.ui.asset.ScanFrameOverlay
import com.kb.kbplatform.shell.ui.asset.bindCamera
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbWarn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private fun formatQrTime(millis: Long): String {
    if (millis <= 0L) return "刚刚"
    return SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(millis))
}

private enum class QrResultKind { NONE, APPROVED, REJECTED }

/**
 * 扫一扫登录网页 / 桌面 —— 对齐 Google 登录确认流程：
 *
 * 1. 扫到二维码（`KBQR:<ticket>`）或输入 8 位登录码后，先调 `POST /api/auth/qr/scan`：
 *    - 发起端屏幕立刻切换为「已在手机上扫描，请在手机上确认登录」；
 *    - 返回发起端设备/浏览器、IP、发起时间、8 位登录码（用于核对）。
 * 2. 展示全屏安全确认页（「这是你本人在登录吗？」），明确区分账号、目标设备、来源与风险提示；
 * 3. 用户必须显式点击「确认登录」或「不是我，拒绝」：
 *    - 确认 → `POST /api/auth/qr/confirm`，对方一次性换走 token；
 *    - 拒绝 → `POST /api/auth/qr/reject`，立即作废票据并通知发起端「已在手机上拒绝」。
 */
@Composable
fun QrLoginScanScreen(onBack: () -> Unit, initialCode: String? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var scanningInfo by remember { mutableStateOf(false) }
    var resultKind by remember { mutableStateOf(QrResultKind.NONE) }
    var resultMsg by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var manualOpen by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }

    // 待确认的票据原文（保留 KBQR: 前缀以准确识别来源）与服务端返回的发起端信息
    var pendingCode by remember { mutableStateOf<String?>(null) }
    var pendingInfo by remember { mutableStateOf<JSONObject?>(null) }
    var scanErr by remember { mutableStateOf("") }
    val myName by TokenStore.username.collectAsState()

    val holder = remember { ScanCameraHolder() }
    val handled = remember { AtomicBoolean(false) }

    DisposableEffect(holder) {
        onDispose { holder.release() }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> granted = ok }

    fun resetToScan() {
        pendingCode = null
        pendingInfo = null
        scanErr = ""
        err = ""
        resultKind = QrResultKind.NONE
        resultMsg = ""
        handled.set(false)
    }

    fun startInspect(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy || scanningInfo) return
        val isQr = text.startsWith("KBQR:", ignoreCase = true)
        if (isQr) {
            if (text.length <= "KBQR:".length) {
                err = "这不是本站的登录二维码"
                handled.set(false)
                return
            }
        } else if (text.length < 6) {
            err = "登录码格式不对，请核对后重新输入"
            handled.set(false)
            return
        }
        err = ""
        scanErr = ""
        pendingInfo = null
        pendingCode = text
        scanningInfo = true
        handled.set(true)
        scope.launch {
            try {
                val r = KbApi.qrScan(text)
                if (!r.optBoolean("ok", false)) {
                    throw IllegalStateException(r.optString("error").ifBlank { "登录码无效或已过期" })
                }
                pendingInfo = r
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                scanErr = e.message ?: "无法读取登录请求，请刷新二维码后重试"
            } finally {
                scanningInfo = false
            }
        }
    }

    fun doConfirm(raw: String) {
        if (busy) return
        busy = true
        err = ""
        scope.launch {
            try {
                val r = KbApi.qrConfirm(raw)
                if (!r.optBoolean("ok", false)) {
                    throw IllegalStateException(r.optString("error").ifBlank { "确认失败，请重试" })
                }
                val name = r.optString("username").ifBlank { myName.ifBlank { "当前账号" } }
                resultKind = QrResultKind.APPROVED
                resultMsg = "已允许账号「$name」登录\n网页 / 桌面端将在几秒内自动进入，可以关闭本页。"
                pendingCode = null
                pendingInfo = null
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                err = e.message ?: "确认失败，请重试"
            } finally {
                busy = false
            }
        }
    }

    fun doReject(raw: String) {
        if (busy) return
        busy = true
        err = ""
        scope.launch {
            try {
                val r = KbApi.qrReject(raw)
                if (!r.optBoolean("ok", false)) {
                    throw IllegalStateException(r.optString("error").ifBlank { "拒绝操作失败，请重试" })
                }
                resultKind = QrResultKind.REJECTED
                resultMsg = "已拒绝本次登录请求\n该二维码已立即失效。若非本人操作，建议前往个人中心修改密码。"
                pendingCode = null
                pendingInfo = null
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                err = e.message ?: "拒绝失败，请重试"
            } finally {
                busy = false
            }
        }
    }

    val currentOnScan = rememberUpdatedState<(String) -> Unit>({ code -> startInspect(code) })

    LaunchedEffect(initialCode) {
        val t = initialCode?.trim().orEmpty()
        if (t.isNotEmpty() && resultKind == QrResultKind.NONE && pendingCode == null) {
            startInspect(t)
        }
    }

    LaunchedEffect(torchOn, camera) {
        val c = camera ?: return@LaunchedEffect
        if (!c.cameraInfo.hasFlashUnit()) return@LaunchedEffect
        runCatching { c.cameraControl.enableTorch(torchOn) }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        TopBar(
            title = if (pendingCode != null) "登录安全确认" else "扫一扫登录网页",
            onBack = {
                if (pendingCode != null && !busy && initialCode.isNullOrBlank()) resetToScan() else onBack()
            },
            actions = {
                if (pendingCode == null && resultKind == QrResultKind.NONE && granted && camera?.cameraInfo?.hasFlashUnit() == true) {
                    IconButton(onClick = { torchOn = !torchOn }) {
                        Icon(
                            imageVector = if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                            contentDescription = if (torchOn) "关闭手电筒" else "打开手电筒",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        )

        when {
            resultKind != QrResultKind.NONE -> {
                val approved = resultKind == QrResultKind.APPROVED
                val tint = if (approved) KbGreen else KbRed
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(72.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (approved) Icons.Filled.CheckCircle else Icons.Filled.Block,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            if (approved) "已确认登录" else "已拒绝登录",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            resultMsg,
                            fontSize = 13.5.sp,
                            lineHeight = 21.sp,
                            color = KbTextDim,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(28.dp))
                        Button(
                            onClick = onBack,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text("完成", fontSize = 15.sp) }
                    }
                }
            }

            pendingCode != null -> {
                val code = pendingCode!!
                val info = pendingInfo
                val isQrSource = code.startsWith("KBQR:", ignoreCase = true)
                val displayName = info?.optString("displayName").orEmpty()
                    .ifBlank { info?.optString("username").orEmpty() }
                    .ifBlank { myName.ifBlank { "当前账号" } }
                val rawUsername = info?.optString("username").orEmpty().ifBlank { myName }
                val clientName = info?.optString("clientName").orEmpty().ifBlank { "网页 / 桌面端" }
                val reqIp = info?.optString("ip").orEmpty().ifBlank { "未知网络" }
                val reqCode = info?.optString("code").orEmpty()
                val reqTime = formatQrTime(info?.optLong("createdAt", 0L) ?: 0L)

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(KbBlue.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = KbBlue,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "这是你本人在登录吗？",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    // 账号胶囊（对齐 Google Prompt 显示目标账号）
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(KbBlue.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                displayName.take(1).uppercase(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = KbBlue,
                            )
                        }
                        Text(
                            if (rawUsername.isNotBlank() && rawUsername != displayName) "$displayName (@$rawUsername)"
                            else displayName,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Spacer(Modifier.height(22.dp))

                    when {
                        scanningInfo -> {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                            ) {
                                Column(
                                    Modifier.padding(vertical = 28.dp, horizontal = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = KbBlue)
                                    Text("正在校验登录请求与设备信息…", fontSize = 13.sp, color = KbTextDim)
                                }
                            }
                        }

                        scanErr.isNotEmpty() -> {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = KbRed.copy(alpha = 0.08f),
                                modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                            ) {
                                Column(
                                    Modifier.padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = KbRed, modifier = Modifier.size(28.dp))
                                    Text(scanErr, fontSize = 13.5.sp, color = KbRed, textAlign = TextAlign.Center)
                                }
                            }
                            Spacer(Modifier.height(22.dp))
                            Button(
                                onClick = { resetToScan() },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().height(48.dp),
                            ) { Text("重新扫码") }
                        }

                        else -> {
                            // 目标设备详情卡（对齐 Google 展示设备、IP、时间与核对码）
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Box(
                                            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(KbBlue.copy(alpha = 0.12f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Filled.Devices, contentDescription = null, tint = KbBlue, modifier = Modifier.size(20.dp))
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text("请求登录的设备", fontSize = 11.5.sp, color = KbTextDim)
                                            Text(clientName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                    ConfirmInfoRow("网络 IP", reqIp)
                                    ConfirmInfoRow("发起时间", reqTime)
                                    ConfirmInfoRow("验证来源", if (isQrSource) "扫描二维码" else "手动输入登录码")
                                    if (reqCode.isNotBlank()) {
                                        ConfirmInfoRow("核对登录码", reqCode, monospace = true)
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(
                                Modifier
                                    .widthIn(max = 460.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(KbWarn.copy(alpha = 0.12f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = KbWarn, modifier = Modifier.size(18.dp))
                                Text(
                                    "请核对电脑屏幕上的设备信息与 8 位登录码是否一致。如果这不是你本人的操作，请立即点击「不是我，拒绝」。",
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            if (err.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text(err, fontSize = 12.5.sp, color = KbRed, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }

                if (!scanningInfo && scanErr.isEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            enabled = !busy && pendingInfo != null,
                            onClick = { doConfirm(code) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = KbBlue, contentColor = Color.White),
                            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().height(48.dp),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (busy) "处理中…" else "是的，确认登录", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                        OutlinedButton(
                            enabled = !busy && pendingInfo != null,
                            onClick = { doReject(code) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = KbRed),
                            border = ButtonDefaults.outlinedButtonBorder(enabled = !busy && pendingInfo != null).copy(
                                brush = SolidColor(KbRed.copy(alpha = 0.45f))
                            ),
                            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().height(46.dp),
                        ) {
                            Text("不是我，拒绝", fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            else -> {
                if (err.isNotEmpty()) {
                    Text(
                        err,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.5.sp,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
                if (granted) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { c ->
                                val previewView = PreviewView(c).apply {
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                }
                                bindCamera(
                                    c, previewView, holder, handled,
                                    onCameraReady = { cam -> camera = cam },
                                    onResult = { code -> currentOnScan.value(code) }
                                )
                                previewView
                            },
                            onRelease = { holder.release() }
                        )
                        ScanFrameOverlay()
                        Text(
                            "扫码后将进入确认页，不会直接登录",
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 28.dp)
                        )
                    }
                } else {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("扫码需要相机权限", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "也可以点下方「输入登录码」，把网页上显示的 8 位码填进来。",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("授予相机权限")
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(enabled = !busy, onClick = {
                        handled.set(true)
                        err = ""
                        manualOpen = true
                    }) { Text("输入登录码") }
                }
            }
        }
    }

    if (manualOpen) {
        AlertDialog(
            onDismissRequest = { manualOpen = false; handled.set(false) },
            title = { Text("输入登录码") },
            text = {
                Column {
                    Text(
                        "网页或桌面端「扫码登录」下方会显示 8 位登录码，2 分钟内有效。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = manualText,
                        onValueChange = { manualText = it.uppercase() },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        label = { Text("如 7K2MQ9XA") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (err.isNotEmpty()) {
                        Text(err, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && manualText.trim().length >= 6,
                    onClick = {
                        val c = manualText.trim()
                        manualOpen = false
                        startInspect(c)
                    }
                ) { Text("下一步") }
            },
            dismissButton = {
                TextButton(onClick = { manualOpen = false; handled.set(false) }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ConfirmInfoRow(label: String, value: String, monospace: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.5.sp, color = KbTextDim, modifier = Modifier.width(84.dp))
        Text(
            value,
            fontSize = if (monospace) 14.sp else 13.sp,
            fontWeight = if (monospace) FontWeight.Bold else FontWeight.Medium,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
