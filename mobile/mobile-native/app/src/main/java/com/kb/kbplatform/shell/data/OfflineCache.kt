/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.content.Context
import android.util.Log
import com.kb.kbplatform.shell.TokenStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 离线缓存（列表级）：文档库的空间列表 + 各空间文档列表，按账号隔离落 JSON 文件。
 * 断网时 DocsScreen 用它兜底展示（标题/时间可看，点开走 WebView 报错）。
 * 与 Capacitor 版 IndexedDB 缓存同级能力的第一步，正文级缓存（Room）留给后续。
 */
object OfflineCache {

    private const val TAG = "KbOfflineCache"

    data class Snapshot(
        val savedAt: Long,
        val spaces: List<JSONObject>,
        val docsByShare: Map<Long, List<JSONObject>>
    )

    fun file(ctx: Context): File {
        val user = TokenStore.username.value.ifBlank { "default" }
        return File(ctx.filesDir, "offline_docs_$user.json")
    }

    fun save(ctx: Context, spaces: List<JSONObject>, docsByShare: Map<Long, List<JSONObject>>) {
        try {
            val m = JSONObject()
                .put("savedAt", System.currentTimeMillis())
                .put("spaces", JSONArray().apply { spaces.forEach { put(it) } })
                .put("docs", JSONObject().apply {
                    docsByShare.forEach { (sid, list) ->
                        put(sid.toString(), JSONArray().apply { list.forEach { put(it) } })
                    }
                })
            file(ctx).writeText(m.toString())
        } catch (e: Exception) {
            // 缓存失败不影响在线功能，但不能完全静默：留日志便于排查磁盘/权限问题
            Log.w(TAG, "保存离线列表失败", e)
        }
    }

