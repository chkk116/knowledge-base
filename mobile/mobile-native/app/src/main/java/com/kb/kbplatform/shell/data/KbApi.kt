/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * 知识库平台 REST 接口封装（竖切版本用到的子集）。
 * 协议以 backend/web 控制器为准：登录 / 滑动验证码 / 首页概览 / 公告 / 文档空间 / 通知。
 */
object KbApi {

    // ---------- 认证 ----------

    data class Session(
        val token: String,
        val id: Long,
        val username: String,
        val displayName: String,
        val role: String,
        val permissions: String,
        val points: Long
    )

    data class Captcha(
        val token: String,
        val bg: Bitmap,
        val piece: Bitmap,
        val pieceY: Int
    )

    /** GET /auth/captcha → base64 PNG 背景图 + 拼块 + 槽位纵坐标（correctX 只在服务端） */
    suspend fun fetchCaptcha(): Captcha = withContext(Dispatchers.IO) {
        val j = ApiClient.get("/api/auth/captcha")
        Captcha(
            token = j.getString("token"),
            bg = decodeDataPng(j.getString("bg")),
            piece = decodeDataPng(j.getString("piece")),
            pieceY = j.optInt("pieceY", 0)
        )
    }

    private fun decodeDataPng(dataUri: String): Bitmap {
        val b64 = dataUri.substringAfter("base64,", dataUri)
        // Base64.decode 抛的是 IllegalArgumentException（data uri 缺失/被截断）：不接住界面会显示英文
        val bytes = try {
            Base64.decode(b64, Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            throw ApiError(0, "验证码图片解码失败")
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw ApiError(0, "验证码图片解码失败")
    }

    /**
     * POST /auth/captcha/slide。
     * x：按 320px 服务端基准换算后的拼块左偏移（容差 ±6px）；
     * trajectory：[{x: 拼块显示坐标, t: 毫秒时间戳}]，要求 ≥3 点且首尾 ≥120ms。
     * 服务端返回 200 + {ok:false,error} 表示没拼对（业务失败，不是 HTTP 错误）。
     */
    suspend fun slideCaptcha(token: String, x: Int, trajectory: JSONArray): Unit =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("token", token)
                .put("x", x)
                .put("trajectory", trajectory)
            val resp = ApiClient.post("/api/auth/captcha/slide", body)
            if (!resp.optBoolean("ok", false)) {
                throw ApiError(0, resp.optString("error", "滑动验证未通过，请重新拖动拼图"))
            }
        }

    /** POST /auth/login { username, password, captchaToken } */
    suspend fun login(username: String, password: String, captchaToken: String): Session =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("username", username)
                .put("password", password)
                .put("captchaToken", captchaToken)
            val j = ApiClient.post("/api/auth/login", body)
            // 业务失败是 200 + {ok:false,error}（如需先完成滑动验证）：不拦的话下面 getString("token")
            // 会抛 "No value for token"，用户看到的是一句英文异常而不是真正原因
            if (!j.optBoolean("ok", true)) throw ApiError(200, j.optString("error", "登录失败"))
            Session(
                token = j.getString("token"),
                id = j.optLong("id", 0),
                username = j.optString("username"),
                displayName = j.optString("displayName", j.optString("username")),
                role = j.optString("role"),
                permissions = j.optString("permissions"),
                points = j.optLong("points", 0)
            )
        }

    /** POST /api/auth/register {username, password, displayName, captchaToken} → 注册账号（需滑动验证码票据） */
    suspend fun register(
        username: String,
        password: String,
        displayName: String,
        captchaToken: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val u = username.trim()
        val body = JSONObject()
            .put("username", u)
            .put("password", password)
            .put("displayName", displayName.trim().ifBlank { u })
            .put("captchaToken", captchaToken)
        ApiClient.post("/api/auth/register", body)
    }

    /** POST /api/auth/reset-password {token, password} → 使用重置链接或令牌设置新密码 */
    suspend fun resetPasswordByToken(rawTokenOrUrl: String, newPassword: String): JSONObject =
        withContext(Dispatchers.IO) {
            val s = rawTokenOrUrl.trim()
            val idx = s.indexOf("token=", ignoreCase = true)
            val clean = if (idx >= 0) s.substring(idx + 6).substringBefore('&').substringBefore('#').trim() else s
            if (clean.isBlank()) throw ApiError(400, "请输入有效的重置链接或令牌")
            ApiClient.post("/api/auth/reset-password", JSONObject().put("token", clean).put("password", newPassword))
        }

    /** GET /api/courses/certificates → 我已获得的培训结业证书列表 */
    suspend fun myCertificates(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/courses/certificates")
    }

    /** GET /auth/me → 当前用户资料 */
    suspend fun me(): JSONObject = withContext(Dispatchers.IO) { ApiClient.get("/api/auth/me") }

    /**
     * PUT /api/auth/profile → 更新个人资料（昵称 / 简介 / 性别 / 可选头像）。
     * 仅在确实更换或清空头像时传入 avatar（null 表示不提交该字段，避免重复触发头像审核）。
     */
    suspend fun updateProfile(
        displayName: String,
        bio: String,
        gender: String,
        avatar: String? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("displayName", displayName.trim())
            .put("bio", bio.trim())
            .put("gender", gender)
        if (avatar != null) body.put("avatar", avatar)
        ApiClient.put("/api/auth/profile", body)
    }

    /** POST /api/auth/change-password {oldPassword, newPassword} → 修改登录密码
     *  业务失败是 HTTP 200 + {ok:false, error}（原密码错误等），必须判 ok 否则误报成功（N183） */
    suspend fun changePassword(oldPassword: String, newPassword: String): JSONObject = withContext(Dispatchers.IO) {
        val j = ApiClient.post(
            "/api/auth/change-password",
            JSONObject().put("oldPassword", oldPassword).put("newPassword", newPassword),
        )
        if (!j.optBoolean("ok", true)) throw ApiError(200, j.optString("error", "修改密码失败"))
        j
    }

    // ---------- 登录设备 / 会话管理（N181） ----------

