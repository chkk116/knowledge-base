package com.kb.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64

/** 一次会话：登录成功后持有 token（仅内存，不落盘）。 */
data class Session(val server: String, val token: String, val username: String)

/** 滑块验证码素材（bg/piece 是 PNG 字节）。 */
data class CaptchaImg(val token: String, val pieceY: Int, val bg: ByteArray, val piece: ByteArray)

/** API 异常：message 直接展示给用户；code 是服务端给出的机器可读原因（可能为空），
 *  供调用方按类型分支，不必去匹配中文文案。 */
class ApiError(message: String, val code: String? = null) : Exception(message)

/** 文章列表项（GET /api/docs 列表字段）。 */
data class DocSummary(
    val id: Long,
    val title: String,
    val ownerName: String,
    val updatedAt: String,
    val views: Int,
    val category: String?,
    val snippet: String?,
    val coverUrl: String? = null,
    val pinned: Boolean = false,
    val hot: Boolean = false,
    val likes: Int = 0,
)

/** 文章分页（Spring Page 的 content/totalElements）。 */
data class DocPage(val items: List<DocSummary>, val total: Long)

/** 文章详情（GET /api/docs/{id}，content 为服务端净化过的 HTML）。 */
data class DocDetail(
    val id: Long,
    val title: String,
    val content: String,
    val ownerName: String?,
    val ownerUsername: String = "",
    val ownerId: Long?,
    val category: String?,
    val tags: String?,
    val status: String?,
    val updatedAt: String?,
    val createdAt: String?,
    val views: Int,
    val likes: Int,
)

/** 文档层级面包屑项（GET /api/docs/{id}/breadcrumb，根→…→自身）。 */
data class CrumbItem(val id: Long, val title: String)

/** 评论（GET /api/docs/{id}/comments；content 为 HTML，含表情图片）。 */
data class CommentItem(
    val id: Long,
    val parentId: Long?,
    val userId: Long?,
    val username: String,
    val displayName: String?,
    val content: String,
    val likes: Int,
    val createdAt: String,
)

/** 服务端版本通道信息（GET /api/public/app-version?channel=desktop）。 */
data class AppVersionInfo(
    val versionCode: Int,
    val versionName: String,
    val url: String,
    val notes: String,
    val checksum: String,
    val force: Boolean,
)

/** 我的文件项（GET /api/files/mine）。 */
data class FileItem(
    val id: Long,
    val name: String,
    val url: String,
    val size: Long?,
    val contentType: String?,
    val createdAt: String,
)

/** 已绑定邮箱（GET /api/mail/accounts；email 由服务端掩码，如 `1046***@qq.com`）。 */
data class MailAccountItem(
    val id: Long,
    val provider: String,
    val email: String,
    val authType: String,
    val status: String,
    val lastError: String,
    val lastSyncAt: String,
    val lastUid: Long?,
    /** 账号签名：后端只存不拼，写信时由客户端追加到正文末尾。 */
    val signature: String = "",
)

/** 邮件列表项（GET /api/mail/messages → {items,…}）。 */
data class MailBrief(
    val id: Long,
    val accountId: Long,
    val subject: String,
    val fromAddr: String,
    val fromName: String,
    val sentAt: String,
    val snippet: String,
    val hasAttach: Boolean,
    val unread: Boolean,
)

/** 邮件详情（GET /api/mail/messages/{id}）：正文 textBody 优先，htmlBody 仅兜底转纯文本。 */
data class MailDetail(
    val id: Long,
    val subject: String,
    val fromAddr: String,
    val fromName: String,
    val toAddrs: String,
    val sentAt: String,
    val textBody: String,
    val htmlBody: String,
    /** 回复时需要带上的原始 Message-ID（不串线程就传 null）。 */
    val messageId: String,
    /** 附件（后端存的是 JSON 字符串 `[{name,size,url}]`，这里已解析成 (名称, 站内 url)）。 */
    val attachments: List<Pair<String, String>>,
)

/** 邮箱服务商（GET /api/mail/providers，绑定表单用）。 */
data class MailProvider(
    val id: String,
    val name: String,
    val authType: String,
    val emailHint: String,
)

/** 团队空间创建申请（GET /api/admin/doc-shares/create-requests，待审）。 */
data class SpaceCreateRequestItem(
    val id: Long,
    val applicantName: String,
    val requestedName: String,
    val requestedDescription: String,
    val requestedMembers: String,
    val reason: String,
    val createdAt: String,
)

/** 空间扩容申请（GET /api/admin/doc-shares/capacity-requests，待审）。容量单位字节，0 = 不限。 */
data class SpaceCapacityRequestItem(
    val id: Long,
    val shareId: Long,
    val shareName: String,
    val applicantName: String,
    val requestedCapacity: Long,
    val currentCapacity: Long,
    val reason: String,
    val createdAt: String,
)

/** AI 可选模型（GET /api/ai/models）。scope=system 时请求发 modelId，scope=user 时发 userModelId。 */
data class AiModelOption(
    val id: Long,
    val name: String,
    val provider: String,
    val scope: String,
    val isDefault: Boolean,
)

/** AI 会话列表项（GET /api/ai/conversations）。 */
data class AiConversationItem(val id: Long, val title: String, val updatedAt: String)

/** 引用来源（RAG 检索命中，id = 文章 id）。 */
data class AiSource(val id: Long, val title: String, val snippet: String)

/** AI 历史消息（GET /api/ai/conversations/{id}/messages）。role 为 user/ai。 */
data class AiMsg(
    val id: Long,
    val role: String,
    val content: String,
    val mode: String,
    val sources: List<AiSource>,
)

/** 流式回答的 done 事件载荷（一次问答的收尾信息）。 */
data class AiAskResult(
    val conversationId: Long,
    val title: String,
    val answer: String,
    val qaId: Long?,
    val sources: List<AiSource>,
    val modelName: String?,
    val reasoning: String?,
)

/** Agent 工具用的轻量文档项（检索/我的文档）。 */
data class AgentDoc(val id: Long, val title: String, val snippet: String)

/** Agent 工具用的共享空间项（流程图要落进共享文档的画布）。 */
data class AgentSpace(
    val id: Long,
    val name: String,
    val type: String,
    val description: String = "",
    /** 以下均为后端瞬态字段（GET /api/doc-shares/my 时填充），成员/容量展示用 */
    val ownerId: Long = 0L,
    val ownerName: String = "",
    val myPermission: String = "",
    val memberCount: Long = 0L,
    val used: Long = 0L,
    val capacity: Long = 0L,
    val status: String = "ACTIVE",
    val noCopy: Boolean = false,
    val noCapture: Boolean = false,
    val watermark: Boolean = false,
    val noExport: Boolean = false,
) {
    val hasSecurity: Boolean get() = noCopy || noCapture || watermark || noExport
}

/**
 * 空间扩容申请（`GET|POST /api/doc-shares/{sid}/capacity-requests`）。
 * `requestedCapacity=0` 表示申请「不限」；`currentCapacity` 是提交时的快照；
 * 状态 PENDING / APPROVED / REJECTED，驳回理由在 `reviewComment`。
 */
data class CapacityRequestItem(
    val id: Long,
    val shareId: Long,
    val shareName: String,
    val requestedCapacity: Long,
    val currentCapacity: Long,
    val reason: String,
    val status: String,
    val reviewComment: String,
    val createdAt: String,
)

/** 空间成员（GET /api/doc-shares/{sid}/members；所有者不在 perm 表里，由 AgentSpace.owner* 兜）。 */
data class ShareMemberItem(
    val userId: Long,
    val username: String,
    val displayName: String,
    val avatar: String,
    val permission: String,
)

/**
 * 空间存储（`GET /api/doc-shares/{sid}/storage`）：`used` 为本空间文档占用；`capacity` 为空间上限（null = 不限），
 * `ownerQuota/ownerUsed` 是该空间所有者个人的总配额与已用（团队空间文档算所有者的个人存储）。
 */
data class SpaceStorage(
    val used: Long,
    val capacity: Long?,
    val hasCapacity: Boolean,
    val ownerQuota: Long,
    val ownerUsed: Long,
)

/**
 * 文档双链（`GET /api/doc-shares/{sid}/docs/{docId}/links`）：`out` = 本文 `[[标题]]` 引用的，
 * `back` = 引用了本文的；`resolved=false` 表示标题没对上任何可读文档（悬空链接）。
 */
data class DocLinkItem(
    val title: String,
    val resolved: Boolean,
    val shareId: Long?,
    val docId: Long?,
    val spaceName: String?,
)

data class DocLinks(
    val out: List<DocLinkItem>,
    val back: List<DocLinkItem>,
)

/** 可邀请用户（GET /api/doc-shares/users?keyword=；只回启用的账号）。 */
data class InviteUserItem(
    val id: Long,
    val username: String,
    val displayName: String,
    val avatar: String,
)

/**
 * 共享文档的外部分享链接（`GET|POST /api/doc-shares/{sid}/docs/{docId}/public-link`）。
 * 访问地址是前端 `/s/{token}`，token 失效即 404（服务端令盘作废）。
 */
data class SharePublicLink(
    val enabled: Boolean,
    val token: String,
    val hasPassword: Boolean,
    val expireAt: String,
    val noCopy: Boolean,
    val views: Long,
)

/**
 * 文档级权限成员（`GET /api/doc-shares/{sid}/docs/{docId}/members`）。
 * `spacePermission` 为空间级权限（null = 已不在空间里的历史覆盖）；`permission` 是有效权限（文档级优先）；
 * `override=true` 表示这篇文档单独设置过（可「恢复继承」）。
 */
data class DocMemberItem(
    val userId: Long,
    val username: String,
    val displayName: String,
    val avatar: String,
    val spacePermission: String?,
    val permission: String,
    val override: Boolean,
)

/** 作者小卡片（GET /api/users/{id}/card，公开字段，不含登录名）。 */
data class AuthorCard(
    val id: Long,
    val displayName: String,
    val avatar: String = "",
    val bio: String,
    val codingAge: Int,
    val original: Long,
    val likes: Long,
    val favorites: Long = 0,
    val fans: Long,
    val following: Long = 0,
    val points: Long,
    val displayBadge: String?,
    val wornBadges: List<String> = emptyList(),
    val deactivated: Boolean = false,
    val isFollowing: Boolean,
)

/** 关注 / 粉丝列表项（GET /api/users/{id}/following|followers，公开字段，不含登录名）。 */
data class UserSocialRow(
    val id: Long,
    val displayName: String,
    val avatar: String,
    val bio: String,
)

/** 共享空间里的一篇文档。列表接口不带 content，详情接口带 HTML 快照（协同实时正文在 yjs_state，客户端只读快照）。 */
data class SharedDocItem(
    val id: Long,
    val title: String,
    val ownerName: String,
    val updatedAt: String,
    val tags: String?,
    val contentType: String?,
    val docType: String? = null,
    val myPerm: String?,
    val size: Long,
    val content: String?,
    // 跨空间列表（/doc-shares/docs/all）才有值；按空间取列表时后端也会带，缺省 0
    val shareId: Long = 0,
)

/** 课程（GET /api/courses；详情接口另带 chapters）。content/summary 均为净化后的 HTML。 */
data class CourseItem(
    val id: Long,
    val title: String,
    val summary: String,
    val category: String?,
    val ownerName: String?,
    val tags: String?,
    val examPaperId: Long?,
)

/** 课程章节（content 是后端净化过的 HTML，交给 DocHtml 渲染）。 */
data class ChapterItem(
    val id: Long,
    val title: String,
    val content: String,
    val articleId: Long?,
)

/** GET /api/courses/{id} → {course, chapters} */
data class CourseDetail(val course: CourseItem, val chapters: List<ChapterItem>)

/** 章节完成状态（GET /api/courses/{id}/progress）。 */
data class ChapterProgress(val chapterId: Long, val title: String, val finished: Boolean)

/** 试卷（GET /api/exams；questionCount 由后端 @Transient 回填）。 */
data class ExamPaperItem(
    val id: Long,
    val title: String,
    val description: String,
    val questionCount: Int,
    val totalScore: Int,
    val passScore: Int,
    val durationMin: Int,
    val status: String,
    val practiceEnabled: Boolean,
)

/** 我的考试记录（GET /api/exams/mine）。 */
data class ExamRecordItem(
    val id: Long,
    val paperId: Long,
    val paperTitle: String,
    val score: Int,
    val passed: Boolean,
    val submittedAt: String,
    val pendingCount: Int,
    val questionCount: Int,
)

data class DocTemplateItem(
    val id: Long,
    val name: String,
    val category: String,
    val description: String,
    val content: String,
)

/** 协同正文（GET /api/doc-shares/{sid}/docs/{docId}/yjs）：base64 的 Yjs 状态，客户端本地解析渲染。 */
data class ShareYjs(
    val state: String?,
    val yjsRev: Long,
    val updatedAt: String,
    val tooLarge: Boolean,
)

/** 管理：分类树节点（GET /api/categories，children 递归） */
data class CatItem(
    val id: Long,
    val name: String,
    val parentId: Long?,
    val sortOrder: Int,
    val children: List<CatItem>,
)

/** 管理：标签（带文章计数，GET /api/tags） */
data class TagItem(val id: Long, val name: String, val count: Long)

/** 管理：违禁词库 */
data class BannedLibItem(
    val id: Long,
    val name: String,
    val description: String,
    val enabled: Boolean,
    val builtin: Boolean,
)

/** 管理：违禁词条 */
data class BannedWordItem(val id: Long, val word: String, val libraryId: Long?)

/** 管理：孤儿附件（正文/头像未引用的上传文件） */
data class OrphanFileItem(val url: String, val size: Long?)

/** 管理：待阅卷记录（一场考试一条） */
data class GradingPendingItem(
    val recordId: Long,
    val user: String,
    val paperTitle: String,
    val score: Int,
    val pendingCount: Int,
    val submittedAt: String,
)

/** 管理：阅卷题目（主观题 pending=true 才需要打分） */
data class GradingQuestion(
    val questionId: Long,
    val type: String,
    val content: String,
    val userAnswer: String,
    val pending: Boolean,
    val score: Int,
    val maxScore: Int,
    val comment: String,
)

/** 管理：一场考试的阅卷详情 */
data class GradingDetail(val recordId: Long, val items: List<GradingQuestion>)

/** 管理：举报/反馈 */
data class ReportItem(
    val id: Long,
    val targetType: String,
    val targetId: Long?,
    val reason: String,
    val detail: String,
    val status: String,
    val createdAt: String,
)

/** 管理：待审核文章 / 待审核数量卡片用 */
data class AdminDocItem(
    val id: Long,
    val title: String,
    val ownerName: String,
    val category: String?,
    val status: String,
    val updatedAt: String,
    val createdAt: String,
    val views: Int,
    val pinned: Boolean = false,
)

/** 管理：待审头像项（avatar=当前生效，avatarPending=待审新图，用于左右对比） */
data class AdminPendingAvatar(
    val id: Long,
    val username: String,
    val displayName: String,
    val avatar: String,
    val avatarPending: String,
)

/** 管理：软件库条目 */
data class SoftwareItem(
    val id: Long,
    val name: String,
    val summary: String,
    val description: String,
    val category: String,
    val platform: String,
    val versionName: String,
    val fileUrl: String,
    val fileSize: Long,
    val iconUrl: String,
    val publisher: String,
    val downloadCount: Long,
    val enabled: Boolean,
    val sortOrder: Int = 0,
)

/** 管理：服务端分页结果（Spring Page 的 content/totalElements 子集，page 为 0 基） */
data class PageBox<T>(val items: List<T>, val total: Long, val page: Int, val size: Int) {
    val pages: Int get() = if (size <= 0) 1 else (((total + size - 1) / size).toInt()).coerceAtLeast(1)
}

/** 管理：用户列表项（不含密码，公开字段） */
data class AdminUserItem(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
    val enabled: Boolean,
    val points: Long,
    val createdAt: String,
    val departmentId: Long? = null,
    val position: String = "",
    val employeeNo: String = "",
)

/** 管理：部门（后端返回扁平列表，前端按 parentId 组树） */
data class DeptItem(
    val id: Long,
    val name: String,
    val code: String?,
    val parentId: Long?,
    val sortOrder: Int,
    val leaderId: Long? = null,
    val leaderName: String? = null,
    val leaderUsername: String? = null,
    val directCount: Int = 0,
    val totalCount: Int = 0,
    val status: String = "ACTIVE",
    val path: String? = null,
)

/** 管理：部门成员 / 候选用户脱敏项 */
data class DeptMemberItem(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String = "USER",
    val enabled: Boolean = true,
    val departmentId: Long? = null,
    val position: String = "",
    val employeeNo: String = "",
)

/** 管理台准入快照（/api/auth/me） */
data class AdminAccess(
    val canSeeAdmin: Boolean = false,
    val isAdmin: Boolean = false,
    val perms: Set<String> = emptySet(),
    val deptLeader: Boolean = false,
) {
    /** 仅因担任「部门负责人」获得管理入口（无任何后台权限码）：只展示「部门」页签且结构只读 */
    val pureDeptLeader: Boolean get() = !isAdmin && perms.isEmpty() && deptLeader
    val canManageDeptStructure: Boolean get() = isAdmin || "USER_MANAGE" in perms
}

/** 管理：公告（含 enabled，管理端才会用） */
data class AdminAnnouncement(
    val id: Long,
    val title: String,
    val content: String,
    val pinned: Boolean,
    val enabled: Boolean,
    val createdAt: String,
)

/** 管理：操作审计 */
data class AuditItem(
    val id: Long,
    val actorName: String,
    val action: String,
    val targetType: String,
    val targetName: String,
    val detail: String,
    val ip: String,
    val createdAt: String,
)

/** 管理：登录日志 */
data class LoginLogItem(
    val id: Long,
    val username: String,
    val ip: String,
    val success: Boolean,
    val reason: String,
    val createdAt: String,
)

/** 我订阅的文章（GET /api/docs/subscriptions；deleted=true 表示文档已被删除，标题由后端给占位）。 */
data class SubscriptionItem(
    val docId: Long,
    val title: String,
    val category: String?,
    val deleted: Boolean,
    val subscribedAt: String,
)

/** 首页轻量概览（GET /api/docs/overview）：已发布文档数 / 近 7 天新增 / 在册成员；管理员才带待审核数。 */
data class HomeOverview(
    val totalDocs: Long = 0,
    val weekNew: Long = 0,
    val members: Long = 0,
    val pendingReview: Long? = null,
)

/** 公告（GET /api/announcements，只回已启用的，置顶在前）。content 是纯文本/Markdown。 */
data class AnnouncementItem(
    val id: Long,
    val title: String,
    val content: String,
    val pinned: Boolean,
    val createdAt: String,
)

/** HTTP + JSON 访问层。登录三步 + 文章/文件只读接口。 */
class ApiClient(private val base: String) {

    /** 无凭据请求（验证码、图片等）沿用系统默认跟随，不涉及 token 泄漏。 */
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    /**
     * 带 Authorization 的请求专用：底层一律不自动跟随，改由 [sendAuth] 逐跳处理，
     * 这样跨源重定向时才有机会剥离凭据（否则 JDK 会把 Bearer token 原样带给外域）。
     */
    private val authHttp: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    private fun uri(path: String): URI = URI.create(base.trimEnd('/') + path)

    /** 认证请求最多跟随 5 跳，超出即报错，避免环路把连接耗死。 */
    private val maxAuthRedirects = 5

    /** 凭据类请求头：一旦跳到别的源（scheme+host+port 变化）就不再发送。 */
    private val credentialHeaders = setOf("authorization", "proxy-authorization", "x-api-key", "cookie")

    private fun isAuthRedirect(code: Int): Boolean =
        code == 301 || code == 302 || code == 303 || code == 307 || code == 308

    /** 同源判定口径：scheme + host + port 全一致（缺省端口按协议归一）。 */
    private fun originOf(u: URI): String {
        val scheme = (u.scheme ?: "").lowercase()
        val port = if (u.port != -1) u.port else if (scheme == "https") 443 else 80
        return "$scheme://${(u.host ?: "").lowercase()}:$port"
    }

    private fun closeQuietly(resp: HttpResponse<*>) {
        (resp.body() as? java.io.Closeable)?.let { runCatching { it.close() } }
    }

    /**
     * 手动跟随重定向的认证请求（最多 5 跳）：
     * - 同源（scheme+host+port 相同）继续跟随并保留 Authorization；
     * - 跨源则从这一跳起剥离 [credentialHeaders] 里的凭据，绝不带着 token 去外域；
     * - 303 一律转 GET；301/302 的 POST 转 GET（浏览器口径）；307/308 保持方法与 body。
     * 超时、body 编码与原实现一致，仅在跳转时重建请求。
     */
    private fun <T> sendAuth(
        method: String,
        url: URI,
        token: String,
        body: ByteArray?,
        contentType: String?,
        timeoutSeconds: Long,
        handler: HttpResponse.BodyHandler<T>,
    ): HttpResponse<T> {
        val origin = originOf(url)
        var current = url
        var verb = method.uppercase()
        var payload = body
        var type = contentType
        var keepCredential = true
        var hops = 0
        while (true) {
            val headers = ArrayList<Pair<String, String>>(2)
            headers.add("Authorization" to "Bearer $token")
            if (payload != null && type != null) headers.add("Content-Type" to type)
            val builder = HttpRequest.newBuilder(current)
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .method(
                    verb,
                    if (payload != null) HttpRequest.BodyPublishers.ofByteArray(payload)
                    else HttpRequest.BodyPublishers.noBody(),
                )
            headers.forEach { (name, value) ->
                if (keepCredential || name.lowercase() !in credentialHeaders) builder.header(name, value)
            }
            val resp = try {
                authHttp.send(builder.build(), handler)
            } catch (e: Exception) {
                throw ApiError("无法连接服务器：${e.message ?: "网络错误"}")
            }
            val code = resp.statusCode()
            if (!isAuthRedirect(code)) return resp
            val location = resp.headers().firstValue("Location").orElse(null) ?: return resp
            val next = runCatching { current.resolve(location) }.getOrNull() ?: return resp
            if (hops >= maxAuthRedirects) {
                closeQuietly(resp)
                throw ApiError("重定向次数过多：$location")
            }
            closeQuietly(resp)   // 丢弃这一跳的响应体（流式接口也能及时释放）
            if (originOf(next) != origin) keepCredential = false
            if (code == 303 || ((code == 301 || code == 302) && verb == "POST")) {
                verb = "GET"
                payload = null
                type = null
            }
            current = next
            hops++
        }
    }

