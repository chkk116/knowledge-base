/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.kb.kbplatform.shell.data.AppLock
import com.kb.kbplatform.shell.data.BiometricUnlock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 应用锁解锁屏：输入 PIN 解锁；错误抖动提示并保留输入。
 * 密钥校验在 AppLock（salt+SHA-256），此处只做输入交互。
 */
@Composable
fun LockScreen() {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    // 防爆破：连续错误后进入冷却，剩余时间由 AppLock 持久化（杀进程也不清零）
    var cooldownMs by remember { mutableStateOf(AppLock.cooldownRemainingMs()) }
    var cooldownNonce by remember { mutableStateOf(0) }

    // 指纹 / 面容：硬件 + 已录入 + 用户开关三者都满足才自动弹；否则回退 PIN
    val ctx = LocalContext.current
    // 每次点击都重新取，避免首次组合时 Activity 还没挂上导致按钮永久失效
    val activity: android.app.Activity? = BiometricUnlock.findActivity(ctx)
    val bioHardware = remember(ctx) { BiometricUnlock.hasHardware(ctx) }
    // 已录入状态会变（用户去系统设置刚录完指纹再回来）：用可变状态，回前台重新探测
    var bioEnrolled by remember { mutableStateOf(BiometricUnlock.canAuthenticate(ctx)) }
    var bioPref by remember { mutableStateOf(AppLock.biometricEnabled()) }
    val bioUsable = bioHardware && bioEnrolled
    var bioMsg by remember { mutableStateOf("") }
    var prompting by remember { mutableStateOf(false) }
    var declined by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun tryBiometric() {
        if (prompting) return
        val a = activity ?: run {
            bioMsg = "暂时无法启动生物识别，请重试或输入 PIN"
            return
        }
        if (!BiometricUnlock.canAuthenticate(ctx)) {
            bioMsg = "请先在系统设置中录入指纹 / 面容"
            return
        }
        bioMsg = ""
        prompting = true
        BiometricUnlock.authenticate(
            a,
            onSuccess = {
                prompting = false
                AppLock.unlockWithBiometric()
            },
            onError = { m ->
                prompting = false
                // 空串 = 用户主动取消/点「使用 PIN」：本次锁屏不再自动骚扰，直到用户再点指纹
                if (m.isEmpty()) declined = true
                bioMsg = m
            },
        )
    }

    LaunchedEffect(Unit) {
        if (bioUsable && bioPref) {
            delay(350)  // 等首帧窗口就绪，避免系统弹窗在 Activity 未 resumed 时立刻报错
            tryBiometric()
        }
    }

    // 回前台（ON_RESUME）：重探设备能力（可能刚在系统设置录了指纹），满足条件再自动弹一次
    val promptingNow by rememberUpdatedState(prompting)
    val declinedNow by rememberUpdatedState(declined)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                bioEnrolled = BiometricUnlock.canAuthenticate(ctx)
                bioPref = AppLock.biometricEnabled()
                val usable = bioHardware && bioEnrolled && bioPref
                if (usable && !promptingNow && !declinedNow) {
                    scope.launch {
                        delay(400)
                        tryBiometric()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            BiometricUnlock.cancelActive()
        }
    }

    fun submitUnlock() {
        if (pin.length < 4 || cooldownMs > 0) return
        if (AppLock.unlock(pin)) {
            pin = ""
            return
        }
        pin = ""
        val left = AppLock.cooldownRemainingMs()
        if (left > 0) {
            // 触发冷却：只留倒计时那一行（自带「已临时锁定」），避免两行说同一件事
            error = ""
            cooldownMs = left
            cooldownNonce++
        } else {
            val n = AppLock.failures()
            error = "PIN 码不正确（连续第 $n 次，累计 5 次将临时锁定）"
        }
    }

    LaunchedEffect(cooldownNonce) {
        while (true) {
            cooldownMs = AppLock.cooldownRemainingMs()
            if (cooldownMs <= 0) break
            delay(500)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("🔒", fontSize = 40.sp)
        Spacer(Modifier.height(14.dp))
        Text("知识库已锁定", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                bioUsable -> "使用指纹 / 面容解锁，或输入 PIN 码"
                bioHardware -> "请先在系统设置录入指纹 / 面容，或输入 PIN 码"
                else -> "输入 PIN 码解锁"
            },
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(26.dp))

        // 圆点指示：已输入位数
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(6) { i ->
                val filled = i < pin.length
                Box(
                    Modifier
                        .size(12.dp)
                        .background(
                            if (filled) MaterialTheme.colorScheme.primary
                            // 未输入用 outlineVariant：surfaceVariant 与浅色背景几乎同色，看不出还有几位
                            else MaterialTheme.colorScheme.outlineVariant,
                            CircleShape
                        )
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = pin,
            onValueChange = { v ->
                pin = v.filter { it.isDigit() }.take(6)
                error = ""
            },
            placeholder = { Text("PIN 码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { submitUnlock() }),
            isError = error.isNotEmpty(),
            enabled = cooldownMs <= 0,
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .padding(horizontal = 40.dp)
        )
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(error, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        }
        if (cooldownMs > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                // 自带原因：冷却中杀掉 App 再进来时，内存里的错误文案已丢，只剩这行
                "错误次数过多，已临时锁定，请 ${(cooldownMs + 999) / 1000} 秒后再试",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.error
            )
        }

        Spacer(Modifier.height(18.dp))
        Button(
            onClick = { submitUnlock() },
            enabled = pin.length >= 4 && cooldownMs <= 0,
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .padding(horizontal = 40.dp)
                .height(46.dp)
        ) { Text("解 锁") }

        if (bioUsable) {
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = {
                declined = false
                if (!bioPref) {
                    AppLock.setBiometricEnabled(true)
                    bioPref = true
                }
                tryBiometric()
            }) {
                Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (bioPref) "使用指纹 / 面容解锁" else "开启并使用指纹 / 面容解锁", fontSize = 13.sp)
            }
            if (bioMsg.isNotEmpty()) {
                Text(bioMsg, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (bioHardware) {
            Spacer(Modifier.height(10.dp))
            Text("未检测到已录入的指纹 / 面容，请到系统设置添加后重新进入",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
