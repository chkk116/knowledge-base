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
    // 评论管理：自己的可删、别人的可举报
    val meId = TokenStore.info.value?.optLong("id", 0L) ?: 0L
    var delComment by remember { mutableStateOf<JSONObject?>(null) }
    var reportTarget by remember { mutableStateOf<JSONObject?>(null) }
    var reportReason by remember { mutableStateOf("垃圾广告") }
    var reportDetail by remember { mutableStateOf("") }
    // 举报整篇文章（顶栏入口）
    var reportPost by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current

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
                    Text("「${rc.optString("content").take(24)}」", fontSize = 12.sp, color = KbTextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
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

    Column(Modifier.fillMaxSize()) {
        TopBar(title = titleHint.ifBlank { "文章" }, onBack = onBack, actions = {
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
                    Text("评论（${comments.size}）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    if (comments.isEmpty()) {
                        Text("还没有评论", fontSize = 12.sp, color = KbTextDim)
                    }
                    // 楼中楼：按 parentId 分组，顶层评论下挂一层子回复（后端支持 parentId）
                    val byParent = remember(comments) { comments.groupBy { it.optLong("parentId", 0) } }
                    byParent[0L].orEmpty().forEach { root ->
                        val rootId = root.optLong("id", 0)
                        CommentCard(
                            c = root,
                            liked = rootId in likedCommentIds,
                            mine = root.optLong("userId", 0) == meId,
                            onLikedChange = { on ->
                                likedCommentIds = if (on) likedCommentIds + rootId else likedCommentIds - rootId
                            },
                            onReply = { replyTo = root },
                            onDelete = { delComment = root },
                            onReport = { reportTarget = root; reportReason = "垃圾广告"; reportDetail = "" },
                            onError = { e -> msg = e }
                        )
                        byParent[rootId].orEmpty().forEach { child ->
                            val cid = child.optLong("id", 0)
                            CommentCard(
                                c = child,
                                liked = cid in likedCommentIds,
                                indent = true,
                                mine = child.optLong("userId", 0) == meId,
                                onLikedChange = { on ->
                                    likedCommentIds = if (on) likedCommentIds + cid else likedCommentIds - cid
                                },
                                onReply = { replyTo = root },
                                onDelete = { delComment = child },
                                onReport = { reportTarget = child; reportReason = "垃圾广告"; reportDetail = "" },
                                onError = { e -> msg = e }
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    // 楼中楼：正在回复谁 —— 点「回复」后这里出现可取消的提示条
                    replyTo?.let { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "回复 @${r.optString("username").ifBlank { "匿名" }}：${r.optString("content").take(20)}",
                                fontSize = 11.sp,
                                color = KbTextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { replyTo = null },
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) { Text("取消", fontSize = 11.sp, color = KbTextDim) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = {
                                Text(
                                    if (replyTo != null) "回复 @${replyTo?.optString("username").orEmpty()}…"
                                    else "写下你的评论…",
                                    fontSize = 14.sp
                                )
                            },
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.size(8.dp))
                        TextButton(
                            onClick = {
                                val t = input.trim()
                                if (t.isEmpty() || posting) return@TextButton
                                posting = true
                                val parent = replyTo?.optLong("id")
                                scope.launch {
                                    // 失败保留已输入内容与回复目标，用户可以直接重试
                                    try {
                                        KbApi.postComment(postId, t, parent)
                                        input = ""
                                        replyTo = null
                                        loadComments()
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        msg = e.message ?: "评论失败"
                                    } finally {
                                        posting = false
                                    }
                                }
                            },
                            enabled = input.isNotBlank() && !posting
                        ) { Text(if (posting) "…" else "发送") }
                    }
                }
            }
        }
    }
}

/**
 * 单条评论：内容 + 点赞。
 * 独立 composable + `remember(id)`：列表增删时各自的点赞数不会串（避免在 forEach 里直接 remember）。
 */
@Composable
private fun CommentCard(
    c: JSONObject,
    liked: Boolean,
    indent: Boolean = false,
    mine: Boolean = false,
    onLikedChange: (Boolean) -> Unit,
    onReply: () -> Unit = {},
    onDelete: () -> Unit = {},
    onReport: () -> Unit = {},
    onError: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val cid = c.optLong("id", 0)
    // 评论列表刷新会换掉整个对象；把服务端计数也作为 key，别一直显示首次组合时的旧值
    var likes by remember(cid, c.optInt("likes")) { mutableIntStateOf(c.optInt("likes")) }
    KbCard(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp, horizontal = if (indent) 20.dp else 0.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (indent) {
                    Text("↳ ", fontSize = 12.sp, color = KbTextDim)
                }
                Text(
                    c.optString("username").ifBlank { "匿名" },
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                Text(formatDateTime(c.optString("createdAt")), fontSize = 10.sp, color = KbTextDim)
            }
            Spacer(Modifier.height(4.dp))
            SelectionContainer {
                Text(c.optString("content"), fontSize = 13.sp, lineHeight = 20.sp)
            }
            val commentCtx = LocalContext.current
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        val txt = c.optString("content")
                        if (txt.isNotBlank()) {
                            val cm = commentCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("comment", txt))
                            android.widget.Toast.makeText(commentCtx, "已复制评论", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Text("复制", fontSize = 12.sp, color = KbTextDim)
                }
                TextButton(onClick = onReply, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("回复", fontSize = 12.sp, color = KbTextDim)
                }
                // 自己的评论给「删除」，别人的给「举报」——后台走不同端点（DELETE vs POST /api/reports）
                if (mine) {
                    TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("删除", fontSize = 12.sp, color = KbRed)
                    }
                } else {
                    TextButton(onClick = onReport, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("举报", fontSize = 12.sp, color = KbTextDim)
                    }
                }
                TextButton(onClick = {
                    scope.launch {
                        runCatching { KbApi.toggleCommentLike(cid) }
                            .onSuccess { (on, n) -> onLikedChange(on); likes = n }
                            .onFailure { onError(it.message ?: "点赞失败") }
                    }
                }) {
                    Text(
                        (if (liked) "♥ " else "♡ ") + likes,
                        fontSize = 12.sp,
                        color = if (liked) MaterialTheme.colorScheme.primary else KbTextDim
                    )
                }
            }
        }
    }
}

