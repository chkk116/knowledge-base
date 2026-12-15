/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * 指纹 / 面容解锁（系统能力，零第三方 SDK）。
 *
 * 为什么不用 androidx.biometric：工程离线构建，Gradle 缓存里没有该库；而系统 API 已足够：
 * - API 28+：`android.hardware.biometrics.BiometricPrompt`（指纹/人脸/虹膜统一弹窗）；
 * - API 24-27：仅指纹，用已废弃但可用的 `FingerprintManager`。
 *
 * 本工具只负责「发起系统认证并回调成败」；失败/取消后由 LockScreen 的 PIN 输入兜底——
 * 不在这里做任何密码校验，避免和安全边界混在一起。
 */
object BiometricUnlock {

    /** 从 Compose 的 LocalContext 里向上找 Activity（ContextWrapper 链） */
    fun findActivity(ctx: Context): Activity? {
        var c: Context = ctx
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }

    /** 是否有可用的生物识别硬件（不判断是否已录入，录入情况交给系统弹窗提示） */
    fun isAvailable(ctx: Context): Boolean {
        val pm = ctx.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) ||
                pm.hasSystemFeature(PackageManager.FEATURE_FACE) ||
                pm.hasSystemFeature(PackageManager.FEATURE_IRIS)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        } else {
            false
        }
    }

    /** 发起系统认证。onSuccess/onError 均回调在主线程。 */
    fun authenticate(activity: Activity, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val executor = ContextCompat.getMainExecutor(activity)
            val prompt = android.hardware.biometrics.BiometricPrompt.Builder(activity)
                .setTitle("解锁知识库")
                .setSubtitle("请使用指纹或面容")
                .setNegativeButton("使用 PIN 码", executor) { _, _ -> onError("") }
                .build()
            prompt.authenticate(
                CancellationSignal(),
                executor,
                object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?
                    ) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        // 用户点「使用 PIN」也走这里，按普通提示处理而非红色报错
                        onError(errString?.toString() ?: "")
                    }
                }
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            val fm = activity.getSystemService(Context.FINGERPRINT_SERVICE) as? FingerprintManager
            if (fm == null || !fm.isHardwareDetected) {
                onError("设备不支持指纹解锁")
                return
            }
            @Suppress("DEPRECATION")
            if (!fm.hasEnrolledFingerprints()) {
                onError("尚未录入指纹，请先在系统设置中添加")
                return
            }
            @Suppress("DEPRECATION")
            fm.authenticate(
                null,
                CancellationSignal(),
                0,
                object : FingerprintManager.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult?) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onError(errString?.toString() ?: "")
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } else {
            onError("当前系统不支持生物识别")
        }
    }
}
