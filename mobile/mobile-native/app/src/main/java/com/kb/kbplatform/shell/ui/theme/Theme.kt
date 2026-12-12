/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 设计令牌与 Web 套壳 mobile.css 的 --m-* 家族逐一对齐（2026-10-25 UI 对标）：
 * 浅色 --m-primary #1677FF / --m-bg #F5F6F7 / --m-card #FFFFFF / --m-card-2 #F7F8FA
 *      --m-border #E5E6EB / --m-text #1D2129 / --m-text-sub #4E5969 / --m-text-dim #86909C
 * 深色 --m-primary #4C8DFF / --m-bg #17181C / --m-card #1F2024 / --m-card-2 #26272C
 */
val KbBlue = Color(0xFF1677FF)
val KbBlueSoft = Color(0xFFE8F3FF)
val KbBlueDeep = Color(0xFF0958D9)
val KbGreen = Color(0xFF00B42A)
val KbRed = Color(0xFFF53F3F)
val KbWarn = Color(0xFFFF7D00)
val KbTextDim = Color(0xFF86909C)

private val LightColors = lightColorScheme(
    primary = KbBlue,
    onPrimary = Color.White,
    secondary = KbBlueDeep,
    background = Color(0xFFF5F6F7),
    onBackground = Color(0xFF1D2129),
    surface = Color.White,
    onSurface = Color(0xFF1D2129),
    surfaceVariant = Color(0xFFF7F8FA),
    onSurfaceVariant = Color(0xFF4E5969),
    outline = Color(0xFFE5E6EB),
    outlineVariant = Color(0xFFE5E6EB),
    error = KbRed
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4C8DFF),
    onPrimary = Color.White,
    secondary = Color(0xFF2B5AA8),
    background = Color(0xFF17181C),
    onBackground = Color(0xFFE5E6EB),
    surface = Color(0xFF1F2024),
    onSurface = Color(0xFFE5E6EB),
    surfaceVariant = Color(0xFF26272C),
    onSurfaceVariant = Color(0xFFA9AEB8),
    outline = Color(0xFF2A2C33),
    outlineVariant = Color(0xFF2A2C33),
    error = Color(0xFFF76964)
)

/**
 * 形状令牌：与 mobile.css 的圆角体系对齐（chip 7 / 卡片 14 / 大容器 20）。
 * 之前各页面自己写 `RoundedCornerShape(14.dp)`，值散落各处；
 * 现在 Material 组件（Card/Dialog/BottomSheet）默认取这里的值。
 */
private val KbShapes = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(7.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
)

@Composable
fun KbTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // 外观设置（我的 → 外观）：跟随系统 / 浅色 / 深色（AppThemeState）
    val mode = com.kb.kbplatform.shell.ui.misc.AppThemeState.mode.collectAsState().value
    val effectiveDark = when (mode) {
        "light" -> false
        "dark" -> true
        else -> darkTheme
    }
    // 状态栏 / 导航栏图标颜色跟随实际生效的主题（N95）：
    // 之前完全交给 MainActivity 的 enableEdgeToEdge()，它只看**系统**深浅，
    // 用户在「外观」里手动选浅色、而系统是深色时，状态栏仍是白色图标压在浅色底上，
    // 时间/电量几乎看不见。这里按 effectiveDark 覆盖一次，图标与背景永远同侧。
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !effectiveDark
            controller.isAppearanceLightNavigationBars = !effectiveDark
        }
    }
    MaterialTheme(
        colorScheme = if (effectiveDark) DarkColors else LightColors,
        shapes = KbShapes,
    ) {
        // 必须包一层 Surface：Compose 的 LocalContentColor 默认是 Color.Black，
        // 深色主题下顶栏标题/正文会变成「黑字压深底」（实测对比度 1.29:1 / 1.05:1，N132）。
        // 包了之后 onBackground 会自动下发到所有没显式指定颜色的 Text。
        androidx.compose.material3.Surface(
            color = MaterialTheme.colorScheme.background,
            content = content
        )
    }
}
