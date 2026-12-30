/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.reader

import com.kb.kbplatform.shell.str
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.view.WindowManager
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.Bookmarks
import com.kb.kbplatform.shell.data.HistoryStore
import com.kb.kbplatform.shell.data.OfflineCache
import com.kb.kbplatform.shell.ui.common.KbImageLightbox
import com.kb.kbplatform.shell.ui.common.LightboxImage
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 原生文档阅读器（正文级离线核心）：
 * 在线打开 → GET 文档 JSON → 正文缓存到本地（上限 100 篇，超量丢最旧）→ WebView 渲染；
 * 断网打开 → 直接读缓存，秒开可读。图片等外链资源离线时不可见（正文文字完整）。
 * 「编辑」进入 WebView 协同编辑页（Tiptap 能力不受影响）。
 */
// 内嵌对象/嵌入标签：编译期常量，别在每次重组时重新编译正则（正文可能有几十 KB）
private val OBJECT_BLOCK_RE = Regex("<object[^>]*>.*?</object>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val EMBED_TAG_RE = Regex("<embed[^>]*/?>", RegexOption.IGNORE_CASE)

@Composable
fun DocReaderScreen(
    shareId: Long,
    docId: Long,
    titleHint: String,
    onBack: () -> Unit,
    onEdit: (docType: String) -> Unit = {},
    onOpenDoc: (Long, Long, String) -> Unit = { _, _, _ -> }
) {
    val ctx = LocalContext.current
    val cs = rememberCoroutineScope()
    var title by remember { mutableStateOf(titleHint) }
    var html by remember { mutableStateOf<String?>(null) }
    var docType by remember { mutableStateOf("") }
    var myPerm by remember { mutableStateOf("") }
    var spaceArchived by remember { mutableStateOf(false) }
    var secNoCopy by remember { mutableStateOf(false) }
    var secNoCapture by remember { mutableStateOf(false) }
    var secWatermark by remember { mutableStateOf(false) }
    var secNoExport by remember { mutableStateOf(false) }
    var docNoCopy by remember { mutableStateOf(false) }
    var docNoCapture by remember { mutableStateOf(false) }
    var docWatermark by remember { mutableStateOf(false) }
    var docNoExport by remember { mutableStateOf(false) }
    var spaceNoCopy by remember { mutableStateOf(false) }
    var spaceNoCapture by remember { mutableStateOf(false) }
    var spaceWatermark by remember { mutableStateOf(false) }
    var spaceNoExport by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var updatedAt by remember { mutableStateOf("") }
    var refreshKey by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    // 外部分享链接（生成/更新/撤销，免登录只读 /s/{token}）
    var showShare by remember { mutableStateOf(false) }
    // 文档级权限（单篇覆盖空间权限）
    var showPerm by remember { mutableStateOf(false) }
    // 文档安全属性设置对话框（仅管理员可见）
    var showSecurity by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var exportingOffice by remember { mutableStateOf(false) }
    var previewImages by remember(shareId, docId) { mutableStateOf<Pair<List<LightboxImage>, Int>?>(null) }
    // 双链：本文引用 / 引用本文（可选信息，失败不打断阅读）
    var linkOut by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var linkBack by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    // 离线状态：打开即自动缓存，这里提供显式确认入口
    var offlineSaved by remember(shareId, docId) { mutableStateOf(false) }

    val isAdminDoc = myPerm.uppercase() == "OWNER" || myPerm.uppercase() == "ADMIN"
    val canEditDoc = !spaceArchived && (myPerm.isBlank() || myPerm.uppercase() in setOf("OWNER", "ADMIN", "WRITE", "EDIT"))
    val anySec = secNoCopy || secNoCapture || secWatermark || secNoExport
    val anyFromSpace = spaceNoCopy || spaceNoCapture || spaceWatermark || spaceNoExport
    val canExport = !secNoExport || isAdminDoc
    val viewerName = remember {
        TokenStore.info.value?.str("displayName").orEmpty()
            .ifBlank { TokenStore.username.value }
            .ifBlank { "内部文档" }
    }

    // Android 系统级防截屏 / 防录屏：开启 FLAG_SECURE 后系统截屏、录屏及最近任务缩略图全部黑屏保护，离开即解除
    DisposableEffect(secNoCapture) {
        val act = ctx.findActivity()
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

    fun openExternalOffice(format: String) {
        if (!canExport) {
            Toast.makeText(ctx, "该文档已由管理员设为禁止导出", Toast.LENGTH_SHORT).show()
            return
        }
        if (exportingOffice) return
        exportingOffice = true
        cs.launch {
            try {
                val safeTitle = title.ifBlank { "doc-$docId" }
                    .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]+"), "_")
                    .trim()
                    .take(40)
                    .ifBlank { "document" }
                val dir = java.io.File(ctx.filesDir, "office_export").apply { mkdirs() }
                val outFile = java.io.File(dir, "$safeTitle.$format")
                KbApi.exportShareDocOffice(shareId, docId, format, outFile)
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                val mime = if (format == "xlsx") {
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                } else {
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching {
                    ctx.startActivity(Intent.createChooser(intent, "选择 WPS / Office 打开"))
                }.onFailure {
                    Toast.makeText(ctx, "已保存到本地，未检测到可打开 .${format} 的应用（可安装 WPS）", Toast.LENGTH_LONG).show()
                }
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "导出失败", Toast.LENGTH_SHORT).show()
            } finally {
                exportingOffice = false
            }
        }
    }

    LaunchedEffect(shareId, docId, refreshKey) {
        if (refreshKey > 0) refreshing = true else loading = true
        error = ""
        docType = ""
        // 刷新时先清掉上一次的双链：这次只拿到正文、双链接口失败时不能还挂着旧数据（约束见下方注释）
        linkOut = emptyList()
        linkBack = emptyList()
        try {
            val d: JSONObject = KbApi.getShareDoc(shareId, docId)
            spaceArchived = runCatching { KbApi.getShare(shareId).str("status").equals("ARCHIVED", ignoreCase = true) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrDefault(false)
            // 必须用 str()：Android 的 optString 对 JSON null 返回字面量 "null"，
            // 图块文档（正文只有一个空壳 img，或服务端 content 为空）会因此把整篇正文
            // 渲染成一行 "null"（外部测试 N155）。
            val t = d.str("title").ifBlank { titleHint }
            val c = d.str("content")
            title = t
            html = c
            docType = d.str("docType")
            myPerm = d.str("myPerm")
            secNoCopy = d.optBoolean("noCopy", false)
            secNoCapture = d.optBoolean("noCapture", false)
            secWatermark = d.optBoolean("watermark", false)
            secNoExport = d.optBoolean("noExport", false)
            spaceNoCopy = d.optBoolean("spaceNoCopy", false)
            spaceNoCapture = d.optBoolean("spaceNoCapture", false)
            spaceWatermark = d.optBoolean("spaceWatermark", false)
            spaceNoExport = d.optBoolean("spaceNoExport", false)
            docNoCopy = if (d.has("docNoCopy")) d.optBoolean("docNoCopy", false) else (secNoCopy && !spaceNoCopy)
            docNoCapture = if (d.has("docNoCapture")) d.optBoolean("docNoCapture", false) else (secNoCapture && !spaceNoCapture)
            docWatermark = if (d.has("docWatermark")) d.optBoolean("docWatermark", false) else (secWatermark && !spaceWatermark)
            docNoExport = if (d.has("docNoExport")) d.optBoolean("docNoExport", false) else (secNoExport && !spaceNoExport)
            updatedAt = d.str("updatedAt")
            offline = false
            withContext(Dispatchers.IO) {
                OfflineCache.saveDocContent(ctx, shareId, docId, t, c)
                HistoryStore.record(ctx, shareId, docId, t)   // 浏览历史（对标套壳 history store）
            }
            offlineSaved = true
            // 双链（可选）：拿不到就保持空，不显示该区域
            try {
                KbApi.docLinks(shareId, docId)?.let { lk ->
                    fun arr(key: String): List<JSONObject> {
                        val a = lk.optJSONArray(key) ?: return emptyList()
                        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                    }
                    linkOut = arr("out")
                    linkBack = arr("back")
                }
            } catch (e: java.util.concurrent.CancellationException) {
                throw e   // 页面离开 / refreshKey 变化时让协程正常取消，别当成「双链拿不到」
            } catch (e: Exception) {
                // 双链失败不打断阅读
            }
        } catch (e: java.util.concurrent.CancellationException) {
            throw e   // 结构化并发：取消不能被当成网络失败，否则会去读离线缓存覆盖新数据
        } catch (e: Exception) {
            // 网络失败 → 落离线缓存（IO 线程读取，防大文件阻塞主线程）
            val cached = withContext(Dispatchers.IO) { OfflineCache.loadDocContent(ctx, shareId, docId) }
            if (cached != null) {
                title = cached.title.ifBlank { titleHint }
                html = cached.content
                offline = true
                error = ""
            } else {
                error = e.message ?: "加载失败，且无离线缓存"
            }
        } finally {
            loading = false
            refreshing = false
        }
    }

    val bookmarked = remember(title) { Bookmarks.isBookmarked(ctx, shareId, docId) }
    LaunchedEffect(shareId, docId) {
        offlineSaved = withContext(Dispatchers.IO) { OfflineCache.isDocCached(ctx, shareId, docId) }
    }

    // 从编辑页返回时自动刷新，保证刚保存的内容立刻同步到阅读页
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var wasPaused by remember(shareId, docId) { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, shareId, docId) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> wasPaused = true
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    if (wasPaused && !loading && !refreshing) {
                        wasPaused = false
                        refreshKey++
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(title = title, onBack = onBack, actions = {
            IconButton(onClick = {
                val h = html
                if (!h.isNullOrBlank()) {
                    cs.launch {
                        withContext(Dispatchers.IO) {
                            OfflineCache.saveDocContent(ctx, shareId, docId, title, h)
                        }
                        offlineSaved = true
                        Toast.makeText(ctx, "已保存到离线阅读", Toast.LENGTH_SHORT).show()
                    }
                }
            }) {
                Icon(
                    if (offlineSaved) Icons.Filled.CloudDone else Icons.Filled.Download,
                    contentDescription = if (offlineSaved) "已离线" else "存离线",
                    modifier = Modifier.size(18.dp)
                )
            }
            TextButton(onClick = {
                Bookmarks.toggle(ctx, shareId, docId, title)
            }) { Text(if (bookmarked) "★" else "☆", fontSize = 15.sp) }
            if (canEditDoc) {
                TextButton(onClick = {
                    onEdit(docType)
                }) { Text("编辑", fontWeight = FontWeight.Medium, fontSize = 14.sp) }
            }
            Box {
                IconButton(onClick = { moreMenuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多操作", modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                    if (isAdminDoc) {
                        DropdownMenuItem(
                            text = { Text(if (anySec) "安全属性（保护中）" else "安全属性", fontWeight = FontWeight.Medium) },
                            onClick = { moreMenuOpen = false; showSecurity = true }
                        )
                    }
                    if (canExport) {
                        DropdownMenuItem(
                            text = { Text(if (exportingOffice) "正在导出 Word…" else "用 WPS / Word 打开 (.docx)") },
                            enabled = !exportingOffice,
                            onClick = { moreMenuOpen = false; openExternalOffice("docx") }
                        )
                        DropdownMenuItem(
                            text = { Text(if (exportingOffice) "正在导出表格…" else "用 WPS 表格 / Excel 打开 (.xlsx)") },
                            enabled = !exportingOffice,
                            onClick = { moreMenuOpen = false; openExternalOffice("xlsx") }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("外部分享链接") },
                        onClick = { moreMenuOpen = false; showShare = true }
                    )
                    DropdownMenuItem(
                        text = { Text("文档成员权限") },
                        onClick = { moreMenuOpen = false; showPerm = true }
                    )
                    DropdownMenuItem(
                        text = { Text(if (refreshing) "刷新中…" else "刷新正文") },
                        enabled = !refreshing,
                        onClick = { moreMenuOpen = false; if (!refreshing) refreshKey++ }
                    )
                }
            }
        })

        // 文档安全属性提示条（防截屏/禁止复制/水印/禁止导出）
        if (anySec) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFFFFBEB))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    buildString {
                        append(if (anyFromSpace) "🛡 空间保护 · " else "🛡 ")
                        val tags = mutableListOf<String>()
                        if (secNoCapture) tags += "系统级防截屏/录屏"
                        if (secNoCopy) tags += "禁止复制"
                        if (secWatermark) tags += "个人水印"
                        if (secNoExport) tags += "禁止导出"
                        append(tags.joinToString(" · "))
                    },
                    fontSize = 11.5.sp,
                    color = Color(0xFF92400E),
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                if (isAdminDoc) {
                    Text(
                        "设置",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showSecurity = true }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // 最后更新时间（离线时给出缓存提示，连网后点顶部「刷新」即可重新缓存）
        val stamp = formatDateTime(updatedAt)
        if (stamp.isNotBlank() && !offline) {
            Text(
                "更新于 $stamp",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }

        if (offline) {
            Text(
                "📴 离线阅读（连网后打开可刷新并重新缓存）",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        val canvasKindLabel = when (docType.uppercase()) {
            "MINDMAP" -> "思维导图"
            "FLOWCHART" -> "流程图"
            "SHEET" -> "在线表格"
            else -> null
        }
        when {
            loading -> CenterHint("加载中…", loading = true)
            error.isNotEmpty() -> CenterHint(error)
            html?.isBlank() == true && canvasKindLabel != null ->
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    Text(
                        "这篇文档为「$canvasKindLabel」，画布数据保存在协同状态中",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.Button(onClick = { onEdit(docType) }) {
                        Text("打开协同画布查看")
                    }
                }
            html?.isBlank() == true ->
                CenterHint("这篇文档还没有正文。图块（导图/流程图/表格）请到网页端或编辑页查看")
            html != null -> Box(Modifier.weight(1f).fillMaxWidth()) {
                // 纯文本类正文（段落/标题/列表/粗体/链接）**原生渲染**，滚动/选中/深色/字体缩放都跟系统走；
                // 只有含图片/表格/视频/iframe 的文档才交给 WebView（原生文本渲染画不出这些）
                val pieces = androidx.compose.runtime.remember(html) {
                    com.kb.kbplatform.shell.ui.diagram.DiagramParser.split(html!!)
                }
                val hasDiagram = pieces.any {
                    it is com.kb.kbplatform.shell.ui.diagram.DocPiece.Diagram ||
                        it is com.kb.kbplatform.shell.ui.diagram.DocPiece.DiagramShell
                }
                val plainEmpty = !hasDiagram && canvasKindLabel != null &&
                    html!!.replace(Regex("<[^>]*>"), "").replace("&nbsp;", " ").isBlank()
                when {
                    plainEmpty -> Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Text(
                            "这篇文档为「$canvasKindLabel」，画布数据保存在协同状态中",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
                        androidx.compose.material3.Button(onClick = { onEdit(docType) }) {
                            Text("打开协同画布查看")
                        }
                    }
                    // 有图块（含「没有 data 的空壳」）：原生混排渲染，空壳给占位卡而不是空白 WebView
                    hasDiagram -> NativeDocContent(pieces, allowCopy = !secNoCopy, onEdit = { if (canEditDoc) onEdit(docType) })
                    needsRichWebView(html!!) -> ReaderWebView(
                        contentHtml = html!!,
                        allowCopy = !secNoCopy,
                        onPreviewImage = { imgs, idx -> previewImages = imgs to idx },
                    )
                    else -> NativeHtmlText(html!!, allowCopy = !secNoCopy)
                }
                if (secWatermark || secNoCapture) {
                    AndroidWatermarkOverlay(viewerName = viewerName)
                }
            }
        }

        // 双链条（有才显示）：本文引用 / 引用本文，点一下跳到对应文档
        if (!loading && error.isEmpty() && (linkOut.isNotEmpty() || linkBack.isNotEmpty())) {
            DocLinksBar(linkOut, linkBack, onOpenDoc)
        }
    }

    if (showShare) {
        ShareLinkDialog(
            shareId = shareId,
            docId = docId,
            docTitle = title,
            onClose = { showShare = false }
        )
    }

    if (showPerm) {
        DocPermDialog(
            shareId = shareId,
            docId = docId,
            docTitle = title,
            onClose = { showPerm = false }
        )
    }

    if (showSecurity) {
        DocSecurityDialog(
            shareId = shareId,
            docId = docId,
            docTitle = title,
            initNoCopy = docNoCopy,
            initNoCapture = docNoCapture,
            initWatermark = docWatermark,
            initNoExport = docNoExport,
            spaceNoCopy = spaceNoCopy,
            spaceNoCapture = spaceNoCapture,
            spaceWatermark = spaceWatermark,
            spaceNoExport = spaceNoExport,
            onClose = { showSecurity = false },
            onSaved = { res ->
                secNoCopy = res.optBoolean("noCopy", false)
                secNoCapture = res.optBoolean("noCapture", false)
                secWatermark = res.optBoolean("watermark", false)
                secNoExport = res.optBoolean("noExport", false)
                spaceNoCopy = res.optBoolean("spaceNoCopy", spaceNoCopy)
                spaceNoCapture = res.optBoolean("spaceNoCapture", spaceNoCapture)
                spaceWatermark = res.optBoolean("spaceWatermark", spaceWatermark)
                spaceNoExport = res.optBoolean("spaceNoExport", spaceNoExport)
                docNoCopy = if (res.has("docNoCopy")) res.optBoolean("docNoCopy", false) else (secNoCopy && !spaceNoCopy)
                docNoCapture = if (res.has("docNoCapture")) res.optBoolean("docNoCapture", false) else (secNoCapture && !spaceNoCapture)
                docWatermark = if (res.has("docWatermark")) res.optBoolean("docWatermark", false) else (secWatermark && !spaceWatermark)
                docNoExport = if (res.has("docNoExport")) res.optBoolean("docNoExport", false) else (secNoExport && !spaceNoExport)
                showSecurity = false
                Toast.makeText(ctx, "安全属性已更新", Toast.LENGTH_SHORT).show()
            }
        )
    }

    previewImages?.let { (imgs, idx) ->
        KbImageLightbox(
            images = imgs,
            initialIndex = idx,
            onDismiss = { previewImages = null },
        )
    }
}

/**
 * 原生混排正文：普通段落走 AnnotatedString.fromHtml，图块走 NativeDiagram（Compose 绘制）。
 * 这样流程图/思维导图在原生壳里是「真·原生渲染」，不再依赖 WebView。
 */
@Composable
private fun NativeDocContent(
    pieces: List<com.kb.kbplatform.shell.ui.diagram.DocPiece>,
    allowCopy: Boolean = true,
    onEdit: () -> Unit = {}
) {
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            pieces.forEach { piece ->
                when (piece) {
                    is com.kb.kbplatform.shell.ui.diagram.DocPiece.Html -> {
                        val styled = remember(piece.html) { safeFromHtml(piece.html) }
                        if (styled.text.isNotBlank()) {
                            Text(
                                text = styled,
                                fontSize = 16.sp,
                                lineHeight = 28.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    is com.kb.kbplatform.shell.ui.diagram.DocPiece.Diagram -> DisableSelection {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = piece.title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            com.kb.kbplatform.shell.ui.diagram.NativeDiagram(piece.data)
                        }
                    }
                    is com.kb.kbplatform.shell.ui.diagram.DocPiece.DiagramShell -> DisableSelection {
                        DiagramShellCard(piece.kind, piece.title, onEdit)
                    }
                }
            }
        }
    }
    if (allowCopy) SelectionContainer { content() } else content()
}

private val READER_TAG_RE = Regex("<a\\b[^>]*>|</a>|<img\\b[^>]*>", RegexOption.IGNORE_CASE)
private val READER_IMG_SRC_RE = Regex("\\ssrc=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val READER_IMG_ALT_RE = Regex("\\salt=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)

/**
 * 在保持 WebView 禁用 JS 的前提下，把正文里的 <img>（非表情、不在 <a> 内）套上站内安全协议
 * `kbimg://preview?i=N`，由 WebViewClient.shouldOverrideUrlLoading 拦截后拉起原生全屏灯箱。
 */
private fun wrapClickableReaderImages(html: String): Pair<String, List<LightboxImage>> {
    val images = ArrayList<LightboxImage>()
    val sb = StringBuilder(html.length + 128)
    var lastEnd = 0
    var anchorDepth = 0
    for (m in READER_TAG_RE.findAll(html)) {
        val tag = m.value
        val lower = tag.lowercase()
        if (lower.startsWith("<a")) {
            anchorDepth++
            continue
        }
        if (lower.startsWith("</a")) {
            if (anchorDepth > 0) anchorDepth--
            continue
        }
        if (anchorDepth > 0 || lower.contains("kb-emoji")) continue
        val src = READER_IMG_SRC_RE.find(tag)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (src.isEmpty() || src.contains("/emojis/", ignoreCase = true)) continue
        val alt = READER_IMG_ALT_RE.find(tag)?.groupValues?.getOrNull(1).orEmpty()
        val idx = images.size
        images.add(LightboxImage(url = src, caption = alt))
        sb.append(html, lastEnd, m.range.first)
        sb.append("<a href=\"kbimg://preview?i=").append(idx)
            .append("\" style=\"display:inline-block;max-width:100%;text-decoration:none;border:0\">")
            .append(tag)
            .append("</a>")
        lastEnd = m.range.last + 1
    }
    if (lastEnd == 0) return html to images
    sb.append(html, lastEnd, html.length)
    return sb.toString() to images
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ReaderWebView(
    contentHtml: String,
    allowCopy: Boolean = true,
    onPreviewImage: (List<LightboxImage>, Int) -> Unit = { _, _ -> },
) {
    // 正文是后端产出的 HTML 片段；外链资源（图片/上传文件）用后端绝对地址解析
    val base = AppConfig.effectiveBaseUrl
    val latestOnPreview by rememberUpdatedState(onPreviewImage)
    val latestAllowCopy by rememberUpdatedState(allowCopy)
    val prepared = remember(contentHtml, base, allowCopy) {
        // 图块（流程图/思维导图/表格）的数据在 data 属性里，靠 Vue Flow 在网页端绘制；
        // 这里是关闭 JS 的静态模板，原样塞进去只会是一个空 div（用户看到「空白」）。
        // 统一替换成可读的占位块，至少让人知道这里有什么、去哪里看。
        val safeHtml = contentHtml
            .replace(Regex("<div[^>]*data-type=\"[^\"]*\"[^>]*>.*?</div>", RegexOption.DOT_MATCHES_ALL)) { m ->
                val kind = Regex("data-type=\"([^\"]*)\"").find(m.value)?.groupValues?.get(1).orEmpty()
                val label = when {
                    kind.contains("flowchart") -> "流程图"
                    kind.contains("mindmap") -> "思维导图"
                    kind.contains("sheet") -> "表格"
                    else -> "图形块"
                }
                "<div style=\"margin:10px 0;padding:14px 16px;border:1px dashed #c7d2fe;border-radius:10px;" +
                    "background:#f5f7ff;color:#4338ca;font-size:14px;line-height:1.7\">" +
                    "📊 <b>$label</b><br><span style=\"color:#6b7280;font-size:13px\">" +
                    "该图形需要在 App 编辑页或网页端查看（静态阅读页不加载绘图组件）</span></div>"
            }
        // N137（文档阅读入口图片 3/3 不显示）：正文里的图全部带 loading="lazy"。
        // Android WebView 在 loadDataWithBaseURL 的 data 文档里不会触发懒加载的可见性判定，
        // 图片请求根本不会发出 → 页面上只剩 alt 文字和一片空白（23 显示「▲＋alt」、5119/5120 空白区）。
        // 一篇文档的正文图通常个位数，去掉 lazy 让它立即加载，比在 data 文档里跟 IntersectionObserver 较劲可靠。
        val eager = safeHtml.replace(Regex("\\sloading=[\"']lazy[\"']", RegexOption.IGNORE_CASE), "")
        // 相对路径补绝对前缀：共享文档里的图与音视频常写成 src="/uploads/..."，
        // 靠 loadDataWithBaseURL 的 base 解析虽然理论可行，但 WebView 在 data: 文档里
        // 对相对子资源的处理各版本不一致，直接补成绝对地址最稳。
        val absolutized = Regex("(<(?:img|video|audio|source)[^>]*\\ssrc=)([\"'])(/(?!/)[^\"']*)\\2", RegexOption.IGNORE_CASE)
            .replace(eager) { m -> m.groupValues[1] + "\"" + base + m.groupValues[3] + "\"" }

        // 没有 src 的 <img>（图块专属文档的空壳就是 <img alt="思维导图" class="kb-diagram-snapshot">）：
        // WebView 只会画一个空框，外部测试描述成「[OBJ] 占位」（N137）。
        // 换成可读的图块提示卡，至少让人知道这里是什么、去哪看。
        val noSrcFixed = Regex("<img(?![^>]*\\ssrc=)[^>]*>", RegexOption.IGNORE_CASE).replace(absolutized) { m ->
            val alt = Regex("alt=[\"']([^\"']*)[\"']").find(m.value)?.groupValues?.get(1).orEmpty()
            val label = alt.ifBlank { "图表" }
            "<div style=\"margin:10px 0;padding:14px 16px;border:1px dashed #c7d2fe;border-radius:10px;" +
                "background:#f5f7ff;color:#4338ca;font-size:14px;line-height:1.7\">" +
                "📊 <b>$label</b><br><span style=\"color:#6b7280;font-size:13px\">" +
                "该图块需要在 App 编辑页或网页端查看（静态阅读页不加载绘图组件）</span></div>"
        }

        fun buildAttachmentCardHtml(rawTag: String, fallbackLabel: String): String {
            val rawUrl = Regex("\\s(?:data|src)=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(rawTag)?.groupValues?.get(1)?.trim().orEmpty()
            val absUrl = when {
                rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true) -> rawUrl
                rawUrl.startsWith("//") -> "https:$rawUrl"
                rawUrl.startsWith("/") -> base.trimEnd('/') + rawUrl
                else -> ""
            }
            if (absUrl.isEmpty()) {
                return "<div style=\"margin:10px 0;padding:12px 14px;border:1px dashed #c7d2fe;border-radius:10px;" +
                    "background:#f5f7ff;color:#4338ca;font-size:14px\">📎 $fallbackLabel</div>"
            }
            val seg = runCatching { android.net.Uri.decode(android.net.Uri.parse(absUrl).lastPathSegment.orEmpty()) }
                .getOrDefault("").ifBlank { "内嵌附件" }
            val safeName = seg.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            val href = "kbatt://open?u=" + android.net.Uri.encode(absUrl)
            return "<a href=\"$href\" style=\"display:block;text-decoration:none;margin:10px 0;padding:12px 14px;" +
                "border:1px solid #d1d5db;border-radius:10px;background:#f8fafc;color:#111827;font-size:14px;line-height:1.6\">" +
                "📎 <b>$safeName</b><br><span style=\"color:#2563eb;font-size:12.5px\">点击调用系统应用打开或下载查看 →</span></a>"
        }

        val cleaned = noSrcFixed
            .replace(OBJECT_BLOCK_RE) { m -> buildAttachmentCardHtml(m.value, "内嵌对象（PDF / Office 附件）") }
            .replace(EMBED_TAG_RE) { m -> buildAttachmentCardHtml(m.value, "内嵌附件") }

        val (linkedHtml, imgs) = wrapClickableReaderImages(cleaned)
        val noCopyCss = if (!allowCopy) {
            "body, body * { -webkit-user-select: none !important; user-select: none !important; -webkit-touch-callout: none !important; }"
        } else ""
        val doc = """
            <!doctype html><html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              body { font-family: sans-serif; font-size: 16px; line-height: 1.75;
                     color: #1f2937; padding: 14px 16px 40px; margin: 0; }
              img, video { max-width: 100%; height: auto; border-radius: 6px; }
              table { border-collapse: collapse; max-width: 100%; }
              td, th { border: 1px solid #d1d5db; padding: 4px 8px; }
              a { color: #409eff; }
              blockquote { margin: 8px 0; padding: 4px 12px; border-left: 3px solid #c7d2fe; color: #4b5563; }
              pre { background: #f3f4f6; padding: 10px; border-radius: 8px; overflow-x: auto; }
              $noCopyCss
            </style></head>
            <body>$linkedHtml</body></html>
        """.trimIndent()
        doc to imgs
    }
    val doc = prepared.first
    val latestImages by rememberUpdatedState(prepared.second)
    var renderGone by remember { mutableStateOf(false) }
    var webViewInitError by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    val docKey = remember(doc) { doc.length to doc.hashCode() }

    if (webViewInitError != null) {
        NativeHtmlText(contentHtml, allowCopy = allowCopy)
        return
    }

    if (renderGone) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("正文渲染进程被系统回收", fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(10.dp))
            androidx.compose.material3.Button(onClick = { renderGone = false; reloadTick++ }) { Text("重新加载正文") }
        }
        return
    }

    androidx.compose.runtime.key(reloadTick) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            try {
                WebView(ctx).apply {
                    settings.javaScriptEnabled = false
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: android.webkit.WebResourceRequest,
                        ): Boolean {
                            val u = request.url
                            if (u.scheme == "kbimg") {
                                val idx = u.getQueryParameter("i")?.toIntOrNull() ?: 0
                                val imgs = latestImages
                                if (imgs.isNotEmpty()) latestOnPreview(imgs, idx.coerceIn(0, imgs.lastIndex))
                                return true
                            }
                            if (u.scheme == "kbatt") {
                                val target = u.getQueryParameter("u").orEmpty()
                                if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
                                    val opened = runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(target)))
                                    }.isSuccess
                                    if (!opened) Toast.makeText(ctx, "未找到可打开该附件的应用", Toast.LENGTH_SHORT).show()
                                }
                                return true
                            }
                            if (u.scheme == "http" || u.scheme == "https") {
                                val p = u.path.orEmpty().lowercase()
                                val isExternalFile = p.contains("/uploads/") ||
                                    listOf(".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".zip", ".rar", ".mp4", ".mp3", ".wav")
                                        .any { p.endsWith(it) }
                                if (isExternalFile) {
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, u)) }
                                    return true
                                }
                            }
                            return false
                        }

                        override fun onReceivedError(
                            view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError
                        ) {
                            android.util.Log.w("KbReader", "资源加载失败 ${request.url} : ${error.description}")
                        }

                        override fun onRenderProcessGone(
                            view: WebView,
                            detail: android.webkit.RenderProcessGoneDetail?
                        ): Boolean {
                            android.util.Log.w("KbReader", "阅读页 WebView 渲染进程已回收，已拦截防闪退")
                            renderGone = true
                            runCatching {
                                (view.parent as? android.view.ViewGroup)?.removeView(view)
                                view.destroy()
                            }
                            return true
                        }
                    }
                    settings.loadsImagesAutomatically = true
                    settings.blockNetworkImage = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    setOnLongClickListener { !latestAllowCopy }
                }
            } catch (e: Throwable) {
                android.util.Log.w("KbReader", "初始化阅读 WebView 失败，降级原生渲染", e)
                webViewInitError = e.message ?: "WebView 不可用"
                android.view.View(ctx)
            }
        },
        onRelease = { view ->
            if (view is WebView) {
                runCatching {
                    view.stopLoading()
                    (view.parent as? android.view.ViewGroup)?.removeView(view)
                    view.removeAllViews()
                    view.destroy()
                }
            }
        }
    ) { view ->
        // 用轻量 key 比对避免把整篇大 HTML 挂在 view.tag 上滞留内存，也防止弹关灯箱触发重载滚回顶部
        if (view is WebView && !renderGone && view.tag != docKey) {
            view.tag = docKey
            runCatching {
                view.loadDataWithBaseURL(base + "/", doc, "text/html", "utf-8", null)
            }.onFailure {
                webViewInitError = it.message ?: "加载正文失败"
            }
        }
    }
    }
}

