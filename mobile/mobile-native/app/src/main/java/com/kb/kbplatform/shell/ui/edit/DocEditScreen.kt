/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.edit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.OfflineCache
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.web.WebScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class EditorMode { NATIVE, MOBILE_WEB, COLLAB }

/**
 * 共享文档编辑页（双引擎架构）：
 * 1. **原生速编（NATIVE）**：零 WebView、秒开、绝不白屏闪退。直接调用 `/api/doc-shares/{sid}/docs/{did}`
 *    读写，支持标题、H1/H2/H3、粗体、斜体、列表、待办、引用、代码块、分割线，并输出 TipTap 兼容的语义 HTML；
 *    普通纯文本文档默认直进原生速编；
 * 2. **网页轻编（MOBILE_WEB）**：`/m/doc/{sid}/{did}/edit?embed=1`，含图片/表格的富文本文档默认进入，
 *    保留完整图文排版；
 * 3. **实时协同（COLLAB）**：`/doc-shares/{sid}?doc={did}&embed=1`，流程图/导图/在线表格默认进入；
 * - 任意模式均可在顶栏一键互切，WebView 遇网络/设备异常时也能一键切回原生速编，彻底杜绝「打不开编辑器」。
 */
@Composable
fun DocEditScreen(
    shareId: Long,
    docId: Long,
    titleHint: String,
    docType: String = "",
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = rememberCoroutineScope()

    var loadingMeta by remember(shareId, docId) { mutableStateOf(true) }
    var loadError by remember(shareId, docId) { mutableStateOf("") }
    var reloadTick by remember(shareId, docId) { mutableIntStateOf(0) }

    var resolvedDocType by remember(shareId, docId) { mutableStateOf(docType) }
    var myPerm by remember(shareId, docId) { mutableStateOf("") }
    var spaceArchived by remember(shareId, docId) { mutableStateOf(false) }
    var secNoCapture by remember(shareId, docId) { mutableStateOf(false) }
    var hasRichEmbeds by remember(shareId, docId) { mutableStateOf(false) }

    var nativeTitle by remember(shareId, docId) { mutableStateOf(titleHint) }
    var nativeBody by remember(shareId, docId) { mutableStateOf(TextFieldValue("")) }
    var dirty by remember(shareId, docId) { mutableStateOf(false) }
    var saving by remember(shareId, docId) { mutableStateOf(false) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var modeMenuOpen by remember { mutableStateOf(false) }

    val initialCanvas = remember(docType) {
        docType.uppercase() in setOf("MINDMAP", "FLOWCHART", "SHEET")
    }
    var mode by remember(shareId, docId) {
        mutableStateOf(if (initialCanvas) EditorMode.COLLAB else EditorMode.NATIVE)
    }
    var userPickedMode by remember(shareId, docId) { mutableStateOf(false) }

    LaunchedEffect(shareId, docId, reloadTick) {
        loadingMeta = true
        loadError = ""
        try {
            val d = KbApi.getShareDoc(shareId, docId)
            spaceArchived = runCatching { KbApi.getShare(shareId).str("status").equals("ARCHIVED", ignoreCase = true) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrDefault(false)
            val t = d.str("title").ifBlank { titleHint }
            val content = d.str("content")
            val dt = d.str("docType").ifBlank { docType }
            val perm = d.str("myPerm")
            resolvedDocType = dt
            myPerm = perm
            secNoCapture = d.optBoolean("noCapture", false)

            val lower = content.lowercase()
            val isCanvas = dt.uppercase() in setOf("MINDMAP", "FLOWCHART", "SHEET")
            val rich = lower.contains("<img") || lower.contains("<table") ||
                lower.contains("<video") || lower.contains("<iframe") ||
                lower.contains("data-type=\"flowchart") || lower.contains("data-type=\"mindmap") ||
                lower.contains("data-type=\"sheet")
            hasRichEmbeds = rich || isCanvas

            nativeTitle = t
            nativeBody = TextFieldValue(htmlToEditableMarkdown(content))
            dirty = false

            if (!userPickedMode) {
                mode = when {
                    isCanvas -> EditorMode.COLLAB
                    rich -> EditorMode.MOBILE_WEB
                    else -> EditorMode.NATIVE
                }
            }
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "获取文档信息失败"
        } finally {
            loadingMeta = false
        }
    }

    DisposableEffect(secNoCapture) {
        val act = ctx.findHostActivity()
        if (secNoCapture) {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (secNoCapture) {
                act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    fun openExternalBrowser() {
        val url = AppConfig.effectiveBaseUrl + "/doc-shares/$shareId?doc=$docId"
        runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            Toast.makeText(ctx, "未找到可用的系统浏览器", Toast.LENGTH_SHORT).show()
        }
    }

    val canWrite = !spaceArchived && (myPerm.isBlank() || myPerm.uppercase() in setOf("OWNER", "ADMIN", "WRITE", "EDIT"))

    fun saveNative(exitAfter: Boolean = false) {
        if (saving) return
        if (!canWrite) {
            Toast.makeText(
                ctx,
                if (spaceArchived) "该空间已归档（只读封存），无法保存" else "你对这篇文档仅有只读权限，无法保存",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        saving = true
        val finalTitle = nativeTitle.trim().ifBlank { "未命名文档" }
        val finalHtml = editableMarkdownToHtml(nativeBody.text)
        cs.launch {
            try {
                KbApi.updateShareDoc(shareId, docId, finalTitle, finalHtml)
                withContext(Dispatchers.IO) {
                    OfflineCache.saveDocContent(ctx, shareId, docId, finalTitle, finalHtml)
                }
                dirty = false
                Toast.makeText(ctx, "已保存", Toast.LENGTH_SHORT).show()
                if (exitAfter) onBack()
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, "保存失败：${e.message ?: "请检查网络或权限"}", Toast.LENGTH_LONG).show()
            } finally {
                saving = false
            }
        }
    }

    fun requestBack() {
        if (mode == EditorMode.NATIVE && dirty) {
            showLeaveConfirm = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = mode == EditorMode.NATIVE && dirty) {
        showLeaveConfirm = true
    }

    // 元数据尚未加载完且尚未手动切模式：展示极速加载态（一般 <100ms），避免错误闪切 WebView
    if (loadingMeta && !userPickedMode) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            TopBar(title = titleHint.ifBlank { "编辑文档" }, onBack = onBack)
            CenterHint("正在打开编辑器…", loading = true)
        }
        return
    }

    if (mode != EditorMode.NATIVE) {
        val targetPath = if (mode == EditorMode.COLLAB) {
            "/doc-shares/$shareId?doc=$docId&embed=1"
        } else {
            "/m/doc/$shareId/$docId/edit?embed=1"
        }
        WebScreen(
            path = targetPath,
            title = nativeTitle.ifBlank { titleHint.ifBlank { "编辑文档" } },
            onBack = onBack,
            extraActions = {
                TextButton(onClick = {
                    userPickedMode = true
                    mode = EditorMode.NATIVE
                }) {
                    Text("切原生", fontSize = 12.5.sp)
                }
                TextButton(onClick = {
                    userPickedMode = true
                    mode = if (mode == EditorMode.COLLAB) EditorMode.MOBILE_WEB else EditorMode.COLLAB
                }) {
                    Text(if (mode == EditorMode.COLLAB) "轻编" else "协同", fontSize = 12.5.sp)
                }
                Box {
                    IconButton(onClick = { modeMenuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "更多", modifier = Modifier.size(19.dp))
                    }
                    DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("改用原生速编（免加载）") },
                            onClick = { modeMenuOpen = false; userPickedMode = true; mode = EditorMode.NATIVE }
                        )
                        DropdownMenuItem(
                            text = { Text("在系统浏览器中打开") },
                            onClick = { modeMenuOpen = false; openExternalBrowser() }
                        )
                    }
                }
            },
            extraFallbackAction = {
                OutlinedButton(onClick = {
                    userPickedMode = true
                    mode = EditorMode.NATIVE
                }) {
                    Text("改用原生速编（无需网页）")
                }
            }
        )
        return
    }

    // ---------- 原生速编模式（Compose 原生编辑器，0 WebView、秒开、绝不白屏） ----------
    fun insertSnippet(prefix: String, suffix: String = "", placeholder: String = "") {
        val v = nativeBody
        val text = v.text
        val start = v.selection.min.coerceIn(0, text.length)
        val end = v.selection.max.coerceIn(start, text.length)
        val selected = text.substring(start, end)
        val inner = selected.ifEmpty { placeholder }
        val replacement = prefix + inner + suffix
        val next = text.substring(0, start) + replacement + text.substring(end)
        val cursor = if (selected.isEmpty() && placeholder.isNotEmpty()) {
            TextRange(start + prefix.length, start + prefix.length + placeholder.length)
        } else {
            TextRange(start + replacement.length)
        }
        nativeBody = TextFieldValue(next, cursor)
        dirty = true
    }

    fun insertLinePrefix(prefix: String) {
        val v = nativeBody
        val text = v.text
        val cur = v.selection.start.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', (cur - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val next = text.substring(0, lineStart) + prefix + text.substring(lineStart)
        nativeBody = TextFieldValue(next, TextRange((cur + prefix.length).coerceAtMost(next.length)))
        dirty = true
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .imePadding()
    ) {
        TopBar(
            title = if (dirty) "编辑文档 · 未保存" else "编辑文档",
            onBack = { requestBack() },
            actions = {
                TextButton(
                    enabled = !saving && canWrite && loadError.isEmpty(),
                    onClick = { saveNative(exitAfter = false) }
                ) {
                    if (saving) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("保存", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
                Box {
                    IconButton(onClick = { modeMenuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "切换编辑模式", modifier = Modifier.size(19.dp))
                    }
                    DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("切到网页富文本编辑") },
                            onClick = { modeMenuOpen = false; userPickedMode = true; mode = EditorMode.MOBILE_WEB }
                        )
                        DropdownMenuItem(
                            text = { Text("切到实时协同画布") },
                            onClick = { modeMenuOpen = false; userPickedMode = true; mode = EditorMode.COLLAB }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("在系统浏览器中打开") },
                            onClick = { modeMenuOpen = false; openExternalBrowser() }
                        )
                    }
                }
            }
        )

        if (loadError.isNotEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("无法载入文档正文", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(loadError, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { reloadTick++ }) { Text("重试") }
                    OutlinedButton(onClick = { userPickedMode = true; mode = EditorMode.MOBILE_WEB }) {
                        Text("尝试网页编辑")
                    }
                }
            }
        } else {
            if (!canWrite) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFEF2F2))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        if (spaceArchived) "该空间已归档（只读封存），无法保存修改"
                        else "你对这篇文档仅有只读权限，无法保存修改",
                        fontSize = 12.sp,
                        color = Color(0xFFB91C1C),
                        fontWeight = FontWeight.Medium
                    )
                }
            } else if (hasRichEmbeds) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFFFBEB))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "该文档包含图片/表格或画布块，原生模式保存仅保留文本排版；如需完整编辑请切协同或网页模式。",
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = Color(0xFF92400E),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "切协同",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { userPickedMode = true; mode = EditorMode.COLLAB }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                // 标题输入
                BasicTextField(
                    value = nativeTitle,
                    onValueChange = { nativeTitle = it; dirty = true },
                    enabled = canWrite,
                    singleLine = false,
                    maxLines = 3,
                    textStyle = TextStyle(
                        fontSize = 22.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth()) {
                            if (nativeTitle.isEmpty()) {
                                Text(
                                    "输入文档标题…",
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                )

                // 正文输入（自动增高 + 流畅光标）
                BasicTextField(
                    value = nativeBody,
                    onValueChange = {
                        if (it.text != nativeBody.text) dirty = true
                        nativeBody = it
                    },
                    enabled = canWrite,
                    textStyle = TextStyle(
                        fontSize = 16.sp,
                        lineHeight = 27.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth().padding(bottom = 140.dp)) {
                            if (nativeBody.text.isEmpty()) {
                                Text(
                                    "开始写作… 支持 # 标题、**粗体**、- 列表、> 引用、``` 代码块",
                                    fontSize = 15.5.sp,
                                    lineHeight = 25.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 底部快捷格式条 + 字数统计
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .border(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                if (canWrite) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FormatChip("H1") { insertLinePrefix("# ") }
                        FormatChip("H2") { insertLinePrefix("## ") }
                        FormatChip("粗体") { insertSnippet("**", "**", "重点文字") }
                        FormatChip("斜体") { insertSnippet("*", "*", "斜体") }
                        FormatChip("列表") { insertLinePrefix("- ") }
                        FormatChip("待办") { insertLinePrefix("- [ ] ") }
                        FormatChip("引用") { insertLinePrefix("> ") }
                        FormatChip("代码") { insertSnippet("\n```\n", "\n```\n", "代码片段") }
                        FormatChip("分割线") { insertSnippet("\n---\n") }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val charCount = remember(nativeBody.text) {
                        nativeBody.text.count { !it.isWhitespace() }
                    }
                    Text(
                        "原生速编 · $charCount 字",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (canWrite) {
                        Text(
                            if (saving) "保存中…" else if (dirty) "点击右上角或此处保存" else "已同步",
                            fontSize = 11.5.sp,
                            fontWeight = if (dirty) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (dirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = dirty && !saving) { saveNative(exitAfter = false) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text("有未保存的修改", fontWeight = FontWeight.SemiBold) },
            text = { Text("离开前要保存这篇共享文档吗？", fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { showLeaveConfirm = false; saveNative(exitAfter = true) }) {
                    Text("保存并退出", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showLeaveConfirm = false; onBack() }) {
                        Text("放弃修改", color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { showLeaveConfirm = false }) { Text("继续编辑") }
                }
            }
        )
    }
}

@Composable
private fun FormatChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .border(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

// ---------- 轻量语义 HTML ↔ Markdown 双向转换（与 TipTap HTML 输出兼容） ----------

private fun unescapeHtmlEntities(s: String): String =
    s.replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&amp;", "&")

private fun escapeHtml(s: String): String =
    s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

internal fun htmlToEditableMarkdown(rawHtml: String): String {
    if (rawHtml.isBlank()) return ""
    var s = rawHtml
        .replace("\r\n", "\n")
        .replace(Regex("<pre[^>]*><code[^>]*>(.*?)</code></pre>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "\n```\n${unescapeHtmlEntities(m.groupValues[1].trim('\n'))}\n```\n"
        }
        .replace(Regex("<h1[^>]*>(.*?)</h1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "\n# ${stripInlineTagsToMd(m.groupValues[1]).trim()}\n"
        }
        .replace(Regex("<h2[^>]*>(.*?)</h2>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "\n## ${stripInlineTagsToMd(m.groupValues[1]).trim()}\n"
        }
        .replace(Regex("<h3[^>]*>(.*?)</h3>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "\n### ${stripInlineTagsToMd(m.groupValues[1]).trim()}\n"
        }
        .replace(Regex("<blockquote[^>]*>(.*?)</blockquote>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            val inner = stripInlineTagsToMd(m.groupValues[1]).trim()
            "\n" + inner.lines().joinToString("\n") { "> $it" } + "\n"
        }
        .replace(Regex("<li[^>]*data-checked=\"true\"[^>]*>(.*?)</li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "\n- [x] ${stripInlineTagsToMd(m.groupValues[1]).trim()}"
        }
        .replace(Regex("<li[^>]*data-checked=\"false\"[^>]*>(.*?)</li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "\n- [ ] ${stripInlineTagsToMd(m.groupValues[1]).trim()}"
        }
        .replace(Regex("<li[^>]*>(.*?)</li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "\n- ${stripInlineTagsToMd(m.groupValues[1]).trim()}"
        }
        .replace(Regex("<hr[^>]*/?>", RegexOption.IGNORE_CASE), "\n---\n")
        .replace(Regex("<br[^>]*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</p\\s*>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<p[^>]*>", RegexOption.IGNORE_CASE), "")
    s = stripInlineTagsToMd(s)
    return s.replace(Regex("\n{3,}"), "\n\n").trim()
}

private fun stripInlineTagsToMd(s: String): String {
    val t = s
        .replace(Regex("<(strong|b)[^>]*>(.*?)</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "**${m.groupValues[2]}**"
        }
        .replace(Regex("<(em|i)[^>]*>(.*?)</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "*${m.groupValues[2]}*"
        }
        .replace(Regex("<code[^>]*>(.*?)</code>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))) { m ->
            "`${m.groupValues[1]}`"
        }
        .replace(Regex("<[^>]*>"), "")
    return unescapeHtmlEntities(t)
}

private fun inlineMdToHtml(raw: String): String {
    var out = escapeHtml(raw)
    out = out.replace(Regex("`([^`]+)`")) { m -> "<code>${m.groupValues[1]}</code>" }
    out = out.replace(Regex("\\*\\*(.+?)\\*\\*")) { m -> "<strong>${m.groupValues[1]}</strong>" }
    out = out.replace(Regex("(?<!\\*)\\*([^*]+)\\*(?!\\*)")) { m -> "<em>${m.groupValues[1]}</em>" }
    return out
}

internal fun editableMarkdownToHtml(text: String): String {
    if (text.isBlank()) return "<p></p>"
    val lines = text.replace("\r\n", "\n").lines()
    val sb = StringBuilder()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.startsWith("```") -> {
                i++
                val codeLines = mutableListOf<String>()
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines += lines[i]
                    i++
                }
                if (i < lines.size) i++
                sb.append("<pre><code>").append(escapeHtml(codeLines.joinToString("\n"))).append("</code></pre>")
            }
            trimmed == "---" || trimmed == "***" -> {
                sb.append("<hr>")
                i++
            }
            trimmed.startsWith("### ") -> {
                sb.append("<h3>").append(inlineMdToHtml(trimmed.removePrefix("### "))).append("</h3>")
                i++
            }
            trimmed.startsWith("## ") -> {
                sb.append("<h2>").append(inlineMdToHtml(trimmed.removePrefix("## "))).append("</h2>")
                i++
            }
            trimmed.startsWith("# ") -> {
                sb.append("<h1>").append(inlineMdToHtml(trimmed.removePrefix("# "))).append("</h1>")
                i++
            }
            trimmed.startsWith("> ") -> {
                val quotes = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith("> ")) {
                    quotes += inlineMdToHtml(lines[i].trim().removePrefix("> "))
                    i++
                }
                sb.append("<blockquote><p>").append(quotes.joinToString("<br>")).append("</p></blockquote>")
            }
            trimmed.startsWith("- [ ] ") || trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ") -> {
                sb.append("<ul data-type=\"taskList\">")
                while (i < lines.size) {
                    val cur = lines[i].trim()
                    val checked = when {
                        cur.startsWith("- [x] ") || cur.startsWith("- [X] ") -> true
                        cur.startsWith("- [ ] ") -> false
                        else -> break
                    }
                    val itemText = cur.substring(6)
                    sb.append("<li data-type=\"taskItem\" data-checked=\"$checked\"><p>")
                        .append(inlineMdToHtml(itemText)).append("</p></li>")
                    i++
                }
                sb.append("</ul>")
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                sb.append("<ul>")
                while (i < lines.size) {
                    val cur = lines[i].trim()
                    if (!cur.startsWith("- ") && !cur.startsWith("* ")) break
                    sb.append("<li><p>").append(inlineMdToHtml(cur.substring(2))).append("</p></li>")
                    i++
                }
                sb.append("</ul>")
            }
            Regex("^\\d+\\.\\s+.*").matches(trimmed) -> {
                sb.append("<ol>")
                while (i < lines.size) {
                    val cur = lines[i].trim()
                    val m = Regex("^\\d+\\.\\s+(.*)").matchEntire(cur) ?: break
                    sb.append("<li><p>").append(inlineMdToHtml(m.groupValues[1])).append("</p></li>")
                    i++
                }
                sb.append("</ol>")
            }
            trimmed.isEmpty() -> {
                i++
            }
            else -> {
                sb.append("<p>").append(inlineMdToHtml(line)).append("</p>")
                i++
            }
        }
    }
    return sb.toString().ifBlank { "<p></p>" }
}
