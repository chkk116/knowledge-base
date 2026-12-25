/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.ApiError
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbRed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * AI 问答（原生版，2026-11-03 替换原「内嵌 /m/ai 网页」方案）。
 *
 * 决策变更：此前因原生复刻流式 Markdown / ReAct 成本高而内嵌 WebView；现在
 * - POST /ai/ask/stream（SSE）协议稳定，KbApi.aiAskStream 已覆盖
 * - MarkdownLite 覆盖 AI 回答 95% 的语法（段落/加粗/行内代码/代码块/标题/列表）
 * - 模型选择与 Web 同源（/ai/models：系统 + 用户私有），模式切换 kb/general
 * - 会话管理走 /ai/conversations 系列，历史记录完整可达
 *
 * 未覆盖（刻意取舍）：ReAct 工具调用轨迹、图片多模态、会话重命名/批量删除——
 * 这些继续用 Web 版；原生版聚焦「快进快出的随手问答」。
 */
/** 品牌渐变：靛蓝→紫。AI 头像 / 用户气泡 / 发送键 / 空状态 logo 共用，替代"几个灰框框" */
private val BrandGradient = Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFF8B5CF6)))

private fun copyAiText(ctx: android.content.Context, s: String) {
    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("kb-ai", s))
    Toast.makeText(ctx, "已复制", Toast.LENGTH_SHORT).show()
}

private data class AiMsg(
    val role: String,          // user | assistant
    val content: String,
    val modelName: String = "",
    val streaming: Boolean = false,
    // 思考型模型（GLM 思考版 / DeepSeek）的 reasoning 增量：只在本次会话内展示，后端不落库。
    // 以前整段丢弃，流式等待期气泡里只剩一个「▍」黑方块光标，看起来就是一条黑粗线。
    val reasoning: String = "",
    val reasoningOpen: Boolean = true,   // 思考中默认展开，出正文后自动折叠成摘要行
    val thinkMs: Long = 0L               // 思考耗时（首个正文 token 到达时定格）
)

private data class AiModelOpt(val id: Long, val name: String, val scope: String)

