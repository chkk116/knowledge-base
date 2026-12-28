package com.kb.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/** 学习计划清单条目（支持自定义文字 / 关联文档 / 关联课程）。 */
data class StudyPlanItemDto(
    val id: Long,
    val planId: Long,
    val type: String,
    val refId: Long?,
    val refShareId: Long?,
    val title: String,
    val done: Boolean,
    val doneAt: String,
    val sortOrder: Int,
)

/** 学习计划主体（含子项清单）。 */
data class StudyPlanDto(
    val id: Long,
    val title: String,
    val note: String,
    val remindAt: String,
    val items: List<StudyPlanItemDto>,
    val createdAt: String,
    val updatedAt: String,
)

/** 学习计划概览计数（总计划数 + 到期提醒数）。 */
data class StudyPlanSummaryDto(
    val total: Int,
    val due: Int,
)

/** 个人自建题库配额统计。 */
data class SelfExamStatsDto(
    val category: String,
    val questions: Int,
    val limit: Int,
)

/** 个人自建题库题目简要信息。 */
data class SelfExamQuestionDto(
    val id: Long,
    val type: String,
    val content: String,
    val analysis: String,
    val createdAt: String,
)

/** 提交批量建题时的选项草稿。 */
data class DraftExamOption(
    val label: String,
    val content: String,
    val isCorrect: Boolean,
)

/** 提交批量建题时的题目草稿。 */
data class DraftExamQuestion(
    val type: String,
    val content: String,
    val analysis: String,
    val options: List<DraftExamOption>,
)

/** 我的文档摘录 / 批注。 */
data class DocAnnotationDto(
    val id: Long,
    val shareId: Long,
    val docId: Long,
    val quote: String,
    val note: String,
    val docTitle: String,
    val spaceName: String,
    val createdAt: String,
)

/** 团队空间邀请链接状态与预览结果。 */
data class SpaceInviteInfoDto(
    val active: Boolean = false,
    val token: String = "",
    val url: String = "",
    val spaceId: Long = 0L,
    val spaceName: String = "",
    val expiresAt: String = "",
    val maxUses: Int = 0,
    val usedCount: Int = 0,
    val alreadyMember: Boolean = false,
    val creatorName: String = "",
    val joined: Boolean = false,
)

/** 从完整邀请链接（https://.../join/<token>）或纯令牌中提取 43 位邀请令牌。 */
internal fun extractSpaceInviteToken(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return ""
    val m = Regex("(?:^|/)join/([A-Za-z0-9_-]{20,80})").find(s)
    if (m != null) return m.groupValues[1]
    return s.substringAfter("token=").substringBefore("&").substringBefore("#").trim()
}

/**
 * 学习计划、课程章节笔记与个人自建题库专用客户端。
 * 独立于 Api.kt 以便模块化维护，复用与主客户端一致的认证头与错误处理策略。
 */
