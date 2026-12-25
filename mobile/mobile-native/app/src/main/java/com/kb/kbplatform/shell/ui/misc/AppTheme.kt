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
    private const val KEY_THEME_MODE = "kb_theme_mode"
    private const val KEY_SHOW_COVERS = "kb_show_covers"
    private val VALID_MODES = setOf("system", "light", "dark")

    private val _mode = MutableStateFlow("system")   // system | light | dark
    val mode: StateFlow<String> = _mode

    private val _showCovers = MutableStateFlow(true)
    val showCovers: StateFlow<Boolean> = _showCovers

    fun init(ctx: Context) {
        try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val savedMode = sp.getString(KEY_THEME_MODE, "system")
            if (savedMode in VALID_MODES) _mode.value = savedMode!!
            _showCovers.value = sp.getBoolean(KEY_SHOW_COVERS, true)
        } catch (_: Exception) {
            /* 读取失败保持默认设置 */
        }
    }

    fun set(m: String, ctx: Context? = null) {
        val next = if (m in VALID_MODES) m else "system"
        _mode.value = next
        if (ctx != null) {
            try {
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_THEME_MODE, next).apply()
            } catch (_: Exception) {
                /* 写入失败不影响当前内存态 */
            }
        }
    }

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

private val ARTICLE_IMG_TAG_RE = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
private val ARTICLE_FIRST_IMG_RE = Regex(
    """<img\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
    RegexOption.IGNORE_CASE,
)
private val UNKNOWN_SCHEME_RE = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*:""")

/**
 * 解析文章图片原图绝对地址（全屏灯箱看大图用：站内 /uploads/ 直接走原图，不经过缩略图裁剪）。
 * 仅放行 http(s)、data:image/ 与站内相对路径，过滤 protocol-relative 及不安全协议。
 */
fun resolveArticleFullImgUrl(src: String?): String? {
    val raw = src?.trim()?.replace("&amp;", "&").orEmpty()
    if (raw.isEmpty()) return null
    val base = AppConfig.effectiveBaseUrl
    if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
        return raw
    }
    if (raw.startsWith("data:image/", ignoreCase = true)) return raw
    if (raw.startsWith("//")) return null
    if (!raw.startsWith('/') && UNKNOWN_SCHEME_RE.containsMatchIn(raw)) return null
    return "$base/${raw.trimStart('/')}"
}

/**
 * 解析文章图片绝对地址（列表封面传 480，正文阅读传 800，均对齐后端 W_LADDER）。
 * - /uploads/ 路径自动走服务端 /api/thumb 缩略图接口，省流量加载快；
 * - 仅放行 http(s)、data:image/ 与站内相对路径，过滤 protocol-relative 及不安全协议。
 */
fun resolveArticleImgUrl(src: String?, width: Int = 480): String? {
    val raw = src?.trim()?.replace("&amp;", "&").orEmpty()
    if (raw.isEmpty()) return null
    val base = AppConfig.effectiveBaseUrl
    if (raw.startsWith("/uploads/")) {
        val rel = raw.removePrefix("/uploads/")
        return "$base/api/thumb?src=${Uri.encode(rel)}&w=$width"
    }
    if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
        return raw
    }
    if (raw.startsWith("data:image/", ignoreCase = true)) return raw
    if (raw.startsWith("//")) return null
    if (!raw.startsWith('/') && UNKNOWN_SCHEME_RE.containsMatchIn(raw)) return null
    // 没有前导斜杠的相对路径（foo.jpg / images/a.png）按站点根路径拼接，别直接丢弃
    return "$base/${raw.trimStart('/')}"
}

/** 提取文章 HTML 的首张可用封面图绝对地址（列表卡片缩略图用） */
fun extractArticleCoverUrl(html: String?, width: Int = 480): String? {
    if (html.isNullOrBlank()) return null
    // 跳过表情 <img class="kb-emoji" src="/emojis/...">，别把表情当文章封面
    val tags = ARTICLE_IMG_TAG_RE.findAll(html)
    for (tag in tags) {
        if (tag.value.contains("kb-emoji", ignoreCase = true)) continue
        val raw = ARTICLE_FIRST_IMG_RE.find(tag.value)?.groupValues?.getOrNull(1) ?: continue
        if (raw.startsWith("/emojis/", ignoreCase = true)) continue
        resolveArticleImgUrl(raw, width)?.let { return it }
    }
    return null
}
