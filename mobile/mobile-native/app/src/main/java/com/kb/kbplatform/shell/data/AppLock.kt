/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest

/**
 * 应用锁（替代 Web 版 utils/appLock.js 的原生职责）：
 * PIN（4-6 位数字）+ 随机 salt + SHA-256 哈希落本地，与后端密码哈希同套路；
 * 冷启动必锁；退后台超过宽限期（60s，对齐 Web 版 timeout 默认值）回前台加锁。
 * 解锁只改内存态，重进后台仍会按规则重新上锁。
 */
object AppLock {
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SALT = "salt"
    private const val KEY_HASH = "hash"
    private const val KEY_BIOMETRIC = "biometric"
    private const val KEY_FAILS = "fails"
    private const val KEY_LOCK_UNTIL = "lock_until"
    private const val BACKGROUND_GRACE_MS = 60_000L

    /** 连续错误 5 次开始冷却；之后每多错一次翻倍，最长 5 分钟 */
    private const val MAX_ATTEMPTS = 5
    private const val BASE_COOLDOWN_MS = 30_000L
    private const val MAX_COOLDOWN_MS = 5 * 60_000L

    private lateinit var prefs: SharedPreferences

    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked

    private var backgroundedAt = 0L

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("kb_shell_lock", Context.MODE_PRIVATE)
        _locked.value = enabled()
    }

    fun enabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    /** 4-6 位数字 PIN 合法 */
    fun validPin(pin: String): Boolean = pin.length in 4..6 && pin.all { it.isDigit() }

    fun setup(pin: String) {
        // salt 用 SecureRandom：kotlin.random 是可预测的 PRNG，做盐没有意义
        val bytes = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val salt = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_SALT, salt)
            .putString(KEY_HASH, sha256(salt + pin))
            .putInt(KEY_FAILS, 0)
            .remove(KEY_LOCK_UNTIL)
            .apply()
    }

    fun disable(pin: String): Boolean {
        if (cooldownRemainingMs() > 0) return false
        if (!verify(pin)) {
            noteFailure()
            return false
        }
        // clear() 会连「是否允许指纹解锁」偏好一起抹掉，重新开启应用锁后又默认自动弹指纹 → 先把这项带出来
        val bio = biometricEnabled()
        prefs.edit().clear().putBoolean(KEY_BIOMETRIC, bio).apply()
        _locked.value = false
        return true
    }

    fun verify(pin: String): Boolean {
        val salt = prefs.getString(KEY_SALT, null) ?: return false
        val hash = prefs.getString(KEY_HASH, null) ?: return false
        return sha256(salt + pin) == hash
    }

    // ---------- 防暴力破解 ----------

    /** 当前连续错误次数（冷却结束后不清零，解锁成功才清零） */
    fun failures(): Int = prefs.getInt(KEY_FAILS, 0)

    /** 单调时钟：用 elapsedRealtime 而不是 wall clock，往回拨系统时间并不能解除冷却 */
    private fun monoNow(): Long = android.os.SystemClock.elapsedRealtime()

    /** 剩余冷却毫秒数，0 = 可尝试 */
    fun cooldownRemainingMs(): Long {
        val left = prefs.getLong(KEY_LOCK_UNTIL, 0L) - monoNow()
        // 设备重启后 elapsedRealtime 从 0 重新计，旧 deadline 会显得遥遥无期：最多按封顶时长算
        return left.coerceIn(0L, MAX_COOLDOWN_MS)
    }

    private fun noteFailure() {
        val n = failures() + 1
        val editor = prefs.edit().putInt(KEY_FAILS, n)
        if (n >= MAX_ATTEMPTS) {
            // 5 次 → 30s，6 次 → 60s，7 次 → 120s …… 封顶 5 分钟
            val shift = (n - MAX_ATTEMPTS).coerceIn(0, 4)
            val cd = (BASE_COOLDOWN_MS shl shift).coerceAtMost(MAX_COOLDOWN_MS)
            editor.putLong(KEY_LOCK_UNTIL, monoNow() + cd)
        }
        editor.apply()
    }

    private fun clearFailures() {
        if (failures() == 0 && prefs.getLong(KEY_LOCK_UNTIL, 0L) == 0L) return
        prefs.edit().putInt(KEY_FAILS, 0).remove(KEY_LOCK_UNTIL).apply()
    }

    fun unlock(pin: String): Boolean {
        if (cooldownRemainingMs() > 0) return false
        if (verify(pin)) {
            clearFailures()
            _locked.value = false
            return true
        }
        noteFailure()
        return false
    }

    /**
     * 生物识别成功后直接解除内存锁（不做 PIN 校验：身份已由系统 BiometricPrompt 认证）。
     * 仅在应用锁启用时生效，避免误把未启用状态改成已解锁。
     */
    fun unlockWithBiometric() {
        if (enabled()) {
            clearFailures()
            _locked.value = false
        }
    }

    /** 是否允许指纹/面容解锁（默认开启；仅影响锁屏是否自动弹认证，PIN 始终可用） */
    fun biometricEnabled(): Boolean = prefs.getBoolean(KEY_BIOMETRIC, true)

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC, enabled).apply()
    }

    // ---------- 生命周期钩子（MainActivity 调用） ----------

    fun onAppBackgrounded() {
        // 与冷却同用单调时钟：改系统时间（往回调）不能把「离开多久」变成负数来绕过宽限期
        backgroundedAt = monoNow()
    }

    fun onAppForegrounded() {
        if (!enabled()) return
        val away = monoNow() - backgroundedAt
        // elapsedRealtime 单调递增，away 不会为负；重启后是全新进程，backgroundedAt 会重新置位
        if (backgroundedAt == 0L || away > BACKGROUND_GRACE_MS) _locked.value = true
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
