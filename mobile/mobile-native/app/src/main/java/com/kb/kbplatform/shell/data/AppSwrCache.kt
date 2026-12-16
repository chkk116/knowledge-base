/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.TokenStore
import java.util.concurrent.ConcurrentHashMap

/**
 * 底部 Tab 与高频二级页的 30 秒内存缓存（Stale-While-Revalidate）。
 *
 * 解决主框架切 Tab 或从详情页返回时「每次重新闪骨架屏 / 空白 150ms」的问题：
 * 1. 30 秒内切回直接用上次快照 0ms 渲染首帧，后台协程静默拉新数据覆盖；
 * 2. 缓存键严格拼入 `effectiveBaseUrl + token 指纹 + 槽位名`，切服或换号天然隔离不串数据；
 * 3. 容量上限 64 槽，超时或超量自动淘汰。
 */
object AppSwrCache {
    private const val DEFAULT_TTL_MS = 30_000L
    private const val MAX_ENTRIES = 64

    private data class Entry(val value: Any, val savedAt: Long)

    private val map = ConcurrentHashMap<String, Entry>()

    private fun fullKey(slot: String): String {
        val base = AppConfig.effectiveBaseUrl
        // 用完整 token 而不是 String.hashCode()：32 位哈希碰撞会让两个账号在 30 秒 TTL 内互相看到缓存页数据
        val token = TokenStore.token.value.orEmpty()
        return "$base|$token|$slot"
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> get(slot: String, ttlMs: Long = DEFAULT_TTL_MS): T? {
        val e = map[fullKey(slot)] ?: return null
        if (System.currentTimeMillis() - e.savedAt >= ttlMs) return null
        return e.value as? T
    }

    fun <T : Any> put(slot: String, value: T) {
        if (map.size >= MAX_ENTRIES) {
            val now = System.currentTimeMillis()
            map.entries.removeIf { now - it.value.savedAt >= DEFAULT_TTL_MS }
            if (map.size >= MAX_ENTRIES) {
                map.entries.minByOrNull { it.value.savedAt }?.key?.let { map.remove(it) }
            }
        }
        map[fullKey(slot)] = Entry(value, System.currentTimeMillis())
    }

    fun invalidate(slotPrefix: String) {
        // 带分隔符：invalidate("tab-docs-space") 不该顺手清掉 "tab-docs-spaces"
        val prefix = fullKey(slotPrefix) + "|"
        map.keys.removeIf { it.startsWith(prefix) }
    }
}
