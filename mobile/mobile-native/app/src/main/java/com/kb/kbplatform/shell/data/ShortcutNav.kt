/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 桌面长按图标快捷方式（App Shortcuts）的落地路由。
 *
 * `res/xml/shortcuts.xml` 里每个快捷方式用 intent extra `kb_route` 指定目标路由
 * （quick / ai / scan / asset-scan）；MainActivity 收到 intent 后塞进本对象，
 * AppRoot 在已登录时消费并导航一次。
 *
 * 为什么用单例而不是直接 startActivity 到某个页面：App 是单 Activity + Compose Navigation，
 * 所有页面都是 NavHost 里的 composable，只能在登录后由 NavController 跳。
 */
object ShortcutNav {
    const val EXTRA = "kb_route"

    private val _route = MutableStateFlow<String?>(null)
    val route: StateFlow<String?> = _route

    /** 从 intent 读取并暂存目标路由；无该 extra 时返回 false（不影响普通启动/分享） */
    fun accept(intent: Intent?): Boolean {
        val r = intent?.getStringExtra(EXTRA) ?: return false
        if (r.isBlank()) return false
        _route.value = r
        return true
    }

    fun clear() {
        _route.value = null
    }
}
