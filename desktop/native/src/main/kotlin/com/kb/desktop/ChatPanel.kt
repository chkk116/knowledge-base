package com.kb.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.rememberScrollbarAdapter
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.LocalAwtWindow
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.FileDialog
import java.awt.Frame
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.util.Base64
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull


/** 侧栏高亮底/内容面板等常量来自 Theme.kt；这里是聊天面板局部色。 */
private val ChatRailBg = Color(0xFFFAFBFC)
private val ChatCodeBg = Color(0xFFF5F6F8)
private val ChatLinkBlue = Color(0xFF3B6FF6)
private val ChatChipBg = Color(0xFFF3F6FD)
private val ChatReasonBg = Color(0xFFF8F9FB)
private val ChatErrRed = Color(0xFFDC2626)

/** 一条渲染中的消息：流式期间 content/reasoning 递增，结束后补 sources/qaId/elapsedMs。 */
private data class ChatMsg(
    val role: String,
    val content: String = "",
    val mode: String = "kb",
    val sources: List<AiSource> = emptyList(),
    val reasoning: String = "",
    val streaming: Boolean = false,
    val qaId: Long? = null,
    val fbRating: Int = 0,   // 1=赞 -1=踩 0=无（仅本会话新产生的回答可评价，历史消息没有 qaId）
    val images: List<String> = emptyList(),   // 用户随问附带的图片 dataURL（仅当次可见，后端不落历史）
    val steps: List<String> = emptyList(),    // Agent 模式：已执行步骤（仅本地展示，不进后端）
    val startedAtMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val modelName: String = "",
    val stopped: Boolean = false,
)

/** 一条待发送的图片附件（本地已压缩成 dataURL）。 */
private data class Att(val name: String, val dataUrl: String)