private data class AiConv(val id: Long, val title: String, val updatedAt: String)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AiChatScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val msgs = remember { mutableStateListOf<AiMsg>() }
    var convId by rememberSaveable { mutableStateOf<Long?>(null) }
    var input by rememberSaveable { mutableStateOf("") }
    // 语音问 AI：说一句话直接转文字填进输入框（系统识别，免第三方）
    val speak = com.kb.kbplatform.shell.ui.common.rememberSpeechToText { said ->
        input = if (input.isBlank()) said else input.trimEnd() + " " + said
    }
    var sending by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }   // 当前流式请求，支持「停止生成」
    var error by remember { mutableStateOf("") }
    var initialLoading by remember { mutableStateOf(true) }

    // 模型 / 模式
    var models by remember { mutableStateOf<List<AiModelOpt>>(emptyList()) }
    var modelsLoaded by remember { mutableStateOf(false) }
    var selectedModel by remember { mutableStateOf<AiModelOpt?>(null) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf("kb") }   // kb=知识库检索 general=通用问答

    // 历史会话
    var convOpen by remember { mutableStateOf(false) }
    var convs by remember { mutableStateOf<List<AiConv>>(emptyList()) }
    var convsLoading by remember { mutableStateOf(false) }

    val loggedIn = TokenStore.token.collectAsState().value != null

    LaunchedEffect(loggedIn) {
        if (!loggedIn) { initialLoading = false; return@LaunchedEffect }
        try {
            val arr = KbApi.aiModels()
            models = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { o ->
                    AiModelOpt(
                        id = o.optLong("id"),
                        name = o.optString("name").ifBlank { o.optString("model") },
                        scope = o.optString("scope", "system")
                    )
                }
            }
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; /* 模型列表失败不阻塞聊天，默认模型兜底 */ }
        modelsLoaded = true
        initialLoading = false
    }

    // 流式输出时跟随滚到底部
    // 思考增量也要带着滚，否则展开中的思考卡片会停在半截
    LaunchedEffect(msgs.size, msgs.lastOrNull()?.content?.length, msgs.lastOrNull()?.reasoning?.length) {
        if (msgs.isNotEmpty()) listState.scrollToItem(msgs.lastIndex)
    }

    fun loadConversations() {
        convsLoading = true
        scope.launch {
            try {
                convs = KbApi.aiConversations().objects().mapNotNull { o ->
                    val id = o.optLong("id")
                    if (id <= 0) null else AiConv(id, o.optString("title", "未命名"), o.optString("updatedAt"))
                }
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; /* 列表失败保持空 */ }
            convsLoading = false
        }
    }

    fun openConversation(id: Long) {
        convOpen = false
        sending = true
        scope.launch {
            try {
                val arr = KbApi.aiMessages(id)
                val loaded = (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { o ->
                        AiMsg(
                            role = o.optString("role", "assistant").ifBlank { "assistant" },
                            content = o.optString("content")
                        )
                    }
                }
                msgs.clear()
                msgs.addAll(loaded)
                convId = id
                error = ""
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "会话加载失败"
            } finally { sending = false }
        }
    }

    fun newChat() {
        msgs.clear()
        convId = null
        error = ""
        input = ""
    }

    fun send() {
        val q = input.trim()
        if (q.isEmpty() || sending) return
        if (!loggedIn) { error = "请先登录后再使用 AI 问答"; return }
        input = ""
        error = ""
        msgs.add(AiMsg("user", q))
        msgs.add(AiMsg("assistant", "", streaming = true))
        val idx = msgs.lastIndex
        val thinkStart = System.currentTimeMillis()
        sending = true
        val sysId = selectedModel?.takeIf { it.scope != "user" }?.id
        val userId = selectedModel?.takeIf { it.scope == "user" }?.id
        job = scope.launch {
            try {
                val res = KbApi.aiAskStream(
                    question = q, conversationId = convId, mode = mode,
                    modelId = sysId, userModelId = userId,
                    onDelta = { d ->
                        val cur = msgs[idx]
                        val firstToken = cur.content.isEmpty() && d.isNotEmpty()
                        msgs[idx] = cur.copy(
                            content = cur.content + d,
                            // 首个正文 token 到达 = 思考结束：定格耗时、自动折叠，只留一行摘要
                            thinkMs = if (firstToken && cur.thinkMs == 0L)
                                System.currentTimeMillis() - thinkStart else cur.thinkMs,
                            reasoningOpen = if (firstToken && cur.reasoning.isNotEmpty()) false else cur.reasoningOpen
                        )
                    },
                    onReasoning = { r ->
                        val cur = msgs[idx]
                        msgs[idx] = cur.copy(reasoning = cur.reasoning + r)
                    }
                )
                convId = res.optLong("conversationId").takeIf { it > 0L }
                val cur = msgs[idx]
                val finalText = cur.content.ifBlank {
                    res.optString("answer").ifBlank { "（暂无返回内容）" }
                }
                val spent = if (cur.thinkMs > 0L) cur.thinkMs else System.currentTimeMillis() - thinkStart
                // 非流式兜底可能只在最终结果里带 reasoning，流式没吐过时补上
                val fullReasoning = if (cur.reasoning.isNotEmpty()) cur.reasoning else res.optString("reasoning")
                msgs[idx] = cur.copy(
                    content = finalText, modelName = res.optString("modelName"), streaming = false,
                    reasoning = fullReasoning, thinkMs = spent, reasoningOpen = false
                )
            } catch (e: CancellationException) {
                // 用户主动停止：保留已生成的部分回答，而不是整条丢弃
                val cur = msgs.getOrNull(idx)
                if (cur != null) {
                    if (cur.content.isBlank()) msgs.removeAt(idx)
                    else msgs[idx] = cur.copy(streaming = false, reasoningOpen = false)
                }
                throw e
            } catch (e: Exception) {
                val msg = (e as? ApiError)?.message ?: e.message ?: "请求失败，请检查网络"
                val cur = msgs[idx]
                msgs[idx] = if (cur.content.isBlank()) {
                    cur.copy(content = "出错了：$msg", streaming = false, reasoningOpen = false)
                } else {
                    // 已有部分内容：保留已生成部分
                    cur.copy(streaming = false, reasoningOpen = false)
                }
            } finally { sending = false }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopBar(title = "AI 问答", onBack = onBack) {
            // 新建对话：放顶栏右侧显眼位（大厂惯例），不再藏在横向 chip 行里
            IconButton(onClick = { newChat() }, enabled = !sending) {
                Icon(Icons.Filled.Add, contentDescription = "新建对话", modifier = Modifier.size(22.dp))
            }
        }

        // 模型 / 模式 / 历史行（横向滚动，窄屏不溢出）
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 模型选择：主色描边胶囊（带 AI 图标），替代 M3 默认 AssistChip
            Box {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                    modifier = Modifier.clickable(enabled = !sending) { modelMenuOpen = true },
                ) {
                    Row(
                        Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.size(5.dp))
                        Text(
                            (selectedModel?.name ?: "默认模型") +
                                (selectedModel?.let { if (it.scope == "user") " · 我的" else "" } ?: ""),
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Icon(
                            Icons.Filled.ArrowDropDown, contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp),
                        )
                    }
                }
                DropdownMenu(expanded = modelMenuOpen, onDismissRequest = { modelMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("默认模型") },
                        onClick = { selectedModel = null; modelMenuOpen = false },
                    )
                    models.forEach { m ->
                        DropdownMenuItem(
                            text = { Text("${m.name}（${if (m.scope == "user") "我的" else "系统"}）") },
                            onClick = { selectedModel = m; modelMenuOpen = false },
                        )
                    }
                }
            }

            // 模式切换：分段式 pill，选中实底白字（比描边 chip 更清晰）
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            ) {
                Row(Modifier.padding(3.dp)) {
                    listOf("kb" to "知识库", "general" to "通用").forEach { (v, label) ->
                        val active = mode == v
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(17.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary else Color.Transparent
                                )
                                .clickable(enabled = !sending && !active) { mode = v }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // 历史会话：圆形图标钮
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.clickable { loadConversations(); convOpen = true },
            ) {
                Icon(
                    Icons.Filled.History, contentDescription = "历史会话",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp).size(17.dp),
                )
            }
        }

        // 消息区
        when {
            initialLoading -> CenterHint("加载中…", loading = true)
            !loggedIn -> CenterHint("请先登录后再使用 AI 问答")
            msgs.isEmpty() -> Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier
                        .size(78.dp)
                        .background(BrandGradient, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.AutoAwesome, contentDescription = null,
                        tint = Color.White, modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text("有什么可以帮你？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(5.dp))
                Text(
                    "基于知识库检索回答，可切换模型与模式",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(22.dp))
                // 推荐问题：点击直接发送（大厂 AI 界面的冷启动引导）
                listOf(
                    "知识库里的文档怎么检索最快？",
                    "帮我总结最近的文章要点",
                    "什么是间隔重复记忆法？",
                    "给我一份周报模板",
                ).forEach { q ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp)
                            .clickable(enabled = loggedIn && !sending) { input = q; send() },
                    ) {
                        Text(
                            q, fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            else -> LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(msgs) { i, m ->
                    val ctx = LocalContext.current
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 8 },
                    ) {
                        if (m.role == "user") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                // 用户消息：品牌渐变气泡，支持原生自由长按选词复制
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 300.dp)
                                        .background(BrandGradient, RoundedCornerShape(18.dp, 6.dp, 18.dp, 18.dp))
                                        .padding(horizontal = 13.dp, vertical = 10.dp),
                                ) {
                                    SelectionContainer {
                                        Text(
                                            m.content,
                                            color = Color.White,
                                            fontSize = 14.5.sp,
                                            lineHeight = 22.sp,
                                        )
                                    }
                                }
                            }
                        } else {
                            // AI 回答：渐变头像 + 可折叠「深度思考」卡片 + 可自由选词复制正文气泡 + 一键复制全文
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .background(BrandGradient, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.AutoAwesome, contentDescription = null,
                                        tint = Color.White, modifier = Modifier.size(15.dp),
                                    )
                                }
                                Spacer(Modifier.size(8.dp))
                                Column(Modifier.weight(1f)) {
                                    if (m.reasoning.isNotEmpty()) {
                                        ThinkingCard(
                                            text = m.reasoning,
                                            thinking = m.streaming && m.content.isEmpty(),
                                            thinkMs = m.thinkMs,
                                            expanded = m.reasoningOpen,
                                            onToggle = {
                                                msgs.getOrNull(i)?.let { cur ->
                                                    msgs[i] = cur.copy(reasoningOpen = !cur.reasoningOpen)
                                                }
                                            }
                                        )
                                        if (m.content.isNotEmpty() || !m.streaming) Spacer(Modifier.size(8.dp))
                                    }
                                    if (m.content.isNotEmpty() || !m.streaming) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp, 18.dp, 18.dp, 18.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        ) {
                                            SelectionContainer {
                                                Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
                                                    MarkdownLite(m.content)
                                                }
                                            }
                                        }
                                    } else if (m.reasoning.isEmpty()) {
                                        // 非思考模型等首字：三点呼吸占位，不再是一条黑粗线
                                        ThinkingDots()
                                    }
                                    if (!m.streaming && m.content.isNotBlank()) {
                                        Row(
                                            Modifier.padding(start = 4.dp, top = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            if (m.modelName.isNotBlank()) {
                                                Text(
                                                    m.modelName,
                                                    fontSize = 10.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Text(
                                                "复制全文",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable { copyAiText(ctx, m.content) }
                                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (error.isNotBlank()) {
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        // 输入区
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("想问点什么…", fontSize = 14.sp) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(20.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                ),
                minLines = 1,
                maxLines = 4,
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                trailingIcon = {
                    IconButton(onClick = speak) {
                        Icon(Icons.Filled.Mic, contentDescription = "语音输入", modifier = Modifier.size(20.dp))
                    }
                },
            )
            // 发送 / 停止：44dp 圆形键，发送态用品牌渐变（对标主流 AI 应用）
            val canSend = input.isNotBlank() && loggedIn && !sending
            Box(
                Modifier
                    .size(44.dp)
                    .then(
                        if (canSend) Modifier.background(BrandGradient, CircleShape)
                        else Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                    )
                    .clickable {
                        when {
                            sending -> job?.cancel()
                            canSend -> send()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (sending) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                    contentDescription = if (sending) "停止生成" else "发送",
                    tint = when {
                        sending -> MaterialTheme.colorScheme.onSurfaceVariant
                        canSend -> Color.White
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }

    // 历史会话弹层
    if (convOpen) {
        AlertDialog(
            onDismissRequest = { convOpen = false },
            title = { Text("历史会话", fontWeight = FontWeight.SemiBold) },
            text = {
                if (convsLoading) {
                    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    }
                } else if (convs.isEmpty()) {
                    Text("还没有会话记录", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.height(360.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        itemsIndexed(convs) { _, c ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { openConversation(c.id) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.title, fontSize = 14.sp, maxLines = 1, fontWeight = FontWeight.Medium)
                                    Text(
                                        c.updatedAt, fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        try {
                                            KbApi.aiDeleteConversation(c.id)
                                            convs = convs.filterNot { it.id == c.id }
                                            if (convId == c.id) newChat()
                                        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; /* 删除失败保持原状 */ }
                                    }
                                }) {
                                    Icon(
                                        Icons.Filled.DeleteOutline, contentDescription = "删除",
                                        tint = KbRed, modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { convOpen = false }) { Text("关闭") }
            },
        )
    }
}

/**
 * 对标主流 AI 应用的「深度思考」区：浅灰胶囊 + 脉冲小点（思考中）/ 完成图标 + 一行摘要，
 * 点整块折叠展开；展开时小灰字流式跟随，最多 160dp 可滚。默认思考中展开、出正文后折叠。
 */
@Composable
private fun ThinkingCard(
    text: String,
    thinking: Boolean,
    thinkMs: Long,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val brand = Color(0xFF6366F1)
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val secs = (thinkMs / 1000L).coerceAtLeast(1L)
    val title = if (thinking) {
        "正在深度思考…" + (if (text.isNotEmpty()) " · " + text.length + " 字" else "")
    } else {
        "已深度思考（用时 " + secs + " 秒 · " + text.length + " 字）"
    }
    val scroll = rememberScrollState()
    // 思考中跟着最新文字走，完成后保留用户自己滚到的位置
    LaunchedEffect(text.length) { if (thinking) scroll.scrollTo(scroll.maxValue) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .clickable { onToggle() }
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (thinking) {
                ThinkingDot(brand)
            } else {
                Icon(
                    Icons.Filled.AutoAwesome, contentDescription = null,
                    tint = brand.copy(alpha = 0.85f), modifier = Modifier.size(14.dp)
                )
            }
            Spacer(Modifier.size(7.dp))
            Text(
                title, fontSize = 12.sp, color = dim, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = if (expanded) "收起思考过程" else "展开思考过程",
                tint = dim.copy(alpha = 0.7f),
                modifier = Modifier.size(17.dp).rotate(if (expanded) 180f else 0f)
            )
        }
        if (expanded && text.isNotEmpty()) {
            Spacer(Modifier.size(7.dp))
            Text(
                text,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = dim.copy(alpha = 0.82f),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 160.dp)
                    .verticalScroll(scroll)
            )
        }
    }
}

/** 思考中的呼吸小点 / 非思考模型等首字时的三点占位，替代原来的「▍」黑方块光标 */
@Composable
private fun ThinkingDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "think")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(850), repeatMode = RepeatMode.Reverse),
        label = "thinkAlpha"
    )
    Box(Modifier.size(7.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
}

@Composable
private fun ThinkingDots() {
    val brand = Color(0xFF6366F1)
    Row(
        Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ThinkingDot(brand)
        Spacer(Modifier.size(5.dp))
        ThinkingDot(brand)
        Spacer(Modifier.size(5.dp))
        ThinkingDot(brand)
    }
}
