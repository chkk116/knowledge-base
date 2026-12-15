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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.AppLock
import com.kb.kbplatform.shell.data.BiometricUnlock
import kotlinx.coroutines.delay

/**
 * 应用锁解锁屏：输入 PIN 解锁；错误抖动提示并保留输入。
 * 密钥校验在 AppLock（salt+SHA-256），此处只做输入交互。
 */
@Composable
fun LockScreen() {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var attempts by remember { mutableStateOf(0) }

    // 指纹 / 面容：进屏自动拉起系统认证，失败或取消随时退回 PIN 输入
    val ctx = LocalContext.current
    val activity = remember(ctx) { BiometricUnlock.findActivity(ctx) }
    val canBiometric = remember(ctx) { BiometricUnlock.isAvailable(ctx) }
    var bioMsg by remember { mutableStateOf("") }

    fun tryBiometric() {
        val a = activity ?: return
        bioMsg = ""
        BiometricUnlock.authenticate(
            a,
            onSuccess = { AppLock.unlockWithBiometric() },
            onError = { bioMsg = it },
        )
    }

    LaunchedEffect(Unit) {
        if (canBiometric) {
            delay(350)  // 等首帧窗口就绪，避免系统弹窗在 Activity 未 resumed 时立刻报错
            tryBiometric()
        }
    }

    fun submitUnlock() {
        if (pin.length < 4) return
        if (AppLock.unlock(pin)) {
            pin = ""
        } else {
            attempts++
            error = "PIN 码不正确（第 $attempts 次尝试）"
            pin = ""
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("🔒", fontSize = 40.sp)
        Spacer(Modifier.height(14.dp))
        Text("知识库已锁定", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            if (canBiometric) "使用指纹 / 面容解锁，或输入 PIN 码" else "输入 PIN 码解锁",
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
                            else MaterialTheme.colorScheme.surfaceVariant,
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
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .padding(horizontal = 40.dp)
        )
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(error, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(18.dp))
        Button(
            onClick = { submitUnlock() },
            enabled = pin.length >= 4,
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .padding(horizontal = 40.dp)
                .height(46.dp)
        ) { Text("解 锁") }

        if (canBiometric) {
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = { tryBiometric() }) {
                Text("使用指纹 / 面容解锁", fontSize = 13.sp)
            }
            if (bioMsg.isNotEmpty()) {
                Text(bioMsg, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