/**
 * AI 问答面板：左侧会话列表 + 右侧流式对话。
 * 口径与 Web 端 AiChat.vue / api/ai.js 一致：POST /api/ai/ask/stream 逐段读
 * {"delta"}/{"reasoning"}，done 事件带 qaId/sources/conversationId；用户「停止」断开连接、
 * 已生成内容保留；当前会话为空时先建会话（标题取问题前 24 字）再提问。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ChatPanel(session: Session, onOpenDoc: (Long) -> Unit) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var convs by remember { mutableStateOf<List<AiConversationItem>>(emptyList()) }
    var convLoading by remember { mutableStateOf(true) }
    var convError by remember { mutableStateOf<String?>(null) }
    var models by remember { mutableStateOf<List<AiModelOption>>(emptyList()) }
    var selModel by remember { mutableStateOf<AiModelOption?>(null) }
    var currentConv by remember { mutableStateOf<AiConversationItem?>(null) }
    var msgs by remember { mutableStateOf<List<ChatMsg>>(emptyList()) }
    var historyLoading by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("kb") }
    var input by remember { mutableStateOf("") }
    var streaming by remember { mutableStateOf(false) }
    var agentCancelled by remember { mutableStateOf(false) }
    var streamStopped by remember { mutableStateOf(false) }
    val streamHandle = remember { mutableStateOf<ChatStream?>(null) }
    var liveNowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(streaming) {
        if (streaming) {
            while (true) {
                liveNowMs = System.currentTimeMillis()
                delay(100)
            }
        }
    }
    // 会话重命名：rail 行内编辑
    var editingConvId by remember { mutableStateOf<Long?>(null) }
    var renameInput by remember { mutableStateOf("") }
    // 图片附件（vision）：本地压缩成 dataURL，随问发送
    var atts by remember { mutableStateOf<List<Att>>(emptyList()) }
    var attachError by remember { mutableStateOf<String?>(null) }
    var previewBmp by remember { mutableStateOf<ImageBitmap?>(null) }
    // Agent 问答落库失败提示（内容仍留在本机，只是没写进服务器会话）
    var saveError by remember { mutableStateOf<String?>(null) }

    // 面板销毁（切菜单/退出登录）时断开还在生成的连接，避免后台空转
    DisposableEffect(Unit) { onDispose { streamHandle.value?.abort() } }

    // 附件提示只在当前这次选择里有效：切到别的模式后红字还挂着会让人以为又出错了
    LaunchedEffect(mode) { attachError = null }

    val reloadConvs: () -> Unit = {
        scope.launch {
            convLoading = true
            try {
                convs = api.aiConversations(session.token)
                convError = null
            } catch (e: Exception) {
                e.rethrowCancel()
                convError = e.message ?: "加载失败"
            }
            convLoading = false
        }
    }

    // 切换服务器/账号：会话列表、当前会话与消息都属于上一个会话，先清掉再拉，
    // 避免旧会话 id 配新 token 继续提问/删除
    LaunchedEffect(session.server, session.token) {
        convs = emptyList()
        currentConv = null
        msgs = emptyList()
        models = emptyList()
        selModel = null
        editingConvId = null
        atts = emptyList()
        reloadConvs()
        // 模型列表失败不阻塞：下拉只显示「默认模型」
        try { models = api.aiModels(session.token) } catch (_: Exception) {}
    }

    val openConv: (AiConversationItem) -> Unit = { c ->
        if (!streaming) {
            currentConv = c
            msgs = emptyList()
            historyLoading = true
            scope.launch {
                try {
                    msgs = api.aiMessages(session.token, c.id).map { m ->
                        ChatMsg(role = m.role, content = m.content, mode = m.mode, sources = m.sources)
                    }
                } catch (e: Exception) {
                    e.rethrowCancel()
                    msgs = listOf(ChatMsg(role = "ai", content = "历史消息加载失败：${e.message ?: "网络错误"}"))
                }
                historyLoading = false
            }
        }
    }

    val deleteConv: (AiConversationItem) -> Unit = { c ->
        if (!streaming) {
            scope.launch {
                try {
                    api.aiDeleteConversation(session.token, c.id)
                    if (currentConv?.id == c.id) { currentConv = null; msgs = emptyList() }
                    convs = convs.filterNot { it.id == c.id }
                } catch (e: Exception) {
                    e.rethrowCancel()
                    convError = e.message ?: "删除失败"
                }
            }
        }
    }

    val newConv: () -> Unit = {
        if (!streaming) {
            scope.launch {
                try {
                    currentConv = api.aiCreateConversation(session.token, "新对话")
                    convs = api.aiConversations(session.token)
                    msgs = emptyList()
                } catch (e: Exception) {
                    e.rethrowCancel()
                    convError = e.message ?: "创建失败"
                }
            }
        }
    }

    val startRename: (AiConversationItem) -> Unit = { c ->
        editingConvId = c.id
        renameInput = c.title
    }

    val submitRename: () -> Unit = {
        val id = editingConvId
        if (id != null) {
            val t = renameInput.trim()
            editingConvId = null
            if (t.isNotEmpty()) {
                scope.launch {
                    try {
                        val c = api.aiRenameConversation(session.token, id, t)
                        convs = convs.map { if (it.id == id) c else it }
                        if (currentConv?.id == id) currentConv = c
                    } catch (e: Exception) {
                        e.rethrowCancel()
                        convError = e.message ?: "重命名失败"
                    }
                }
            }
        }
    }

    val cancelRename: () -> Unit = { editingConvId = null }

    // 赞/踩：1=赞 -1=踩 0=取消（与 Web 端同语义）；同一个键再点一次即取消，失败不回滚 UI
    val rateMsg: (ChatMsg, Int) -> Unit = { m, rating ->
        val qaId = m.qaId
        if (qaId != null) {
            val next = if (m.fbRating == rating) 0 else rating
            msgs = msgs.map { mm -> if (mm.role == "ai" && mm.qaId == m.qaId) mm.copy(fbRating = next) else mm }
            scope.launch {
                try {
                    api.aiFeedback(session.token, qaId, next)
                } catch (_: Exception) {
                    // 评价是轻量行为：失败不回滚，下次进会话以服务端为准（历史消息不带评价，可重新点）
                }
            }
        }
    }

    // 图片附件：原生文件对话框多选（Windows 不认 FilenameFilter，按可解码性过滤），本地压缩后入列
    // 注意：LocalAwtWindow.current 只能在组合期读，先捕获成普通变量再进点击回调
    val awtFrame = LocalAwtWindow.current as? Frame
    val pickImages: () -> Unit = {
        if (awtFrame != null) {
            val fd = FileDialog(awtFrame, "选择图片（最多 4 张）", FileDialog.LOAD)
            fd.isMultipleMode = true
            fd.isVisible = true   // 模态阻塞至用户确认/取消
            val files = fd.files
            attachError = when {
                files.isEmpty() -> null
                atts.size >= 4 -> "最多 4 张图片"
                else -> {
                    var skipped = 0
                    val picked = ArrayList<Att>()
                    for (f in files.take(4 - atts.size)) {
                        val du = compressImageFile(f.absolutePath)
                        if (du != null) picked.add(Att(f.name, du)) else skipped++
                    }
                    if (files.size > 4 - atts.size) skipped += files.size - (4 - atts.size)
                    atts = atts + picked
                    if (skipped > 0) "已忽略 $skipped 个无法识别的文件" else null
                }
            }
        }
    }

    // Agent 模式：ReAct 循环；步骤写进 reasoning 折叠区，最终答案写 content，来源汇总到 sources
    suspend fun runAgent(qText: String) {
        agentCancelled = false
        val startMs = System.currentTimeMillis()
        try {
            var conv = currentConv
            if (conv == null) {
                conv = api.aiCreateConversation(session.token, qText.take(24).ifBlank { "新对话" })
                currentConv = conv
                try { convs = api.aiConversations(session.token) } catch (_: Exception) {}
            }
            val convId = conv.id
            msgs = msgs + ChatMsg(role = "user", content = qText, mode = "agent")
            val aiIdx = msgs.size
            msgs = msgs + ChatMsg(role = "ai", mode = "agent", streaming = true, startedAtMs = startMs)

            val agent = DesktopAgent(
                api = api,
                token = session.token,
                server = session.server,
                ask = { api.aiAgentStep(session.token, it) },
                onStep = { step ->
                    if (!agentCancelled) {
                        msgs = msgs.mapIndexed { i, m ->
                            if (i == aiIdx) m.copy(steps = m.steps + step) else m
                        }
                    }
                },
                onOpenDoc = onOpenDoc,
                onOpenUrl = { url ->
                    // 共享文档画布在桌面端没有原生页，拉系统浏览器打开 Web 端编辑器
                    if (url.startsWith("https://", true) || url.startsWith("http://", true)) {
                        runCatching { java.awt.Desktop.getDesktop().browse(URI(url)) }
                    }
                },
                shouldStop = { agentCancelled },
            )
            val r = agent.run(qText)
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            msgs = msgs.mapIndexed { i, m ->
                if (i == aiIdx) m.copy(
                    streaming = false,
                    content = r.answer,
                    sources = r.sources,
                    elapsedMs = elapsed,
                    modelName = "Agent",
                    stopped = agentCancelled,
                ) else m
            }
            // 落库最终问答（不触发模型）：失败只提示，**不清**本地已展示的答案与当前会话，
            // 用户可继续阅读/复制，也可等网络恢复后重问一次（会再次保存）。
            try {
                api.aiAgentSave(session.token, convId, qText, r.answer)
                saveError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saveError = "本轮问答未保存到服务器（内容仍在本机）：${e.message ?: "网络错误"}"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val at = msgs.indexOfFirst { it.streaming }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (at >= 0) {
                msgs = msgs.mapIndexed { i, m ->
                    if (i == at) m.copy(
                        streaming = false,
                        content = "（出错：${e.message ?: "网络错误"}）",
                        elapsedMs = elapsed,
                        stopped = agentCancelled,
                    ) else m
                }
            } else {
                msgs = msgs + ChatMsg(role = "ai", mode = "agent", content = "（出错：${e.message ?: "网络错误"}）", elapsedMs = elapsed)
            }
        } finally {
            streaming = false
        }
    }

    val send: () -> Unit = send@ {
        val q = input.trim()
        // 纯图无文字时按 Web 端口径自动补提问语
        // Agent 模式是纯文本 ReAct 循环（后端 /ai/agent/step 只收 question），图片无处可去。
        // 之前在这里静默丢弃，用户以为发出去了；现在直接拦住并保留附件。
        if (mode == "agent" && atts.isNotEmpty()) {
            attachError = "Agent 模式暂不支持图片，切到「问答」再发（图片会保留）"
            return@send
        }
        val qText = q.ifBlank { if (atts.isNotEmpty()) "请识别并说明这些图片的内容" else "" }
        if (!streaming && qText.isNotEmpty()) {
            val images = atts.map { it.dataUrl }
            val sentAtts = atts
            val pickedModelName = selModel?.name.orEmpty()
            input = ""
            atts = emptyList()
            attachError = null
            saveError = null   // 新一轮提问：清掉上一轮「未保存」提示
            streamStopped = false
            streaming = true   // 先置位再起协程，双击不会发两问
            scope.launch {
                if (mode == "agent") {
                    runAgent(qText)
                    return@launch
                }
                val startMs = System.currentTimeMillis()
                try {
                    var conv = currentConv
                    if (conv == null) {
                        conv = api.aiCreateConversation(session.token, qText.take(24).ifBlank { "新对话" })
                        currentConv = conv
                        try { convs = api.aiConversations(session.token) } catch (_: Exception) {}
                    }
                    val convId = conv.id
                    msgs = msgs + ChatMsg(role = "user", content = q, mode = mode, images = images)
                    val aiIdx = msgs.size
                    msgs = msgs + ChatMsg(role = "ai", mode = mode, streaming = true, startedAtMs = startMs)

                    val handle = api.askStreamStart(
                        token = session.token,
                        question = qText,
                        conversationId = convId,
                        mode = mode,
                        modelId = selModel?.takeIf { it.scope == "system" }?.id,
                        userModelId = selModel?.takeIf { it.scope == "user" }?.id,
                        images = images,
                    )
                    streamHandle.value = handle

                    var result: AiAskResult? = null
                    var serverLatencyMs = 0L
                    var pendingEvent = "message"
                    val datas = ArrayList<String>()
                    fun dispatch() {
                        val json = datas.joinToString("\n")
                        val ev = pendingEvent
                        datas.clear()
                        pendingEvent = "message"
                        val payload = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return
                        when (ev) {
                            "done" -> {
                                serverLatencyMs = payload.jLong("latencyMs") ?: 0L
                                result = AiAskResult(
                                    conversationId = payload.jLong("conversationId") ?: 0L,
                                    title = payload.jStr("title").orEmpty(),
                                    answer = payload.jStr("answer").orEmpty(),
                                    qaId = payload.jLong("qaId"),
                                    sources = parseSourceList(payload["sources"]),
                                    modelName = payload.jStr("modelName"),
                                    reasoning = payload.jStr("reasoning"),
                                )
                            }
                            "error" -> throw ApiError(payload.jStr("error") ?: "AI 生成中断，请重试")
                            else -> {
                                val delta = payload.jStr("delta")
                                val rsn = payload.jStr("reasoning")
                                if (!delta.isNullOrEmpty() || !rsn.isNullOrEmpty()) {
                                    msgs = msgs.mapIndexed { i, m ->
                                        if (i == aiIdx) {
                                            m.copy(content = m.content + (delta ?: ""), reasoning = m.reasoning + (rsn ?: ""))
                                        } else m
                                    }
                                }
                            }
                        }
                    }
                    withContext(Dispatchers.IO) {
                        while (true) {
                            val line = handle.nextLine() ?: break
                            when {
                                line.startsWith("event:") -> pendingEvent = line.substring(6).trim()
                                line.startsWith("data:") -> datas.add(line.substring(5).trim())
                                line.isEmpty() && datas.isNotEmpty() -> dispatch()
                            }
                        }
                        if (datas.isNotEmpty()) dispatch()
                    }

                    val r = result
                    val finalElapsed = if (serverLatencyMs > 0L) serverLatencyMs
                        else (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    val resolvedModel = r?.modelName.orEmpty().ifBlank { pickedModelName }
                    msgs = msgs.mapIndexed { i, m ->
                        if (i == aiIdx) m.copy(
                            streaming = false,
                            content = if (m.content.isBlank() && r != null) r.answer else m.content,
                            sources = r?.sources ?: m.sources,
                            reasoning = r?.reasoning ?: m.reasoning,
                            qaId = r?.qaId ?: m.qaId,
                            elapsedMs = finalElapsed,
                            modelName = resolvedModel,
                            stopped = streamStopped,
                        ) else m
                    }
                    if (r != null && r.title.isNotBlank()) {
                        currentConv = currentConv?.copy(title = r.title)
                        convs = convs.map { if (it.id == r.conversationId) it.copy(title = r.title) else it }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 出错写进气泡，保留已生成内容（口径同 Web 端）
                    val at = msgs.indexOfFirst { it.streaming }
                    val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    if (at >= 0) {
                        val m = msgs[at]
                        val nextContent = if (streamStopped) {
                            m.content.ifBlank { "（已停止生成）" }
                        } else {
                            val prefix = if (m.content.isBlank()) "" else "${m.content}\n\n"
                            "$prefix（出错：${e.message ?: "网络错误"}）"
                        }
                        msgs = msgs.mapIndexed { i, mm ->
                            if (i == at) mm.copy(
                                streaming = false,
                                content = nextContent,
                                elapsedMs = elapsed,
                                modelName = pickedModelName,
                                stopped = streamStopped,
                            ) else mm
                        }
                    } else {
                        // 失败发生在追加 AI 气泡之前（例如新建会话就失败）：
                        // 补一条错误气泡并还原输入与附件，避免问题凭空消失、界面毫无提示
                        msgs = msgs + ChatMsg(role = "ai", content = "（出错：${e.message ?: "网络错误"}）", elapsedMs = elapsed)
                        input = q
                        atts = sentAtts
                    }
                } finally {
                    streaming = false
                    streamHandle.value?.close()
                    streamHandle.value = null
                }
            }
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(msgs.size) {
        if (msgs.isNotEmpty()) listState.scrollToItem(msgs.size - 1)
    }
    // 流式内容增长时贴底跟随（用户上翻则不打扰）；Agent 步骤增长同样跟随
    LaunchedEffect(
        msgs.lastOrNull()?.content?.length,
        msgs.lastOrNull()?.reasoning?.length,
        msgs.lastOrNull()?.steps?.size,
    ) {
        if (msgs.isNotEmpty()) {
            val near = (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= msgs.size - 2
            if (near) listState.scrollToItem(msgs.size - 1)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showRail = maxWidth >= 620.dp
        Row(Modifier.fillMaxSize()) {
            if (showRail) {
                ConvRail(
                    convs = convs,
                    loading = convLoading,
                    error = convError,
                    currentId = currentConv?.id,
                    onNew = newConv,
                    onOpen = openConv,
                    onDelete = deleteConv,
                    onRetry = reloadConvs,
                    editingId = editingConvId,
                    renameText = renameInput,
                    onRenameText = { renameInput = it },
                    onStartRename = startRename,
                    onSubmitRename = submitRename,
                    onCancelRename = cancelRename,
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModePills(mode) { mode = it }
                    Spacer(Modifier.weight(1f))
                    ModelMenu(selModel, models) { selModel = it }
                }
                HorizontalDivider()
                Box(Modifier.weight(1f)) {
                    when {
                        historyLoading -> ChatHint("加载中…")
                        msgs.isEmpty() && currentConv == null -> ChatEmpty(mode) { sug ->
                            input = sug
                            send()
                        }
                        msgs.isEmpty() -> ChatHint("还没有消息，开始提问吧")
                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(msgs) { _, m ->
                                    ChatMsgRow(
                                        m = m,
                                        liveNowMs = liveNowMs,
                                        onOpenDoc = onOpenDoc,
                                        rateMsg = rateMsg,
                                        onPreviewImg = { previewBmp = it },
                                    )
                                }
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(listState),
                                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 3.dp, top = 6.dp, bottom = 6.dp),
                                style = defaultScrollbarStyle().copy(
                                    thickness = 7.dp,
                                    unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.35f),
                                    hoverColor = Color(0xFF475569).copy(alpha = 0.65f),
                                ),
                            )
                        }
                    }
                }
                // 保存失败横幅：内容还在，只是没落库；点「知道了」收起
                if (saveError != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            saveError.orEmpty(),
                            fontSize = 11.sp,
                            color = ChatErrRed,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { saveError = null }) {
                            Text("知道了", fontSize = 11.sp, color = KbTextSub)
                        }
                    }
                }
                HorizontalDivider()
                // 附件条：已选图片缩略图 + 移除；选择失败原因（attachError）也在这行提示
                if (atts.isNotEmpty() || attachError != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (attachError != null) {
                            Text(attachError.orEmpty(), fontSize = 11.sp, color = ChatErrRed)
                        }
                        for (a in atts) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ChatChipBg)
                                    .border(1.dp, Color(0xFFE2E6EE), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 5.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AttThumb(a.dataUrl, 26.dp, onPreview = { previewBmp = it })
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    a.name,
                                    fontSize = 10.5.sp,
                                    color = KbTextMain,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 90.dp),
                                )
                                Text(
                                    " ✕",
                                    fontSize = 10.sp,
                                    color = KbTextSub,
                                    modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).clickable {
                                        val rest = atts.filterNot { it == a }
                                        atts = rest
                                        // 附件清空了，上一次的提示（如「已忽略 N 个」）也就没意义了
                                        if (rest.isEmpty()) attachError = null
                                    },
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f).onPreviewKeyEvent { e ->
                            val enter = e.key == Key.Enter || e.key == Key.NumPadEnter
                            // 与私信面板同口径：中文输入法合成时按回车只是确认候选词，不能当发送；
                            // 所以发送统一用 Ctrl/⌘ + Enter，普通 Enter 交给输入框换行
                            if (enter && (e.isCtrlPressed || e.isMetaPressed) && e.type == KeyEventType.KeyDown) {
                                send()
                                true
                            } else false
                        },
                        placeholder = {
                            Text(
                                when {
                                    atts.isNotEmpty() -> "输入问题（可留空，Ctrl/⌘+Enter 直接看图）"
                                    mode == "agent" -> "描述一个任务，Ctrl/⌘+Enter 发送，Enter 换行（Agent 会调用工具完成）"
                                    mode == "kb" -> "向知识库提问，Ctrl/⌘+Enter 发送（Enter 换行）"
                                    else -> "输入问题，Ctrl/⌘+Enter 发送（Enter 换行）"
                                },
                                fontSize = 12.sp,
                                color = KbTextSub,
                            )
                        },
                        trailingIcon = {
                            TextButton(
                                onClick = pickImages,
                                enabled = !streaming,
                                modifier = if (!streaming) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier,
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                KbPaperclipIcon(
                                    tint = if (streaming) KbTextSub.copy(alpha = 0.45f) else KbTextSub,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        minLines = 1,
                        maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KbPrimary,
                            unfocusedBorderColor = KbBorder,
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color(0xFFF9FAFB),
                        ),
                    )
                    if (streaming) {
                        Button(
                            onClick = { streamStopped = true; streamHandle.value?.abort(); agentCancelled = true },
                            modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand),
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF64748B), contentColor = Color.White),
                        ) { Text("停止", fontSize = 12.5.sp) }
                    } else {
                        val sendOk = input.isNotBlank() || atts.isNotEmpty()
                        Button(
                            onClick = send,
                            enabled = sendOk,
                            modifier = Modifier.height(48.dp).then(if (sendOk) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier),
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = KbPrimary,
                                contentColor = Color.White,
                                disabledContainerColor = Color(0xFFC7CBDA),
                                disabledContentColor = Color.White,
                            ),
                        ) { Text("发送", fontSize = 12.5.sp) }
                    }
                }
            }
        }
    }
    previewBmp?.let { bmp ->
        DocImageLightbox(bitmap = bmp, onDismiss = { previewBmp = null })
    }
}

@Composable
private fun ChatMsgRow(
    m: ChatMsg,
    liveNowMs: Long,
    onOpenDoc: (Long) -> Unit,
    rateMsg: (ChatMsg, Int) -> Unit,
    onPreviewImg: (ImageBitmap) -> Unit = {},
) {
    if (m.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(Modifier.widthIn(max = 460.dp), horizontalAlignment = Alignment.End) {
                if (m.images.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (du in m.images.take(4)) AttThumb(du, 84.dp, onPreview = onPreviewImg)
                    }
                    if (m.content.isNotBlank()) Spacer(Modifier.height(6.dp))
                }
                if (m.content.isNotBlank()) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(KbPrimary)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        SelectionContainer {
                            Text(m.content, fontSize = 13.sp, lineHeight = 20.sp, color = Color.White)
                        }
                    }
                }
            }
        }
    } else {
        val liveElapsed = if (m.streaming && m.startedAtMs > 0L) (liveNowMs - m.startedAtMs).coerceAtLeast(0L) else 0L
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(KbIconGradient(KbTileGreen.first, KbTileGreen.second)),
                contentAlignment = Alignment.Center,
            ) { MenuGlyph(MenuKind.CHAT, Color.White, Modifier.size(14.dp)) }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                if (m.mode == "agent" && m.steps.isNotEmpty()) StepsBox(m.steps, streaming = m.streaming)
                if (m.reasoning.isNotBlank()) ReasoningBox(m.reasoning)
                if (m.content.isBlank() && m.streaming) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            when {
                                m.steps.isNotEmpty() -> "正在执行…"
                                m.reasoning.isNotBlank() -> "生成中…"
                                else -> "思考中…"
                            },
                            fontSize = 12.5.sp,
                            color = KbTextSub,
                        )
                        if (liveElapsed > 0L) {
                            LiveRuntimePill(liveElapsed)
                        }
                    }
                } else if (m.content.isNotBlank()) {
                    SelectionContainer {
                        MdText(m.content)
                    }
                    if (m.streaming && liveElapsed > 0L) {
                        Spacer(Modifier.height(5.dp))
                        LiveRuntimePill(liveElapsed, prefix = "生成中 · 已运行 ")
                    }
                }
                if (m.sources.isNotEmpty()) SourcesRow(m.sources, onOpenDoc)
                if (!m.streaming && m.content.isNotBlank()) MsgFooterRow(m, rateMsg)
            }
        }
    }
}

@Composable
private fun LiveRuntimePill(elapsedMs: Long, prefix: String = "已运行 ") {
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ChatChipBg)
            .border(0.6.dp, KbPrimary.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChatVectorIcon(ChatGlyph.CLOCK, KbPrimary, Modifier.size(11.dp))
        Text(
            "$prefix${fmtElapsedMs(elapsedMs)}",
            fontSize = 10.5.sp,
            color = KbPrimary,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

/** 图片缩略图（dataURL 解码；解码失败显示占位；点击可放大灯箱查看）。附件条与用户气泡共用。 */
@Composable
private fun AttThumb(dataUrl: String, size: Dp, onPreview: ((ImageBitmap) -> Unit)? = null) {
    val bmp = remember(dataUrl) { decodeDataUrlImage(dataUrl) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(6.dp))
            .background(ChatCodeBg)
            .then(
                if (bmp != null && onPreview != null) {
                    Modifier
                        .border(
                            if (hovered) 1.2.dp else 0.5.dp,
                            if (hovered) KbPrimary.copy(alpha = 0.65f) else KbBorder,
                            RoundedCornerShape(6.dp),
                        )
                        .hoverable(interaction)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onPreview(bmp) }
                } else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                modifier = Modifier.size(size),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text("图", fontSize = 9.sp, color = KbTextSub)
        }
    }
}

