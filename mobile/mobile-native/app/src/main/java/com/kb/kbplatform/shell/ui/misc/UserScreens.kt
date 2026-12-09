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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects

import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbReportDialog
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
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
            card = KbApi.userCard(userId)
            // 后端字段是 isFollowing（没有 following）；旧名兜底，避免关注按钮永远显示「+ 关注」
            following = card?.optBoolean("isFollowing") ?: card?.optBoolean("following") ?: false
            articles = runCatching { KbApi.userArticles(userId).objects() }.getOrDefault(emptyList())
            state = L2.Ok
        } catch (e: kotlinx.coroutines.CancellationException) {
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
            preview = card?.optString("displayName").orEmpty()
                .ifBlank { card?.optString("username").orEmpty() },
            onDismiss = { reportUser = false },
            onResult = { profileMsg = it },
        )
    }

    Column(Modifier.fillMaxSize()) {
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
                            (card?.optString("displayName") ?: "").ifBlank { "?" }.take(1),
                            color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        card?.optString("displayName").orEmpty().ifBlank { "用户" },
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
            runCatching { comments = KbApi.articleComments(postId).objects() }
            likedCommentIds = runCatching { KbApi.myCommentLikeIds() }.getOrDefault(emptySet())
        }
    }

    LaunchedEffect(postId) {
        try {
            val a = KbApi.articleDetail(postId)
            article = a
            likeCount = a.optInt("likes")
            authorId = a.optLong("ownerId", a.optLong("userId", 0L))
            loadComments()
            state = L2.Ok
            liked = postId in runCatching { KbApi.myLikeIds() }.getOrDefault(emptySet())
            // 收藏状态必须与点赞一样从服务端回填：否则首次点「收藏」实际是取消收藏
            faved = postId in runCatching { KbApi.myFavoriteIds() }.getOrDefault(emptySet())
            runCatching { KbApi.docSubscription(postId) }.onSuccess {
                subscribed = it.first; subCount = it.second
            }
            // 相关阅读是可选信息，失败留空不影响正文与评论
            related = runCatching { KbApi.relatedDocs(postId, 5).objects() }.getOrDefault(emptyList())
        } catch (e: kotlinx.coroutines.CancellationException) {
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
                    Text("「${rc.optString("content").take(24)}」", fontSize = 12.sp, color = KbTextDim, maxLines = 2)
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
                    Text(
                        article?.optString("title").orEmpty().ifBlank { "未命名" },
                        fontSize = 20.sp, fontWeight = FontWeight.Bold
                    )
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
                    // N137(a)：这里原来用 Html.fromHtml(...).toString() —— 只取纯文本，
                    // 图片/视频节点在 Android 的 Html 解析里被替换成 "[OBJ]"，所以正文里
                    // 图片位置永远是一个 [OBJ]。改成带 ImageGetter 的 Spannable 渲染：
                    // 先把图片预下载成 Bitmap（限宽、带超时），再让 Html 把 img 画出来；
                    // 视频没法内嵌播放，统一换成一行可读提示。
                    var articleSpanned by remember(article) { mutableStateOf<android.text.Spanned?>(null) }
                    LaunchedEffect(article) {
                        val raw = article?.str("content").orEmpty()
                        if (raw.isBlank()) { articleSpanned = null; return@LaunchedEffect }
                        articleSpanned = withContext(Dispatchers.IO) {
                            // 渲染失败就退回纯文本路径：宁可少图，不能让正文整块消失。
                            // 注意不能用 runCatching——它连 CancellationException 一起吞，
                            // 用户翻页离开时会被当成「渲染失败」继续往下跑
                            try {
                                renderArticleHtml(ctx, raw)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                android.util.Log.w("KbArticle", "正文渲染失败，退回纯文本：${e.javaClass.simpleName}")
                                null
                            }
                        }
                    }
                    if (articleSpanned != null) {
                        // Compose 的 Text 只吃 String / AnnotatedString，渲染不了 ImageSpan，
                        // 所以图片正文必须交给原生 TextView（它能正常画 Spanned 里的图片）。
                        // Color.value 是打包的 ULong（ARGB 在高 32 位），直接 toLong().toInt() 会截断成 0，
                        // 结果是 setTextColor(0) → 正文完全透明（看不见字）。必须走 toArgb()
                        val bodyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f).toArgb()
                        AndroidView(
                            modifier = Modifier.fillMaxWidth(),
                            factory = { c ->
                                android.widget.TextView(c).apply {
                                    setTextIsSelectable(true)
                                    // 正文里的 <a> 是 URLSpan，不装 LinkMovementMethod 只能看不能点
                                    movementMethod = android.text.method.LinkMovementMethod.getInstance()
                                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                                    setLineSpacing(9f * c.resources.displayMetrics.density, 1f)
                                }
                            },
                            update = { tv ->
                                tv.text = articleSpanned
                                tv.setTextColor(bodyColor)
                            }
                        )
                    } else {
                        Text(
                            article?.str("content").orEmpty().let { h ->
                                android.text.Html.fromHtml(h, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                            },
                            fontSize = 14.sp,
                            lineHeight = 23.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f)
                        )
                    }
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
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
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
            Text(c.optString("content"), fontSize = 13.sp)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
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

/**
 * 把文章 HTML 渲染成带图片的 Spannable（N137(a)）。
 *
 * 为什么不用 `Html.fromHtml(...).toString()`：那只是纯文本，`<img>` / `<video>` 在
 * Android 的 Html 解析里会被替换成 "[OBJ]"，正文里图片位置就永远是一个 [OBJ]。
 * 这里先用 ImageGetter 把图片画出来；视频/iframe 无法内嵌播放，换成一行可读提示。
 *
 * 图片交给 Coil 加载（重定向、缓存、webp 解码都在它那侧），按屏宽解码；
 * 单张失败返回 null（Html 退化成 alt 文本），绝不因为一张图挂住整页。
 */

private suspend fun renderArticleHtml(ctx: android.content.Context, raw: String): android.text.Spanned {
    val videoNotice = "<p>▶ 视频请在网页端播放</p>"
    val iframeNotice = "<p>内嵌内容请在网页端查看</p>"
    val clean = raw
        .replace(Regex("<video[^>]*>.*?</video>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), videoNotice)
        .replace(Regex("<video[^>]*/?>", RegexOption.IGNORE_CASE), videoNotice)
        .replace(Regex("<iframe[^>]*>.*?</iframe>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), iframeNotice)
        .replace(Regex("<iframe[^>]*/?>", RegexOption.IGNORE_CASE), iframeNotice)

    val maxWidth = ctx.resources.displayMetrics.widthPixels -
        (32 * ctx.resources.displayMetrics.density).toInt()
    // 懒加载图常见写法：只有 data-src（没有 src）或只有 srcset。
    // Html 只认 src，缺了就直接不画 —— 这里先把可用的地址补成 src，再统一预下载。
    val normalized = clean
        .replace(Regex("<img([^>]*?)\\sdata-src=[\"']([^\"']+)[\"']([^>]*)>", RegexOption.IGNORE_CASE)) { m ->
            val body = m.groupValues[1] + m.groupValues[3]
            if (Regex("\\ssrc=", RegexOption.IGNORE_CASE).containsMatchIn(body)) "<img$body>"
            else "<img$body src=\"" + m.groupValues[2] + "\">"
        }
        .replace(Regex("<img([^>]*?)\\sdata-srcset=[\"']([^\"']+)[\"']([^>]*)>", RegexOption.IGNORE_CASE)) { m ->
            val body = m.groupValues[1] + m.groupValues[3]
            if (Regex("\\ssrc=", RegexOption.IGNORE_CASE).containsMatchIn(body)) "<img$body>"
            else {
                val first = m.groupValues[2].split(',').firstOrNull()?.trim()?.split(' ')?.firstOrNull().orEmpty()
                if (first.isEmpty()) "<img$body>" else "<img$body src=\"" + first + "\">"
            }
        }
        .replace(Regex("<img([^>]*?)\\ssrcset=[\"']([^\"']+)[\"']([^>]*)>", RegexOption.IGNORE_CASE)) { m ->
            val body = m.groupValues[1] + m.groupValues[3]
            if (Regex("\\ssrc=", RegexOption.IGNORE_CASE).containsMatchIn(body)) "<img$body>"
            else {
                // srcset 取第一段（"url 1x, url2 2x" 里的 url）
                val first = m.groupValues[2].split(',').firstOrNull()?.trim()?.split(' ')?.firstOrNull().orEmpty()
                if (first.isEmpty()) "<img$body>" else "<img$body src=\"" + first + "\">"
            }
        }

    // 先收集去重再预取（同一张图在正文里出现多次只下一次）；张数通常个位数，串行即可
    val srcs = Regex("<img[^>]*\\ssrc=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
        .findAll(normalized).map { it.groupValues[1] }.distinct().toList()
    val cache = HashMap<String, android.graphics.drawable.Drawable?>()
    for (src in srcs) cache[src] = loadImageDrawable(ctx, src, maxWidth)
    val getter = android.text.Html.ImageGetter { src -> cache[src] }
    return android.text.Html.fromHtml(normalized, android.text.Html.FROM_HTML_MODE_LEGACY, getter, null)
}

/** 下载并按屏宽缩放一张正文图；任何失败都返回 null（Html 会退化成 alt 文本），绝不因为一张图挂住整页 */
private suspend fun loadImageDrawable(
    ctx: android.content.Context, src: String, maxWidth: Int
): android.graphics.drawable.Drawable? = try {
    val abs = if (src.startsWith("http", ignoreCase = true)) src
    else com.kb.kbplatform.shell.AppConfig.effectiveBaseUrl + (if (src.startsWith("/")) src else "/$src")
    // 走 Coil：和头像同一套加载器，自带重定向、磁盘/内存缓存、webp/svg 解码；
    // 手写 HttpURLConnection 时 302 与证书链都要自己处理，正文图经常卡在这一步
    val loader = coil.Coil.imageLoader(ctx)
    val builder = coil.request.ImageRequest.Builder(ctx).data(abs)
    if (maxWidth > 0) builder.size(maxWidth)   // 按屏宽解码，图再大也不会整张拉进内存
    val req = builder.build()
    when (val r = loader.execute(req)) {
        is coil.request.SuccessResult -> r.drawable.apply {
            // Html 会按 intrinsic 尺寸摆图；BitmapDrawable 的 intrinsic 可能为 -1，先兜一下
            val w = if (intrinsicWidth > 0) intrinsicWidth else maxWidth
            val h = if (intrinsicHeight > 0) intrinsicHeight else (maxWidth * 3 / 4)
            if (w > 0 && h > 0) setBounds(0, 0, w, h)
        }
        else -> {
            android.util.Log.w("KbArticle", "正文图加载失败：$abs（${r.javaClass.simpleName}）")
            null
        }
    }
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e   // 页面关了就别继续拉图，也别把取消说成失败
} catch (e: Exception) {
    android.util.Log.w("KbArticle", "正文图异常：$src ${e.javaClass.simpleName}")
    null
} catch (e: OutOfMemoryError) {
    // 单张图解码就 OOM：放弃这张，别让整篇文章连带崩掉
    null
}