/** 帖子正文的一段：HTML 文字段，或一张图 */
private sealed interface BodyBlock {
    data class Text(val html: String) : BodyBlock
    data class Image(val src: String, val alt: String) : BodyBlock
}

private val BODY_IMG_RE = Regex("<img[^>]*>", RegexOption.IGNORE_CASE)
private val BODY_SRC_RE = Regex("\\ssrc=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_DATA_SRC_RE = Regex("\\sdata-src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_SRCSET_RE = Regex("\\s(?:data-)?srcset=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val BODY_ALT_RE = Regex("\\salt=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
private val BODY_VIDEO_PAIRED_RE = Regex("<video[^>]*>.*?</video>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val BODY_VIDEO_SINGLE_RE = Regex("<video[^>]*/?>", RegexOption.IGNORE_CASE)
private val BODY_IFRAME_PAIRED_RE = Regex("<iframe[^>]*>.*?</iframe>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val BODY_IFRAME_SINGLE_RE = Regex("<iframe[^>]*/?>", RegexOption.IGNORE_CASE)

/**
 * 正文 HTML 拆成「文字段 / 图片」两类块（N137）。
 *
 * 为什么不再交给 `Html.fromHtml(...)` 一次性渲染：`ImageGetter` 在真机上拿不到图时
 * 会静默把整段拍平成纯文本，`<img>` 变成 \uFFFC（界面显示 [OBJ]），失败后没有任何补救。
 * 拆块之后图片由 Compose 的 AsyncImage 自己画，单张失败只影响那一张。
 *
 * 视频 / iframe 在 App 里没法内嵌，统一换成一行可读提示。
 */
private fun splitPostBody(raw: String): List<BodyBlock> {
    if (raw.isBlank()) return emptyList()
    val videoNotice = "<p>▶ 视频请在网页端播放</p>"
    val iframeNotice = "<p>内嵌内容请在网页端查看</p>"
    val clean = raw
        .replace(BODY_VIDEO_PAIRED_RE, videoNotice)
        .replace(BODY_VIDEO_SINGLE_RE, videoNotice)
        .replace(BODY_IFRAME_PAIRED_RE, iframeNotice)
        .replace(BODY_IFRAME_SINGLE_RE, iframeNotice)

    val out = ArrayList<BodyBlock>()
    var cursor = 0
    for (m in BODY_IMG_RE.findAll(clean)) {
        val before = clean.substring(cursor, m.range.first)
        if (before.isNotBlank()) out.add(BodyBlock.Text(before))
        val tag = m.value
        // 懒加载图常只写 data-src / srcset：按优先级挑一个可用地址，避免「有图没 src」被判成空壳
        val src = BODY_SRC_RE.find(tag)?.groupValues?.get(1)
            ?: BODY_DATA_SRC_RE.find(tag)?.groupValues?.get(1)
            ?: BODY_SRCSET_RE.find(tag)?.groupValues?.get(1)
                ?.split(',')?.firstOrNull()?.trim()?.split(' ')?.firstOrNull()
            ?: ""
        val alt = BODY_ALT_RE.find(tag)?.groupValues?.get(1).orEmpty()
        out.add(BodyBlock.Image(src.trim(), alt))
        cursor = m.range.last + 1
    }
    val tail = clean.substring(cursor)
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