    fun load(ctx: Context): Snapshot? {
        return try {
            val f = file(ctx)
            if (!f.exists()) return null
            val m = JSONObject(f.readText())
            val spaces = m.optJSONArray("spaces")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            } ?: emptyList()
            val docs = m.optJSONObject("docs") ?: JSONObject()
            val byShare = mutableMapOf<Long, List<JSONObject>>()
            for (key in docs.keys()) {
                val arr = docs.optJSONArray(key) ?: continue
                byShare[key.toLong()] = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }
            Snapshot(m.optLong("savedAt", 0), spaces, byShare)
        } catch (e: Exception) {
            Log.w(TAG, "读取离线列表失败", e)
            null
        }
    }

    // ---------- 正文级缓存：打开过的文档整页离线可读 ----------

    private fun contentFile(ctx: Context): File {
        val user = TokenStore.username.value.ifBlank { "default" }
        return File(ctx.filesDir, "offline_content_$user.json")
    }

    private const val MAX_SINGLE_DOC_CHARS = 260_000
    private const val MAX_CACHE_FILE_BYTES = 6L * 1024L * 1024L
    private const val MAX_CACHE_DOCS = 80
    private val LARGE_DATA_URI_RE = Regex("data:image/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=]{16000,}", RegexOption.IGNORE_CASE)

    /** 剥离超大内联 base64 图片（常见于 Word/WPS 导入），防止单篇缓存撑爆 JSON 文件引发 OOM 闪退 */
    private fun compactForCache(content: String): String {
        val stripped = if (content.contains("data:image/", ignoreCase = true)) {
            content.replace(LARGE_DATA_URI_RE, "")
        } else content
        return if (stripped.length > MAX_SINGLE_DOC_CHARS) stripped.substring(0, MAX_SINGLE_DOC_CHARS) else stripped
    }

    /** 读取正文缓存根对象；若历史文件因 base64 膨胀超过安全上限则自动重建，防止打开任意文档触发 OOM 闪退 */
    private fun readContentRootSafe(f: File): JSONObject {
        if (!f.exists()) return JSONObject()
        if (f.length() > MAX_CACHE_FILE_BYTES) {
            Log.w(TAG, "离线正文缓存体积过大 (${f.length()} B)，已自动重置避免内存溢出")
            runCatching { f.delete() }
            return JSONObject()
        }
        return JSONObject(f.readText())
    }

    /** 缓存一篇文档正文（title + content HTML）；同 id 覆盖，容量上限 80 篇且限体积（超出丢最旧） */
    fun saveDocContent(ctx: Context, shareId: Long, docId: Long, title: String, content: String) {
        try {
            val compact = compactForCache(content)
            val f = contentFile(ctx)
            val root = readContentRootSafe(f)
            root.put("$shareId:$docId", JSONObject()
                .put("title", title)
                .put("content", compact)
                .put("savedAt", System.currentTimeMillis()))
            // 容量控制：超过上限按保存时间丢最旧
            val keys = mutableListOf<String>()
            val kit = root.keys()
            while (kit.hasNext()) keys.add(kit.next())
            if (keys.size > MAX_CACHE_DOCS) {
                keys.sortBy { root.optJSONObject(it)?.optLong("savedAt", 0) ?: 0 }
                repeat(keys.size - MAX_CACHE_DOCS) { root.remove(keys[it]) }
            }
            var serialized = root.toString()
            // 总字符数仍过大时继续淘汰最旧文档，保证单文件可控
            while (serialized.length > 3_500_000 && root.length() > 1) {
                val remKeys = mutableListOf<String>()
                val it2 = root.keys()
                while (it2.hasNext()) remKeys.add(it2.next())
                remKeys.sortBy { root.optJSONObject(it)?.optLong("savedAt", 0) ?: 0 }
                val victim = remKeys.firstOrNull { it != "$shareId:$docId" } ?: break
                root.remove(victim)
                serialized = root.toString()
            }
            f.writeText(serialized)
        } catch (e: Throwable) {
            Log.w(TAG, "写入正文缓存失败", e)
        }
    }

    data class DocContent(val title: String, val content: String, val savedAt: Long)

    fun loadDocContent(ctx: Context, shareId: Long, docId: Long): DocContent? {
        return try {
            val f = contentFile(ctx)
            if (!f.exists()) return null
            val m = readContentRootSafe(f).optJSONObject("$shareId:$docId") ?: return null
            DocContent(m.optString("title"), m.optString("content"), m.optLong("savedAt", 0))
        } catch (e: Throwable) {
            Log.w(TAG, "读取离线正文失败", e)
            null
        }
    }

    // ---------- 正文缓存的「离线文档」管理（列表 / 删除 / 清空 / 占用） ----------

    data class CachedDoc(val shareId: Long, val docId: Long, val title: String, val savedAt: Long, val chars: Int)

    /** 全量已缓存文档，按最近保存时间倒序 */
    fun listDocContents(ctx: Context): List<CachedDoc> = try {
        val f = contentFile(ctx)
        if (!f.exists()) emptyList() else {
            val root = readContentRootSafe(f)
            val out = ArrayList<CachedDoc>()
            val kit = root.keys()
            while (kit.hasNext()) {
                val key = kit.next()
                val parts = key.split(':')
                if (parts.size != 2) continue
                val sid = parts[0].toLongOrNull() ?: continue
                val did = parts[1].toLongOrNull() ?: continue
                val o = root.optJSONObject(key) ?: continue
                out.add(
                    CachedDoc(
                        shareId = sid,
                        docId = did,
                        title = o.optString("title").ifBlank { "未命名文档" },
                        savedAt = o.optLong("savedAt", 0),
                        chars = o.optString("content").length,
                    )
                )
            }
            out.sortedByDescending { it.savedAt }
        }
    } catch (e: Throwable) {
        Log.w(TAG, "枚举离线文档失败", e)
        emptyList()
    }

    fun isDocCached(ctx: Context, shareId: Long, docId: Long): Boolean = try {
        val f = contentFile(ctx)
        f.exists() && readContentRootSafe(f).has("$shareId:$docId")
    } catch (e: Throwable) {
        Log.w(TAG, "检查离线文档失败", e)
        false
    }

    fun deleteDocContent(ctx: Context, shareId: Long, docId: Long) {
        try {
            val f = contentFile(ctx)
            if (!f.exists()) return
            val root = readContentRootSafe(f)
            root.remove("$shareId:$docId")
            f.writeText(root.toString())
        } catch (e: Throwable) {
            Log.w(TAG, "删除离线文档失败", e)
        }
    }

    /** 清空全部离线文档：正文缓存与列表快照一起删，界面「占用」统计的口径才是真的清干净了 */
    fun clearDocContents(ctx: Context) {
        try {
            contentFile(ctx).delete()
        } catch (e: Exception) {
            Log.w(TAG, "清除正文缓存失败", e)
        }
        try {
            file(ctx).delete()
        } catch (e: Exception) {
            Log.w(TAG, "清除离线列表失败", e)
        }
    }

    /** 离线相关文件总占用（列表快照 + 正文缓存）；用于「我的 - 离线文档」显示空间 */
    fun totalBytes(ctx: Context): Long = try {
        file(ctx).length() + contentFile(ctx).length()
    } catch (e: Exception) {
        Log.w(TAG, "统计离线占用失败", e)
        0L
    }
}