/** Agent 已执行步骤：执行中自动展开、完成后收起（数据保留，可点回看）。 */
@Composable
private fun StepsBox(steps: List<String>, streaming: Boolean) {
    // streaming / 步骤数变化时重置：跑的时候始终展开，跑完自动收起
    var open by remember(streaming, steps.size) { mutableStateOf(streaming) }
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(
            Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { open = !open }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (open) "▾" else "▸", fontSize = 10.sp, color = KbTextSub)
            Spacer(Modifier.width(4.dp))
            ChatVectorIcon(ChatGlyph.AGENT, KbPrimary, Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                if (streaming) "执行中 · 已走 ${steps.size} 步" else "已执行 ${steps.size} 步（点开回看）",
                fontSize = 11.sp,
                color = KbTextSub,
            )
        }
        if (open) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ChatReasonBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (s in steps) {
                    Text(s, fontSize = 11.5.sp, lineHeight = 17.sp, color = KbTextSub)
                }
            }
        }
    }
}

@Composable
private fun ReasoningBox(reasoning: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(
            Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { open = !open }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (open) "▾" else "▸", fontSize = 10.sp, color = KbTextSub)
            Spacer(Modifier.width(4.dp))
            Text("思考过程（${reasoning.length} 字）", fontSize = 11.sp, color = KbTextSub)
        }
        if (open) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ChatReasonBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(reasoning, fontSize = 11.5.sp, lineHeight = 17.sp, color = KbTextSub)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourcesRow(sources: List<AiSource>, onOpenDoc: (Long) -> Unit) {
    Column(Modifier.padding(top = 6.dp)) {
        HorizontalDivider(color = Color(0xFFEEF0F4))
        Spacer(Modifier.height(6.dp))
        Text("引用来源（${sources.size}）", fontSize = 10.5.sp, color = KbTextSub)
        Spacer(Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (s in sources.take(6)) {
                val chipInteraction = remember { MutableInteractionSource() }
                val chipHovered by chipInteraction.collectIsHoveredAsState()
                Row(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (chipHovered) KbAccentSoft else ChatChipBg)
                        .border(1.dp, if (chipHovered) KbPrimary.copy(alpha = 0.45f) else Color(0xFFE2E6EE), RoundedCornerShape(6.dp))
                        .hoverable(chipInteraction)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onOpenDoc(s.id) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        s.title.ifBlank { "文章 #${s.id}" },
                        fontSize = 11.sp,
                        color = ChatLinkBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 240.dp),
                    )
                }
            }
        }
        if (sources.size > 6) {
            Spacer(Modifier.height(4.dp))
            Text("其余 ${sources.size - 6} 条来源未展示", fontSize = 10.sp, color = KbTextSub)
        }
    }
}