    /** GET /api/auth/sessions → 当前账号仍在登录的设备列表 */
    suspend fun loginSessions(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/auth/sessions") }

    /** DELETE /api/auth/sessions/{id} → 下线指定设备 */
    suspend fun revokeLoginSession(id: Long): JSONObject = withContext(Dispatchers.IO) {
        val j = ApiClient.delete("/api/auth/sessions/$id")
        if (!j.optBoolean("ok", true)) throw ApiError(200, j.optString("error", "下线失败"))
        j
    }

    /** DELETE /api/auth/sessions/others → 下线除当前设备外的全部设备 */
    suspend fun revokeOtherSessions(): JSONObject = withContext(Dispatchers.IO) {
        val j = ApiClient.delete("/api/auth/sessions/others")
        if (!j.optBoolean("ok", true)) throw ApiError(200, j.optString("error", "下线失败"))
        j
    }

    // ---------- 注销账号（N180）：DELETE /api/auth/me（密码二次确认） ----------
    suspend fun deleteAccount(password: String): JSONObject = withContext(Dispatchers.IO) {
        val j = ApiClient.delete("/api/auth/me", JSONObject().put("password", password))
        if (!j.optBoolean("ok", true)) throw ApiError(200, j.optString("error", "注销失败"))
        j
    }

    // ---------- 个人 API 密钥（/api/me/api-keys） ----------

    suspend fun myApiKeys(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/me/api-keys") }

    /** POST /api/me/api-keys → 返回明文密钥（只此一次） */
    suspend fun createMyApiKey(
        name: String,
        scopes: List<String> = emptyList(),
        allowedIps: List<String> = emptyList(),
        expiresInDays: Int? = null,
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("name", name)
        body.put("scopes", JSONArray().also { a -> scopes.forEach { a.put(it) } })
        body.put("allowedIps", JSONArray().also { a -> allowedIps.forEach { a.put(it) } })
        if (expiresInDays != null) body.put("expiresInDays", expiresInDays)
        val j = ApiClient.post("/api/me/api-keys", body)
        if (!j.optBoolean("ok", true)) throw ApiError(200, j.optString("error", "创建失败"))
        val key = j.optString("key", "")
        if (key.isBlank()) throw ApiError(200, "创建响应异常")
        key
    }

    /** DELETE /api/me/api-keys/{id} → 吊销密钥 */
    suspend fun revokeMyApiKey(id: Long): JSONObject = withContext(Dispatchers.IO) {
        val j = ApiClient.delete("/api/me/api-keys/$id")
        if (!j.optBoolean("ok", true)) throw ApiError(200, j.optString("error", "吊销失败"))
        j
    }

    // ---------- 邮箱绑定与邮件通知（/api/account/email/*）----------

    /** GET /api/account/email/status → { email, verified, notifyEnabled, mailConfigured } */
    suspend fun emailStatus(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/account/email/status")
    }

    /** POST /api/account/email/send-code {email} → 发送 6 位绑定验证码 */
    suspend fun sendEmailCode(email: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/account/email/send-code", JSONObject().put("email", email.trim()))
    }

    /** POST /api/account/email/verify {email, code} → 校验验证码并完成绑定 */
    suspend fun verifyEmailCode(email: String, code: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post(
            "/api/account/email/verify",
            JSONObject().put("email", email.trim()).put("code", code.trim()),
        )
    }

    /** POST /api/account/email/unbind → 解绑当前账号邮箱 */
    suspend fun unbindEmail(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/account/email/unbind")
    }

    /** PUT /api/auth/profile {emailNotifyEnabled} → 切换邮件同步通知开关 */
    suspend fun setEmailNotify(enabled: Boolean): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.put("/api/auth/profile", JSONObject().put("emailNotifyEnabled", enabled))
    }

    // ---------- 公开文章新建与编辑（/api/docs）----------

    /** GET /api/docs/categories → 已发布文章聚合出的分类名数组 */
    suspend fun docCategories(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/docs/categories")
    }

    /** POST /api/docs → 新建公开文章或草稿 */
    suspend fun createArticle(
        title: String,
        content: String,
        category: String,
        tags: String,
        draft: Boolean,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("title", title.trim())
            .put("content", content)
        if (category.isNotBlank()) body.put("category", category.trim())
        if (tags.isNotBlank()) body.put("tags", tags.trim())
        if (draft) body.put("status", "DRAFT")
        ApiClient.post("/api/docs", body)
    }

    /** PUT /api/docs/{id} → 更新自己名下的公开文章（管理员可改任意） */
    suspend fun updateArticle(
        id: Long,
        title: String,
        content: String,
        category: String,
        tags: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("title", title.trim())
            .put("content", content)
            .put("category", category.trim())
            .put("tags", tags.trim())
        ApiClient.put("/api/docs/$id", body)
    }

    /** GET /api/auth/sso/options → { ldap:Boolean, oidc:Boolean }：登录页据此决定是否显示域账号入口 */
    suspend fun ssoOptions(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/auth/sso/options")
    }

    /** POST /api/auth/sso/ldap/login {username,password} → 与 /auth/login 相同的 Session 结构（无验证码） */
    suspend fun ldapLogin(username: String, password: String): Session = withContext(Dispatchers.IO) {
        val j = ApiClient.post(
            "/api/auth/sso/ldap/login",
            JSONObject().put("username", username).put("password", password)
        )
        if (!j.optBoolean("ok", true)) throw ApiError(200, j.optString("error", "域账号登录失败"))
        Session(
            token = j.getString("token"),
            id = j.optLong("id", 0),
            username = j.optString("username"),
            displayName = j.optString("displayName", j.optString("username")),
            role = j.optString("role"),
            permissions = j.optString("permissions"),
            points = j.optLong("points", 0)
        )
    }

    // ---------- 首页 ----------

    /** GET /docs/overview → { totalDocs, weekNew, members, pendingReview? } */
    suspend fun overview(): JSONObject = withContext(Dispatchers.IO) { ApiClient.get("/api/docs/overview") }

    /** GET /announcements → 公告列表 */
    suspend fun announcements(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/announcements") }

    // ---------- 文档 ----------

    /** GET /doc-shares/my → 我的空间列表 */
    suspend fun myShares(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/doc-shares/my") }

    /** GET /doc-shares/docs/all → 全部文档（跨空间，含 content） */
    suspend fun allShareDocs(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/doc-shares/docs/all")
    }

    /** GET /doc-shares/inbox/count → { count } */
    suspend fun inboxCount(): Int = withContext(Dispatchers.IO) {
        ApiClient.get("/api/doc-shares/inbox/count").optInt("count", 0)
    }

    /** GET /doc-shares/my-quota → { teamLimit, isAdmin, canCreate, ownedTeamCount }（是「团队空间数量」配额，不是存储；存储见 storage()） */
    suspend fun myQuota(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/doc-shares/my-quota")
    }

    /** POST /clip/preview { url } → { url, title, site, excerpt, content } */
    suspend fun clipPreview(url: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/clip/preview", JSONObject().put("url", url))
    }

    // ---------- 批量页（回收站/订阅/摘录/徽章/积分/排行/待整理箱） ----------

    /** GET /docs/recycle → 回收站文档 */
    suspend fun recycleList(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/docs/recycle") }

    suspend fun recycleRestore(id: Long): Unit =
        withContext(Dispatchers.IO) { ApiClient.post("/api/docs/$id/restore") }

    suspend fun recyclePurge(id: Long): Unit =
        withContext(Dispatchers.IO) { ApiClient.delete("/api/docs/$id/purge") }

    /** GET /docs/subscriptions → 我的文档订阅 */
    suspend fun subscriptions(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/docs/subscriptions")
    }

    suspend fun unsubscribe(id: Long): Unit =
        withContext(Dispatchers.IO) { ApiClient.delete("/api/docs/$id/subscribe") }

    /** GET /doc-shares/annotations/mine?limit → 我的摘录（跨文档） */
    suspend fun myAnnotations(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/doc-shares/annotations/mine?limit=100")
    }

    suspend fun deleteAnnotation(shareId: Long, docId: Long, annoId: Long): Unit =
        withContext(Dispatchers.IO) {
            ApiClient.delete("/api/doc-shares/$shareId/docs/$docId/annotations/$annoId")
        }

    /**
     * GET /badges → **JSONObject** `{ badges:[{id,name,desc,icon,color,tier,metric,threshold,current,earned,worn,progress}],
     * wornBadges:[], earned:Int, total:Int }`。
     * ⚠️ 不是数组：用 getArray 会直接抛异常（徽章页曾经永远「暂无徽章」）。`id` 是字符串（如 `first_post`）。
     */
    suspend fun badges(): JSONObject = withContext(Dispatchers.IO) { ApiClient.get("/api/badges") }

    /** POST /badges/wear { badgeId:String }：空串=全部卸下，已佩戴再传=卸下，未佩戴=佩戴（上限校验在后端），返回 {ok, wornBadges, displayBadge} */
    suspend fun wearBadge(badgeId: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/badges/wear", JSONObject().put("badgeId", badgeId))
    }

    /** GET /points/log/paged → Page { content: [{type, delta, balance, reason, createdAt}], total, earned, spent } */
    suspend fun pointsLog(page: Int, type: String = ""): JSONObject = withContext(Dispatchers.IO) {
        val qs = if (type.isBlank()) "page=$page&size=20"
        else "page=$page&size=20&type=${android.net.Uri.encode(type)}"
        ApiClient.get("/api/points/log/paged?$qs")
    }

    /** GET /points/ranking → **JSONObject** `{ top:[{rank,username,displayName,avatar,points}], total:Int, me:{rank,username,points} }` */
    suspend fun ranking(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/points/ranking")
    }

    /** GET /doc-shares/inbox/list → 待整理箱 */
    suspend fun inboxList(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/doc-shares/inbox/list")
    }

    /** POST /doc-shares/inbox/{docId}/archive { targetShareId, title } */
    suspend fun inboxArchive(docId: Long, targetShareId: Long, title: String): Unit =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/doc-shares/inbox/$docId/archive",
                JSONObject().put("targetShareId", targetShareId).put("title", title)
            )
        }

    /** DELETE /doc-shares/{sid}/docs/{did} */
    suspend fun deleteShareDoc(shareId: Long, docId: Long): Unit =
        withContext(Dispatchers.IO) { ApiClient.delete("/api/doc-shares/$shareId/docs/$docId") }

    // ---------- Wave B（课程/错题本/徽章/文件/版本/角色/内容管理/发现/统计/用户/帖子/编辑） ----------

    /** PUT /doc-shares/{sid}/docs/{did} { title, content }（原生编辑保存，后写赢） */
    suspend fun updateShareDoc(shareId: Long, docId: Long, title: String, content: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("title", title)
            if (content != null) body.put("content", content)
            ApiClient.put("/api/doc-shares/$shareId/docs/$docId", body)
        }

    /** PUT /doc-shares/{sid}/docs/{did} { title }（仅重命名，不破坏正文与协同态） */
    suspend fun renameShareDoc(shareId: Long, docId: Long, title: String): JSONObject =
        updateShareDoc(shareId, docId, title, null)

    /** GET /doc-templates → 文档模板列表 */
    suspend fun docTemplates(): JSONArray =
        withContext(Dispatchers.IO) { ApiClient.getArray("/api/doc-templates") }

    /** GET /doc-shares/trash → 空间回收站（管理员看全部，普通用户看自己创建的） */
    suspend fun listShareTrash(): JSONArray =
        withContext(Dispatchers.IO) { ApiClient.getArray("/api/doc-shares/trash") }

    /** POST /doc-shares/{id}/restore → 从回收站恢复空间 */
    suspend fun restoreShareSpace(shareId: Long): JSONObject =
        withContext(Dispatchers.IO) { ApiClient.post("/api/doc-shares/$shareId/restore") }

    /** GET /doc-shares/{id} → 单个空间详情（含 status / myPermission / 安全属性） */
    suspend fun getShare(shareId: Long): JSONObject =
        withContext(Dispatchers.IO) { ApiClient.get("/api/doc-shares/$shareId") }

    /** GET /courses → 课程列表 */
    suspend fun courses(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/courses") }

    /** GET /courses/{id} → 课程详情（含 chapters） */
    suspend fun courseDetail(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/courses/$id")
    }

    /** POST /courses/{cid}/chapters/{chid}/finish → 标记章节完成 */
    suspend fun finishChapter(courseId: Long, chapterId: Long): Unit =
        withContext(Dispatchers.IO) { ApiClient.post("/api/courses/$courseId/chapters/$chapterId/finish") }

    /** GET /exams/practice/wrong → 错题本（含答案与解析） */
    suspend fun wrongBook(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/exams/practice/wrong")
    }

    /** DELETE /exams/practice/wrong/{qid} → 标记已掌握（移除错题记录） */
    suspend fun clearWrong(qid: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/exams/practice/wrong/$qid")
    }

    /** GET /exams/practice/stats → {total, correct, rate, wrong} */
    suspend fun practiceStats(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/exams/practice/stats")
    }

    // ---------- 软件库（用户端 + 管理端 SOFTWARE_MANAGE） ----------

    /** GET /software?category&platform&keyword → [{id,name,summary,description,category,platform,versionName,fileSize,iconUrl,downloadCount,...}] */
    suspend fun softwareList(category: String? = null, platform: String? = null, keyword: String = ""): JSONArray =
        withContext(Dispatchers.IO) {
            val sb = StringBuilder("/api/software?")
            if (!category.isNullOrBlank()) sb.append("category=").append(java.net.URLEncoder.encode(category, "UTF-8")).append("&")
            if (!platform.isNullOrBlank()) sb.append("platform=").append(platform).append("&")
            if (keyword.isNotBlank()) sb.append("keyword=").append(java.net.URLEncoder.encode(keyword, "UTF-8"))
            ApiClient.getArray(sb.toString())
        }

    suspend fun softwareDetail(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/software/$id")
    }

    /** GET /admin/software?page&size&keyword → Page {content, totalElements} */
    suspend fun adminSoftwarePage(page: Int = 0, size: Int = 20, keyword: String = ""): JSONObject =
        withContext(Dispatchers.IO) {
            val kw = if (keyword.isBlank()) "" else "&keyword=" + java.net.URLEncoder.encode(keyword, "UTF-8")
            ApiClient.get("/api/admin/software?page=$page&size=$size$kw")
        }

    /** POST/PUT /admin/software：id>0 为更新 */
    suspend fun adminSaveSoftware(id: Long?, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        if (id != null && id > 0) ApiClient.put("/api/admin/software/$id", body)
        else ApiClient.post("/api/admin/software", body)
    }

    suspend fun adminToggleSoftware(id: Long, enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/software/$id/toggle", JSONObject().put("enabled", enabled))
    }

    suspend fun adminDeleteSoftware(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/software/$id")
    }

    /** GET /files/mine → 我的文件（文件中心） */
    suspend fun myFiles(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/files/mine") }

    /** GET /doc-shares/{sid}/docs/{did}/versions → 版本历史（倒序） */
    suspend fun docVersions(shareId: Long, docId: Long): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/doc-shares/$shareId/docs/$docId/versions")
    }

    /** POST .../versions/{vid}/restore */
    suspend fun restoreDocVersion(shareId: Long, docId: Long, vid: Long): Unit =
        withContext(Dispatchers.IO) {
            ApiClient.post("/api/doc-shares/$shareId/docs/$docId/versions/$vid/restore")
        }

    /** GET /admin/roles → 角色列表 */
    suspend fun adminRoles(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/admin/roles") }

    /** GET /admin/roles/members → {roleId: 人数}（角色卡片显示占用人数） */
    suspend fun adminRoleMemberCounts(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/roles/members")
    }

    /** POST /admin/roles {name,code,description,permissions(逗号分隔),sortOrder} */
    suspend fun adminCreateRole(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/roles", body)
    }

    /** PUT /admin/roles/{id}：内置角色后端会拒绝修改 */
    suspend fun adminUpdateRole(id: Long, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.put("/api/admin/roles/$id", body)
    }

    /** DELETE /admin/roles/{id}：内置角色/仍被用户使用的角色后端会拒绝 */
    suspend fun adminDeleteRole(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/roles/$id")
    }

    // ---------- 团队空间成员（仅 OWNER/ADMIN 可增删改，后端二次校验）----------

    /** GET /doc-shares/{sid}/members → 成员列表（不含所有者行；权限 READ/WRITE/ADMIN） */
    suspend fun shareMembers(shareId: Long): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/doc-shares/$shareId/members")
    }

    /** POST /doc-shares/{sid}/members {userId, permission} */
    suspend fun addShareMember(shareId: Long, userId: Long, permission: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/doc-shares/$shareId/members",
                JSONObject().put("userId", userId).put("permission", permission)
            )
        }

    /** PUT /doc-shares/{sid}/members/{userId} {permission} */
    suspend fun updateShareMember(shareId: Long, userId: Long, permission: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.put(
                "/api/doc-shares/$shareId/members/$userId",
                JSONObject().put("permission", permission)
            )
        }

    /** DELETE /doc-shares/{sid}/members/{userId} */
    suspend fun removeShareMember(shareId: Long, userId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/doc-shares/$shareId/members/$userId")
    }

    /** GET /doc-shares/users?keyword= → 可邀请用户（启用账号，最多 20 个） */
    suspend fun shareInviteUsers(keyword: String): JSONArray = withContext(Dispatchers.IO) {
        val kw = java.net.URLEncoder.encode(keyword, "UTF-8")
        ApiClient.getArray("/api/doc-shares/users?keyword=$kw")
    }

    // ---------- 共享文档外部分享链接（Web 端 /s/{token} 免登录只读）----------

    /** GET /doc-shares/{sid}/docs/{docId}/public-link → {enabled,token,hasPassword,expireAt,noCopy,views} */
    suspend fun shareLinkInfo(shareId: Long, docId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/doc-shares/$shareId/docs/$docId/public-link")
    }

    /**
     * 生成 / 更新：POST …/public-link {password?, expireDays?, noCopy}。
     * password 空 = 无密码；expireDays 0 = 永久。
     */
    suspend fun saveShareLink(
        shareId: Long,
        docId: Long,
        password: String?,
        expireDays: Int,
        noCopy: Boolean
    ): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post(
            "/api/doc-shares/$shareId/docs/$docId/public-link",
            JSONObject()
                .put("password", if (password.isNullOrBlank()) JSONObject.NULL else password)
                .put("expireDays", expireDays.coerceAtLeast(0))
                .put("noCopy", noCopy)
        )
    }

    /** 撤销：DELETE …/public-link（历史链接立即 404） */
    suspend fun revokeShareLink(shareId: Long, docId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/doc-shares/$shareId/docs/$docId/public-link")
    }

    // ---------- 文档级成员权限（单篇覆盖空间权限）----------

    /**
     * GET …/docs/{docId}/members → [{userId,username,displayName,avatar,spacePermission,permission,override}]
     * `spacePermission` 为 null 表示该用户已不在空间里（历史覆盖）；`override=true` 表示本篇单独设置。
     */
    suspend fun docMembers(shareId: Long, docId: Long): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/doc-shares/$shareId/docs/$docId/members")
    }