class StudySelfClient(private val base: String) {

    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(12))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private fun uri(path: String): URI {
        val b = base.trimEnd('/')
        val p = if (path.startsWith("/")) path else "/$path"
        return URI.create(b + p)
    }

    private fun jStr(v: String): String = JsonPrimitive(v).toString()

    private fun JsonObject.s(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.l(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.i(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.b(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun extractError(body: String, status: Int): String {
        val obj = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val msg = obj?.s("error")?.takeIf { it.isNotBlank() }
            ?: obj?.s("message")?.takeIf { it.isNotBlank() }
        return msg ?: "请求失败（HTTP $status）"
    }

    private suspend fun sendJson(
        method: String,
        path: String,
        token: String,
        body: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val builder = HttpRequest.newBuilder(uri(path))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "KbDesktop/1.1")
            .header("Authorization", "Bearer $token")
        when (method) {
            "GET" -> builder.GET()
            "DELETE" -> builder.DELETE()
            "POST" -> builder.header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body ?: "{}"))
            "PUT" -> builder.header("Content-Type", "application/json; charset=utf-8")
                .PUT(HttpRequest.BodyPublishers.ofString(body ?: "{}"))
            else -> throw IllegalArgumentException("不支持的方法：$method")
        }
        val resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        val text = resp.body().orEmpty()
        if (resp.statusCode() == 401) throw ApiError("登录已过期，请重新登录")
        if (resp.statusCode() !in 200..299) throw ApiError(extractError(text, resp.statusCode()))
        text
    }

    private fun parsePlanItem(j: JsonObject): StudyPlanItemDto? {
        val id = j.l("id") ?: return null
        return StudyPlanItemDto(
            id = id,
            planId = j.l("planId") ?: 0L,
            type = j.s("type").ifBlank { "TEXT" },
            refId = j.l("refId"),
            refShareId = j.l("refShareId"),
            title = j.s("title"),
            done = j.b("done") ?: false,
            doneAt = j.s("doneAt"),
            sortOrder = j.i("sortOrder") ?: 0,
        )
    }

    private fun parsePlan(j: JsonObject): StudyPlanDto? {
        val id = j.l("id") ?: return null
        val items = (j["items"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::parsePlanItem) }
        return StudyPlanDto(
            id = id,
            title = j.s("title"),
            note = j.s("note"),
            remindAt = j.s("remindAt"),
            items = items,
            createdAt = j.s("createdAt"),
            updatedAt = j.s("updatedAt"),
        )
    }

    // ---------------- 学习计划 ----------------

    suspend fun listStudyPlans(token: String): List<StudyPlanDto> {
        val text = sendJson("GET", "/api/study-plans", token)
        val arr = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull().orEmpty()
        return arr.mapNotNull { (it as? JsonObject)?.let(::parsePlan) }
    }

    suspend fun studyPlanSummary(token: String): StudyPlanSummaryDto {
        val text = sendJson("GET", "/api/study-plans/summary", token)
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        return StudyPlanSummaryDto(
            total = o?.i("total") ?: 0,
            due = o?.i("due") ?: 0,
        )
    }

    suspend fun createStudyPlan(token: String, title: String, note: String, remindAt: String): StudyPlanDto {
        val body = """{"title":${jStr(title)},"note":${jStr(note)},"remindAt":${jStr(remindAt)}}"""
        val text = sendJson("POST", "/api/study-plans", token, body)
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw ApiError("创建计划响应异常")
        return parsePlan(o) ?: throw ApiError("创建计划响应缺少 ID")
    }

    suspend fun updateStudyPlan(token: String, id: Long, title: String, note: String, remindAt: String): StudyPlanDto {
        val body = """{"title":${jStr(title)},"note":${jStr(note)},"remindAt":${jStr(remindAt)}}"""
        val text = sendJson("PUT", "/api/study-plans/$id", token, body)
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw ApiError("更新计划响应异常")
        return parsePlan(o) ?: throw ApiError("更新计划响应缺少 ID")
    }

    suspend fun deleteStudyPlan(token: String, id: Long) {
        sendJson("DELETE", "/api/study-plans/$id", token)
    }

    suspend fun addStudyPlanItem(
        token: String,
        planId: Long,
        type: String,
        title: String,
        refId: Long? = null,
        refShareId: Long? = null,
    ): StudyPlanItemDto {
        val parts = mutableListOf(
            """"type":${jStr(type)}""",
            """"title":${jStr(title)}""",
        )
        if (refId != null) parts.add(""""refId":$refId""")
        if (refShareId != null) parts.add(""""refShareId":$refShareId""")
        val text = sendJson("POST", "/api/study-plans/$planId/items", token, "{${parts.joinToString(",")}}")
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw ApiError("添加条目响应异常")
        return parsePlanItem(o) ?: throw ApiError("添加条目响应缺少 ID")
    }

    suspend fun toggleStudyPlanItem(token: String, planId: Long, itemId: Long, done: Boolean): StudyPlanItemDto {
        val text = sendJson("PUT", "/api/study-plans/$planId/items/$itemId", token, """{"done":$done}""")
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw ApiError("更新条目响应异常")
        return parsePlanItem(o) ?: throw ApiError("更新条目响应缺少 ID")
    }

    suspend fun deleteStudyPlanItem(token: String, planId: Long, itemId: Long) {
        sendJson("DELETE", "/api/study-plans/$planId/items/$itemId", token)
    }

    // ---------------- 章节个人学习笔记 ----------------

    suspend fun getChapterNote(token: String, chapterId: Long): String {
        val text = sendJson("GET", "/api/chapters/$chapterId/note", token)
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        return o?.s("content").orEmpty()
    }

    suspend fun saveChapterNote(token: String, chapterId: Long, content: String): String {
        val text = sendJson("PUT", "/api/chapters/$chapterId/note", token, """{"content":${jStr(content)}}""")
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        return o?.s("content") ?: content
    }

    // ---------------- 个人自建题库 & 刷题 ----------------

    suspend fun selfExamStats(token: String): SelfExamStatsDto {
        val text = sendJson("GET", "/api/exams/self/stats", token)
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw ApiError("读取个人题库统计失败")
        return SelfExamStatsDto(
            category = o.s("category"),
            questions = o.i("questions") ?: 0,
            limit = o.i("limit") ?: 300,
        )
    }

    suspend fun selfExamQuestions(token: String): List<SelfExamQuestionDto> {
        val text = sendJson("GET", "/api/exams/self/questions", token)
        val arr = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull().orEmpty()
        return arr.mapNotNull { el ->
            val j = el as? JsonObject ?: return@mapNotNull null
            val id = j.l("id") ?: return@mapNotNull null
            SelfExamQuestionDto(
                id = id,
                type = j.s("type").ifBlank { "SINGLE" },
                content = j.s("content"),
                analysis = j.s("analysis"),
                createdAt = j.s("createdAt"),
            )
        }
    }

    suspend fun selfExamBatchCreate(token: String, drafts: List<DraftExamQuestion>): Int {
        val payload = drafts.joinToString(prefix = "[", postfix = "]") { d ->
            val opts = d.options.joinToString(prefix = "[", postfix = "]") { o ->
                """{"label":${jStr(o.label)},"content":${jStr(o.content)},"isCorrect":${o.isCorrect}}"""
            }
            """{"question":{"type":${jStr(d.type)},"content":${jStr(d.content)},"analysis":${jStr(d.analysis)}},"options":$opts}"""
        }
        val text = sendJson("POST", "/api/exams/self/questions/batch", token, payload)
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        return o?.i("created") ?: drafts.size
    }

    suspend fun selfExamDeleteQuestion(token: String, id: Long) {
        sendJson("DELETE", "/api/exams/self/questions/$id", token)
    }

    suspend fun startCategoryPractice(
        token: String,
        category: String,
        count: Int = 10,
    ): ApiClient.PracticeSessionDto {
        val body = """{"category":${jStr(category)},"count":$count}"""
        val text = sendJson("POST", "/api/exams/practice/session", token, body)
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw ApiError("开启自建题库刷题失败")
        val qs = (o["questions"] as? JsonArray).orEmpty().mapNotNull { item ->
            val q = item as? JsonObject ?: return@mapNotNull null
            val qid = q.l("id") ?: return@mapNotNull null
            val opts = (q["options"] as? JsonArray).orEmpty().mapNotNull { oi ->
                val oo = oi as? JsonObject ?: return@mapNotNull null
                ApiClient.ExamOptionDto(oo.s("label"), oo.s("content"))
            }
            ApiClient.ExamQuestionDto(
                id = qid,
                type = q.s("type").ifBlank { "SINGLE" },
                content = q.s("content"),
                score = q.i("score") ?: 0,
                options = opts,
            )
        }
        return ApiClient.PracticeSessionDto(
            sessionId = o.s("sessionId"),
            questions = qs,
        )
    }

    // ---------------- 个人数据导出（GET /api/me/export） ----------------

    suspend fun exportPersonalData(token: String, destFile: File): File = withContext(Dispatchers.IO) {
        val req = HttpRequest.newBuilder(uri("/api/me/export"))
            .timeout(Duration.ofSeconds(60))
            .header("User-Agent", "KbDesktop/1.1")
            .header("Authorization", "Bearer $token")
            .GET()
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        val body = resp.body().orEmpty()
        if (resp.statusCode() == 401) throw ApiError("登录已过期，请重新登录")
        if (resp.statusCode() !in 200..299) throw ApiError(extractError(body, resp.statusCode()))
        destFile.parentFile?.mkdirs()
        destFile.writeText(body, StandardCharsets.UTF_8)
        destFile
    }

    // ---------------- 我的文档摘录 / 批注 ----------------

    suspend fun myAnnotations(token: String, limit: Int = 100): List<DocAnnotationDto> {
        val text = sendJson("GET", "/api/doc-shares/annotations/mine?limit=$limit", token)
        val arr = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull().orEmpty()
        return arr.mapNotNull { el ->
            val j = el as? JsonObject ?: return@mapNotNull null
            val id = j.l("id") ?: return@mapNotNull null
            DocAnnotationDto(
                id = id,
                shareId = j.l("shareId") ?: 0L,
                docId = j.l("docId") ?: 0L,
                quote = j.s("quote").ifBlank { j.s("text").ifBlank { j.s("content") } },
                note = j.s("note"),
                docTitle = j.s("docTitle").ifBlank { "文档 #${j.l("docId") ?: 0L}" },
                spaceName = j.s("spaceName"),
                createdAt = j.s("createdAt"),
            )
        }
    }

    suspend fun deleteAnnotation(token: String, shareId: Long, docId: Long, annoId: Long) {
        sendJson("DELETE", "/api/doc-shares/$shareId/docs/$docId/annotations/$annoId", token)
    }

    // ---------------- 团队空间邀请链接 ----------------

    private fun parseInvite(o: JsonObject?): SpaceInviteInfoDto {
        if (o == null) return SpaceInviteInfoDto(active = false)
        val tok = o.s("token")
        return SpaceInviteInfoDto(
            active = o.b("active") ?: tok.isNotBlank(),
            token = tok,
            url = o.s("url"),
            spaceId = o.l("spaceId") ?: 0L,
            spaceName = o.s("spaceName"),
            expiresAt = o.s("expiresAt"),
            maxUses = o.i("maxUses") ?: 0,
            usedCount = o.i("usedCount") ?: 0,
            alreadyMember = o.b("alreadyMember") ?: false,
            creatorName = o.s("creatorName"),
            joined = o.b("joined") ?: false,
        )
    }

    suspend fun spaceInviteInfo(token: String, spaceId: Long): SpaceInviteInfoDto {
        val text = sendJson("GET", "/api/space-invites/space/$spaceId", token)
        return parseInvite(runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull())
    }

    suspend fun createSpaceInvite(token: String, spaceId: Long, expireDays: Int = 7, maxUses: Int = 0): SpaceInviteInfoDto {
        val text = sendJson("POST", "/api/space-invites/space/$spaceId", token, """{"expireDays":$expireDays,"maxUses":$maxUses}""")
        return parseInvite(runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull())
    }

    suspend fun revokeSpaceInvite(token: String, spaceId: Long) {
        sendJson("DELETE", "/api/space-invites/space/$spaceId", token)
    }

    suspend fun previewSpaceInvite(token: String, inviteToken: String): SpaceInviteInfoDto {
        val enc = URLEncoder.encode(inviteToken.trim(), StandardCharsets.UTF_8)
        val text = sendJson("GET", "/api/space-invites/preview?token=$enc", token)
        return parseInvite(runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull())
    }

    suspend fun redeemSpaceInvite(token: String, inviteToken: String): SpaceInviteInfoDto {
        val text = sendJson("POST", "/api/space-invites/redeem", token, """{"token":${jStr(inviteToken.trim())}}""")
        return parseInvite(runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull())
    }
}