/** AI 回复底栏：运行耗时 / 模型名 / 一键复制 + 赞踩反馈（仅本会话带 qaId 时显示赞踩）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MsgFooterRow(m: ChatMsg, rateMsg: (ChatMsg, Int) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(m.content) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }
    FlowRow(
        modifier = Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (m.elapsedMs > 0L) {
            val stepSuffix = if (m.mode == "agent" && m.steps.isNotEmpty()) " · ${m.steps.size} 步" else ""
            val prefix = if (m.stopped) "已停止 · 耗时 " else "耗时 "
            Row(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ChatReasonBg)
                    .border(0.6.dp, KbBorder, RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ChatVectorIcon(ChatGlyph.CLOCK, KbTextSub, Modifier.size(11.dp))
                Text(
                    "$prefix${fmtElapsedMs(m.elapsedMs)}$stepSuffix",
                    fontSize = 10.5.sp,
                    color = KbTextSub,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
        if (m.modelName.isNotBlank()) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ChatReasonBg)
                    .border(0.6.dp, KbBorder, RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(
                    m.modelName,
                    fontSize = 10.5.sp,
                    color = KbTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FbButton(ChatGlyph.COPY, if (copied) "已复制" else "复制", copied) {
            clipboard.setText(AnnotatedString(m.content))
            copied = true
        }
        if (m.qaId != null) {
            FbButton(ChatGlyph.THUMB_UP, "有帮助", m.fbRating == 1) { rateMsg(m, 1) }
            FbButton(ChatGlyph.THUMB_DOWN, "没帮助", m.fbRating == -1) { rateMsg(m, -1) }
            if (m.fbRating == 1) {
                Text(
                    "已赞，再点一次可取消",
                    fontSize = 10.sp,
                    color = KbTextSub,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            } else if (m.fbRating == -1) {
                Text(
                    "已反馈，再点一次可取消",
                    fontSize = 10.sp,
                    color = KbTextSub,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
    }
}

private fun fmtElapsedMs(ms: Long): String {
    if (ms <= 0L) return "0.0s"
    if (ms < 60_000L) return String.format(java.util.Locale.ROOT, "%.1fs", ms / 1000.0)
    val mins = ms / 60_000L
    val remSec = (ms % 60_000L) / 1000.0
    return "${mins}m ${String.format(java.util.Locale.ROOT, "%.1fs", remSec)}"
}

@Composable
private fun FbButton(icon: ChatGlyph, label: String, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val tint = if (sel) KbPrimary else if (hovered) KbTextMain else KbTextSub
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (sel) ChatChipBg else if (hovered) KbHoverBg else Color.Transparent)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChatVectorIcon(icon, tint, Modifier.size(12.dp), filled = sel)
        Text(
            label,
            fontSize = 10.5.sp,
            color = tint,
            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun ConvRail(
    convs: List<AiConversationItem>,
    loading: Boolean,
    error: String?,
    currentId: Long?,
    onNew: () -> Unit,
    onOpen: (AiConversationItem) -> Unit,
    onDelete: (AiConversationItem) -> Unit,
    onRetry: () -> Unit,
    editingId: Long?,
    renameText: String,
    onRenameText: (String) -> Unit,
    onStartRename: (AiConversationItem) -> Unit,
    onSubmitRename: () -> Unit,
    onCancelRename: () -> Unit,
) {
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.width(212.dp).fillMaxHeight().background(ChatRailBg)) {
        Box(Modifier.fillMaxWidth().padding(10.dp)) {
            Button(
                onClick = onNew,
                modifier = Modifier.fillMaxWidth().height(32.dp).pointerHoverIcon(PointerIcon.Hand),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(containerColor = KbPrimary, contentColor = Color.White),
            ) { Text("＋ 新对话", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        }
        HorizontalDivider()
        Box(Modifier.weight(1f)) {
            when {
                loading && convs.isEmpty() -> ChatHint("加载中…")
                error != null && convs.isEmpty() -> ChatHint("$error（点此重试）", onClick = onRetry)
                convs.isEmpty() -> ChatHint("还没有历史会话")
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    if (error != null) {
                        item {
                            Text(
                                "$error（点此重试）",
                                fontSize = 11.sp,
                                color = ChatErrRed,
                                modifier = Modifier.padding(8.dp).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onRetry),
                            )
                        }
                    }
                    itemsIndexed(convs, key = { _, c -> c.id }) { _, c ->
                        if (editingId == c.id) {
                            RenameRow(
                                text = renameText,
                                onText = onRenameText,
                                onSubmit = onSubmitRename,
                                onCancel = onCancelRename,
                            )
                        } else {
                            ConvRow(
                                c = c,
                                sel = c.id == currentId,
                                confirming = pendingDeleteId == c.id,
                                onOpen = { pendingDeleteId = null; onOpen(c) },
                                onDelete = {
                                    if (pendingDeleteId == c.id) {
                                        pendingDeleteId = null
                                        onDelete(c)
                                    } else {
                                        pendingDeleteId = c.id
                                    }
                                },
                                onRename = { pendingDeleteId = null; onStartRename(c) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 会话行内重命名：小输入框 + 确认/取消，Enter 提交、Esc 取消。 */
