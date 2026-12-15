/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.common

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * 系统语音识别（RecognizerIntent）兜底封装：零第三方 SDK、零费用。
 *
 * 用法：`val speak = rememberSpeechToText { text -> ... }`，在麦克风按钮 onClick 里调 `speak()`。
 * 识别结果取 EXTRA_RESULTS 第一条；用户取消/无结果不回调。
 * 设备没有语音识别服务（极少见）时 Toast 提示，不崩溃。
 *
 * 说明：RecognizerIntent 拉起的是系统/Google 的识别 Activity，调用方无需 RECORD_AUDIO 权限。
 */
@Composable
fun rememberSpeechToText(onText: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val said = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!said.isNullOrEmpty()) onText(said)
        }
    }
    return remember(launcher) {
        {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toString())
                putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话…")
            }
            try {
                launcher.launch(intent)
            } catch (e: Exception) {
                Toast.makeText(ctx, "未找到可用的语音识别服务", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