/**
 * 批量文本题目解析器（对齐 Web 端 MyQuiz.vue 粘贴格式）：
 * - 题目之间可用空行分隔，或以 `1. ` / `1、` 开头自动切分
 * - 选项行：`A. 选项内容` / `A、选项内容`
 * - 答案行：`答案：B` / `答案：AB` / `答案：正确` / `答案：错`
 * - 解析行：`解析：……`
 */
internal fun parsePastedExamQuestions(raw: String): List<DraftExamQuestion> {
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
    if (normalized.isEmpty()) return emptyList()

    // 先按空行切分；若整段无空行，则按题号（如 "1. " / "2、"）分段
    val rawBlocks = if (normalized.contains(Regex("\n\\s*\n"))) {
        normalized.split(Regex("\n\\s*\n+")).map { it.trim() }.filter { it.isNotEmpty() }
    } else {
        val blocks = mutableListOf<StringBuilder>()
        val numHead = Regex("^\\s*\\d+[.、)）]\\s+.*")
        for (line in normalized.lines()) {
            if (numHead.matches(line) && blocks.isNotEmpty()) {
                blocks.add(StringBuilder(line))
            } else {
                if (blocks.isEmpty()) blocks.add(StringBuilder())
                else blocks.last().append('\n')
                blocks.last().append(line)
            }
        }
        blocks.map { it.toString().trim() }.filter { it.isNotEmpty() }
    }

    val optRe = Regex("^\\s*([A-Fa-f])[.、)）:：\\s]+(.+)$")
    val ansRe = Regex("^\\s*(?:参考)?答案\\s*[:：]?\\s*(.+)$")
    val anaRe = Regex("^\\s*(?:题目)?解析\\s*[:：]?\\s*(.+)$")
    val numPrefixRe = Regex("^\\s*\\d+[.、)）]\\s*")

    val out = mutableListOf<DraftExamQuestion>()
    for (block in rawBlocks) {
        val stemLines = mutableListOf<String>()
        val rawOpts = mutableListOf<Pair<String, String>>()
        var ansText = ""
        var analysis = ""
        var inAnalysis = false

        for (rawLine in block.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val mAns = ansRe.matchEntire(line)
            if (mAns != null) {
                ansText = mAns.groupValues[1].trim()
                inAnalysis = false
                continue
            }
            val mAna = anaRe.matchEntire(line)
            if (mAna != null) {
                analysis = mAna.groupValues[1].trim()
                inAnalysis = true
                continue
            }
            val mOpt = optRe.matchEntire(line)
            if (mOpt != null && !inAnalysis) {
                rawOpts.add(mOpt.groupValues[1].uppercase() to mOpt.groupValues[2].trim())
                continue
            }
            if (inAnalysis) {
                analysis = if (analysis.isEmpty()) line else "$analysis\n$line"
            } else if (rawOpts.isEmpty()) {
                val cleaned = if (stemLines.isEmpty()) line.replaceFirst(numPrefixRe, "") else line
                stemLines.add(cleaned)
            } else {
                // 续行附加到最后一个选项
                val last = rawOpts.removeAt(rawOpts.lastIndex)
                rawOpts.add(last.first to "${last.second} $line")
            }
        }

        val stem = stemLines.joinToString("\n").trim()
        if (stem.isEmpty()) continue

        val ansUpper = ansText.uppercase()
        val isJudge = rawOpts.isEmpty() && (
            ansUpper.contains("对") || ansUpper.contains("错") ||
                ansUpper.contains("正确") || ansUpper.contains("错误") ||
                ansUpper == "T" || ansUpper == "F" || ansUpper == "TRUE" || ansUpper == "FALSE" ||
                ansUpper == "√" || ansUpper == "×"
            )
        if (isJudge) {
            val isTrue = ansUpper.contains("对") || ansUpper.contains("正确") ||
                ansUpper == "T" || ansUpper == "TRUE" || ansUpper == "√"
            out.add(
                DraftExamQuestion(
                    type = "JUDGE",
                    content = stem,
                    analysis = analysis,
                    options = listOf(
                        DraftExamOption("A", "正确", isTrue),
                        DraftExamOption("B", "错误", !isTrue),
                    ),
                )
            )
        } else if (rawOpts.size >= 2) {
            val letters = Regex("[A-F]").findAll(ansUpper).map { it.value }.toSet()
            val correctLetters = if (letters.isNotEmpty()) letters else setOf(rawOpts.first().first)
            val qType = if (correctLetters.size > 1) "MULTI" else "SINGLE"
            out.add(
                DraftExamQuestion(
                    type = qType,
                    content = stem,
                    analysis = analysis,
                    options = rawOpts.map { (lb, txt) ->
                        DraftExamOption(lb, txt, lb in correctLetters)
                    },
                )
            )
        }
    }
    return out
}
