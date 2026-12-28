package com.kb.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.Duration
import java.util.UUID

/**
 * 共享文档/空间安全属性（与后端 4 个布尔列一一对应）。
 * - `noCopy/noCapture/watermark/noExport`：当前生效值（文档自身 || 所属空间）
 * - `docNo*`：单文档自身开关（单文档弹窗绑定，避免把空间继承项误固化到文档行）
 * - `spaceNo*`：所属空间继承开关（单文档弹窗展示「空间已启用」来源标识）
 */
data class DocSecurityAttrs(
    val noCopy: Boolean = false,
    val noCapture: Boolean = false,
    val watermark: Boolean = false,
    val noExport: Boolean = false,
    val docNoCopy: Boolean = noCopy,
    val docNoCapture: Boolean = noCapture,
    val docWatermark: Boolean = watermark,
    val docNoExport: Boolean = noExport,
    val spaceNoCopy: Boolean = false,
    val spaceNoCapture: Boolean = false,
    val spaceWatermark: Boolean = false,
    val spaceNoExport: Boolean = false,
) {
    val anyEnabled: Boolean get() = noCopy || noCapture || watermark || noExport
    val anyFromSpace: Boolean get() = spaceNoCopy || spaceNoCapture || spaceWatermark || spaceNoExport
}

/** 导入或覆盖同步后返回的文档定位结果。 */
data class OfficeImportResult(
    val docId: Long,
    val title: String,
    val shareId: Long,
)

/** 导出到本地文件的结果（文件路径 + 实际格式 docx/xlsx）。 */
data class OfficeExportResult(
    val file: File,
    val format: String,
)

/**
 * 共享文档安全属性与 Office / WPS 导入导出专用客户端。
 * 独立于 Api.kt 以便模块化维护；复用与主客户端一致的认证头与超时策略。
 */
