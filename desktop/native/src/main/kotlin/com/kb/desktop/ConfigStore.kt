package com.kb.desktop

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 本机配置：存服务器地址与上次用户名。仅存非敏感信息，token 不落盘。 */
object ConfigStore {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 出厂默认服务器：环境变量 KB_DESKTOP_SERVER → 发版时用 -PKB_DESKTOP_SERVER 注入的内置资源
     * → 示例占位地址。仓库不存任何真实公网地址；正式发版必须注入，否则客户端会连到示例占位。
     */
    val defaultServer: String =
        System.getenv("KB_DESKTOP_SERVER")?.takeIf { it.isNotBlank() }
            ?: ConfigStore::class.java.getResourceAsStream("/kb-default-server.txt")
                ?.bufferedReader()?.use { it.readText() }?.trim()?.takeIf { it.isNotBlank() }
            ?: "https://kb.example.com"

    private val file: Path by lazy {
        val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("user.home")
        Paths.get(appData, "kb-desktop", "config.json")
    }

    fun read(): Map<String, String> = try {
        val m = json.decodeFromString<Map<String, String>>(Files.readString(file))
        // 落盘的用户名也过一遍净化：被污染的值不能一直回填到登录框。
        // 净化后为空就把这个 key 摘掉，别给调用方塞一个看不出差别的空串
        if (!m.containsKey("username")) m else {
            val clean = sanitizeUsername(m["username"])
            if (clean.isEmpty()) m - "username" else m + ("username" to clean)
        }
    } catch (e: Exception) {
        emptyMap()
    }

    /** 盘符前缀（`C:\…` / `D:/…`），用于识别被拖进输入框的文件路径 */
    private val DRIVE_PREFIX = Regex("^[A-Za-z]:.*")

    /**
     * 用户名净化（N118）：登录框曾被文件选择器键入的路径污染，还写进了本地配置，
     * 下次进登录页照样带出来。这里拒绝「像路径」的值：反斜杠、正斜杠、盘符前缀，
     * 外加与后端 UsernamePolicy 一致的长度/竖线/控制字符限制。
     * 其余字符（如 `* ? " < >`）后端是允许的，这里不能拦，否则该账号在桌面端根本敲不进去。
     */
    fun sanitizeUsername(raw: String?): String {
        val t = (raw ?: "").trim()
        if (t.isEmpty() || t.length > 64) return ""
        if (t.contains('|') || t.any { it.isISOControl() }) return ""
        if (t.contains('\\') || t.contains('/')) return ""
        if (DRIVE_PREFIX.matches(t)) return ""
        return t
    }

    fun write(server: String, username: String) {
        try {
            val cur = read().toMutableMap()
            cur["server"] = server
            cur["username"] = sanitizeUsername(username)
            Files.createDirectories(file.parent)
            Files.writeString(file, json.encodeToString(cur))
        } catch (e: Exception) {
            // 配置写失败不阻塞使用
        }
    }

    fun readBool(key: String, default: Boolean): Boolean =
        when (read()[key]?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> default
        }

    fun writeBool(key: String, value: Boolean) {
        writeString(key, value.toString())
    }

    fun readString(key: String, default: String = ""): String =
        read()[key] ?: default

    fun writeString(key: String, value: String) {
        try {
            val cur = read().toMutableMap()
            if (value.isEmpty()) cur.remove(key) else cur[key] = value
            Files.createDirectories(file.parent)
            Files.writeString(file, json.encodeToString(cur))
        } catch (e: Exception) {
            // 配置写失败不阻塞使用
        }
    }

    /** 所在目录（设置页「打开目录」用） */
    fun dirPath(): String = file.parent?.toString().orEmpty()

    /** 删除本地配置（设置页「清除本地配置」，配合退出登录用） */
    fun clear(): Boolean = try {
        Files.deleteIfExists(file)
        true
    } catch (e: Exception) {
        false
    }
}
