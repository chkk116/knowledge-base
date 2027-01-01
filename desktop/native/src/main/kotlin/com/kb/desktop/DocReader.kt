package com.kb.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.nio.file.Files

// 原生文章阅读页（2026-11-13 取代 WebView 阅读壳）：对齐 Web 端 PostDetail 的三栏布局
//   左：点赞 / 收藏 / 评论 / 返回顶部（悬浮操作栏）
//   中：面包屑 → 标题 → 元信息（分类/标签/作者/时间/浏览）→ 工具条 → 原生渲染正文 → 评论区
//   右：目录（h1~h6 + 编号段落，点击定位）
// 正文渲染见 DocHtml.kt；编辑仍走 Web 端 SPA（能力全，不重写编辑器）。

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArticleView(
    api: ApiClient,
    token: String,
    server: String,
    username: String,
    doc: DocDetail,
    onOpenDoc: (Long) -> Unit,
    onEdit: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val blocks = remember(doc.id, doc.content) { DocHtml.parse(doc.content) }
    val toc = remember(blocks) { DocHtml.tocOf(blocks) }
    var tocOpen by remember(doc.id) { mutableStateOf(true) }
    // 窄窗口（<1080dp）原来完全不渲染目录，连入口都没有（N89）；补一个悬浮入口
    var tocOverlay by remember(doc.id) { mutableStateOf(false) }

    var crumbs by remember(doc.id) { mutableStateOf(emptyList<CrumbItem>()) }
    var liked by remember(doc.id) { mutableStateOf(false) }
    var favorited by remember(doc.id) { mutableStateOf(false) }
    var likeCount by remember(doc.id) { mutableStateOf(doc.likes) }
    var comments by remember(doc.id) { mutableStateOf(emptyList<CommentItem>()) }
    var commentLikes by remember(doc.id) { mutableStateOf(emptySet<Long>()) }
    var commentText by remember(doc.id) { mutableStateOf("") }
    var posting by remember(doc.id) { mutableStateOf(false) }
    var commentErr by remember(doc.id) { mutableStateOf<String?>(null) }
    var commentSort by remember(doc.id) { mutableStateOf("latest") }
    var showEmojiPanel by remember(doc.id) { mutableStateOf(false) }
    var showMentionPanel by remember(doc.id) { mutableStateOf(false) }
    var emojiTab by remember(doc.id) { mutableStateOf(0) } // 0=颜文字 1=常用表情
    var showLinkDlg by remember(doc.id) { mutableStateOf(false) }
    var linkUrlInput by remember(doc.id) { mutableStateOf("") }
    var linkLabelInput by remember(doc.id) { mutableStateOf("") }
    var lightboxImg by remember(doc.id) { mutableStateOf<Pair<ImageBitmap, String>?>(null) }
    // 回复目标：顶层评论 (id, 显示名, username)。与 Web 端口径一致——回复统一挂到顶层，最多两层
    var replyTo by remember(doc.id) { mutableStateOf<Triple<Long, String, String>?>(null) }
    val commentFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // 编辑权限：管理员或作者本人（/api/auth/me）；拉取失败时保留按钮，由后端 updateOwn 兜底
    var canEdit by remember(doc.id) { mutableStateOf(true) }
    var pendingDel by remember(doc.id) { mutableStateOf<Long?>(null) }
    var toast by remember(doc.id) { mutableStateOf<String?>(null) }
    // 举报评论：只能举报别人的（自己的走删除），原因必填
    var reportTarget by remember(doc.id) { mutableStateOf<CommentItem?>(null) }
    var reportReason by remember(doc.id) { mutableStateOf("垃圾广告") }
    var reportDetail by remember(doc.id) { mutableStateOf("") }
    // 举报整篇文章（左侧操作栏 ⚑）
    var reportDoc by remember(doc.id) { mutableStateOf(false) }
    // 2026-11-16 补齐 Web 端能力：文档订阅 / 相关阅读 / 作者卡片 / Word 导出
    var subscribed by remember(doc.id) { mutableStateOf(false) }
    var subCount by remember(doc.id) { mutableStateOf(0L) }
    var related by remember(doc.id) { mutableStateOf(emptyList<DocSummary>()) }
    var author by remember(doc.id) { mutableStateOf<AuthorCard?>(null) }
    var following by remember(doc.id) { mutableStateOf(false) }
    var showAuthorProfile by remember(doc.id) { mutableStateOf(false) }
    var exporting by remember(doc.id) { mutableStateOf(false) }

    // 打开文章：面包屑 / 评论 / 赞 / 收藏 / 评论赞 / 订阅 / 相关阅读 / 作者卡 / 权限 9 路并发拉齐（1 RTT 替代 9 RTT）
    LaunchedEffect(doc.id) {
        likeCount = doc.likes
        suspend fun <T> safe(block: suspend () -> T): T? = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        coroutineScope {
            val crumbsJob = async { safe { api.docBreadcrumb(token, doc.id) } }
            val commentsJob = async { safe { api.docComments(token, doc.id) } }
            val likesJob = async { safe { api.myLikeIds(token) } }
            val favsJob = async { safe { api.myFavoriteIds(token) } }
            val cmtLikesJob = async { safe { api.myCommentLikes(token) } }
            val subJob = async { safe { api.docSubscription(token, doc.id) } }
            val relatedJob = async { safe { api.docRelated(token, doc.id, 4) } }
            val authorJob = doc.ownerId?.let { oid -> async { safe { api.userCard(token, oid) } } }
            val meJob = async { safe { api.me(token) } }

            crumbs = crumbsJob.await() ?: emptyList()
            comments = commentsJob.await() ?: emptyList()
            likesJob.await()?.let { liked = doc.id in it }
            favsJob.await()?.let { favorited = doc.id in it }
            cmtLikesJob.await()?.let { commentLikes = it }
            subJob.await()?.let { (on, n) -> subscribed = on; subCount = n }
            related = relatedJob.await() ?: emptyList()
            authorJob?.await()?.let {
                author = it
                following = it.isFollowing
            }
            meJob.await()?.let { (myId, role) ->
                canEdit = role.equals("ADMIN", ignoreCase = true) || (doc.ownerId != null && doc.ownerId == myId)
            }
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2600)
            toast = null
        }
    }

    // 顶层评论按最新/最热排序，子回复按时间正序紧跟其父
    val commentRows = remember(comments, commentSort) {
        val tops = if (commentSort == "hot") {
            comments.filter { it.parentId == null }
                .sortedWith(compareByDescending<CommentItem> { it.likes }.thenByDescending { it.createdAt })
        } else {
            comments.filter { it.parentId == null }.sortedByDescending { it.createdAt }
        }
        val out = ArrayList<CommentItem>(comments.size)
        for (t in tops) {
            out.add(t)
            out.addAll(comments.filter { it.parentId == t.id }.sortedBy { it.createdAt })
        }
        // 脏数据兜底：父评论不在列表里的孤儿回复也带上
        out.addAll(comments.filter { c -> c.parentId != null && comments.none { it.id == c.parentId } })
        out
    }
    val parentNames = remember(comments) {
        comments.associate { c ->
            val name = c.displayName?.takeIf { it.isNotBlank() } ?: c.username
            c.id to name
        }
    }
    // @提及候选人：作者优先 + 评论参与者去重，排除本人（后端 NotificationService 按 username 匹配）
    val mentionCandidates = remember(doc.ownerName, author, comments, username) {
        val seen = LinkedHashSet<String>()
        val out = ArrayList<Triple<String, String, String>>()
        fun add(uname: String?, dname: String?, tag: String) {
            val u = uname?.trim().orEmpty()
            if (u.isEmpty() || u == username || !seen.add(u)) return
            val d = dname?.trim().orEmpty().takeIf { it.isNotEmpty() && it != u }.orEmpty()
            out.add(Triple(u, d, tag))
        }
        add(doc.ownerUsername, author?.displayName ?: doc.ownerName, "作者")
        for (c in comments) add(c.username, c.displayName, "")
        out
    }
    val inlineMentionMatch = remember(commentText) {
        val m = Regex("@([\\w\\u4e00-\\u9fa5]{0,24})$").find(commentText)
        if (m == null) null
        else {
            val at = m.range.first
            if (at > 0 && "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._%+-"
                    .indexOf(commentText[at - 1]) >= 0
            ) null else (at to m.groupValues[1])
        }
    }
    fun insertMention(targetUser: String, replaceTrailing: Boolean) {
        val u = targetUser.trim()
        if (u.isEmpty()) return
        val hit = if (replaceTrailing) inlineMentionMatch else null
        commentText = if (hit != null) {
            commentText.substring(0, hit.first) + "@$u "
        } else {
            val needSpace = commentText.isNotEmpty() &&
                "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._%+-"
                    .indexOf(commentText.last()) >= 0
            commentText + (if (needSpace) " " else "") + "@$u "
        }
        showMentionPanel = false
        runCatching { commentFocus.requestFocus() }
    }

    fun toggleLike() {
        scope.launch {
            val was = liked
            val wasCount = likeCount
            liked = !was
            likeCount = if (was) (likeCount - 1).coerceAtLeast(0) else likeCount + 1
            try {
                val r = api.toggleLike(token, doc.id)
                liked = r.first
                likeCount = r.second
            } catch (e: Exception) {
                liked = was
                likeCount = wasCount
                if (!e.canceled()) toast = e.message ?: "点赞失败"
            }
        }
    }

    fun toggleFav() {
        scope.launch {
            val was = favorited
            favorited = !was
            try {
                favorited = api.toggleFavorite(token, doc.id)
                toast = if (favorited) "已收藏" else "已取消收藏"
            } catch (e: Exception) {
                favorited = was
                if (!e.canceled()) toast = e.message ?: "收藏失败"
            }
        }
    }

    fun toggleSubscribe() {
        scope.launch {
            val was = subscribed
            val wasCount = subCount
            subscribed = !was
            subCount = if (was) (subCount - 1).coerceAtLeast(0) else subCount + 1
            try {
                val (on, n) = api.setSubscribed(token, doc.id, !was)
                subscribed = on
                subCount = n
                toast = if (on) "已订阅，文档更新时会通知你" else "已取消订阅"
            } catch (e: Exception) {
                subscribed = was
                subCount = wasCount
                if (!e.canceled()) toast = e.message ?: "订阅失败"
            }
        }
    }

    /** Word 导出：后端返回 HTML 封装的 .doc，落盘到临时目录后交给系统默认程序（Word/WPS）打开 */
    fun exportWord() {
        if (exporting) return
        scope.launch {
            exporting = true
            try {
                val html = api.exportWord(token, doc.id)
                val safe = doc.title.ifBlank { "文档" }
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    .take(60)
                // 让用户自己选保存位置（N90）：原来固定落 /tmp/kb-export<随机数>/，
                // 只靠几秒就消失的 toast 告知路径，事后根本找不回来，而且 /tmp 随时会被清。
                val chooser = javax.swing.JFileChooser()
                chooser.selectedFile = java.io.File("$safe.doc")
                if (chooser.showSaveDialog(null) != javax.swing.JFileChooser.APPROVE_OPTION) {
                    return@launch   // 用户取消，别写文件也别弹成功提示
                }
                var target = chooser.selectedFile
                if (!target.name.endsWith(".doc", ignoreCase = true)) {
                    target = java.io.File(target.absolutePath + ".doc")
                }
                Files.createDirectories(target.toPath().parent)
                Files.writeString(target.toPath(), html, Charsets.UTF_8)
                // 打开失败不吞掉结果：至少告诉用户文件落在哪
                val opened = runCatching { java.awt.Desktop.getDesktop().open(target) }.isSuccess
                toast = if (opened) "已导出到 ${target.absolutePath}" else "已导出到 ${target.absolutePath}"
            } catch (e: Exception) {
                if (!e.canceled()) toast = e.message ?: "导出失败"
            } finally {
                exporting = false
            }
        }
    }

    /** 作者卡片上的关注/取关（乐观更新，失败回滚） */
    fun toggleFollow() {
        val a = author ?: return
        scope.launch {
            val was = following
            following = !was
            try {
                following = api.setFollow(token, a.id, !was)
                toast = if (following) "已关注 ${a.displayName}" else "已取消关注"
            } catch (e: Exception) {
                following = was
                if (!e.canceled()) toast = e.message ?: "操作失败"
            }
        }
    }

    fun postComment() {
        val text = commentText.trim()
        if (text.isEmpty() || posting) return
        val payloadHtml = formatCommentHtml(text)
        val target = replyTo
        scope.launch {
            posting = true
            commentErr = null
            try {
                // 评论正文与 Web 端一致走 HTML（[文字](url) 转为安全 <a> 链接，其余交给后端净化）
                val c = api.addDocComment(token, doc.id, payloadHtml, target?.first)
                comments = comments + c
                commentText = ""
                replyTo = null
                showEmojiPanel = false
                toast = if (target != null) "回复成功" else "评论成功"
                // 顶层最新评论排在首位，直接滚到评论列表顶部；回复滚到父评论附近
                val idx = if (target == null) {
                    commentHeaderIndex(blocks.size) + 1
                } else {
                    val parent = commentRows.indexOfFirst { it.id == target.first }
                    if (parent >= 0) commentHeaderIndex(blocks.size) + 1 + parent
                    else commentHeaderIndex(blocks.size)
                }
                listState.animateScrollToItem(idx.coerceAtLeast(0))
            } catch (e: Exception) {
                if (!e.canceled()) commentErr = e.message ?: "评论失败"
            } finally {
                posting = false
            }
        }
    }

    /** 点「回复」：归一化到顶层评论、滚到输入框并聚焦（Web 端 startReply 同口径） */
    fun startReply(c: CommentItem) {
        val topId = c.parentId ?: c.id
        val name = parentNames[topId] ?: c.username
        val targetUser = c.username.ifBlank { name }
        replyTo = Triple(topId, name, targetUser)
        scope.launch {
            listState.animateScrollToItem(commentHeaderIndex(blocks.size))
            runCatching { commentFocus.requestFocus() }
        }
    }

    /** 拍一拍：填入带 @username 的趣味互动文案（后端会触发 @提及通知）并聚焦输入框 */
    fun insertPoke(targetUser: String, replyTarget: CommentItem? = null) {
        if (replyTarget != null) {
            val topId = replyTarget.parentId ?: replyTarget.id
            val name = parentNames[topId] ?: replyTarget.username
            replyTo = Triple(topId, name, replyTarget.username.ifBlank { name })
        }
        val who = targetUser.trim().ifBlank { doc.ownerName?.takeIf { it.isNotBlank() } ?: author?.displayName ?: "作者" }
        val phrase = POKE_TEMPLATES.random().replace("{target}", "@$who")
        commentText = if (commentText.isBlank()) phrase else "${commentText.trimEnd()} $phrase"
        toast = "已填入拍一拍，点击发表评论发送"
        scope.launch {
            listState.animateScrollToItem(commentHeaderIndex(blocks.size))
            runCatching { commentFocus.requestFocus() }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                // 左：悬浮操作栏（Web 端 CSDN 风）
                ActionRail(
                    liked = liked,
                    likeCount = likeCount,
                    favorited = favorited,
                    commentCount = commentRows.size,
                    subscribed = subscribed,
                    subCount = subCount,
                    exporting = exporting,
                    showTop = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120,
                    onLike = ::toggleLike,
                    onFav = ::toggleFav,
                    onSubscribe = ::toggleSubscribe,
                    onExport = ::exportWord,
                    onComment = {
                        scope.launch { listState.animateScrollToItem(commentHeaderIndex(blocks.size)) }
                    },
                    onReport = { reportDoc = true },
                    onTop = { scope.launch { listState.animateScrollToItem(0) } },
                )
                Spacer(Modifier.width(4.dp))

                // 中：正文滚动列
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 24.dp, top = 14.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // 头部（面包屑/标题/元信息/工具条）收进单个 item：块索引与 LazyColumn 索引保持 +1 恒定
                    item {
                        ArticleHeader(
                            doc = doc,
                            crumbs = crumbs,
                            canEdit = canEdit,
                            author = author,
                            following = following,
                            onFollow = ::toggleFollow,
                            onOpenAuthorProfile = { showAuthorProfile = true },
                            onOpenDoc = onOpenDoc,
                            onEdit = onEdit,
                        )
                    }
                    itemsIndexed(blocks) { _, b ->
                        SelectionContainer {
                            DocBlockView(
                                b = b,
                                server = server,
                                modifier = Modifier.fillMaxWidth(),
                                token = token,
                                onImageClick = { bmp, url -> lightboxImg = bmp to url },
                                onOpenWeb = { openInBrowser(server, "/post/${doc.id}") },
                            )
                        }
                    }
                    if (blocks.isEmpty()) {
                        item { Text("正文为空", fontSize = 13.sp, color = DocSub, modifier = Modifier.padding(top = 20.dp)) }
                    }

                    // ---- 评论区 ----
                    item {
                        Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
                            // 相关阅读：放在评论头上方，保持「头部 item + 正文块 + 评论」的固定索引不变
                            if (related.isNotEmpty()) {
                                RelatedDocs(related, onOpenDoc)
                                Spacer(Modifier.height(20.dp))
                            }
                            androidx.compose.material3.HorizontalDivider(color = KbBorder)
                            Spacer(Modifier.height(14.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "评论（${commentRows.size}）",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KbTextMain,
                                )
                                Spacer(Modifier.weight(1f))
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFFF1F2F4))
                                        .padding(2.dp),
                                ) {
                                    for ((key, label) in listOf("latest" to "最新", "hot" to "最热")) {
                                        val active = commentSort == key
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (active) Color.White else Color.Transparent)
                                                .pointerHoverIcon(PointerIcon.Hand)
                                                .clickable { commentSort = key }
                                                .padding(horizontal = 10.dp, vertical = 3.dp),
                                        ) {
                                            Text(
                                                label,
                                                fontSize = 11.5.sp,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (active) KbPrimary else KbTextSub,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            // 回复提示条：显示目标并支持取消（Web 端 reply-hint 同口径）
                            val rt = replyTo
                            if (rt != null) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFFF1F5FF))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("回复 @${rt.second}", fontSize = 11.5.sp, color = KbPrimary)
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        "× 取消",
                                        fontSize = 11.5.sp,
                                        color = KbTextSub,
                                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { replyTo = null }.padding(horizontal = 4.dp),
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                            OutlinedTextField(
                                value = commentText,
                                onValueChange = { commentText = it },
                                modifier = Modifier.fillMaxWidth().focusRequester(commentFocus),
                                placeholder = {
                                    Text(
                                        if (rt != null) "回复 @${rt.second}…（支持 @提及 和 [标题](链接)）" else "写下你的评论…（支持表情、插入链接、拍一拍与 @提及）",
                                        fontSize = 12.5.sp,
                                        color = KbTextSub,
                                    )
                                },
                                minLines = 2,
                                maxLines = 5,
                                shape = RoundedCornerShape(10.dp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { postComment() }),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = KbPrimary,
                                    unfocusedBorderColor = KbBorder,
                                ),
                            )
                            if (commentErr != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(commentErr ?: "", fontSize = 11.sp, color = ReaderErrRed)
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CommentToolChip(
                                    label = if (showEmojiPanel) "收起表情" else "表情 / 颜文字",
                                    active = showEmojiPanel,
                                    onClick = {
                                        showEmojiPanel = !showEmojiPanel
                                        if (showEmojiPanel) showMentionPanel = false
                                    },
                                )
                                CommentToolChip(
                                    label = if (showMentionPanel) "收起 @" else "@ 提及",
                                    active = showMentionPanel || inlineMentionMatch != null,
                                    onClick = {
                                        showMentionPanel = !showMentionPanel
                                        if (showMentionPanel) showEmojiPanel = false
                                    },
                                )
                                CommentToolChip(
                                    label = "插入链接",
                                    active = showLinkDlg,
                                    onClick = {
                                        linkUrlInput = ""
                                        linkLabelInput = ""
                                        showLinkDlg = true
                                    },
                                )
                                CommentToolChip(
                                    label = if (rt != null) "拍一拍 @${rt.second}" else "拍一拍作者",
                                    active = false,
                                    onClick = {
                                        val targetName = rt?.third ?: doc.ownerName?.takeIf { it.isNotBlank() } ?: author?.displayName ?: "作者"
                                        insertPoke(targetName)
                                    },
                                )
                                Spacer(Modifier.weight(1f))
                                Button(
                                    onClick = { postComment() },
                                    enabled = commentText.isNotBlank() && !posting,
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = KbPrimary,
                                        disabledContainerColor = Color(0xFFC7CBDA),
                                    ),
                                ) { Text(if (posting) "发送中…" else "发表评论", fontSize = 12.sp) }
                            }
                            if (showMentionPanel || (inlineMentionMatch != null && mentionCandidates.isNotEmpty())) {
                                val q = inlineMentionMatch?.second?.lowercase().orEmpty()
                                val filtered = if (inlineMentionMatch != null && q.isNotEmpty()) {
                                    mentionCandidates.filter { (u, d, _) ->
                                        u.lowercase().contains(q) || d.lowercase().contains(q)
                                    }
                                } else {
                                    mentionCandidates
                                }
                                Spacer(Modifier.height(8.dp))
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFFF8FAFC))
                                        .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Text(
                                        if (inlineMentionMatch != null) "输入 @ 快速提及（点击插入）：" else "选择要 @ 提及的成员：",
                                        fontSize = 11.sp,
                                        color = KbTextSub,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    if (filtered.isEmpty()) {
                                        Text(
                                            if (mentionCandidates.isEmpty()) "暂无可提及成员，也可直接输入 @用户名" else "无匹配成员，可继续手动输入",
                                            fontSize = 11.5.sp,
                                            color = KbTextSub,
                                        )
                                    } else {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            filtered.take(12).forEach { (u, d, tag) ->
                                                Row(
                                                    Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(Color.White)
                                                        .border(1.dp, KbBorder, RoundedCornerShape(999.dp))
                                                        .pointerHoverIcon(PointerIcon.Hand)
                                                        .clickable { insertMention(u, inlineMentionMatch != null) }
                                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Text(
                                                        d.ifEmpty { u },
                                                        fontSize = 12.sp,
                                                        color = KbTextMain,
                                                        fontWeight = FontWeight.Medium,
                                                    )
                                                    if (d.isNotEmpty()) {
                                                        Text("@$u", fontSize = 11.sp, color = KbTextSub)
                                                    }
                                                    if (tag.isNotEmpty()) {
                                                        Text(tag, fontSize = 10.sp, color = KbPrimary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (showEmojiPanel) {
                                Spacer(Modifier.height(8.dp))
                                CommentEmojiTray(
                                    tab = emojiTab,
                                    onTab = { emojiTab = it },
                                    onPick = { tokenStr ->
                                        commentText += tokenStr
                                        runCatching { commentFocus.requestFocus() }
                                    },
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                    if (commentRows.isEmpty()) {
                        item {
                            Text(
                                "还没有评论，快来抢沙发",
                                fontSize = 12.5.sp,
                                color = KbTextSub,
                                modifier = Modifier.padding(vertical = 14.dp),
                            )
                        }
                    }
                    itemsIndexed(commentRows, key = { _, c -> c.id }) { _, c ->
                        CommentRow(
                            c = c,
                            server = server,
                            isReply = c.parentId != null,
                            parentName = c.parentId?.let { parentNames[it] },
                            liked = c.id in commentLikes,
                            mine = c.username.isNotBlank() && c.username == username,
                            confirming = pendingDel == c.id,
                            onReply = { startReply(c) },
                            onPoke = { insertPoke(c.username.ifBlank { c.displayName.orEmpty() }, replyTarget = c) },
                            onImageClick = { bmp, url -> lightboxImg = bmp to url },
                            onReport = {
                                reportTarget = c
                                reportReason = "垃圾广告"
                                reportDetail = ""
                            },
                            onLike = {
                                scope.launch {
                                    try {
                                        val r = api.toggleCommentLike(token, c.id)
                                        commentLikes = if (r.first) commentLikes + c.id else commentLikes - c.id
                                        comments = comments.map { x -> if (x.id == c.id) x.copy(likes = r.second) else x }
                                    } catch (e: Exception) {
                                        if (!e.canceled()) toast = e.message ?: "操作失败"
                                    }
                                }
                            },
                            onDelete = {
                                if (pendingDel == c.id) {
                                    pendingDel = null
                                    scope.launch {
                                        try {
                                            api.deleteComment(token, c.id)
                                            comments = comments.filterNot { it.id == c.id || it.parentId == c.id }
                                        } catch (e: Exception) {
                                            if (!e.canceled()) toast = e.message ?: "删除失败"
                                        }
                                    }
                                } else {
                                    pendingDel = c.id
                                }
                            },
                        )
                    }
                    item { Spacer(Modifier.height(30.dp)) }
                }

                // 右：目录（窄窗口收起，给正文让位）
                if (wide >= 1080.dp && toc.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    TocPane(
                        toc = toc,
                        open = tocOpen,
                        onToggle = { tocOpen = !tocOpen },
                        onPick = { idx ->
                            scope.launch { listState.animateScrollToItem(1 + idx) }
                        },
                        modifier = Modifier.width(216.dp).padding(top = 14.dp),
                    )
                }
            }

            // 窄窗口的目录入口：宽窗口走右侧常驻 TocPane，窄窗口用右上角悬浮按钮（N89）
            if (toc.isNotEmpty() && wide < 1080.dp) {
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                    Column(
                        Modifier
                            .background(KbCardBg, RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        TextButton(onClick = { tocOverlay = !tocOverlay }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(if (tocOverlay) "收起目录" else "目录", fontSize = 11.sp, color = KbPrimary)
                        }
                        if (tocOverlay) {
                            TocPane(
                                toc = toc,
                                open = true,
                                onToggle = { tocOverlay = false },
                                onPick = { idx -> scope.launch { listState.animateScrollToItem(1 + idx) } },
                                modifier = Modifier.widthIn(max = 220.dp).padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // 轻提示（评论成功 / 操作失败）：顶部悬浮条
            val t = toast
            if (t != null) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF323232))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(t, fontSize = 12.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    // 正文/评论图片大图预览灯箱
    lightboxImg?.let { (bmp, url) ->
        DocImageLightbox(
            bitmap = bmp,
            url = url,
            onDismiss = { lightboxImg = null },
        )
    }

    // 作者个人主页弹窗（查看简介、统计数据、关注/取关与 TA 已发布的全部公开文章）
    if (showAuthorProfile) {
        val a = author
        if (a != null) {
            var authorArticles by remember(a.id) { mutableStateOf<List<DocSummary>>(emptyList()) }
            var loadingArticles by remember(a.id) { mutableStateOf(true) }
            LaunchedEffect(a.id) {
                loadingArticles = true
                authorArticles = runCatching { api.userPublishedArticles(token, a.id, size = 20) }
                    .onFailure { it.rethrowCancel() }
                    .getOrDefault(emptyList())
                loadingArticles = false
            }
            KbDialog(
                onDismissRequest = { showAuthorProfile = false },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(KbIconGradient(KbTileBlue.first, KbTileBlue.second)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(a.displayName.ifBlank { "?" }.take(1), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(a.displayName.ifBlank { "作者" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                if (!a.displayBadge.isNullOrBlank()) {
                                    TagChip(a.displayBadge, Color(0xFFFEF3C7), Color(0xFFB45309))
                                }
                            }
                            if (a.bio.isNotBlank()) {
                                Text(a.bio, fontSize = 11.5.sp, color = KbTextSub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        KbGhostAction(if (following) "已关注" else "+ 关注") { toggleFollow() }
                    }
                },
                text = {
                    Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFF8FAFC))
                                .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            listOf(
                                "原创文章" to "${a.original}",
                                "获得点赞" to "${a.likes}",
                                "粉丝数量" to "${a.fans}",
                                "成长积分" to "${a.points}",
                            ).forEach { (lb, v) ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(v, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
                                    Text(lb, fontSize = 11.sp, color = KbTextSub)
                                }
                            }
                        }
                        Text("TA 发布的文章", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        when {
                            loadingArticles -> KbSkeletonList(rows = 3)
                            authorArticles.isEmpty() -> Box(
                                Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text("暂无公开文章", fontSize = 12.sp, color = KbTextSub) }
                            else -> LazyColumn(
                                Modifier.fillMaxWidth().heightIn(max = 280.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(authorArticles, key = { it.id }) { item ->
                                    KbSelectCard(
                                        selected = item.id == doc.id,
                                        onClick = {
                                            showAuthorProfile = false
                                            if (item.id != doc.id) onOpenDoc(item.id)
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                                    ) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    item.title.ifBlank { "未命名" },
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = KbTextMain,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    listOfNotNull(
                                                        item.category?.takeIf { it.isNotBlank() },
                                                        item.updatedAt.replace('T', ' ').take(16).takeIf { it.isNotBlank() },
                                                        "${item.views} 浏览",
                                                    ).joinToString(" · "),
                                                    fontSize = 11.sp,
                                                    color = KbTextSub,
                                                )
                                            }
                                            if (item.id == doc.id) {
                                                KbTag("当前阅读", KbTone.Primary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAuthorProfile = false }) { Text("关闭", fontSize = 12.sp) }
                },
            )
        }
    }

    // 评论插入链接对话框
    if (showLinkDlg) {
        KbDialog(
            onDismissRequest = { showLinkDlg = false },
            title = { Text("插入链接", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = linkUrlInput,
                        onValueChange = { linkUrlInput = it },
                        label = { Text("链接地址（https://…）", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = linkLabelInput,
                        onValueChange = { linkLabelInput = it },
                        label = { Text("显示文字（选填，留空则显示链接本身）", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = linkUrlInput.isNotBlank(),
                    onClick = {
                        val rawUrl = linkUrlInput.trim()
                        val safeUrl = if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) rawUrl else "https://$rawUrl"
                        val label = linkLabelInput.trim().ifBlank { safeUrl }
                        val md = "[$label]($safeUrl)"
                        commentText = if (commentText.isBlank()) md else "${commentText.trimEnd()} $md "
                        showLinkDlg = false
                        runCatching { commentFocus.requestFocus() }
                    },
                ) { Text("插入", fontSize = 12.5.sp) }
            },
            dismissButton = { TextButton(onClick = { showLinkDlg = false }) { Text("取消", fontSize = 12.5.sp) } },
        )
    }

    // 举报他人评论（原因必填；后端 10 分钟内同一对象只收录一次）
    reportTarget?.let { rc ->
        val reasons = listOf("垃圾广告", "辱骂攻击", "违法违规", "侵权内容", "虚假信息", "其它")
        KbDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text("举报评论", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(
                        "「${rc.content.take(24)}」",
                        fontSize = 12.sp, color = KbTextSub, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    for (r in reasons) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { reportReason = r }
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (reportReason == r) "● " else "○ ",
                                fontSize = 12.sp,
                                color = if (reportReason == r) KbPrimary else KbTextSub,
                            )
                            Text(r, fontSize = 12.5.sp, color = KbTextMain)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = reportDetail,
                        onValueChange = { reportDetail = it },
                        label = { Text("补充说明（选填）", fontSize = 11.5.sp) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = rc.id
                    reportTarget = null
                    scope.launch {
                        runCatching { api.reportContent(token, "COMMENT", id, reportReason, reportDetail) }
                            .onSuccess { toast = "举报已提交，管理员会尽快处理" }
                            .onFailure { toast = it.message ?: "举报失败" }
                    }
                }) { Text("提交举报", fontSize = 12.5.sp) }
            },
            dismissButton = { TextButton(onClick = { reportTarget = null }) { Text("取消", fontSize = 12.5.sp) } },
        )
    }

    // 举报整篇文章（targetType=POST）
    if (reportDoc) {
        val reasons = listOf("垃圾广告", "辱骂攻击", "违法违规", "侵权内容", "虚假信息", "其它")
        KbDialog(
            onDismissRequest = { reportDoc = false },
            title = { Text("举报文章", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(
                        "「${doc.title.take(30)}」",
                        fontSize = 12.sp, color = KbTextSub, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    for (r in reasons) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { reportReason = r }
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (reportReason == r) "● " else "○ ",
                                fontSize = 12.sp,
                                color = if (reportReason == r) KbPrimary else KbTextSub,
                            )
                            Text(r, fontSize = 12.5.sp, color = KbTextMain)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = reportDetail,
                        onValueChange = { reportDetail = it },
                        label = { Text("补充说明（选填）", fontSize = 11.5.sp) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    reportDoc = false
                    scope.launch {
                        runCatching { api.reportContent(token, "POST", doc.id, reportReason, reportDetail) }
                            .onSuccess { toast = "举报已提交，管理员会尽快处理" }
                            .onFailure { toast = it.message ?: "举报失败" }
                    }
                }) { Text("提交举报", fontSize = 12.5.sp) }
            },
            dismissButton = { TextButton(onClick = { reportDoc = false }) { Text("取消", fontSize = 12.5.sp) } },
        )
    }
}

private val ReaderErrRed = Color(0xFFDC2626)

/** 评论区头部在 LazyColumn 里的稳定索引：0=文章头部 item，之后是 blocks（或空正文占位） */
private fun commentHeaderIndex(blockCount: Int): Int = 1 + maxOf(blockCount, 1)

// ---------- 左侧操作栏 ----------

@Composable
private fun ActionRail(
    liked: Boolean,
    likeCount: Int,
    favorited: Boolean,
    commentCount: Int,
    subscribed: Boolean,
    subCount: Long,
    exporting: Boolean,
    showTop: Boolean,
    onLike: () -> Unit,
    onFav: () -> Unit,
    onSubscribe: () -> Unit,
    onExport: () -> Unit,
    onComment: () -> Unit,
    onReport: () -> Unit,
    onTop: () -> Unit,
) {
    Column(
        Modifier
            .width(66.dp)
            .padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RailBtn(
            icon = RailIcon.LIKE,
            label = if (liked) "已赞" else "点赞",
            count = likeCount,
            active = liked,
            activeColor = Color(0xFFEF4444),
            onClick = onLike,
        )
        RailBtn(
            icon = RailIcon.FAV,
            label = if (favorited) "已藏" else "收藏",
            count = null,
            active = favorited,
            activeColor = Color(0xFFF59E0B),
            onClick = onFav,
        )
        RailBtn(icon = RailIcon.COMMENT, label = "评论", count = commentCount, active = false, activeColor = KbPrimary, onClick = onComment)
        RailBtn(
            icon = if (subscribed) RailIcon.BELL else RailIcon.BELL_OFF,
            label = if (subscribed) "已订阅" else "订阅",
            count = subCount.toInt(),
            active = subscribed,
            activeColor = KbPrimary,
            onClick = onSubscribe,
        )
        RailBtn(
            icon = RailIcon.EXPORT,
            label = if (exporting) "导出中" else "导出",
            count = null,
            active = false,
            activeColor = Color(0xFF0EA5E9),
            onClick = onExport,
        )
        // 举报这篇文章（POST /api/reports，targetType=POST；管理员可在举报处理里下架）
        RailBtn(icon = RailIcon.FLAG, label = "举报", count = null, active = false, activeColor = KbTextSub, onClick = onReport)
        if (showTop) {
            RailBtn(icon = RailIcon.TOP, label = "顶部", count = null, active = false, activeColor = KbTextSub, onClick = onTop)
        }
    }
}

@Composable
private fun RailBtn(
    icon: RailIcon,
    label: String,
    count: Int?,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(
        Modifier
            .width(58.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    active -> activeColor.copy(alpha = 0.08f)
                    hovered -> KbHoverBg
                    else -> Color.White
                }
            )
            .border(
                1.dp,
                when {
                    active -> activeColor.copy(alpha = 0.45f)
                    hovered -> KbCardBorderHover
                    else -> KbBorder
                },
                RoundedCornerShape(12.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RailVectorIcon(
            icon = icon,
            tint = if (active) activeColor else if (hovered) KbPrimary else Color(0xFF475569),
            filled = active && (icon == RailIcon.LIKE || icon == RailIcon.FAV || icon == RailIcon.HEART),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = 11.sp,
            color = if (active) activeColor else if (hovered) KbPrimary else Color(0xFF475569),
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (count != null) {
            Text(
                count.toString(),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) activeColor else KbTextMain,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

// ---------- 文章头部 ----------

@Composable
private fun ArticleHeader(
    doc: DocDetail,
    crumbs: List<CrumbItem>,
    canEdit: Boolean,
    author: AuthorCard?,
    following: Boolean,
    onFollow: () -> Unit,
    onOpenAuthorProfile: () -> Unit = {},
    onOpenDoc: (Long) -> Unit,
    onEdit: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (crumbs.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                crumbs.forEachIndexed { i, c ->
                    val isCur = c.id == doc.id
                    Text(
                        c.title.ifBlank { "未命名" } + if (i < crumbs.lastIndex) "  /" else "",
                        fontSize = 12.5.sp,
                        color = if (isCur) KbTextMain else DocLink,
                        fontWeight = if (isCur) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 220.dp)
                            .let { if (!isCur) it.pointerHoverIcon(PointerIcon.Hand) else it }
                            .clickable(enabled = !isCur) { onOpenDoc(c.id) }
                            .padding(horizontal = 3.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        Text(
            doc.title.ifBlank { "（无标题）" },
            fontSize = 24.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            color = DocHeadInk,
        )
        Spacer(Modifier.height(10.dp))

        // 元信息分两行：分类/标签数量不定，单独成行，避免把作者/时间/浏览挤到窗口外
        Column(Modifier.fillMaxWidth()) {
            val cat = doc.category
            val tags = splitTags(doc.tags)
            if (!cat.isNullOrBlank() || tags.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!cat.isNullOrBlank()) TagChip(cat, Color(0xFFEEF2FF), KbPrimary)
                    for (t in tags) TagChip(t, Color(0xFFF3F4F6), Color(0xFF4B5563))
                }
                Spacer(Modifier.height(6.dp))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val owner = doc.ownerName
                if (!owner.isNullOrBlank()) {
                    Text(owner, fontSize = 12.sp, color = DocSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "更新于 ${fmtDocTime(doc.updatedAt)}",
                    fontSize = 12.sp,
                    color = DocSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RailVectorIcon(
                        icon = RailIcon.EYE,
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("${doc.views}", fontSize = 12.sp, color = Color(0xFF94A3B8))
                }
                Spacer(Modifier.weight(1f))
                val st = doc.status
                if (st != null && st != "PUBLISHED") {
                    val (label, c) = when (st) {
                        "PENDING_REVIEW" -> "待审核" to Color(0xFFF59E0B)
                        "DRAFT" -> "草稿" to Color(0xFF64748B)
                        else -> "已下架" to Color(0xFFEF4444)
                    }
                    TagChip(label, c.copy(alpha = 0.12f), c)
                }
            }
        }

        // 作者卡片（可选：/api/users/{id}/card 取不到就不显示）：头像首字 + 昵称/徽章 + 数据 + 关注
        val a = author
        if (a != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFF8FAFC))
                    .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(onClick = onOpenAuthorProfile)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(KbIconGradient(KbTileBlue.first, KbTileBlue.second)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            a.displayName.ifBlank { "?" }.take(1),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                a.displayName.ifBlank { "匿名作者" },
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = KbTextMain,
                            )
                            val badge = a.displayBadge
                            if (!badge.isNullOrBlank()) {
                                Spacer(Modifier.width(6.dp))
                                TagChip(badge, Color(0xFFFEF3C7), Color(0xFFB45309))
                            }
                            if (a.codingAge > 0) {
                                Spacer(Modifier.width(6.dp))
                                Text("${a.codingAge} 年", fontSize = 10.5.sp, color = KbTextSub)
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("主页 ›", fontSize = 10.5.sp, color = KbPrimary)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            listOf(
                                "原创 ${a.original}",
                                "获赞 ${a.likes}",
                                "粉丝 ${a.fans}",
                                "积分 ${a.points}",
                            ).joinToString(" · "),
                            fontSize = 10.5.sp,
                            color = KbTextSub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                val followHover = remember { MutableInteractionSource() }
                val isFollowHover by followHover.collectIsHoveredAsState()
                Text(
                    if (following) "已关注" else "+ 关注",
                    fontSize = 11.5.sp,
                    color = if (following) KbTextSub else KbPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                isFollowHover && following -> KbHoverBg
                                isFollowHover -> KbAccentSoft
                                else -> Color.Transparent
                            }
                        )
                        .border(1.dp, if (following) KbBorder else KbPrimary.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .hoverable(followHover)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(onClick = onFollow)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        // 工具条：编辑（仅管理员/作者，权限来自 /api/auth/me；Web 端 PostDetail 同口径）
        if (canEdit) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiniAction("编辑", onEdit)
                Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.HorizontalDivider(color = KbBorder)
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun TagChip(text: String, bg: Color, fg: Color) {
    Text(
        text,
        fontSize = 11.sp,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 140.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun MiniAction(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        label,
        fontSize = 12.sp,
        color = if (hovered) KbPrimary else KbTextMain,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (hovered) KbAccentSoft else Color(0xFFF5F6F8))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

// ---------- 相关阅读 ----------

@Composable
private fun RelatedDocs(items: List<DocSummary>, onOpenDoc: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text("相关阅读", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
        Spacer(Modifier.height(4.dp))
        items.forEach { d ->
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (hovered) KbHoverBg else Color.Transparent)
                    .hoverable(interaction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onOpenDoc(d.id) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("·", fontSize = 12.sp, color = KbPrimary)
                Spacer(Modifier.width(6.dp))
                Text(
                    d.title.ifBlank { "（无标题）" },
                    fontSize = 12.sp,
                    color = DocLink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (d.views > 0) {
                    Text("${d.views} 浏览", fontSize = 10.5.sp, color = KbTextSub)
                }
            }
        }
    }
}

// ---------- 目录 ----------

@Composable
private fun TocPane(
    toc: List<TocEntry>,
    open: Boolean,
    onToggle: () -> Unit,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onToggle).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("目录", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
            Spacer(Modifier.weight(1f))
            Text(if (open) "▾" else "▸", fontSize = 11.sp, color = KbTextSub)
        }
        androidx.compose.material3.HorizontalDivider(color = KbBorder)
        if (open) {
            LazyColumn(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                itemsIndexed(toc, key = { i, e -> "$i-${e.text}" }) { _, e ->
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    Text(
                        e.text,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = if (hovered) KbPrimary else KbTextSub,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp * (e.level - 1), top = 5.dp, bottom = 5.dp, end = 4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (hovered) KbHoverBg else Color.Transparent)
                            .hoverable(interaction)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onPick(e.blockIndex) }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }

}

// ---------- 评论行 ----------

@Composable
private fun CommentRow(
    c: CommentItem,
    server: String,
    isReply: Boolean,
    parentName: String?,
    liked: Boolean,
    mine: Boolean,
    confirming: Boolean,
    onReply: () -> Unit,
    onLike: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit = {},
    onPoke: () -> Unit = {},
    onImageClick: ((ImageBitmap, String) -> Unit)? = null,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(c.id, c.content) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = if (isReply) 34.dp else 0.dp, top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 头像：昵称首字（Web 端有真头像，桌面端取首字足够辨识）
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(if (isReply) Color(0xFFE5E7EB) else KbSidebarSelected),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                (c.displayName?.ifBlank { null } ?: c.username).take(1).ifBlank { "?" },
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (isReply) KbTextSub else KbPrimary,
            )
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    c.displayName?.takeIf { it.isNotBlank() } ?: c.username.ifBlank { "匿名" },
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                )
                if (isReply && !parentName.isNullOrBlank()) {
                    Text("回复 @$parentName", fontSize = 11.sp, color = DocLink)
                }
                Text(fmtDocTime(c.createdAt), fontSize = 11.sp, color = KbTextSub)
                Spacer(Modifier.weight(1f))
                // 评论正文是净化过的 HTML（可能带表情图片/粗体/链接），复用正文渲染器
                // 操作：复制 / 拍一拍 / 回复 / 赞 / 删除（自己的）或举报
                Text(
                    if (copied) "已复制" else "复制",
                    fontSize = 11.5.sp,
                    color = if (copied) KbPrimary else KbTextSub,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable {
                            clipboard.setText(AnnotatedString(stripCommentHtml(c.content)))
                            copied = true
                        }
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
                if (!mine && c.username.isNotBlank()) {
                    Text(
                        "拍一拍",
                        fontSize = 11.5.sp,
                        color = KbTextSub,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(onClick = onPoke)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                Text(
                    "回复",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onReply).padding(horizontal = 5.dp, vertical = 2.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onLike).padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    RailVectorIcon(
                        icon = RailIcon.HEART,
                        tint = if (liked) Color(0xFFEF4444) else KbTextSub,
                        filled = liked,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        c.likes.toString(),
                        fontSize = 11.5.sp,
                        color = if (liked) Color(0xFFEF4444) else KbTextSub,
                    )
                }
                if (mine) {
                    Text(
                        if (confirming) "确认删除?" else "删除",
                        fontSize = 11.5.sp,
                        color = if (confirming) ReaderErrRed else KbTextSub,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onDelete).padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                } else {
                    // 别人的评论给「举报」（POST /api/reports targetType=COMMENT）
                    Text(
                        "举报",
                        fontSize = 11.5.sp,
                        color = KbTextSub,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onReport).padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            val parts = remember(c.content) { DocHtml.parse(c.content) }
            if (parts.isEmpty()) {
                SelectionContainer {
                    Text(c.content, fontSize = 12.5.sp, lineHeight = 19.sp, color = Color(0xFF374151))
                }
            } else {
                SelectionContainer {
                    Column {
                        for (b in parts) DocBlockView(b, server = server, Modifier.fillMaxWidth(), onImageClick = onImageClick)
                    }
                }
            }
        }
    }
}

// ---------- 评论互动工具栏与大图预览灯箱 ----------

private val POKE_TEMPLATES = listOf(
    "拍了拍 {target} 的肩膀",
    "轻轻拍了拍 {target} 并递上一杯咖啡",
    "戳了戳 {target} 表示赞同",
    "拍了拍 {target}：这篇写得很赞！",
)

private val COMMENT_KAOMOJI = listOf(
    "(￣▽￣)ノ", "(๑•̀ㅂ•́)و✧", "(ง •̀_•́)ง", "ヾ(≧▽≦*)o",
    "(｡･ω･｡)ﾉ♡", "(つд⊂)", "(⊙_⊙)?", "(*/ω＼*)",
    "(*^▽^*)", "(￣ω￣;)", "٩(๑òωó๑)۶", "( ´∀`)σ",
    "（づ￣3￣）づ", "(╯°□°）╯︵ ┻━┻", "┬─┬ノ( º _ ºノ)", "(o´▽`o)ﾉ",
    "(๑´ڡ`๑)", "(=^･ω･^=)",
)

private val COMMENT_EMOJIS = listOf(
    "👍", "👏", "❤️", "🎉", "🔥", "💡", "✨", "✅",
    "😄", "😊", "🤔", "😮", "😂", "🙏", "💪", "🚀",
    "📌", "📝", "☕", "🌟", "💯", "👀", "🤝", "🎯",
)

@Composable
private fun CommentToolChip(label: String, active: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(
                when {
                    active -> KbSidebarSelected
                    hovered -> Color(0xFFF3F4F6)
                    else -> Color(0xFFF9FAFB)
                }
            )
            .border(
                0.8.dp,
                if (active) KbPrimary.copy(alpha = 0.55f) else KbBorder,
                RoundedCornerShape(7.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            color = if (active) KbPrimary else KbTextMain,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentEmojiTray(tab: Int, onTab: (Int) -> Unit, onPick: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFFAFBFD))
            .border(0.8.dp, KbBorder, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((idx, title) in listOf(0 to "颜文字", 1 to "常用表情")) {
                val sel = tab == idx
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sel) KbSidebarSelected else Color.Transparent)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onTab(idx) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        title,
                        fontSize = 11.5.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) KbPrimary else KbTextSub,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text("点击直接插入评论框", fontSize = 10.5.sp, color = KbTextSub)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val items = if (tab == 0) COMMENT_KAOMOJI else COMMENT_EMOJIS
            for (item in items) {
                val itInt = remember { MutableInteractionSource() }
                val hov by itInt.collectIsHoveredAsState()
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (hov) KbSidebarSelected else Color.White)
                        .border(0.6.dp, if (hov) KbPrimary.copy(alpha = 0.45f) else KbBorder, RoundedCornerShape(6.dp))
                        .hoverable(itInt)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onPick(item) }
                        .padding(horizontal = if (tab == 0) 8.dp else 9.dp, vertical = 4.dp),
                ) {
                    Text(item, fontSize = if (tab == 0) 11.5.sp else 14.sp, color = KbTextMain)
                }
            }
        }
    }
}

/** 将评论中 `[label](https://...)` 安全转为 HTML <a> 标签，其余字符做 HTML 转义避免 XSS。 */
private fun formatCommentHtml(raw: String): String {
    val mdLink = Regex("""\[([^\]]+)\]\((https?://[^)\s]+)\)""")
    if (!mdLink.containsMatchIn(raw)) return raw
    fun esc(s: String) = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
    val sb = StringBuilder()
    var last = 0
    for (m in mdLink.findAll(raw)) {
        if (m.range.first > last) sb.append(esc(raw.substring(last, m.range.first)))
        val label = esc(m.groupValues[1])
        val href = esc(m.groupValues[2])
        sb.append("""<a href="$href" target="_blank" rel="noopener noreferrer">$label</a>""")
        last = m.range.last + 1
    }
    if (last < raw.length) sb.append(esc(raw.substring(last)))
    return sb.toString().replace("\n", "<br>")
}

/** 提取评论纯文本用于一键复制。 */
private fun stripCommentHtml(html: String): String = html
    .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    .replace(Regex("</(p|div|li)>", RegexOption.IGNORE_CASE), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace(Regex("\\n{3,}"), "\n\n")
    .trim()

// ---------- 小工具 ----------

/** 标签拆分：后端 tags 字段为逗号/空格分隔的自由文本 */
private fun splitTags(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(Regex("[,，、;；\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }.take(6)
}

/** "2026-11-13T12:34:56" → "2026-11-13 12:34"（缺省显示 —） */
private fun fmtDocTime(raw: String?): String {
    if (raw.isNullOrBlank()) return "—"
    return raw.replace('T', ' ').take(16)
}


// ---------- 自绘矢量图标（替代 emoji：无 emoji 字体的 Linux/Windows 系统不再显示 □ 豆腐块） ----------

private enum class RailIcon { LIKE, FAV, COMMENT, BELL, BELL_OFF, EXPORT, FLAG, TOP, EYE, HEART }

/** 在 24×24 坐标系下描边/填充绘制，等比缩放到指定尺寸（与 LoginScreen.FieldGlyph 同思路，免引 material-icons） */
@Composable
private fun RailVectorIcon(icon: RailIcon, tint: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Canvas(modifier) {
        val k = minOf(size.width, size.height) / 24f
        val stroke = Stroke(width = 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        withTransform({
            scale(k, k, pivot = Offset.Zero)
        }) {
            when (icon) {
                RailIcon.LIKE -> {
                    drawRoundRect(tint, topLeft = Offset(3f, 10f), size = Size(4.2f, 10f), cornerRadius = CornerRadius(1.2f, 1.2f), style = stroke)
                    val p = Path().apply {
                        moveTo(9.2f, 19.8f)
                        lineTo(16.8f, 19.8f)
                        cubicTo(18f, 19.8f, 18.8f, 19.1f, 19.1f, 18f)
                        lineTo(20.6f, 12.4f)
                        cubicTo(20.9f, 11.1f, 20f, 10f, 18.7f, 10f)
                        lineTo(14.3f, 10f)
                        lineTo(15.1f, 5.8f)
                        cubicTo(15.4f, 4.3f, 14.4f, 3.1f, 12.9f, 3.1f)
                        lineTo(12.2f, 3.1f)
                        lineTo(9.2f, 8.8f)
                        close()
                    }
                    if (filled) drawPath(p, tint, style = Fill) else drawPath(p, tint, style = stroke)
                }
                RailIcon.FAV -> {
                    val p = Path()
                    for (i in 0 until 10) {
                        val r = if (i % 2 == 0) 9.2f else 3.8f
                        val a = Math.toRadians((-90 + i * 36).toDouble())
                        val x = (12f + r * kotlin.math.cos(a)).toFloat()
                        val y = (12.6f + r * kotlin.math.sin(a)).toFloat()
                        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    p.close()
                    if (filled) drawPath(p, tint, style = Fill) else drawPath(p, tint, style = stroke)
                }
                RailIcon.COMMENT -> {
                    val p = Path().apply {
                        moveTo(6.5f, 4f)
                        lineTo(17.5f, 4f)
                        cubicTo(19.4f, 4f, 21f, 5.6f, 21f, 7.5f)
                        lineTo(21f, 14f)
                        cubicTo(21f, 15.9f, 19.4f, 17.5f, 17.5f, 17.5f)
                        lineTo(11.2f, 17.5f)
                        lineTo(6.2f, 20.8f)
                        lineTo(6.8f, 17.5f)
                        cubicTo(4.6f, 17.2f, 3f, 15.9f, 3f, 14f)
                        lineTo(3f, 7.5f)
                        cubicTo(3f, 5.6f, 4.6f, 4f, 6.5f, 4f)
                        close()
                    }
                    drawPath(p, tint, style = stroke)
                }
                RailIcon.BELL, RailIcon.BELL_OFF -> {
                    val p = Path().apply {
                        moveTo(12f, 3.2f)
                        cubicTo(7.8f, 3.2f, 6f, 6f, 6f, 10f)
                        lineTo(6f, 14.3f)
                        lineTo(3.9f, 17f)
                        cubicTo(3.4f, 17.7f, 3.9f, 18.4f, 4.8f, 18.4f)
                        lineTo(19.2f, 18.4f)
                        cubicTo(20.1f, 18.4f, 20.6f, 17.7f, 20.1f, 17f)
                        lineTo(18f, 14.3f)
                        lineTo(18f, 10f)
                        cubicTo(18f, 6f, 16.2f, 3.2f, 12f, 3.2f)
                        close()
                    }
                    drawPath(p, tint, style = stroke)
                    val clapper = Path().apply {
                        moveTo(9.8f, 19.8f)
                        quadraticBezierTo(12f, 22.4f, 14.2f, 19.8f)
                    }
                    drawPath(clapper, tint, style = stroke)
                    if (icon == RailIcon.BELL_OFF) {
                        drawLine(tint, Offset(4.5f, 4.5f), Offset(19.5f, 19.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                    }
                }
                RailIcon.EXPORT -> {
                    drawLine(tint, Offset(12f, 3.8f), Offset(12f, 15.2f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    drawLine(tint, Offset(7.5f, 10.8f), Offset(12f, 15.3f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    drawLine(tint, Offset(16.5f, 10.8f), Offset(12f, 15.3f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    val tray = Path().apply {
                        moveTo(4.5f, 14.5f)
                        lineTo(4.5f, 18.5f)
                        cubicTo(4.5f, 19.6f, 5.4f, 20.5f, 6.5f, 20.5f)
                        lineTo(17.5f, 20.5f)
                        cubicTo(18.6f, 20.5f, 19.5f, 19.6f, 19.5f, 18.5f)
                        lineTo(19.5f, 14.5f)
                    }
                    drawPath(tray, tint, style = stroke)
                }
                RailIcon.FLAG -> {
                    drawLine(tint, Offset(5.5f, 3.2f), Offset(5.5f, 20.8f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    val cloth = Path().apply {
                        moveTo(5.5f, 4.5f)
                        cubicTo(8.2f, 2.6f, 10.8f, 4.6f, 13.4f, 4f)
                        cubicTo(15.8f, 3.5f, 17.6f, 4f, 19f, 4.6f)
                        lineTo(19f, 12.2f)
                        cubicTo(16.4f, 10.8f, 13.2f, 12.8f, 10.2f, 11.8f)
                        lineTo(5.5f, 12f)
                        close()
                    }
                    drawPath(cloth, tint, style = stroke)
                }
                RailIcon.TOP -> {
                    drawLine(tint, Offset(5f, 4.2f), Offset(19f, 4.2f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    drawLine(tint, Offset(12f, 8f), Offset(12f, 20f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    drawLine(tint, Offset(7.5f, 12.2f), Offset(12f, 7.7f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    drawLine(tint, Offset(16.5f, 12.2f), Offset(12f, 7.7f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                }
                RailIcon.EYE -> {
                    val p = Path().apply {
                        moveTo(2.5f, 12f)
                        cubicTo(5.2f, 7f, 8.6f, 5.4f, 12f, 5.4f)
                        cubicTo(15.4f, 5.4f, 18.8f, 7f, 21.5f, 12f)
                        cubicTo(18.8f, 17f, 15.4f, 18.6f, 12f, 18.6f)
                        cubicTo(8.6f, 18.6f, 5.2f, 17f, 2.5f, 12f)
                        close()
                    }
                    drawPath(p, tint, style = stroke)
                    drawCircle(tint, radius = 2.9f, center = Offset(12f, 12f), style = stroke)
                }
                RailIcon.HEART -> {
                    val p = Path().apply {
                        moveTo(12f, 20.2f)
                        cubicTo(11.5f, 20.2f, 11.1f, 20f, 10.8f, 19.7f)
                        cubicTo(6f, 15.6f, 3f, 12.8f, 3f, 9.2f)
                        cubicTo(3f, 6.1f, 5.4f, 4f, 8f, 4f)
                        cubicTo(9.7f, 4f, 11.2f, 4.8f, 12f, 6f)
                        cubicTo(12.8f, 4.8f, 14.3f, 4f, 16f, 4f)
                        cubicTo(18.6f, 4f, 21f, 6.1f, 21f, 9.2f)
                        cubicTo(21f, 12.8f, 18f, 15.6f, 13.2f, 19.7f)
                        cubicTo(12.9f, 20f, 12.5f, 20.2f, 12f, 20.2f)
                        close()
                    }
                    if (filled) drawPath(p, tint, style = Fill) else drawPath(p, tint, style = stroke)
                }
            }
        }
    }
}
