/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.TokenStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 业务/HTTP 错误统一走这里；message 即可直接展示给用户（后端 error 字段已是中文） */
class ApiError(val httpCode: Int, message: String) : Exception(message)

/**
 * 轻量 REST 客户端：OkHttp + org.json，零序列化框架依赖。
 *
 * - 自动附带 Bearer 令牌；401 统一清令牌（全局退回登录页），与 Web 端 request.js 对齐
 * - UA 带 Mozilla：后端对管理员账号的非浏览器客户端登录有实时告警（AuthController
 *   判定 UA 不含 Mozilla 即 SECURITY_ALERT），原生 App 不应触发该告警
 * - 基址从 AppConfig 读取（用户改完设置立即生效），不缓存构造期快照
 */
object ApiClient {
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android) KbNativeShell/0.1"

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * AI 问答等长耗时请求专用：非流式完整回答（含 RAG 检索 + LLM 生成）经常远超 15s，
     * 复用默认 client 会在等待回答时被读超时打断（SocketTimeoutException）。
     * 读超时 180s 对齐后端 LLM 调用上限；连接超时沿用 10s（建连慢就该报错）。
     */
    val httpLong: OkHttpClient = http.newBuilder()
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private fun newBuilder(method: String, path: String, body: JSONObject?): Request.Builder {
        val url = AppConfig.effectiveBaseUrl + path
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        TokenStore.token.value?.let { b.header("Authorization", "Bearer $it") }
        when (method) {
            "GET" -> b.get()
            "POST" -> b.post((body?.toString() ?: "{}").toRequestBody(JSON_TYPE))
            else -> throw IllegalArgumentException("不支持的方法: $method")
        }
        return b
    }

    /** GET 并解析 JSON 对象响应 */
    fun get(path: String): JSONObject = call(newBuilder("GET", path, null))

    /** GET JSON 数组响应 */
    fun getArray(path: String): org.json.JSONArray {
        val req = newBuilder("GET", path, null).build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (r.code == 401) onUnauthorized(tokenOf(req))
            if (!r.isSuccessful) throw ApiError(r.code, parseError(text, r.code))
            return parseArray(text, r.code)
        }
    }

    /** POST 自定义请求体（如 JSON 数组），解析 JSON 数组响应（后端返回 List 的批量接口不能用 postBody） */
    fun postArray(path: String, body: okhttp3.RequestBody): org.json.JSONArray {
        val b = Request.Builder().url(AppConfig.effectiveBaseUrl + path).header("User-Agent", USER_AGENT)
        TokenStore.token.value?.let { b.header("Authorization", "Bearer $it") }
        b.post(body)
        val req = b.build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (r.code == 401) onUnauthorized(tokenOf(req))
            if (!r.isSuccessful) throw ApiError(r.code, parseError(text, r.code))
            return parseArray(text, r.code)
        }
    }

    /** GET 二进制响应（私信图片等需要登录鉴权的附件） */
    fun getBytes(path: String): ByteArray {
        val req = newBuilder("GET", path, null).build()
        http.newCall(req).execute().use { r ->
            if (r.code == 401) onUnauthorized(tokenOf(req))
            if (!r.isSuccessful) {
                val text = runCatching { r.body?.string() ?: "" }.getOrDefault("")
                throw ApiError(r.code, parseError(text, r.code))
            }
            val len = r.body?.contentLength() ?: -1L
            if (len > 20L * 1024 * 1024) throw ApiError(413, "响应过大（超过 20MB）")
            return r.body?.bytes() ?: ByteArray(0)
        }
    }

    /** POST JSON 对象体，解析 JSON 对象响应 */
    fun post(path: String, body: JSONObject = JSONObject()): JSONObject =
        call(newBuilder("POST", path, body))

    /** PUT JSON 对象体 */
    fun put(path: String, body: JSONObject): JSONObject {
        val url = AppConfig.effectiveBaseUrl + path
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        TokenStore.token.value?.let { b.header("Authorization", "Bearer $it") }
        b.put(body.toString().toRequestBody(JSON_TYPE))
        return call(b)
    }

    /** DELETE */
    fun delete(path: String): JSONObject {
        val url = AppConfig.effectiveBaseUrl + path
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        TokenStore.token.value?.let { b.header("Authorization", "Bearer $it") }
        b.delete()
        return call(b)
    }

    /** DELETE 带 JSON 请求体（注销账号 DELETE /api/auth/me 需提交密码确认） */
    fun delete(path: String, body: JSONObject): JSONObject {
        val url = AppConfig.effectiveBaseUrl + path
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        TokenStore.token.value?.let { b.header("Authorization", "Bearer $it") }
        b.delete(body.toString().toRequestBody(JSON_TYPE))
        return call(b)
    }

    /** POST 自定义请求体（multipart 等），解析 JSON 对象响应 */
    fun postBody(path: String, body: okhttp3.RequestBody): JSONObject {
        val url = AppConfig.effectiveBaseUrl + path
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        TokenStore.token.value?.let { b.header("Authorization", "Bearer $it") }
        b.post(body)
        return call(b)
    }

    private fun call(req: Request.Builder): JSONObject = call(http, req)

    private fun call(client: OkHttpClient, req: Request.Builder): JSONObject {
        val request = req.build()
        client.newCall(request).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (r.code == 401) onUnauthorized(tokenOf(request))
            if (!r.isSuccessful) throw ApiError(r.code, parseError(text, r.code))
            // 2xx 也可能不是 JSON（网关错误页 / 204 空体）：JSONObject(text) 抛的是英文 JSONException
            return parseObject(text, r.code)
        }
    }

    /**
     * GET 并把响应体**流式**写进 [file]（导出 zip 这类二进制接口）。
     *
     * call/getArray 都会 `body.string()` 把内容读进内存再按 JSON 解析，对 zip 是错的（还会撑爆内存）。
     * 出错时后端返回的仍是 JSON `{error}`，照样解析成中文，否则用户只看到「请求失败(403)」。
     * 默认用 [httpLong]：导出可能是几十 MB，15s 读超时不够。
     *
     * 先写 `文件名.part` 再改名：直接写目标文件时中途失败会留下一个「存在但残缺」的 zip，
     * 而调用方只看 `file.exists()` 就会当成导出成功。
     */
    fun download(path: String, file: java.io.File, client: OkHttpClient = httpLong): java.io.File {
        val req = newBuilder("GET", path, null).build()
        client.newCall(req).execute().use { r ->
            if (r.code == 401) onUnauthorized(tokenOf(req))
            if (!r.isSuccessful) {
                val text = r.body?.string() ?: ""
                throw ApiError(r.code, parseError(text, r.code))
            }
            file.parentFile?.mkdirs()
            val tmp = java.io.File(file.parentFile, file.name + ".part")
            // 上次残留的临时文件先删：否则流写不进去或追加到半截内容后面
            if (tmp.exists() && !tmp.delete()) throw ApiError(0, "无法清理临时文件，请检查存储空间")
            try {
                r.body?.byteStream()?.use { input -> tmp.outputStream().use { out -> input.copyTo(out, 1 shl 16) } }
                    ?: throw ApiError(r.code, "服务器没有返回内容")
                // 内容已在 tmp 里落全，此刻才动目标文件；删除失败就直接报错，别让 rename 落到旧文件上
                if (file.exists() && !file.delete()) throw ApiError(0, "无法覆盖已存在的文件")
                if (!tmp.renameTo(file)) throw ApiError(0, "文件保存失败")
            } catch (e: Exception) {
                tmp.delete()   // 失败就清掉半截临时文件，别留在目录里占空间
                throw e
            }
            return file
        }
    }

    /** POST JSON 对象体（长读超时版，AI 问答用） */
    fun postLong(path: String, body: JSONObject): JSONObject =
        call(httpLong, newBuilder("POST", path, body))

    /** 后端统一错误体 { error: "中文提示" }（GlobalExceptionHandler）；KbApi 的 SSE 路径也复用 */
    internal fun parseError(text: String, code: Int): String =
        try { JSONObject(text).optString("error", "请求失败($code)") } catch (e: Exception) { "请求失败($code)" }

    /** 2xx 但响应体不是 JSON（网关 HTML 错误页 / 204 空体）：转成中文 ApiError，别把 JSONException 的英文抛到界面 */
    private fun parseObject(text: String, code: Int): JSONObject =
        try {
            JSONObject(text)
        } catch (e: Exception) {
            throw ApiError(code, "服务器返回的不是有效数据（HTTP $code），请稍后重试")
        }

    private fun parseArray(text: String, code: Int): org.json.JSONArray =
        try {
            org.json.JSONArray(text)
        } catch (e: Exception) {
            throw ApiError(code, "服务器返回的不是有效数据（HTTP $code），请稍后重试")
        }

    /** 发起请求时实际带上的令牌（没带就是 null），401 清令牌时拿它比对 */
    private fun tokenOf(req: Request): String? =
        req.header("Authorization")?.removePrefix("Bearer ")

    /**
     * 401 统一清令牌（全局退回登录页），但只清**发起这次请求时用的那个**：
     * 旧请求迟到的 401 不能把用户刚登录拿到的新令牌清掉。
     */
    private fun onUnauthorized(issuedToken: String?) {
        if (issuedToken != null && issuedToken == TokenStore.token.value) TokenStore.set(null)
    }
}