    private fun send(req: HttpRequest): HttpResponse<String> = try {
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() >= 400) {
            val msg = parse(resp.body())?.str("error")
            throw ApiError(msg ?: "服务器返回 ${resp.statusCode()}")
        }
        resp
    } catch (e: ApiError) {
        throw e
    } catch (e: Exception) {
        throw ApiError("无法连接服务器：${e.message ?: "网络错误"}")
    }

    private fun post(path: String, body: String): String =
        send(HttpRequest.newBuilder(uri(path))
            .header("User-Agent", USER_AGENT)
            .header("Content-Type", "application/json")
            .timeout(Duration.ofSeconds(20))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()).body()

    private fun get(path: String): String =
        send(HttpRequest.newBuilder(uri(path))
            .header("User-Agent", USER_AGENT)
            .timeout(Duration.ofSeconds(20))
            .GET()
            .build()).body()

    private fun getAuth(path: String, token: String): String {
        // 走 sendAuth：同源重定向保留 token，跨源重定向自动剥离（不再由 JDK 盲目跟随）
        val resp = sendAuth("GET", uri(path), token, null, null, 20, HttpResponse.BodyHandlers.ofString())
        return when {
            resp.statusCode() == 401 -> throw ApiError("登录已过期，请重新登录")
            resp.statusCode() >= 400 -> {
                val msg = parse(resp.body())?.str("error")
                throw ApiError(msg ?: "服务器返回 ${resp.statusCode()}")
            }
            else -> resp.body()
        }
    }

    private fun parse(text: String?): JsonObject? =
        text?.let { t ->
            runCatching { Json.parseToJsonElement(t).jsonObject }.getOrNull()
        }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull

    private fun jsonStr(v: String): String = buildString {
        append('"')
        for (ch in v) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            // 其余 <0x20 的控制字符（\b、\f、0x1A…）也必须转义：PDF/OCR 粘过来的文本里很常见，
            // 直接塞进字符串会生成非法 JSON，服务端 Jackson 回 400。
            else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
        }
        append('"')
    }

    /** bg/piece 兼容 data URL、站内路径、绝对 URL 三种来源。 */
    private fun resolveBytes(src: String): ByteArray = when {
        src.startsWith("data:") -> {
            val b64 = src.substringAfter("base64,", "")
            if (b64.isEmpty()) ByteArray(0) else Base64.getDecoder().decode(b64)
        }
        src.startsWith("http://") || src.startsWith("https://") -> bytes(src)
        src.startsWith("/") || src.startsWith("uploads/") || src.startsWith("emojis/") ->
            bytes(uri("/" + src.trimStart('/')).toString())
        else -> ByteArray(0)
    }

    private fun bytes(url: String): ByteArray = try {
        http.send(HttpRequest.newBuilder(URI.create(url)).header("User-Agent", USER_AGENT).GET().build(),
            HttpResponse.BodyHandlers.ofByteArray()).body()
    } catch (e: Exception) {
        ByteArray(0)
    }

    /** GET /api/auth/captcha → {token, pieceY, bg, piece} */
    suspend fun captcha(): CaptchaImg = withContext(Dispatchers.IO) {
        val o = parse(get("/api/auth/captcha")) ?: throw ApiError("验证码响应异常")
        val token = o.str("token").orEmpty()
        if (token.isEmpty()) throw ApiError(o.str("error") ?: "验证码加载失败")
        CaptchaImg(token, o.int("pieceY") ?: 0, resolveBytes(o.str("bg") ?: ""), resolveBytes(o.str("piece") ?: ""))
    }

    /** POST /api/auth/captcha/slide {token,x,trajectory} → {ok} */
    suspend fun verifySlide(token: String, x: Int, trajectory: List<Pair<Int, Long>>) = withContext(Dispatchers.IO) {
        val traj = trajectory.joinToString(",") { """{"x":${it.first},"t":${it.second}}""" }
        val o = parse(post("/api/auth/captcha/slide", """{"token":${jsonStr(token)},"x":$x,"trajectory":[$traj]}"""))
            ?: throw ApiError("验证响应异常")
        if (o.bool("ok") != true) throw ApiError(o.str("error") ?: "验证失败，请重新拖动")
    }

    /** POST /api/auth/login {username,password,captchaToken} → {token} */
    suspend fun login(username: String, password: String, captchaToken: String): String = withContext(Dispatchers.IO) {
        val o = parse(post("/api/auth/login", """{"username":${jsonStr(username)},"password":${jsonStr(password)},"captchaToken":${jsonStr(captchaToken)}}"""))
            ?: throw ApiError("登录响应异常")
        o.str("token")?.takeIf { it.isNotBlank() }
            ?: throw ApiError(o.str("error") ?: "登录失败，请检查账号或密码", o.str("code"))
    }

    /** POST /api/auth/register {username,password,displayName,captchaToken} → 注册新账号（需消费滑动验证码票据） */
    suspend fun register(
        username: String,
        password: String,
        displayName: String,
        captchaToken: String,
    ) = withContext(Dispatchers.IO) {
        val body = """{"username":${jsonStr(username.trim())},"password":${jsonStr(password)},"displayName":${jsonStr(displayName.trim().ifBlank { username.trim() })},"captchaToken":${jsonStr(captchaToken)}}"""
        val o = parse(post("/api/auth/register", body)) ?: throw ApiError("注册响应异常")
        if (o.bool("ok") == false) {
            throw ApiError(o.str("error") ?: "注册失败", o.str("code"))
        }
    }

    /** POST /api/auth/reset-password {token, password} → 使用重置令牌或完整重置链接设置新密码 */
    suspend fun resetPasswordByToken(rawTokenOrUrl: String, newPassword: String) = withContext(Dispatchers.IO) {
        val cleanToken = extractResetToken(rawTokenOrUrl)
        if (cleanToken.isBlank()) throw ApiError("请输入有效的重置链接或令牌")
        val o = parse(post("/api/auth/reset-password", """{"token":${jsonStr(cleanToken)},"password":${jsonStr(newPassword)}}"""))
        if (o?.bool("ok") == false) {
            throw ApiError(o.str("error") ?: "重置密码失败")
        }
    }

    private fun extractResetToken(raw: String): String {
        val s = raw.trim()
        val idx = s.indexOf("token=", ignoreCase = true)
        if (idx >= 0) {
            return s.substring(idx + 6).substringBefore('&').substringBefore('#').trim()
        }
        return s
    }

    /** GET /api/docs?page&size&sort&category → Spring Page {content[], totalElements}
     *  category 为空表示不筛（N83：桌面文章列表此前没有分类筛选，与 Web 端不一致）。 */
    suspend fun docs(token: String, page: Int = 0, size: Int = 30, sort: String = "latest", category: String? = null): DocPage = withContext(Dispatchers.IO) {
        val cat = category?.trim().orEmpty()
        val catParam = if (cat.isEmpty()) "" else "&category=" + java.net.URLEncoder.encode(cat, "UTF-8")
        val o = parse(getAuth("/api/docs?page=$page&size=$size&sort=$sort$catParam", token))
            ?: throw ApiError("文章列表响应异常")
        val arr = (o["content"] as? JsonArray) ?: throw ApiError("文章列表响应异常")
        val items = arr.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            val rawContent = j.str("content")
            DocSummary(
                id = id,
                title = j.str("title").orEmpty(),
                ownerName = j.str("ownerName").orEmpty(),
                updatedAt = j.str("updatedAt").orEmpty(),
                views = j.int("views") ?: 0,
                category = j.str("category"),
                snippet = j.str("snippet") ?: rawContent?.let { plainText(it) },
                coverUrl = extractFirstImgUrl(rawContent, base),
                pinned = j.bool("pinned") ?: false,
                hot = j.bool("hot") ?: false,
                likes = j.int("likes") ?: 0,
            )
        }
        DocPage(items, (o["totalElements"] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull ?: items.size.toLong())
    }

    /** GET /api/docs/{id} → 文章详情（content 为 HTML；后端每次打开会 +1 浏览量） */
    suspend fun doc(token: String, id: Long): DocDetail = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/docs/$id", token)) ?: throw ApiError("文章响应异常")
        DocDetail(
            id = id,
            title = o.str("title").orEmpty(),
            content = o.str("content").orEmpty(),
            ownerName = o.str("ownerName"),
            ownerUsername = o.str("ownerUsername").orEmpty(),
            ownerId = o.long("ownerId"),
            category = o.str("category"),
            tags = o.str("tags"),
            status = o.str("status"),
            updatedAt = o.str("updatedAt"),
            createdAt = o.str("createdAt"),
            views = o.int("views") ?: 0,
            likes = o.int("likes") ?: 0,
        )
    }

    /** GET /api/docs/{id}/breadcrumb → [{id,title}]（根→…→自身；平铺文档返回空） */
    suspend fun docBreadcrumb(token: String, id: Long): List<CrumbItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/docs/$id/breadcrumb", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val cid = j.long("id") ?: return@mapNotNull null
            CrumbItem(cid, j.str("title").orEmpty())
        }
    }

    // ---- 点赞 / 收藏（POST 切换、GET 我的 id 集合；口径同 Web 端 api/kb.js）----

    /** POST /api/likes/{id} → (是否已赞, 当前点赞数) */
    suspend fun toggleLike(token: String, id: Long): Pair<Boolean, Int> = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/likes/$id", token)) ?: throw ApiError("点赞响应异常")
        (o.bool("liked") ?: false) to (o.int("likes") ?: 0)
    }

    /** GET /api/likes/mine/ids → 我点过赞的文章 id 集合 */
    suspend fun myLikeIds(token: String): Set<Long> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/likes/mine/ids", token)) }.getOrNull()
        (e as? JsonArray).orEmpty().mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull }.toSet()
    }

    /** POST /api/favorites/{id} → 是否已收藏 */
    suspend fun toggleFavorite(token: String, id: Long): Boolean = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/favorites/$id", token)) ?: throw ApiError("收藏响应异常")
        o.bool("favorited") ?: false
    }

    /** GET /api/favorites/mine/ids → 我收藏的文章 id 集合 */
    suspend fun myFavoriteIds(token: String): Set<Long> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/favorites/mine/ids", token)) }.getOrNull()
        (e as? JsonArray).orEmpty().mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull }.toSet()
    }

    /** GET /api/favorites/mine → 我收藏的已发布文档（按收藏时间倒序；字段按需取，缺省不报错） */
    suspend fun favoriteDocs(token: String): List<DocSummary> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/favorites/mine", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            DocSummary(
                id = id,
                title = j.str("title").orEmpty(),
                ownerName = j.str("ownerName").orEmpty(),
                updatedAt = j.str("updatedAt").orEmpty(),
                views = j.int("views") ?: 0,
                category = j.str("category"),
                snippet = j.str("snippet"),
            )
        }
    }

    /** GET /api/favorites/groups → [{name, count}]（按数量倒序） */
    suspend fun favoriteGroups(token: String): List<Pair<String, Int>> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/favorites/groups", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val name = j.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            name to (j.int("count") ?: 0)
        }
    }

    /** GET /api/favorites/groups/map → {docId: 分组名} */
    suspend fun favoriteGroupMap(token: String): Map<Long, String> = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/favorites/groups/map", token)) ?: return@withContext emptyMap()
        o.entries.mapNotNull { (k, v) ->
            val id = k.toLongOrNull() ?: return@mapNotNull null
            val g = (v as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            id to g
        }.toMap()
    }

    /** PUT /api/favorites/{docId}/group，group 传空串 = 移出分组（N84） */
    suspend fun setFavoriteGroup(token: String, docId: Long, group: String) {
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/favorites/$docId/group", token, """{"group":${jsonStr(group)}}""")
        }
    }

    /** DELETE /api/favorites/{docId} → 取消收藏（幂等） */
    suspend fun unfavoriteDoc(token: String, docId: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/favorites/$docId", token) }
    }

    /** 私信会话（GET /api/dm/conversations） */
    data class DmConv(
        val peerId: Long,
        val name: String,
        val avatar: String = "",
        val lastMessage: String,
        val lastFromMe: Boolean,
        val lastAt: String,
        val unread: Int,
    )

    /** 私信消息（GET /api/dm/messages，按时间正序返回） */
    data class DmMsg(
        val id: Long,
        val fromId: Long,
        val kind: String,
        val content: String,
        val createdAt: String,
        val read: Boolean,
        val replyId: Long = 0L,
        val replyFrom: Long = 0L,
        val replyText: String = "",
    )

    data class DmMeProfile(val id: Long, val name: String, val avatar: String)

    data class UserProfile(
        val id: Long = 0L,
        val username: String = "",
        val displayName: String = "",
        val avatar: String = "",
        val avatarPending: String? = null,
        val bio: String = "",
        val gender: String = "",
        val email: String = "",
        val role: String = "",
        val departmentName: String = "",
        val position: String = "",
        val employeeNo: String = "",
    )

    private fun parseUserProfile(o: JsonObject): UserProfile = UserProfile(
        id = o.long("id") ?: 0L,
        username = o.str("username").orEmpty(),
        displayName = o.str("displayName").orEmpty().ifBlank { o.str("username").orEmpty() },
        avatar = o.str("avatar").orEmpty(),
        avatarPending = o.str("avatarPending")?.takeIf { it.isNotBlank() },
        bio = o.str("bio").orEmpty(),
        gender = o.str("gender").orEmpty(),
        email = o.str("email").orEmpty(),
        role = o.str("role").orEmpty(),
        departmentName = o.str("departmentName").orEmpty(),
        position = o.str("position").orEmpty(),
        employeeNo = o.str("employeeNo").orEmpty(),
    )

    /** GET /api/auth/me → 完整个人资料（含昵称、头像、待审头像、简介、性别、组织信息） */
    suspend fun myProfile(token: String): UserProfile = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/auth/me", token)) ?: throw ApiError("资料响应异常")
        parseUserProfile(o)
    }

    /**
     * POST /api/files → 通用图片上传（用于头像/正文插图，不污染「我的文件」列表），
     * 返回图片 URL（如 /uploads/2026/... 或 /cos/...）。
     */
    suspend fun uploadInlineImage(token: String, file: java.io.File, mime: String): String =
        withContext(Dispatchers.IO) {
            val boundary = "----kbav" + System.nanoTime()
            val body = java.io.ByteArrayOutputStream()
            fun w(s: String) { body.write(s.toByteArray(Charsets.UTF_8)) }
            val safeName = file.name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").ifBlank { "avatar.png" }
            w("--$boundary\r\n")
            w("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n")
            w("Content-Type: $mime\r\n\r\n")
            body.write(file.readBytes())
            w("\r\n--$boundary--\r\n")
            val resp = sendAuth(
                "POST", uri("/api/files"), token,
                body.toByteArray(), "multipart/form-data; boundary=$boundary",
                60, HttpResponse.BodyHandlers.ofString(),
            )
            if (resp.statusCode() == 401) throw ApiError("登录已过期，请重新登录")
            if (resp.statusCode() >= 400) {
                throw ApiError(parse(resp.body())?.str("error") ?: parse(resp.body())?.str("message") ?: "上传失败（${resp.statusCode()}）")
            }
            val root = parse(resp.body()) ?: throw ApiError("图片上传返回异常")
            val dataObj = root["data"] as? JsonObject
            val url = dataObj?.str("url").orEmpty().ifBlank { root.str("url").orEmpty() }
            url.takeIf { it.isNotBlank() } ?: throw ApiError("图片上传未返回地址")
        }

    /**
     * PUT /api/auth/profile → 更新个人资料。
     * 注意：仅当用户确实更换或清空了头像时才传 avatar 字段（null 表示不改头像，避免重复触发头像审核）。
     */
    suspend fun updateMyProfile(
        token: String,
        displayName: String,
        bio: String,
        gender: String,
        avatar: String? = null,
    ): UserProfile = withContext(Dispatchers.IO) {
        val sb = StringBuilder("{")
        sb.append("\"displayName\":").append(jsonStr(displayName.trim()))
        sb.append(",\"bio\":").append(jsonStr(bio.trim()))
        sb.append(",\"gender\":").append(jsonStr(gender))
        if (avatar != null) {
            sb.append(",\"avatar\":").append(jsonStr(avatar))
        }
        sb.append("}")
        val o = parse(authReq("PUT", "/api/auth/profile", token, sb.toString())) ?: throw ApiError("资料保存响应异常")
        parseUserProfile(o)
    }

    /** POST /api/auth/change-password {oldPassword, newPassword} → 修改当前登录密码
     *  业务失败是 HTTP 200 + {ok:false, error}（原密码错误、密码太弱等），必须判 ok 否则误报成功（N183） */
    suspend fun changePassword(token: String, oldPassword: String, newPassword: String) {
        withContext(Dispatchers.IO) {
            val body = authReq(
                "POST",
                "/api/auth/change-password",
                token,
                """{"oldPassword":${jsonStr(oldPassword)},"newPassword":${jsonStr(newPassword)}}""",
            )
            val o = parse(body)
            if (o?.bool("ok") == false) throw ApiError(o.str("error") ?: "修改密码失败")
        }
    }

    // ---------- 登录设备 / 会话管理（N181）----------

    data class LoginDevice(
        val id: Long,
        val device: String = "",
        val ip: String = "",
        val userAgent: String = "",
        val createdAt: String = "",
        val lastActiveAt: String = "",
        val current: Boolean = false,
    )

    /** GET /api/auth/sessions → 当前账号仍在登录的设备列表 */
    suspend fun loginSessions(token: String): List<LoginDevice> = withContext(Dispatchers.IO) {
        val body = authReq("GET", "/api/auth/sessions", token)
        val arr = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonArray
            ?: throw ApiError("登录设备响应异常")
        arr.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            LoginDevice(
                id = j.long("id") ?: return@mapNotNull null,
                device = j.str("device").orEmpty(),
                ip = j.str("ip").orEmpty(),
                userAgent = j.str("userAgent").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
                lastActiveAt = j.str("lastActiveAt").orEmpty(),
                current = j.bool("current") ?: false,
            )
        }
    }

    /** DELETE /api/auth/sessions/{id} → 下线指定设备 */
    suspend fun revokeLoginSession(token: String, id: Long) = withContext(Dispatchers.IO) {
        val o = parse(authReq("DELETE", "/api/auth/sessions/$id", token))
        if (o?.bool("ok") == false) throw ApiError(o.str("error") ?: "下线失败")
    }

    /** DELETE /api/auth/sessions/others → 下线除当前设备外的全部设备，返回撤销条数 */
    suspend fun revokeOtherSessions(token: String): Int = withContext(Dispatchers.IO) {
        val o = parse(authReq("DELETE", "/api/auth/sessions/others", token))
        if (o?.bool("ok") == false) throw ApiError(o.str("error") ?: "下线失败")
        o?.int("revoked") ?: 0
    }

    // ---------- 注销账号（N179）：DELETE /api/auth/me（密码二次确认）----------
    suspend fun deleteAccount(token: String, password: String) = withContext(Dispatchers.IO) {
        val body = """{"password":${jsonStr(password)}}"""
        val o = parse(authReq("DELETE", "/api/auth/me", token, body))
        if (o?.bool("ok") == false) throw ApiError(o.str("error") ?: "注销失败")
    }

    // ---------- 个人 API 密钥（/api/me/api-keys）----------

    data class MyApiKey(
        val id: Long,
        val name: String = "",
        val prefix: String = "",
        val scopes: String = "",
        val allowedIps: String = "",
        val expiresAt: String = "",
        val lastUsedAt: String = "",
        val revoked: Boolean = false,
    )

    suspend fun myApiKeys(token: String): List<MyApiKey> = withContext(Dispatchers.IO) {
        val body = authReq("GET", "/api/me/api-keys", token)
        val arr = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonArray
            ?: throw ApiError("密钥列表响应异常")
        arr.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            MyApiKey(
                id = j.long("id") ?: return@mapNotNull null,
                name = j.str("name").orEmpty(),
                prefix = j.str("prefix").orEmpty(),
                scopes = j.str("scopes").orEmpty(),
                allowedIps = j.str("allowedIps").orEmpty(),
                expiresAt = j.str("expiresAt").orEmpty(),
                lastUsedAt = j.str("lastUsedAt").orEmpty(),
                revoked = j.bool("revoked") ?: false,
            )
        }
    }

    /** POST /api/me/api-keys → 返回明文密钥（只此一次） */
    suspend fun createMyApiKey(
        token: String,
        name: String,
        scopes: List<String> = emptyList(),
        allowedIps: List<String> = emptyList(),
        expiresInDays: Int? = null,
    ): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.append("{\"name\":").append(jsonStr(name))
        sb.append(",\"scopes\":[").append(scopes.joinToString(",") { jsonStr(it) }).append("]")
        sb.append(",\"allowedIps\":[").append(allowedIps.joinToString(",") { jsonStr(it) }).append("]")
        if (expiresInDays != null) sb.append(",\"expiresInDays\":").append(expiresInDays)
        sb.append("}")
        val o = parse(authReq("POST", "/api/me/api-keys", token, sb.toString()))
        if (o?.bool("ok") == false) throw ApiError(o.str("error") ?: "创建失败")
        o?.str("key")?.takeIf { it.isNotBlank() } ?: throw ApiError("创建响应异常")
    }

    /** DELETE /api/me/api-keys/{id} → 吊销密钥 */
    suspend fun revokeMyApiKey(token: String, id: Long) = withContext(Dispatchers.IO) {
        val o = parse(authReq("DELETE", "/api/me/api-keys/$id", token))
        if (o?.bool("ok") == false) throw ApiError(o.str("error") ?: "吊销失败")
    }

    data class EmailBindStatus(
        val email: String = "",
        val verified: Boolean = false,
        val notifyEnabled: Boolean = false,
        val mailConfigured: Boolean = true,
    )

    /** GET /api/account/email/status → 当前账号安全邮箱绑定与通知开关状态 */
    suspend fun emailStatus(token: String): EmailBindStatus = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/account/email/status", token)) ?: return@withContext EmailBindStatus()
        EmailBindStatus(
            email = o.str("email").orEmpty(),
            verified = o.bool("verified") ?: false,
            notifyEnabled = o.bool("notifyEnabled") ?: false,
            mailConfigured = o.bool("mailConfigured") ?: true,
        )
    }

    /** POST /api/account/email/send-code {email} → 发送 6 位绑定验证码 */
    suspend fun sendEmailCode(token: String, email: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/account/email/send-code", token, """{"email":${jsonStr(email.trim())}}""")
        }
    }

    /** POST /api/account/email/verify {email, code} → 校验验证码并绑定 */
    suspend fun verifyEmailCode(token: String, email: String, code: String) {
        withContext(Dispatchers.IO) {
            authReq(
                "POST",
                "/api/account/email/verify",
                token,
                """{"email":${jsonStr(email.trim())},"code":${jsonStr(code.trim())}}""",
            )
        }
    }

    /** POST /api/account/email/unbind → 解绑安全邮箱 */
    suspend fun unbindEmail(token: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/account/email/unbind", token)
        }
    }

    /** PUT /api/auth/profile {emailNotifyEnabled} → 切换邮件同步通知 */
    suspend fun setEmailNotify(token: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/auth/profile", token, """{"emailNotifyEnabled":$enabled}""")
        }
    }

    suspend fun dmMeProfile(token: String): DmMeProfile? = withContext(Dispatchers.IO) {
        try {
            val o = Json.parseToJsonElement(getAuth("/api/auth/me", token)).jsonObject
            val id = o.long("id")?.takeIf { it > 0L } ?: return@withContext null
            val name = o.str("displayName").orEmpty().ifBlank { o.str("username").orEmpty() }
            val avatar = o.str("avatar").orEmpty()
            DmMeProfile(id, name, avatar)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            // 侧栏头像等非关键信息加载失败不阻断界面；协程取消必须继续上抛
            null
        }
    }

    suspend fun dmConversations(token: String, archived: Boolean = false): List<DmConv> = withContext(Dispatchers.IO) {
        // 不吞异常：调用方有「会话加载失败」分支，吞掉之后网络故障会显示成「没有会话」。
        // 解析失败也照实抛，交给同一套错误处理。
        val e = Json.parseToJsonElement(getAuth("/api/dm/conversations?archived=$archived", token))
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            DmConv(
                peerId = j.long("peerId") ?: return@mapNotNull null,
                name = j.str("name").orEmpty(),
                avatar = j.str("avatar").orEmpty(),
                lastMessage = j.str("lastMessage").orEmpty(),
                lastFromMe = j.bool("lastFromMe") ?: false,
                lastAt = j.str("lastAt").orEmpty(),
                unread = j.int("unread") ?: 0,
            )
        }
    }

    /** POST /api/dm/conversations/{peerId}/archive {archived} → 归档或取消归档会话 */
    suspend fun dmArchiveConv(token: String, peerId: Long, archived: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/dm/conversations/$peerId/archive", token, """{"archived":$archived}""")
        }
    }

    /** DELETE /api/dm/conversations/{peerId} → 删除本人视角的私信会话 */
    suspend fun dmDeleteConv(token: String, peerId: Long) {
        withContext(Dispatchers.IO) {
            authReq("DELETE", "/api/dm/conversations/$peerId", token)
        }
    }

    suspend fun dmMessages(token: String, peerId: Long, beforeId: Long? = null, size: Int = 30): List<DmMsg> =
        withContext(Dispatchers.IO) {
            val before = if (beforeId == null) "" else "&beforeId=$beforeId"
            val e = Json.parseToJsonElement(getAuth("/api/dm/messages?peerId=$peerId&size=$size$before", token))
            (e as? JsonArray).orEmpty().mapNotNull { item ->
                val j = item as? JsonObject ?: return@mapNotNull null
                DmMsg(
                    id = j.long("id") ?: return@mapNotNull null,
                    fromId = j.long("fromId") ?: 0L,
                    kind = j.str("kind").orEmpty(),
                    content = j.str("content").orEmpty(),
                    createdAt = j.str("createdAt").orEmpty(),
                    read = j.bool("read") ?: false,
                    replyId = j.long("replyId") ?: 0L,
                    replyFrom = j.long("replyFrom") ?: 0L,
                    replyText = j.str("replyText").orEmpty(),
                )
            }
        }

    private val dmMaxImageBytes = 10 * 1024 * 1024
    private val dmFileNameSanitize = Regex("[^\\p{L}\\p{N}._-]")

    /** GET /api/dm/attachment?key=<dm:...> → 私有私信图片字节（带登录态鉴权、跨源跳转剥离 token、流式限 10MB） */
    suspend fun dmAttachmentBytes(token: String, key: String): ByteArray = withContext(Dispatchers.IO) {
        val enc = java.net.URLEncoder.encode(key, "UTF-8")
        val resp = sendAuth(
            "GET", uri("/api/dm/attachment?key=$enc"), token,
            null, null, 20, HttpResponse.BodyHandlers.ofInputStream(),
        )
        resp.body()?.use { input ->
            if (resp.statusCode() !in 200..299) throw ApiError("图片加载失败（HTTP ${resp.statusCode()}）")
            val bytes = input.readNBytes(dmMaxImageBytes + 1)
            if (bytes.size > dmMaxImageBytes) throw ApiError("图片体积超过 10MB")
            return@withContext bytes
        }
        throw ApiError("图片加载失败：响应为空")
    }

    /** POST /api/dm/attachment (multipart file) → {ok, ref:"dm:<name>"}：上传私信图片后随 IMAGE 消息发送 */
    suspend fun dmUploadAttachment(token: String, file: java.io.File, mime: String): String =
        withContext(Dispatchers.IO) {
            if (!file.isFile) throw ApiError("图片文件不存在")
            if (file.length() > dmMaxImageBytes) throw ApiError("图片体积超过 10MB")
            val boundary = "----kbdm" + System.nanoTime()
            val body = java.io.ByteArrayOutputStream()
            fun w(str: String) { body.write(str.toByteArray(Charsets.UTF_8)) }
            val safeName = file.name.replace(dmFileNameSanitize, "_").ifBlank { "image.png" }
            val safeMime = mime.filter { it.isLetterOrDigit() || it in "/-+." }.ifBlank { "application/octet-stream" }
            w("--$boundary\r\n")
            w("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n")
            w("Content-Type: $safeMime\r\n\r\n")
            file.inputStream().use { input -> input.copyTo(body) }
            w("\r\n--$boundary--\r\n")
            val resp = sendAuth(
                "POST", uri("/api/dm/attachment"), token,
                body.toByteArray(), "multipart/form-data; boundary=$boundary",
                60, HttpResponse.BodyHandlers.ofString(),
            )
            if (resp.statusCode() == 401) throw ApiError("登录已过期，请重新登录")
            if (resp.statusCode() >= 400) {
                throw ApiError(parse(resp.body())?.str("error") ?: "图片上传失败（${resp.statusCode()}）")
            }
            parse(resp.body())?.str("ref")?.takeIf { it.isNotBlank() }
                ?: throw ApiError("图片上传返回异常")
        }
    /** GET /api/users/search?q= → 选人发起私信（排除自己） */
    suspend fun searchUsers(token: String, q: String): List<UserPick> = withContext(Dispatchers.IO) {
        val enc = java.net.URLEncoder.encode(q, "UTF-8")
        val e = Json.parseToJsonElement(getAuth("/api/users/search?q=$enc", token))
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            UserPick(id, j.str("displayName").orEmpty().ifBlank { j.str("username").orEmpty() })
        }
    }

    data class UserPick(val id: Long, val name: String)

    /** DELETE /api/dm/messages/{id} → 撤回自己 2 分钟内发的消息 */
    suspend fun dmRecall(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/dm/messages/$id", token) }
    }

    /** POST /api/dm/read {peerId} → 把与某人的消息标为已读（打开会话时调用） */
    suspend fun dmMarkRead(token: String, peerId: Long) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/dm/read", token, """{"peerId":$peerId}""")
        }
    }

    /** POST /api/dm/messages {toId, content, kind, replyId?} → 发送私信 */
    suspend fun dmSend(
        token: String,
        toId: Long,
        content: String,
        kind: String = "TEXT",
        replyId: Long? = null,
    ) {
        val replyPart = if (replyId != null && replyId > 0) ""","replyId":$replyId""" else ""
        withContext(Dispatchers.IO) {
            authReq(
                "POST",
                "/api/dm/messages",
                token,
                """{"toId":$toId,"content":${jsonStr(content)},"kind":${jsonStr(kind)}$replyPart}""",
            )
        }
    }

    /** 复习卡片（GET /api/flashcards、/api/flashcards/due） */
    data class CardItem(
        val id: Long,
        val front: String,
        val back: String,
        val source: String,
        val intervalDays: Int,
        val dueAt: String,
        val easeFactor: Double = 2.5,
        val reps: Int = 0,
        val lapses: Int = 0,
        val lastReviewedAt: String = "",
        val createdAt: String = "",
    )

    /** 卡片统计（GET /api/flashcards/summary） */
    data class CardSummary(val total: Int, val due: Int, val learned: Int, val newCount: Int)

    private fun parseCardItem(j: JsonObject): CardItem? {
        val id = j.long("id") ?: return null
        return CardItem(
            id = id,
            front = j.str("front").orEmpty(),
            back = j.str("back").orEmpty(),
            source = j.str("source").orEmpty(),
            intervalDays = j.int("intervalDays") ?: 0,
            dueAt = j.str("dueAt").orEmpty(),
            easeFactor = j.str("easeFactor")?.toDoubleOrNull() ?: 2.5,
            reps = j.int("reps") ?: 0,
            lapses = j.int("lapses") ?: 0,
            lastReviewedAt = j.str("lastReviewedAt").orEmpty(),
            createdAt = j.str("createdAt").orEmpty(),
        )
    }

    suspend fun flashcardsAll(token: String): List<CardItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/flashcards", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            parseCardItem(j)
        }
    }

    suspend fun flashcardsDue(token: String): List<CardItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/flashcards/due", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            parseCardItem(j)
        }
    }

    suspend fun flashcardSummary(token: String): CardSummary = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/flashcards/summary", token)) ?: return@withContext CardSummary(0, 0, 0, 0)
        CardSummary(
            total = o.int("total") ?: 0,
            due = o.int("due") ?: 0,
            learned = o.int("learned") ?: 0,
            newCount = o.int("new") ?: 0,
        )
    }

    /** POST /api/flashcards → 新建卡片 */
    suspend fun createFlashcard(token: String, front: String, back: String, source: String = ""): CardItem =
        withContext(Dispatchers.IO) {
            val body = buildString {
                append("""{"front":${jsonStr(front)},"back":${jsonStr(back)}""")
                if (source.isNotBlank()) append(""","source":${jsonStr(source)}""")
                append("}")
            }
            val o = parse(authReq("POST", "/api/flashcards", token, body))
                ?: throw ApiError("创建卡片响应异常")
            parseCardItem(o) ?: throw ApiError("创建卡片响应异常")
        }

    /** PUT /api/flashcards/{id} → 更新卡片 */
    suspend fun updateFlashcard(token: String, id: Long, front: String, back: String, source: String = ""): CardItem =
        withContext(Dispatchers.IO) {
            val body = """{"front":${jsonStr(front)},"back":${jsonStr(back)},"source":${jsonStr(source)}}"""
            val o = parse(authReq("PUT", "/api/flashcards/$id", token, body))
                ?: throw ApiError("保存卡片响应异常")
            parseCardItem(o) ?: throw ApiError("保存卡片响应异常")
        }

    /** DELETE /api/flashcards/{id} → 删除卡片 */
    suspend fun deleteFlashcard(token: String, id: Long) {
        withContext(Dispatchers.IO) {
            authReq("DELETE", "/api/flashcards/$id", token)
        }
    }

    /** POST /api/flashcards/{id}/review {grade} → grade: again / hard / good / easy */
    suspend fun reviewFlashcard(token: String, id: Long, grade: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/flashcards/$id/review", token, """{"grade":${jsonStr(grade)}}""")
        }
    }

    /** GET /api/points/log → 我的积分明细（最近 50 条，按时间倒序） */
    data class PointLogRow(
        val id: Long,
        val delta: Int,
        val type: String,
        val reason: String,
        val balance: Int,
        val createdAt: String,
    )

    suspend fun pointsLog(token: String): List<PointLogRow> = withContext(Dispatchers.IO) {
        val e = Json.parseToJsonElement(getAuth("/api/points/log", token))
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            PointLogRow(
                id = j.long("id") ?: return@mapNotNull null,
                delta = j.int("delta") ?: 0,
                type = j.str("type").orEmpty(),
                reason = j.str("reason").orEmpty(),
                balance = j.int("balance") ?: 0,
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
    }

    /** 徽章墙一行 */
    data class BadgeRow(
        val id: String,
        val name: String,
        val desc: String,
        val icon: String,
        val color: String = "",
        val tier: String = "",
        val metric: String = "",
        val earned: Boolean,
        val current: Long,
        val threshold: Long,
        val progress: Int,
        val worn: Boolean,
    )

    /** 徽章墙：全部定义 + 获得状态 + 进度 */
    data class BadgeWall(val badges: List<BadgeRow>, val earned: Int, val total: Int)

    /** GET /api/badges → { badges:[…], earned, total, wornBadges } */
    suspend fun badgeWall(token: String): BadgeWall = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/badges", token))
            ?: throw IllegalStateException("徽章数据格式异常，请稍后重试")
        val rows = (o["badges"] as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            // 没有 id 的行直接丢掉：LazyColumn 用 id 当 key，缺字段会让所有行都变成 ""，
            // 一渲染就是 duplicate key 崩溃（其它面板也是这么处理的）
            val badgeId = j.str("id").orEmpty()
            if (badgeId.isBlank()) return@mapNotNull null
            BadgeRow(
                id = badgeId,
                name = j.str("name").orEmpty(),
                desc = j.str("desc").orEmpty(),
                icon = j.str("icon").orEmpty(),
                color = j.str("color").orEmpty(),
                tier = j.str("tier").orEmpty(),
                metric = j.str("metric").orEmpty(),
                earned = j.bool("earned") ?: false,
                current = j.long("current") ?: 0,
                threshold = j.long("threshold") ?: 0,
                progress = j.int("progress") ?: 0,
                worn = j.bool("worn") ?: false,
            )
        }
        BadgeWall(rows, o.int("earned") ?: 0, o.int("total") ?: rows.size)
    }

    /** POST /api/badges/wear {badgeId} → 佩戴或卸下已获得徽章（传空串清空全部佩戴），返回最新已佩戴列表 */
    suspend fun wearBadge(token: String, badgeId: String): List<String> = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/badges/wear", token, """{"badgeId":${jsonStr(badgeId)}}"""))
            ?: throw ApiError("徽章佩戴响应异常")
        (o["wornBadges"] as? JsonArray).orEmpty().mapNotNull {
            (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() }
        }
    }
    data class RankRow(val rank: Int, val username: String, val displayName: String, val points: Long)

    /** 排行榜：前 20 名 + 当前用户名次 */
    data class RankingData(val top: List<RankRow>, val myRank: Int, val myPoints: Long, val total: Long)

    /** GET /api/points/ranking → { top:[{rank,username,displayName,points}], me:{rank,points}, total } */
    suspend fun pointsRanking(token: String): RankingData = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/points/ranking", token)) ?: return@withContext RankingData(emptyList(), 0, 0, 0)
        val top = (o["top"] as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            RankRow(
                rank = j.int("rank") ?: 0,
                username = j.str("username").orEmpty(),
                displayName = j.str("displayName").orEmpty(),
                points = j.long("points") ?: 0,
            )
        }
        val me = o["me"] as? JsonObject
        RankingData(
            top = top,
            myRank = me?.int("rank") ?: 0,
            myPoints = me?.long("points") ?: 0,
            total = o.long("total") ?: 0,
        )
    }

    // ---- 评论（列表公开；发表/点赞/删除需登录）----

    /** GET /api/docs/{id}/comments → 评论列表（content 为 HTML） */
    suspend fun docComments(token: String, id: Long): List<CommentItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/docs/$id/comments", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val cid = j.long("id") ?: return@mapNotNull null
            CommentItem(
                id = cid,
                parentId = j.long("parentId"),
                userId = j.long("userId"),
                username = j.str("username").orEmpty(),
                displayName = j.str("displayName"),
                content = j.str("content").orEmpty(),
                likes = j.int("likes") ?: 0,
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
    }

    /**
     * POST /api/docs/{id}/comments {content} → 新评论。
     * [parentId] 非空表示回复；与 Web 端一致，回复统一挂到**顶层评论**（最多两层）。
     */
    suspend fun addDocComment(token: String, id: Long, content: String, parentId: Long? = null): CommentItem = withContext(Dispatchers.IO) {
        val body = if (parentId != null) {
            """{"content":${jsonStr(content)},"parentId":$parentId}"""
        } else {
            """{"content":${jsonStr(content)}}"""
        }
        val o = parse(authReq("POST", "/api/docs/$id/comments", token, body))
            ?: throw ApiError("评论响应异常")
        CommentItem(
            id = o.long("id") ?: 0L,
            parentId = o.long("parentId"),
            userId = o.long("userId"),
            username = o.str("username").orEmpty(),
            displayName = o.str("displayName"),
            content = o.str("content").orEmpty(),
            likes = o.int("likes") ?: 0,
            createdAt = o.str("createdAt").orEmpty(),
        )
    }

    /**
     * POST /api/reports → 举报内容。
     * targetType：DOC / POST / COMMENT / DM / USER / FEEDBACK；reason 必填（≤120 字），detail 选填（≤2000 字）。
     */
    suspend fun reportContent(
        token: String,
        targetType: String,
        targetId: Long,
        reason: String,
        detail: String = "",
    ) {
        val body = """{"targetType":${jsonStr(targetType.uppercase())},"targetId":$targetId,"reason":${jsonStr(reason)},"detail":${jsonStr(detail)}}"""
        withContext(Dispatchers.IO) { authReq("POST", "/api/reports", token, body) }
    }

    /** POST /api/comments/{id}/like → (是否已赞, 当前赞数) */
    suspend fun toggleCommentLike(token: String, id: Long): Pair<Boolean, Int> = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/comments/$id/like", token)) ?: throw ApiError("点赞响应异常")
        (o.bool("liked") ?: false) to (o.int("likes") ?: 0)
    }

    /** GET /api/comments/my-likes → 我点过赞的评论 id 集合 */
    suspend fun myCommentLikes(token: String): Set<Long> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/comments/my-likes", token)) }.getOrNull()
        (e as? JsonArray).orEmpty().mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull }.toSet()
    }

    /** DELETE /api/comments/{id}（仅自己的评论；失败信息直接透出） */
    suspend fun deleteComment(token: String, id: Long) = withContext(Dispatchers.IO) {
        authReq("DELETE", "/api/comments/$id", token)
    }

    /** GET /api/auth/me → (当前用户 id, 角色)，用于阅读页「编辑」按钮权限判定。 */
    suspend fun me(token: String): Pair<Long, String> = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/auth/me", token)) ?: throw ApiError("登录状态读取失败")
        (o.long("id") ?: 0L) to o.str("role").orEmpty()
    }

    /** 读取当前账号的后台准入快照：ADMIN 角色、持有后台权限码，或担任任意部门负责人（deptLeader）。 */
    suspend fun adminAccess(token: String): AdminAccess = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/auth/me", token)) ?: return@withContext AdminAccess()
        val isAdmin = o.str("role")?.equals("ADMIN", ignoreCase = true) == true
        val deptLeader = o.bool("deptLeader") == true
        val perms = o.str("permissions").orEmpty().split(',')
            .map { it.trim().uppercase() }
            .filter { it in ADMIN_ENTRY_PERMS }
            .toSet()
        AdminAccess(
            canSeeAdmin = isAdmin || perms.isNotEmpty() || deptLeader,
            isAdmin = isAdmin,
            perms = perms,
            deptLeader = deptLeader,
        )
    }

    /** 是否应显示「管理」入口：ADMIN 角色、持有任一后台权限码，或担任部门负责人。 */
    suspend fun canSeeAdmin(token: String): Boolean = adminAccess(token).canSeeAdmin

    private companion object {
        /** 官方桌面客户端 UA：后端据此识别原生客户端（不再把默认 Java-http-client 当脚本告警），登录滑块豁免同口径 */
        const val USER_AGENT: String = "KbDesktop/1.1"
        val ADMIN_ENTRY_PERMS = setOf(
            "USER_MANAGE", "AI_MANAGE", "DOC_REVIEW", "ANNOUNCEMENT_MANAGE", "POST_MANAGE",
            "STATS_VIEW", "BANNED_WORDS_MANAGE", "TAXONOMY_MANAGE", "AUDIT_VIEW", "LOGIN_LOG_VIEW",
            "EXAM_MANAGE", "CORE_MAINTAIN", "SOFTWARE_MANAGE", "AVATAR_REVIEW", "ASSET_MANAGE",
            "COURSE_MANAGE", "SHARE_VIEW", "SITE_FEATURE_MANAGE",
            "SITE_SETTINGS_MANAGE", "SSO_MANAGE", "SYSTEM_STATUS_VIEW", "DOC_EXPORT",
            "BLACKLIST_MANAGE", "ADMIN_VIEW",
        )
    }

    /** GET /api/docs/{id}/related?limit=4 → 相关文档（同分类 + 标签重叠，公开接口） */
    suspend fun docRelated(token: String, id: Long, limit: Int = 4): List<DocSummary> =
        withContext(Dispatchers.IO) {
            val e = runCatching {
                Json.parseToJsonElement(getAuth("/api/docs/$id/related?limit=$limit", token))
            }.getOrNull() ?: return@withContext emptyList()
            (e as? JsonArray).orEmpty().mapNotNull { item ->
                val j = item as? JsonObject ?: return@mapNotNull null
                val did = j.long("id") ?: return@mapNotNull null
                DocSummary(
                    id = did,
                    title = j.str("title").orEmpty(),
                    ownerName = j.str("ownerName").orEmpty(),
                    updatedAt = j.str("updatedAt").orEmpty(),
                    views = j.int("views") ?: 0,
                    category = j.str("category"),
                    snippet = null,
                )
            }
        }

    // ---------------- 站内通知（评论 / @ 提醒） ----------------

    /** 通知项（GET /api/notifications 倒序）。shareId 用于共享文档提及跳转，文章通知为空。 */
    data class NotiItem(
        val id: Long,
        val type: String,
        val actor: String,
        val docId: Long?,
        val shareId: Long?,
        val commentId: Long?,
        val summary: String,
        val read: Boolean,
        val createdAt: String,
    )

    /**
     * 通知列表。`size > 0` 时按页取（N142：后端早已支持 page/size，桌面端以前不传，
     * 每次拉全量；通知攒到几百条后进页面会明显卡顿，且未读角标要等全量下完才准）。
     * `size = 0` 保留「一次拉全」的老行为，供需要完整列表的场景使用。
     */
    suspend fun notifications(token: String, page: Int = 0, size: Int = 0): List<NotiItem> =
        withContext(Dispatchers.IO) {
        val path = if (size > 0) "/api/notifications?page=$page&size=$size" else "/api/notifications"
        val e = runCatching { Json.parseToJsonElement(getAuth(path, token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            NotiItem(
                id = id,
                type = j.str("type").orEmpty(),
                actor = j.str("actor").orEmpty(),
                docId = j.long("docId"),
                shareId = j.long("shareId"),
                commentId = j.long("commentId"),
                summary = j.str("summary").orEmpty(),
                read = j.bool("read") ?: false,
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
    }

    /** GET /api/notifications/unread → 未读数 */
    suspend fun unreadNotifications(token: String): Int = withContext(Dispatchers.IO) {
        parse(getAuth("/api/notifications/unread", token))?.int("count") ?: 0
    }

    /** POST /api/notifications/{id}/read */
    suspend fun markNotificationRead(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/notifications/$id/read", token) }
    }

    /** POST /api/notifications/read-all */
    suspend fun markAllNotificationsRead(token: String) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/notifications/read-all", token) }
    }

    /** DELETE /api/notifications/{id} */
    suspend fun deleteNotification(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/notifications/$id", token) }
    }

    // ---------------- 管理（ADMIN 或细粒度权限；403 文案由后端透出） ----------------

    // ---------------- 我的文章（作者视角；与后台 POST_MANAGE 的 adminDocs 区分） ----------------

    /** GET /api/docs/mine → 我写的文章（含 DRAFT / PENDING / PUBLISHED / BLOCKED） */
    suspend fun myOwnDocs(token: String): List<AdminDocItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/docs/mine", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AdminDocItem(
                id = id,
                title = j.str("title").orEmpty(),
                ownerName = j.str("ownerName").orEmpty(),
                category = j.str("category"),
                status = j.str("status").orEmpty(),
                updatedAt = j.str("updatedAt").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
                views = j.int("views") ?: 0,
            )
        }
    }

    /** POST /api/docs/{id}/submit → 草稿提交审核（普通用户不能自发布，统一转待审核） */
    suspend fun submitDocReview(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/docs/$id/submit", token) }
    }

    /** POST /api/docs/{id}/withdraw → 撤回审核（待审核 → 草稿） */
    suspend fun withdrawDocReview(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/docs/$id/withdraw", token) }
    }

    /** DELETE /api/docs/{id} → 作者删自己的文章（与 admin 删除不是同一路径） */
    suspend fun deleteOwnDoc(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/docs/$id", token) }
    }

    /** 管理：帖子列表（全部状态，POST_MANAGE），服务端分页 */
    suspend fun adminDocsPage(
        token: String,
        keyword: String = "",
        page: Int = 0,
        size: Int = 20,
    ): PageBox<AdminDocItem> = withContext(Dispatchers.IO) {
        val kw = java.net.URLEncoder.encode(keyword, "UTF-8")
        val o = parse(getAuth("/api/admin/docs?page=$page&size=$size&keyword=$kw", token))
            ?: return@withContext PageBox(emptyList(), 0, page, size)
        val arr = (o["content"] as? JsonArray) ?: JsonArray(emptyList())
        val items = arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AdminDocItem(
                id = id,
                title = j.str("title").orEmpty(),
                ownerName = j.str("ownerName").orEmpty(),
                category = j.str("category"),
                status = j.str("status").orEmpty(),
                updatedAt = j.str("updatedAt").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
                views = j.int("views") ?: 0,
                pinned = j.bool("pinned") ?: false,
            )
        }
        PageBox(items, o.long("totalElements") ?: items.size.toLong(), page, size)
    }

    /** POST /api/admin/docs/{id}/pin|unpin → 置顶/取消置顶 */
    suspend fun setDocPinned(token: String, id: Long, pinned: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/docs/$id/" + if (pinned) "pin" else "unpin", token)
        }
    }

    /** POST /api/admin/docs/{id}/block|unblock → 封禁/解封 */
    suspend fun setDocBlocked(token: String, id: Long, blocked: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/docs/$id/" + if (blocked) "block" else "unblock", token)
        }
    }

    /** DELETE /api/admin/docs/{id} → 移入回收站（可恢复） */
    suspend fun moveDocToRecycle(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/docs/$id", token) }
    }

    /** DELETE /api/admin/docs/{id}/purge → 彻底删除（不可恢复，仅回收站里用） */
    suspend fun purgeDoc(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/docs/$id/purge", token) }
    }

    /** 黑名单（被封锁文档）分页：GET /api/admin/docs/blocked?page=&size=（Spring Page） */
    suspend fun adminBlockedDocsPage(token: String, page: Int = 0, size: Int = 15): PageBox<DocSummary> =
        withContext(Dispatchers.IO) {
            val (arr, total) = pageParts(getAuth("/api/admin/docs/blocked?page=$page&size=$size", token))
            val items = arr.mapNotNull { item ->
                val j = item as? JsonObject ?: return@mapNotNull null
                val id = j.long("id") ?: return@mapNotNull null
                DocSummary(
                    id = id,
                    title = j.str("title").orEmpty(),
                    ownerName = j.str("ownerName").orEmpty(),
                    updatedAt = j.str("updatedAt").orEmpty(),
                    views = j.int("views") ?: 0,
                    category = j.str("category"),
                    snippet = j.str("snippet"),
                )
            }
            PageBox(items, total, page, size)
        }

    // ---------- 角色管理（GET/POST/PUT/DELETE /api/admin/roles） ----------

    data class RoleItem(
        val id: Long,
        val name: String,
        val code: String,
        val description: String,
        val permissions: String,
        val builtin: Boolean,
        val sortOrder: Int,
    )

    suspend fun adminRoles(token: String): List<RoleItem> = withContext(Dispatchers.IO) {
        pageArray(getAuth("/api/admin/roles", token)).mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            RoleItem(
                id = id,
                name = j.str("name").orEmpty(),
                code = j.str("code").orEmpty(),
                description = j.str("description").orEmpty(),
                permissions = j.str("permissions").orEmpty(),
                builtin = j.bool("builtin") ?: false,
                sortOrder = j.int("sortOrder") ?: 0,
            )
        }
    }

    private fun roleBody(name: String, code: String, description: String, permissions: List<String>, sortOrder: Int): String =
        "{\"name\":${JsonPrimitive(name)},\"code\":${JsonPrimitive(code)},\"description\":${JsonPrimitive(description)}," +
            "\"permissions\":${JsonPrimitive(permissions.joinToString(","))},\"sortOrder\":$sortOrder}"

    suspend fun createRole(token: String, name: String, code: String, description: String, permissions: List<String>, sortOrder: Int) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/roles", token, roleBody(name, code, description, permissions, sortOrder))
        }
    }

    suspend fun updateRole(token: String, id: Long, name: String, code: String, description: String, permissions: List<String>, sortOrder: Int) {
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/admin/roles/$id", token, roleBody(name, code, description, permissions, sortOrder))
        }
    }

    suspend fun deleteRole(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/roles/$id", token) }
    }

    // ---------- 批量导入用户（POST /api/admin/users/import） ----------
    // 注意：后端**不接收文件**，只接收前端解析好的行数组（项目不想引 Excel 依赖）。
    // dryRun=true 只校验不落库；逐行返回 created / skipped / failed + 原因。

    data class ImportRow(
        val username: String,
        val displayName: String = "",
        val email: String = "",
        val password: String = "",
        val role: String = "",
        val department: String = "",
        val position: String = "",
        val employeeNo: String = "",
    )

    data class ImportLineResult(val line: Int, val username: String, val status: String, val message: String)

    data class ImportSummary(
        val total: Int,
        val created: Int,
        val skipped: Int,
        val failed: Int,
        val results: List<ImportLineResult>,
    )

    suspend fun importUsers(
        token: String,
        rows: List<ImportRow>,
        defaultPassword: String,
        dryRun: Boolean,
        createPersonalSpace: Boolean = false,
    ): ImportSummary = withContext(Dispatchers.IO) {
        val arr = rows.joinToString(",", "[", "]") { r ->
            "{\"username\":${JsonPrimitive(r.username)},\"displayName\":${JsonPrimitive(r.displayName)}," +
                "\"email\":${JsonPrimitive(r.email)},\"password\":${JsonPrimitive(r.password)}," +
                "\"role\":${JsonPrimitive(r.role)},\"department\":${JsonPrimitive(r.department)}," +
                "\"position\":${JsonPrimitive(r.position)},\"employeeNo\":${JsonPrimitive(r.employeeNo)}}"
        }
        val body = "{\"rows\":$arr,\"defaultPassword\":${JsonPrimitive(defaultPassword)},\"dryRun\":$dryRun,\"createPersonalSpace\":$createPersonalSpace}"
        val o = parse(authReq("POST", "/api/admin/users/import", token, body))
            ?: throw ApiError("导入响应异常")
        val results = (o["results"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .map { j ->
                ImportLineResult(
                    line = j.int("line") ?: 0,
                    username = j.str("username").orEmpty(),
                    status = j.str("status").orEmpty(),
                    message = j.str("message").orEmpty(),
                )
            }
        ImportSummary(
            total = o.int("total") ?: rows.size,
            created = o.int("created") ?: 0,
            skipped = o.int("skipped") ?: 0,
            failed = o.int("failed") ?: 0,
            results = results,
        )
    }

    /** DELETE /api/admin/users/{id}（用于清理等场景；批量导入页不直接调） */
    suspend fun adminDeleteUser(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/users/$id", token) }
    }

    // ---------- 系统状态（GET /api/admin/system/redis + toggle） ----------

    data class RedisStatus(
        val enabled: Boolean,
        val backend: String,
        val connected: Boolean,
        val message: String,
        val version: String,
        val mode: String,
        val uptimeDays: String,
        val usedMemory: String,
        val peakMemory: String,
        val maxMemory: String,
        val dbSize: Long?,
        val keys: Map<String, Long>,
        val keysNote: String,
        val error: String,
    )

    suspend fun adminRedisStatus(token: String): RedisStatus = withContext(Dispatchers.IO) {
        val o = parse(authReq("GET", "/api/admin/system/redis", token)) ?: throw ApiError("系统状态响应异常")
        val keys = HashMap<String, Long>()
        (o["keys"] as? JsonObject)?.forEach { (k, v) -> (v as? JsonPrimitive)?.longOrNull?.let { keys[k] = it } }
        RedisStatus(
            enabled = o.bool("enabled") ?: false,
            backend = o.str("backend").orEmpty(),
            connected = o.bool("connected") ?: false,
            message = o.str("message").orEmpty(),
            version = o.str("version").orEmpty(),
            mode = o.str("mode").orEmpty(),
            uptimeDays = o.str("uptimeDays").orEmpty(),
            usedMemory = o.str("usedMemory").orEmpty(),
            peakMemory = o.str("peakMemory").orEmpty(),
            maxMemory = o.str("maxMemory").orEmpty(),
            dbSize = o.long("dbSize"),
            keys = keys,
            keysNote = o.str("keysNote").orEmpty(),
            error = o.str("error").orEmpty(),
        )
    }

    /** 热切换 Redis 开关（不重启）；关掉后限流/登录 state/练习会话退化为内存 */
    suspend fun adminToggleRedis(token: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/system/redis/toggle", token, "{\"enabled\":$enabled}")
        }
    }

    // ---------- 通知外发（GET/PUT /api/admin/notify/webhook + test） ----------

    data class WebhookConfig(
        val enabled: Boolean,
        val type: String,
        val urlMasked: String,
        val hasUrl: Boolean,
        val hasSecret: Boolean,
    )

    suspend fun adminWebhookConfig(token: String): WebhookConfig = withContext(Dispatchers.IO) {
        val o = parse(authReq("GET", "/api/admin/notify/webhook", token)) ?: throw ApiError("通知配置响应异常")
        WebhookConfig(
            enabled = o.bool("enabled") ?: false,
            type = o.str("type").orEmpty().ifBlank { "wecom" },
            urlMasked = o.str("urlMasked").orEmpty(),
            hasUrl = o.bool("hasUrl") ?: false,
            hasSecret = o.bool("hasSecret") ?: false,
        )
    }

    /** url / secret 传空串 = 不改原值（后端约定） */
    suspend fun adminSaveWebhook(token: String, enabled: Boolean, type: String, url: String, secret: String) {
        withContext(Dispatchers.IO) {
            val body = "{\"enabled\":$enabled,\"type\":${JsonPrimitive(type)},\"url\":${JsonPrimitive(url)},\"secret\":${JsonPrimitive(secret)}}"
            authReq("PUT", "/api/admin/notify/webhook", token, body)
        }
    }

    data class WebhookTestResult(val ok: Boolean, val message: String)

    suspend fun adminTestWebhook(token: String): WebhookTestResult = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/admin/notify/webhook/test", token, "{}"))
            ?: throw ApiError("测试响应异常")
        WebhookTestResult(o.bool("ok") ?: false, o.str("message").orEmpty())
    }

    // ---------- 功能开关（GET /api/admin/features + PUT /{key}） ----------

    data class FeatureFlagItem(
        val featureKey: String,
        val label: String,
        val description: String,
        val groupKey: String,
        val enabled: Boolean,
        val closeMode: String,
        val maintenanceMsg: String,
        val expectedRestoreAt: String,
        val adminPage: String,
    )

    suspend fun adminFeatures(token: String): List<FeatureFlagItem> = withContext(Dispatchers.IO) {
        pageArray(authReq("GET", "/api/admin/features", token)).mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val key = j.str("featureKey") ?: return@mapNotNull null
            FeatureFlagItem(
                featureKey = key,
                label = j.str("label").orEmpty(),
                description = j.str("description").orEmpty(),
                groupKey = j.str("groupKey").orEmpty().ifBlank { "core" },
                enabled = j.bool("enabled") ?: true,
                closeMode = j.str("closeMode").orEmpty().ifBlank { "HIDDEN" },
                maintenanceMsg = j.str("maintenanceMsg").orEmpty(),
                expectedRestoreAt = j.str("expectedRestoreAt").orEmpty(),
                adminPage = j.str("adminPage").orEmpty(),
            )
        }
    }

    /**
     * 更新单个功能的维护状态。`expectedRestoreAt` 传空字符串时发 `null`——
     * 后端是 `LocalDateTime`，空串会解析失败。
     */
    suspend fun adminUpdateFeature(
        token: String,
        featureKey: String,
        enabled: Boolean,
        closeMode: String,
        maintenanceMsg: String,
        expectedRestoreAt: String,
        adminPage: String,
    ) {
        withContext(Dispatchers.IO) {
            val restore = if (expectedRestoreAt.isBlank()) "null" else JsonPrimitive(expectedRestoreAt.trim())
            val body = "{\"enabled\":$enabled,\"closeMode\":${JsonPrimitive(closeMode)}," +
                "\"maintenanceMsg\":${JsonPrimitive(maintenanceMsg)}," +
                "\"expectedRestoreAt\":$restore," +
                "\"adminPage\":${JsonPrimitive(adminPage)}}"
            authReq("PUT", "/api/admin/features/$featureKey", token, body)
        }
    }

    /** PUT /api/admin/categories/{id} → 调整同级顺序 / 换父级（只传需改的字段） */
    suspend fun updateCategoryOrder(token: String, id: Long, parentId: Long?, sortOrder: Int) {
        val pid = if (parentId == null) "null" else parentId.toString()
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/admin/categories/$id", token, """{"parentId":$pid,"sortOrder":$sortOrder}""")
        }
    }

    /** GET /api/categories → 分类树（children 递归） */
    suspend fun categoryTree(token: String): List<CatItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/categories", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item -> (item as? JsonObject)?.let { parseCat(it) } }
    }

    private fun parseCat(j: JsonObject): CatItem? {
        val id = j.long("id") ?: return null
        val kids = (j["children"] as? JsonArray).orEmpty().mapNotNull { k -> (k as? JsonObject)?.let { parseCat(it) } }
        return CatItem(id, j.str("name").orEmpty(), j.long("parentId"), j.int("sortOrder") ?: 0, kids)
    }

    /** POST /api/admin/categories {name, parentId?} */
    suspend fun createCategory(token: String, name: String, parentId: Long?) {
        val pid = if (parentId == null) "null" else parentId.toString()
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/categories", token, """{"name":${jsonStr(name)},"parentId":$pid}""")
        }
    }

    /** PUT /api/admin/categories/{id} {name} */
    suspend fun renameCategory(token: String, id: Long, name: String) {
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/admin/categories/$id", token, """{"name":${jsonStr(name)}}""")
        }
    }

    /** DELETE /api/admin/categories/{id}（有子分类时后端拒绝） */
    suspend fun deleteCategory(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/categories/$id", token) }
    }

    /** GET /api/tags → 标签（含文章计数） */
    suspend fun tagList(token: String): List<TagItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/tags", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            TagItem(id, j.str("name").orEmpty(), j.long("count") ?: 0L)
        }
    }

    /** POST /api/admin/tags {name} */
    suspend fun createTag(token: String, name: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/tags", token, """{"name":${jsonStr(name)}}""")
        }
    }

    /** DELETE /api/admin/tags/{id} */
    suspend fun deleteTag(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/tags/$id", token) }
    }

    /** GET /api/admin/docs/recycle → 回收站文章（含已删除） */
    suspend fun recycleDocs(token: String): List<AdminDocItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/admin/docs/recycle", token)) }.getOrNull()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AdminDocItem(
                id = id,
                title = j.str("title").orEmpty(),
                ownerName = j.str("ownerName").orEmpty(),
                category = j.str("category"),
                status = j.str("status").orEmpty(),
                updatedAt = j.str("updatedAt").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
                views = j.int("views") ?: 0,
            )
        }
    }

    /** POST /api/admin/docs/{id}/restore → 从回收站恢复 */
    suspend fun restoreDoc(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/docs/$id/restore", token) }
    }

    /** GET /api/admin/banned-words/libraries → 词库列表 */
    suspend fun bannedLibraries(token: String): List<BannedLibItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/admin/banned-words/libraries", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            BannedLibItem(
                id = id,
                name = j.str("name").orEmpty(),
                description = j.str("description").orEmpty(),
                enabled = j.bool("enabled") ?: true,
                builtin = j.bool("builtin") ?: false,
            )
        }
    }

    /** POST /api/admin/banned-words/libraries → 新建词库 */
    suspend fun createBannedLibrary(token: String, name: String, description: String) {
        withContext(Dispatchers.IO) {
            authReq(
                "POST", "/api/admin/banned-words/libraries", token,
                """{"name":${jsonStr(name)},"description":${jsonStr(description)}}""",
            )
        }
    }

    /** PUT /api/admin/banned-words/libraries/{id} → 启用/停用词库 */
    suspend fun setBannedLibraryEnabled(token: String, id: Long, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/admin/banned-words/libraries/$id", token, """{"enabled":$enabled}""")
        }
    }

    /** GET /api/admin/banned-words?libraryId= → 词条（Page，取一页 100 条足够本地筛选） */
    suspend fun bannedWords(token: String, libraryId: Long?): List<BannedWordItem> = withContext(Dispatchers.IO) {
        val q = if (libraryId == null) "" else "&libraryId=$libraryId"
        val arr = pageArray(runCatching { getAuth("/api/admin/banned-words?page=0&size=100$q", token) }.getOrNull())
        arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            BannedWordItem(id, j.str("word").orEmpty(), j.long("libraryId"))
        }
    }

    /** POST /api/admin/banned-words {libraryId, words} → 批量加词
     *  ⚠️ 后端 body.get("words") 强转 String 后按换行切分，传 JSON 数组会 ClassCastException，必须拼多行文本 */
    suspend fun addBannedWords(token: String, libraryId: Long, words: List<String>) {
        val text = words.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/banned-words", token, """{"libraryId":$libraryId,"words":${jsonStr(text)}}""")
        }
    }

    /** DELETE /api/admin/banned-words/{id} */
    suspend fun deleteBannedWord(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/banned-words/$id", token) }
    }

    /** GET /api/admin/files/orphans?page&size → {content:[{url,size}], total, imageCount, audioCount} */
    suspend fun orphanFiles(token: String): List<OrphanFileItem> = withContext(Dispatchers.IO) {
        val arr = pageArray(runCatching { getAuth("/api/admin/files/orphans?page=0&size=100", token) }.getOrNull())
        arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val url = j.str("url")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            OrphanFileItem(url, j.long("size"))
        }
    }

    /** DELETE /api/admin/files/orphan?url= → 删除单个孤儿文件（仅管理员） */
    suspend fun deleteOrphanFile(token: String, url: String) {
        val enc = java.net.URLEncoder.encode(url, "UTF-8")
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/files/orphan?url=$enc", token) }
    }

    /** GET /api/admin/exams/grading/pending → 待阅卷记录 */
    suspend fun gradingPending(token: String): List<GradingPendingItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/admin/exams/grading/pending", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val rid = j.long("recordId") ?: return@mapNotNull null
            GradingPendingItem(
                recordId = rid,
                user = j.str("user").orEmpty(),
                paperTitle = j.str("paperTitle").orEmpty(),
                score = j.int("score") ?: 0,
                pendingCount = j.int("pendingCount") ?: 0,
                submittedAt = j.str("submittedAt").orEmpty(),
            )
        }
    }

    /** GET /api/admin/exams/grading/{recordId} → 全部作答（主观题 pending=true 待打分） */
    suspend fun gradingDetail(token: String, recordId: Long): GradingDetail? = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/exams/grading/$recordId", token)) ?: return@withContext null
        val arr = (o["items"] as? JsonArray) ?: JsonArray(emptyList())
        val items = arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val qid = j.long("questionId") ?: return@mapNotNull null
            GradingQuestion(
                questionId = qid,
                type = j.str("type").orEmpty(),
                content = j.str("content").orEmpty(),
                userAnswer = j.str("userAnswer").orEmpty(),
                pending = j.bool("pending") ?: false,
                score = j.int("score") ?: 0,
                maxScore = j.int("maxScore") ?: 0,
                comment = j.str("comment").orEmpty(),
            )
        }
        GradingDetail(o.long("recordId") ?: recordId, items)
    }

    /** POST /api/admin/exams/grading/{recordId} → 提交打分（questionId → (分数, 评语)） */
    suspend fun submitGrading(token: String, recordId: Long, marks: Map<Long, Pair<Int, String>>) {
        val items = marks.entries.joinToString(",") { (qid, m) ->
            """{"questionId":$qid,"score":${m.first},"comment":${jsonStr(m.second)}}"""
        }
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/exams/grading/$recordId", token, """{"items":[$items]}""")
        }
    }

    /** GET /api/admin/reports?status= → 举报列表（Page，取第一页 50 条） */
    suspend fun adminReportsPage(
        token: String,
        status: String? = null,
        page: Int = 0,
        size: Int = 20,
    ): PageBox<ReportItem> = withContext(Dispatchers.IO) {
        val q = if (status.isNullOrBlank()) "" else "&status=$status"
        val (arr, total) = pageParts(runCatching { getAuth("/api/admin/reports?page=$page&size=$size$q", token) }.getOrNull())
        val items = arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            ReportItem(
                id = id,
                targetType = j.str("targetType").orEmpty(),
                targetId = j.long("targetId"),
                reason = j.str("reason").orEmpty(),
                detail = j.str("detail").orEmpty(),
                status = j.str("status").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
        PageBox(items, total, page, size)
    }

    /** PUT /api/admin/reports/{id} → 处理举报（status=HANDLED|REJECTED + 备注） */
    suspend fun handleReport(token: String, id: Long, status: String, note: String) {
        withContext(Dispatchers.IO) {
            authReq(
                "PUT", "/api/admin/reports/$id", token,
                """{"status":${jsonStr(status)},"note":${jsonStr(note)},"action":"NONE"}""",
            )
        }
    }

    /** GET /api/admin/docs/pending → 待审核文章 */
    suspend fun adminPendingDocs(token: String): List<AdminDocItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/admin/docs/pending", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AdminDocItem(
                id = id,
                title = j.str("title").orEmpty(),
                ownerName = j.str("ownerName").orEmpty(),
                category = j.str("category"),
                status = j.str("status").orEmpty(),
                updatedAt = j.str("updatedAt").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
                views = j.int("views") ?: 0,
            )
        }
    }

    /** POST /api/admin/docs/{id}/approve */
    suspend fun approveDoc(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/docs/$id/approve", token) }
    }

    /** POST /api/admin/docs/{id}/reject（reason 必填，退回作者草稿） */
    suspend fun rejectDoc(token: String, id: Long, reason: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/docs/$id/reject", token, """{"reason":${jsonStr(reason)}}""")
        }
    }

    // ---------- 头像审核（AVATAR_REVIEW） ----------

    /** GET /api/admin/avatars/pending → 待审头像（含当前生效 avatar） */
    suspend fun adminPendingAvatars(token: String): List<AdminPendingAvatar> = withContext(Dispatchers.IO) {
        // 不能把取数失败吞成空列表：401/403/5xx 会被界面显示成「没有待审核的头像」，
        // 管理员会以为队列是空的（没有 AVATAR_REVIEW 时尤其误导）。让异常往上抛，由面板显示错误。
        val e = Json.parseToJsonElement(getAuth("/api/admin/avatars/pending", token))
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AdminPendingAvatar(
                id = id,
                username = j.str("username").orEmpty(),
                displayName = j.str("displayName").orEmpty(),
                avatar = j.str("avatar").orEmpty(),
                avatarPending = j.str("avatarPending").orEmpty(),
            )
        }
    }

    /** POST /api/admin/avatars/{id}/approve：待审头像转正 */
    suspend fun adminApproveAvatar(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/avatars/$id/approve", token) }
    }

    /** POST /api/admin/avatars/{id}/reject：丢弃待审、原头像不动 */
    suspend fun adminRejectAvatar(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/avatars/$id/reject", token) }
    }

    /** GET /api/admin/users?keyword= → Page<User>，桌面端只取第一页（50 条） */
    /** GET /api/admin/users?page=&size=&keyword= → 服务端分页（Spring Page） */
    suspend fun adminUsersPage(
        token: String,
        keyword: String = "",
        page: Int = 0,
        size: Int = 20,
    ): PageBox<AdminUserItem> = withContext(Dispatchers.IO) {
        val kw = java.net.URLEncoder.encode(keyword, "UTF-8")
        val o = parse(getAuth("/api/admin/users?page=$page&size=$size&keyword=$kw", token))
            ?: return@withContext PageBox(emptyList(), 0, page, size)
        val arr = (o["content"] as? JsonArray) ?: JsonArray(emptyList())
        val items = arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AdminUserItem(
                id = id,
                username = j.str("username").orEmpty(),
                displayName = j.str("displayName").orEmpty(),
                role = j.str("role").orEmpty(),
                enabled = j.bool("enabled") ?: true,
                points = j.long("points") ?: 0,
                createdAt = j.str("createdAt").orEmpty(),
                departmentId = j.long("departmentId"),
                position = j.str("position").orEmpty(),
                employeeNo = j.str("employeeNo").orEmpty(),
            )
        }
        PageBox(items, o.long("totalElements") ?: items.size.toLong(), page, size)
    }

    /** POST /api/admin/users/{id}/toggle → 启用/禁用 */
    suspend fun setUserEnabled(token: String, id: Long, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/users/$id/toggle", token, """{"enabled":$enabled}""")
        }
    }

    /**
     * PUT /api/admin/users/{id} {role} → 改角色。
     * 后端 UpdateReq 对 null 字段跳过（AdminService.updateUser），所以只传 role 不会清掉昵称/邮箱。
     */
    suspend fun setUserRole(token: String, id: Long, role: String) {
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/admin/users/$id", token, """{"role":${jsonStr(role)}}""")
        }
    }

    /** GET /api/admin/users/{id} → 单个用户完整信息（含 email / personalSpaceEnabled） */
    suspend fun adminUserDetail(token: String, id: Long): JsonObject? = withContext(Dispatchers.IO) {
        parse(getAuth("/api/admin/users/$id", token))
    }

    /** PUT /api/admin/users/{id}：只更新资料字段（昵称/邮箱/职位/工号/个人空间），不碰角色密码 */
    suspend fun updateUserProfile(
        token: String,
        id: Long,
        displayName: String,
        email: String,
        position: String,
        employeeNo: String,
        personalSpaceEnabled: Boolean,
        departmentId: Long? = null,
        clearDepartment: Boolean = false,
        storageQuota: Long? = null,
    ) {
        withContext(Dispatchers.IO) {
            val body = buildString {
                append("{")
                append("\"displayName\":").append(jsonStr(displayName)).append(',')
                append("\"email\":").append(jsonStr(email)).append(',')
                append("\"position\":").append(jsonStr(position)).append(',')
                append("\"employeeNo\":").append(jsonStr(employeeNo)).append(',')
                append("\"personalSpaceEnabled\":").append(personalSpaceEnabled)
                // 0 就表示清空部门（调用方常不记得同时传 clearDepartment），别静默丢掉这个意图
                if (departmentId != null) {
                    if (departmentId > 0L) append(",\"departmentId\":").append(departmentId)
                    else append(",\"clearDepartment\":true")
                } else if (clearDepartment) {
                    append(",\"clearDepartment\":true")
                }
                if (storageQuota != null) append(",\"storageQuota\":").append(storageQuota)
                append("}")
            }
            authReq("PUT", "/api/admin/users/$id", token, body)
        }
    }

    /** POST /api/admin/users/{id}/points {delta,reason} → 调积分（可正可负，后端写一条 ADJUST 明细） */
    suspend fun adjustUserPoints(token: String, id: Long, delta: Int, reason: String) {
        withContext(Dispatchers.IO) {
            authReq(
                "POST", "/api/admin/users/$id/points", token,
                """{"delta":$delta,"reason":${jsonStr(reason)}}""",
            )
        }
    }

    /** POST /api/admin/users/{id}/reset-password → 返回后端生成的随机明文密码（只回显这一次） */
    suspend fun resetUserPassword(token: String, id: Long): String = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/admin/users/$id/reset-password", token))
        o?.str("newPassword").orEmpty()
    }

    /** GET /api/admin/departments → 扁平列表（parentId 组树由前端做） */
    suspend fun adminDepartments(token: String): List<DeptItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/admin/departments", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            DeptItem(
                id = id,
                name = j.str("name").orEmpty(),
                code = j.str("code"),
                parentId = j.long("parentId"),
                sortOrder = j.int("sortOrder") ?: 0,
                leaderId = j.long("leaderId"),
                leaderName = j.str("leaderName"),
                leaderUsername = j.str("leaderUsername"),
                directCount = j.int("directCount") ?: 0,
                totalCount = j.int("totalCount") ?: 0,
                status = j.str("status").orEmpty().ifBlank { "ACTIVE" },
                path = j.str("path"),
            )
        }
    }

    /** 部门写操作共用体：只传需要改的字段（后端 OrgService.DeptReq 对 null 跳过；clearParent/clearLeader 支持显式置空） */
    private fun deptBody(
        name: String? = null,
        code: String? = null,
        parentId: Long? = null,
        sortOrder: Int? = null,
        description: String? = null,
        status: String? = null,
        clearParent: Boolean = false,
        leaderId: Long? = null,
        clearLeader: Boolean = false,
    ): String {
        val sb = StringBuilder("{")
        fun put(k: String, v: String?) {
            if (v == null) return
            if (sb.length > 1) sb.append(',')
            sb.append('"').append(k).append("\":").append(v)
        }
        put("name", name?.let { jsonStr(it) })
        put("code", code?.let { jsonStr(it) })
        put("parentId", parentId?.toString())
        put("sortOrder", sortOrder?.toString())
        put("description", description?.let { jsonStr(it) })
        put("status", status?.let { jsonStr(it) })
        if (clearParent) put("clearParent", "true")
        put("leaderId", leaderId?.toString())
        if (clearLeader) put("clearLeader", "true")
        sb.append('}')
        return sb.toString()
    }

    /** POST /api/admin/departments → 新建部门 */
    suspend fun createDepartment(
        token: String,
        name: String,
        code: String?,
        parentId: Long?,
        sortOrder: Int?,
        description: String?,
        leaderId: Long? = null,
    ) {
        withContext(Dispatchers.IO) {
            authReq(
                "POST",
                "/api/admin/departments",
                token,
                deptBody(name, code, parentId, sortOrder, description, leaderId = leaderId),
            )
        }
    }

    /** PUT /api/admin/departments/{id} → 修改部门（只传改动字段） */
    suspend fun updateDepartment(
        token: String,
        id: Long,
        name: String?,
        code: String?,
        parentId: Long?,
        sortOrder: Int?,
        description: String?,
        status: String?,
        clearParent: Boolean = false,
        leaderId: Long? = null,
        clearLeader: Boolean = false,
    ) {
        withContext(Dispatchers.IO) {
            authReq(
                "PUT",
                "/api/admin/departments/$id",
                token,
                deptBody(name, code, parentId, sortOrder, description, status, clearParent, leaderId, clearLeader),
            )
        }
    }

    /** DELETE /api/admin/departments/{id} → 删除（有子部门或仍有成员时后端会拒，文案原样透出） */
    suspend fun deleteDepartment(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/departments/$id", token) }
    }

    /** POST /api/admin/departments/{id}/members {userIds} → 把用户加入部门 */
    suspend fun addDeptMembers(token: String, deptId: Long, userIds: List<Long>) {
        withContext(Dispatchers.IO) {
            authReq(
                "POST", "/api/admin/departments/$deptId/members", token,
                """{"userIds":[${userIds.joinToString(",")}]}""",
            )
        }
    }

    /** DELETE /api/admin/departments/{id}/members/{userId} → 移出部门成员 */
    suspend fun removeDeptMember(token: String, deptId: Long, userId: Long) {
        withContext(Dispatchers.IO) {
            authReq("DELETE", "/api/admin/departments/$deptId/members/$userId", token)
        }
    }

    /** POST /api/admin/departments/{id}/members/{userId}/transfer {targetDeptId} → 调动成员到另一部门 */
    suspend fun transferDeptMember(token: String, deptId: Long, userId: Long, targetDeptId: Long) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/departments/$deptId/members/$userId/transfer", token,
                """{"targetDeptId":$targetDeptId}""")
        }
    }

    /** GET /api/admin/departments/{id}/members → 某部门直属成员 */
    suspend fun deptMembers(token: String, deptId: Long): List<DeptMemberItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/admin/departments/$deptId/members", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { parseDeptMember(it) }
    }

    /** GET /api/admin/departments/{id}/candidates?keyword= → 候选成员搜索（兼容无 USER_MANAGE 的部门负责人） */
    suspend fun deptCandidates(token: String, deptId: Long, keyword: String = ""): List<DeptMemberItem> =
        withContext(Dispatchers.IO) {
            val kw = java.net.URLEncoder.encode(keyword, "UTF-8")
            val e = runCatching {
                Json.parseToJsonElement(getAuth("/api/admin/departments/$deptId/candidates?keyword=$kw", token))
            }.getOrNull() ?: return@withContext emptyList()
            (e as? JsonArray).orEmpty().mapNotNull { parseDeptMember(it) }
        }

    private fun parseDeptMember(item: kotlinx.serialization.json.JsonElement): DeptMemberItem? {
        val j = item as? JsonObject ?: return null
        val id = j.long("id") ?: return null
        return DeptMemberItem(
            id = id,
            username = j.str("username").orEmpty(),
            displayName = j.str("displayName").orEmpty(),
            role = j.str("role").orEmpty().ifBlank { "USER" },
            enabled = j.bool("enabled") ?: true,
            departmentId = j.long("departmentId"),
            position = j.str("position").orEmpty(),
            employeeNo = j.str("employeeNo").orEmpty(),
        )
    }

    /** GET /api/admin/announcements?page=&size= → 服务端分页 */
    suspend fun adminAnnouncementsPage(
        token: String,
        page: Int = 0,
        size: Int = 20,
    ): PageBox<AdminAnnouncement> = withContext(Dispatchers.IO) {
        val o = parse(runCatching { getAuth("/api/admin/announcements?page=$page&size=$size", token) }.getOrNull())
            ?: return@withContext PageBox(emptyList(), 0, page, size)
        val arr = (o["content"] as? JsonArray) ?: JsonArray(emptyList())
        val items = arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AdminAnnouncement(
                id = id,
                title = j.str("title").orEmpty(),
                content = j.str("content").orEmpty(),
                pinned = j.bool("pinned") ?: false,
                enabled = j.bool("enabled") ?: true,
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
        PageBox(items, o.long("totalElements") ?: items.size.toLong(), page, size)
    }

    /** POST /api/admin/announcements → 新建（正文为纯文本，后端按原样存） */
    suspend fun createAnnouncement(token: String, title: String, content: String, pinned: Boolean): Boolean {
        withContext(Dispatchers.IO) {
            authReq(
                "POST", "/api/admin/announcements", token,
                """{"title":${jsonStr(title)},"content":${jsonStr(content)},"pinned":$pinned}""",
            )
        }
        return true
    }

    /** POST /api/admin/announcements/{id}/pin → 切换置顶 */
    suspend fun toggleAnnouncementPin(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/announcements/$id/pin", token) }
    }

    /** POST /api/admin/announcements/{id}/enable → 切换启用 */
    suspend fun toggleAnnouncementEnabled(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/announcements/$id/enable", token) }
    }

    /** GET /api/admin/stats → 看板聚合（键值平铺，前端按需展示） */
    /**
     * GET /api/admin/stats → 原始 JSON（看板图表用）。
     * 与 [adminStats] 的区别：这里保留数组（trendLabels/docTrend7/userTrend7/commentTrend7）与数字类型，
     * 供环形/柱状/折线图直接消费；[adminStats] 仍保留给「键值列表」式的旧调用方。
     */
    suspend fun adminStatsJson(token: String): JsonObject = withContext(Dispatchers.IO) {
        parse(getAuth("/api/admin/stats", token)) ?: JsonObject(emptyMap())
    }

    suspend fun adminStats(token: String): Map<String, String> = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/stats", token)) ?: return@withContext emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((k, v) in o) {
            out[k] = when (v) {
                is JsonPrimitive -> if (v.contentOrNull == null || v.contentOrNull == "null") "" else v.contentOrNull!!
                is JsonArray -> "${v.size} 项"
                else -> ""
            }
        }
        out
    }

    /** GET /api/admin/audit → Page<Map>（支持数组或 Page 两种形态） */
    suspend fun adminAuditPage(token: String, page: Int = 0, size: Int = 20): PageBox<AuditItem> = withContext(Dispatchers.IO) {
        val (arr, total) = pageParts(runCatching { getAuth("/api/admin/audit?page=$page&size=$size", token) }.getOrNull())
        val items = arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AuditItem(
                id = id,
                actorName = j.str("actorName").orEmpty(),
                action = j.str("action").orEmpty(),
                targetType = j.str("targetType").orEmpty(),
                targetName = j.str("targetName").orEmpty(),
                detail = j.str("detail").orEmpty(),
                ip = j.str("ip").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
        PageBox(items, total, page, size)
    }

    /** GET /api/admin/login-logs?page=&size= → 服务端分页 */
    suspend fun adminLoginLogsPage(token: String, page: Int = 0, size: Int = 20): PageBox<LoginLogItem> = withContext(Dispatchers.IO) {
        val (arr, total) = pageParts(runCatching { getAuth("/api/admin/login-logs?page=$page&size=$size", token) }.getOrNull())
        val items = arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            LoginLogItem(
                id = id,
                username = j.str("username").orEmpty(),
                ip = j.str("ip").orEmpty(),
                success = j.bool("success") ?: false,
                reason = j.str("reason").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
        PageBox(items, total, page, size)
    }

    /**
     * 分页接口统一解析：项目里管理端列表有的返回裸数组（不分页），有的返回 Spring Page。
     * 返回「元素数组 + 总条数」，翻页条要用 total 而不是当页条数。
     */
    private fun pageParts(text: String?): Pair<JsonArray, Long> {
        val e = runCatching { Json.parseToJsonElement(text ?: "") }.getOrNull()
            ?: return JsonArray(emptyList()) to 0L
        return when (e) {
            is JsonArray -> e to e.size.toLong()
            // 兜底与 *_Page 系列一致：缺 totalElements 时用当页条数，否则会出现「列表有内容、共 0 条」
            is JsonObject -> {
                val arr = (e["content"] as? JsonArray) ?: JsonArray(emptyList())
                arr to (e.long("totalElements") ?: arr.size.toLong())
            }
            else -> JsonArray(emptyList()) to 0L
        }
    }

    /** 管理列表接口有的返回数组、有的返回 Spring Page，统一取出元素数组。 */
    private fun pageArray(text: String?): JsonArray {
        val e = runCatching { Json.parseToJsonElement(text ?: "") }.getOrNull()
            ?: return JsonArray(emptyList())
        return when (e) {
            is JsonArray -> e
            is JsonObject -> (e["content"] as? JsonArray) ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
    }

    /** GET /api/docs/subscriptions → 我订阅的文章（文档已删时 deleted=true） */
    /** GET /api/docs/categories → 已发布文档聚合出的分类名列表（N83 分类筛选的数据源） */
    suspend fun docCategories(token: String): List<String> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/docs/categories", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            // 兼容两种形态：纯字符串，或 {name:...} 对象
            when (item) {
                is JsonPrimitive -> item.contentOrNull?.takeIf { it.isNotBlank() }
                is JsonObject -> item.str("name")?.takeIf { it.isNotBlank() }
                else -> null
            }
        }.distinct()
    }

    suspend fun mySubscriptions(token: String): List<SubscriptionItem> = withContext(Dispatchers.IO) {
        val e = runCatching {
            Json.parseToJsonElement(getAuth("/api/docs/subscriptions", token))
        }.getOrNull() ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val did = j.long("docId") ?: return@mapNotNull null
            SubscriptionItem(
                docId = did,
                title = j.str("title").orEmpty(),
                category = j.str("category"),
                deleted = j.bool("deleted") ?: false,
                subscribedAt = j.str("subscribedAt").orEmpty(),
            )
        }
    }

    /** GET /api/docs/{id}/subscribed → (是否已订阅, 订阅人数) */
    suspend fun docSubscription(token: String, id: Long): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/docs/$id/subscribed", token)) ?: return@withContext false to 0L
        (o.bool("subscribed") ?: false) to (o.long("count") ?: 0L)
    }

    /** POST/DELETE /api/docs/{id}/subscribe → 切换订阅，返回最新 (状态, 人数) */
    suspend fun setSubscribed(token: String, id: Long, on: Boolean): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        val o = parse(authReq(if (on) "POST" else "DELETE", "/api/docs/$id/subscribe", token))
            ?: return@withContext on to 0L
        (o.bool("subscribed") ?: on) to (o.long("count") ?: 0L)
    }

    /** GET /api/docs/{id}/export?format=word → 后端已拼好的 .doc（HTML 封装），原样落盘即可用 Word/WPS 打开 */
    suspend fun exportWord(token: String, id: Long): String = withContext(Dispatchers.IO) {
        getAuth("/api/docs/$id/export?format=word", token)
    }

    /** GET /api/users/{id}/card → 作者小卡片；无权限/不存在返回 null（卡片是可选信息） */
    suspend fun userCard(token: String, userId: Long): AuthorCard? = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/users/$userId/card", token)) ?: return@withContext null
        val worn = (o["wornBadges"] as? JsonArray).orEmpty().mapNotNull {
            (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() }
        }
        val disp = o.str("displayName").orEmpty()
        AuthorCard(
            id = o.long("id") ?: userId,
            displayName = disp,
            avatar = o.str("avatar").orEmpty(),
            bio = o.str("bio").orEmpty(),
            codingAge = o.int("codingAge") ?: 0,
            original = o.long("original") ?: 0,
            likes = o.long("likes") ?: 0,
            favorites = o.long("favorites") ?: 0,
            fans = o.long("fans") ?: 0,
            following = o.long("following") ?: 0,
            points = o.long("points") ?: 0,
            displayBadge = o.str("displayBadge"),
            wornBadges = worn,
            deactivated = o.bool("deactivated") ?: (disp == "已注销用户"),
            isFollowing = o.bool("isFollowing") ?: false,
        )
    }

    /** POST/DELETE /api/users/{id}/follow → 关注/取关，返回最新关注状态 */
    suspend fun setFollow(token: String, userId: Long, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        val o = runCatching {
            parse(authReq(if (on) "POST" else "DELETE", "/api/users/$userId/follow", token))
        }.getOrNull()
        o?.bool("following") ?: o?.bool("isFollowing") ?: on
    }

    /** GET /api/users/{id}/following|followers → 公开关注 / 粉丝列表 */
    suspend fun userFollowing(token: String, userId: Long, page: Int = 0, size: Int = 50): List<UserSocialRow> =
        fetchUserSocialList(token, "/api/users/$userId/following?page=$page&size=$size")

    suspend fun userFollowers(token: String, userId: Long, page: Int = 0, size: Int = 50): List<UserSocialRow> =
        fetchUserSocialList(token, "/api/users/$userId/followers?page=$page&size=$size")

    private suspend fun fetchUserSocialList(token: String, path: String): List<UserSocialRow> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth(path, token)) }.getOrNull()
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            UserSocialRow(
                id = id,
                displayName = j.str("displayName").orEmpty(),
                avatar = j.str("avatar").orEmpty(),
                bio = j.str("bio").orEmpty(),
            )
        }
    }

    /** GET /api/badges/users/{id} → 指定用户已获得的徽章列表（公开） */
    suspend fun userBadges(token: String, userId: Long): List<BadgeRow> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/badges/users/$userId", token)) }.getOrNull()
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val badgeId = j.str("id").orEmpty()
            if (badgeId.isBlank()) return@mapNotNull null
            BadgeRow(
                id = badgeId,
                name = j.str("name").orEmpty(),
                desc = j.str("desc").orEmpty(),
                icon = j.str("icon").orEmpty(),
                color = j.str("color").orEmpty(),
                tier = j.str("tier").orEmpty(),
                metric = j.str("metric").orEmpty(),
                earned = true,
                current = j.long("current") ?: 0,
                threshold = j.long("threshold") ?: 0,
                progress = 100,
                worn = false,
            )
        }
    }

    /** GET /api/admin/settings/appearance → 读取站点资料页封面图（无配置/无权限时静默空串） */
    suspend fun siteProfileBg(token: String): String = withContext(Dispatchers.IO) {
        val o = runCatching { parse(getAuth("/api/admin/settings/appearance", token)) }.getOrNull()
            ?: return@withContext ""
        val raw = o.str("value").orEmpty()
        if (raw.isBlank()) return@withContext ""
        val cfg = runCatching { parse(raw) }.getOrNull() ?: return@withContext ""
        cfg.str("profileBg").orEmpty().trim()
    }

    /** GET /api/files/mine → 数组 */
    suspend fun myFiles(token: String): List<FileItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/files/mine", token)) }.getOrNull()
            ?: throw ApiError("文件列表响应异常")
        val arr = e as? JsonArray ?: throw ApiError("文件列表响应异常")
        arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            FileItem(
                id = id,
                name = j.str("name").orEmpty(),
                url = j.str("url").orEmpty(),
                size = j.long("size"),
                contentType = j.str("contentType"),
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
    }

    /**
     * GET /api/mail/accounts → 已绑定邮箱（服务端已把 email 掩码）。
     * 邮箱模块是 11-18 新增的全栈能力：账号 / 收件箱 / 阅读 / 已读 / 删除 / 同步 / 授权码绑定。
     */
    suspend fun mailAccounts(token: String): List<MailAccountItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/mail/accounts", token)) }.getOrNull()
            ?: throw ApiError("邮箱账号响应异常")
        (e as? JsonArray ?: throw ApiError("邮箱账号响应异常")).mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            MailAccountItem(
                id = id,
                provider = j.str("provider").orEmpty(),
                email = j.str("email").orEmpty(),
                authType = j.str("authType").orEmpty(),
                status = j.str("status").orEmpty(),
                lastError = j.str("lastError").orEmpty(),
                lastSyncAt = j.str("lastSyncAt").orEmpty(),
                lastUid = j.long("lastUid"),
                signature = j.str("signature").orEmpty(),
            )
        }
    }

    /** GET /api/mail/messages → **对象** `{items,total,page,size}`（不是数组）。返回 (列表, 总数)。 */
    suspend fun mailMessages(
        token: String,
        accountId: Long? = null,
        folder: String = "INBOX",
        q: String = "",
        page: Int = 0,
        size: Int = 50,
    ): Pair<List<MailBrief>, Long> = withContext(Dispatchers.IO) {
        val aq = if (accountId == null || accountId <= 0) "" else "&accountId=$accountId"
        val qq = if (q.isBlank()) "" else "&q=" + java.net.URLEncoder.encode(q, "UTF-8")
        val e = runCatching {
            Json.parseToJsonElement(getAuth("/api/mail/messages?folder=" + java.net.URLEncoder.encode(folder, "UTF-8") + "&page=$page&size=$size$aq$qq", token))
        }.getOrNull() ?: throw ApiError("邮件列表响应异常")
        val root = e as? JsonObject ?: throw ApiError("邮件列表响应异常")
        val arr = root["items"] as? JsonArray ?: JsonArray(emptyList())
        val list = arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            MailBrief(
                id = id,
                accountId = j.long("accountId") ?: 0L,
                subject = j.str("subject").orEmpty(),
                fromAddr = j.str("fromAddr").orEmpty(),
                fromName = j.str("fromName").orEmpty(),
                sentAt = j.str("sentAt").orEmpty(),
                snippet = j.str("snippet").orEmpty(),
                hasAttach = j.bool("hasAttach") ?: false,
                unread = j.bool("unread") ?: false,
            )
        }
        list to (root.long("total") ?: list.size.toLong())
    }

    /** GET /api/mail/messages/{id} → 列表字段 + textBody/htmlBody/toAddrs */
    suspend fun mailDetail(token: String, id: Long): MailDetail? = withContext(Dispatchers.IO) {
        // 只对「解析不出来」兜底：getAuth 的 401/网络错误必须上抛，
        // 否则登录过期会被显示成「邮件内容为空」，与同文件其它邮件接口的口径也不一致。
        val body = getAuth("/api/mail/messages/$id", token)
        val j = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return@withContext null
        MailDetail(
            id = id,
            subject = j.str("subject").orEmpty(),
            fromAddr = j.str("fromAddr").orEmpty(),
            fromName = j.str("fromName").orEmpty(),
            toAddrs = j.str("toAddrs").orEmpty(),
            sentAt = j.str("sentAt").orEmpty(),
            textBody = j.str("textBody").orEmpty(),
            htmlBody = j.str("htmlBody").orEmpty(),
            messageId = j.str("messageId").orEmpty(),
            // attachments 是嵌套 JSON 字符串，解析失败就当没有附件
            attachments = runCatching {
                (Json.parseToJsonElement(j.str("attachments").orEmpty()) as JsonArray).mapNotNull { e ->
                    val o = e as? JsonObject ?: return@mapNotNull null
                    val url = o.str("url") ?: return@mapNotNull null
                    (o.str("name") ?: url.substringAfterLast('/')) to url
                }
            }.getOrDefault(emptyList()),
        )
    }

    /** POST /api/mail/messages/{id}/read?read= → 本地已读（尽力回写 IMAP） */
    suspend fun mailMarkRead(token: String, id: Long, read: Boolean) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/mail/messages/$id/read?read=$read", token) }
    }

    /** DELETE /api/mail/messages/{id} → 本地删除（并尽力在服务器删除） */
    suspend fun mailDelete(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/mail/messages/$id", token) }
    }

    /** POST /api/mail/accounts/{id}/sync → 手动同步，返回新增封数 */
    suspend fun mailSync(token: String, accountId: Long): Int = withContext(Dispatchers.IO) {
        val e = runCatching {
            Json.parseToJsonElement(authReq("POST", "/api/mail/accounts/$accountId/sync", token))
        }.getOrNull()
        (e as? JsonObject)?.long("added")?.toInt() ?: 0
    }

    /** GET /api/mail/providers → 支持的服务商（绑定表单用） */
    suspend fun mailProviders(token: String): List<MailProvider> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/mail/providers", token)) }.getOrNull()
            ?: throw ApiError("服务商列表响应异常")
        (e as? JsonArray ?: throw ApiError("服务商列表响应异常")).mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.str("id") ?: return@mapNotNull null
            MailProvider(id = id, name = j.str("name").orEmpty(), authType = j.str("authType").orEmpty(),
                emailHint = j.str("emailHint").orEmpty())
        }
    }

    /** POST /api/mail/accounts/code {provider,email,code} → 授权码绑定（后端真连 IMAP 验证） */
    suspend fun mailBindCode(token: String, provider: String, email: String, code: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/mail/accounts/code", token,
                """{"provider":${jsonStr(provider)},"email":${jsonStr(email)},"code":${jsonStr(code)}}""")
        }
    }

    /**
     * POST /api/mail/send {accountId,to[],cc[],subject,body,inReplyTo?} → 真投递（失败不留本地档）。
     * ⚠️ 后端 `/send` 与 MailSendService 仍在他人的工作区，未升级时返回 404/405，调用方要把这句透出去。
     */
    suspend fun mailSend(
        token: String,
        accountId: Long,
        to: List<String>,
        subject: String,
        body: String,
        inReplyTo: String? = null,
    ) {
        withContext(Dispatchers.IO) {
            val tos = to.joinToString(",") { jsonStr(it) }
            val extra = if (inReplyTo.isNullOrBlank()) "" else ""","inReplyTo":${jsonStr(inReplyTo)}"""
            authReq("POST", "/api/mail/send", token,
                """{"accountId":$accountId,"to":[$tos],"cc":[],"subject":${jsonStr(subject)},"body":${jsonStr(body)}$extra}""")
        }
    }

    /** POST /api/mail/drafts {accountId,to,subject,body} → 草稿（folder=DRAFT，不投递） */
    suspend fun mailSaveDraft(token: String, accountId: Long, to: String, subject: String, body: String, id: Long? = null) {
        withContext(Dispatchers.IO) {
            val idField = if (id != null && id > 0L) ""","id":$id""" else ""
            authReq("POST", "/api/mail/drafts", token,
                """{"accountId":$accountId,"to":${jsonStr(to)},"subject":${jsonStr(subject)},"body":${jsonStr(body)}$idField}""")
        }
    }

    /** GET /api/mail/contacts?q= → 历史发件人地址（写信补全）。后端未升级时返回空列表，不报错。 */
    suspend fun mailContacts(token: String, q: String): List<String> = withContext(Dispatchers.IO) {
        val qq = if (q.isBlank()) "" else "?q=" + java.net.URLEncoder.encode(q, "UTF-8")
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/mail/contacts$qq", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: emptyList()
    }

    /** PUT /api/mail/accounts/{id}/signature {signature} → 保存账号签名（≤2000 字，服务端截断） */
    suspend fun mailSaveSignature(token: String, accountId: Long, signature: String) {
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/mail/accounts/$accountId/signature", token,
                """{"signature":${jsonStr(signature)}}""")
        }
    }

    // ---------- 后台：空间创建 / 扩容申请审批（仅完全管理员）----------

    /** GET /api/admin/doc-shares/create-requests → 待审的团队空间创建申请 */
    suspend fun spaceCreateRequests(token: String): List<SpaceCreateRequestItem> = withContext(Dispatchers.IO) {
        val e = runCatching {
            Json.parseToJsonElement(getAuth("/api/admin/doc-shares/create-requests", token))
        }.getOrNull() ?: throw ApiError("空间申请响应异常")
        (e as? JsonArray ?: throw ApiError("空间申请响应异常")).mapNotNull { it ->
            val j = it as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            SpaceCreateRequestItem(
                id = id,
                applicantName = j.str("applicantName").orEmpty(),
                requestedName = j.str("requestedName").orEmpty(),
                requestedDescription = j.str("requestedDescription").orEmpty(),
                requestedMembers = j.str("requestedMembers").orEmpty(),
                reason = j.str("reason").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
    }

    /** GET /api/admin/doc-shares/capacity-requests → 待审的空间扩容申请 */
    suspend fun spaceCapacityRequests(token: String): List<SpaceCapacityRequestItem> = withContext(Dispatchers.IO) {
        val e = runCatching {
            Json.parseToJsonElement(getAuth("/api/admin/doc-shares/capacity-requests", token))
        }.getOrNull() ?: throw ApiError("扩容申请响应异常")
        (e as? JsonArray ?: throw ApiError("扩容申请响应异常")).mapNotNull { it ->
            val j = it as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            SpaceCapacityRequestItem(
                id = id,
                shareId = j.long("shareId") ?: 0L,
                shareName = j.str("shareName").orEmpty(),
                applicantName = j.str("applicantName").orEmpty(),
                requestedCapacity = j.long("requestedCapacity") ?: 0L,
                currentCapacity = j.long("currentCapacity") ?: 0L,
                reason = j.str("reason").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
    }

    /** 通过 / 驳回（驳回必须带理由） */
    suspend fun approveSpaceCreateRequest(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/doc-shares/create-requests/$id/approve", token) }
    }

    suspend fun rejectSpaceCreateRequest(token: String, id: Long, comment: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/doc-shares/create-requests/$id/reject", token,
                """{"comment":${jsonStr(comment)}}""")
        }
    }

    suspend fun approveSpaceCapacityRequest(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/doc-shares/capacity-requests/$id/approve", token) }
    }

    suspend fun rejectSpaceCapacityRequest(token: String, id: Long, comment: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/doc-shares/capacity-requests/$id/reject", token,
                """{"comment":${jsonStr(comment)}}""")
        }
    }

    /**
     * POST /api/files/mine → 上传到「我的文件」（multipart，需登录）。
     * 后端按 (ownerId, sha256) 去重：同内容重复上传会返回原记录（`deduped=true`）。
     */
    suspend fun uploadMyFile(token: String, file: java.io.File, mime: String): FileItem? =
        withContext(Dispatchers.IO) {
            val boundary = "----kb" + System.nanoTime()
            val body = java.io.ByteArrayOutputStream()
            fun w(s: String) { body.write(s.toByteArray(Charsets.UTF_8)) }
            w("--$boundary\r\n")
            // 文件名来自本机文件系统，可能带引号或换行（Linux/macOS 合法），直接拼会破坏头甚至多注入一个分片
            val safeName = file.name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").ifBlank { "file" }
            w("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n")
            w("Content-Type: $mime\r\n\r\n")
            body.write(file.readBytes())
            w("\r\n--$boundary--\r\n")
            // 走 sendAuth：上传同样带 token，跨源重定向必须剥离凭据
            val resp = sendAuth(
                "POST", uri("/api/files/mine"), token,
                body.toByteArray(), "multipart/form-data; boundary=$boundary",
                120, HttpResponse.BodyHandlers.ofString(),
            )
            if (resp.statusCode() == 401) throw ApiError("登录已过期，请重新登录")
            if (resp.statusCode() >= 400) {
                throw ApiError(parse(resp.body())?.str("error") ?: "上传失败（${resp.statusCode()}）")
            }
            parse(resp.body())?.let { j ->
                val id = j.long("id") ?: return@let null
                FileItem(
                    id = id,
                    name = j.str("name").orEmpty(),
                    url = j.str("url").orEmpty(),
                    size = j.long("size"),
                    contentType = j.str("contentType"),
                    createdAt = j.str("createdAt").orEmpty(),
                )
            }
        }

    /** DELETE /api/files/mine/{id} → 删除自己上传的文件（物理文件同时移除） */
    suspend fun deleteMyFile(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/files/mine/$id", token) }
    }

    /** GET /api/docs/overview → 首页轻量概览；失败由调用方静默降级，不阻塞首页 */
    suspend fun overview(token: String): HomeOverview = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/docs/overview", token)) ?: throw ApiError("首页概览响应异常")
        HomeOverview(
            totalDocs = o.long("totalDocs") ?: 0,
            weekNew = o.long("weekNew") ?: 0,
            members = o.long("members") ?: 0,
            pendingReview = o.long("pendingReview"),
        )
    }

    /** GET /api/announcements → 已启用公告（置顶在前） */
    suspend fun announcements(token: String): List<AnnouncementItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/announcements", token)) }.getOrNull()
            ?: throw ApiError("公告响应异常")
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AnnouncementItem(
                id = id,
                title = j.str("title").orEmpty(),
                content = j.str("content").orEmpty(),
                pinned = j.bool("pinned") ?: false,
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
    }

    /** GET /api/public/app-version?channel=desktop → 最新版本信息（免登录） */
    suspend fun appVersion(channel: String = AppInfo.channel): AppVersionInfo = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(channel, "UTF-8")
        val o = parse(get("/api/public/app-version?channel=$q")) ?: throw ApiError("版本信息响应异常")
        AppVersionInfo(
            versionCode = o.int("versionCode") ?: 0,
            versionName = o.str("versionName").orEmpty(),
            url = o.str("url").orEmpty(),
            notes = o.str("notes").orEmpty(),
            checksum = o.str("checksum").orEmpty(),
            force = o.bool("force") ?: false,
        )
    }

    /**
     * 通用带认证请求（GET/POST/PUT/DELETE）。[timeoutSeconds] 默认 20s；AI 单步推理等长任务可调大。
     * 重定向由 [sendAuth] 手动跟随：同源保留 token，跨源剥离凭据。
     */
    private fun authReq(method: String, path: String, token: String, body: String? = null, timeoutSeconds: Long = 20): String {
        val resp = sendAuth(
            method, uri(path), token,
            body?.toByteArray(Charsets.UTF_8), if (body != null) "application/json" else null,
            timeoutSeconds, HttpResponse.BodyHandlers.ofString(),
        )
        return when {
            resp.statusCode() == 401 -> throw ApiError("登录已过期，请重新登录")
            resp.statusCode() >= 400 -> {
                val msg = parse(resp.body())?.str("error")
                throw ApiError(msg ?: "服务器返回 ${resp.statusCode()}")
            }
            else -> resp.body()
        }
    }

    /** GET /api/ai/models → 可选模型列表（不含 Key） */
    suspend fun aiModels(token: String): List<AiModelOption> = withContext(Dispatchers.IO) {
        val body = authReq("GET", "/api/ai/models", token)
        val e = runCatching { Json.parseToJsonElement(body) }.getOrNull()
            ?: throw ApiError("模型列表响应异常")
        val arr = e as? JsonArray ?: throw ApiError("模型列表响应异常")
        arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AiModelOption(
                id = id,
                name = j.str("name").orEmpty(),
                provider = j.str("provider").orEmpty(),
                scope = j.str("scope") ?: "system",
                isDefault = j.bool("isDefault") ?: false,
            )
        }
    }

    /** GET /api/ai/conversations → 会话列表（后端按更新时间排序） */
    suspend fun aiConversations(token: String): List<AiConversationItem> = withContext(Dispatchers.IO) {
        val body = authReq("GET", "/api/ai/conversations", token)
        val e = runCatching { Json.parseToJsonElement(body) }.getOrNull()
            ?: throw ApiError("会话列表响应异常")
        val arr = e as? JsonArray ?: throw ApiError("会话列表响应异常")
        arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AiConversationItem(id = id, title = j.str("title").orEmpty(), updatedAt = j.str("updatedAt").orEmpty())
        }
    }

    /** POST /api/ai/conversations {title} → 新建会话 */
    suspend fun aiCreateConversation(token: String, title: String): AiConversationItem = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/ai/conversations", token, """{"title":${jsonStr(title)}}"""))
            ?: throw ApiError("创建会话响应异常")
        val id = o.long("id") ?: throw ApiError("创建会话响应异常")
        AiConversationItem(id = id, title = o.str("title").orEmpty(), updatedAt = o.str("updatedAt").orEmpty())
    }

    /** DELETE /api/ai/conversations/{id}（连带消息） */
    suspend fun aiDeleteConversation(token: String, id: Long) = withContext(Dispatchers.IO) {
        authReq("DELETE", "/api/ai/conversations/$id", token)
    }

    /** PUT /api/ai/conversations/{id} {title} → 重命名会话（后端会截断清洗） */
    suspend fun aiRenameConversation(token: String, id: Long, title: String) = withContext(Dispatchers.IO) {
        val o = parse(authReq("PUT", "/api/ai/conversations/$id", token, """{"title":${jsonStr(title)}}"""))
            ?: throw ApiError("重命名响应异常")
        val id2 = o.long("id") ?: id
        AiConversationItem(id = id2, title = o.str("title").orEmpty(), updatedAt = o.str("updatedAt").orEmpty())
    }

    /** POST /api/ai/feedback {qaId, rating}；rating：1=赞，-1=踩，0=取消 */
    suspend fun aiFeedback(token: String, qaId: Long, rating: Int) = withContext(Dispatchers.IO) {
        authReq("POST", "/api/ai/feedback", token, """{"qaId":$qaId,"rating":$rating,"reason":""}""")
    }

    /** GET /api/ai/conversations/{id}/messages → 历史消息（按时间正序） */
    suspend fun aiMessages(token: String, id: Long): List<AiMsg> = withContext(Dispatchers.IO) {
        val body = authReq("GET", "/api/ai/conversations/$id/messages", token)
        val e = runCatching { Json.parseToJsonElement(body) }.getOrNull()
            ?: throw ApiError("历史消息响应异常")
        val arr = e as? JsonArray ?: throw ApiError("历史消息响应异常")
        arr.mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            AiMsg(
                id = j.long("id") ?: 0L,
                role = j.str("role").orEmpty(),
                content = j.str("content").orEmpty(),
                mode = j.str("mode") ?: "kb",
                sources = parseSourceList(j["sources"]),
            )
        }
    }

    /**
     * POST /api/ai/ask/stream（SSE）：发起流式问答，返回可逐行读取的句柄。
     * [images] 为本地压缩好的 dataURL（data:image/jpeg;base64,…），后端硬限 ≤4 张、单张解码 ≤2MB。
     * 用户点「停止」时调 [ChatStream.abort] 断开连接，已生成内容保留（后端口径同 Web 端）。
     */
    suspend fun askStreamStart(
        token: String,
        question: String,
        conversationId: Long?,
        mode: String,
        modelId: Long?,
        userModelId: Long?,
        images: List<String> = emptyList(),
    ): ChatStream = withContext(Dispatchers.IO) {
        val body = buildString {
            append("""{"question":""").append(jsonStr(question))
            if (conversationId != null) append(""","conversationId":$conversationId""")
            append(""","mode":""").append(jsonStr(mode))
            if (modelId != null) append(""","modelId":$modelId""")
            if (userModelId != null) append(""","userModelId":$userModelId""")
            if (images.isNotEmpty()) {
                append(""","images":[""")
                append(images.joinToString(",") { jsonStr(it) })
                append("]")
                append("}")
            } else {
                append("}")
            }
        }
        // 只约束拿到响应头（含较慢的鉴权）；流式正文不设超时，靠用户停止/服务端结束收尾。
        // 重定向同样走 sendAuth：同源保留 token，跨源剥离后重发（流式响应体在跳转时丢弃）。
        val resp = sendAuth(
            "POST", uri("/api/ai/ask/stream"), token,
            body.toByteArray(Charsets.UTF_8), "application/json",
            30, HttpResponse.BodyHandlers.ofInputStream(),
        )
        if (resp.statusCode() == 401) {
            resp.body().close()
            throw ApiError("登录已过期，请重新登录")
        }
        if (resp.statusCode() >= 400) {
            val msg = parse(resp.body().readBytes().toString(Charsets.UTF_8))?.str("error")
            resp.body().close()
            throw ApiError(msg ?: "服务器返回 ${resp.statusCode()}")
        }
        ChatStream(resp)
    }

    /** GET /api/search?q= → 检索结果（Agent 用）。 */
    suspend fun searchDocs(token: String, query: String): List<AgentDoc> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val e = runCatching { Json.parseToJsonElement(authReq("GET", "/api/search?q=$q", token)) }.getOrNull()
            ?: return@withContext emptyList()
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val id = o.long("id") ?: return@mapNotNull null
            AgentDoc(id, o.str("title").orEmpty(), o.str("snippet").orEmpty())
        }
    }

    /** GET /api/docs/mine → 我的文档（Agent 用）。 */
    suspend fun myDocs(token: String): List<AgentDoc> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(authReq("GET", "/api/docs/mine", token)) }.getOrNull()
            ?: return@withContext emptyList()
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val id = o.long("id") ?: return@mapNotNull null
            AgentDoc(id, o.str("title").orEmpty(), o.str("snippet").orEmpty())
        }
    }

    /** POST /api/ai/agent/step → Agent 单步推理（不落库，避免刷爆会话列表）。 */
    suspend fun aiAgentStep(token: String, prompt: String): String = withContext(Dispatchers.IO) {
        val o = parse(
            authReq("POST", "/api/ai/agent/step", token, """{"question":${jsonStr(prompt)}}""", timeoutSeconds = 110)
        ) ?: throw ApiError("Agent 响应异常")
        o.str("answer") ?: throw ApiError(o.str("error") ?: "Agent 无回答")
    }

    /**
     * POST /api/ai/agent/save → 保存 Agent 最终问答（不触发模型调用）。
     * 失败一律抛 [ApiError]（401/断网/服务端 {ok:false} 都算失败），由界面提示；
     * 调用方不要吞掉异常，否则用户会误以为已保存。
     */
    suspend fun aiAgentSave(token: String, conversationId: Long, question: String, answer: String): Unit = withContext(Dispatchers.IO) {
        val body = authReq(
            "POST", "/api/ai/agent/save", token,
            """{"conversationId":$conversationId,"question":${jsonStr(question)},"answer":${jsonStr(answer)}}""",
        )
        // HTTP 200 但业务失败（{ok:false,error}）同样按失败处理，并带上服务端文案
        val o = parse(body)
        if (o != null && o.bool("ok") == false) throw ApiError(o.str("error") ?: "保存失败：服务端拒绝写入")
    }

    /**
     * POST /api/docs → 新建普通文档（Agent create_doc）。
     * 普通用户不能自发布：draft 存 DRAFT，其余一律 PENDING_REVIEW（后端也会强制纠正 PUBLISHED）。
     * @return 文档 id 与实际状态
     */
    suspend fun createDoc(token: String, title: String, html: String, draft: Boolean): Pair<Long, String> = withContext(Dispatchers.IO) {
        val status = if (draft) "DRAFT" else "PENDING_REVIEW"
        val body = """{"title":${jsonStr(title)},"content":${jsonStr(html)},"status":"$status"}"""
        val o = parse(authReq("POST", "/api/docs", token, body)) ?: throw ApiError("创建文档响应异常")
        (o.long("id") ?: 0L) to o.str("status").orEmpty().ifBlank { status }
    }

    /** GET /api/doc-shares/my → 我的共享空间（优先 PERSONAL）。 */
    suspend fun myShares(token: String): List<AgentSpace> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(authReq("GET", "/api/doc-shares/my", token)) }.getOrNull()
            ?: return@withContext emptyList()
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val id = o.long("id") ?: return@mapNotNull null
            AgentSpace(
                id = id,
                name = o.str("name").orEmpty(),
                type = o.str("type").orEmpty(),
                description = o.str("description").orEmpty(),
                ownerId = o.long("ownerId") ?: 0L,
                ownerName = o.str("ownerName").orEmpty(),
                myPermission = o.str("myPermission").orEmpty(),
                memberCount = o.long("memberCount") ?: 0L,
                used = o.long("used") ?: 0L,
                capacity = o.long("capacity") ?: 0L,
                status = o.str("status").orEmpty().ifBlank { "ACTIVE" },
                noCopy = o.bool("noCopy") == true,
                noCapture = o.bool("noCapture") == true,
                watermark = o.bool("watermark") == true,
                noExport = o.bool("noExport") == true,
            )
        }
    }

    /** 场景模板「新人默认空间」用：只取 ACTIVE 的团队空间（个人空间 type=null 不加成员）。 */
    data class TeamSpaceOption(val id: Long, val name: String)

    suspend fun adminTeamSpaces(token: String): List<TeamSpaceOption> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(authReq("GET", "/api/doc-shares/my", token)) }.getOrNull()
            ?: return@withContext emptyList()
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            if (o.str("type") != "TEAM") return@mapNotNull null
            if (o.str("status").orEmpty().ifBlank { "ACTIVE" } != "ACTIVE") return@mapNotNull null
            val id = o.long("id") ?: return@mapNotNull null
            TeamSpaceOption(id, o.str("name").orEmpty())
        }
    }

    /** GET /api/doc-shares/{sid}/docs → 空间文档列表（无正文，只有标题/标签/权限/占用字节） */
    suspend fun shareDocs(token: String, shareId: Long): List<SharedDocItem> = withContext(Dispatchers.IO) {
        val e = runCatching {
            Json.parseToJsonElement(authReq("GET", "/api/doc-shares/$shareId/docs", token))
        }.getOrNull() ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            (item as? JsonObject)?.let { parseSharedDoc(it) }
        }
    }

    /**
     * GET /api/doc-shares/docs/all → 我可见的**全部空间**文档（跨空间检索用）。
     * 后端带护栏：超量截断、默认不取全文（withContent=false 只给摘要），所以这里只用于列表与筛选。
     */
    suspend fun allShareDocs(token: String): List<SharedDocItem> = withContext(Dispatchers.IO) {
        val e = runCatching {
            Json.parseToJsonElement(authReq("GET", "/api/doc-shares/docs/all", token))
        }.getOrNull() ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            (item as? JsonObject)?.let { parseSharedDoc(it) }
        }
    }

    /** GET /api/doc-shares/{sid}/members → 空间成员列表（不含所有者行；权限 READ/WRITE/ADMIN） */
    suspend fun shareMembers(token: String, shareId: Long): List<ShareMemberItem> = withContext(Dispatchers.IO) {
        val e = runCatching {
            Json.parseToJsonElement(authReq("GET", "/api/doc-shares/$shareId/members", token))
        }.getOrNull() ?: throw ApiError("成员列表响应异常")
        (e as? JsonArray ?: throw ApiError("成员列表响应异常")).mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val uid = j.long("userId") ?: return@mapNotNull null
            ShareMemberItem(
                userId = uid,
                username = j.str("username").orEmpty(),
                displayName = j.str("displayName").orEmpty(),
                avatar = j.str("avatar").orEmpty(),
                permission = j.str("permission").orEmpty().ifBlank { "READ" },
            )
        }
    }

    /**
     * 加成员：POST /api/doc-shares/{sid}/members body {userId, permission}。
     * 只允许 OWNER/ADMIN（后端校验，客户端先按 myPermission 收起入口）。
     */
    suspend fun addShareMember(token: String, shareId: Long, userId: Long, permission: String): ShareMemberItem =
        withContext(Dispatchers.IO) {
            val body = """{"userId":$userId,"permission":${jsonStr(permission)}}"""
            val j = parse(authReq("POST", "/api/doc-shares/$shareId/members", token, body))
                ?: throw ApiError("添加成员响应异常")
            ShareMemberItem(
                userId = j.long("userId") ?: userId,
                username = j.str("username").orEmpty(),
                displayName = j.str("displayName").orEmpty(),
                avatar = j.str("avatar").orEmpty(),
                permission = j.str("permission").orEmpty().ifBlank { permission },
            )
        }

    /** 改权限：PUT /api/doc-shares/{sid}/members/{userId} body {permission} */
    suspend fun updateShareMember(token: String, shareId: Long, userId: Long, permission: String) {
        withContext(Dispatchers.IO) {
            val body = """{"permission":${jsonStr(permission)}}"""
            authReq("PUT", "/api/doc-shares/$shareId/members/$userId", token, body)
        }
    }

    /** 移除成员：DELETE /api/doc-shares/{sid}/members/{userId}（所有者不可移除） */
    suspend fun removeShareMember(token: String, shareId: Long, userId: Long) {
        withContext(Dispatchers.IO) {
            authReq("DELETE", "/api/doc-shares/$shareId/members/$userId", token)
        }
    }

    /** GET /api/doc-shares/users?keyword= → 可邀请用户（启用账号，最多 20 个） */
    suspend fun shareInviteUsers(token: String, keyword: String): List<InviteUserItem> =
        withContext(Dispatchers.IO) {
            val path = "/api/doc-shares/users?keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}"
            val e = runCatching { Json.parseToJsonElement(authReq("GET", path, token)) }.getOrNull()
                ?: return@withContext emptyList()
            (e as? JsonArray).orEmpty().mapNotNull { item ->
                val j = item as? JsonObject ?: return@mapNotNull null
                val id = j.long("id") ?: return@mapNotNull null
                InviteUserItem(
                    id = id,
                    username = j.str("username").orEmpty(),
                    displayName = j.str("displayName").orEmpty(),
                    avatar = j.str("avatar").orEmpty(),
                )
            }
        }

    /** GET /api/doc-shares/{sid}/docs/{docId}/public-link → 外部分享状态（仅能管理该文档的人可查） */
    suspend fun sharePublicLink(token: String, shareId: Long, docId: Long): SharePublicLink =
        withContext(Dispatchers.IO) {
            val j = parse(authReq("GET", "/api/doc-shares/$shareId/docs/$docId/public-link", token))
                ?: throw ApiError("分享状态响应异常")
            parsePublicLink(j, defaultEnabled = false)
        }

    /**
     * 生成 / 更新外部分享链接：`POST …/public-link {password?, expireDays?, noCopy}`。
     * password 空 = 无密码；expireDays 0/缺省 = 永久。
     */
    suspend fun saveSharePublicLink(
        token: String,
        shareId: Long,
        docId: Long,
        password: String?,
        expireDays: Int,
        noCopy: Boolean,
    ): SharePublicLink = withContext(Dispatchers.IO) {
        val body = buildString {
            append("{")
            append("\"password\":").append(if (password.isNullOrBlank()) "null" else jsonStr(password))
            append(",\"expireDays\":").append(expireDays.coerceAtLeast(0))
            append(",\"noCopy\":").append(noCopy)
            append("}")
        }
        val j = parse(authReq("POST", "/api/doc-shares/$shareId/docs/$docId/public-link", token, body))
            ?: throw ApiError("生成链接响应异常")
        parsePublicLink(j, defaultEnabled = true)
    }

    /** 撤销外部分享链接：`DELETE …/public-link`（历史链接立即 404） */
    suspend fun revokeSharePublicLink(token: String, shareId: Long, docId: Long) {
        withContext(Dispatchers.IO) {
            authReq("DELETE", "/api/doc-shares/$shareId/docs/$docId/public-link", token)
        }
    }

    /** GET /api/doc-shares/{sid}/storage → 空间用量与上限（capacity 为 null 表示不限） */
    suspend fun spaceStorage(token: String, shareId: Long): SpaceStorage = withContext(Dispatchers.IO) {
        val j = parse(authReq("GET", "/api/doc-shares/$shareId/storage", token))
            ?: throw ApiError("空间存储响应异常")
        SpaceStorage(
            used = j.long("used") ?: 0L,
            capacity = j.long("capacity"),
            hasCapacity = j.bool("hasCapacity") ?: (j.long("capacity") != null),
            ownerQuota = j.long("ownerQuota") ?: 0L,
            ownerUsed = j.long("ownerUsed") ?: 0L,
        )
    }

    /** 管理端空间列表项（GET /api/admin/doc-shares?type=TEAM|PERSONAL|空）。capacity=0 表示不限。 */
    data class AdminShareItem(
        val id: Long,
        val name: String,
        val description: String,
        val ownerName: String,
        val status: String,
        val type: String,
        val capacity: Long,
        val color: String,
        val createdAt: String,
        val noCopy: Boolean = false,
        val noCapture: Boolean = false,
        val watermark: Boolean = false,
        val noExport: Boolean = false,
    ) {
        val hasSecurity: Boolean get() = noCopy || noCapture || watermark || noExport
    }

    suspend fun adminListShares(token: String, type: String): List<AdminShareItem> = withContext(Dispatchers.IO) {
        val q = if (type.isBlank()) "" else "?type=" + java.net.URLEncoder.encode(type, "UTF-8")
        val e = Json.parseToJsonElement(authReq("GET", "/api/admin/doc-shares$q", token))
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val id = o.long("id") ?: return@mapNotNull null
            AdminShareItem(
                id = id,
                name = o.str("name").orEmpty(),
                description = o.str("description").orEmpty(),
                ownerName = o.str("ownerName").orEmpty(),
                status = o.str("status").orEmpty(),
                type = o.str("type").orEmpty(),
                capacity = o.long("capacity") ?: 0L,
                color = o.str("color").orEmpty(),
                createdAt = o.str("createdAt").orEmpty(),
                noCopy = o.bool("noCopy") == true,
                noCapture = o.bool("noCapture") == true,
                watermark = o.bool("watermark") == true,
                noExport = o.bool("noExport") == true,
            )
        }
    }

    suspend fun adminDeleteShare(token: String, shareId: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/doc-shares/$shareId", token) }
    }

    /** capacity=0 → 取消上限。 */
    suspend fun adminSetShareCapacity(token: String, shareId: Long, capacity: Long) {
        withContext(Dispatchers.IO) {
            authReq("PUT", "/api/admin/doc-shares/$shareId/capacity", token, "{\"capacity\":$capacity}")
        }
    }

    /**
     * 新建团队空间：`POST /api/doc-shares {name, description, type, members, memberPermission}`。
     * 需 `SHARE_CREATE` 权限；非系统管理员且团队空间已达上限（2 个）时后端 403（此时引导用户提创建申请）。
     * 容量一律由后端默认 2GB（扩容走申请）。
     */
    suspend fun createShareSpace(
        token: String,
        name: String,
        description: String,
        memberIds: List<Long> = emptyList(),
        memberPermission: String = "WRITE",
    ): AgentSpace = withContext(Dispatchers.IO) {
        val members = memberIds.joinToString(",", "[", "]")
        val body = buildString {
            append("{")
            append("\"name\":").append(jsonStr(name)).append(",")
            append("\"description\":").append(jsonStr(description)).append(",")
            append("\"type\":\"TEAM\",")
            append("\"memberPermission\":").append(jsonStr(memberPermission)).append(",")
            append("\"members\":").append(members)
            append("}")
        }
        val o = parse(authReq("POST", "/api/doc-shares", token, body)) ?: throw ApiError("创建空间响应异常")
        val id = o.long("id") ?: throw ApiError("创建空间响应异常（缺少 id）")
        AgentSpace(
            id = id,
            name = o.str("name").orEmpty(),
            type = o.str("type").orEmpty(),
            description = o.str("description").orEmpty(),
            ownerId = o.long("ownerId") ?: 0L,
            ownerName = o.str("ownerName").orEmpty(),
            myPermission = o.str("myPermission").orEmpty(),
            memberCount = o.long("memberCount") ?: 0L,
            used = o.long("used") ?: 0L,
            capacity = o.long("capacity") ?: 0L,
            status = o.str("status").orEmpty().ifBlank { "ACTIVE" },
        )
    }

    /**
     * 提交「团队空间创建申请」：`POST /api/doc-shares/create-requests`
     * `{requestedName, requestedDescription, requestedMembers, reason}`。
     * 用于已达空间数量上限 / 无直接创建权限时，由系统管理员在后台审批（通过后自动建空间）。
     */
    suspend fun submitShareCreateRequest(
        token: String,
        name: String,
        description: String,
        memberIds: List<Long> = emptyList(),
        reason: String = "",
    ) {
        withContext(Dispatchers.IO) {
            val members = memberIds.joinToString(",", "[", "]")
            val body = buildString {
                append("{")
                append("\"requestedName\":").append(jsonStr(name)).append(",")
                append("\"requestedDescription\":").append(jsonStr(description)).append(",")
                append("\"requestedMembers\":").append(members).append(",")
                append("\"reason\":").append(jsonStr(reason))
                append("}")
            }
            authReq("POST", "/api/doc-shares/create-requests", token, body)
        }
    }

    /** GET …/{sid}/capacity-requests → 该空间的扩容申请记录（倒序，含已处理） */
    suspend fun shareCapacityRequests(token: String, shareId: Long): List<CapacityRequestItem> =
        withContext(Dispatchers.IO) {
            val e = runCatching {
                Json.parseToJsonElement(authReq("GET", "/api/doc-shares/$shareId/capacity-requests", token))
            }.getOrNull() ?: throw ApiError("扩容申请列表响应异常")
            (e as? JsonArray ?: throw ApiError("扩容申请列表响应异常")).mapNotNull { item ->
                val j = item as? JsonObject ?: return@mapNotNull null
                val id = j.long("id") ?: return@mapNotNull null
                CapacityRequestItem(
                    id = id,
                    shareId = j.long("shareId") ?: shareId,
                    shareName = j.str("shareName").orEmpty(),
                    requestedCapacity = j.long("requestedCapacity") ?: 0L,
                    currentCapacity = j.long("currentCapacity") ?: 0L,
                    reason = j.str("reason").orEmpty(),
                    status = j.str("status").orEmpty().ifBlank { "PENDING" },
                    reviewComment = j.str("reviewComment").orEmpty(),
                    createdAt = j.str("createdAt").orEmpty(),
                )
            }
        }

    /**
     * 提交扩容申请：`POST …/{sid}/capacity-requests {requestedCapacity, reason}`。
     * 需空间管理员（OWNER/ADMIN）；`capacity=0` 表示申请「不限」。
     */
    suspend fun requestShareCapacity(token: String, shareId: Long, capacity: Long, reason: String) {
        withContext(Dispatchers.IO) {
            val body = "{\"requestedCapacity\":" + capacity + ",\"reason\":" + jsonStr(reason) + "}"
            authReq("POST", "/api/doc-shares/$shareId/capacity-requests", token, body)
        }
    }

    /**
     * 空间改名 / 改描述：`PUT /api/doc-shares/{id} {name, description}`。
     * 需要空间管理员（OWNER/ADMIN）；容量不在这里改（普通管理员走扩容申请，系统管理员用管理端直接设）。
     */
    suspend fun updateShareSpace(
        token: String,
        shareId: Long,
        name: String,
        description: String,
        status: String? = null,
    ): AgentSpace =
        withContext(Dispatchers.IO) {
            val statusPart = if (!status.isNullOrBlank()) ",\"status\":" + jsonStr(status) else ""
            val body = "{\"name\":" + jsonStr(name) + ",\"description\":" + jsonStr(description) + statusPart + "}"
            val o = parse(authReq("PUT", "/api/doc-shares/$shareId", token, body))
                ?: throw ApiError("更新空间响应异常")
            AgentSpace(
                id = o.long("id") ?: shareId,
                name = o.str("name").orEmpty(),
                type = o.str("type").orEmpty(),
                description = o.str("description").orEmpty(),
                ownerId = o.long("ownerId") ?: 0L,
                ownerName = o.str("ownerName").orEmpty(),
                myPermission = o.str("myPermission").orEmpty(),
                memberCount = o.long("memberCount") ?: 0L,
                used = o.long("used") ?: 0L,
                capacity = o.long("capacity") ?: 0L,
                status = o.str("status").orEmpty().ifBlank { "ACTIVE" },
                noCopy = o.bool("noCopy") == true,
                noCapture = o.bool("noCapture") == true,
                watermark = o.bool("watermark") == true,
                noExport = o.bool("noExport") == true,
            )
        }

    // ---- 普通用户个人回收站 / 网页剪藏 / 作者文章列表 / 我的结业证书 ----

    /** GET /api/docs/recycle → 当前用户移入回收站的文章列表 */
    suspend fun myRecycleDocs(token: String): List<AdminDocItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/docs/recycle", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AdminDocItem(
                id = id,
                title = j.str("title").orEmpty(),
                ownerName = j.str("ownerName").orEmpty(),
                status = j.str("status").orEmpty(),
                category = j.str("category"),
                updatedAt = j.str("updatedAt").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
                views = j.int("views") ?: 0,
            )
        }
    }

    /** POST /api/docs/{id}/restore → 从个人回收站恢复自己的文章 */
    suspend fun restoreMyDoc(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/docs/$id/restore", token) }
    }

    /** DELETE /api/docs/{id}/purge → 彻底删除个人回收站中的文章 */
    suspend fun purgeMyDoc(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/docs/$id/purge", token) }
    }

    data class WebClipPreview(
        val url: String,
        val title: String,
        val site: String,
        val excerpt: String,
        val content: String,
    )

    /** POST /api/clip/preview {url} → 抓取网页标题与净化后 HTML 正文供预览剪藏 */
    suspend fun previewWebClip(token: String, targetUrl: String): WebClipPreview = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/clip/preview", token, """{"url":${jsonStr(targetUrl.trim())}}"""))
            ?: throw ApiError("抓取网页响应异常")
        WebClipPreview(
            url = o.str("url").orEmpty().ifBlank { targetUrl.trim() },
            title = o.str("title").orEmpty(),
            site = o.str("site").orEmpty(),
            excerpt = o.str("excerpt").orEmpty(),
            content = o.str("content").orEmpty(),
        )
    }

    /** POST /api/docs → 将剪藏或新建内容保存为本人草稿文章，返回新文章 id */
    suspend fun createOwnArticleDraft(token: String, title: String, html: String, sourceUrl: String = ""): Long =
        withContext(Dispatchers.IO) {
            val fullHtml = if (sourceUrl.isNotBlank()) {
                """<p><blockquote>来源链接：<a href="${sourceUrl.replace("\"", "&quot;")}">${sourceUrl}</a></blockquote></p>""" + html
            } else html
            val body = """{"title":${jsonStr(title.trim())},"content":${jsonStr(fullHtml)},"status":"DRAFT"}"""
            val o = parse(authReq("POST", "/api/docs", token, body)) ?: throw ApiError("保存草稿响应异常")
            o.long("id") ?: 0L
        }

    /** GET /api/users/{id}/articles → 指定作者已发布的公开文章列表 */
    suspend fun userPublishedArticles(token: String, userId: Long, page: Int = 0, size: Int = 20): List<DocSummary> =
        withContext(Dispatchers.IO) {
            val o = runCatching { parse(getAuth("/api/users/$userId/articles?page=$page&size=$size", token)) }.getOrNull()
                ?: return@withContext emptyList()
            val arr = (o["content"] as? JsonArray) ?: return@withContext emptyList()
            arr.mapNotNull { item ->
                val j = item as? JsonObject ?: return@mapNotNull null
                val id = j.long("id") ?: return@mapNotNull null
                DocSummary(
                    id = id,
                    title = j.str("title").orEmpty(),
                    ownerName = j.str("ownerName").orEmpty(),
                    updatedAt = j.str("updatedAt").orEmpty(),
                    views = j.int("views") ?: 0,
                    category = j.str("category"),
                    snippet = j.str("snippet"),
                    coverUrl = j.str("coverUrl"),
                    pinned = j.bool("pinned") ?: false,
                    hot = j.bool("hot") ?: false,
                    likes = j.int("likes") ?: 0,
                )
            }
        }

    data class CertificateItem(
        val courseId: Long,
        val courseTitle: String,
        val score: Int,
        val certNo: String,
        val issuedAt: String,
    )

    /** GET /api/courses/certificates → 我已获得的培训结业证书 */
    suspend fun myCertificates(token: String): List<CertificateItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/courses/certificates", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            CertificateItem(
                courseId = j.long("courseId") ?: 0L,
                courseTitle = j.str("courseTitle").orEmpty().ifBlank { "培训课程" },
                score = j.int("score") ?: 0,
                certNo = j.str("certNo").orEmpty(),
                issuedAt = j.str("issuedAt").orEmpty(),
            )
        }
    }

    /**
     * 删除空间：`DELETE /api/doc-shares/{id}`（**仅空间所有者或系统管理员**）。
     * 后端会连带删除该空间全部文档、文档版本、成员与文档级权限 —— 不可恢复。
     */
    suspend fun deleteShareSpace(token: String, shareId: Long) {
        withContext(Dispatchers.IO) {
            authReq("DELETE", "/api/doc-shares/$shareId", token)
        }
    }

    /** GET …/docs/{docId}/links → 双链（out=本文引用，back=引用本文；resolved=false 为悬空） */
    suspend fun shareDocLinks(token: String, shareId: Long, docId: Long): DocLinks =
        withContext(Dispatchers.IO) {
            val o = parse(authReq("GET", "/api/doc-shares/$shareId/docs/$docId/links", token))
                ?: throw ApiError("双链响应异常")
            fun list(key: String): List<DocLinkItem> =
                (o[key] as? JsonArray).orEmpty().mapNotNull { e ->
                    val j = e as? JsonObject ?: return@mapNotNull null
                    val t = j.str("title") ?: return@mapNotNull null
                    DocLinkItem(
                        title = t,
                        resolved = j.bool("resolved") ?: false,
                        shareId = j.long("shareId"),
                        docId = j.long("docId"),
                        spaceName = j.str("spaceName"),
                    )
                }
            DocLinks(out = list("out"), back = list("back"))
        }

    /** GET …/docs/{docId}/members → 文档级权限（空间成员 + 各自有效权限） */
    suspend fun docMembers(token: String, shareId: Long, docId: Long): List<DocMemberItem> =
        withContext(Dispatchers.IO) {
            val e = runCatching {
                Json.parseToJsonElement(authReq("GET", "/api/doc-shares/$shareId/docs/$docId/members", token))
            }.getOrNull() ?: throw ApiError("文档权限响应异常")
            (e as? JsonArray ?: throw ApiError("文档权限响应异常")).mapNotNull { item ->
                val j = item as? JsonObject ?: return@mapNotNull null
                val uid = j.long("userId") ?: return@mapNotNull null
                DocMemberItem(
                    userId = uid,
                    username = j.str("username").orEmpty(),
                    displayName = j.str("displayName").orEmpty(),
                    avatar = j.str("avatar").orEmpty(),
                    spacePermission = j.str("spacePermission"),
                    permission = j.str("permission").orEmpty().ifBlank { "READ" },
                    override = j.bool("override") ?: false,
                )
            }
        }

    /**
     * 设置文档级权限：`PUT …/members/{userId} {permission}` → `{ok, cleared}`。
     * 传与空间权限相同的值 = 清除单独设置（`cleared=true`，回退继承）。
     */
    suspend fun setDocMember(
        token: String,
        shareId: Long,
        docId: Long,
        userId: Long,
        permission: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val body = """{"permission":${jsonStr(permission)}}"""
        val j = parse(authReq("PUT", "/api/doc-shares/$shareId/docs/$docId/members/$userId", token, body))
        j?.bool("cleared") ?: true
    }

    /** 清除文档级权限（回退继承空间权限）：`DELETE …/members/{userId}` */
    suspend fun clearDocMember(token: String, shareId: Long, docId: Long, userId: Long) {
        withContext(Dispatchers.IO) {
            authReq("DELETE", "/api/doc-shares/$shareId/docs/$docId/members/$userId", token)
        }
    }

    private fun parsePublicLink(j: JsonObject, defaultEnabled: Boolean): SharePublicLink {
        val tok = j.str("token").orEmpty()
        return SharePublicLink(
            enabled = j.bool("enabled") ?: (defaultEnabled && tok.isNotBlank()),
            token = tok,
            hasPassword = j.bool("hasPassword") ?: false,
            expireAt = j.str("expireAt").orEmpty(),
            noCopy = j.bool("noCopy") ?: false,
            views = j.long("views") ?: 0L,
        )
    }

    /** GET /api/doc-shares/{sid}/docs/{docId}/yjs → 协同正文的 Yjs 状态（base64；超限时 state=null） */
    suspend fun shareDocYjs(token: String, shareId: Long, docId: Long): ShareYjs? = withContext(Dispatchers.IO) {
        val o = parse(authReq("GET", "/api/doc-shares/$shareId/docs/$docId/yjs", token))
            ?: return@withContext null
        ShareYjs(
            state = o.str("state"),
            yjsRev = o.long("yjsRev") ?: 0,
            updatedAt = o.str("updatedAt").orEmpty(),
            tooLarge = o.bool("tooLarge") ?: false,
        )
    }

    /** GET /api/doc-shares/{sid}/docs/{docId} → 单篇详情（含 content 的 HTML 快照） */
    suspend fun shareDocDetail(token: String, shareId: Long, docId: Long): SharedDocItem? =
        withContext(Dispatchers.IO) {
            val o = parse(authReq("GET", "/api/doc-shares/$shareId/docs/$docId", token))
                ?: return@withContext null
            parseSharedDoc(o)
        }

    /** 共享文档历史版本（GET /api/doc-shares/{sid}/docs/{docId}/versions；含可疑走 base64 的 yjsState） */
    data class ShareVersionItem(
        val id: Long,
        val title: String,
        val contentLen: Int,
        val yjsState: String?,
        val createdAt: String,
    )

    /**
     * 历史版本列表（倒序）。
     * 后端返回完整实体（content + yjs_state），这里只留长度与 base64 状态：
     * 没有 `/yjs` 接口时可用最近版本的 yjsState 兜底解析正文（旧 jar 也有这个端点）。
     */
    suspend fun shareDocVersions(token: String, shareId: Long, docId: Long): List<ShareVersionItem> =
        withContext(Dispatchers.IO) {
            val e = runCatching {
                Json.parseToJsonElement(authReq("GET", "/api/doc-shares/$shareId/docs/$docId/versions", token))
            }.getOrNull() ?: return@withContext emptyList()
            (e as? JsonArray).orEmpty().mapNotNull { item ->
                val j = item as? JsonObject ?: return@mapNotNull null
                val id = j.long("id") ?: return@mapNotNull null
                val yjsEl = j["yjsState"]
                val yjs = if (yjsEl is JsonPrimitive && yjsEl.isString) yjsEl.content.takeIf { it.length > 16 } else null
                ShareVersionItem(
                    id = id,
                    title = j.str("title").orEmpty(),
                    contentLen = j.str("content")?.length ?: 0,
                    yjsState = yjs,
                    createdAt = j.str("createdAt").orEmpty(),
                )
            }
        }

    /** POST /api/doc-shares/{sid}/docs/{docId}/versions → 把当前内容存成一个历史版本 */
    suspend fun snapshotShareDoc(token: String, shareId: Long, docId: Long) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/doc-shares/$shareId/docs/$docId/versions", token)
        }
    }

    /** POST /api/doc-shares/{sid}/docs/{docId}/versions/{vid}/restore → 恢复到该版本（需空间/文档管理员或所有者） */
    suspend fun restoreShareDocVersion(token: String, shareId: Long, docId: Long, vid: Long) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/doc-shares/$shareId/docs/$docId/versions/$vid/restore", token)
        }
    }

    private fun parseSharedDoc(j: JsonObject): SharedDocItem? {
        val id = j.long("id") ?: return null
        return SharedDocItem(
            id = id,
            title = j.str("title").orEmpty(),
            ownerName = j.str("ownerName").orEmpty(),
            updatedAt = j.str("updatedAt").orEmpty(),
            tags = j.str("tags"),
            contentType = j.str("contentType"),
            docType = j.str("docType"),
            myPerm = j.str("myPerm"),
            size = j.long("size") ?: 0,
            content = j.str("content"),
            shareId = j.long("shareId") ?: 0,
        )
    }

    /** GET /api/courses?category= → 课程列表（培训） */
    suspend fun courses(token: String, category: String? = null): List<CourseItem> = withContext(Dispatchers.IO) {
        val path = if (category.isNullOrBlank()) "/api/courses"
        else "/api/courses?category=${java.net.URLEncoder.encode(category, "UTF-8")}"
        val e = runCatching { Json.parseToJsonElement(getAuth(path, token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item -> (item as? JsonObject)?.let { parseCourse(it) } }
    }

    /** GET /api/courses/categories → 课程分类 */
    suspend fun courseCategories(token: String): List<String> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/courses/categories", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
    }

    /** GET /api/courses/{id} → {course, chapters} */
    suspend fun courseDetail(token: String, id: Long): CourseDetail? = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/courses/$id", token)) ?: return@withContext null
        val c = (o["course"] as? JsonObject)?.let { parseCourse(it) } ?: return@withContext null
        val chapters = (o["chapters"] as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val cid = j.long("id") ?: return@mapNotNull null
            ChapterItem(cid, j.str("title").orEmpty(), j.str("content").orEmpty(), j.long("articleId"))
        }
        CourseDetail(c, chapters)
    }

    /** GET /api/courses/{id}/progress → 每章完成状态 */
    suspend fun courseProgress(token: String, id: Long): List<ChapterProgress> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/courses/$id/progress", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val cid = j.long("chapterId") ?: return@mapNotNull null
            ChapterProgress(cid, j.str("title").orEmpty(), j.bool("finished") ?: false)
        }
    }

    /** POST /api/courses/{id}/chapters/{cid}/finish|reset → 标记完成 / 重置 */
    suspend fun setChapterFinished(token: String, courseId: Long, chapterId: Long, finished: Boolean) {
        withContext(Dispatchers.IO) {
            authReq(
                "POST",
                "/api/courses/$courseId/chapters/$chapterId/" + if (finished) "finish" else "reset",
                token,
            )
        }
    }

    /** PUT /api/admin/courses/chapters/{id} {content} → 管理员改章节正文（后端按字段跳空，其余字段不动） */
    suspend fun updateCourseChapter(token: String, chapterId: Long, content: String) {
        withContext(Dispatchers.IO) {
            authReq(
                "PUT", "/api/admin/courses/chapters/$chapterId", token,
                """{"content":${jsonStr(content)}}""",
            )
        }
    }

    /** GET /api/exams → 试卷列表 */
    suspend fun examPapers(token: String): List<ExamPaperItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/exams", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            ExamPaperItem(
                id = id,
                title = j.str("title").orEmpty(),
                description = j.str("description").orEmpty(),
                questionCount = j.int("questionCount") ?: 0,
                totalScore = j.int("totalScore") ?: 0,
                passScore = j.int("passScore") ?: 60,
                durationMin = j.int("durationMin") ?: 0,
                status = j.str("status").orEmpty(),
                practiceEnabled = j.bool("practiceEnabled") ?: true,
            )
        }
    }

    data class ExamOptionDto(val label: String, val content: String)
    data class ExamQuestionDto(
        val id: Long,
        val type: String,
        val content: String,
        val score: Int,
        val options: List<ExamOptionDto>,
    )
    data class ExamTakeDetailDto(
        val title: String,
        val totalScore: Int,
        val passScore: Int,
        val durationMin: Int,
        val questions: List<ExamQuestionDto>,
    )
    data class ExamStartDto(val recordId: Long, val deadlineAt: String)
    data class ExamSubmitResultDto(val score: Double, val passed: Boolean)
    data class PracticeSessionDto(val sessionId: String, val questions: List<ExamQuestionDto>)
    data class PracticeCheckDto(
        val correct: Boolean,
        val manual: Boolean,
        val correctText: String,
        val analysis: String,
    )
    data class WrongQuestionDto(
        val id: Long,
        val content: String,
        val correctText: String,
        val lastAnswer: String,
        val analysis: String,
    )

    private fun parseExamQuestions(arr: JsonArray?): List<ExamQuestionDto> =
        arr.orEmpty().mapNotNull { item ->
            val q = item as? JsonObject ?: return@mapNotNull null
            val qid = q.long("id") ?: return@mapNotNull null
            val opts = (q["options"] as? JsonArray).orEmpty().mapNotNull { oi ->
                val o = oi as? JsonObject ?: return@mapNotNull null
                ExamOptionDto(o.str("label").orEmpty(), o.str("content").orEmpty())
            }
            ExamQuestionDto(
                id = qid,
                type = q.str("type").orEmpty().ifBlank { "SINGLE" },
                content = q.str("content").orEmpty(),
                score = q.int("score") ?: 0,
                options = opts,
            )
        }

    private fun formatCorrectAnswer(arr: kotlinx.serialization.json.JsonElement?): String {
        val ja = arr as? JsonArray ?: return ""
        return ja.mapNotNull { item ->
            when (item) {
                is JsonObject -> {
                    val lb = item.str("label").orEmpty()
                    val ct = item.str("content").orEmpty()
                    when {
                        lb.isNotBlank() && ct.isNotBlank() -> "$lb. ${plainText(ct)}"
                        lb.isNotBlank() -> lb
                        else -> plainText(ct)
                    }
                }
                else -> item.toString().trim('"')
            }
        }.filter { it.isNotBlank() }.joinToString("　")
    }

    /** GET /api/exams/{id} → 试卷详情与不含答案的题目列表 */
    suspend fun examTakeDetail(token: String, paperId: Long): ExamTakeDetailDto = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/exams/$paperId", token)) ?: throw ApiError("试卷加载失败")
        val p = o["paper"] as? JsonObject
        ExamTakeDetailDto(
            title = p?.str("title").orEmpty(),
            totalScore = p?.int("totalScore") ?: 0,
            passScore = p?.int("passScore") ?: 60,
            durationMin = p?.int("durationMin") ?: 0,
            questions = parseExamQuestions(o["questions"] as? JsonArray),
        )
    }

    /** POST /api/exams/{id}/start → 开启作答记录并返回 recordId 与截止时间 */
    suspend fun startExam(token: String, paperId: Long): ExamStartDto = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/exams/$paperId/start", token)) ?: throw ApiError("无法开启考试")
        ExamStartDto(
            recordId = o.long("id") ?: throw ApiError("缺少考试记录编号"),
            deadlineAt = o.str("deadlineAt").orEmpty(),
        )
    }

    /** POST /api/exams/{paperId}/submit → 提交试卷并返回得分与通过状态 */
    suspend fun submitExam(
        token: String,
        paperId: Long,
        recordId: Long,
        items: List<Pair<Long, List<String>>>,
    ): ExamSubmitResultDto = withContext(Dispatchers.IO) {
        val itemsJson = items.joinToString(",") { (qid, ans) ->
            val ansArr = ans.joinToString(",") { jsonStr(it) }
            """{"questionId":$qid,"answer":[$ansArr]}"""
        }
        val body = """{"recordId":$recordId,"items":[$itemsJson]}"""
        val o = parse(authReq("POST", "/api/exams/$paperId/submit", token, body)) ?: throw ApiError("交卷响应异常")
        val score = (o["score"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        ExamSubmitResultDto(score = score, passed = o.bool("passed") ?: false)
    }

    /** POST /api/exams/practice/session {count} → 开启刷题练习会话 */
    suspend fun startPractice(token: String, count: Int = 10): PracticeSessionDto = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/exams/practice/session", token, """{"count":$count}"""))
            ?: throw ApiError("开启练习失败")
        PracticeSessionDto(
            sessionId = o.str("sessionId").orEmpty(),
            questions = parseExamQuestions(o["questions"] as? JsonArray),
        )
    }

    /** POST /api/exams/practice/check → 单题即时判分并返回正确答案与解析 */
    suspend fun practiceCheck(
        token: String,
        sessionId: String,
        questionId: Long,
        answer: List<String>,
    ): PracticeCheckDto = withContext(Dispatchers.IO) {
        val ansArr = answer.joinToString(",") { jsonStr(it) }
        val body = """{"sessionId":${jsonStr(sessionId)},"questionId":$questionId,"answer":[$ansArr]}"""
        val o = parse(authReq("POST", "/api/exams/practice/check", token, body)) ?: throw ApiError("判题失败")
        PracticeCheckDto(
            correct = o.bool("correct") ?: false,
            manual = o.bool("manual") ?: false,
            correctText = formatCorrectAnswer(o["correctAnswer"]),
            analysis = plainText(o.str("analysis").orEmpty()),
        )
    }

    /** GET /api/exams/practice/wrong → 我的错题本 */
    suspend fun wrongBook(token: String): List<WrongQuestionDto> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/exams/practice/wrong", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            WrongQuestionDto(
                id = id,
                content = plainText(j.str("content").orEmpty()),
                correctText = formatCorrectAnswer(j["correctAnswer"]),
                lastAnswer = j.str("lastAnswer").orEmpty().let { if (it == "null") "" else it },
                analysis = plainText(j.str("analysis").orEmpty()),
            )
        }
    }

    /** DELETE /api/exams/practice/wrong/{qid} → 标记已掌握并移出错题本 */
    suspend fun clearWrong(token: String, questionId: Long) {
        withContext(Dispatchers.IO) {
            authReq("DELETE", "/api/exams/practice/wrong/$questionId", token)
        }
    }

    /** GET /api/exams/mine → 我的考试记录 */
    suspend fun examRecords(token: String): List<ExamRecordItem> = withContext(Dispatchers.IO) {
        val e = runCatching { Json.parseToJsonElement(getAuth("/api/exams/mine", token)) }.getOrNull()
            ?: return@withContext emptyList()
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            ExamRecordItem(
                id = id,
                paperId = j.long("paperId") ?: 0,
                paperTitle = j.str("paperTitle").orEmpty(),
                score = j.int("score") ?: 0,
                passed = j.bool("passed") ?: false,
                submittedAt = j.str("submittedAt").orEmpty(),
                pendingCount = j.int("pendingCount") ?: 0,
                questionCount = j.int("questionCount") ?: 0,
            )
        }
    }

    private fun parseCourse(j: JsonObject): CourseItem? {
        val id = j.long("id") ?: return null
        return CourseItem(
            id = id,
            title = j.str("title").orEmpty(),
            summary = j.str("summary").orEmpty(),
            category = j.str("category"),
            ownerName = j.str("ownerName"),
            tags = j.str("tags"),
            examPaperId = j.long("examPaperId"),
        )
    }

    /** GET /api/doc-shares/{sid}/docs/{docId} → 取正文（追加流程图时用）。 */
    suspend fun shareDocContent(token: String, shareId: Long, docId: Long): String = withContext(Dispatchers.IO) {
        val o = parse(authReq("GET", "/api/doc-shares/$shareId/docs/$docId", token)) ?: return@withContext ""
        o.str("content").orEmpty()
    }

    /** POST /api/doc-shares/{sid}/docs → 新建共享文档，返回文档 id。 */
    suspend fun createShareDoc(token: String, shareId: Long, title: String, content: String): Long = withContext(Dispatchers.IO) {
        val body = """{"title":${jsonStr(title)},"content":${jsonStr(content)}}"""
        val o = parse(authReq("POST", "/api/doc-shares/$shareId/docs", token, body))
            ?: throw ApiError("创建共享文档响应异常")
        o.long("id") ?: throw ApiError("创建共享文档未返回 id")
    }

    /** PUT /api/doc-shares/{sid}/docs/{docId} → 仅重命名标题（不传 content，不破坏协同态与正文）。 */
    suspend fun renameShareDoc(token: String, shareId: Long, docId: Long, title: String) = withContext(Dispatchers.IO) {
        authReq(
            "PUT", "/api/doc-shares/$shareId/docs/$docId", token,
            """{"title":${jsonStr(title)}}""",
        )
    }

    /** DELETE /api/doc-shares/{sid}/docs/{docId} → 删除共享文档（需文档管理权或文档所有者）。 */
    suspend fun deleteShareDoc(token: String, shareId: Long, docId: Long) = withContext(Dispatchers.IO) {
        authReq("DELETE", "/api/doc-shares/$shareId/docs/$docId", token)
    }

    /** GET /api/doc-templates → 文档模板列表（用于从模板新建共享文档）。 */
    suspend fun docTemplates(token: String): List<DocTemplateItem> = withContext(Dispatchers.IO) {
        // 不吞异常：调用方有加载失败提示；吞掉会让接口故障伪装成「暂无模板」
        val e = Json.parseToJsonElement(authReq("GET", "/api/doc-templates", token))
        (e as? JsonArray).orEmpty().mapNotNull { item ->
            val j = item as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            DocTemplateItem(
                id = id,
                name = j.str("name").orEmpty().ifBlank { "未命名模板" },
                category = j.str("category").orEmpty(),
                description = j.str("description").orEmpty(),
                content = j.str("content").orEmpty(),
            )
        }
    }

    /** POST /api/doc-templates → 管理员将当前文档保存为团队复用模板。 */
    suspend fun createDocTemplate(
        token: String,
        name: String,
        category: String,
        description: String,
        content: String,
    ): DocTemplateItem = withContext(Dispatchers.IO) {
        val body = """{"name":${jsonStr(name.trim())},"category":${jsonStr(category.trim())},"description":${jsonStr(description.trim())},"content":${jsonStr(content)}}"""
        val o = parse(authReq("POST", "/api/doc-templates", token, body))
            ?: throw ApiError("保存模板响应异常")
        DocTemplateItem(
            id = o.long("id") ?: 0L,
            name = o.str("name").orEmpty().ifBlank { name.trim() },
            category = o.str("category").orEmpty(),
            description = o.str("description").orEmpty(),
            content = o.str("content").orEmpty(),
        )
    }

    /** PUT /api/doc-shares/{sid}/docs/{docId} → 覆盖正文（在已有文档追加流程图）。 */
    suspend fun updateShareDoc(token: String, shareId: Long, docId: Long, content: String) = withContext(Dispatchers.IO) {
        authReq(
            "PUT", "/api/doc-shares/$shareId/docs/$docId", token,
            """{"content":${jsonStr(content)}}""",
        )
    }

    /** PUT …/docs/{docId}/tags {tags:[…]} → 更新后的文档（库里 tags 是逗号分隔字符串）。 */
    suspend fun updateShareDocTags(token: String, shareId: Long, docId: Long, tags: List<String>): SharedDocItem =
        withContext(Dispatchers.IO) {
            val arr = tags.map { it.trim() }.filter { it.isNotEmpty() }
                .joinToString(",", prefix = "[", postfix = "]") { jsonStr(it) }
            val o = parse(authReq("PUT", "/api/doc-shares/$shareId/docs/$docId/tags", token, """{"tags":$arr}"""))
                ?: throw ApiError("更新标签响应异常")
            parseSharedDoc(o) ?: throw ApiError("更新标签响应异常（缺少 id）")
        }

    /**
     * 批量改标签之结果：成功篇数 + 逐条跳过原因（无写权限 / 文档已删）。后端不整批回滚。
     */
    data class BatchTagsResult(val ok: Int, val skipped: List<String>)

    /**
     * POST /doc-shares/docs/batch-tags {docs:[{shareId,docId}], add:[], remove:[]}。
     * 「全部文档」跨空间视图多选后用；每篇都要带**真实 shareId**（跨空间视图里那栏的 spaceId 是哨兵 -1）。
     */
    suspend fun batchShareDocTags(
        token: String,
        docs: List<Pair<Long, Long>>,   // shareId to docId
        add: List<String>,
        remove: List<String>,
    ): BatchTagsResult = withContext(Dispatchers.IO) {
        fun arr(list: List<String>) = list.map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString(",", prefix = "[", postfix = "]") { jsonStr(it) }
        val items = docs.joinToString(",", prefix = "[", postfix = "]") { (sid, did) ->
            "{\"shareId\":$sid,\"docId\":$did}"
        }
        val payload = "{\"docs\":$items,\"add\":${arr(add)},\"remove\":${arr(remove)}}"
        val o = parse(authReq("POST", "/api/doc-shares/docs/batch-tags", token, payload))
            ?: throw ApiError("批量更新标签响应异常")
        BatchTagsResult(
            ok = o.int("ok") ?: 0,
            skipped = (o["skipped"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
        )
    }

    /**
     * GET /api/auth/sso/options（免登录）→ `{ldap,oidc,wechat,qq,github,gitee,wps,...}`。
     * 只取布尔项；`oidcLabel` 这类字符串项不在这里用（桌面端 OIDC 走浏览器，见 LoginScreen 注释）。
     */
    suspend fun ssoOptions(): Map<String, Boolean> = withContext(Dispatchers.IO) {
        val o = parse(get("/api/auth/sso/options")) ?: return@withContext emptyMap()
        o.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.booleanOrNull?.let { k to it } }.toMap()
    }

    /**
     * 域账号（AD/LDAP）登录 → 与本地登录同一套会话结构，返回 token。
     * 这条路**不需要浏览器/滑块**：桌面端可以直接做输入框。
     */
    suspend fun ldapLogin(username: String, password: String): String = withContext(Dispatchers.IO) {
        val body = "{\"username\":${JsonPrimitive(username)},\"password\":${JsonPrimitive(password)}}"
        val o = parse(post("/api/auth/sso/ldap/login", body)) ?: throw ApiError("域账号登录响应异常")
        o.str("token") ?: throw ApiError("域账号登录响应缺少 token")
    }

    /** App 扫一扫登录：一次性票据（`POST /api/auth/qr/ticket`，免登录） */
    data class QrTicket(val ticket: String, val code: String, val expireAt: Long, val secret: String)

    /** 轮询结果：PENDING / SCANNED / CONFIRMED / REJECTED / EXPIRED / UNKNOWN；CONFIRMED 时带一次性 token */
    data class QrStatus(val status: String, val token: String?, val username: String?)

    suspend fun qrTicket(): QrTicket = withContext(Dispatchers.IO) {
        val os = System.getProperty("os.name").orEmpty()
        val o = parse(post("/api/auth/qr/ticket", """{"client":"desktop","os":${jsonStr(os)}}""")) ?: throw ApiError("获取登录码响应异常")
        QrTicket(o.str("ticket").orEmpty(), o.str("code").orEmpty(), o.long("expireAt") ?: 0L, o.str("secret").orEmpty())
    }

    /** secret 只有申请票据的进程知道（不在二维码里）：光有 ticket 换不到会话 */
    suspend fun qrStatus(ticket: String, secret: String): QrStatus = withContext(Dispatchers.IO) {
        // ticket / secret 都是 base64url（只有 A-Za-z0-9-_），不需要再编码
        val o = parse(get("/api/auth/qr/status?ticket=$ticket&secret=$secret")) ?: throw ApiError("查询登录状态失败")
        QrStatus(o.str("status").orEmpty(), o.str("token"), o.str("username"))
    }

    /**
     * GET /api/admin/settings/{key} → `{value:"<json>"}`。注意 **value 本身是一个 JSON 字符串**，
     * 后端把 kub 里的扁平配置整体塞进 value；这里把内层字符串原样返回，由界面按字段类型渲染。
     * 权限：SITE_SETTINGS_MANAGE 或 CORE_MAINTAIN。
     */
    suspend fun adminSettingRaw(token: String, key: String): String = withContext(Dispatchers.IO) {
        parse(getAuth("/api/admin/settings/$key", token))?.str("value").orEmpty()
    }

    /** PUT /api/admin/settings/{key} `{value:"<json>"}` —— 与网页端后台写同一份数据 */
    suspend fun adminSaveSetting(token: String, key: String, json: String): Unit = withContext(Dispatchers.IO) {
        authReq("PUT", "/api/admin/settings/$key", token, "{\"value\":${JsonPrimitive(json)}}")
    }

    // ---------- 集成中心 · TRTC Chat 离线推送（仅 ADMIN） ----------

    /** GET /api/admin/integrations/trtc-chat；secretKey 是脱敏回显（`****尾4位`），无配置时无该字段。 */
    data class TrtcConfig(
        val enabled: Boolean,
        val sdkAppId: String,
        val secretKey: String,
        val adminId: String,
        val configured: Boolean,
    )

    suspend fun adminTrtcConfig(token: String): TrtcConfig = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/integrations/trtc-chat", token)) ?: throw ApiError("集成配置响应异常")
        TrtcConfig(
            enabled = o.bool("enabled") ?: false,
            sdkAppId = o.str("sdkAppId").orEmpty(),
            secretKey = o.str("secretKey").orEmpty(),
            adminId = o.str("adminId").orEmpty().ifBlank { "administrator" },
            configured = o.bool("configured") ?: false,
        )
    }

    /** PUT /api/admin/integrations/trtc-chat。secretKey 传空串 = 保留原值（后端 merge）。 */
    suspend fun adminSaveTrtc(token: String, enabled: Boolean, sdkAppId: String, secretKey: String, adminId: String) {
        withContext(Dispatchers.IO) {
            val body = "{\"enabled\":$enabled,\"sdkAppId\":${JsonPrimitive(sdkAppId)}," +
                "\"secretKey\":${JsonPrimitive(secretKey)},\"adminId\":${JsonPrimitive(adminId)}}"
            authReq("PUT", "/api/admin/integrations/trtc-chat", token, body)
        }
    }

    /** POST /api/admin/integrations/trtc-chat/test → 给当前管理员的 TRTC 账号发一条测试消息，返回 trtcUserId。 */
    suspend fun adminTestTrtc(token: String): String = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/admin/integrations/trtc-chat/test", token, "{}"))
            ?: throw ApiError("测试响应异常")
        o.str("trtcUserId").orEmpty()
    }

    // ---------- 客户端下载中心（GET /api/public/download-config 免登录 + PUT settings/download_center） ----------

    /** 下载中心配置；未配置时后端默认「全开启 + 默认文案」。 */
    data class DownloadCenterConfig(
        val enabled: Boolean,
        val app: Boolean,
        val desktop: Boolean,
        val title: String,
        val desc: String,
    )

    suspend fun downloadCenterConfig(): DownloadCenterConfig = withContext(Dispatchers.IO) {
        val o = parse(get("/api/public/download-config")) ?: throw ApiError("下载配置响应异常")
        DownloadCenterConfig(
            enabled = o.bool("enabled") ?: true,
            app = o.bool("app") ?: true,
            desktop = o.bool("desktop") ?: true,
            title = o.str("title").orEmpty().ifBlank { "客户端下载" },
            desc = o.str("desc").orEmpty().ifBlank { "下载知识库客户端，随时随地使用" },
        )
    }

    /** PUT /api/admin/settings/download_center `{value:"<json>"}`，需 SITE_SETTINGS_MANAGE / CORE_MAINTAIN。 */
    suspend fun adminSaveDownloadCenter(token: String, cfg: DownloadCenterConfig) {
        withContext(Dispatchers.IO) {
            val payload = "{\"enabled\":${cfg.enabled},\"app\":${cfg.app},\"desktop\":${cfg.desktop}," +
                "\"title\":${JsonPrimitive(cfg.title)},\"desc\":${JsonPrimitive(cfg.desc)}}"
            adminSaveSetting(token, "download_center", payload)
        }
    }

    // 版本信息复用已有的顶层 `AppVersionInfo` + `appVersion(channel)`（GET /api/public/app-version?channel=…）

    // ---------- 邮件设置（/api/admin/mail/*，权限 SITE_SETTINGS_MANAGE | CORE_MAINTAIN） ----------

    data class MailConfig(
        val enabled: Boolean,
        val host: String,
        val port: Int,
        val encryption: String,
        val username: String,
        val fromName: String,
        val fromAddress: String,
        val passwordSet: Boolean,
        val configured: Boolean,
    )

    suspend fun adminMailConfig(token: String): MailConfig = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/mail/config", token)) ?: throw ApiError("邮件配置响应异常")
        MailConfig(
            enabled = o.bool("enabled") ?: false,
            host = o.str("host").orEmpty(),
            port = (o.long("port") ?: 465L).toInt(),
            encryption = o.str("encryption").orEmpty().ifBlank { "SSL" },
            username = o.str("username").orEmpty(),
            fromName = o.str("fromName").orEmpty(),
            fromAddress = o.str("fromAddress").orEmpty(),
            passwordSet = o.bool("passwordSet") ?: false,
            configured = o.bool("configured") ?: false,
        )
    }

    /** password 传空串 = 保留原密码。 */
    suspend fun adminSaveMailConfig(
        token: String, enabled: Boolean, host: String, port: Int, encryption: String,
        username: String, password: String, fromName: String, fromAddress: String,
    ) {
        withContext(Dispatchers.IO) {
            val body = "{\"enabled\":$enabled,\"host\":${JsonPrimitive(host)},\"port\":$port," +
                "\"encryption\":${JsonPrimitive(encryption)},\"username\":${JsonPrimitive(username)}," +
                "\"password\":${JsonPrimitive(password)},\"fromName\":${JsonPrimitive(fromName)}," +
                "\"fromAddress\":${JsonPrimitive(fromAddress)}}"
            authReq("PUT", "/api/admin/mail/config", token, body)
        }
    }

    suspend fun adminTestMail(token: String, to: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/mail/test", token, "{\"to\":${JsonPrimitive(to)}}")
        }
    }

    suspend fun adminSendMail(token: String, to: String, subject: String, body: String) {
        withContext(Dispatchers.IO) {
            authReq(
                "POST", "/api/admin/mail/send", token,
                "{\"to\":${JsonPrimitive(to)},\"subject\":${JsonPrimitive(subject)},\"body\":${JsonPrimitive(body)}}",
            )
        }
    }

    data class MailTemplate(val subject: String, val body: String)

    data class MailTemplates(
        val templates: Map<String, MailTemplate>,
        val defaults: Map<String, MailTemplate>,
        val vars: Map<String, String>,
    )

    private fun parseTplMap(o: JsonObject?): Map<String, MailTemplate> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, MailTemplate>()
        for ((k, v) in o) {
            val t = v as? JsonObject ?: continue
            out[k] = MailTemplate(t.str("subject").orEmpty(), t.str("body").orEmpty())
        }
        return out
    }

    suspend fun adminMailTemplates(token: String): MailTemplates = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/mail/templates", token)) ?: throw ApiError("邮件模板响应异常")
        val vars = LinkedHashMap<String, String>()
        (o["vars"] as? JsonObject)?.forEach { (k, v) -> vars[k] = (v as? JsonPrimitive)?.content.orEmpty() }
        MailTemplates(
            templates = parseTplMap(o["templates"] as? JsonObject),
            defaults = parseTplMap(o["defaults"] as? JsonObject),
            vars = vars,
        )
    }

    /** 只提交 reset/verify/notify 三项（未提供的后端会保留原值）。 */
    suspend fun adminSaveMailTemplates(token: String, tpls: Map<String, MailTemplate>) {
        withContext(Dispatchers.IO) {
            fun one(t: MailTemplate?): String = if (t == null) "null"
            else "{\"subject\":${JsonPrimitive(t.subject)},\"body\":${JsonPrimitive(t.body)}}"
            val body = "{\"reset\":${one(tpls["reset"])},\"verify\":${one(tpls["verify"])}," +
                "\"notify\":${one(tpls["notify"])}}"
            authReq("PUT", "/api/admin/mail/templates", token, body)
        }
    }

    data class ResetMailResult(
        val emailed: Boolean,
        val sendError: String?,
        val email: String,
        val link: String,
        val expiresAt: String,
    )

    suspend fun adminResetMail(token: String, account: String): ResetMailResult = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/admin/mail/reset-mail", token, "{\"account\":${JsonPrimitive(account)}}"))
            ?: throw ApiError("重置邮件响应异常")
        ResetMailResult(
            emailed = o.bool("emailed") ?: false,
            sendError = o.str("sendError"),
            email = o.str("email").orEmpty(),
            link = o.str("link").orEmpty(),
            expiresAt = o.str("expiresAt").orEmpty(),
        )
    }

    // ---------- 企业登录 SSO（/api/admin/sso/*，权限 SSO_MANAGE | ADMIN） ----------

    /** 各 provider 的配置（脱敏：密码字段只回 hasXxx 标记）。provider ∈ ldap/oidc/wps/wechat/qq/gitee/github。 */
    suspend fun adminSsoGet(token: String, provider: String): JsonObject = withContext(Dispatchers.IO) {
        parse(getAuth("/api/admin/sso/$provider", token)) ?: throw ApiError("SSO 配置响应异常")
    }

    /** 保存并返回新的脱敏配置。secret 字段传空串或 null = 保留原值。 */
    suspend fun adminSsoSave(token: String, provider: String, body: String): JsonObject = withContext(Dispatchers.IO) {
        parse(authReq("PUT", "/api/admin/sso/$provider", token, body)) ?: throw ApiError("保存响应异常")
    }

    data class SsoTestResult(val ok: Boolean, val message: String)

    /** LDAP 测试连接：用服务账号试 bind 一次。 */
    suspend fun adminSsoLdapTest(token: String): SsoTestResult = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/admin/sso/ldap/test", token, "{}"))
        SsoTestResult(o?.bool("ok") ?: false, o?.str("message").orEmpty())
    }

    // ---------- 检索测试（GET /api/admin/search/test，ADMIN 或 ADMIN_VIEW；纯只读） ----------

    data class SearchHit(
        val id: Long,
        val score: Double?,
        val title: String,
        val category: String,
        val snippet: String,
        val ownerName: String,
        val updatedAt: String,
    )

    data class SearchProbe(
        val engine: String,
        val meiliEnabled: Boolean,
        val tookMs: Long,
        val total: Long,
        val hits: List<SearchHit>,
    )

    suspend fun adminSearchTest(token: String, q: String, category: String): SearchProbe = withContext(Dispatchers.IO) {
        val qq = java.net.URLEncoder.encode(q, "UTF-8")
        val cc = if (category.isBlank()) "" else "&category=" + java.net.URLEncoder.encode(category, "UTF-8")
        val o = parse(getAuth("/api/admin/search/test?q=$qq$cc", token)) ?: throw ApiError("检索测试响应异常")
        val hits = (o["hits"] as? JsonArray)?.mapNotNull { item ->
            val h = item as? JsonObject ?: return@mapNotNull null
            SearchHit(
                id = h.long("id") ?: 0L,
                score = (h["score"] as? JsonPrimitive)?.content?.toDoubleOrNull(),
                title = h.str("title").orEmpty(),
                category = h.str("category").orEmpty(),
                snippet = h.str("snippet").orEmpty(),
                ownerName = h.str("ownerName").orEmpty(),
                updatedAt = h.str("updatedAt").orEmpty(),
            )
        }.orEmpty()
        SearchProbe(
            engine = o.str("engine").orEmpty(),
            meiliEnabled = o.bool("meiliEnabled") ?: false,
            tookMs = o.long("tookMs") ?: 0L,
            total = o.long("total") ?: 0L,
            hits = hits,
        )
    }

    /** POST /api/admin/search/reindex（仅 ADMIN；Meilisearch 未启用 → 400）。 */
    suspend fun adminSearchReindex(token: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/search/reindex", token, "{}")
        }
    }

    // ---------- 题库 / 试卷（/api/admin/exams/*） ----------

    data class ExamOption(val label: String, val content: String, val isCorrect: Boolean)

    data class ExamQuestion(
        val id: Long,
        val type: String,
        val content: String,
        val analysis: String,
        val difficulty: Int,
        val category: String,
        val createdAt: String,
        val options: List<ExamOption>,
    )

    private fun examQuestionFrom(o: JsonObject): ExamQuestion {
        val opts = (o["options"] as? JsonArray)?.mapNotNull { it2 ->
            val e = it2 as? JsonObject ?: return@mapNotNull null
            ExamOption(e.str("label").orEmpty(), e.str("content").orEmpty(), e.bool("isCorrect") ?: false)
        }.orEmpty()
        return ExamQuestion(
            id = o.long("id") ?: 0L,
            type = o.str("type").orEmpty().ifBlank { "SINGLE" },
            content = o.str("content").orEmpty(),
            analysis = o.str("analysis").orEmpty(),
            difficulty = (o.long("difficulty") ?: 1L).toInt(),
            category = o.str("category").orEmpty(),
            createdAt = o.str("createdAt").orEmpty(),
            options = opts,
        )
    }

    suspend fun adminQuestions(token: String, category: String): List<ExamQuestion> = withContext(Dispatchers.IO) {
        val q = if (category.isBlank()) "" else "?category=" + java.net.URLEncoder.encode(category, "UTF-8")
        val e = Json.parseToJsonElement(authReq("GET", "/api/admin/exams/questions$q", token))
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { (it as? JsonObject)?.let(::examQuestionFrom) }
    }

    suspend fun adminQuestionDetail(token: String, id: Long): ExamQuestion = withContext(Dispatchers.IO) {
        val o = parse(authReq("GET", "/api/admin/exams/questions/$id", token)) ?: throw ApiError("题目详情响应异常")
        examQuestionFrom(o)
    }

    /** id=null 新建，否则更新。options 仅客观题（单选/多选/判断）需要。 */
    suspend fun adminSaveQuestion(
        token: String, id: Long?, type: String, content: String, analysis: String,
        difficulty: Int, category: String, options: List<ExamOption>,
    ): ExamQuestion = withContext(Dispatchers.IO) {
        val q = "{\"type\":${JsonPrimitive(type)},\"content\":${JsonPrimitive(content)}," +
            "\"analysis\":${JsonPrimitive(analysis)},\"difficulty\":$difficulty,\"category\":${JsonPrimitive(category)}}"
        val opts = options.joinToString(",", "[", "]") {
            "{\"label\":${JsonPrimitive(it.label)},\"content\":${JsonPrimitive(it.content)},\"isCorrect\":${it.isCorrect}}"
        }
        val body = "{\"question\":$q,\"options\":$opts}"
        val res = if (id == null) authReq("POST", "/api/admin/exams/questions", token, body)
        else authReq("PUT", "/api/admin/exams/questions/$id", token, body)
        examQuestionFrom(parse(res) ?: throw ApiError("保存题目响应异常"))
    }

    suspend fun adminDeleteQuestion(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/exams/questions/$id", token) }
    }

    suspend fun adminBatchDeleteQuestions(token: String, ids: List<Long>) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/exams/questions/batch-delete", token, "{\"ids\":${ids.joinToString(",", "[", "]")}}")
        }
    }

    data class AdminPaperItem(
        val id: Long,
        val title: String,
        val description: String,
        val totalScore: Int,
        val passScore: Int,
        val practiceEnabled: Boolean,
        val mockEnabled: Boolean,
        val durationMin: Int,
        val status: String,
        val questionCount: Int,
        val createdAt: String,
    )

    private fun examPaperFrom(o: JsonObject) = AdminPaperItem(
        id = o.long("id") ?: 0L,
        title = o.str("title").orEmpty(),
        description = o.str("description").orEmpty(),
        totalScore = (o.long("totalScore") ?: 0L).toInt(),
        passScore = (o.long("passScore") ?: 60L).toInt(),
        practiceEnabled = o.bool("practiceEnabled") ?: true,
        mockEnabled = o.bool("mockEnabled") ?: false,
        durationMin = (o.long("durationMin") ?: 0L).toInt(),
        status = o.str("status").orEmpty().ifBlank { "PUBLISHED" },
        questionCount = (o.long("questionCount") ?: 0L).toInt(),
        createdAt = o.str("createdAt").orEmpty(),
    )

    suspend fun adminPapers(token: String): List<AdminPaperItem> = withContext(Dispatchers.IO) {
        val e = Json.parseToJsonElement(authReq("GET", "/api/admin/exams/papers", token))
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { (it as? JsonObject)?.let(::examPaperFrom) }
    }

    /** id=null 新建。totalScore 一般由组卷决定，传 null 时不发该字段。 */
    suspend fun adminSavePaper(
        token: String, id: Long?, title: String, description: String, passScore: Int,
        durationMin: Int, status: String, practiceEnabled: Boolean, mockEnabled: Boolean, totalScore: Int?,
    ): AdminPaperItem = withContext(Dispatchers.IO) {
        val extra = if (totalScore != null) ",\"totalScore\":$totalScore" else ""
        val body = "{\"title\":${JsonPrimitive(title)},\"description\":${JsonPrimitive(description)}," +
            "\"passScore\":$passScore,\"durationMin\":$durationMin,\"status\":${JsonPrimitive(status)}," +
            "\"practiceEnabled\":$practiceEnabled,\"mockEnabled\":$mockEnabled$extra}"
        val res = if (id == null) authReq("POST", "/api/admin/exams/papers", token, body)
        else authReq("PUT", "/api/admin/exams/papers/$id", token, body)
        examPaperFrom(parse(res) ?: throw ApiError("保存试卷响应异常"))
    }

    suspend fun adminDeletePaper(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/exams/papers/$id", token) }
    }

    suspend fun adminBatchDeletePapers(token: String, ids: List<Long>) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/exams/papers/batch-delete", token, "{\"ids\":${ids.joinToString(",", "[", "]")}}")
        }
    }

    suspend fun adminSetPaperMock(token: String, id: Long, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/exams/papers/$id/mock", token, "{\"enabled\":$enabled}")
        }
    }

    /** items = (questionId, score)。保存后后端重算试卷总分/题量。 */
    suspend fun adminAssemble(token: String, paperId: Long, items: List<Pair<Long, Int>>) {
        withContext(Dispatchers.IO) {
            val arr = items.joinToString(",", "[", "]") {
                "{\"questionId\":${it.first},\"score\":${it.second}}"
            }
            authReq("POST", "/api/admin/exams/papers/$paperId/assemble", token, "{\"items\":$arr}")
        }
    }

    // ---------- 培训管理（`/api/admin/courses` 课程 + 章节） ----------

    data class AdminCourseItem(
        val id: Long,
        val title: String,
        val cover: String,
        val summary: String,
        val category: String,
        val level: Int,
        val sortOrder: Int,
        val learningMode: String,
        val freeLearn: Boolean,
        val progressBar: Boolean,
        val tags: String,
        val status: String,
        val content: String,
        val examPaperId: Long?,
        val chapterCount: Int,
        val totalDurationMin: Int,
        val createdAt: String,
    )

    private fun courseFrom(o: JsonObject) = AdminCourseItem(
        id = o.long("id") ?: 0L,
        title = o.str("title").orEmpty(),
        cover = o.str("cover").orEmpty(),
        summary = o.str("summary").orEmpty(),
        category = o.str("category").orEmpty(),
        level = (o.long("level") ?: 1L).toInt(),
        sortOrder = (o.long("sortOrder") ?: 0L).toInt(),
        learningMode = o.str("learningMode").orEmpty().ifBlank { "FREE" },
        freeLearn = o.bool("freeLearn") ?: true,
        progressBar = o.bool("progressBar") ?: true,
        tags = o.str("tags").orEmpty(),
        status = o.str("status").orEmpty().ifBlank { "PUBLISHED" },
        content = o.str("content").orEmpty(),
        examPaperId = o.long("examPaperId"),
        chapterCount = (o.long("chapterCount") ?: 0L).toInt(),
        totalDurationMin = (o.long("totalDurationMin") ?: 0L).toInt(),
        createdAt = o.str("createdAt").orEmpty(),
    )

    suspend fun adminCourses(token: String): List<AdminCourseItem> = withContext(Dispatchers.IO) {
        val e = Json.parseToJsonElement(authReq("GET", "/api/admin/courses", token))
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { (it as? JsonObject)?.let(::courseFrom) }
    }

    suspend fun adminSaveCourse(
        token: String, id: Long?, title: String, cover: String, summary: String, category: String,
        level: Int, sortOrder: Int, learningMode: String, freeLearn: Boolean, progressBar: Boolean,
        tags: String, status: String, content: String, examPaperId: Long?,
    ): AdminCourseItem = withContext(Dispatchers.IO) {
        val exam = if (examPaperId != null) examPaperId.toString() else "null"
        val body = "{\"title\":${JsonPrimitive(title)},\"cover\":${JsonPrimitive(cover)}," +
            "\"summary\":${JsonPrimitive(summary)},\"category\":${JsonPrimitive(category)},\"level\":$level," +
            "\"sortOrder\":$sortOrder,\"learningMode\":${JsonPrimitive(learningMode)}," +
            "\"freeLearn\":$freeLearn,\"progressBar\":$progressBar,\"tags\":${JsonPrimitive(tags)}," +
            "\"status\":${JsonPrimitive(status)},\"content\":${JsonPrimitive(content)},\"examPaperId\":$exam}"
        val res = if (id == null) authReq("POST", "/api/admin/courses", token, body)
        else authReq("PUT", "/api/admin/courses/$id", token, body)
        courseFrom(parse(res) ?: throw ApiError("保存课程响应异常"))
    }

    suspend fun adminDeleteCourse(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/courses/$id", token) }
    }

    data class AdminChapterItem(
        val id: Long,
        val courseId: Long,
        val title: String,
        val content: String,
        val articleId: Long?,
        val sortOrder: Int,
        val durationMin: Int,
    )

    private fun chapterFrom(o: JsonObject) = AdminChapterItem(
        id = o.long("id") ?: 0L,
        courseId = o.long("courseId") ?: 0L,
        title = o.str("title").orEmpty(),
        content = o.str("content").orEmpty(),
        articleId = o.long("articleId"),
        sortOrder = (o.long("sortOrder") ?: 0L).toInt(),
        durationMin = (o.long("durationMin") ?: 0L).toInt(),
    )

    suspend fun adminChapters(token: String, courseId: Long): List<AdminChapterItem> = withContext(Dispatchers.IO) {
        val e = Json.parseToJsonElement(authReq("GET", "/api/admin/courses/$courseId/chapters", token))
        val arr = e as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { (it as? JsonObject)?.let(::chapterFrom) }
    }

    suspend fun adminSaveChapter(
        token: String, id: Long?, courseId: Long, title: String, content: String,
        articleId: Long?, sortOrder: Int, durationMin: Int,
    ): AdminChapterItem = withContext(Dispatchers.IO) {
        val art = if (articleId != null) articleId.toString() else "null"
        val body = "{\"courseId\":$courseId,\"title\":${JsonPrimitive(title)},\"content\":${JsonPrimitive(content)}," +
            "\"articleId\":$art,\"sortOrder\":$sortOrder,\"durationMin\":$durationMin}"
        val res = if (id == null) authReq("POST", "/api/admin/courses/chapters", token, body)
        else authReq("PUT", "/api/admin/courses/chapters/$id", token, body)
        chapterFrom(parse(res) ?: throw ApiError("保存章节响应异常"))
    }

    suspend fun adminDeleteChapter(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/courses/chapters/$id", token) }
    }

    /**
     * GET /api/doc-shares/export → zip 字节流，直接写进 [dest]（需 DOC_EXPORT 权限）。
     *
     * 走 [sendAuth] 而不是自建 HttpClient：导出也可能被网关重定向，同源要保留 token、跨源要剥离。
     * 出错时后端返回的是 JSON `{error}`，即便这里是二进制处理器也要把 body 读出来解析，
     * 否则用户只能看到「服务器返回 403」，不知道是缺权限。
     */
    suspend fun exportShareDocs(token: String, dest: java.nio.file.Path): java.nio.file.Path =
        withContext(Dispatchers.IO) {
            val resp = sendAuth(
                "GET", uri("/api/doc-shares/export"), token, null, null, 120,
                HttpResponse.BodyHandlers.ofInputStream(),
            )
            if (resp.statusCode() >= 400) {
                val text = runCatching { resp.body().use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
                val msg = parse(text)?.str("error")
                throw ApiError(msg ?: "导出失败（HTTP ${resp.statusCode()}）")
            }
            resp.body().use { input ->
                java.nio.file.Files.newOutputStream(dest).use { out -> input.copyTo(out, 1 shl 16) }
            }
            dest
        }

    /**
     * POST …/docs/{docId}/move {targetShareId} → 移动后的文档。
     * 需要空间/文档管理员或**文档所有者**；目标空间必须有写权限（配额仍算原所有者）。
     */
    suspend fun moveShareDoc(token: String, shareId: Long, docId: Long, targetShareId: Long): SharedDocItem =
        withContext(Dispatchers.IO) {
            val o = parse(
                authReq("POST", "/api/doc-shares/$shareId/docs/$docId/move", token, """{"targetShareId":$targetShareId}""")
            ) ?: throw ApiError("移动文档响应异常")
            parseSharedDoc(o) ?: throw ApiError("移动文档响应异常（缺少 id）")
        }

    // ================= 资产管理（内容与运营 5/5，2026-12-03） =================
    // 接口归 AdminAssetController（权限 ASSET_MANAGE）。台账支持服务端分页/多条件筛选，
    // 借还记录、变更日志、分类管理各自独立；Excel 导入导出复用通用下载/上传能力。

    data class AdminAssetItem(
        val id: Long,
        val code: String,
        val name: String,
        val categoryId: Long?,
        val categoryName: String,
        val brand: String,
        val model: String,
        val sn: String,
        val status: String,
        val ownerName: String,
        val department: String,
        val location: String,
        val purchaseDate: String,
        val price: Double?,
        val warrantyExpire: String,
        val supplier: String,
        val remark: String,
        val imageUrl: String,
        val borrowStatus: String,
        val createdAt: String,
    )

    data class AssetStats(
        val total: Long,
        val byStatus: Map<String, Long>,
        val borrowed: Long,
        val overdue: Long,
        val totalValue: Double,
    )

    data class AssetBorrowItem(
        val id: Long,
        val assetId: Long?,
        val assetName: String,
        val borrower: String,
        val borrowReason: String,
        val borrowAt: String,
        val expectedReturnAt: String,
        val returnAt: String,
        val status: String,
        val returnRemark: String,
    )

    data class AssetLogItem(
        val action: String,
        val operatorName: String,
        val detail: String,
        val createdAt: String,
    )

    data class AssetCategoryItem(
        val id: Long,
        val name: String,
        val parentId: Long?,
        val sort: Int,
    )

    private fun parseAsset(j: JsonObject): AdminAssetItem? {
        val id = j.long("id") ?: return null
        val priceRaw = (j["price"] as? JsonPrimitive)?.contentOrNull
        return AdminAssetItem(
            id = id,
            code = j.str("code").orEmpty(),
            name = j.str("name").orEmpty(),
            categoryId = j.long("categoryId"),
            categoryName = j.str("categoryName").orEmpty(),
            brand = j.str("brand").orEmpty(),
            model = j.str("model").orEmpty(),
            sn = j.str("sn").orEmpty(),
            status = j.str("status").orEmpty(),
            ownerName = j.str("ownerName").orEmpty(),
            department = j.str("department").orEmpty(),
            location = j.str("location").orEmpty(),
            purchaseDate = j.str("purchaseDate").orEmpty(),
            price = priceRaw?.toDoubleOrNull(),
            warrantyExpire = j.str("warrantyExpire").orEmpty(),
            supplier = j.str("supplier").orEmpty(),
            remark = j.str("remark").orEmpty(),
            imageUrl = j.str("imageUrl").orEmpty(),
            borrowStatus = j.str("borrowStatus").orEmpty(),
            createdAt = j.str("createdAt").orEmpty(),
        )
    }

    /** GET /api/admin/assets?…（Spring Page）→ PageBox */
    suspend fun adminAssetsPage(
        token: String, keyword: String = "", categoryId: Long? = null,
        status: String = "", borrowStatus: String = "", ownerName: String = "",
        department: String = "", page: Int = 0, size: Int = 15, sort: String = "newest",
    ): PageBox<AdminAssetItem> = withContext(Dispatchers.IO) {
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        val q = StringBuilder("/api/admin/assets?page=$page&size=$size&sort=$sort")
        if (keyword.isNotBlank()) q.append("&keyword=${enc(keyword)}")
        if (categoryId != null) q.append("&categoryId=$categoryId")
        if (status.isNotBlank()) q.append("&status=${enc(status)}")
        if (borrowStatus.isNotBlank()) q.append("&borrowStatus=${enc(borrowStatus)}")
        if (ownerName.isNotBlank()) q.append("&ownerName=${enc(ownerName)}")
        if (department.isNotBlank()) q.append("&department=${enc(department)}")
        val (arr, total) = pageParts(getAuth(q.toString(), token))
        val items = arr.mapNotNull { (it as? JsonObject)?.let(::parseAsset) }
        PageBox(items, total, page, size)
    }

    /** GET /api/admin/assets/stats → {total, byStatus:{IN_USE:..}, borrowed, overdue, totalValue} */
    suspend fun adminAssetStats(token: String): AssetStats = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/assets/stats", token)) ?: throw ApiError("资产统计响应异常")
        val byStatus = LinkedHashMap<String, Long>()
        (o["byStatus"] as? JsonObject)?.forEach { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.let { byStatus[k] = it }
        }
        AssetStats(
            total = o.long("total") ?: 0L,
            byStatus = byStatus,
            borrowed = o.long("borrowed") ?: 0L,
            overdue = o.long("overdue") ?: 0L,
            totalValue = (o["totalValue"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 0.0,
        )
    }

    suspend fun adminAsset(token: String, id: Long): AdminAssetItem = withContext(Dispatchers.IO) {
        parseAsset(parse(getAuth("/api/admin/assets/$id", token)) ?: throw ApiError("资产详情响应异常"))
            ?: throw ApiError("资产详情响应异常")
    }

    suspend fun adminSaveAsset(
        token: String, id: Long?, code: String, name: String, categoryId: Long?, status: String,
        brand: String, model: String, sn: String, ownerName: String, department: String, location: String,
        purchaseDate: String, price: String, warrantyExpire: String, supplier: String, remark: String,
        imageUrl: String,
    ): AdminAssetItem = withContext(Dispatchers.IO) {
        val cat = categoryId?.toString() ?: "null"
        val priceJson = if (price.isBlank()) "null" else price.toDoubleOrNull()?.toString() ?: "null"
        val pd = if (purchaseDate.isBlank()) "null" else JsonPrimitive(purchaseDate).toString()
        val we = if (warrantyExpire.isBlank()) "null" else JsonPrimitive(warrantyExpire).toString()
        val body = "{\"code\":${JsonPrimitive(code)},\"name\":${JsonPrimitive(name)}," +
            "\"categoryId\":$cat,\"status\":${JsonPrimitive(status)}," +
            "\"brand\":${JsonPrimitive(brand)},\"model\":${JsonPrimitive(model)},\"sn\":${JsonPrimitive(sn)}," +
            "\"ownerName\":${JsonPrimitive(ownerName)},\"department\":${JsonPrimitive(department)}," +
            "\"location\":${JsonPrimitive(location)},\"purchaseDate\":$pd,\"price\":$priceJson," +
            "\"warrantyExpire\":$we,\"supplier\":${JsonPrimitive(supplier)}," +
            "\"remark\":${JsonPrimitive(remark)},\"imageUrl\":${JsonPrimitive(imageUrl)}}"
        val res = if (id == null) authReq("POST", "/api/admin/assets", token, body)
        else authReq("PUT", "/api/admin/assets/$id", token, body)
        parseAsset(parse(res) ?: throw ApiError("保存资产响应异常")) ?: throw ApiError("保存资产响应异常")
    }

    suspend fun adminDeleteAsset(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/assets/$id", token) }
    }

    /** POST /api/admin/assets/batch-delete body 是 id 数组 → {ok, deleted, skipped} */
    suspend fun adminBatchDeleteAssets(token: String, ids: List<Long>): JsonObject = withContext(Dispatchers.IO) {
        parse(authReq("POST", "/api/admin/assets/batch-delete", token, ids.joinToString(",", "[", "]")))
            ?: JsonObject(emptyMap())
    }

    suspend fun adminAssetBorrows(token: String, id: Long): List<AssetBorrowItem> = withContext(Dispatchers.IO) {
        val arr = runCatching { Json.parseToJsonElement(getAuth("/api/admin/assets/$id/borrows", token)) }.getOrNull() as? JsonArray
            ?: return@withContext emptyList()
        arr.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            val bid = j.long("id") ?: return@mapNotNull null
            AssetBorrowItem(
                id = bid,
                assetId = j.long("assetId"),
                assetName = j.str("assetName").orEmpty(),
                borrower = j.str("borrower").orEmpty(),
                borrowReason = j.str("borrowReason").orEmpty(),
                borrowAt = j.str("borrowAt").orEmpty(),
                expectedReturnAt = j.str("expectedReturnAt").orEmpty(),
                returnAt = j.str("returnAt").orEmpty(),
                status = j.str("status").orEmpty(),
                returnRemark = j.str("returnRemark").orEmpty(),
            )
        }
    }

    suspend fun adminBorrowAsset(token: String, id: Long, borrower: String, borrowReason: String, expectedReturnAt: String) {
        withContext(Dispatchers.IO) {
            val exp = if (expectedReturnAt.isBlank()) "null" else JsonPrimitive(expectedReturnAt).toString()
            val body = "{\"borrower\":${JsonPrimitive(borrower)},\"borrowReason\":${JsonPrimitive(borrowReason)},\"expectedReturnAt\":$exp}"
            authReq("POST", "/api/admin/assets/$id/borrow", token, body)
        }
    }

    suspend fun adminReturnAsset(token: String, id: Long, borrowId: Long, returnRemark: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/assets/$id/borrow/$borrowId/return", token,
                "{\"returnRemark\":${JsonPrimitive(returnRemark)}}")
        }
    }

    suspend fun adminAssetLogs(token: String, id: Long): List<AssetLogItem> = withContext(Dispatchers.IO) {
        val arr = runCatching { Json.parseToJsonElement(getAuth("/api/admin/assets/$id/logs", token)) }.getOrNull() as? JsonArray
            ?: return@withContext emptyList()
        arr.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            AssetLogItem(
                action = j.str("action").orEmpty(),
                operatorName = j.str("operatorName").orEmpty(),
                detail = j.str("detail").orEmpty(),
                createdAt = j.str("createdAt").orEmpty(),
            )
        }
    }

    suspend fun adminAssetCategories(token: String): List<AssetCategoryItem> = withContext(Dispatchers.IO) {
        val arr = runCatching { Json.parseToJsonElement(getAuth("/api/admin/assets/categories", token)) }.getOrNull() as? JsonArray
            ?: return@withContext emptyList()
        arr.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            val cid = j.long("id") ?: return@mapNotNull null
            AssetCategoryItem(
                id = cid,
                name = j.str("name").orEmpty(),
                parentId = j.long("parentId"),
                sort = j.int("sort") ?: 0,
            )
        }
    }

    suspend fun adminSaveAssetCategory(token: String, id: Long?, name: String, parentId: Long?, sort: Int) {
        withContext(Dispatchers.IO) {
            val parent = parentId?.toString() ?: "null"
            val body = "{\"name\":${JsonPrimitive(name)},\"parentId\":$parent,\"sort\":$sort}"
            if (id == null) authReq("POST", "/api/admin/assets/categories", token, body)
            else authReq("PUT", "/api/admin/assets/categories/$id", token, body)
        }
    }

    suspend fun adminDeleteAssetCategory(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/assets/categories/$id", token) }
    }

    /** GET /api/admin/assets/export → 流式下载 xlsx 到 dest（导出列同模板，可改完导回） */
    suspend fun adminExportAssets(
        token: String, dest: java.nio.file.Path,
        keyword: String = "", categoryId: Long? = null, status: String = "", borrowStatus: String = "",
        ownerName: String = "", department: String = "", sort: String = "newest",
    ): java.nio.file.Path = withContext(Dispatchers.IO) {
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        val q = StringBuilder("/api/admin/assets/export?sort=$sort")
        if (keyword.isNotBlank()) q.append("&keyword=${enc(keyword)}")
        if (categoryId != null) q.append("&categoryId=$categoryId")
        if (status.isNotBlank()) q.append("&status=${enc(status)}")
        if (borrowStatus.isNotBlank()) q.append("&borrowStatus=${enc(borrowStatus)}")
        if (ownerName.isNotBlank()) q.append("&ownerName=${enc(ownerName)}")
        if (department.isNotBlank()) q.append("&department=${enc(department)}")
        downloadTo(token, q.toString(), dest, "导出失败")
    }

    suspend fun adminAssetTemplate(token: String, dest: java.nio.file.Path): java.nio.file.Path =
        withContext(Dispatchers.IO) { downloadTo(token, "/api/admin/assets/template", dest, "下载模板失败") }

    /** POST /api/admin/assets/import（multipart file）→ {success, failedCount, failures[]} */
    suspend fun adminImportAssets(token: String, file: java.io.File): JsonObject = withContext(Dispatchers.IO) {
        val boundary = "----kb" + System.nanoTime()
        val body = java.io.ByteArrayOutputStream()
        fun w(s: String) { body.write(s.toByteArray(Charsets.UTF_8)) }
        w("--$boundary\r\n")
        val safeName = file.name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").ifBlank { "assets.xlsx" }
        w("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n")
        w("Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n")
        body.write(file.readBytes())
        w("\r\n--$boundary--\r\n")
        val resp = sendAuth("POST", uri("/api/admin/assets/import"), token, body.toByteArray(),
            "multipart/form-data; boundary=$boundary", 120, HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() == 401) throw ApiError("登录已过期，请重新登录")
        if (resp.statusCode() >= 400) throw ApiError(parse(resp.body())?.str("error") ?: "导入失败（${resp.statusCode()}）")
        parse(resp.body()) ?: JsonObject(emptyMap())
    }

    private fun downloadTo(token: String, path: String, dest: java.nio.file.Path, errPrefix: String): java.nio.file.Path {
        val resp = sendAuth("GET", uri(path), token, null, null, 120, HttpResponse.BodyHandlers.ofInputStream())
        if (resp.statusCode() >= 400) {
            val text = runCatching { resp.body().use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            throw ApiError(parse(text)?.str("error") ?: "$errPrefix（HTTP ${resp.statusCode()}）")
        }
        resp.body().use { input -> java.nio.file.Files.newOutputStream(dest).use { out -> input.copyTo(out, 1 shl 16) } }
        return dest
    }

    // ================= 软件库（用户 + 管理端 SOFTWARE_MANAGE） =================
    private fun softwareFrom(j: JsonObject): SoftwareItem? {
        val id = j.long("id") ?: return null
        return SoftwareItem(
            id = id,
            name = j.str("name").orEmpty(),
            summary = j.str("summary").orEmpty(),
            description = j.str("description").orEmpty(),
            category = j.str("category").orEmpty(),
            platform = j.str("platform").orEmpty(),
            versionName = j.str("versionName").orEmpty(),
            fileUrl = j.str("fileUrl").orEmpty(),
            fileSize = j.long("fileSize") ?: 0L,
            iconUrl = j.str("iconUrl").orEmpty(),
            publisher = j.str("publisher").orEmpty(),
            downloadCount = j.long("downloadCount") ?: 0L,
            enabled = j.bool("enabled") ?: true,
            sortOrder = j.long("sortOrder")?.toInt() ?: 0,
        )
    }

    suspend fun softwareList(token: String, platform: String? = null, keyword: String = ""): List<SoftwareItem> =
        withContext(Dispatchers.IO) {
            val sb = StringBuilder("/api/software?")
            if (!platform.isNullOrBlank()) sb.append("platform=").append(java.net.URLEncoder.encode(platform, "UTF-8")).append("&")
            if (keyword.isNotBlank()) sb.append("keyword=").append(java.net.URLEncoder.encode(keyword, "UTF-8"))
            // 不吞异常：网络/权限失败要能冒到面板显示「加载失败 + 重试」，而不是伪装成「暂无上架软件」
            val e = Json.parseToJsonElement(getAuth(sb.toString(), token))
            (e as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { softwareFrom(it) }
        }

    suspend fun adminSoftwarePage(token: String, page: Int, size: Int, keyword: String = ""): PageBox<SoftwareItem> =
        withContext(Dispatchers.IO) {
            val kw = if (keyword.isBlank()) "" else "&keyword=" + java.net.URLEncoder.encode(keyword, "UTF-8")
            val (arr, total) = pageParts(runCatching { getAuth("/api/admin/software?page=$page&size=$size$kw", token) }.getOrNull())
            PageBox(arr.mapNotNull { it as? JsonObject }.mapNotNull { softwareFrom(it) }, total, page, size)
        }

    suspend fun adminSaveSoftware(token: String, id: Long?, body: JsonObject) {
        withContext(Dispatchers.IO) {
            if (id != null && id > 0) authReq("PUT", "/api/admin/software/$id", token, body.toString())
            else authReq("POST", "/api/admin/software", token, body.toString())
        }
    }

    suspend fun adminToggleSoftware(token: String, id: Long, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/software/$id/toggle", token, """{"enabled":$enabled}""")
        }
    }

    suspend fun adminDeleteSoftware(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/software/$id", token) }
    }

    /** 下载安装包到本地（走 302 下载接口，Auth 由 sendAuth 逐跳处理） */
    suspend fun downloadSoftware(token: String, id: Long, dest: java.nio.file.Path): java.nio.file.Path =
        withContext(Dispatchers.IO) { downloadTo(token, "/api/software/$id/download", dest, "下载失败") }

    /**
     * 软件库下载（带进度）：流式写盘，按 Content-Length 回报已下载/总量。
     * 超时给 10 分钟——原来 120s 对大安装包会中途断开。
     * 注意：先写调用方给的临时文件，成功后再改名，避免失败留下半截包。
     */
    suspend fun downloadSoftwareWithProgress(
        token: String,
        id: Long,
        dest: java.nio.file.Path,
        onProgress: (received: Long, total: Long) -> Unit,
    ): java.nio.file.Path = withContext(Dispatchers.IO) {
        val resp = sendAuth(
            "GET", uri("/api/software/$id/download"), token, null, null, 600,
            HttpResponse.BodyHandlers.ofInputStream(),
        )
        if (resp.statusCode() >= 400) {
            val text = runCatching { resp.body().use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            throw ApiError(parse(text)?.str("error") ?: "下载失败（HTTP ${resp.statusCode()}）")
        }
        val total = resp.headers().firstValueAsLong("content-length").orElse(-1L)
        resp.body().use { input ->
            java.nio.file.Files.newOutputStream(dest).use { out ->
                val buf = ByteArray(1 shl 16)
                var received = 0L
                var lastReport = 0L
                while (true) {
                    // 读是阻塞的，但每轮给协程一个取消点：点「取消」后不会把整个包继续下完
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    received += n
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 120) {
                        onProgress(received, total)
                        lastReport = now
                    }
                }
                // 服务端/中间代理提前断连时 read() 返回 -1，不能把半截包当成下载完成
                if (total > 0 && received != total) {
                    throw ApiError("下载不完整：收到 $received 字节，预期 $total 字节")
                }
                onProgress(received, if (total > 0) total else received)
            }
        }
        dest
    }

    /**
     * 上传安装包，返回文件 url。
     * 走软件库专用接口 /api/admin/software/upload：通用的 /api/files/mine 只收图片/音视频/PDF 且限 50MB，
     * apk/exe 会被 400。这里用临时文件 + ofFile 流式发送，避免把几百 MB 的安装包整个读进内存。
     */
    suspend fun uploadSoftwareFile(token: String, file: java.io.File, mime: String): String? =
        withContext(Dispatchers.IO) {
            val boundary = "----kb" + System.nanoTime()
            val safeName = file.name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").ifBlank { "file" }
            val head = ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n" +
                    "Content-Type: $mime\r\n\r\n").toByteArray(Charsets.UTF_8)
            val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            val tmp = java.nio.file.Files.createTempFile("swup_", ".part")
            try {
                tmp.toFile().outputStream().use { os ->
                    os.write(head)
                    file.inputStream().use { it.copyTo(os) }
                    os.write(tail)
                }
                val req = HttpRequest.newBuilder(uri("/api/admin/software/upload"))
                    .header("User-Agent", USER_AGENT)
                    .timeout(Duration.ofMinutes(15))
                    .header("Authorization", "Bearer $token")
                    .header("Content-Type", "multipart/form-data; boundary=$boundary")
                    .POST(HttpRequest.BodyPublishers.ofFile(tmp))
                    .build()
                val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
                if (resp.statusCode() == 401) throw ApiError("登录已过期，请重新登录")
                if (resp.statusCode() >= 400) {
                    throw ApiError(parse(resp.body())?.str("error") ?: "上传失败（${resp.statusCode()}）")
                }
                parse(resp.body())?.str("url")?.takeIf { it.isNotBlank() } ?: throw ApiError("上传未返回地址")
            } finally {
                runCatching { java.nio.file.Files.deleteIfExists(tmp) }
            }
        }

    // ================= AI 三件套（2026-12-03）：模型管理 / 能力配置 / 反馈工作台 =================
    data class AiAdminModel(
        val id: Long, val provider: String, val name: String, val baseUrl: String, val model: String,
        val enabled: Boolean, val isDefault: Boolean, val kind: String, val contextWindow: Int?,
        val vision: Boolean, val hasKey: Boolean, val keyMasked: String, val updatedAt: String,
    )
    data class AiPlatformModel(val id: String, val label: String, val kind: String)
    data class AiPlatformItem(
        val key: String, val label: String, val baseUrl: String, val defaultModel: String,
        val models: List<AiPlatformModel>, val doc: String,
    )
    data class AiCapItem(
        val capability: String, val configured: Boolean, val enabled: Boolean, val provider: String,
        val baseUrl: String, val model: String, val keyMasked: String, val updatedAt: String,
    )
    data class AiTestResult(val ok: Boolean, val message: String)
    data class AiMissedItem(
        val question: String, val count: Long, val status: String, val actionNote: String,
        val recurred: Boolean, val verified: Boolean,
    )
    data class AiRecentMissed(val id: Long, val question: String, val mode: String, val createdAt: String)
    data class AiFeedbackStats(
        val days: Int, val total: Long, val kbTotal: Long, val hit: Long, val miss: Long, val hitRate: Long,
        val positive: Long, val negative: Long,
        val topMissed: List<AiMissedItem>, val recentMissed: List<AiRecentMissed>,
    )

    suspend fun adminAiModels(token: String): List<AiAdminModel> = withContext(Dispatchers.IO) {
        val arr = runCatching { Json.parseToJsonElement(getAuth("/api/admin/ai/models", token)) }.getOrNull() as? JsonArray
            ?: return@withContext emptyList()
        arr.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AiAdminModel(
                id, j.str("provider").orEmpty(), j.str("name").orEmpty(), j.str("baseUrl").orEmpty(),
                j.str("model").orEmpty(), j.bool("enabled") ?: false, j.bool("isDefault") ?: false,
                j.str("kind").orEmpty(), j.int("contextWindow"), j.bool("vision") ?: false,
                j.bool("hasKey") ?: false, j.str("keyMasked").orEmpty(), j.str("updatedAt").orEmpty(),
            )
        }
    }

    suspend fun adminAiPlatforms(token: String): List<AiPlatformItem> = withContext(Dispatchers.IO) {
        val arr = runCatching { Json.parseToJsonElement(getAuth("/api/admin/ai/models/platforms", token)) }.getOrNull() as? JsonArray
            ?: return@withContext emptyList()
        arr.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            val models = (j["models"] as? JsonArray)?.mapNotNull { m ->
                val mo = m as? JsonObject ?: return@mapNotNull null
                AiPlatformModel(mo.str("id").orEmpty(), mo.str("label").orEmpty(), mo.str("kind").orEmpty())
            } ?: emptyList()
            AiPlatformItem(
                j.str("key").orEmpty(), j.str("label").orEmpty(), j.str("baseUrl").orEmpty(),
                j.str("defaultModel").orEmpty(), models, j.str("doc").orEmpty(),
            )
        }
    }

    suspend fun adminAiSaveModel(
        token: String, id: Long?, provider: String, name: String, baseUrl: String, model: String,
        kind: String, contextWindow: Int?, apiKey: String, enabled: Boolean, vision: Boolean, isDefault: Boolean,
    ) {
        withContext(Dispatchers.IO) {
            val ctx = contextWindow?.toString() ?: "null"
            val body = "{\"id\":${id ?: "null"},\"provider\":${JsonPrimitive(provider)},\"name\":${JsonPrimitive(name)}," +
                "\"baseUrl\":${JsonPrimitive(baseUrl)},\"model\":${JsonPrimitive(model)},\"kind\":${JsonPrimitive(kind)}," +
                "\"contextWindow\":$ctx,\"apiKey\":${JsonPrimitive(apiKey)},\"enabled\":$enabled," +
                "\"vision\":$vision,\"isDefault\":$isDefault}"
            authReq("POST", "/api/admin/ai/models", token, body)
        }
    }

    suspend fun adminAiToggleModel(token: String, id: Long, enabled: Boolean) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/ai/models/$id/toggle", token, "{\"enabled\":$enabled}") }
    }

    suspend fun adminAiSetDefaultModel(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("POST", "/api/admin/ai/models/$id/default", token) }
    }

    suspend fun adminAiTestModel(token: String, id: Long): AiTestResult = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/admin/ai/models/$id/test", token)) ?: return@withContext AiTestResult(false, "无响应")
        val ok = o.bool("ok") ?: false
        val msg = if (ok) "连接成功 · ${o.str("model").orEmpty()} · ${o.long("latencyMs") ?: 0}ms · ${o.str("reply").orEmpty()}"
        else (o.str("error") ?: "连接失败")
        AiTestResult(ok, msg)
    }

    suspend fun adminAiDeleteModel(token: String, id: Long) {
        withContext(Dispatchers.IO) { authReq("DELETE", "/api/admin/ai/models/$id", token) }
    }

    suspend fun adminAiReindex(token: String): String = withContext(Dispatchers.IO) {
        val o = parse(authReq("POST", "/api/admin/ai/models/reindex", token))
        "已重建索引：${o?.long("indexed") ?: 0} 篇"
    }

    private fun parseCap(cap: String, j: JsonObject): AiCapItem = AiCapItem(
        capability = j.str("capability").orEmpty().ifBlank { cap },
        configured = j.bool("configured") ?: false, enabled = j.bool("enabled") ?: false,
        provider = j.str("provider").orEmpty(), baseUrl = j.str("baseUrl").orEmpty(),
        model = j.str("model").orEmpty(), keyMasked = j.str("keyMasked").orEmpty(),
        updatedAt = j.str("updatedAt").orEmpty(),
    )

    suspend fun adminAiCapabilities(token: String): Map<String, AiCapItem> = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/ai/capabilities", token)) ?: return@withContext emptyMap()
        val out = LinkedHashMap<String, AiCapItem>()
        for (cap in listOf("image", "video", "ocr")) {
            (o[cap] as? JsonObject)?.let { out[cap] = parseCap(cap, it) }
        }
        out
    }

    suspend fun adminAiSaveCapabilities(
        token: String,
        iProvider: String, iBase: String, iModel: String, iKey: String, iEnabled: Boolean, iClear: Boolean,
        vProvider: String, vBase: String, vModel: String, vKey: String, vEnabled: Boolean, vClear: Boolean,
        oProvider: String, oBase: String, oModel: String, oKey: String, oEnabled: Boolean, oClear: Boolean,
    ): Map<String, AiCapItem> = withContext(Dispatchers.IO) {
        fun key(s: String) = if (s.isBlank()) "null" else JsonPrimitive(s).toString()
        val body = "{\"image\":{\"provider\":${JsonPrimitive(iProvider)},\"baseUrl\":${JsonPrimitive(iBase)}," +
            "\"model\":${JsonPrimitive(iModel)},\"apiKey\":${key(iKey)},\"enabled\":$iEnabled,\"clearKey\":$iClear}," +
            "\"video\":{\"provider\":${JsonPrimitive(vProvider)},\"baseUrl\":${JsonPrimitive(vBase)}," +
            "\"model\":${JsonPrimitive(vModel)},\"apiKey\":${key(vKey)},\"enabled\":$vEnabled,\"clearKey\":$vClear}," +
            "\"ocr\":{\"provider\":${JsonPrimitive(oProvider)},\"baseUrl\":${JsonPrimitive(oBase)}," +
            "\"model\":${JsonPrimitive(oModel)},\"apiKey\":${key(oKey)},\"enabled\":$oEnabled,\"clearKey\":$oClear}}"
        val resp = parse(authReq("PUT", "/api/admin/ai/capabilities", token, body)) ?: return@withContext emptyMap()
        val out = LinkedHashMap<String, AiCapItem>()
        for (cap in listOf("image", "video", "ocr")) {
            (resp[cap] as? JsonObject)?.let { out[cap] = parseCap(cap, it) }
        }
        out
    }

    suspend fun adminAiFeedback(token: String, days: Int = 7): AiFeedbackStats = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/ai/feedback?days=$days", token)) ?: throw ApiError("AI 反馈统计响应异常")
        val topMissed = (o["topMissed"] as? JsonArray)?.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            AiMissedItem(
                question = j.str("question").orEmpty(), count = j.long("count") ?: 0L,
                status = j.str("status").orEmpty(), actionNote = j.str("actionNote").orEmpty(),
                recurred = j.bool("recurred") ?: false, verified = j.bool("verified") ?: false,
            )
        } ?: emptyList()
        val recentMissed = (o["recentMissed"] as? JsonArray)?.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            val id = j.long("id") ?: return@mapNotNull null
            AiRecentMissed(id, j.str("question").orEmpty(), j.str("mode").orEmpty(), j.str("createdAt").orEmpty())
        } ?: emptyList()
        AiFeedbackStats(
            days = o.int("days") ?: days, total = o.long("total") ?: 0L, kbTotal = o.long("kbTotal") ?: 0L,
            hit = o.long("hit") ?: 0L, miss = o.long("miss") ?: 0L, hitRate = o.long("hitRate") ?: 0L,
            positive = o.long("positive") ?: 0L, negative = o.long("negative") ?: 0L,
            topMissed = topMissed, recentMissed = recentMissed,
        )
    }

    suspend fun adminAiSaveFeedbackAction(token: String, key: String, status: String, note: String) {
        withContext(Dispatchers.IO) {
            authReq("POST", "/api/admin/ai/feedback/actions", token,
                "{\"key\":${JsonPrimitive(key)},\"status\":${JsonPrimitive(status)},\"note\":${JsonPrimitive(note)}}")
        }
    }

    // ---- AI 用量统计（GET /api/admin/ai/models/usage：汇总 + 日趋势 + 按模型分组） ----
    data class AiUsageDaily(val date: String, val requests: Long, val tokens: Long)
    data class AiUsageModel(
        val modelName: String, val model: String, val requests: Long, val success: Long, val failed: Long,
        val tokens: Long, val avgLatencyMs: Long,
    )
    data class AiUsage(
        val days: Int, val requests: Long, val success: Long, val failed: Long, val tokens: Long,
        val promptTokens: Long, val completionTokens: Long, val avgLatencyMs: Long,
        val daily: List<AiUsageDaily>, val models: List<AiUsageModel>,
    )

    suspend fun adminAiUsage(token: String, days: Int = 30): AiUsage = withContext(Dispatchers.IO) {
        val o = parse(getAuth("/api/admin/ai/models/usage?days=$days", token)) ?: throw ApiError("用量统计响应异常")
        // summary 是契约里的必填块：缺了说明接口变了，直接报错比让 KPI 全显示 0（像是没流量）好排查
        val s = o["summary"] as? JsonObject ?: throw ApiError("用量统计缺少 summary 字段，接口可能已变更")
        val daily = (o["daily"] as? JsonArray)?.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            AiUsageDaily(j.str("date").orEmpty(), j.long("requests") ?: 0L, j.long("tokens") ?: 0L)
        } ?: emptyList()
        val models = (o["models"] as? JsonArray)?.mapNotNull { e ->
            val j = e as? JsonObject ?: return@mapNotNull null
            AiUsageModel(
                modelName = j.str("modelName").orEmpty(), model = j.str("model").orEmpty(),
                requests = j.long("requests") ?: 0L, success = j.long("success") ?: 0L,
                failed = j.long("failed") ?: 0L, tokens = j.long("tokens") ?: 0L,
                avgLatencyMs = j.long("avgLatencyMs") ?: 0L,
            )
        } ?: emptyList()
        AiUsage(
            days = o.int("days") ?: days,
            requests = s.long("requests") ?: 0L, success = s.long("success") ?: 0L,
            failed = s.long("failed") ?: 0L, tokens = s.long("tokens") ?: 0L,
            promptTokens = s.long("promptTokens") ?: 0L, completionTokens = s.long("completionTokens") ?: 0L,
            avgLatencyMs = s.long("avgLatencyMs") ?: 0L, daily = daily, models = models,
        )
    }
}

/**
 * 流式问答句柄：[nextLine] 在 IO 线程逐行读 SSE；[abort] 关闭底层连接令下一次读取失败退出
 * （用户停止/界面销毁时调用），已生成内容保留。仅暴露行读取，事件解析归 UI 层。
 */
class ChatStream internal constructor(resp: HttpResponse<InputStream>) {
    private val body: InputStream = resp.body()
    private val reader = BufferedReader(InputStreamReader(body, Charsets.UTF_8))

    @Volatile
    internal var aborted = false
        private set

    /** 读一行；流结束或连接被断开返回 null。 */
    fun nextLine(): String? = try {
        reader.readLine()
    } catch (e: Exception) {
        null
    }

    /** 主动停止：关闭连接。 */
    fun abort() {
        aborted = true
        runCatching { body.close() }
    }

    /** 静默收尾（正常结束后关闭连接）。 */
    fun close() {
        runCatching { body.close() }
    }
}

/** sources 字段兼容数组/缺省两种形态（历史消息里存的是 JSON 串，服务端已解析成数组）。 */
internal fun parseSourceList(raw: kotlinx.serialization.json.JsonElement?): List<AiSource> =
    (raw as? JsonArray)?.mapNotNull { e ->
        val s = e as? JsonObject ?: return@mapNotNull null
        val id = s.long("id") ?: return@mapNotNull null
        AiSource(id = id, title = s.str("title").orEmpty(), snippet = s.str("snippet").orEmpty())
    } ?: emptyList()

/** 顶层 JSON 小工具（ApiClient 内同名成员扩展只在类内可见）。 */
private fun JsonObject.str(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

private fun JsonObject.long(key: String): Long? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull

/** HTML 串粗略去标签，仅作列表摘要兜底。 */
private fun plainText(html: String): String =
    html.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(80)