/**
 * 外部分享链接（文档级，能管理该文档的人才能生成/撤销）。
 *
 * 后端：`GET|POST|DELETE /doc-shares/{sid}/docs/{docId}/public-link`，POST body `{password?, expireDays?, noCopy}`；
 * 返回 `enabled/token/hasPassword/expireAt/noCopy/views`。访问地址是 Web 端 `/s/{token}`（免登录只读，
 * 有密码要输密码），撤销后历史链接立即 404。有效期 0 = 永久。
 */
@Composable
private fun ShareLinkDialog(shareId: Long, docId: Long, docTitle: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val cs = androidx.compose.runtime.rememberCoroutineScope()
    var info by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var pwd by remember { mutableStateOf("") }
    var days by remember { mutableIntStateOf(0) }
    var noCopy by remember { mutableStateOf(false) }

    LaunchedEffect(tick) {
        loading = true
        err = ""
        try {
            val v = KbApi.shareLinkInfo(shareId, docId)
            info = v
            noCopy = v.optBoolean("noCopy", false)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "分享状态加载失败"
        } finally {
            loading = false
        }
    }

    val tok = info?.optString("token").orEmpty()
    val enabled = info?.optBoolean("enabled", false) == true && tok.isNotBlank()
    val url = if (enabled) AppConfig.effectiveBaseUrl.trimEnd('/') + "/s/" + tok else ""

    fun copyLink() {
        runCatching {
            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("share-link", url))
            note = "链接已复制"
        }.onFailure { note = "复制失败：${it.message}" }
    }

    fun openLink() {
        runCatching {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }.onFailure { note = "打开失败：${it.message}" }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("外部分享链接", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "「" + docTitle.ifBlank { "当前文档" } + "」· 拿到链接的人无需登录即可只读打开",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                when {
                    loading -> CenterHint("加载中…", loading = true)
                    err.isNotEmpty() -> CenterHint(err)
                    else -> {
                        if (url.isNotBlank()) {
                            Text(
                                "访问地址",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            Text(url, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.padding(top = 2.dp)) {
                                TextButton(onClick = { copyLink() }) { Text("复制", fontSize = 12.sp) }
                                TextButton(onClick = { openLink() }) { Text("打开", fontSize = 12.sp) }
                            }
                            Text(
                                buildString {
                                    append(if (info?.optBoolean("hasPassword", false) == true) "需要密码" else "无密码")
                                    append(" · ")
                                    append(
                                        if (info?.optString("expireAt").orEmpty().isNotBlank())
                                            "有效期至 " + formatDateTime(info?.optString("expireAt"))
                                        else "永久有效"
                                    )
                                    if (info?.optBoolean("noCopy", false) == true) append(" · 禁止复制")
                                    append(" · 已浏览 " + (info?.optLong("views", 0) ?: 0) + " 次")
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedTextField(
                            value = pwd,
                            onValueChange = { pwd = it },
                            label = { Text("访问密码（留空 = 无密码）", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        )
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("有效期：", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (d in listOf(0, 7, 30, 90)) {
                                KbChip(if (d == 0) "永久" else d.toString() + " 天", selected = days == d, onClick = { days = d })
                                Spacer(Modifier.size(4.dp))
                            }
                        }
                        Row(Modifier.padding(top = 2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("复制限制：", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            KbChip("允许", selected = !noCopy, onClick = { noCopy = false })
                            Spacer(Modifier.size(4.dp))
                            KbChip("禁止复制", selected = noCopy, onClick = { noCopy = true })
                        }
                        Row(Modifier.padding(top = 6.dp)) {
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    cs.launch {
                                        try {
                                            info = KbApi.saveShareLink(shareId, docId, pwd.ifBlank { null }, days, noCopy)
                                            note = if (url.isBlank()) "已开启外部分享" else "已更新设置（链接不变）"
                                            pwd = ""
                                            tick++
                                        } catch (e: Exception) {
                                            if (e is kotlinx.coroutines.CancellationException) throw e
                                            note = e.message ?: "生成失败"
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            ) { Text(if (busy) "提交中…" else if (url.isBlank()) "生成链接" else "更新设置", fontSize = 12.sp) }
                            if (url.isNotBlank()) {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        busy = true
                                        cs.launch {
                                            try {
                                                KbApi.revokeShareLink(shareId, docId)
                                                info = null
                                                note = "已撤销，历史链接立即失效"
                                                tick++
                                            } catch (e: Exception) {
                                                if (e is kotlinx.coroutines.CancellationException) throw e
                                                note = e.message ?: "撤销失败"
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                ) {
                                    Text("撤销链接", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("关闭") }
        }
    )
}

/**
 * 文档级权限（单篇覆盖空间权限）。
 *
 * 后端：`GET /doc-shares/{sid}/docs/{docId}/members` →
 * `[{userId,username,displayName,avatar,spacePermission,permission,override}]`（`spacePermission` 为 null = 已不在空间）；
 * `PUT …/members/{userId} {permission}` 传**与空间权限相同**的值 = 清除单篇设置（返回 `cleared=true`，回退继承）；
 * `DELETE …/members/{userId}` 直接恢复继承。仅「能管理该文档」的人可查/可改，其余 403 原文透出。
 */
@Composable
private fun DocPermDialog(shareId: Long, docId: Long, docTitle: String, onClose: () -> Unit) {
    val cs = androidx.compose.runtime.rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var busyId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(tick) {
        loading = true
        err = ""
        try {
            rows = KbApi.docMembers(shareId, docId).let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "文档权限加载失败"
        } finally {
            loading = false
        }
    }

    fun setPerm(uid: Long, perm: String) {
        busyId = uid
        cs.launch {
            try {
                val r = KbApi.setDocMember(shareId, docId, uid, perm)
                note = if (r.optBoolean("cleared", false))
                    "已恢复继承（与空间权限同为「" + permLabelOf(perm) + "」）"
                else "已把这篇文档的权限设为「" + permLabelOf(perm) + "」"
                tick++
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                note = e.message ?: "改权限失败"
            } finally {
                busyId = null
            }
        }
    }

    fun inherit(uid: Long) {
        busyId = uid
        cs.launch {
            try {
                KbApi.clearDocMember(shareId, docId, uid)
                note = "已恢复继承空间权限"
                tick++
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                note = e.message ?: "恢复继承失败"
            } finally {
                busyId = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("文档权限", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "「" + docTitle.ifBlank { "当前文档" } + "」· 单篇可覆盖空间权限；选回与空间相同的档位即自动恢复继承",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                when {
                    loading -> CenterHint("加载中…", loading = true)
                    err.isNotEmpty() -> CenterHint(err)
                    rows.isEmpty() -> CenterHint("这个空间还没有其他成员\n先在「成员」里邀请")
                    else -> androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(top = 4.dp)
                    ) {
                        items(rows.size) { idx ->
                            val m = rows[idx]
                            val uid = m.optLong("userId", 0)
                            val name = m.optString("displayName").ifBlank {
                                m.optString("username").ifBlank { "用户 " + uid }
                            }
                            val spacePerm = m.optString("spacePermission").ifBlank { null }
                            val perm = m.optString("permission").ifBlank { "READ" }
                            val override = m.optBoolean("override", false)
                            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Text(name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "空间：" + permLabelOf(spacePerm ?: "无") +
                                        (if (override) " · 本篇单独设置" else ""),
                                    fontSize = 11.sp,
                                    color = if (override) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    for (p in listOf("READ", "WRITE", "ADMIN")) {
                                        KbChip(
                                            permLabelOf(p),
                                            selected = perm.uppercase() == p,
                                            onClick = { if (busyId != uid && perm.uppercase() != p) setPerm(uid, p) }
                                        )
                                        Spacer(Modifier.size(4.dp))
                                    }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        enabled = busyId != uid && override,
                                        onClick = { inherit(uid) }
                                    ) { Text("继承", fontSize = 11.sp) }
                                }
                            }
                            androidx.compose.material3.HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("关闭") }
        }
    )
}

/** READ / WRITE / ADMIN / OWNER 的中文名（与桌面/成员管理同口径） */
private fun permLabelOf(perm: String): String = when (perm.uppercase()) {
    "OWNER" -> "所有者"
    "ADMIN" -> "可管理"
    "WRITE", "EDIT" -> "可编辑"
    "READ", "VIEW" -> "只读"
    else -> perm.lowercase()
}

/**
 * 底部双链条：`out` = 本文引用，`back` = 引用本文。
 * 数据来自 `/docs/{docId}/links`（后端按标题索引解析 `[[标题]]`，标题改过会 resolved=false）。
 */
@Composable
private fun DocLinksBar(
    out: List<JSONObject>,
    back: List<JSONObject>,
    onOpen: (Long, Long, String) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        if (out.isNotEmpty()) {
            Text(
                "本文引用 ${out.size} 篇",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                for (l in out) {
                    val resolved = l.optBoolean("resolved", false)
                    val sid = l.optLong("shareId", 0)
                    val did = l.optLong("docId", 0)
                    val t = l.optString("title")
                    TextButton(
                        enabled = resolved && sid > 0 && did > 0,
                        onClick = { onOpen(sid, did, t) },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Text(
                            "${if (resolved) "↗" else "◌"} ${t.ifBlank { "（无标题）" }}",
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }
        if (back.isNotEmpty()) {
            Text(
                "被 ${back.size} 篇引用",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                for (l in back) {
                    val sid = l.optLong("shareId", 0)
                    val did = l.optLong("docId", 0)
                    val t = l.optString("title")
                    TextButton(
                        enabled = sid > 0 && did > 0,
                        onClick = { onOpen(sid, did, t) },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) { Text("↖ ${t.ifBlank { "（无标题）" }}", fontSize = 11.5.sp) }
                }
            }
        }
    }
}

/**
 * 图块占位卡：正文里的图块没有可渲染的数据（Web 端快照还没写入图数据，数据只存在 yjs）时显示，
 * 避免整块空白。点「在编辑页打开」进 WebView 的协同编辑页（那里是真正的实时图块）。
 */
@Composable
private fun DiagramShellCard(kind: String, title: String, onEdit: () -> Unit) {
    val label = when {
        kind.startsWith("flowchart") -> "流程图"
        kind.startsWith("mindmap") -> "思维导图"
        kind.startsWith("sheet") -> "电子表格"
        else -> "图形块"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Column {
            Text(
                label + "「" + title.ifBlank { label } + "」",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.size(4.dp))
            Text(
                "原生阅读页只能显示图块的静态快照；这篇文档图块的数据还在协同状态里，" +
                    "进入编辑页可以看到并直接编辑（实时协同）。",
                fontSize = 11.5.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onEdit) { Text("在编辑页打开", fontSize = 12.sp) }
        }
    }
}

/** 递归查找宿主 Activity，供系统级 FLAG_SECURE 防截屏开关使用。 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 移动端斜纹个人水印覆盖层（不拦截触摸，兼容 minSdk 24 不使用 java.time）。 */
@Composable
private fun AndroidWatermarkOverlay(viewerName: String) {
    val label = remember(viewerName) {
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
            .format(java.util.Date())
        "$viewerName · $stamp"
    }
    val paint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(26, 71, 85, 105)
            textSize = 34f
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val c = drawContext.canvas.nativeCanvas
        val tw = paint.measureText(label)
        val stepX = (tw + 180f).coerceAtLeast(320f)
        val stepY = 220f
        var y = -size.height * 0.15f
        var row = 0
        while (y < size.height * 1.15f) {
            var x = -size.width * 0.15f + if (row % 2 == 1) stepX * 0.5f else 0f
            while (x < size.width * 1.15f) {
                c.save()
                c.rotate(-22f, x, y)
                c.drawText(label, x, y, paint)
                c.restore()
                x += stepX
            }
            y += stepY
            row++
        }
    }
}

/** 管理员文档安全属性配置弹窗（4 项防护开关，自动展示所属空间继承项且不误固化到文档）。 */
@Composable
private fun DocSecurityDialog(
    shareId: Long,
    docId: Long,
    docTitle: String,
    initNoCopy: Boolean,
    initNoCapture: Boolean,
    initWatermark: Boolean,
    initNoExport: Boolean,
    spaceNoCopy: Boolean = false,
    spaceNoCapture: Boolean = false,
    spaceWatermark: Boolean = false,
    spaceNoExport: Boolean = false,
    onClose: () -> Unit,
    onSaved: (JSONObject) -> Unit,
) {
    val cs = rememberCoroutineScope()
    var noCopy by remember { mutableStateOf(initNoCopy) }
    var noCapture by remember { mutableStateOf(initNoCapture) }
    var watermark by remember { mutableStateOf(initWatermark) }
    var noExport by remember { mutableStateOf(initNoExport) }
    var saving by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    val anySpaceInherited = spaceNoCopy || spaceNoCapture || spaceWatermark || spaceNoExport

    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Column {
                Text("文档安全属性", fontWeight = FontWeight.SemiBold)
                Text(
                    docTitle.ifBlank { "当前文档" },
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (anySpaceInherited) {
                    Text(
                        "标有「空间已启用」的项目由所属空间统一生效，如需关闭请在「空间设置」中调整；其余项目仍可对本篇文档单独开启。",
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = Color(0xFF92400E),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFFFBEB))
                            .border(1.dp, Color(0xFFFDE68A), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
                AndroidSecuritySwitchRow(
                    title = "禁止复制正文",
                    desc = if (spaceNoCopy) "由所属空间统一启用并生效；关闭请在「空间设置」调整"
                    else "禁用长按选字与复制菜单",
                    checked = noCopy || spaceNoCopy,
                    enabled = !spaceNoCopy && !saving,
                    inheritedTag = if (spaceNoCopy) "空间已启用" else null,
                    onCheckedChange = { noCopy = it },
                )
                AndroidSecuritySwitchRow(
                    title = "防截屏 / 防录屏",
                    desc = if (spaceNoCapture) "由所属空间统一启用并生效；关闭请在「空间设置」调整"
                    else "App 端启用 Android 系统级 FLAG_SECURE，桌面端启用 Windows 防截屏保护",
                    checked = noCapture || spaceNoCapture,
                    enabled = !spaceNoCapture && !saving,
                    inheritedTag = if (spaceNoCapture) "空间已启用" else null,
                    onCheckedChange = { noCapture = it },
                )
                AndroidSecuritySwitchRow(
                    title = "强制个人水印",
                    desc = if (spaceWatermark) "由所属空间统一启用并生效；关闭请在「空间设置」调整"
                    else "在正文区域平铺查看者姓名与访问时间",
                    checked = watermark || spaceWatermark,
                    enabled = !spaceWatermark && !saving,
                    inheritedTag = if (spaceWatermark) "空间已启用" else null,
                    onCheckedChange = { watermark = it },
                )
                AndroidSecuritySwitchRow(
                    title = "禁止导出与外部打开",
                    desc = if (spaceNoExport) "由所属空间统一启用并生效；关闭请在「空间设置」调整"
                    else "屏蔽普通成员的 Word/Excel/WPS 导出权限（管理员仍可操作）",
                    checked = noExport || spaceNoExport,
                    enabled = !spaceNoExport && !saving,
                    inheritedTag = if (spaceNoExport) "空间已启用" else null,
                    onCheckedChange = { noExport = it },
                )
                if (err.isNotBlank()) {
                    Text(err, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    saving = true
                    err = ""
                    cs.launch {
                        try {
                            val res = KbApi.updateDocSecurity(shareId, docId, noCopy, noCapture, watermark, noExport)
                            onSaved(res)
                        } catch (e: java.util.concurrent.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            err = e.message ?: "保存失败"
                        } finally {
                            saving = false
                        }
                    }
                }
            ) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = {
            TextButton(onClick = onClose, enabled = !saving) { Text("取消") }
        }
    )
}

@Composable
private fun AndroidSecuritySwitchRow(
    title: String,
    desc: String,
    checked: Boolean,
    enabled: Boolean = true,
    inheritedTag: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    val inherited = inheritedTag != null
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    inherited -> Color(0xFFFFFBEB)
                    checked -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                }
            )
            .border(
                1.dp,
                when {
                    inherited -> Color(0xFFFDE68A)
                    checked -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
                RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                if (inheritedTag != null) {
                    Text(
                        inheritedTag,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF92400E),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFFFEF3C7))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Text(desc, fontSize = 11.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}