@Composable
private fun RenameRow(
    text: String,
    onText: (String) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(KbSidebarSelected)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            modifier = Modifier.weight(1f).onPreviewKeyEvent { e ->
                when {
                    e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) -> {
                        onSubmit(); true
                    }
                    e.type == KeyEventType.KeyDown && e.key == Key.Escape -> {
                        onCancel(); true
                    }
                    else -> false
                }
            },
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(fontSize = 11.5.sp, color = KbTextMain),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = KbPrimary,
                unfocusedBorderColor = KbBorder,
            ),
        )
        TextButton(
            onClick = onSubmit,
            modifier = Modifier.width(26.dp),
            contentPadding = PaddingValues(0.dp),
        ) { Text("✓", fontSize = 12.sp, color = KbPrimary, fontWeight = FontWeight.Bold) }
        TextButton(
            onClick = onCancel,
            modifier = Modifier.width(26.dp),
            contentPadding = PaddingValues(0.dp),
        ) { Text("✕", fontSize = 11.sp, color = KbTextSub) }
    }
}

@Composable
private fun ConvRow(
    c: AiConversationItem,
    sel: Boolean,
    confirming: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .background(
                when {
                    sel -> KbSidebarSelected
                    hovered -> KbHoverBg
                    else -> Color.Transparent
                }
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                c.title.ifBlank { "新对话" },
                fontSize = 12.sp,
                color = if (sel) KbPrimary else KbTextMain,
                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val t = convTime(c.updatedAt)
            if (t.isNotBlank()) {
                Text(t, fontSize = 10.sp, color = if (sel) KbPrimary.copy(alpha = 0.7f) else KbTextSub, maxLines = 1)
            }
        }
        TextButton(
            onClick = onRename,
            modifier = Modifier.width(26.dp),
            contentPadding = PaddingValues(0.dp),
        ) { Text("✎", fontSize = 10.5.sp, color = KbTextSub) }
        TextButton(
            onClick = onDelete,
            modifier = Modifier.width(if (confirming) 46.dp else 30.dp),
            contentPadding = PaddingValues(0.dp),
        ) {
            Text(
                if (confirming) "确认?" else "✕",
                fontSize = if (confirming) 10.sp else 11.sp,
                color = if (confirming) ChatErrRed else KbTextSub,
            )
        }
    }
}

