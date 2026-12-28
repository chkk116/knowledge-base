/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.misc

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.kb.kbplatform.shell.str
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects

import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbImageLightbox
import com.kb.kbplatform.shell.ui.common.LightboxImage
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbReportDialog
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/** 用户主页（对标 MobileUserProfile）：名片 + 关注 + 用户文章 */
@Composable
fun UserProfileScreen(
    userId: Long,
    onBack: () -> Unit,
    openPost: (Long, String) -> Unit,
    openChat: (Long, String) -> Unit = { _, _ -> }
) {
    val scope = rememberCoroutineScope()
    var card by remember { mutableStateOf<JSONObject?>(null) }
    var articles by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var following by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf(L2.Loading) }
    // 举报用户（targetType=USER，后端按 authorId 处置）
    var reportUser by remember { mutableStateOf(false) }
    var profileMsg by remember { mutableStateOf("") }

    LaunchedEffect(userId) {
        try {
            val (c, arts) = coroutineScope {
                val cardJob = async { KbApi.userCard(userId) }
                val artsJob = async {
                    try { KbApi.userArticles(userId).objects() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                }
                cardJob.await() to artsJob.await()
            }
            card = c
            // 后端字段是 isFollowing（没有 following）；旧名兜底，避免关注按钮永远显示「+ 关注」
            following = c.optBoolean("isFollowing", c.optBoolean("following", false))
            articles = arts
            state = L2.Ok
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 网络/服务异常不能显示成「用户不存在」；已有名片时保留页面并在顶部提示
            profileMsg = e.message ?: "加载失败"
            state = if (card == null) L2.Empty else L2.Ok
        }
    }

    if (reportUser) {
        KbReportDialog(
            targetType = "USER",
            targetId = userId,
            preview = card?.str("displayName").orEmpty()
                .ifBlank { card?.str("username").orEmpty() },
            onDismiss = { reportUser = false },
            onResult = { profileMsg = it },
        )
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "用户主页", onBack = onBack)
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> KbEmpty("👤", "用户不存在")
            L2.Ok -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color(0xFF3B8AFF), Color(0xFF1677FF))
                            ),
                            RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                        )
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .size(64.dp)
                            .background(Color.White.copy(alpha = 0.25f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            (card?.str("displayName") ?: "").ifBlank { "?" }.take(1),
                            color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        card?.str("displayName").orEmpty().ifBlank { "用户" },
                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold
                    )
                    card?.str("bio")?.takeIf { it.isNotEmpty() }?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                // 只看接口成功才翻转；失败保持原状并提示，别让按钮和服务端对不上
                                val target = !following
                                if (runCatching { KbApi.followUser(userId, target) }.isSuccess) {
                                    following = target
                                } else {
                                    profileMsg = "操作失败，请重试"
                                }
                            }
                        }) {
                            Text(if (following) "取消关注" else "+ 关注", color = Color.White)
                        }
                        // 私信：自己的主页不出这个按钮（后端也拒绝给自己发）
                        val meId = TokenStore.info.value?.optLong("id", 0L) ?: 0L
                        if (userId != meId) {
                            OutlinedButton(onClick = {
                                openChat(userId, card?.optString("displayName").orEmpty()
                                    .ifBlank { card?.optString("username").orEmpty() })
                            }) {
                                Text("私信", color = Color.White)
                            }
                            OutlinedButton(onClick = { reportUser = true }) {
                                Text("举报", color = Color.White)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (profileMsg.isNotEmpty()) {
                    Text(
                        profileMsg,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text("TA 的文章（${articles.size}）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
                if (articles.isEmpty()) {
                    Text("暂无文章", fontSize = 13.sp, color = KbTextDim,
                        modifier = Modifier.padding(horizontal = 16.dp))
                }
                articles.forEach { d ->
                    KbCard(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable { openPost(d.optLong("id", 0), d.optString("title")) }
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(d.optString("title").ifBlank { "未命名" }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(formatDateTime(d.optString("updatedAt")), fontSize = 11.sp, color = KbTextDim)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/** 帖子/文章页（对标 MobilePostView）：正文 + 互动（点赞/收藏/订阅）+ 评论区（列表 + 发表 + 评论点赞） */
@Composable
fun PostViewScreen(
    postId: Long,
    titleHint: String,
    onBack: () -> Unit,
    openRoute: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var article by remember { mutableStateOf<JSONObject?>(null) }
    var comments by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var likedCommentIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var input by remember { mutableStateOf("") }
    var posting by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf(L2.Loading) }
    var authorId by remember { mutableLongStateOf(0L) }
    // 互动状态：点赞 / 收藏 / 订阅（后端只允许对已发布内容互动，403 文案直接透出）
    var liked by remember { mutableStateOf(false) }
    var likeCount by remember { mutableIntStateOf(0) }
    var faved by remember { mutableStateOf(false) }
    var subscribed by remember { mutableStateOf(false) }
    var subCount by remember { mutableLongStateOf(0L) }
    var msg by remember { mutableStateOf("") }
    var related by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var replyTo by remember { mutableStateOf<JSONObject?>(null) }
    var commentSort by remember { mutableStateOf("latest") } // latest | hot
    var expandedReplyRoots by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var lastPokeAtMs by remember { mutableLongStateOf(0L) }
    // 评论管理：自己的可删、别人的可举报
    val meId = TokenStore.info.value?.optLong("id", 0L) ?: 0L
    var delComment by remember { mutableStateOf<JSONObject?>(null) }
    var reportTarget by remember { mutableStateOf<JSONObject?>(null) }
    var reportReason by remember { mutableStateOf("垃圾广告") }
    var reportDetail by remember { mutableStateOf("") }
    // 举报整篇文章（顶栏入口）
    var reportPost by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current

    // @提及与拍一拍候选用户：文章作者优先 + 本帖评论区去重参与者
    val mentionTargets = remember(article, comments) {
        val seen = LinkedHashSet<String>()
        val list = ArrayList<CommentTargetUser>()
        val authorUser = article?.str("ownerUsername")?.takeIf { it.isNotBlank() }
            ?: article?.str("ownerName")?.takeIf { it.isNotBlank() && !it.contains(' ') }
        val authorDisplay = article?.str("ownerName")?.takeIf { it.isNotBlank() } ?: authorUser.orEmpty()
        if (!authorUser.isNullOrBlank() && seen.add(authorUser)) {
            list.add(CommentTargetUser(authorUser, authorDisplay, "作者"))
        }
        comments.forEach { c ->
            val u = c.optString("username").takeIf { it.isNotBlank() && it != "null" && it != "匿名" }
            if (u != null && seen.add(u)) {
                list.add(CommentTargetUser(u, commentDisplayName(c)))
            }
        }
        list
    }

    fun loadComments() {
        scope.launch {
            coroutineScope {
                launch {
                    try { comments = KbApi.articleComments(postId).objects() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    try { likedCommentIds = KbApi.myCommentLikeIds() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
            }
        }
    }

    fun submitComment(rawText: String, parentIdOverride: Long?, clearInput: Boolean, toastText: String = "") {
        val html = serializeCommentInputToHtml(rawText)
        if (html.isBlank() || posting) return
        posting = true
        scope.launch {
            try {
                KbApi.postComment(postId, html, parentIdOverride)
                if (clearInput) {
                    input = ""
                    replyTo = null
                }
                loadComments()
                if (toastText.isNotEmpty()) {
                    android.widget.Toast.makeText(ctx, toastText, android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg = e.message ?: "评论失败"
            } finally {
                posting = false
            }
        }
    }

    fun quickPokeCommenter(username: String, displayName: String, threadRootId: Long) {
        val now = System.currentTimeMillis()
        if (now - lastPokeAtMs < 2000L || posting) return
        lastPokeAtMs = now
        submitComment(
            rawText = "👋 拍了拍 @$username 的肩膀",
            parentIdOverride = threadRootId,
            clearInput = false,
            toastText = "拍了拍 $displayName 👋",
        )
    }

    LaunchedEffect(postId) {
        try {
            // 7 路并发：正文详情与评论/点赞/收藏/订阅/相关阅读同时起飞，正文回包立刻渲染，辅助态就地回填
            coroutineScope {
                val detailJob = async { KbApi.articleDetail(postId) }
                launch {
                    try { comments = KbApi.articleComments(postId).objects() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    try { likedCommentIds = KbApi.myCommentLikeIds() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    try { liked = postId in KbApi.myLikeIds() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    // 收藏状态必须与点赞一样从服务端回填：否则首次点「收藏」实际是取消收藏
                    try { faved = postId in KbApi.myFavoriteIds() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    try {
                        val sub = KbApi.docSubscription(postId)
                        subscribed = sub.first; subCount = sub.second
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                launch {
                    // 相关阅读是可选信息，失败留空不影响正文与评论
                    try { related = KbApi.relatedDocs(postId, 5).objects() }
                    catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                val a = detailJob.await()
                article = a
                likeCount = a.optInt("likes")
                authorId = a.optLong("ownerId", a.optLong("userId", 0L))
                state = L2.Ok
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 同理：加载失败不能伪装成「文章不存在」
            msg = e.message ?: "加载失败"
            state = if (article == null) L2.Empty else L2.Ok
        }
    }

    // 删除自己的评论
    delComment?.let { dc ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { delComment = null },
            title = { Text("删除评论") },
            text = { Text("删除后不可恢复，确定删除这条评论吗？") },
            confirmButton = {
                TextButton(onClick = {
                    val id = dc.optLong("id", 0)
                    delComment = null
                    scope.launch {
                        runCatching { KbApi.deleteComment(id) }
                            .onFailure { msg = it.message ?: "删除失败" }
                        loadComments()
                    }
                }) { Text("删除", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { delComment = null }) { Text("取消") } }
        )
    }

    // 举报他人评论（原因必填；后端 10 分钟内同一对象只收一次）
    reportTarget?.let { rc ->
        val reasons = listOf("垃圾广告", "辱骂攻击", "违法违规", "侵权内容", "虚假信息", "其它")
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text("举报评论") },
            text = {
                Column {
                    Text("「${commentPlainPreview(rc.optString("content")).take(24)}」", fontSize = 12.sp, color = KbTextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    reasons.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { r ->
                                KbChip(r, selected = reportReason == r, onClick = { reportReason = r })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    OutlinedTextField(
                        value = reportDetail,
                        onValueChange = { reportDetail = it },
                        label = { Text("补充说明（选填）") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = rc.optLong("id", 0)
                    reportTarget = null
                    scope.launch {
                        runCatching { KbApi.reportContent("COMMENT", id, reportReason, reportDetail) }
                            .onSuccess { msg = "举报已提交，管理员会尽快处理" }
                            .onFailure { msg = it.message ?: "举报失败" }
                    }
                }) { Text("提交举报") }
            },
            dismissButton = { TextButton(onClick = { reportTarget = null }) { Text("取消") } }
        )
    }

    // 举报整篇文章（后端按 targetType=POST 处理，处置动作可下架）
    if (reportPost) {
        KbReportDialog(
            targetType = "POST",
            targetId = postId,
            preview = article?.optString("title").orEmpty(),
            onDismiss = { reportPost = false },
            onResult = { msg = it },
        )
    }

    val canEditArticle = authorId > 0L && (authorId == meId || TokenStore.hasPerm("POST_MANAGE") || TokenStore.info.value?.str("role") == "ADMIN")

    Column(Modifier.fillMaxSize()) {
        TopBar(title = titleHint.ifBlank { "文章" }, onBack = onBack, actions = {
            if (canEditArticle && postId > 0L) {
                TextButton(onClick = { openRoute("article-edit/$postId") }) {
                    Text("编辑", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(onClick = {
                val url = com.kb.kbplatform.shell.AppConfig.effectiveBaseUrl.trimEnd('/') + "/m/post/$postId"
                runCatching {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, "${titleHint.ifBlank { "文章" }}\n$url")
                    }
                    ctx.startActivity(android.content.Intent.createChooser(send, "分享文章"))
                }
            }) { Text("分享", fontSize = 13.sp) }
            TextButton(onClick = { reportPost = true }) { Text("举报", fontSize = 13.sp) }
        })
        when (state) {
            L2.Loading -> KbLoading()
            L2.Empty -> KbEmpty("📄", "文章不存在")
            L2.Ok -> Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    SelectionContainer {
                        Text(
                            article?.optString("title").orEmpty().ifBlank { "未命名" },
                            fontSize = 20.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "作者：${article?.str("ownerName").orEmpty().ifBlank { "—"}}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable(enabled = authorId > 0) {
                                openRoute("user/$authorId")
                            }
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            formatDateTime(article?.optString("updatedAt")),
                            fontSize = 11.sp, color = KbTextDim
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    // 互动栏：点一下立即变状态，失败回滚并透出后端文案
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KbChip(
                            text = (if (liked) "♥ " else "♡ ") + likeCount,
                            selected = liked,
                            onClick = {
                                scope.launch {
                                    val was = liked
                                    liked = !liked
                                    runCatching { KbApi.toggleLike(postId) }
                                        .onSuccess { (on, n) -> liked = on; likeCount = n }
                                        .onFailure { liked = was; msg = it.message ?: "点赞失败" }
                                }
                            }
                        )
                        KbChip(
                            text = if (faved) "★ 已收藏" else "☆ 收藏",
                            selected = faved,
                            onClick = {
                                scope.launch {
                                    val was = faved
                                    faved = !faved
                                    runCatching { KbApi.toggleFavorite(postId) }
                                        .onSuccess { faved = it }
                                        .onFailure { faved = was; msg = it.message ?: "收藏失败" }
                                }
                            }
                        )
                        KbChip(
                            text = (if (subscribed) "已订阅 " else "订阅 ") + subCount,
                            selected = subscribed,
                            onClick = {
                                scope.launch {
                                    runCatching { KbApi.setDocSubscribed(postId, !subscribed) }
                                        .onSuccess { subscribed = it.first; subCount = it.second }
                                        .onFailure { msg = it.message ?: "订阅失败" }
                                }
                            }
                        )
                    }
                    if (msg.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(msg, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    // N137：帖子正文图片一直显示 [OBJ]。根因是这条路径把整段 HTML 交给
                    // TextView + Html.ImageGetter：ImageGetter 在真机上拿不到图时会静默退化成
                    // 「拍平纯文本」，<img> 就变成 \uFFFC（界面上显示成 [OBJ]），而且无法补救。
                    // 改成按块拆分：文字段交给 AnnotatedString.fromHtml 保留行内样式，
                    // 图片段交给 Coil 的 AsyncImage 单独绘制——不再依赖 Html 的图片回调，
                    // 也就不存在「拿不到图就整段拍平」的退化路径（与文档阅读页口径一致）。
                    PostBody(article?.str("content").orEmpty())
                    Spacer(Modifier.height(20.dp))
                    // 相关阅读：同分类 + 标签重叠的文章（公开接口，失败就整块不出现）
                    if (related.isNotEmpty()) {
                        Text("相关阅读", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        related.forEach { r ->
                            val rid = r.optLong("id", 0)
                            KbCard(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable(enabled = rid > 0) {
                                        openRoute(
                                            "post/$rid?title=" +
                                                android.net.Uri.encode(r.optString("title"))
                                        )
                                    }
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(
                                        r.optString("title").ifBlank { "未命名" },
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val views = r.optInt("views", 0)
                                    Text(
                                        listOfNotNull(
                                            r.str("category").takeIf { it.isNotBlank() },
                                            r.str("ownerName").takeIf { it.isNotBlank() },
                                            if (views > 0) "$views 阅" else null,
                                        ).joinToString(" · "),
                                        fontSize = 11.sp, color = KbTextDim,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                    CommentListHeader(
                        totalCount = comments.size,
                        sort = commentSort,
                        onSortChange = { commentSort = it },
                    )
                    Spacer(Modifier.height(8.dp))
                    if (comments.isEmpty()) {
                        Text(
                            "还没有评论，快来发条带表情或拍一拍的互动评论吧",
                            fontSize = 12.5.sp,
                            color = KbTextDim,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    // 楼中楼：按 parentId 分组，顶层按最新/最热排序，子回复超 3 条可折叠展开
                    val byParent = remember(comments) { comments.groupBy { it.optLong("parentId", 0) } }
                    val sortedRoots = remember(byParent, commentSort) {
                        val roots = byParent[0L].orEmpty()
                        if (commentSort == "hot") {
                            roots.sortedWith(
                                compareByDescending<JSONObject> { it.optInt("likes", 0) }
                                    .thenByDescending { it.optString("createdAt") }
                            )
                        } else {
                            roots.sortedByDescending { it.optString("createdAt") }
                        }
                    }
                    sortedRoots.forEach { root ->
                        val rootId = root.optLong("id", 0)
                        val rootDisplay = commentDisplayName(root)
                        RichCommentCard(
                            c = root,
                            liked = rootId in likedCommentIds,
                            mine = root.optLong("userId", 0) == meId,
                            onLikedChange = { on ->
                                likedCommentIds = if (on) likedCommentIds + rootId else likedCommentIds - rootId
                            },
                            onReply = { replyTo = root },
                            onPoke = { u, d -> quickPokeCommenter(u, d, rootId) },
                            onDelete = { delComment = root },
                            onReport = { reportTarget = root; reportReason = "垃圾广告"; reportDetail = "" },
                            onOpenUser = { uid -> openRoute("user/$uid") },
                            onOpenRoute = openRoute,
                            onError = { e -> msg = e }
                        )
                        val replies = byParent[rootId].orEmpty()
                        val expanded = rootId in expandedReplyRoots
                        val shownReplies = if (expanded || replies.size <= 3) replies else replies.take(3)
                        shownReplies.forEach { child ->
                            val cid = child.optLong("id", 0)
                            RichCommentCard(
                                c = child,
                                liked = cid in likedCommentIds,
                                indent = true,
                                mine = child.optLong("userId", 0) == meId,
                                parentDisplayName = rootDisplay,
                                onLikedChange = { on ->
                                    likedCommentIds = if (on) likedCommentIds + cid else likedCommentIds - cid
                                },
                                onReply = { replyTo = root },
                                onPoke = { u, d -> quickPokeCommenter(u, d, rootId) },
                                onDelete = { delComment = child },
                                onReport = { reportTarget = child; reportReason = "垃圾广告"; reportDetail = "" },
                                onOpenUser = { uid -> openRoute("user/$uid") },
                                onOpenRoute = openRoute,
                                onError = { e -> msg = e }
                            )
                        }
                        if (replies.size > 3) {
                            TextButton(
                                onClick = {
                                    expandedReplyRoots = if (expanded) expandedReplyRoots - rootId else expandedReplyRoots + rootId
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.padding(start = 24.dp),
                            ) {
                                Text(
                                    if (expanded) "收起回复" else "展开其余 ${replies.size - 3} 条回复",
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
                PostCommentComposer(
                    input = input,
                    onInputChange = { input = it },
                    posting = posting,
                    replyTo = replyTo,
                    onCancelReply = { replyTo = null },
                    mentionTargets = mentionTargets,
                    defaultPokeTarget = mentionTargets.firstOrNull(),
                    onSendRaw = { rawText, parentOverride ->
                        val isDirectPoke = rawText != input
                        submitComment(
                            rawText = rawText,
                            parentIdOverride = parentOverride,
                            clearInput = !isDirectPoke,
                            toastText = if (isDirectPoke) "已拍一拍 👋" else "评论已发表",
                        )
                    },
                )
            }
        }
    }
}

/** 帖子正文的一段：HTML 文字段、图片段或音视频/内嵌媒体卡片 */
private sealed interface BodyBlock {
    data class Text(val html: String) : BodyBlock
    data class Image(val src: String, val alt: String) : BodyBlock
    data class Media(val kind: String, val src: String, val label: String) : BodyBlock
}

private val BODY_SRC_RE = Regex("\\ssrc=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_DATA_SRC_RE = Regex("\\sdata-src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_SRCSET_RE = Regex("\\s(?:data-)?srcset=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_ALT_RE = Regex("\\salt=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
private val BODY_TITLE_RE = Regex("\\stitle=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
private val BODY_TOKEN_RE = Regex(
    "<video[^>]*>.*?</video>|<video[^>]*/?>|<audio[^>]*>.*?</audio>|<audio[^>]*/?>|<iframe[^>]*>.*?</iframe>|<iframe[^>]*/?>|<img[^>]*>",
    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
)

private fun resolveBodyMediaUrl(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return ""
    return when {
        s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true) -> s
        s.startsWith("//") -> "https:$s"
        s.startsWith("/") -> com.kb.kbplatform.shell.AppConfig.effectiveBaseUrl.trimEnd('/') + s
        else -> s
    }
}

private fun mediaDisplayName(url: String, fallback: String): String {
    if (url.isBlank()) return fallback
    val path = runCatching { android.net.Uri.parse(url).lastPathSegment }.getOrNull().orEmpty()
    val decoded = runCatching { android.net.Uri.decode(path) }.getOrDefault(path).trim()
    if (decoded.isNotEmpty() && decoded.length <= 48) return decoded
    val host = runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()
    return if (host.isNotEmpty()) host else fallback
}

/**
 * 正文 HTML 拆成「文字段 / 图片 / 音视频与内嵌媒体」三类块（N137 + 媒体原生直开）。
 *
 * 为什么不再交给 `Html.fromHtml(...)` 一次性渲染：`ImageGetter` 在真机上拿不到图时
 * 会静默把整段拍平成纯文本，`<img>` 变成 \uFFFC（界面显示 [OBJ]），失败后没有任何补救。
 * 拆块之后图片由 Compose 的 AsyncImage 自己画，单张失败只影响那一张；
 * 视频 / 音频 / iframe 提取真实 src 渲染为可点击卡片，直接拉起系统播放器或浏览器查看。
 */
private fun splitPostBody(raw: String): List<BodyBlock> {
    if (raw.isBlank()) return emptyList()
    val out = ArrayList<BodyBlock>()
    var cursor = 0
    for (m in BODY_TOKEN_RE.findAll(raw)) {
        val before = raw.substring(cursor, m.range.first)
        if (before.isNotBlank()) out.add(BodyBlock.Text(before))
        val tag = m.value
        val lower = tag.lowercase()
        when {
            lower.startsWith("<img") -> {
                val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_SRCSET_RE.find(tag)?.groupValues?.get(1)
                        ?.split(',')?.firstOrNull()?.trim()?.split(' ')?.firstOrNull()
                    ?: ""
                val alt = BODY_ALT_RE.find(tag)?.groupValues?.get(1).orEmpty()
                out.add(BodyBlock.Image(src.trim(), alt))
            }
            lower.startsWith("<video") -> {
                val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: ""
                val abs = resolveBodyMediaUrl(src)
                val title = BODY_TITLE_RE.find(tag)?.groupValues?.get(1).orEmpty().ifBlank {
                    mediaDisplayName(abs, "视频内容")
                }
                out.add(BodyBlock.Media("video", abs, title))
            }
            lower.startsWith("<audio") -> {
                val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: ""
                val abs = resolveBodyMediaUrl(src)
                val title = BODY_TITLE_RE.find(tag)?.groupValues?.get(1).orEmpty().ifBlank {
                    mediaDisplayName(abs, "音频附件")
                }
                out.add(BodyBlock.Media("audio", abs, title))
            }
            else -> {
                val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
                    ?: ""
                val abs = resolveBodyMediaUrl(src)
                val title = BODY_TITLE_RE.find(tag)?.groupValues?.get(1).orEmpty().ifBlank {
                    mediaDisplayName(abs, "内嵌网页内容")
                }
                out.add(BodyBlock.Media("iframe", abs, title))
            }
        }
        cursor = m.range.last + 1
    }
    val tail = raw.substring(cursor)
    if (tail.isNotBlank()) out.add(BodyBlock.Text(tail))
    return out
}

/** 帖子正文渲染：文字段保留行内样式，图片段用 Coil 单独绘制并支持点击全屏缩放看原图，图块空壳给提示卡 */
@Composable
private fun PostBody(raw: String) {
    val ctx = LocalContext.current
    val blocks = remember(raw) { splitPostBody(raw) }
    val gallery = remember(blocks) {
        val imgs = ArrayList<LightboxImage>()
        val idxMap = HashMap<Int, Int>()
        blocks.forEachIndexed { bi, b ->
            if (b is BodyBlock.Image && b.src.isNotBlank() && !b.src.startsWith("/emojis/", ignoreCase = true)) {
                val thumb = resolveArticleImgUrl(b.src, width = 800)
                val full = resolveArticleFullImgUrl(b.src) ?: thumb
                if (full != null) {
                    idxMap[bi] = imgs.size
                    imgs.add(LightboxImage(url = full, caption = b.alt, fallbackUrl = thumb))
                }
            }
        }
        imgs to idxMap
    }
    val lightboxImages = gallery.first
    val blockToLightboxIdx = gallery.second
    var previewIndex by remember(raw) { mutableStateOf<Int?>(null) }

    val bodyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f)
    SelectionContainer {
        Column(Modifier.fillMaxWidth()) {
            blocks.forEachIndexed { bi, block ->
                when (block) {
                    is BodyBlock.Text -> Text(
                        AnnotatedString.fromHtml(block.html),
                        fontSize = 14.sp,
                        lineHeight = 23.sp,
                        color = bodyColor,
                    )
                    is BodyBlock.Image -> DisableSelection {
                        if (block.src.isBlank()) {
                            // 只有 alt 没有 src（思维导图 / 流程图空壳）：给提示卡，别留空白（同文档阅读页口径）
                            Text(
                                "📊 " + block.alt.ifBlank { "图表" } + "：该图块需要在 App 编辑页或网页端查看",
                                fontSize = 12.sp,
                                color = KbTextDim,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                            )
                        } else {
                            // 站内 /uploads/ 图走 /api/thumb?w=800 省流量；按真实比例居中展示并限制最大高度，避免小图被拉伸或长图占满屏
                            val abs = remember(block.src) { resolveArticleImgUrl(block.src, width = 800) }
                            var failed by remember(abs) { mutableStateOf(false) }
                            val lbIdx = blockToLightboxIdx[bi]
                            if (abs == null || failed) {
                                Text(
                                    if (block.alt.isNotBlank()) "图片加载失败：${block.alt}" else "图片加载失败",
                                    fontSize = 12.sp,
                                    color = KbTextDim,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                        .padding(12.dp),
                                )
                            } else {
                                Box(
                                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    coil.compose.AsyncImage(
                                        model = coil.request.ImageRequest.Builder(ctx)
                                            .data(abs)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = block.alt.ifBlank { "点击查看大图" },
                                        contentScale = ContentScale.Fit,
                                        onError = { failed = true },
                                        modifier = Modifier
                                            .heightIn(max = 420.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .then(
                                                if (lbIdx != null) Modifier.clickable { previewIndex = lbIdx } else Modifier
                                            )
                                            .border(
                                                0.6.dp,
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                                RoundedCornerShape(10.dp),
                                            ),
                                    )
                                }
                            }
                        }
                    }
                    is BodyBlock.Media -> DisableSelection {
                        val hasUrl = block.src.startsWith("http://", ignoreCase = true) ||
                            block.src.startsWith("https://", ignoreCase = true)
                        val iconEmoji = when (block.kind) {
                            "video" -> "▶"
                            "audio" -> "♪"
                            else -> "↗"
                        }
                        val titlePrefix = when (block.kind) {
                            "video" -> "视频"
                            "audio" -> "音频"
                            else -> "内嵌内容"
                        }
                        val subHint = when {
                            !hasUrl -> "未附带可打开地址，请在网页端查看"
                            block.kind == "video" -> "点击调用播放器观看"
                            block.kind == "audio" -> "点击调用播放器收听"
                            else -> "点击在系统浏览器中查看"
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .border(
                                    0.8.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                    RoundedCornerShape(12.dp),
                                )
                                .then(
                                    if (hasUrl) {
                                        Modifier.clickable {
                                            val uri = android.net.Uri.parse(block.src)
                                            val opened = runCatching {
                                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                                    if (block.kind == "video") setDataAndType(uri, "video/*")
                                                    else if (block.kind == "audio") setDataAndType(uri, "audio/*")
                                                    else data = uri
                                                }
                                                ctx.startActivity(intent)
                                            }.isSuccess || runCatching {
                                                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
                                            }.isSuccess
                                            if (!opened) {
                                                android.widget.Toast.makeText(ctx, "未找到可打开该媒体的应用", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else Modifier,
                                )
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    iconEmoji,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "$titlePrefix · ${block.label}",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    subHint,
                                    fontSize = 11.5.sp,
                                    color = KbTextDim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    previewIndex?.let { idx ->
        KbImageLightbox(
            images = lightboxImages,
            initialIndex = idx,
            onDismiss = { previewIndex = null },
        )
    }
}


