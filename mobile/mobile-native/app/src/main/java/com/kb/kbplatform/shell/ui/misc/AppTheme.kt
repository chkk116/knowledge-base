/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.misc

import android.content.Context
import android.net.Uri
import com.kb.kbplatform.shell.AppConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 外观设置（对标 MobileAppearance）：跟随系统 / 浅色 / 深色 + 文章列表封面图开关 */
object AppThemeState {
    private const val PREFS = "kb_shell_config"
    private const val KEY_SHOW_COVERS = "kb_show_covers"

    private val _mode = MutableStateFlow("system")   // system | light | dark
    val mode: StateFlow<String> = _mode

    private val _showCovers = MutableStateFlow(true)
    val showCovers: StateFlow<Boolean> = _showCovers

    fun init(ctx: Context) {
        try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _showCovers.value = sp.getBoolean(KEY_SHOW_COVERS, true)
        } catch (_: Exception) {
            /* 读取失败保持默认开启 */
        }
    }

    fun set(m: String) { _mode.value = m }

    fun setShowCovers(ctx: Context, show: Boolean) {
        _showCovers.value = show
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_SHOW_COVERS, show).apply()
        } catch (_: Exception) {
            /* 写入失败不影响当前内存态 */
        }
    }

    fun isDark(systemDark: Boolean): Boolean = when (_mode.value) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
}

private val ARTICLE_FIRST_IMG_RE = Regex(
    """<img\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
    RegexOption.IGNORE_CASE,
)

/**
 * 提取文章 HTML 的首张可用封面图绝对地址（列表卡片缩略图用）。
 * - /uploads/ 路径走服务端 /api/thumb 缩略图接口（默认 480 宽，对齐 W_LADDER 档位）；
 * - 仅放行 http(s) 与站内相对路径，过滤 protocol-relative 及不安全协议。
 */
fun extractArticleCoverUrl(html: String?, width: Int = 480): String? {
    if (html.isNullOrBlank()) return null
    val raw = ARTICLE_FIRST_IMG_RE.find(html)?.groupValues?.getOrNull(1)
        ?.trim()?.replace("&amp;", "&").orEmpty()
    if (raw.isEmpty()) return null
    val base = AppConfig.effectiveBaseUrl
    if (raw.startsWith("/uploads/")) {
        val rel = raw.removePrefix("/uploads/")
        return "$base/api/thumb?src=${Uri.encode(rel)}&w=$width"
    }
    if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
        return raw
    }
    if (raw.startsWith("/") && !raw.startsWith("//")) {
        return "$base$raw"
    }
    return null
}