class ShareOfficeClient(private val base: String) {

    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(12))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private fun uri(path: String): URI {
        val b = base.trimEnd('/')
        val p = if (path.startsWith("/")) path else "/$path"
        return URI.create(b + p)
    }

    private fun parseObj(body: String): JsonObject? =
        runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun extractError(body: String, status: Int): String {
        val obj = parseObj(body)
        val msg = (obj?.get("error") as? JsonPrimitive)?.contentOrNull
            ?: (obj?.get("message") as? JsonPrimitive)?.contentOrNull
        return msg?.takeIf { it.isNotBlank() } ?: "请求失败（HTTP $status）"
    }

    private fun parseSecurity(obj: JsonObject?): DocSecurityAttrs {
        if (obj == null) return DocSecurityAttrs()
        fun b(k: String): Boolean? = (obj[k] as? JsonPrimitive)?.booleanOrNull
        val effCopy = b("noCopy") ?: false
        val effCapture = b("noCapture") ?: false
        val effWatermark = b("watermark") ?: false
        val effExport = b("noExport") ?: false
        val spCopy = b("spaceNoCopy") ?: false
        val spCapture = b("spaceNoCapture") ?: false
        val spWatermark = b("spaceWatermark") ?: false
        val spExport = b("spaceNoExport") ?: false
        return DocSecurityAttrs(
            noCopy = effCopy,
            noCapture = effCapture,
            watermark = effWatermark,
            noExport = effExport,
            docNoCopy = b("docNoCopy") ?: (effCopy && !spCopy),
            docNoCapture = b("docNoCapture") ?: (effCapture && !spCapture),
            docWatermark = b("docWatermark") ?: (effWatermark && !spWatermark),
            docNoExport = b("docNoExport") ?: (effExport && !spExport),
            spaceNoCopy = spCopy,
            spaceNoCapture = spCapture,
            spaceWatermark = spWatermark,
            spaceNoExport = spExport,
        )
    }

    /** 读取单篇共享文档的 4 项安全属性。 */
    suspend fun getDocSecurity(token: String, shareId: Long, docId: Long): DocSecurityAttrs =
        withContext(Dispatchers.IO) {
            val req = HttpRequest.newBuilder(uri("/api/doc-shares/$shareId/docs/$docId"))
                .header("User-Agent", USER_AGENT)
                .header("Authorization", "Bearer $token")
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build()
            val resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            if (resp.statusCode() !in 200..299) {
                throw ApiError(extractError(resp.body(), resp.statusCode()))
            }
            parseSecurity(parseObj(resp.body()))
        }

    /** 管理员更新文档安全属性（PUT /api/doc-shares/{id}/docs/{docId}/security）。 */
    suspend fun updateDocSecurity(
        token: String,
        shareId: Long,
        docId: Long,
        attrs: DocSecurityAttrs,
    ): DocSecurityAttrs = withContext(Dispatchers.IO) {
        val payload = """{"noCopy":${attrs.docNoCopy},"noCapture":${attrs.docNoCapture},"watermark":${attrs.docWatermark},"noExport":${attrs.docNoExport}}"""
        val req = HttpRequest.newBuilder(uri("/api/doc-shares/$shareId/docs/$docId/security"))
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .timeout(Duration.ofSeconds(15))
            .PUT(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            throw ApiError(extractError(resp.body(), resp.statusCode()))
        }
        parseSecurity(parseObj(resp.body()))
    }

    /** 空间管理员更新空间安全属性（PUT /api/doc-shares/{id}/security），对空间内全部现有与新建文档生效。 */
    suspend fun updateSpaceSecurity(
        token: String,
        shareId: Long,
        attrs: DocSecurityAttrs,
    ): DocSecurityAttrs = putSpaceSecurity("/api/doc-shares/$shareId/security", token, attrs)

    /** 系统管理员更新任意空间安全属性（PUT /api/admin/doc-shares/{id}/security）。 */
    suspend fun adminUpdateSpaceSecurity(
        token: String,
        shareId: Long,
        attrs: DocSecurityAttrs,
    ): DocSecurityAttrs = putSpaceSecurity("/api/admin/doc-shares/$shareId/security", token, attrs)

    private suspend fun putSpaceSecurity(
        path: String,
        token: String,
        attrs: DocSecurityAttrs,
    ): DocSecurityAttrs = withContext(Dispatchers.IO) {
        val payload = """{"noCopy":${attrs.noCopy},"noCapture":${attrs.noCapture},"watermark":${attrs.watermark},"noExport":${attrs.noExport}}"""
        val req = HttpRequest.newBuilder(uri(path))
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .timeout(Duration.ofSeconds(15))
            .PUT(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            throw ApiError(extractError(resp.body(), resp.statusCode()))
        }
        parseSecurity(parseObj(resp.body()))
    }

    /** 导出共享文档为 .docx / .xlsx 并写入本地工作区目录。 */
    suspend fun exportOffice(
        token: String,
        shareId: Long,
        docId: Long,
        docTitle: String,
        format: String = "auto",
    ): OfficeExportResult = withContext(Dispatchers.IO) {
        val qFmt = URLEncoder.encode(format, "UTF-8")
        val req = HttpRequest.newBuilder(uri("/api/doc-shares/$shareId/docs/$docId/export/office?format=$qFmt"))
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $token")
            .timeout(Duration.ofSeconds(45))
            .GET()
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray())
        if (resp.statusCode() !in 200..299) {
            val txt = String(resp.body(), StandardCharsets.UTF_8)
            throw ApiError(extractError(txt, resp.statusCode()))
        }
        val actualFmt = resp.headers().firstValue("X-Office-Format").orElse(
            if (format.equals("xlsx", ignoreCase = true)) "xlsx" else "docx",
        ).lowercase()
        val dest = OfficeBridge.prepareLocalFile(shareId, docId, docTitle, actualFmt)
        Files.write(dest.toPath(), resp.body())
        OfficeExportResult(dest, actualFmt)
    }

    /** 从本地 Office / WPS / Markdown / PDF 文件导入为空间内的新共享文档。 */
    suspend fun importNewDoc(token: String, shareId: Long, file: File): OfficeImportResult =
        uploadMultipart(token, "/api/doc-shares/$shareId/docs/import", file, shareId)

    /** 将外部 Office / WPS 编辑保存后的本地文件覆盖同步回已有共享文档（服务端自动留版本备份）。 */
    suspend fun importOverwriteDoc(
        token: String,
        shareId: Long,
        docId: Long,
        file: File,
        updateTitle: Boolean = false,
    ): OfficeImportResult =
        uploadMultipart(
            token,
            "/api/doc-shares/$shareId/docs/$docId/import-overwrite?updateTitle=$updateTitle",
            file,
            shareId,
        )

    private suspend fun uploadMultipart(
        token: String,
        path: String,
        file: File,
        fallbackShareId: Long,
    ): OfficeImportResult = withContext(Dispatchers.IO) {
        val bytes = try {
            Files.readAllBytes(file.toPath())
        } catch (e: Exception) {
            throw ApiError("无法读取本地文件（若正在被 Word/WPS 占用，请先按 Ctrl+S 保存并关闭 Office 窗口后重试）")
        }
        if (bytes.isEmpty()) throw ApiError("本地文件为空，无法同步")
        val boundary = "----KbOfficeBoundary" + UUID.randomUUID().toString().replace("-", "")
        val safeName = file.name.replace("\"", "_")
        val mime = guessOfficeMime(file.name)
        val out = ByteArrayOutputStream()
        out.write("--$boundary\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write("Content-Type: $mime\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.write("\r\n--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8))

        val req = HttpRequest.newBuilder(uri(path))
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "multipart/form-data; boundary=$boundary")
            .timeout(Duration.ofSeconds(60))
            .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            throw ApiError(extractError(resp.body(), resp.statusCode()))
        }
        val obj = parseObj(resp.body()) ?: throw ApiError("服务端返回数据异常")
        OfficeImportResult(
            docId = (obj["id"] as? JsonPrimitive)?.longOrNull ?: 0L,
            title = (obj["title"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            shareId = (obj["shareId"] as? JsonPrimitive)?.longOrNull ?: fallbackShareId,
        )
    }

    private fun guessOfficeMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "xls" -> "application/vnd.ms-excel"
        "pdf" -> "application/pdf"
        "md", "markdown" -> "text/markdown"
        "html", "htm" -> "text/html"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    private companion object {
        const val USER_AGENT = "KbDesktop/1.1"
    }
}
