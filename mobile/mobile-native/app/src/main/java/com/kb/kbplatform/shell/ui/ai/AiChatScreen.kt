/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.ApiError
import com.kb.kbplatform.shell.data.ImageDecode
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbBitmapLightbox
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.util.Locale

private fun copyAiText(ctx: Context, s: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("kb-ai", s))
    Toast.makeText(ctx, "已复制回答", Toast.LENGTH_SHORT).show()
}

private fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return ""
    return when {
        ms < 1000L -> "${ms}ms"
        ms < 60_000L -> String.format(Locale.US, "%.1fs", ms / 1000.0)
        else -> {
            val sec = ms / 1000L
            "${sec / 60}m ${sec % 60}s"
        }
    }
}

private fun parseSourcesArray(arr: JSONArray?): List<AiSourceRef> {
    if (arr == null || arr.length() == 0) return emptyList()
    val out = ArrayList<AiSourceRef>()
    val seen = HashSet<Long>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optLong("id", 0L)
        if (id > 0L && seen.add(id)) {
            out.add(
                AiSourceRef(
                    id = id,
                    title = o.optString("title").ifBlank { "文档 #$id" },
                    snippet = o.optString("snippet"),
                )
            )
        }
    }
    return out
}

private data class AiAttImg(
    val bitmap: Bitmap,
    val dataUrl: String,
)

private data class AiMsg(
    val role: String,                            // user | assistant
    val content: String,
    val mode: String = "kb",                     // kb | general | agent
    val modelName: String = "",
    val streaming: Boolean = false,
    val reasoning: String = "",
    val reasoningOpen: Boolean = true,
    val thinkMs: Long = 0L,
    val startedAtMs: Long = 0L,
    val elapsedMs: Long = 0L,                    // 总运行耗时（回答完成后常驻展示）
    val stopped: Boolean = false,
    val steps: List<AgentStepItem> = emptyList(),
    val stepsOpen: Boolean = true,
    val sources: List<AiSourceRef> = emptyList(),
    val qaId: Long = 0L,
    val fbRating: Int = 0,                       // 1=有帮助 / -1=没帮助 / 0=未评价
    val images: List<AiAttImg> = emptyList(),    // 用户随问附带的图片（本地预览 + 多模态问答）
)

private data class AiModelOpt(val id: Long, val name: String, val scope: String)

private data class AiConv(val id: Long, val title: String, val updatedAt: String)

private data class PendingAgentAsk(
    val prompt: AgentAskPrompt,
    val deferred: CompletableDeferred<String>,
)

/**
 * AI 助手工作台（原生版）：
 * - 三模式切换：知识库检索（kb） / 通用对话（general） / 智能体 Agent（agent，12 项站内原生工具 + ReAct 步骤轨迹 + ask_user 交互确认）
 * - 运行耗时可视化：生成/执行期间实时计时，完成后常驻显示总耗时、思考耗时、Agent 步数与模型名称
 * - 知识库引用来源直达文章详情、回答一键复制、自由长按选词复制、赞/踩反馈与历史会话管理
 */
