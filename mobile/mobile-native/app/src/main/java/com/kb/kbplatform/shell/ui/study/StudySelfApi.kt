/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.study

import com.kb.kbplatform.shell.data.ApiClient
import com.kb.kbplatform.shell.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class AndroidDraftOption(
    val label: String,
    val content: String,
    val isCorrect: Boolean,
)

data class AndroidDraftQuestion(
    val type: String,
    val content: String,
    val analysis: String,
    val options: List<AndroidDraftOption>,
)

/**
 * 学习计划、课程章节笔记与个人自建题库接口封装。
 * 直接复用 ApiClient，零侵入核心网络与认证代码。
 */
object StudySelfApi {
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private fun arrToList(arr: JSONArray?): List<JSONObject> {
        arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    // ---- 学习计划 ----

    suspend fun listStudyPlans(): List<JSONObject> = withContext(Dispatchers.IO) {
        arrToList(ApiClient.getArray("/api/study-plans"))
    }

    suspend fun createStudyPlan(title: String, note: String, remindAt: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/study-plans",
                JSONObject()
                    .put("title", title)
                    .put("note", note)
                    .put("remindAt", remindAt),
            )
        }

    suspend fun updateStudyPlan(id: Long, title: String, note: String, remindAt: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.put(
                "/api/study-plans/$id",
                JSONObject()
                    .put("title", title)
                    .put("note", note)
                    .put("remindAt", remindAt),
            )
        }

    suspend fun deleteStudyPlan(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/study-plans/$id")
    }

    suspend fun addStudyPlanItem(
        planId: Long,
        type: String,
        title: String,
        refId: Long? = null,
        refShareId: Long? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("type", type)
            .put("title", title)
        if (refId != null) body.put("refId", refId)
        if (refShareId != null) body.put("refShareId", refShareId)
        ApiClient.post("/api/study-plans/$planId/items", body)
    }

    suspend fun toggleStudyPlanItem(planId: Long, itemId: Long, done: Boolean): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.put("/api/study-plans/$planId/items/$itemId", JSONObject().put("done", done))
        }

    suspend fun deleteStudyPlanItem(planId: Long, itemId: Long): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.delete("/api/study-plans/$planId/items/$itemId")
        }

    // ---- 课程章节个人笔记 ----

    suspend fun getChapterNote(chapterId: Long): String = withContext(Dispatchers.IO) {
        ApiClient.get("/api/chapters/$chapterId/note").str("content")
    }

    suspend fun saveChapterNote(chapterId: Long, content: String): String = withContext(Dispatchers.IO) {
        val o = ApiClient.put("/api/chapters/$chapterId/note", JSONObject().put("content", content))
        if (o.has("content") && !o.isNull("content")) o.str("content") else content
    }

    // ---- 个人自建题库 & 个人刷题 ----

    suspend fun selfExamStats(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/exams/self/stats")
    }

    suspend fun selfExamQuestions(): List<JSONObject> = withContext(Dispatchers.IO) {
        arrToList(ApiClient.getArray("/api/exams/self/questions"))
    }

    suspend fun selfExamBatchCreate(drafts: List<AndroidDraftQuestion>): Int = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        for (d in drafts) {
            val q = JSONObject()
                .put("type", d.type)
                .put("content", d.content)
                .put("analysis", d.analysis)
            val opts = JSONArray()
            for (o in d.options) {
                opts.put(
                    JSONObject()
                        .put("label", o.label)
                        .put("content", o.content)
                        .put("isCorrect", o.isCorrect),
                )
            }
            arr.put(JSONObject().put("question", q).put("options", opts))
        }
        // 后端批量入库直接返回保存后的 List<Question> JSON 数组，不是 {created:N} 对象
        val resp = ApiClient.postArray(
            "/api/exams/self/questions/batch",
            arr.toString().toRequestBody(JSON_MEDIA),
        )
        resp.length()
    }

    suspend fun selfExamDeleteQuestion(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/exams/self/questions/$id")
    }

    suspend fun startCategoryPractice(category: String, count: Int = 10): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/exams/practice/session",
                JSONObject().put("category", category).put("count", count),
            )
        }

    suspend fun practiceCheck(
        sessionId: String,
        questionId: Long,
        answer: List<String>,
    ): JSONObject = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        answer.forEach { arr.put(it) }
        ApiClient.post(
            "/api/exams/practice/check",
            JSONObject()
                .put("sessionId", sessionId)
                .put("questionId", questionId)
                .put("answer", arr),
        )
    }

    // ---- 个人数据导出（GET /api/me/export） ----

    suspend fun exportPersonalData(destFile: java.io.File): java.io.File = withContext(Dispatchers.IO) {
        ApiClient.download("/api/me/export", destFile)
    }

    // ---- 团队空间邀请链接（/api/space-invites/*） ----

    fun extractInviteToken(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        val m = Regex("(?:^|/)join/([A-Za-z0-9_-]{20,80})").find(s)
        if (m != null) return m.groupValues[1]
        return s.substringAfter("token=").substringBefore("&").substringBefore("#").trim()
    }

    suspend fun spaceInviteInfo(spaceId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/space-invites/space/$spaceId")
    }

    suspend fun createSpaceInvite(spaceId: Long, expireDays: Int = 7, maxUses: Int = 0): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/space-invites/space/$spaceId",
                JSONObject().put("expireDays", expireDays).put("maxUses", maxUses),
            )
        }

    suspend fun revokeSpaceInvite(spaceId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/space-invites/space/$spaceId")
    }

    suspend fun previewSpaceInvite(inviteToken: String): JSONObject = withContext(Dispatchers.IO) {
        val enc = android.net.Uri.encode(inviteToken.trim())
        ApiClient.get("/api/space-invites/preview?token=$enc")
    }

    suspend fun redeemSpaceInvite(inviteToken: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/space-invites/redeem", JSONObject().put("token", inviteToken.trim()))
    }

    // ---- 错题 → 复习卡 / 关联知识库文档闭环 ----

    suspend fun wrongToCards(ids: List<Long>): JSONObject = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        ApiClient.post("/api/exams/wrong/to-cards", JSONObject().put("ids", arr))
    }

    suspend fun wrongRelatedDocs(questionId: Long): List<JSONObject> = withContext(Dispatchers.IO) {
        arrToList(ApiClient.getArray("/api/exams/wrong/$questionId/related-docs"))
    }
}

/** 批量粘贴文本解析器（与桌面端 / Web 端一致，支持单选/多选/判断）。 */
internal fun parseAndroidPastedQuestions(raw: String): List<AndroidDraftQuestion> {
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
    if (normalized.isEmpty()) return emptyList()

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

    val out = mutableListOf<AndroidDraftQuestion>()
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
                AndroidDraftQuestion(
                    type = "JUDGE",
                    content = stem,
                    analysis = analysis,
                    options = listOf(
                        AndroidDraftOption("A", "正确", isTrue),
                        AndroidDraftOption("B", "错误", !isTrue),
                    ),
                ),
            )
        } else if (rawOpts.size >= 2) {
            val letters = Regex("[A-F]").findAll(ansUpper).map { it.value }.toSet()
            val correctLetters = if (letters.isNotEmpty()) letters else setOf(rawOpts.first().first)
            val qType = if (correctLetters.size > 1) "MULTI" else "SINGLE"
            out.add(
                AndroidDraftQuestion(
                    type = qType,
                    content = stem,
                    analysis = analysis,
                    options = rawOpts.map { (lb, txt) ->
                        AndroidDraftOption(lb, txt, lb in correctLetters)
                    },
                ),
            )
        }
    }
    return out
}
