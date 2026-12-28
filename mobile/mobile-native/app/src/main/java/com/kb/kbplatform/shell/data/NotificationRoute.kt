/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import com.kb.kbplatform.shell.str
import org.json.JSONObject

/**
 * 站内通知（SSE payload）→ App 内路由。点击系统通知时带 `kb_route`，由 AppRoot 消费。
 *
 * 字段来自后端 Notification：type / docId / shareId / summary / actor。
 * 映射规则对齐 Web `Notifications.vue#open()` 的跳转逻辑，但只挑 App 已有的原生页：
 * - DOC_MENTION 且带空间+文档 → 共享文档阅读页
 * - 头像审核 / 安全提醒 → 管理端对应页
 * - 其余带 docId 的（评论/点赞/@/审核结果等）→ 文章详情
 * - 证书 → 徽章页；私信 → 会话列表
 * 映射不到就返回 null（点通知只回到 App，不跳错页）。
 */
object NotificationRoute {
    fun of(n: JSONObject): String? {
        val type = n.str("type").uppercase()
        val docId = n.optLong("docId", 0L)
        val shareId = n.optLong("shareId", 0L)
        return when {
            type == "DOC_MENTION" && shareId > 0 && docId > 0 -> "reader/$shareId/$docId"
            type == "AVATAR_REVIEW_SUBMIT" -> "admin-avatars"
            type == "SECURITY_ALERT" -> "admin-insight"
            type == "CERTIFICATE" -> "certificates"
            type == "DM" || type == "DIRECT_MESSAGE" -> "dm"
            docId > 0 -> "post/$docId"
            else -> null
        }
    }
}