    /**
     * PUT …/members/{userId} {permission} → {ok, cleared}。
     * 传与空间权限相同的值 = 清除单篇设置（cleared=true，回退继承）。
     */
    suspend fun setDocMember(shareId: Long, docId: Long, userId: Long, permission: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.put(
                "/api/doc-shares/$shareId/docs/$docId/members/$userId",
                JSONObject().put("permission", permission)
            )
        }

    /** DELETE …/members/{userId} → 恢复继承空间权限 */
    suspend fun clearDocMember(shareId: Long, docId: Long, userId: Long): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.delete("/api/doc-shares/$shareId/docs/$docId/members/$userId")
        }

    // ---------- 文档整理：标签 / 移动到其他空间 ----------

    /** PUT …/docs/{docId}/tags {tags:[…]} → 更新后的文档（库里 tags 是逗号分隔字符串） */
    suspend fun updateDocTags(shareId: Long, docId: Long, tags: List<String>): JSONObject =
        withContext(Dispatchers.IO) {
            val arr = org.json.JSONArray()
            tags.forEach { arr.put(it) }
            ApiClient.put(
                "/api/doc-shares/$shareId/docs/$docId/tags",
                JSONObject().put("tags", arr)
            )
        }

    /**
     * POST /doc-shares/docs/batch-tags {docs:[{shareId,docId}], add:[], remove:[]} → {ok, skipped:[原因]}。
     * 「全部文档」多选改标签用；每篇都要带**真实 shareId**（跨空间列表里没有虚拟 spaceId 这一说，
     * 但 `id` 与 `shareId` 是两个字段，别拿 id 当 shareId）。无写权限/已删的逐篇跳过，不整批回滚。
     */
    suspend fun batchDocTags(items: List<Pair<Long, Long>>, add: List<String>, remove: List<String>): JSONObject =
        withContext(Dispatchers.IO) {
            val docs = org.json.JSONArray()
            items.forEach { (sid, did) ->
                docs.put(JSONObject().put("shareId", sid).put("docId", did))
            }
            val addArr = org.json.JSONArray().also { a -> add.forEach { a.put(it) } }
            val rmArr = org.json.JSONArray().also { a -> remove.forEach { a.put(it) } }
            ApiClient.post(
                "/api/doc-shares/docs/batch-tags",
                JSONObject().put("docs", docs).put("add", addArr).put("remove", rmArr)
            )
        }

    /**
     * GET /doc-shares/export → 把 zip 写进 [file]（需 DOC_EXPORT）。
     * 内容形如 `空间id-空间名/文档标题.html`；无权限时抛 ApiError，message 是后端中文原话。
     */
    suspend fun exportShareDocs(file: java.io.File): java.io.File = withContext(Dispatchers.IO) {
        ApiClient.download("/api/doc-shares/export", file)
    }

    /** POST …/docs/{docId}/move {targetShareId} → 移动后的文档（需管理员或文档所有者，目标空间要可写） */
    suspend fun moveShareDoc(shareId: Long, docId: Long, targetShareId: Long): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/doc-shares/$shareId/docs/$docId/move",
                JSONObject().put("targetShareId", targetShareId)
            )
        }

    /** PUT /api/doc-shares/{id}/security → 空间管理员配置空间安全属性（对空间内全部现有与新建文档生效） */
    suspend fun updateSpaceSecurity(
        shareId: Long,
        noCopy: Boolean,
        noCapture: Boolean,
        watermark: Boolean,
        noExport: Boolean,
    ): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.put(
            "/api/doc-shares/$shareId/security",
            JSONObject()
                .put("noCopy", noCopy)
                .put("noCapture", noCapture)
                .put("watermark", watermark)
                .put("noExport", noExport)
        )
    }

    /** PUT …/docs/{docId}/security → 管理员配置文档安全属性（禁止复制/防截屏/水印/禁止导出） */
    suspend fun updateDocSecurity(
        shareId: Long,
        docId: Long,
        noCopy: Boolean,
        noCapture: Boolean,
        watermark: Boolean,
        noExport: Boolean,
    ): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.put(
            "/api/doc-shares/$shareId/docs/$docId/security",
            JSONObject()
                .put("noCopy", noCopy)
                .put("noCapture", noCapture)
                .put("watermark", watermark)
                .put("noExport", noExport)
        )
    }

    /** GET …/docs/{docId}/export/office?format=docx|xlsx → 下载为标准 Office/WPS 文件到本地 */
    suspend fun exportShareDocOffice(
        shareId: Long,
        docId: Long,
        format: String,
        destFile: java.io.File,
    ): java.io.File = withContext(Dispatchers.IO) {
        ApiClient.download("/api/doc-shares/$shareId/docs/$docId/export/office?format=$format", destFile)
    }

    /** POST /api/doc-shares/{sid}/docs/import → 从本地 Office / WPS / Markdown / PDF 文件导入为新共享文档 */
    suspend fun importShareDoc(shareId: Long, file: java.io.File, mime: String): JSONObject =
        withContext(Dispatchers.IO) {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
                .build()
            ApiClient.postBody("/api/doc-shares/$shareId/docs/import", body)
        }

    /**
     * GET …/docs/{docId}/links → `{out:[{title,resolved,shareId,docId,spaceName}], back:[…]}`。
     * `out` 是本文 `[[标题]]` 引用的，`back` 是引用本文的；`resolved=false` 表示标题没对上任何可读文档。
     */
    suspend fun docLinks(shareId: Long, docId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/doc-shares/$shareId/docs/$docId/links")
    }

    /**
     * GET /doc-shares/{sid}/storage → `{used, capacity, hasCapacity, ownerQuota, ownerUsed}`。
     * `capacity` 为 null 表示不限；团队空间的文档算**所有者**的个人存储（ownerUsed/ownerQuota）。
     */
    suspend fun spaceStorage(shareId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/doc-shares/$shareId/storage")
    }

    // ---------- 空间设置：改名 / 改描述 / 删除 ----------

    /** PUT /doc-shares/{id} {name, description, status?} → 更新后的空间（需 OWNER/ADMIN；容量不在这里改） */
    suspend fun updateShareSpace(shareId: Long, name: String, description: String, status: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("name", name).put("description", description)
            if (!status.isNullOrEmpty()) body.put("status", status)
            ApiClient.put("/api/doc-shares/$shareId", body)
        }

    /**
     * DELETE /doc-shares/{id} → {ok:true}（仅所有者或系统管理员）。
     * 后端会连带删除该空间全部文档、历史版本、成员与文档级权限，不可恢复。
     */
    suspend fun deleteShareSpace(shareId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/doc-shares/$shareId")
    }

    /**
     * POST /doc-shares {name, description, type:"TEAM"} → 新空间。需 SHARE_CREATE；
     * 非系统管理员团队空间已达上限（2 个）时 403，此时应改走 [submitShareCreateRequest]。
     */
    suspend fun createShareSpace(name: String, description: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/doc-shares",
                JSONObject()
                    .put("name", name)
                    .put("description", description)
                    .put("type", "TEAM")
            )
        }

    // ---------- 空间扩容申请 ----------

    /** GET …/{sid}/capacity-requests → 该空间全部申请（倒序，含已处理与驳回理由） */
    suspend fun shareCapacityRequests(shareId: Long): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/doc-shares/$shareId/capacity-requests")
    }

    /**
     * POST …/{sid}/capacity-requests {requestedCapacity, reason}（需空间管理员 OWNER/ADMIN）。
     * `capacity=0` 表示申请「不限」；通过后服务端会把空间上限调到该值。
     */
    suspend fun requestShareCapacity(shareId: Long, capacity: Long, reason: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/doc-shares/$shareId/capacity-requests",
                JSONObject().put("requestedCapacity", capacity).put("reason", reason)
            )
        }

    /**
     * POST /doc-shares/create-requests {requestedName, requestedDescription, reason}
     * → 团队空间创建申请（管理员审批通过后自动建空间）。与直接创建一样需要 SHARE_CREATE。
     */
    suspend fun submitShareCreateRequest(name: String, description: String, reason: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/doc-shares/create-requests",
                JSONObject()
                    .put("requestedName", name)
                    .put("requestedDescription", description)
                    .put("reason", reason)
            )
        }

    // ---------- 后台：空间创建 / 扩容申请审批（仅完全管理员）----------

    /** GET /admin/doc-shares/create-requests → 待审的团队空间创建申请（list） */
    suspend fun adminSpaceCreateRequests(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/doc-shares/create-requests")
    }

    /** GET /admin/doc-shares/capacity-requests → 待审的空间扩容申请（list） */
    suspend fun adminSpaceCapacityRequests(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/doc-shares/capacity-requests")
    }

    /** POST …/create-requests/{id}/approve → 通过（服务端自动建空间） */
    suspend fun approveSpaceCreate(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/doc-shares/create-requests/$id/approve")
    }

    /** POST …/create-requests/{id}/reject {comment} → 驳回（理由必填） */
    suspend fun rejectSpaceCreate(id: Long, comment: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/doc-shares/create-requests/$id/reject", JSONObject().put("comment", comment))
    }

    /** POST …/capacity-requests/{id}/approve → 通过（服务端自动调容量） */
    suspend fun approveSpaceCapacity(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/doc-shares/capacity-requests/$id/approve")
    }

    /** POST …/capacity-requests/{id}/reject {comment} */
    suspend fun rejectSpaceCapacity(id: Long, comment: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/doc-shares/capacity-requests/$id/reject", JSONObject().put("comment", comment))
    }

    /**
     * GET /admin/docs?page&size&keyword → Spring Page {content:[…]}
     * 注意：后端返回的是分页体（JSONObject），直接按数组解析必抛异常（旧实现内容管理页永远空）。
     */
    suspend fun adminDocs(page: Int = 0, size: Int = 50, keyword: String = ""): JSONArray =
        withContext(Dispatchers.IO) {
            val kw = if (keyword.isBlank()) "" else
                "&keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}"
            ApiClient.get("/api/admin/docs?page=$page&size=$size$kw").optJSONArray("content") ?: JSONArray()
        }

    /** POST /admin/docs/{id}/block|unblock → 封禁/解封 */
    suspend fun adminSetDocBlocked(id: Long, blocked: Boolean): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/docs/$id/" + if (blocked) "block" else "unblock")
    }

    /** DELETE /admin/docs/{id} → 移入回收站（可恢复） */
    suspend fun adminDeleteDoc(id: Long): Unit =
        withContext(Dispatchers.IO) { ApiClient.delete("/api/admin/docs/$id") }

    /** GET /admin/docs/recycle → 回收站文章（含已删除） */
    suspend fun adminRecycleDocs(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/docs/recycle")
    }

    /** POST /admin/docs/{id}/restore → 从回收站恢复 */
    suspend fun adminRestoreDoc(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/docs/$id/restore")
    }

    /** DELETE /admin/docs/{id}/purge → 彻底删除（不可恢复） */
    suspend fun adminPurgeDoc(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/docs/$id/purge")
    }

    /** GET /admin/stats → 看板聚合（docTotal/userTotal/trendLabels/topDocs/topUsers/activities…） */
    suspend fun adminStats(): JSONObject = withContext(Dispatchers.IO) { ApiClient.get("/api/admin/stats") }

    /** GET /admin/audit → Page<AuditLog> */
    suspend fun adminAudit(page: Int = 0, size: Int = 50): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/audit?page=$page&size=$size").optJSONArray("content") ?: JSONArray()
    }

    /** GET /admin/login-logs → Page<LoginLog> */
    suspend fun adminLoginLogs(page: Int = 0, size: Int = 50): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/login-logs?page=$page&size=$size").optJSONArray("content") ?: JSONArray()
    }

    /** GET /admin/reports?status= → {items:[…], pending:N}（后端不是标准 Page，键名是 items） */
    suspend fun adminReports(status: String? = null, page: Int = 0, size: Int = 50): JSONObject =
        withContext(Dispatchers.IO) {
            val q = if (status.isNullOrBlank()) "" else "&status=${status.uppercase()}"
            ApiClient.get("/api/admin/reports?page=$page&size=$size$q")
        }

    /**
     * PUT /admin/reports/{id} {status:HANDLED|REJECTED, note, action} → 处理举报。
     * action=NONE 仅记录；action=DELETE_CONTENT 会按目标类型处置（POST → 文章置 BLOCKED 下架）。
     */
    suspend fun adminHandleReport(
        id: Long,
        status: String,
        note: String,
        action: String = "NONE",
    ): Unit = withContext(Dispatchers.IO) {
        ApiClient.put(
            "/api/admin/reports/$id",
            JSONObject().put("status", status).put("note", note).put("action", action.uppercase()),
        )
    }

    /** GET /admin/banned-words/libraries → 词库列表 [{id,name,description,enabled,count}] */
    suspend fun bannedLibraries(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/banned-words/libraries")
    }

    /** POST /admin/banned-words/libraries {name,description} */
    suspend fun createBannedLibrary(name: String, description: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.post(
            "/api/admin/banned-words/libraries",
            JSONObject().put("name", name).put("description", description),
        )
    }

    /** PUT /admin/banned-words/libraries/{id} {enabled} → 启用/停用词库 */
    suspend fun setBannedLibraryEnabled(id: Long, enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        ApiClient.put("/api/admin/banned-words/libraries/$id", JSONObject().put("enabled", enabled))
    }

    /** GET /admin/banned-words?libraryId&page&size → {content:[…],total} */
    suspend fun bannedWords(libraryId: Long? = null, page: Int = 0, size: Int = 100): JSONArray =
        withContext(Dispatchers.IO) {
            val q = if (libraryId == null) "" else "&libraryId=$libraryId"
            ApiClient.get("/api/admin/banned-words?page=$page&size=$size$q").optJSONArray("content") ?: JSONArray()
        }

    /**
     * POST /admin/banned-words {libraryId, words} → 批量加词。
     * ⚠️ 后端 `words` 收的是**换行分隔的字符串**（`(String) body.get("words")` 后按 \r\n 切分），
     * 传 JSON 数组会在后端强转失败，这里必须拼成多行文本。
     */
    suspend fun addBannedWords(libraryId: Long, words: List<String>): JSONObject = withContext(Dispatchers.IO) {
        val text = words.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        ApiClient.post("/api/admin/banned-words", JSONObject().put("libraryId", libraryId).put("words", text))
    }

    /** DELETE /admin/banned-words/{id} */
    suspend fun deleteBannedWord(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/banned-words/$id")
    }

    /** GET /categories → 分类树（公开接口，节点含 children/sortOrder） */
    suspend fun categories(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/categories") }

    /** POST /admin/categories {name,parentId} */
    suspend fun createCategory(name: String, parentId: Long?): Unit = withContext(Dispatchers.IO) {
        ApiClient.post(
            "/api/admin/categories",
            JSONObject().put("name", name).put("parentId", parentId ?: JSONObject.NULL),
        )
    }

    /** DELETE /admin/categories/{id}（有子分类或仍被文章引用时后端拒绝） */
    suspend fun deleteCategory(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/categories/$id")
    }

    /** GET /tags → 标签（含文章计数） */
    suspend fun tags(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/tags") }

    /** POST /admin/tags {name} */
    suspend fun createTag(name: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/tags", JSONObject().put("name", name))
    }

    /** DELETE /admin/tags/{id} */
    suspend fun deleteTag(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/tags/$id")
    }

    /**
     * GET /docs → **Spring Page** `{content:[…]}`（不是数组；用 getArray 会抛异常，发现页曾经永远空）。
     * 这里取一页并拍平成数组，可选 `sort=hot` 按浏览量排序。
     */
    suspend fun articles(page: Int = 0, size: Int = 50, sort: String? = null): JSONArray = withContext(Dispatchers.IO) {
        val sortParam = if (!sort.isNullOrBlank()) "&sort=${java.net.URLEncoder.encode(sort, "UTF-8")}" else ""
        ApiClient.get("/api/docs?page=$page&size=$size$sortParam").optJSONArray("content") ?: JSONArray()
    }

    // ---------- 我的文章（作者视角）----------

    /** GET /docs/mine → 我写的文章（含草稿 / 待审 / 已发布 / 已封禁） */
    suspend fun myDocs(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/docs/mine") }

    /** POST /docs/{id}/submit → 草稿提交审核（普通用户不能自发布，统一转待审核） */
    suspend fun submitDocReview(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/docs/$id/submit")
    }

    /** POST /docs/{id}/withdraw → 撤回审核（待审核 → 草稿，审核前可拉回） */
    suspend fun withdrawDocReview(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/docs/$id/withdraw")
    }

    /** DELETE /docs/{id} → 作者删除自己的文章（与后台 admin 删除不是同一路径） */
    suspend fun deleteMyDoc(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/docs/$id")
    }

    /** GET /docs/{id} → 文章详情（帖子页） */
    suspend fun articleDetail(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/docs/$id")
    }

    /** GET /docs/{id}/comments → 评论列表 */
    suspend fun articleComments(id: Long): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/docs/$id/comments")
    }

    /** GET /api/docs/{id}/related?limit= → 相关文档（同分类 + 标签重叠，公开接口，按相关度排序） */
    suspend fun relatedDocs(id: Long, limit: Int = 6): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/docs/$id/related?limit=$limit")
    }

    // ---------- 互动（点赞 / 收藏 / 订阅 / 评论点赞）----------
    // 只对已发布内容开放：后端对 PENDING/BLOCKED 返回 403「内容尚未发布」，文案直接透出。

    /** POST /api/likes/{id} → (是否已赞, 当前点赞数) */
    suspend fun toggleLike(id: Long): Pair<Boolean, Int> = withContext(Dispatchers.IO) {
        val o = ApiClient.post("/api/likes/$id")
        o.optBoolean("liked") to o.optInt("likes")
    }

    /** GET /api/likes/mine/ids → 我点过赞的文章 id 集合 */
    suspend fun myLikeIds(): Set<Long> = withContext(Dispatchers.IO) {
        val a = ApiClient.getArray("/api/likes/mine/ids")
        (0 until a.length()).map { a.optLong(it) }.filter { it > 0 }.toSet()
    }

    /** POST /api/favorites/{id} → 切换收藏，返回是否已收藏 */
    suspend fun toggleFavorite(id: Long): Boolean = withContext(Dispatchers.IO) {
        ApiClient.post("/api/favorites/$id").optBoolean("favorited")
    }

    /** GET /api/favorites/mine/ids → 我收藏的文章 id 集合（判断某篇是否已收藏，避免拉全量列表） */
    suspend fun myFavoriteIds(): Set<Long> = withContext(Dispatchers.IO) {
        val a = ApiClient.getArray("/api/favorites/mine/ids")
        (0 until a.length()).map { a.optLong(it) }.filter { it > 0 }.toSet()
    }

    /** GET /api/favorites/mine → 我收藏的文章（仅已发布，按收藏时间倒序；Document 数组） */
    suspend fun myFavoriteDocs(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/favorites/mine")
    }

    /** GET /api/docs/{id}/subscribed → (是否已订阅, 订阅人数)；未登录也返回 false */
    suspend fun docSubscription(id: Long): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        val o = ApiClient.get("/api/docs/$id/subscribed")
        o.optBoolean("subscribed") to o.optLong("count")
    }

    /** POST|DELETE /api/docs/{id}/subscribe → 切换订阅，返回最新 (状态, 人数) */
    suspend fun setDocSubscribed(id: Long, on: Boolean): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        val o = if (on) ApiClient.post("/api/docs/$id/subscribe") else ApiClient.delete("/api/docs/$id/subscribe")
        o.optBoolean("subscribed") to o.optLong("count")
    }

    /** POST /api/comments/{id}/like → 评论点赞 (是否已赞, 当前赞数) */
    suspend fun toggleCommentLike(commentId: Long): Pair<Boolean, Int> = withContext(Dispatchers.IO) {
        val o = ApiClient.post("/api/comments/$commentId/like")
        o.optBoolean("liked") to o.optInt("likes")
    }

    /** DELETE /api/comments/{id} → 删除评论（普通用户只能删自己的，管理员可删任意） */
    suspend fun deleteComment(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/comments/$id")
    }

    /**
     * POST /api/reports {targetType,targetId,reason,detail} → 举报内容。
     * targetType：DOC / POST / COMMENT / DM / USER / FEEDBACK；reason 必填（≤120 字），detail 选填（≤2000 字）。
     * 后端限同一人对同一对象 10 分钟内只提交一次。
     */
    suspend fun reportContent(
        targetType: String,
        targetId: Long,
        reason: String,
        detail: String = "",
    ): Unit = withContext(Dispatchers.IO) {
        ApiClient.post(
            "/api/reports",
            JSONObject()
                .put("targetType", targetType.uppercase())
                .put("targetId", targetId)
                .put("reason", reason)
                .put("detail", detail),
        )
    }

    /** GET /api/comments/my-likes → 我点过赞的评论 id 集合 */
    suspend fun myCommentLikeIds(): Set<Long> = withContext(Dispatchers.IO) {
        val a = ApiClient.getArray("/api/comments/my-likes")
        (0 until a.length()).map { a.optLong(it) }.filter { it > 0 }.toSet()
    }

    /** POST /docs/{id}/comments { content } */
    suspend fun postComment(id: Long, content: String, parentId: Long? = null): Unit =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("content", content)
            if (parentId != null) body.put("parentId", parentId)
            ApiClient.post("/api/docs/$id/comments", body)
        }

    // ---------- 邮箱（/api/mail，服务端已按用户隔离）----------

    /** GET /mail/accounts → [{id,provider,email(已掩码),authType,status,lastError,lastSyncAt,lastUid,signature}] */
    suspend fun mailAccounts(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/mail/accounts")
    }

    /** GET /mail/providers → [{id,name,authType,emailHint,imapHost,imapPort,smtpHost,smtpPort}] */
    suspend fun mailProviders(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/mail/providers")
    }

    /** POST /mail/accounts/code {provider,email,code} → 授权码绑定（后端会真连 IMAP 验证，失败直接拒绝） */
    suspend fun mailBindCode(provider: String, email: String, code: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/mail/accounts/code",
                JSONObject().put("provider", provider).put("email", email).put("code", code)
            )
        }

    /** GET /mail/messages?accountId&folder&q&page&size → **对象** {items:[…],total,page,size}（不是数组） */
    suspend fun mailMessages(
        accountId: Long? = null,
        folder: String = "INBOX",
        q: String = "",
        page: Int = 0,
        size: Int = 30
    ): JSONObject = withContext(Dispatchers.IO) {
        val aq = if (accountId == null || accountId <= 0) "" else "&accountId=$accountId"
        val qq = if (q.isBlank()) "" else "&q=" + java.net.URLEncoder.encode(q, "UTF-8")
        ApiClient.get("/api/mail/messages?folder=$folder&page=$page&size=$size$aq$qq")
    }

    /** GET /mail/messages/{id} → 列表项字段 + textBody/htmlBody/toAddrs/messageId */
    suspend fun mailMessage(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/mail/messages/$id")
    }

    /** POST /mail/messages/{id}/read?read= → 本地已读（并尽力回写 IMAP，失败不影响本地） */
    suspend fun mailMarkRead(id: Long, read: Boolean = true): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/mail/messages/$id/read?read=$read")
    }

    /** DELETE /mail/messages/{id} → 本地删除（并尽力在服务器删除） */
    suspend fun mailDelete(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/mail/messages/$id")
    }

    /** POST /mail/accounts/{id}/sync → 手动同步，返回 {ok,added} */
    suspend fun mailSync(accountId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/mail/accounts/$accountId/sync")
    }

    /** GET /mail/contacts?q= → 历史收件人（补全用） */
    suspend fun mailContacts(q: String = ""): JSONArray = withContext(Dispatchers.IO) {
        val qq = if (q.isBlank()) "" else "?q=" + java.net.URLEncoder.encode(q, "UTF-8")
        ApiClient.getArray("/api/mail/contacts$qq")
    }

    /** PUT /mail/accounts/{id}/signature {signature} → 保存账号签名（≤2000 字，服务端截断） */
    suspend fun mailSaveSignature(accountId: Long, signature: String): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.put("/api/mail/accounts/$accountId/signature", JSONObject().put("signature", signature))
        }

    /**
     * POST /mail/send {accountId,to[],cc[],subject,body,html?,inReplyTo?,references?,attachments[]} → {ok,id}
     * 服务端真投递；失败不会本地留档。⚠️ 后端 `/send` 正在由其他人提交，未升级时是 404/405。
     */
    suspend fun mailSend(
        accountId: Long,
        to: List<String>,
        subject: String,
        body: String,
        cc: List<String> = emptyList(),
        inReplyTo: String? = null,
        references: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val j = JSONObject().put("accountId", accountId).put("subject", subject).put("body", body)
        j.put("to", JSONArray().apply { to.forEach { put(it) } })
        j.put("cc", JSONArray().apply { cc.forEach { put(it) } })
        if (!inReplyTo.isNullOrBlank()) j.put("inReplyTo", inReplyTo)
        if (!references.isNullOrBlank()) j.put("references", references)
        ApiClient.post("/api/mail/send", j)
    }

    /** POST /mail/drafts {accountId,to,subject,body,id?} → 草稿（folder=DRAFT，不投递） */
    suspend fun mailSaveDraft(accountId: Long, to: String, subject: String, body: String, id: Long? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val j = JSONObject().put("accountId", accountId)
                .put("to", to).put("subject", subject).put("body", body)
            if (id != null && id > 0) j.put("id", id)
            ApiClient.post("/api/mail/drafts", j)
        }

    /** GET /users/{id}/card → 用户名片 */
    suspend fun userCard(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/users/$id/card")
    }

    /** GET /users/{id}/articles?page → **Spring Page** `{content:[…]}`（不是数组，用 getArray 会抛异常） */
    suspend fun userArticles(id: Long, page: Int = 0, size: Int = 20): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.get("/api/users/$id/articles?page=$page&size=$size").optJSONArray("content") ?: JSONArray()
    }

    /** POST/DELETE /users/{id}/follow */
    suspend fun followUser(id: Long, follow: Boolean): Unit = withContext(Dispatchers.IO) {
        if (follow) ApiClient.post("/api/users/$id/follow")
        else ApiClient.delete("/api/users/$id/follow")
    }

    /** GET /users/{id}/following?page&size → 公开关注列表 */
    suspend fun userFollowing(id: Long, page: Int = 0, size: Int = 50): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/users/$id/following?page=$page&size=$size")
    }

    /** GET /users/{id}/followers?page&size → 公开粉丝列表 */
    suspend fun userFollowers(id: Long, page: Int = 0, size: Int = 50): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/users/$id/followers?page=$page&size=$size")
    }

    /** GET /badges/users/{id} → 指定用户已获得的徽章列表 */
    suspend fun userBadges(id: Long): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/badges/users/$id")
    }

    /** GET /doc-shares/storage → { used, quota } */
    suspend fun storage(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/doc-shares/storage")
    }

    /** GET /doc-shares/{id}/docs → 空间内文档列表 */
    suspend fun shareDocs(shareId: Long): JSONArray =
        withContext(Dispatchers.IO) { ApiClient.getArray("/api/doc-shares/$shareId/docs") }

    // ---------- 通知 ----------

    /** GET /notifications → 我的通知（倒序） */
    suspend fun notifications(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/notifications") }

    /** POST /notifications/{id}/read → 标记已读 */
    suspend fun markNotificationRead(id: Long): Unit =
        withContext(Dispatchers.IO) { ApiClient.post("/api/notifications/$id/read") }

    /** POST /notifications/read-all → 全部标已读 */
    suspend fun markAllNotificationsRead(): Unit =
        withContext(Dispatchers.IO) { ApiClient.post("/api/notifications/read-all") }

    /** DELETE /notifications/{id} → 删除单条（只影响自己那条） */
    suspend fun deleteNotification(id: Long): Unit =
        withContext(Dispatchers.IO) {
            ApiClient.delete("/api/notifications/$id")
        }

    /** GET /notifications/unread → { count } */
    suspend fun unreadCount(): Int = withContext(Dispatchers.IO) {
        ApiClient.get("/api/notifications/unread").optInt("count", 0)
    }

    // ---------- 私信（DM）----------
    // 会话列表按 peer 聚合；消息按 id 游标分页（beforeId 向上翻）。发送返回带 quota 的消息体，
    // 未互关时有条数限制（remaining=-1 表示不限）。

    /** GET /dm/conversations?archived= → [{peerId,name,avatar,lastMessage,lastFromMe,lastAt,unread,allowDm}] */
    suspend fun dmConversations(archived: Boolean = false): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/dm/conversations?archived=$archived")
    }

    /** GET /dm/messages?peerId&beforeId&size → 升序消息 [{id,fromId,kind,content,createdAt,read,reply*}] */
    suspend fun dmHistory(peerId: Long, beforeId: Long? = null, size: Int = 30): JSONArray =
        withContext(Dispatchers.IO) {
            val q = if (beforeId == null) "" else "&beforeId=$beforeId"
            ApiClient.getArray("/api/dm/messages?peerId=$peerId&size=$size$q")
        }

    /** POST /dm/messages {toId,content,kind,replyId?} → 新消息（含 quota） */
    suspend fun dmSend(toId: Long, content: String, kind: String = "TEXT", replyId: Long? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("toId", toId).put("content", content).put("kind", kind)
            if (replyId != null && replyId > 0L) body.put("replyId", replyId)
            ApiClient.post("/api/dm/messages", body)
        }

    /** POST /dm/read {peerId} → 该会话标记已读，返回处理条数 */
    suspend fun dmMarkRead(peerId: Long): Int = withContext(Dispatchers.IO) {
        ApiClient.post("/api/dm/read", JSONObject().put("peerId", peerId)).optInt("read", 0)
    }

    /** POST /dm/attachment (multipart file) → {ok,ref:"dm:<name>"}：私信图片先上传拿引用，再随消息发送 */
    suspend fun dmUploadAttachment(file: java.io.File, mime: String): JSONObject = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
            .build()
        ApiClient.postBody("/api/dm/attachment", body)
    }

    /** GET /dm/attachment?key=<dm:...> → 图片字节（后端校验当前用户是该消息的发送方/接收方） */
    suspend fun dmAttachment(ref: String): ByteArray = withContext(Dispatchers.IO) {
        ApiClient.getBytes("/api/dm/attachment?key=" + java.net.URLEncoder.encode(ref, "UTF-8"))
    }

    /** GET /dm/unread → 私信总未读 */
    suspend fun dmUnread(): Int = withContext(Dispatchers.IO) {
        ApiClient.get("/api/dm/unread").optInt("unread", 0)
    }

    /** POST /dm/conversations/{peerId}/archive {archived} → 归档/取消归档（参数名是 peerId，不是 toId） */
    suspend fun dmArchive(peerId: Long, archived: Boolean): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/dm/conversations/$peerId/archive", JSONObject().put("archived", archived))
    }

    /** DELETE /dm/conversations/{peerId} → 本用户视角软删会话 */
    suspend fun dmDeleteConv(peerId: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/dm/conversations/$peerId")
    }

    /** DELETE /dm/messages/{id} → 撤回自己 2 分钟内的消息 */
    suspend fun dmRecall(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/dm/messages/$id")
    }

    /** GET /dm/quota?peerId= → {mutual,replied,sent,remaining,limited,peerAllowDm} */
    suspend fun dmQuota(peerId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/dm/quota?peerId=$peerId")
    }

    /** GET /users/search?q= → 选人发起私信（排除自己） */
    suspend fun dmSearchUsers(q: String): JSONArray = withContext(Dispatchers.IO) {
        val enc = java.net.URLEncoder.encode(q, "UTF-8")
        ApiClient.getArray("/api/users/search?q=$enc")
    }

    // ---------- AI 问答 ----------

    /** GET /ai/models → [{ id, provider, name, model, isDefault }]（仅启用的） */
    suspend fun aiModels(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/ai/models") }

    /**
     * POST /ai/ask/stream（SSE 流式问答，与 Web 端 aiAskStream 同协议）。
     * 事件：data {"delta"} / {"reasoning"} 逐段；event:done → 与 /ai/ask 同结构结果；
     * event:error → {error}。手动按行解析而非 okhttp-sse（POST 请求手动解析最可控）。
     * 走长读超时通道：段与段之间间隔超 15s 的情况真实存在（长思考模型）。
     */
    suspend fun aiAskStream(
        question: String,
        conversationId: Long? = null,
        mode: String = "kb",
        modelId: Long? = null,
        userModelId: Long? = null,
        images: List<String> = emptyList(),
        onDelta: (String) -> Unit,
        onReasoning: (String) -> Unit
    ): JSONObject = withContext(Dispatchers.IO) {
      coroutineScope {
        val body = JSONObject().put("question", question).put("mode", mode)
        conversationId?.let { body.put("conversationId", it) }
        modelId?.let { body.put("modelId", it) }
        userModelId?.let { body.put("userModelId", it) }
        if (images.isNotEmpty()) {
            val arr = JSONArray()
            images.take(4).forEach { arr.put(it) }
            body.put("images", arr)
        }
        val builder = okhttp3.Request.Builder()
            .url(AppConfig.effectiveBaseUrl + "/api/ai/ask/stream")
            .header("User-Agent", ApiClient.USER_AGENT)
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        // 记下发请求时用的令牌：这条流可能挂几分钟，期间的 401 不能去清新登录拿到的令牌
        val issuedToken = TokenStore.token.value
        issuedToken?.let { builder.header("Authorization", "Bearer $it") }

        val call = ApiClient.httpLong.newCall(builder.build())
        // 页面离开/取消协程时，读循环可能正阻塞在 readUtf8Line 上（ensureActive 插不进去），
        // 用旁路协程在取消时立刻 call.cancel()，把阻塞读打断
        val canceller = launch {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use { r ->
                if (r.code == 401) {
                    if (TokenStore.token.value == issuedToken) TokenStore.set(null)
                    throw ApiError(401, "登录已过期，请重新登录")
                }
                if (!r.isSuccessful) {
                    // 非 2xx 也要把响应体读出来解析 {error}：否则用户只能看到「请求失败(500)」这种无信息量的提示
                    val text = r.body?.string() ?: ""
                    throw ApiError(r.code, ApiClient.parseError(text, r.code))
                }
                // 逐行阻塞读：事件到达即回调，不等整个响应结束（否则流式=伪流式，整段回答还要驻留内存）
                val source = r.body?.source() ?: throw ApiError(0, "空响应")

                var event = "message"
                val data = StringBuilder()
                var result: JSONObject? = null
                fun flush() {
                    // 先把事件类型取走并重置：空 data / 解析失败也必须清，否则下一条消息会被误路由
                    val evt = event
                    event = "message"
                    if (data.isEmpty()) return
                    val payload = try { JSONObject(data.toString()) } catch (e: Exception) { null }
                    data.setLength(0)
                    if (payload == null) return
                    when (evt) {
                        "done" -> result = payload
                        "error" -> throw ApiError(0, payload.optString("error", "AI 生成中断"))
                        else -> {
                            payload.optString("delta").takeIf { it.isNotEmpty() }?.let(onDelta)
                            payload.optString("reasoning").takeIf { it.isNotEmpty() }?.let(onReasoning)
                        }
                    }
                }
                while (true) {
                    currentCoroutineContext().ensureActive()   // 页面离开/取消时尽快中止，不再白跑满超时
                    val rawLine = source.readUtf8Line() ?: break
                    val line = rawLine.trimEnd('\r')
                    when {
                        line.isEmpty() -> flush()   // 空行 = 事件边界（SSE 规范）
                        line.startsWith("event:") -> event = line.substring(6).trim()
                        line.startsWith("data:") -> {
                            if (data.isNotEmpty()) data.append('\n')   // SSE 规范：多行 data 以 \n 连接
                            data.append(line.substring(5).trimStart())
                        }
                    }
                }
                flush()
                // done 是协议约定事件；缺失说明流被截断（或协议变更），不能当成功返回空对象
                result ?: throw ApiError(0, "回答流中断（缺少 done 事件）")
            }
        } catch (e: java.io.IOException) {
            currentCoroutineContext().ensureActive()   // 已取消就别把 IOException 当失败抛给界面
            throw e
        } finally {
            canceller.cancel()
            call.cancel()   // 取消/异常时释放连接，避免后台继续消耗
        }
      }
    }

    /**
     * POST /ai/ask → { conversationId, title, answer, sources?, modelName?, latencyMs? }（一次性完整回答，非流式）。
     * modelId：系统模型；userModelId：用户私有模型（/api/ai/models 里 scope=user 的条目）。
     * 两者都空 → 后端按候选链选默认模型。走长读超时通道：完整回答常超 15s。
     */
    suspend fun aiAsk(
        question: String,
        conversationId: Long? = null,
        modelId: Long? = null,
        mode: String = "kb",
        userModelId: Long? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("question", question).put("mode", mode)
        conversationId?.let { body.put("conversationId", it) }
        modelId?.let { body.put("modelId", it) }
        userModelId?.let { body.put("userModelId", it) }
        ApiClient.postLong("/api/ai/ask", body)
    }

    // ---------- 复习卡片 ----------

    /** GET /flashcards/due → 到期卡片（实体数组：id/front/back/dueAt/...） */
    suspend fun dueCards(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/flashcards/due") }

    /** GET /flashcards → 全部复习卡片 */
    suspend fun allCards(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/flashcards") }

    /** GET /flashcards/summary → { total, due, learned, new } */
    suspend fun cardsSummary(): JSONObject = withContext(Dispatchers.IO) { ApiClient.get("/api/flashcards/summary") }

    /** POST /flashcards → 新建卡片 */
    suspend fun createCard(front: String, back: String, source: String = ""): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("front", front).put("back", back)
        if (source.isNotBlank()) body.put("source", source)
        ApiClient.post("/api/flashcards", body)
    }

    /** PUT /flashcards/{id} → 更新卡片 */
    suspend fun updateCard(id: Long, front: String, back: String, source: String = ""): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("front", front).put("back", back).put("source", source)
        ApiClient.put("/api/flashcards/$id", body)
    }

    /** DELETE /flashcards/{id} → 删除卡片 */
    suspend fun deleteCard(id: Long) {
        withContext(Dispatchers.IO) { ApiClient.delete("/api/flashcards/$id") }
    }

    /** POST /flashcards/{id}/review { grade: again|hard|good|easy } → 更新后的卡片 */
    suspend fun reviewCard(id: Long, grade: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/flashcards/$id/review", JSONObject().put("grade", grade))
    }

    // ---------- 考试练习 ----------

    /** POST /exams/practice/session → { sessionId, paper, questions: [{id, type, content, options:[{label,content}]}] } */
    suspend fun startPractice(count: Int = 10): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/exams/practice/session", JSONObject().put("count", count))
    }

    /** POST /exams/practice/check → { correct, manual, type, correctAnswer:[{label,content}], analysis } */
    suspend fun practiceCheck(sessionId: String, questionId: Long, answer: List<String>): JSONObject =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/exams/practice/check",
                JSONObject()
                    .put("sessionId", sessionId)
                    .put("questionId", questionId)
                    .put("answer", org.json.JSONArray(answer))
            )
        }

    // ---------- 分享导入 ----------

    /** POST /files（multipart）→ { url } 或 { data: { url } } */
    /**
     * POST /api/admin/software/upload → 上传安装包（SOFTWARE_MANAGE）。
     * 通用的 /api/files 只收图片/音视频/PDF，apk/exe 一律 400，所以安装包必须走软件库专用通道。
     */
    suspend fun adminSoftwareUpload(file: java.io.File, mime: String): JSONObject = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
            .build()
        ApiClient.postBody("/api/admin/software/upload", body)
    }

    suspend fun uploadFile(file: java.io.File, mime: String): JSONObject = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
            .build()
        ApiClient.postBody("/api/files", body)
    }

    /**
     * POST /api/files/mine → 上传到「我的文件」（登记归属，才会出现在 `GET /files/mine`）。
     * ⚠️ 编辑器/扫描走的 `POST /api/files` **不登记 owner**，用它上传的文件不会出现在文件列表里。
     */
    suspend fun uploadMyFile(file: java.io.File, mime: String): JSONObject = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
            .build()
        ApiClient.postBody("/api/files/mine", body)
    }

    /**
     * POST /api/auth/qr/scan {ticket} → {ok, username, displayName, clientName, ip, createdAt, expireAt, code}。
     * 扫码/输完短码后先调此接口：让发起端立刻切到「已扫描，等待确认」，并在 App 端展示发起端设备信息供用户核对。
     */
    suspend fun qrScan(ticketOrCode: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/auth/qr/scan", JSONObject().put("ticket", ticketOrCode))
    }

    /**
     * POST /api/auth/qr/reject {ticket} → {ok}。
     * 用户在确认页点「不是我，拒绝」：立即作废票据并通知发起端已拒绝。
     */
    suspend fun qrReject(ticketOrCode: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/auth/qr/reject", JSONObject().put("ticket", ticketOrCode))
    }

    /**
     * POST /api/auth/qr/confirm {ticket} → {ok, username}。
     * 网页 / 桌面端展示的一次性登录票据（`KBQR:<ticket>` 或 8 位短码），
     * App 已登录后把当前账号绑定上去，另一端轮询到 CONFIRMED 即自动登录。
     */
    suspend fun qrConfirm(ticketOrCode: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/auth/qr/confirm", JSONObject().put("ticket", ticketOrCode))
    }

    /** POST /doc-shares/{id}/docs/ocr?persist=false (multipart) → 服务端在线 OCR，只识别不落库。
     *  后端走 vision 模型链（见 OcrService.visionConfig），比本地 ML Kit 中文离线识别对复杂排版更准；
     *  persist=false 时只回一篇预览实体，正文在 content 里，不会在空间里留下孤儿文档。 */
    suspend fun ocrShareDoc(
        shareId: Long,
        file: java.io.File,
        mime: String,
        persist: Boolean = false
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
            .build()
        ApiClient.postBody("/api/doc-shares/$shareId/docs/ocr?persist=$persist", body)
    }

    /** POST /doc-shares/{id}/docs[?inbox=true] { title, content } */
    suspend fun createShareDoc(
        shareId: Long,
        title: String,
        content: String,
        inbox: Boolean = false
    ): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post(
            "/api/doc-shares/$shareId/docs" + if (inbox) "?inbox=true" else "",
            JSONObject().put("title", title).put("content", content)
        )
    }

    /** POST /doc-shares { name, type: PERSONAL } → 个人空间（存在即取，不存在则建） */
    suspend fun personalShare(): JSONObject = withContext(Dispatchers.IO) {
        val mine = ApiClient.getArray("/api/doc-shares/my")
        for (i in 0 until mine.length()) {
            val s = mine.optJSONObject(i) ?: continue
            if (s.optString("type") == "PERSONAL") return@withContext s
        }
        ApiClient.post(
            "/api/doc-shares",
            JSONObject().put("name", "我的文档").put("type", "PERSONAL")
        )
    }

    /** GET /doc-shares/{id}/docs/{docId} → 文档实体（含 content HTML，正文离线缓存用） */
    suspend fun getShareDoc(shareId: Long, docId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/doc-shares/$shareId/docs/$docId")
    }

    // ---------- 考试中心 ----------

    /** GET /exams → 已发布试卷列表（title/questionCount/durationMin/passScore/totalScore/status） */
    suspend fun exams(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/exams") }

    /** GET /exams/{id} → { paper, questions: [{id, type, content, options:[{label,content}], score}] } */
    suspend fun examDetail(id: Long): JSONObject = withContext(Dispatchers.IO) { ApiClient.get("/api/exams/$id") }

    /** POST /exams/{id}/start → ExamRecord { id(=recordId), deadlineAt, ... } */
    suspend fun startExam(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/exams/$id/start")
    }

    /** POST /exams/{paperId}/submit { recordId, items: [{questionId, answer:[label…]}] } → ExamRecord { score, passed } */
    suspend fun submitExam(paperId: Long, recordId: Long, items: List<Pair<Long, List<String>>>): JSONObject =
        withContext(Dispatchers.IO) {
            val arr = JSONArray()
            items.forEach { (qid, ans) ->
                arr.put(JSONObject().put("questionId", qid).put("answer", JSONArray(ans)))
            }
            ApiClient.post(
                "/api/exams/$paperId/submit",
                JSONObject().put("recordId", recordId).put("items", arr)
            )
        }

    /** GET /exams/mine → 我的考试记录（score/passed/submittedAt） */
    suspend fun myExams(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/exams/mine") }

    // ---------- AI 会话 ----------

    /** GET /ai/conversations → [{id, title, updatedAt}] */
    suspend fun aiConversations(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/ai/conversations") }

    /** POST /ai/conversations {title} → {id, ...} */
    suspend fun aiCreateConversation(title: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/ai/conversations", JSONObject().put("title", title))
    }

    /** GET /ai/conversations/{id}/messages → [{id, role, content, sources, mode, createdAt}] */
    suspend fun aiMessages(convId: Long): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/ai/conversations/$convId/messages")
    }

    /** PUT /ai/conversations/{id} {title} → 重命名会话 */
    suspend fun aiRenameConversation(convId: Long, title: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.put("/api/ai/conversations/$convId", JSONObject().put("title", title))
    }

    /** DELETE /ai/conversations/{id} → {ok} */
    suspend fun aiDeleteConversation(convId: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/ai/conversations/$convId")
    }

    /** POST /ai/agent/step { question } → { answer }（Agent 单步推理，不落会话） */
    suspend fun aiAgentStep(question: String): String = withContext(Dispatchers.IO) {
        val o = ApiClient.postLong("/api/ai/agent/step", JSONObject().put("question", question))
        o.optString("answer")
    }

    /** POST /ai/agent/save { conversationId, question, answer }（Agent 结束后保存一轮问答） */
    suspend fun aiAgentSave(conversationId: Long, question: String, answer: String): Unit =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/ai/agent/save",
                JSONObject()
                    .put("conversationId", conversationId)
                    .put("question", question)
                    .put("answer", answer)
            )
        }

    /** POST /ai/feedback { qaId, rating, reason }（赞=1 / 踩=-1 / 取消=0） */
    suspend fun aiFeedback(qaId: Long, rating: Int, reason: String = ""): Unit =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/ai/feedback",
                JSONObject()
                    .put("qaId", qaId)
                    .put("rating", rating)
                    .put("reason", reason)
            )
        }

    /** GET /search?q= → [{ id, title, snippet, ... }]（Agent 知识库检索工具用） */
    suspend fun aiSearchDocs(query: String): JSONArray = searchArticles(query, 5)

    /** GET /api/doc-shares/docs/all?withContent=true → 跨空间一次聚合我可读的全部共享文档（含截断正文与 spaceName，服务端逐篇鉴权） */
    suspend fun searchAllShareDocs(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/doc-shares/docs/all?withContent=true")
    }

    /** GET /api/search?q=&size= → 公开文章全文检索（供移动端搜索页与共享文档并行联合检索） */
    suspend fun searchArticles(query: String, size: Int = 30): JSONArray = withContext(Dispatchers.IO) {
        val enc = java.net.URLEncoder.encode(query, "UTF-8")
        ApiClient.getArray("/api/search?q=$enc&size=$size")
    }

    /** POST /docs { title, content, status } → (id, status)（Agent 新建文档工具用） */
    suspend fun aiCreateDoc(title: String, html: String, draft: Boolean): Pair<Long, String> =
        withContext(Dispatchers.IO) {
            val status = if (draft) "DRAFT" else "PENDING_REVIEW"
            val o = ApiClient.post(
                "/api/docs",
                JSONObject()
                    .put("title", title)
                    .put("content", html)
                    .put("status", status)
            )
            o.optLong("id", 0L) to o.optString("status").ifBlank { status }
        }

    // ---------- 后台管理 ----------

    /** GET /admin/users → Spring Page {content:[…], totalElements, …} */
    suspend fun adminUsers(page: Int, size: Int, keyword: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/users?page=$page&size=$size" + if (keyword.isNotBlank()) "&keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}" else "")
    }

    /** POST /admin/users/{id}/toggle {enabled} */
    suspend fun adminToggleUser(id: Long, enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/users/$id/toggle", JSONObject().put("enabled", enabled))
    }

    /** PUT /admin/users/{id} {role} */
    suspend fun adminSetRole(id: Long, role: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.put("/api/admin/users/$id", JSONObject().put("role", role))
    }

    /** GET /admin/users/{id} → 单个用户完整信息（含 position/employeeNo/personalSpaceEnabled） */
    suspend fun adminUserDetail(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/users/$id")
    }

    /**
     * PUT /admin/users/{id}：按字段局部更新（资料 + 组织 + 配额一次提交）。
     * - 不传的字段保持原值；要清部门传 `clearDepartment=true`，配额 `0` = 系统默认。
     * - 一次请求只写一条 UPDATE_USER 审计，避免资料/组织拆两次各写一条。
     * - 不动角色/权限/密码（那几条走各自接口，防止误触提权链路）。
     */
    suspend fun adminUpdateUser(id: Long, body: JSONObject): Unit = withContext(Dispatchers.IO) {
        ApiClient.put("/api/admin/users/$id", body)
    }

    /** GET /admin/ai/models → 模型全字段列表 */
    suspend fun adminAiModels(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/admin/ai/models") }

    /** POST /admin/ai/models/{id}/toggle {enabled} */
    suspend fun adminToggleAiModel(id: Long, enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/ai/models/$id/toggle", JSONObject().put("enabled", enabled))
    }

    /** POST /admin/ai/models/{id}/default */
    suspend fun adminDefaultAiModel(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/ai/models/$id/default")
    }

    /** POST /admin/ai/models/{id}/test → 连接测试结果 */
    suspend fun adminTestAiModel(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/ai/models/$id/test")
    }

    /** GET /admin/ai/models/platforms → 可选平台（key/label/默认 baseUrl/内置模型列表） */
    suspend fun adminAiPlatforms(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/ai/models/platforms")
    }

    /**
     * POST /admin/ai/models → 新建或更新（带 id 就是更新）。
     * 字段对齐 Web 端表单：provider/name/model/baseUrl/apiKey/contextWindow/vision/enabled。
     * ⚠️ apiKey 由后端 AES-GCM 加密落库，传明文即可，**不要**在本地做任何编码。
     */
    suspend fun adminSaveAiModel(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/ai/models", body)
    }

    /** DELETE /admin/ai/models/{id} */
    suspend fun adminDeleteAiModel(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/ai/models/$id")
    }

    /** GET /admin/docs/pending → 待审文章列表 */
    suspend fun adminPendingDocs(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/admin/docs/pending") }

    /** POST /admin/docs/{id}/approve | /reject {reason} */
    suspend fun adminApproveDoc(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/docs/$id/approve")
    }

    suspend fun adminRejectDoc(id: Long, reason: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/docs/$id/reject", JSONObject().put("reason", reason))
    }

    // ---------- 头像审核（AVATAR_REVIEW） ----------
    // 用户提交的新头像先挂 avatarPending，未过审对外零暴露；这里过审/驳回。

    /** GET /admin/avatars/pending → [{id,username,displayName,avatar,avatarPending,status}]，avatar=当前生效可用于左右对比 */
    suspend fun adminPendingAvatars(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/avatars/pending")
    }

    /** POST /admin/avatars/{id}/approve：待审头像转正并通知本人 */
    suspend fun adminApproveAvatar(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/avatars/$id/approve")
    }

    /** POST /admin/avatars/{id}/reject：丢弃待审、原头像不动并通知本人 */
    suspend fun adminRejectAvatar(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/avatars/$id/reject")
    }

    // ---------- 阅卷（EXAM_MANAGE） ----------
    // 主观题需人工打分：pending 列表 → 打开卷面 → 逐题给分+评语 → POST 提交。

    /** GET /admin/exams/grading/pending → [{recordId,user,paperTitle,score,pendingCount,submittedAt}] */
    suspend fun adminGradingPending(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/exams/grading/pending")
    }

    /** GET /admin/exams/grading/{recordId} → {recordId, items:[{questionId,type,content,userAnswer,pending,score,maxScore,comment}]} */
    suspend fun adminGradingDetail(recordId: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/exams/grading/$recordId")
    }

    /** POST /admin/exams/grading/{recordId} → {items:[{questionId,score,comment}]}，仅提交待打分题 */
    suspend fun adminSubmitGrading(recordId: Long, marks: List<Triple<Long, Int, String>>): Unit =
        withContext(Dispatchers.IO) {
            val items = JSONArray()
            for ((qid, score, comment) in marks) {
                items.put(JSONObject().put("questionId", qid).put("score", score).put("comment", comment))
            }
            ApiClient.post("/api/admin/exams/grading/$recordId", JSONObject().put("items", items))
        }

    // ---------- 部门 / 组织架构（USER_MANAGE） ----------
    // 后端 AdminDepartmentController：列表返回扁平数组（含 parentId/sortOrder/directCount/totalCount），前端自组装树。

    /** GET /admin/departments → [{id,name,parentId,leaderId,sortOrder,code,status,description,directCount,totalCount,path}] */
    suspend fun adminDepartments(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/departments")
    }

    /** POST /admin/departments {name,parentId}：parentId=null 为顶级部门 */
    suspend fun adminCreateDepartment(name: String, parentId: Long?): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("name", name)
        if (parentId != null) body.put("parentId", parentId)
        ApiClient.post("/api/admin/departments", body)
    }

    /** PUT /admin/departments/{id} {name}：改名（其余字段留空即不改） */
    suspend fun adminRenameDepartment(id: Long, name: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.put("/api/admin/departments/$id", JSONObject().put("name", name))
    }

    /** DELETE /admin/departments/{id}：有子部门或仍有成员时后端会拒绝 */
    suspend fun adminDeleteDepartment(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/departments/$id")
    }

    /** PUT /admin/departments/{id}/move {parentId, sortOrder}：改上级 / 同级排序（后端校验成环与层级上限） */
    suspend fun adminMoveDepartment(id: Long, parentId: Long?, sortOrder: Int): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject().put("parentId", parentId ?: JSONObject.NULL).put("sortOrder", sortOrder)
        ApiClient.put("/api/admin/departments/$id/move", body)
    }

    /** POST /admin/departments/{id}/members {userIds:[..]}：批量加入（原属其它部门的会被移动过来） */
    suspend fun adminAddDeptMembers(id: Long, userIds: List<Long>): Unit = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        userIds.forEach { arr.put(it) }
        ApiClient.post("/api/admin/departments/$id/members", JSONObject().put("userIds", arr))
    }

    /** GET /admin/departments/{id}/members → 直属成员（含 position/employeeNo，部门负责人也可调） */
    suspend fun adminDeptMembers(id: Long): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/departments/$id/members")
    }

    /** GET /admin/departments/{id}/candidates?keyword= → 可加入该部门的候选用户（负责人权限也能搜） */
    suspend fun adminDeptCandidates(id: Long, keyword: String): JSONArray = withContext(Dispatchers.IO) {
        val kw = if (keyword.isBlank()) "" else "?keyword=" + java.net.URLEncoder.encode(keyword.trim(), "UTF-8")
        ApiClient.getArray("/api/admin/departments/$id/candidates$kw")
    }

    /** DELETE /admin/departments/{id}/members/{userId}：移出单个成员 */
    suspend fun adminRemoveDeptMember(id: Long, userId: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/departments/$id/members/$userId")
    }

    /** POST /admin/departments/{id}/members/{userId}/transfer {targetDeptId}：调动成员（源/目标部门都要有管理权限） */
    suspend fun adminTransferDeptMember(id: Long, userId: Long, targetDeptId: Long): Unit =
        withContext(Dispatchers.IO) {
            ApiClient.post(
                "/api/admin/departments/$id/members/$userId/transfer",
                JSONObject().put("targetDeptId", targetDeptId),
            )
        }

    /**
     * PUT /admin/departments/{id}：改负责人等字段（name 为空则不改名）。
     * 清空负责人用 clearLeader=true（后端规定 clearLeader 与 leaderId 不能同时给）。
     */
    suspend fun adminUpdateDepartment(
        id: Long,
        name: String? = null,
        leaderId: Long? = null,
        clearLeader: Boolean = false,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (!name.isNullOrBlank()) body.put("name", name.trim())
        if (clearLeader) body.put("clearLeader", true)
        else if (leaderId != null) body.put("leaderId", leaderId)
        ApiClient.put("/api/admin/departments/$id", body)
    }

    // ---------- 孤儿附件（ADMIN_VIEW 读 / 仅 ADMIN 删） ----------
    // 后端 AdminFileController：全量扫描上传目录，减去文档正文引用/头像/「我的文件」在册，返回未被引用的文件。

    /** GET /admin/files/orphans?page&size&kind&q → {content:[{url,size}], total, page, size, imageCount, audioCount, otherCount} */
    suspend fun adminOrphanFiles(page: Int = 1, size: Int = 20, kind: String = "all", q: String = ""): JSONObject =
        withContext(Dispatchers.IO) {
            val qq = if (q.isBlank()) "" else "&q=" + java.net.URLEncoder.encode(q, "UTF-8")
            ApiClient.get("/api/admin/files/orphans?page=$page&size=$size&kind=$kind$qq")
        }

    /** DELETE /admin/files/orphan?url=：删除单个孤儿文件（**仅完全管理员**，ADMIN_VIEW 只读） */
    suspend fun adminDeleteOrphanFile(url: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/files/orphan?url=" + java.net.URLEncoder.encode(url, "UTF-8"))
    }

    /** POST /admin/users/{id}/points {delta,reason}：调积分（可正可负，后端写一条 ADJUST 明细） */
    suspend fun adminAdjustPoints(id: Long, delta: Int, reason: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/users/$id/points", JSONObject().put("delta", delta).put("reason", reason))
    }

    // ---------- 站点设置（通用键值，CORE_MAINTAIN 权限） ----------
    //
    // 后端 `/api/admin/settings/{key}` 返回 { value: "<json 字符串>", key }，
    // value 为空串表示还没配置过（用默认值）。

    suspend fun adminGetSetting(key: String): String = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/settings/$key").optString("value")
    }

    suspend fun adminPutSetting(key: String, json: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.put("/api/admin/settings/$key", JSONObject().put("value", json))
    }

    /**
     * GET /admin/announcements?page&size → Spring Page {content:[…]}（键名是 content，不是数组）。
     * 必须显式带分页：不带 page/size 时后端走默认 15 条，超过 15 条的旧公告在后台永远看不到。
     * ⚠️ 一次最多 100 条，超出部分仍要靠翻页（当前后台页一次展示够用）。
     */
    suspend fun adminAnnouncements(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/announcements?page=0&size=100").optJSONArray("content") ?: JSONArray()
    }

    /** POST /admin/announcements {title, content} */
    suspend fun adminCreateAnnouncement(title: String, content: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/announcements", JSONObject().put("title", title).put("content", content))
    }

    /** DELETE /admin/announcements/{id} */
    suspend fun adminDeleteAnnouncement(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/announcements/$id")
    }

    /** PUT /admin/announcements/{id} {title, content} → 编辑公告 */
    suspend fun adminUpdateAnnouncement(id: Long, title: String, content: String): Unit =
        withContext(Dispatchers.IO) {
            ApiClient.put("/api/admin/announcements/$id", JSONObject().put("title", title).put("content", content))
        }

    /** POST /admin/users → 新建用户（username/displayName/password/role/enabled，可选 email/position/employeeNo/personalSpaceEnabled） */
    suspend fun adminCreateUser(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/users", body)
    }

    /** POST /admin/users/import {rows,dryRun,defaultPassword,createPersonalSpace} → {total,created,skipped,failed,results} */
    suspend fun adminImportUsers(
        rows: JSONArray,
        dryRun: Boolean,
        defaultPassword: String,
        createPersonalSpace: Boolean,
    ): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post(
            "/api/admin/users/import",
            JSONObject()
                .put("rows", rows)
                .put("dryRun", dryRun)
                .put("defaultPassword", defaultPassword)
                .put("createPersonalSpace", createPersonalSpace),
        )
    }

    /** POST /admin/users/{id}/reset-password → 重置为随机初始密码（返回体里带新密码） */
    suspend fun adminResetPassword(id: Long): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/users/$id/reset-password")
    }

    /** POST /admin/announcements/{id}/enable {enabled} / pin */
    suspend fun adminToggleAnnouncement(id: Long, enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/announcements/$id/enable", JSONObject().put("enabled", enabled))
    }

    suspend fun adminPinAnnouncement(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/announcements/$id/pin")
    }

    // ---------- 应用内更新（免登录接口） ----------

    /** GET /public/app-version → { versionCode, versionName, url, notes, force }；versionCode=0 表示未启用 */
    suspend fun appVersion(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/public/app-version?channel=native")
    }

    // ---------- 资产管理（内容与运营，2026-12-03） ----------
    /** GET /admin/assets?… → Spring Page（含 content / totalElements） */
    suspend fun adminAssets(keyword: String = "", status: String = "", borrowStatus: String = "", page: Int = 0, size: Int = 100): JSONObject =
        withContext(Dispatchers.IO) {
            val sb = StringBuilder("/api/admin/assets?page=$page&size=$size")
            if (keyword.isNotBlank()) sb.append("&keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}")
            if (status.isNotBlank()) sb.append("&status=${java.net.URLEncoder.encode(status, "UTF-8")}")
            if (borrowStatus.isNotBlank()) sb.append("&borrowStatus=${java.net.URLEncoder.encode(borrowStatus, "UTF-8")}")
            ApiClient.get(sb.toString())
        }

    /** GET /admin/assets/stats → {total, byStatus:{IN_USE..}, borrowed, overdue, totalValue} */
    suspend fun adminAssetStats(): JSONObject = withContext(Dispatchers.IO) { ApiClient.get("/api/admin/assets/stats") }

    suspend fun adminAssetBorrows(id: Long): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/admin/assets/$id/borrows") }

    suspend fun adminAssetLogs(id: Long): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/admin/assets/$id/logs") }

    suspend fun adminSaveAsset(body: JSONObject, id: Long?): JSONObject = withContext(Dispatchers.IO) {
        if (id == null) ApiClient.post("/api/admin/assets", body) else ApiClient.put("/api/admin/assets/$id", body)
    }

    suspend fun adminDeleteAsset(id: Long): Unit = withContext(Dispatchers.IO) { ApiClient.delete("/api/admin/assets/$id") }

    suspend fun adminBorrowAsset(id: Long, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/assets/$id/borrow", body)
    }

    suspend fun adminReturnAsset(id: Long, borrowId: Long, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/assets/$id/borrow/$borrowId/return", body)
    }

    suspend fun adminAssetCategories(): JSONArray = withContext(Dispatchers.IO) { ApiClient.getArray("/api/admin/assets/categories") }

    suspend fun adminSaveAssetCategory(id: Long?, name: String, sort: Int): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("name", name).put("sort", sort)
        if (id == null) ApiClient.post("/api/admin/assets/categories", body)
        else ApiClient.put("/api/admin/assets/categories/$id", body)
    }

    suspend fun adminDeleteAssetCategory(id: Long): Unit = withContext(Dispatchers.IO) {
        ApiClient.delete("/api/admin/assets/categories/$id")
    }

    // ---------- AI 能力配置 / 反馈工作台（2026-12-09，App） ----------
    /** GET /admin/ai/capabilities → {image:{…}, video:{…}, ocr:{…}} */
    suspend fun adminAiCapabilities(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/ai/capabilities")
    }

    /** PUT /admin/ai/capabilities body {image:{provider,baseUrl,model,apiKey,enabled,clearKey}, video:{…}, ocr:{…}} */
    suspend fun adminAiSaveCapabilities(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.put("/api/admin/ai/capabilities", body)
    }

    /** GET /admin/ai/feedback?days= → {total,kbTotal,hitRate,positive,negative,topMissed:[…],recentMissed:[…]} */
    suspend fun adminAiFeedback(days: Int = 7): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/ai/feedback?days=$days")
    }

    /** POST /admin/ai/feedback/actions {key,status,note}；key = "m:" + question.trim().take(120) */
    suspend fun adminAiSaveFeedbackAction(key: String, status: String, note: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/ai/feedback/actions", JSONObject().put("key", key).put("status", status).put("note", note))
    }

    // ---------- 系统：功能开关 / 系统状态（2026-12-09，App） ----------
    /** GET /admin/features → 全部功能开关（FeatureFlag 列表） */
    suspend fun adminFeatures(): JSONArray = withContext(Dispatchers.IO) {
        ApiClient.getArray("/api/admin/features")
    }

    /** PUT /admin/features/{key}；body 只带要改的字段（enabled 等价切换开关） */
    /**
     * PUT /api/admin/features/{key}：**只传要改的字段**，其余字段传 null（不传）表示保持原值；
     * 要清空维护公告/管理页地址请显式传空串。
     */
    suspend fun adminFeatureUpdate(
        key: String, enabled: Boolean, closeMode: String? = null,
        maintenanceMsg: String? = null, expectedRestoreAt: String? = null, adminPage: String? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("enabled", enabled)
        if (closeMode != null) body.put("closeMode", closeMode)
        if (maintenanceMsg != null) body.put("maintenanceMsg", maintenanceMsg)
        if (expectedRestoreAt != null) body.put("expectedRestoreAt", expectedRestoreAt)
        if (adminPage != null) body.put("adminPage", adminPage)
        ApiClient.put("/api/admin/features/$key", body)
    }

    /** GET /admin/system/redis → {enabled,backend,connected,version,mode,uptimeDays,usedMemory,peakMemory,maxMemory,dbSize,keys…} */
    suspend fun adminSystemRedis(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/system/redis")
    }

    /** POST /admin/system/redis/toggle {enabled} → 热开关（不重启） */
    suspend fun adminToggleRedis(enabled: Boolean): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/system/redis/toggle", JSONObject().put("enabled", enabled))
    }

    // ---------- 通知外发 Webhook（仅完全管理员） ----------
    /** GET /admin/notify/webhook → {enabled,type,urlMasked,hasUrl,hasSecret} */
    suspend fun adminNotifyWebhook(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/notify/webhook")
    }

    /** PUT /admin/notify/webhook；url/secret 传空 = 不改原值 */
    suspend fun adminSaveNotifyWebhook(enabled: Boolean, type: String, url: String, secret: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("enabled", enabled)
        if (type.isNotBlank()) body.put("type", type)
        if (url.isNotBlank()) body.put("url", url)
        if (secret.isNotBlank()) body.put("secret", secret)
        ApiClient.put("/api/admin/notify/webhook", body)
    }

    /** POST /admin/notify/webhook/test → {ok, message|error} */
    suspend fun adminTestNotifyWebhook(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/notify/webhook/test")
    }

    // ---------- 集成中心（TRTC）/ 客户端下载（2026-12-12，App） ----------
    /** GET /admin/integrations/trtc-chat → {key,enabled,sdkAppId,adminId,configured,secretKey(脱敏)} */
    suspend fun adminTrtcConfig(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/integrations/trtc-chat")
    }

    /** PUT /admin/integrations/trtc-chat；secretKey 空串 = 保留原值 */
    suspend fun adminSaveTrtc(enabled: Boolean, sdkAppId: String, secretKey: String, adminId: String): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("enabled", enabled).put("sdkAppId", sdkAppId)
                .put("secretKey", secretKey).put("adminId", adminId)
            ApiClient.put("/api/admin/integrations/trtc-chat", body)
        }

    /** POST /admin/integrations/trtc-chat/test → 返回 trtcUserId（失败抛错） */
    suspend fun adminTestTrtc(): String = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/integrations/trtc-chat/test", JSONObject()).optString("trtcUserId", "")
    }

    /** GET /public/download-config → {enabled,app,desktop,title,desc}（免登录，未配置默认全开） */
    suspend fun downloadCenterConfig(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/public/download-config")
    }

    /** PUT /admin/settings/download_center {value:json}（SITE_SETTINGS_MANAGE | CORE_MAINTAIN） */
    suspend fun adminSaveDownloadCenter(enabled: Boolean, app: Boolean, desktop: Boolean, title: String, desc: String): Unit =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("enabled", enabled).put("app", app).put("desktop", desktop)
                .put("title", title).put("desc", desc).toString()
            adminPutSetting("download_center", payload)
        }

    /** GET /public/app-version?channel=<desktop|native> */
    suspend fun appVersionOf(channel: String): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/public/app-version?channel=${java.net.URLEncoder.encode(channel, "UTF-8")}")
    }

    // ---------- 检索测试（内容与运营，2026-12-12，App） ----------
    /** GET /admin/search/test?q=&category= → {engine,meiliEnabled,tookMs,total,hits:[{id,score,title,category,tags,ownerName,updatedAt,snippet}]} */
    suspend fun adminSearchTest(q: String, category: String = ""): JSONObject = withContext(Dispatchers.IO) {
        val sb = StringBuilder("/api/admin/search/test?q=${java.net.URLEncoder.encode(q, "UTF-8")}")
        if (category.isNotBlank()) sb.append("&category=${java.net.URLEncoder.encode(category, "UTF-8")}")
        ApiClient.get(sb.toString())
    }

    /** POST /admin/search/reindex（Meili 未启用 → 400） */
    suspend fun adminSearchReindex(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/search/reindex")
    }

    // ---------- 邮件设置（SMTP，2026-12-12，App） ----------
    /** GET /admin/mail/config → {enabled,host,port,encryption,username,fromName,fromAddress,passwordSet,configured} */
    suspend fun adminMailConfig(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/mail/config")
    }

    /** PUT /admin/mail/config；password 空串 = 保留原密码 */
    suspend fun adminSaveMailConfig(
        enabled: Boolean, host: String, port: Int, encryption: String,
        username: String, password: String, fromName: String, fromAddress: String,
    ): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject().put("enabled", enabled).put("host", host).put("port", port)
            .put("encryption", encryption).put("username", username).put("password", password)
            .put("fromName", fromName).put("fromAddress", fromAddress)
        ApiClient.put("/api/admin/mail/config", body)
    }

    /** POST /admin/mail/test {to} → 用当前 SMTP 配置给指定地址发一封测试邮件 */
    suspend fun adminTestMail(to: String): Unit = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/mail/test", JSONObject().put("to", to))
    }

    // ---------- 企业登录（LDAP，2026-12-12，App） ----------
    // OIDC / 微信 / QQ / GitHub / Gitee / WPS 依赖浏览器跳转 + 票据回跳，App 原生登录页无法完成，
    // 这些仍只在桌面/Web 后台配置；App 只做原生可用的 LDAP（AD 域账号）配置与测试。
    /** GET /admin/sso/ldap → {enabled,url,baseDn,userFilter,bindDn,hasBindPassword,attrMail,attrName} */
    suspend fun adminLdapConfig(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.get("/api/admin/sso/ldap")
    }

    /** PUT /admin/sso/ldap；bindPassword 空串 = 保留原值 */
    suspend fun adminSaveLdap(
        enabled: Boolean, url: String, baseDn: String, userFilter: String,
        bindDn: String, bindPassword: String, attrMail: String, attrName: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("enabled", enabled).put("url", url).put("baseDn", baseDn)
            .put("userFilter", userFilter).put("bindDn", bindDn).put("bindPassword", bindPassword)
            .put("attrMail", attrMail).put("attrName", attrName)
        ApiClient.put("/api/admin/sso/ldap", body)
    }

    /** POST /admin/sso/ldap/test → {ok,message}（用服务账号试连一次） */
    suspend fun adminTestLdap(): JSONObject = withContext(Dispatchers.IO) {
        ApiClient.post("/api/admin/sso/ldap/test")
    }
}