@Composable
private fun ChatHint(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            fontSize = 12.sp,
            color = if (onClick != null) ChatLinkBlue else KbTextSub,
            textAlign = TextAlign.Center,
            modifier = (if (onClick != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick) else Modifier).padding(16.dp),
        )
    }
}

/** 各模式的空状态文案与示例问题（点一下直接发问） */
private fun emptyState(mode: String): Triple<String, String, List<String>> = when (mode) {
    "general" -> Triple(
        "直接向 AI 提问",
        "不检索知识库，模型直接作答；需要查资料就切「知识库」",
        listOf("用三句话解释什么是向量数据库", "帮我写一段周报开场白", "把这段话翻译成英文", "列5个提高效率的习惯"),
    )
    "agent" -> Triple(
        "我是 Agent",
        "说出目标，我会自己检索、读写文档、逐步完成",
        listOf("检索关于请假制度的文档并总结", "把我写的文章优化排版并保存", "新建一篇会议纪要存进知识库", "看看我最近写的文章"),
    )
    else -> Triple(
        "向知识库提问",
        "回答基于库内文章；切「通用」模式可直接作答",
        listOf("如何修改文章的封面图？", "知识库支持哪些文件格式？", "新员工入职流程是什么？", "总结《员工手册》的要点"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatEmpty(mode: String, onPick: (String) -> Unit) {
    val (title, sub, sugs) = emptyState(mode)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(KbIconGradient(KbTileGreen.first, KbTileGreen.second)),
                contentAlignment = Alignment.Center,
            ) { MenuGlyph(MenuKind.CHAT, Color.White, Modifier.size(26.dp)) }
            Spacer(Modifier.height(12.dp))
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = KbTextMain)
            Spacer(Modifier.height(4.dp))
            Text(sub, fontSize = 11.5.sp, color = KbTextSub)
            Spacer(Modifier.height(16.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                for (s in sugs) {
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    Text(
                        s,
                        fontSize = 12.sp,
                        color = if (hovered) KbPrimary else KbTextMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 250.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (hovered) KbAccentSoft else Color.White)
                            .border(1.dp, if (hovered) KbCardBorderHover else KbBorder, RoundedCornerShape(999.dp))
                            .hoverable(interaction)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onPick(s) }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModePills(mode: String, onMode: (String) -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFFF1F2F4))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModePill(ChatGlyph.BOOK, "知识库", mode == "kb") { onMode("kb") }
        ModePill(ChatGlyph.SPARKLE, "通用", mode == "general") { onMode("general") }
        ModePill(ChatGlyph.AGENT, "Agent", mode == "agent") { onMode("agent") }
    }
}

@Composable
private fun ModePill(icon: ChatGlyph, label: String, sel: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val tint = if (sel) KbPrimary else if (hovered) KbTextMain else KbTextSub
    Row(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(
                when {
                    sel -> Color.White
                    hovered -> Color.White.copy(alpha = 0.6f)
                    else -> Color.Transparent
                }
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        ChatVectorIcon(icon, tint, Modifier.size(13.dp), filled = sel)
        Text(
            label,
            fontSize = 12.sp,
            color = tint,
            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

private enum class ChatGlyph { BOOK, SPARKLE, AGENT, THUMB_UP, THUMB_DOWN, CLOCK, COPY }

/** AI 面板 24×24 自绘矢量图标（替代 📚✨🤖👍👎 emoji，彻底消除无 emoji 字体环境豆腐块） */
@Composable
private fun ChatVectorIcon(icon: ChatGlyph, tint: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Canvas(modifier) {
        val k = minOf(size.width, size.height) / 24f
        val stroke = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        withTransform({ scale(k, k, pivot = Offset.Zero) }) {
            when (icon) {
                ChatGlyph.BOOK -> {
                    val left = Path().apply {
                        moveTo(2.8f, 5.2f)
                        cubicTo(6.2f, 4.4f, 9.6f, 5.1f, 12f, 6.8f)
                        lineTo(12f, 19.6f)
                        cubicTo(9.4f, 18.1f, 6.1f, 17.6f, 2.8f, 18.4f)
                        close()
                    }
                    val right = Path().apply {
                        moveTo(21.2f, 5.2f)
                        cubicTo(17.8f, 4.4f, 14.4f, 5.1f, 12f, 6.8f)
                        lineTo(12f, 19.6f)
                        cubicTo(14.6f, 18.1f, 17.9f, 17.6f, 21.2f, 18.4f)
                        close()
                    }
                    if (filled) {
                        drawPath(left, tint.copy(alpha = 0.16f), style = Fill)
                        drawPath(right, tint.copy(alpha = 0.16f), style = Fill)
                    }
                    drawPath(left, tint, style = stroke)
                    drawPath(right, tint, style = stroke)
                }
                ChatGlyph.SPARKLE -> {
                    val star = Path().apply {
                        moveTo(12f, 2.5f)
                        quadraticTo(13.2f, 10.8f, 21.5f, 12f)
                        quadraticTo(13.2f, 13.2f, 12f, 21.5f)
                        quadraticTo(10.8f, 13.2f, 2.5f, 12f)
                        quadraticTo(10.8f, 10.8f, 12f, 2.5f)
                        close()
                    }
                    drawPath(star, tint, style = if (filled) Fill else stroke)
                }
                ChatGlyph.AGENT -> {
                    drawLine(tint, Offset(12f, 3.2f), Offset(12f, 6.4f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    drawCircle(tint, radius = 1.4f, center = Offset(12f, 2.8f))
                    drawRoundRect(
                        tint.copy(alpha = if (filled) 0.16f else 0f),
                        topLeft = Offset(3.5f, 6.6f),
                        size = Size(17f, 13.2f),
                        cornerRadius = CornerRadius(4.2f, 4.2f),
                        style = Fill,
                    )
                    drawRoundRect(
                        tint,
                        topLeft = Offset(3.5f, 6.6f),
                        size = Size(17f, 13.2f),
                        cornerRadius = CornerRadius(4.2f, 4.2f),
                        style = stroke,
                    )
                    drawCircle(tint, radius = 1.45f, center = Offset(8.8f, 12.6f))
                    drawCircle(tint, radius = 1.45f, center = Offset(15.2f, 12.6f))
                    drawLine(tint, Offset(9.2f, 16.4f), Offset(14.8f, 16.4f), strokeWidth = 1.7f, cap = StrokeCap.Round)
                }
                ChatGlyph.THUMB_UP, ChatGlyph.THUMB_DOWN -> {
                    withTransform({
                        if (icon == ChatGlyph.THUMB_DOWN) scale(1f, -1f, pivot = Offset(12f, 12f))
                    }) {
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
                }
                ChatGlyph.CLOCK -> {
                    drawCircle(tint, radius = 8.6f, center = Offset(12f, 12f), style = stroke)
                    drawLine(tint, Offset(12f, 7.2f), Offset(12f, 12.2f), strokeWidth = 1.9f, cap = StrokeCap.Round)
                    drawLine(tint, Offset(12f, 12.2f), Offset(15.6f, 14.2f), strokeWidth = 1.9f, cap = StrokeCap.Round)
                }
                ChatGlyph.COPY -> {
                    drawRoundRect(
                        tint.copy(alpha = if (filled) 0.16f else 0f),
                        topLeft = Offset(8.5f, 8.5f),
                        size = Size(11.5f, 12f),
                        cornerRadius = CornerRadius(2.2f, 2.2f),
                        style = Fill,
                    )
                    drawRoundRect(
                        tint,
                        topLeft = Offset(8.5f, 8.5f),
                        size = Size(11.5f, 12f),
                        cornerRadius = CornerRadius(2.2f, 2.2f),
                        style = stroke,
                    )
                    val back = Path().apply {
                        moveTo(15.5f, 6.2f)
                        lineTo(15.5f, 5.2f)
                        cubicTo(15.5f, 4.1f, 14.6f, 3.3f, 13.5f, 3.3f)
                        lineTo(6.2f, 3.3f)
                        cubicTo(5.1f, 3.3f, 4.2f, 4.1f, 4.2f, 5.2f)
                        lineTo(4.2f, 14.5f)
                        cubicTo(4.2f, 15.6f, 5.1f, 16.4f, 6.2f, 16.4f)
                        lineTo(6.8f, 16.4f)
                    }
                    drawPath(back, tint, style = stroke)
                }
            }
        }
    }
}

@Composable
private fun ModelMenu(sel: AiModelOption?, models: List<AiModelOption>, onSelect: (AiModelOption?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { open = true },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                sel?.name ?: "默认模型",
                fontSize = 11.5.sp,
                color = KbTextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
            )
            Spacer(Modifier.width(3.dp))
            Text("▾", fontSize = 9.sp, color = KbTextSub)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = {
                    Text(
                        (if (sel == null) "● " else "") + "默认模型（管理员设置）",
                        fontSize = 12.sp,
                        color = if (sel == null) KbPrimary else KbTextMain,
                    )
                },
                onClick = { onSelect(null); open = false },
            )
            for (m in models) {
                DropdownMenuItem(
                    text = {
                        Text(
                            (if (m.id == sel?.id) "● " else "") + m.name + if (m.scope == "user") "（个人）" else "",
                            fontSize = 12.sp,
                            color = if (m.id == sel?.id) KbPrimary else KbTextMain,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = { onSelect(m); open = false },
                )
            }
            if (models.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("暂无可选模型", fontSize = 12.sp, color = KbTextSub) },
                    onClick = {},
                )
            }
        }
    }
}

// ---------- 轻量 markdown 渲染（AI 回答）：块级 = 段落/标题/列表/代码块，行内 = 粗体/行内码/链接 ----------

private sealed interface MdBlock
private data class MdHead(val level: Int, val text: String) : MdBlock
private data class MdPara(val text: String) : MdBlock
private data class MdListItem(val marker: String, val text: String) : MdBlock
private data class MdCode(val text: String) : MdBlock

private fun mdBlocks(src: String): List<MdBlock> {
    val out = ArrayList<MdBlock>()
    val para = StringBuilder()
    fun flushPara() {
        if (para.isNotBlank()) {
            out.add(MdPara(para.toString().trim()))
            para.clear()
        }
    }
    var inCode = false
    val code = StringBuilder()
    for (raw in src.lines()) {
        val line = raw.trimEnd()
        if (line.trimStart().startsWith("```")) {
            if (inCode) {
                if (code.isNotBlank()) out.add(MdCode(code.toString().trimEnd('\n')))
                code.clear()
            }
            inCode = !inCode
            continue
        }
        if (inCode) {
            code.appendLine(raw)
            continue
        }
        val t = line.trim()
        if (t.isEmpty()) {
            flushPara()
            continue
        }
        val h = Regex("^(#{1,6})\\s+(.*)$").find(t)
        if (h != null) {
            flushPara()
            out.add(MdHead(h.groupValues[1].length, h.groupValues[2].trim()))
            continue
        }
        val li = Regex("^([-*•]|\\d{1,2}[.、)])\\s+(.*)$").find(t)
        if (li != null) {
            flushPara()
            out.add(MdListItem(if (li.groupValues[1][0].isDigit()) li.groupValues[1] else "•", li.groupValues[2].trim()))
            continue
        }
        para.append(t).append('\n')
    }
    if (inCode && code.isNotBlank()) out.add(MdCode(code.toString().trimEnd('\n')))
    flushPara()
    return out
}

/** 行内三态一次匹配：[文本](链接) / **粗体** / `行内码`。 */
private val MD_INLINE = Regex("""\[([^\]]+)\]\(([^)\s]+)\)|\*\*(.+?)\*\*|`([^`]+)`""")

private fun appendInline(builder: AnnotatedString.Builder, text: String) {
    var idx = 0
    for (m in MD_INLINE.findAll(text)) {
        if (m.range.first > idx) builder.append(text.substring(idx, m.range.first))
        when {
            m.groupValues[2].isNotEmpty() -> {
                builder.pushStyle(SpanStyle(color = ChatLinkBlue))
                builder.append(m.groupValues[1])
                builder.pop()
            }
            m.groupValues[3].isNotEmpty() -> {
                builder.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                builder.append(m.groupValues[3])
                builder.pop()
            }
            m.groupValues[4].isNotEmpty() -> {
                builder.pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = KbPrimaryDeep, background = ChatCodeBg))
                builder.append(m.groupValues[4])
                builder.pop()
            }
        }
        idx = m.range.last + 1
    }
    if (idx < text.length) builder.append(text.substring(idx))
}

@Composable
private fun MdText(content: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for (b in mdBlocks(content)) when (b) {
            is MdHead -> Text(
                b.text,
                fontSize = when (b.level) { 1 -> 15.5.sp; 2 -> 14.5.sp; else -> 13.5.sp },
                fontWeight = FontWeight.Bold,
                color = KbTextMain,
            )
            is MdCode -> Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ChatCodeBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(b.text, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 17.sp, color = KbTextMain)
            }
            is MdListItem -> Row(Modifier.fillMaxWidth()) {
                Text("${b.marker} ", fontSize = 13.sp, color = KbTextSub)
                Text(
                    buildAnnotatedString { appendInline(this, b.text) },
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = KbTextMain,
                    modifier = Modifier.weight(1f),
                )
            }
            is MdPara -> Text(
                buildAnnotatedString { appendInline(this, b.text) },
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = KbTextMain,
            )
        }
    }
}

// ---------- 小工具 ----------

/** 会话行时间："2026-11-13T12:00:00" → "11-13 12:00"（同年省略，跨年带年份） */
private fun convTime(raw: String?): String {
    val s = raw.orEmpty().replace('T', ' ')
    return when {
        s.length >= 16 && s.take(4) == java.time.LocalDate.now().year.toString() -> s.substring(5, 16)
        s.length >= 16 -> s.take(10)
        else -> ""
    }
}

/** 本地压缩图片为 dataURL（对齐 Web 端 compressImage：最长边 1280 / JPEG 0.82 / 白底），失败返回 null。 */
internal fun compressImageFile(path: String, maxEdge: Int = 1280, quality: Float = 0.82f): String? = runCatching {
    val src = ImageIO.read(File(path)) ?: return null   // 非图片（Windows 对话框不认扩展名过滤）→ 丢弃
    val scale = minOf(1f, maxEdge.toFloat() / maxOf(src.width, src.height))
    val w = maxOf(1, (src.width * scale).toInt())
    val h = maxOf(1, (src.height * scale).toInt())
    val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.color = java.awt.Color.WHITE
    g.fillRect(0, 0, w, h)   // PNG 透明区转 JPEG 会变黑，先铺白底（同 Web 端）
    g.drawImage(src, 0, 0, w, h, null)
    g.dispose()
    val jpg = ByteArrayOutputStream()
    val writer = ImageIO.getImageWritersByFormatName("jpg").next()
    val p = writer.defaultWriteParam
    p.compressionMode = ImageWriteParam.MODE_EXPLICIT
    p.compressionQuality = quality
    writer.output = MemoryCacheImageOutputStream(jpg)
    writer.write(null, IIOImage(out, null, null), null)
    writer.dispose()
    "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpg.toByteArray())
}.getOrNull()

/** dataURL → Compose ImageBitmap（仅当次渲染用；失败返回 null）。 */
internal fun decodeDataUrlImage(dataUrl: String): ImageBitmap? = runCatching {
    val b64 = dataUrl.substringAfter("base64,", "")
    if (b64.isEmpty()) return null
    loadImageBitmap(ByteArrayInputStream(Base64.getDecoder().decode(b64)))
}.getOrNull()

private fun JsonObject.jStr(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.jLong(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
