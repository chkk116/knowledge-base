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

    /** MainActivity 在 onStart/onStop 维护：Compose LocalContext 取不到 Activity 时兜底 */
    @Volatile
    var currentActivity: Activity? = null

    /** 从 Compose 的 LocalContext 里向上找 Activity（ContextWrapper 链）；找不到用 currentActivity */
    fun findActivity(ctx: Context): Activity? {
        var c: Context = ctx
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return currentActivity
    }

    /** 是否有生物识别硬件（不判断是否已录入） */
    fun hasHardware(ctx: Context): Boolean {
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

    /**
     * 是否现在就能认证（硬件 + 已录入）。
     * API 29+ 用平台 BiometricManager.canAuthenticate(BIOMETRIC_WEAK)；
     * API 28 及以下用 FingerprintManager 的 hardware/enrolled 判断。
     */
    fun canAuthenticate(ctx: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // API 29+ 用平台 BiometricManager；无参 canAuthenticate() 在 29~35 均可用
                // （带 authenticator 参数的重载是 API 30 才有，且常量在 Authenticators 内部类里，
                //  之前误用 BIOMETRIC_WEAK 会编译失败/在 Android 10 上 NoSuchMethodError → 锁屏只剩 PIN）
                @Suppress("DEPRECATION")
                val bm = ctx.getSystemService(android.hardware.biometrics.BiometricManager::class.java)
                @Suppress("DEPRECATION")
                bm != null && bm.canAuthenticate() == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                @Suppress("DEPRECATION")
                val fm = ctx.getSystemService(Context.FINGERPRINT_SERVICE) as? FingerprintManager
                if (fm == null || !fm.isHardwareDetected) false else fm.hasEnrolledFingerprints()
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    /** 兼容旧调用：有硬件即视为可用（是否录入由 canAuthenticate 单独判断） */
    fun isAvailable(ctx: Context): Boolean = hasHardware(ctx)

    /** 当前进行中的认证信号（用于页面离开/重试时取消，避免弹窗叠加） */
    @Volatile
    private var activeSignal: CancellationSignal? = null

    fun cancelActive() {
        runCatching { activeSignal?.cancel() }
        activeSignal = null
    }

    /** 发起系统认证。onSuccess/onError 均回调在主线程；任何异常都转成 onError，绝不静默。 */
    fun authenticate(activity: Activity, onSuccess: () -> Unit, onError: (String) -> Unit) {
        cancelActive()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val executor = ContextCompat.getMainExecutor(activity)
                val prompt = android.hardware.biometrics.BiometricPrompt.Builder(activity)
                    .setTitle("解锁知识库")
                    .setSubtitle("请使用指纹或面容")
                    .setNegativeButton("使用 PIN 码", executor) { _, _ -> onError("") }
                    .build()
                val signal = CancellationSignal()
                activeSignal = signal
                prompt.authenticate(
                    signal,
                    executor,
                    object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(
                            result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?
                        ) {
                            activeSignal = null
                            onSuccess()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            activeSignal = null
                            onError(errText(errorCode, errString))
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
                val signal = CancellationSignal()
                activeSignal = signal
                @Suppress("DEPRECATION")
                fm.authenticate(
                    null,
                    signal,
                    0,
                    object : FingerprintManager.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult?) {
                            activeSignal = null
                            onSuccess()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            activeSignal = null
                            onError(errText(errorCode, errString))
                        }
                    },
                    Handler(Looper.getMainLooper())
                )
            }
            // minSdk 24：不存在更低版本，故这里没有 else 兜底分支（原 else 是死代码）
        } catch (e: Exception) {
            android.util.Log.e("KbBiometric", "启动生物识别失败: ${e.javaClass.simpleName}: ${e.message}", e)
            onError("无法启动生物识别：" + (e.message ?: "请改用 PIN 解锁"))
        }
    }

    /** 错误码 → 用户能看懂的中文（用户主动取消/点 PIN 不提示） */
    private fun errText(code: Int, s: CharSequence?): String = when (code) {
        1 -> "生物识别暂时不可用，请稍后或用 PIN"
        3 -> "认证超时，请重试或用 PIN"
        5, 10, 13 -> ""                       // 系统取消 / 用户取消 / 点「使用 PIN」
        7 -> "尝试次数过多，请稍后再试或用 PIN"
        9 -> "生物识别已锁定，请用 PIN 解锁"
        11 -> "尚未录入指纹/面容，请先在系统设置中添加"
        12 -> "设备不支持生物识别"
        else -> s?.toString() ?: "认证失败"
    }
}