@Composable
fun AiChatScreen(
    onBack: () -> Unit,
    openRoute: (String) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val brandBrush = remember(primary, tertiary) {
        Brush.linearGradient(listOf(primary, tertiary))
    }

    val msgs = remember { mutableStateListOf<AiMsg>() }
    var convId by rememberSaveable { mutableStateOf<Long?>(null) }
    var input by rememberSaveable { mutableStateOf("") }
    val speak = com.kb.kbplatform.shell.ui.common.rememberSpeechToText { said ->
        input = if (input.isBlank()) said else input.trimEnd() + " " + said
    }
    var sending by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf("") }
    var initialLoading by remember { mutableStateOf(true) }
    var liveNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // 模型 / 模式（kb | general | agent）
    var models by remember { mutableStateOf<List<AiModelOpt>>(emptyList()) }
    var selectedModel by remember { mutableStateOf<AiModelOpt?>(null) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf("kb") }

    // Agent 询问用户（ask_user 工具）
    var pendingAsk by remember { mutableStateOf<PendingAgentAsk?>(null) }
    var askCustomInput by remember { mutableStateOf("") }

    // 历史会话
    var convOpen by remember { mutableStateOf(false) }
    var convs by remember { mutableStateOf<List<AiConv>>(emptyList()) }
    var convsLoading by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<AiConv?>(null) }
    var renameText by remember { mutableStateOf("") }

    // 多模态图片附件（最多 4 张，自动缩放压缩成 JPEG base64 dataURL）
    val pendingImages = remember { mutableStateListOf<AiAttImg>() }
    var encodingImage by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val remain = (4 - pendingImages.size).coerceAtLeast(0)
        if (remain <= 0) {
            Toast.makeText(ctx, "一次最多附带 4 张图片", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        encodingImage = true
        scope.launch {
            try {
                val added = withContext(Dispatchers.IO) {
                    uris.take(remain).mapNotNull { u ->
                        val bmp = ctx.contentResolver.openInputStream(u)?.use { ins ->
                            ImageDecode.decodeScaled(ins, ctx.cacheDir, maxEdge = 1280)
                        } ?: return@mapNotNull null
                        val baos = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 84, baos)
                        val bytes = baos.toByteArray()
                        if (bytes.size > 2_000_000) return@mapNotNull null
                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        AiAttImg(bitmap = bmp, dataUrl = "data:image/jpeg;base64,$b64")
                    }
                }
                pendingImages.addAll(added)
                if (added.isEmpty()) Toast.makeText(ctx, "图片过大或无法读取", Toast.LENGTH_SHORT).show()
            } finally {
                encodingImage = false
            }
        }
    }

    val loggedIn = TokenStore.token.collectAsState().value != null

    // 运行中每 100ms 刷新实时计时器（停止后自动释放协程，零后台耗电）
    LaunchedEffect(sending) {
        while (sending) {
            liveNowMs = System.currentTimeMillis()
            delay(100)
        }
    }

    LaunchedEffect(loggedIn) {
        if (!loggedIn) {
            initialLoading = false
            return@LaunchedEffect
        }
        try {
            val arr = KbApi.aiModels()
            models = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { o ->
                    AiModelOpt(
                        id = o.optLong("id"),
                        name = o.optString("name").ifBlank { o.optString("model") },
                        scope = o.optString("scope", "system"),
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }
        initialLoading = false
    }

    // 流式或 Agent 推进步骤时跟随滚到底部
    LaunchedEffect(
        msgs.size,
        msgs.lastOrNull()?.content?.length,
        msgs.lastOrNull()?.reasoning?.length,
        msgs.lastOrNull()?.steps?.size,
    ) {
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
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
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
                            content = o.optString("content"),
                            mode = o.optString("mode", "kb").ifBlank { "kb" },
                            modelName = o.optString("modelName"),
                            elapsedMs = o.optLong("latencyMs", 0L),
                            sources = parseSourcesArray(o.optJSONArray("sources")),
                            qaId = o.optLong("qaId", 0L),
                        )
                    }
                }
                msgs.clear()
                msgs.addAll(loaded)
                convId = id
                error = ""
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                error = e.message ?: "会话加载失败"
            } finally {
                sending = false
            }
        }
    }

    fun newChat() {
        pendingAsk?.deferred?.cancel()
        pendingAsk = null
        msgs.clear()
        convId = null
        error = ""
        input = ""
    }

    fun rateMessage(index: Int, rating: Int) {
        val m = msgs.getOrNull(index) ?: return
        if (m.qaId <= 0L) return
        val next = if (m.fbRating == rating) 0 else rating
        msgs[index] = m.copy(fbRating = next)
        scope.launch {
            runCatching { KbApi.aiFeedback(m.qaId, next) }
                .onSuccess {
                    val tip = when (next) {
                        1 -> "感谢反馈，已记录「有帮助」"
                        -1 -> "已收到反馈，我们会持续优化"
                        else -> "已取消评价"
                    }
                    Toast.makeText(ctx, tip, Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    msgs.getOrNull(index)?.let { cur -> msgs[index] = cur.copy(fbRating = m.fbRating) }
                    Toast.makeText(ctx, it.message ?: "反馈失败", Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun send(overrideQuestion: String? = null) {
        val rawQ = (overrideQuestion ?: input).trim()
        val hasImgs = overrideQuestion == null && pendingImages.isNotEmpty()
        if ((rawQ.isEmpty() && !hasImgs) || sending) return
        if (!loggedIn) {
            error = "请先登录后再使用 AI 助手"
            return
        }
        val activeMode = mode
        if (activeMode == "agent" && hasImgs) {
            error = "Agent 模式暂不支持图片附件，请切换到「知识库」或「通用」模式发送（图片已保留）"
            return
        }
        val q = rawQ.ifBlank { "请识别并说明这些图片的内容" }
        val sentImgs = if (hasImgs) pendingImages.toList() else emptyList()
        if (overrideQuestion == null) {
            input = ""
            if (hasImgs) pendingImages.clear()
        }
        error = ""
        val startedAt = System.currentTimeMillis()
        liveNowMs = startedAt
        msgs.add(AiMsg(role = "user", content = rawQ.ifBlank { "（看图提问）" }, mode = activeMode, images = sentImgs))
        msgs.add(
            AiMsg(
                role = "assistant",
                content = "",
                mode = activeMode,
                streaming = true,
                startedAtMs = startedAt,
                stepsOpen = activeMode == "agent",
            )
        )
        val idx = msgs.lastIndex
        sending = true

        if (activeMode == "agent") {
            // ---------- Agent 模式：原生 ReAct 引擎 + /ai/agent/step + /ai/agent/save ----------
            job = scope.launch {
                try {
                    val engine = AndroidAgentEngine(
                        onStepUpdate = { updatedSteps ->
                            msgs.getOrNull(idx)?.let { cur ->
                                msgs[idx] = cur.copy(steps = updatedSteps)
                            }
                        },
                        onAskUser = { prompt ->
                            val def = CompletableDeferred<String>()
                            askCustomInput = ""
                            pendingAsk = PendingAgentAsk(prompt, def)
                            try {
                                def.await()
                            } finally {
                                pendingAsk = null
                                askCustomInput = ""
                            }
                        },
                        onNavigateDoc = { docId, title ->
                            openRoute("post/$docId?title=${Uri.encode(title)}")
                        },
                        onNavigateShareDoc = { sid, did, title ->
                            openRoute("reader/$sid/$did?title=${Uri.encode(title)}")
                        },
                    )
                    val res = engine.run(q)
                    val totalMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    msgs.getOrNull(idx)?.let { cur ->
                        msgs[idx] = cur.copy(
                            content = res.answer.ifBlank { "（已完成，无文本输出）" },
                            modelName = "Agent 智能体",
                            streaming = false,
                            elapsedMs = totalMs,
                            steps = res.steps,
                            stepsOpen = false,
                            sources = res.sources,
                        )
                    }
                    // 落库到会话（与 Web / 桌面端共享历史记录）
                    runCatching {
                        val cid = convId ?: KbApi.aiCreateConversation(q.take(30)).optLong("id", 0L).takeIf { it > 0L }
                            ?.also { convId = it }
                        if (cid != null && res.answer.isNotBlank()) {
                            KbApi.aiAgentSave(cid, q, res.answer)
                        }
                    }
                } catch (e: CancellationException) {
                    pendingAsk?.deferred?.cancel()
                    pendingAsk = null
                    val totalMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    msgs.getOrNull(idx)?.let { cur ->
                        msgs[idx] = cur.copy(
                            content = cur.content.ifBlank { "已停止本次 Agent 任务。" },
                            modelName = "Agent 智能体",
                            streaming = false,
                            stopped = true,
                            elapsedMs = totalMs,
                            stepsOpen = false,
                        )
                    }
                    throw e
                } catch (e: Exception) {
                    val totalMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    val errText = (e as? ApiError)?.message ?: e.message ?: "Agent 执行失败"
                    msgs.getOrNull(idx)?.let { cur ->
                        msgs[idx] = cur.copy(
                            content = cur.content.ifBlank { "执行失败：$errText" },
                            modelName = "Agent 智能体",
                            streaming = false,
                            elapsedMs = totalMs,
                            stepsOpen = false,
                        )
                    }
                } finally {
                    pendingAsk = null
                    sending = false
                }
            }
            return
        }

        // ---------- 知识库 / 通用模式：SSE 流式问答 ----------
        val sysId = selectedModel?.takeIf { it.scope != "user" }?.id
        val userId = selectedModel?.takeIf { it.scope == "user" }?.id
        job = scope.launch {
            try {
                val res = KbApi.aiAskStream(
                    question = q,
                    conversationId = convId,
                    mode = activeMode,
                    modelId = sysId,
                    userModelId = userId,
                    images = sentImgs.map { it.dataUrl },
                    onDelta = { d ->
                        val cur = msgs[idx]
                        val firstToken = cur.content.isEmpty() && d.isNotEmpty()
                        msgs[idx] = cur.copy(
                            content = cur.content + d,
                            thinkMs = if (firstToken && cur.thinkMs == 0L && cur.reasoning.isNotEmpty()) {
                                System.currentTimeMillis() - startedAt
                            } else cur.thinkMs,
                            reasoningOpen = if (firstToken && cur.reasoning.isNotEmpty()) false else cur.reasoningOpen,
                        )
                    },
                    onReasoning = { r ->
                        val cur = msgs[idx]
                        msgs[idx] = cur.copy(reasoning = cur.reasoning + r)
                    },
                )
                convId = res.optLong("conversationId").takeIf { it > 0L } ?: convId
                val cur = msgs[idx]
                val finalText = cur.content.ifBlank {
                    res.optString("answer").ifBlank { "（暂无返回内容）" }
                }
                val wallMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                val serverLatency = res.optLong("latencyMs", 0L)
                val totalMs = if (serverLatency > 0L) serverLatency else wallMs
                val fullReasoning = if (cur.reasoning.isNotEmpty()) cur.reasoning else res.optString("reasoning")
                val finalThinkMs = when {
                    cur.thinkMs > 0L -> cur.thinkMs
                    fullReasoning.isNotEmpty() -> totalMs
                    else -> 0L
                }
                val srcs = parseSourcesArray(res.optJSONArray("sources"))
                msgs[idx] = cur.copy(
                    content = finalText,
                    modelName = res.optString("modelName").ifBlank { selectedModel?.name.orEmpty() },
                    streaming = false,
                    reasoning = fullReasoning,
                    thinkMs = finalThinkMs,
                    reasoningOpen = false,
                    elapsedMs = totalMs,
                    sources = srcs,
                    qaId = res.optLong("qaId", 0L),
                )
            } catch (e: CancellationException) {
                val wallMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                val cur = msgs.getOrNull(idx)
                if (cur != null) {
                    if (cur.content.isBlank() && cur.reasoning.isBlank()) {
                        msgs.removeAt(idx)
                    } else {
                        msgs[idx] = cur.copy(
                            streaming = false,
                            stopped = true,
                            reasoningOpen = false,
                            elapsedMs = wallMs,
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                val wallMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                val errMsg = (e as? ApiError)?.message ?: e.message ?: "请求失败，请检查网络"
                val cur = msgs[idx]
                msgs[idx] = cur.copy(
                    content = cur.content.ifBlank { "出错了：$errMsg" },
                    streaming = false,
                    reasoningOpen = false,
                    elapsedMs = wallMs,
                )
            } finally {
                sending = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // ---------- 顶栏：标题 + 历史会话 + 新建对话 ----------
        TopBar(title = "AI 助手", onBack = onBack) {
            IconButton(onClick = { loadConversations(); convOpen = true }) {
                Icon(Icons.Filled.History, contentDescription = "历史会话", modifier = Modifier.size(21.dp))
            }
            IconButton(onClick = { newChat() }, enabled = !sending) {
                Icon(Icons.Filled.Add, contentDescription = "新建对话", modifier = Modifier.size(22.dp))
            }
        }

        // ---------- 工作台控制栏：三模式分段切换（知识库 / 通用 / Agent）+ 模型胶囊 ----------
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 三模式等宽分段栏（对齐 Web & 桌面端）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                ModeSegmentButton(
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    label = "知识库",
                    selected = mode == "kb",
                    enabled = !sending,
                    modifier = Modifier.weight(1f),
                    onClick = { mode = "kb" },
                )
                ModeSegmentButton(
                    icon = Icons.Filled.AutoAwesome,
                    label = "通用",
                    selected = mode == "general",
                    enabled = !sending,
                    modifier = Modifier.weight(1f),
                    onClick = { mode = "general" },
                )
                ModeSegmentButton(
                    icon = Icons.Filled.SmartToy,
                    label = "Agent",
                    selected = mode == "agent",
                    enabled = !sending,
                    modifier = Modifier.weight(1f),
                    onClick = { mode = "agent" },
                )
            }

            // 模型选择行 / Agent 能力提示行
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (mode == "agent") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(KbGreen),
                        )
                        Text(
                            "站内 Agent 就绪 · 支持检索 / 写文档 / 画流程图 / 查邮件",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Box {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .border(
                                    0.7.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                    RoundedCornerShape(999.dp),
                                )
                                .clickable(enabled = !sending) { modelMenuOpen = true }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                (selectedModel?.name ?: "默认模型") +
                                    (selectedModel?.let { if (it.scope == "user") " · 我的" else "" } ?: ""),
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                Icons.Filled.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        DropdownMenu(expanded = modelMenuOpen, onDismissRequest = { modelMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("默认模型（智能路由）") },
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
                    Text(
                        if (mode == "kb") "结合文档库精准作答" else "自由问答与写作",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        // ---------- 主内容区：欢迎工作台 或 消息流 ----------
        when {
            initialLoading -> CenterHint("加载中…", loading = true)
            !loggedIn -> CenterHint("请先登录后再使用 AI 助手")
            msgs.isEmpty() -> AiWelcomeHero(
                mode = mode,
                brandBrush = brandBrush,
                enabled = !sending,
                onPickSuggestion = { send(it) },
                modifier = Modifier.weight(1f),
            )
            else -> LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(msgs) { i, m ->
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 10 },
                    ) {
                        if (m.role == "user") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Column(
                                    Modifier.widthIn(max = 300.dp),
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (m.images.isNotEmpty()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            m.images.take(4).forEach { att ->
                                                val imgBmp = remember(att.bitmap) { att.bitmap.asImageBitmap() }
                                                Image(
                                                    bitmap = imgBmp,
                                                    contentDescription = "已发送图片",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(72.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .border(0.7.dp, primary.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                                                        .clickable { previewBitmap = att.bitmap },
                                                )
                                            }
                                        }
                                    }
                                    if (m.content.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(18.dp, 6.dp, 18.dp, 18.dp))
                                                .background(brandBrush)
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                }
                            }
                        } else {
                            AiAssistantMessageCard(
                                m = m,
                                liveElapsedMs = if (m.streaming && m.startedAtMs > 0L) {
                                    (liveNowMs - m.startedAtMs).coerceAtLeast(0L)
                                } else m.elapsedMs,
                                brandBrush = brandBrush,
                                onToggleReasoning = {
                                    msgs.getOrNull(i)?.let { cur ->
                                        msgs[i] = cur.copy(reasoningOpen = !cur.reasoningOpen)
                                    }
                                },
                                onToggleSteps = {
                                    msgs.getOrNull(i)?.let { cur ->
                                        msgs[i] = cur.copy(stepsOpen = !cur.stepsOpen)
                                    }
                                },
                                onCopy = { copyAiText(ctx, m.content) },
                                onRate = { r -> rateMessage(i, r) },
                                onOpenSource = { src ->
                                    openRoute("post/${src.id}?title=${Uri.encode(src.title)}")
                                },
                            )
                        }
                    }
                }
            }
        }

        // ---------- Agent 询问用户交互卡片（ask_user 工具） ----------
        pendingAsk?.let { ask ->
            AgentAskUserBanner(
                prompt = ask.prompt,
                customInput = askCustomInput,
                onCustomInput = { askCustomInput = it },
                onAnswer = { ans ->
                    if (ans.isNotBlank()) ask.deferred.complete(ans.trim())
                },
            )
        }

        if (error.isNotBlank()) {
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        // ---------- 待发送图片缩略图预览条 ----------
        if (pendingImages.isNotEmpty() || encodingImage) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pendingImages.forEachIndexed { pi, att ->
                    val imgBmp = remember(att.bitmap) { att.bitmap.asImageBitmap() }
                    Box(Modifier.size(62.dp)) {
                        Image(
                            bitmap = imgBmp,
                            contentDescription = "待发送图片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                .clickable { previewBitmap = att.bitmap },
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(2.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(0xB8000000))
                                .clickable { pendingImages.removeAt(pi) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "移除图片", tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    }
                }
                if (encodingImage) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                }
            }
        }

        // ---------- 底部输入栏 ----------
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 图片附件按钮（看图问答，最多 4 张）
            IconButton(
                onClick = {
                    if (mode == "agent") {
                        Toast.makeText(ctx, "Agent 模式暂不支持图片，请切到知识库或通用模式识图", Toast.LENGTH_SHORT).show()
                    } else {
                        imagePicker.launch("image/*")
                    }
                },
                enabled = !sending && !encodingImage,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    Icons.Filled.Image,
                    contentDescription = "添加图片",
                    tint = if (pendingImages.isNotEmpty()) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp),
                )
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = {
                    Text(
                        when {
                            pendingImages.isNotEmpty() -> "输入关于图片的问题（可留空直接识别）"
                            mode == "agent" -> "描述一个任务，Agent 会调用工具完成…"
                            mode == "general" -> "输入任意问题，支持写作 / 代码 / 翻译…"
                            else -> "向知识库提问，精准检索文档作答…"
                        },
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                    focusedBorderColor = primary.copy(alpha = 0.65f),
                    unfocusedBorderColor = Color.Transparent,
                ),
                minLines = 1,
                maxLines = 4,
                textStyle = TextStyle(
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                trailingIcon = {
                    IconButton(onClick = speak, enabled = !sending) {
                        Icon(Icons.Filled.Mic, contentDescription = "语音输入", modifier = Modifier.size(20.dp))
                    }
                },
            )
            val canSend = (input.isNotBlank() || pendingImages.isNotEmpty()) && loggedIn && !sending
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .then(
                        when {
                            sending -> Modifier.background(KbRed.copy(alpha = 0.14f))
                            canSend -> Modifier.background(brandBrush)
                            else -> Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
                        }
                    )
                    .clickable(enabled = sending || canSend) {
                        if (sending) job?.cancel() else send()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (sending) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                    contentDescription = if (sending) "停止生成" else "发送",
                    tint = when {
                        sending -> KbRed
                        canSend -> Color.White
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }

    // ---------- 历史会话弹层 ----------
    if (convOpen) {
        AlertDialog(
            onDismissRequest = { convOpen = false },
            title = { Text("历史会话", fontWeight = FontWeight.SemiBold, fontSize = 16.sp) },
            text = {
                if (convsLoading) {
                    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    }
                } else if (convs.isEmpty()) {
                    Text("还没有会话记录", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(convs) { _, c ->
                            val isCurrent = convId == c.id
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isCurrent) primary.copy(alpha = 0.1f) else Color.Transparent
                                    )
                                    .clickable { openConversation(c.id) }
                                    .padding(vertical = 9.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        c.title,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isCurrent) primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        c.updatedAt.replace('T', ' ').take(16),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = {
                                    renameTarget = c
                                    renameText = c.title
                                }) {
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = "重命名会话",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        try {
                                            KbApi.aiDeleteConversation(c.id)
                                            convs = convs.filterNot { it.id == c.id }
                                            if (convId == c.id) newChat()
                                        } catch (e: Exception) {
                                            if (e is CancellationException) throw e
                                        }
                                    }
                                }) {
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = "删除会话",
                                        tint = KbRed,
                                        modifier = Modifier.size(18.dp),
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

    // ---------- 会话重命名弹窗 ----------
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名会话", fontWeight = FontWeight.SemiBold, fontSize = 15.sp) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(40) },
                    singleLine = true,
                    placeholder = { Text("输入会话标题") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameText.trim().isNotEmpty(),
                    onClick = {
                        val nextTitle = renameText.trim()
                        renameTarget = null
                        scope.launch {
                            runCatching { KbApi.aiRenameConversation(target.id, nextTitle) }
                                .onSuccess {
                                    convs = convs.map { if (it.id == target.id) it.copy(title = nextTitle) else it }
                                    Toast.makeText(ctx, "已重命名", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure {
                                    Toast.makeText(ctx, it.message ?: "重命名失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("取消") } },
        )
    }

    // ---------- 图片附件全屏预览 ----------
    previewBitmap?.let { bmp ->
        KbBitmapLightbox(
            bitmap = bmp,
            onDismiss = { previewBitmap = null },
        )
    }
}

@Composable
private fun ModeSegmentButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .clickable(enabled = enabled && !selected, onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiWelcomeHero(
    mode: String,
    brandBrush: Brush,
    enabled: Boolean,
    onPickSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (heroIcon, heroTitle, heroSub, suggestions) = when (mode) {
        "agent" -> Quad(
            Icons.Filled.SmartToy,
            "知识库 Agent 智能体",
            "自主规划步骤并调用站内工具完成任务",
            listOf(
                "检索知识库最近文档，帮我整理一份要点摘要",
                "画一个请假审批流程图并写入我的个人空间",
                "查一下我最近收到的邮件，总结重点事项",
                "列出我写过的文档并帮我起草一篇周报草稿",
            ),
        )
        "general" -> Quad(
            Icons.Filled.AutoAwesome,
            "通用 AI 助手",
            "自由问答、写作润色、代码排查与方案构思",
            listOf(
                "帮我把这段工作进展润色成结构化周报",
                "解释一下什么是间隔重复记忆法并给个计划表",
                "帮我写一份新项目上线前的检查清单",
            ),
        )
        else -> Quad(
            Icons.AutoMirrored.Filled.MenuBook,
            "知识库智能问答",
            "自动检索站内文档并附带原文出处链接",
            listOf(
                "知识库里的文档怎么检索最快？",
                "帮我总结知识库里最新的几篇文章要点",
                "系统里关于团队协作有哪些建议？",
            ),
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(brandBrush),
            contentAlignment = Alignment.Center,
        ) {
            Icon(heroIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(heroTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(4.dp))
        Text(heroSub, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (mode == "agent") {
            Spacer(Modifier.height(14.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                listOf("检索知识库", "读文档", "新建草稿", "画流程图", "查邮件", "我的文件", "交互确认").forEach { cap ->
                    Text(
                        cap,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        suggestions.forEach { q ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable(enabled = enabled) { onPickSuggestion(q) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        q,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiAssistantMessageCard(
    m: AiMsg,
    liveElapsedMs: Long,
    brandBrush: Brush,
    onToggleReasoning: () -> Unit,
    onToggleSteps: () -> Unit,
    onCopy: () -> Unit,
    onRate: (Int) -> Unit,
    onOpenSource: (AiSourceRef) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val isAgent = m.mode == "agent" || m.steps.isNotEmpty()

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(brandBrush),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (isAgent) Icons.Filled.SmartToy else Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            // 顶部身份与实时运行计时行
            Row(
                modifier = Modifier.padding(bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    when {
                        isAgent -> "Agent 智能体"
                        m.mode == "general" -> "AI 助手"
                        else -> "知识库 AI"
                    },
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                )
                if (m.streaming) {
                    ThinkingDot(primary)
                    Text(
                        "已运行 ${formatDurationMs(liveElapsedMs).ifBlank { "0.0s" }}",
                        fontSize = 11.sp,
                        color = primary,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }

            // Agent 步骤轨迹卡片（运行中自动展开，完成后折叠可随时点开回看）
            if (m.steps.isNotEmpty()) {
                AgentStepsCard(
                    steps = m.steps,
                    running = m.streaming,
                    expanded = m.stepsOpen,
                    onToggle = onToggleSteps,
                )
                Spacer(Modifier.height(7.dp))
            }

            // 深度思考卡片
            if (m.reasoning.isNotEmpty()) {
                ThinkingCard(
                    text = m.reasoning,
                    thinking = m.streaming && m.content.isEmpty(),
                    thinkMs = m.thinkMs,
                    expanded = m.reasoningOpen,
                    onToggle = onToggleReasoning,
                )
                if (m.content.isNotEmpty() || !m.streaming) Spacer(Modifier.height(7.dp))
            }

            // 回答正文气泡
            if (m.content.isNotEmpty() || !m.streaming) {
                Surface(
                    shape = RoundedCornerShape(6.dp, 16.dp, 16.dp, 16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    SelectionContainer {
                        Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
                            MarkdownLite(m.content)
                        }
                    }
                }
            } else if (m.reasoning.isEmpty() && m.steps.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(6.dp, 16.dp, 16.dp, 16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        ThinkingDots(primary)
                    }
                }
            }

            // 引用来源文档（点击直达文章详情页）
            if (m.sources.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("引用来源（${m.sources.size}）", fontSize = 11.sp, color = dim)
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    m.sources.take(6).forEach { s ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(primary.copy(alpha = 0.09f))
                                .border(0.6.dp, primary.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                                .clickable { onOpenSource(s) }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Article,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                s.title,
                                fontSize = 11.5.sp,
                                color = primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 210.dp),
                            )
                        }
                    }
                }
            }

            // 完成后底栏：运行耗时胶囊 + 模型名 + 复制 + 赞/踩反馈
            if (!m.streaming && m.content.isNotBlank()) {
                Spacer(Modifier.height(7.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // 运行时间徽章（常驻可见）
                    if (m.elapsedMs > 0L) {
                        val timeText = buildString {
                            append("耗时 ")
                            append(formatDurationMs(m.elapsedMs))
                            if (m.steps.isNotEmpty()) append(" · ${m.steps.size} 步")
                            if (m.stopped) append(" · 已停止")
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(Icons.Filled.Schedule, contentDescription = null, tint = dim, modifier = Modifier.size(12.dp))
                            Text(
                                timeText,
                                fontSize = 10.5.sp,
                                color = dim,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                    if (m.modelName.isNotBlank()) {
                        Text(
                            m.modelName,
                            fontSize = 10.5.sp,
                            color = dim,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    // 复制全文
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onCopy)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "复制", tint = primary, modifier = Modifier.size(12.dp))
                        Text("复制", fontSize = 11.sp, color = primary)
                    }
                    // 赞 / 踩（本轮问答含 qaId 时展示）
                    if (m.qaId > 0L) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (m.fbRating == 1) primary.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { onRate(1) }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                if (m.fbRating == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                contentDescription = "有帮助",
                                tint = if (m.fbRating == 1) primary else dim,
                                modifier = Modifier.size(12.dp),
                            )
                            Text("有用", fontSize = 10.5.sp, color = if (m.fbRating == 1) primary else dim)
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (m.fbRating == -1) KbRed.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { onRate(-1) }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                if (m.fbRating == -1) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                                contentDescription = "没帮助",
                                tint = if (m.fbRating == -1) KbRed else dim,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentStepsCard(
    steps: List<AgentStepItem>,
    running: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val doneCount = steps.count { it.done }
    val title = if (running) {
        "Agent 执行中 · 第 ${steps.size} 步"
    } else {
        "Agent 已执行 ${steps.size} 步（点此${if (expanded) "收起" else "回看轨迹"}）"
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(primary.copy(alpha = 0.07f))
            .border(0.7.dp, primary.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (running) {
                CircularProgressIndicator(
                    color = primary,
                    strokeWidth = 1.8.dp,
                    modifier = Modifier.size(13.dp),
                )
            } else {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = KbGreen, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.width(7.dp))
            Text(
                title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (doneCount > 0 && !running) {
                Text(
                    "$doneCount/$doneCount",
                    fontSize = 10.5.sp,
                    color = dim,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = dim,
                modifier = Modifier.size(17.dp).rotate(if (expanded) 180f else 0f),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(140)) + expandVertically(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            Column(
                Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                steps.forEachIndexed { idx, st ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (st.done) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = KbGreen.copy(alpha = 0.85f),
                                modifier = Modifier.size(12.dp),
                            )
                        } else {
                            CircularProgressIndicator(
                                color = primary,
                                strokeWidth = 1.6.dp,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                        Text(
                            "${idx + 1}. ${st.text}",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (st.done && st.durationMs > 0L) {
                            Text(
                                formatDurationMs(st.durationMs),
                                fontSize = 10.5.sp,
                                color = dim,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentAskUserBanner(
    prompt: AgentAskPrompt,
    customInput: String,
    onCustomInput: (String) -> Unit,
    onAnswer: (String) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.SmartToy, contentDescription = null, tint = primary, modifier = Modifier.size(16.dp))
                Text("Agent 需要你确认", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = primary)
            }
            Text(prompt.question, fontSize = 13.5.sp, color = MaterialTheme.colorScheme.onSurface, lineHeight = 20.sp)
            if (prompt.options.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    prompt.options.forEach { opt ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(primary.copy(alpha = 0.12f))
                                .border(0.7.dp, primary.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                                .clickable { onAnswer(opt) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(opt, fontSize = 12.5.sp, color = primary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = customInput,
                    onValueChange = onCustomInput,
                    placeholder = { Text("或直接输入你的答复…", fontSize = 12.5.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = customInput.isNotBlank(),
                    onClick = { onAnswer(customInput) },
                ) { Text("确认") }
            }
        }
    }
}

@Composable
private fun ThinkingCard(
    text: String,
    thinking: Boolean,
    thinkMs: Long,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val durationLabel = if (thinkMs > 0L) formatDurationMs(thinkMs) else "1.0s"
    val title = if (thinking) {
        "正在深度思考…" + (if (text.isNotEmpty()) " · ${text.length} 字" else "")
    } else {
        "已深度思考（$durationLabel · ${text.length} 字）"
    }
    val scroll = rememberScrollState()
    LaunchedEffect(text.length) { if (thinking) scroll.scrollTo(scroll.maxValue) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .clickable { onToggle() }
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (thinking) {
                ThinkingDot(primary)
            } else {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = primary.copy(alpha = 0.85f),
                    modifier = Modifier.size(14.dp),
                )
            }
            Spacer(Modifier.size(7.dp))
            Text(
                title,
                fontSize = 12.sp,
                color = dim,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = if (expanded) "收起思考过程" else "展开思考过程",
                tint = dim.copy(alpha = 0.7f),
                modifier = Modifier.size(17.dp).rotate(if (expanded) 180f else 0f),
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
                    .verticalScroll(scroll),
            )
        }
    }
}

@Composable
private fun ThinkingDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "think")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(850), repeatMode = RepeatMode.Reverse),
        label = "thinkAlpha",
    )
    Box(Modifier.size(7.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
}

@Composable
private fun ThinkingDots(color: Color) {
    Row(
        Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThinkingDot(color)
        Spacer(Modifier.size(5.dp))
        ThinkingDot(color)
        Spacer(Modifier.size(5.dp))
        ThinkingDot(color)
    }
}
