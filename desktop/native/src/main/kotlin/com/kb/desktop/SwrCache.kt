package com.kb.desktop

import java.util.concurrent.ConcurrentHashMap

/**
 * 面板级短时内存缓存（30 秒 SWR：Stale-While-Revalidate）。
 *
 * 解决侧栏/子页签高频来回切换时的两类卡顿感：
 * 1. 页面离开组合树即销毁本地 state，30s 内切回时先拿上次数据 0ms 直出画面，后台静默刷新；
 * 2. 键严格绑定 `server + token 指纹 + 槽位名`，切账号或切服务器天然隔离、绝不串号；
 * 3. 容量上限 96 槽，超出时淘汰最旧项，不驻留大对象（如正文图片有独立的 LRU 缓存）。
 */
internal object SwrCache {
    private const val DEFAULT_TTL_MS = 30_000L
    private const val MAX_ENTRIES = 96

    private data class Entry(val value: Any, val savedAt: Long)

    private val map = ConcurrentHashMap<String, Entry>()

    private fun fullKey(session: Session, slot: String): String =
        // 用完整 token 而不是 hashCode()：32 位碰撞会让两个账号在 30 秒 TTL 内看到彼此的面板数据
        "${session.server}|${session.token}|$slot"

    @Suppress("UNCHECKED_CAST")
    fun <T> get(session: Session, slot: String, ttlMs: Long = DEFAULT_TTL_MS): T? {
        val e = map[fullKey(session, slot)] ?: return null
        if (System.currentTimeMillis() - e.savedAt >= ttlMs) return null
        return e.value as? T
    }

    fun <T : Any> put(session: Session, slot: String, value: T) {
        if (map.size >= MAX_ENTRIES) {
            val now = System.currentTimeMillis()
            map.entries.removeIf { now - it.value.savedAt >= DEFAULT_TTL_MS }
            if (map.size >= MAX_ENTRIES) {
                map.entries.minByOrNull { it.value.savedAt }?.key?.let { map.remove(it) }
            }
        }
        map[fullKey(session, slot)] = Entry(value, System.currentTimeMillis())
    }

    fun invalidate(session: Session, slotPrefix: String) {
        // 带尾部分隔符：invalidate("cards") 不该顺手清掉 "cardsDetail"
        val prefix = fullKey(session, slotPrefix) + "|"
        map.keys.removeIf { it.startsWith(prefix) }
    }
}
