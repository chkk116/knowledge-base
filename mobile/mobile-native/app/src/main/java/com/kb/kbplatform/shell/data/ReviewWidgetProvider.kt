/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.MainActivity
import com.kb.kbplatform.shell.R
import com.kb.kbplatform.shell.TokenStore

/**
 * 桌面小组件：今日待复习卡片数 + 一键「速记 / 搜索」。
 *
 * 数据源 `GET /flashcards/due`（返回到期卡片数组，取 length）；点击整块进学习卡片页。
 * 按钮走 MainActivity 的 `kb_route` extra（复用 ShortcutNav → AppRoot 导航）。
 *
 * 注意：Provider 运行在应用进程，需先 AppConfig/TokenStore.init 才能带令牌请求；
 * 未登录或网络失败显示「—」，不报错。updatePeriodMillis 最小 30 分钟。
 */
class ReviewWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        appWidgetIds.forEach { update(context, appWidgetManager, it) }
    }

    private fun update(ctx: Context, mgr: AppWidgetManager, id: Int) {
        AppConfig.init(ctx)
        TokenStore.init(ctx)
        // 先渲染骨架，再异步取数（避免 ANR）
        mgr.updateAppWidget(id, buildViews(ctx, ctx.getString(R.string.widget_loading)))
        Thread {
            val count = runCatching {
                kotlinx.coroutines.runBlocking { KbApi.dueCards().length() }
            }.getOrNull()
            val text = when {
                count == null -> ctx.getString(R.string.widget_offline)
                count == 0 -> ctx.getString(R.string.widget_empty)
                else -> ctx.getString(R.string.widget_count_fmt, count)
            }
            runCatching { mgr.updateAppWidget(id, buildViews(ctx, text)) }
        }.apply { isDaemon = true }.start()
    }

    private fun buildViews(ctx: Context, countText: String): RemoteViews {
        val views = RemoteViews(ctx.packageName, R.layout.widget_review)
        views.setTextViewText(R.id.widget_count, countText)
        views.setOnClickPendingIntent(R.id.widget_root, navIntent(ctx, "cards", 101))
        views.setOnClickPendingIntent(R.id.widget_quick, navIntent(ctx, "quick", 102))
        views.setOnClickPendingIntent(R.id.widget_search, navIntent(ctx, "search", 103))
        return views
    }

    private fun navIntent(ctx: Context, route: String, req: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ShortcutNav.EXTRA, route)
        }
        return PendingIntent.getActivity(
            ctx, req, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
