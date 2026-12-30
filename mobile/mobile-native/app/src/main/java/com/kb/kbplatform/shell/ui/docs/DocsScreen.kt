/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.docs

import com.kb.kbplatform.shell.str
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import com.kb.kbplatform.shell.ui.common.KbError
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.AppSwrCache
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.OfflineCache
import com.kb.kbplatform.shell.data.objects
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import org.json.JSONObject

/**
 * 文档库 Tab：两级结构（空间列表 → 文档列表），与首页极简中性画布视觉统一。
 */
private data class SpaceDocsSnap(val docs: List<JSONObject>, val storage: JSONObject?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocsScreen(
    openWeb: (path: String, title: String) -> Unit,
    openRoute: (String) -> Unit = {}
) {
    val cachedSpaces = remember { AppSwrCache.get<List<JSONObject>>("tab-docs-spaces") }
    var spaces by remember { mutableStateOf(cachedSpaces ?: emptyList()) }
    var selectedSpace by remember { mutableStateOf<JSONObject?>(null) }
    var docs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(cachedSpaces == null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var offline by remember { mutableStateOf(false) }
    var offlineAt by remember { mutableStateOf(0L) }
    var refreshKey by remember { mutableIntStateOf(0) }
    // 空间内检索/排序（本地状态；换空间时清空关键字，排序偏好保留）
    var query by remember { mutableStateOf("") }
    var order by remember { mutableStateOf("time") }
    // 文档整理（标签 / 移动）的目标文档
    var organizing by remember { mutableStateOf<JSONObject?>(null) }
    // 空间用量（GET /{id}/storage）；切换空间时重拉，失败不显示
    var spaceStorage by remember { mutableStateOf<JSONObject?>(null) }
    // 空间设置（改名/描述/删除）的目标空间
    var settingsSpace by remember { mutableStateOf<JSONObject?>(null) }
    // 新建团队空间对话框
    var showCreateSpace by remember { mutableStateOf(false) }
    // 凭邀请链接加入空间对话框
    var showJoinByInvite by remember { mutableStateOf(false) }
    // 空间回收站对话框（30 天内恢复已软删协作空间）
    var showSpaceTrash by remember { mutableStateOf(false) }
    // 新建共享文档 / 流程图 / 思维导图 / 电子表格底部面板
    var showCreateDocSheet by remember { mutableStateOf(false) }
    var creatingDoc by remember { mutableStateOf(false) }
    // 扩容申请对话框
    var showCapacity by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val docsLoaded = remember { mutableStateOf(mutableMapOf<Long, List<JSONObject>>()) }
    var importingDoc by remember { mutableStateOf(false) }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val sp = selectedSpace ?: return@rememberLauncherForActivityResult
        val sid = sp.optLong("id", 0)
        if (uri == null || sid <= 0 || importingDoc) return@rememberLauncherForActivityResult
        importingDoc = true
        scope.launch {
            try {
                val (tmpFile, mime) = withContext(Dispatchers.IO) {
                    var displayName = "document.docx"
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getString(0)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        }
                    }
                    val safeName = displayName.replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]+"), "_").ifBlank { "import.docx" }
                    val cacheDir = java.io.File(ctx.cacheDir, "doc_import").apply { mkdirs() }
                    val out = java.io.File(cacheDir, safeName)
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { output -> input.copyTo(output) }
                    } ?: throw IllegalStateException("无法读取所选文件")
                    val resolvedMime = ctx.contentResolver.getType(uri).orEmpty().ifBlank { "application/octet-stream" }
                    out to resolvedMime
                }
                try {
                    val created = KbApi.importShareDoc(sid, tmpFile, mime)
                    val title = created.optString("title").ifBlank { tmpFile.nameWithoutExtension }
                    Toast.makeText(ctx, "已导入「$title」", Toast.LENGTH_SHORT).show()
                    refreshKey++
                } finally {
                    runCatching { tmpFile.delete() }
                }
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "导入失败（支持 docx/xlsx/xls/wps/md/html/txt/pdf）", Toast.LENGTH_LONG).show()
            } finally {
                importingDoc = false
            }
        }
    }

    // 换空间时清空检索关键字（排序偏好保留）
    LaunchedEffect(selectedSpace) { query = "" }

    var lastRefreshKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(refreshKey, selectedSpace) {
        val sp = selectedSpace
        // refreshKey 只增不减，不能拿 >0 判断「本次是下拉刷新」；和上次处理过的值比
        val isRefresh = refreshKey > lastRefreshKey
        lastRefreshKey = refreshKey
        if (isRefresh) {
            refreshing = true
            loading = if (sp == null) spaces.isEmpty() else docs.isEmpty()
        } else if (sp == null) {
            loading = spaces.isEmpty()
        } else {
            val sid = sp.optLong("id", 0)
            val snap = AppSwrCache.get<SpaceDocsSnap>("tab-docs-space:$sid")
            if (snap != null) {
                docs = snap.docs
                spaceStorage = snap.storage
            } else {
                docs = emptyList()
                spaceStorage = null
            }
            loading = docs.isEmpty()
        }
        error = ""
        try {
            if (sp == null) {
                spaces = KbApi.myShares().objects()
                AppSwrCache.put("tab-docs-spaces", spaces)
                spaceStorage = null
            } else {
                val sid = sp.optLong("id", 0)
                // 空间文档清单与存储用量互不依赖：并发请求，少等 1 个 RTT
                coroutineScope {
                    val dJob = async { KbApi.shareDocs(sid).objects() }
                    val stJob = async {
                        try {
                            KbApi.spaceStorage(sid)
                        } catch (e: java.util.concurrent.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    docs = dJob.await()
                    spaceStorage = stJob.await()
                }
                docsLoaded.value[sid] = docs
                AppSwrCache.put("tab-docs-space:$sid", SpaceDocsSnap(docs, spaceStorage))
            }
            offline = false
            // 在线成功：在 IO 线程刷新离线缓存（空间 + 已加载过的文档列表）
            val spacesSnap = spaces.toList()
            val docsSnap = docsLoaded.value.toMap()
            withContext(Dispatchers.IO) { OfflineCache.save(ctx, spacesSnap, docsSnap) }
        } catch (e: java.util.concurrent.CancellationException) {
            throw e   // 切空间/刷新导致的取消要走结构化并发，别掉进下面的离线兜底
        } catch (e: Exception) {
            // 断网兜底：IO 线程读离线缓存展示列表（标题/时间可看）
            val snap = withContext(Dispatchers.IO) { OfflineCache.load(ctx) }
            if (snap != null) {
                offline = true
                offlineAt = snap.savedAt
                if (sp == null) spaces = snap.spaces
                else docs = snap.docsByShare[sp.optLong("id", 0)] ?: emptyList()
                error = ""
            } else if ((sp == null && spaces.isEmpty()) || (sp != null && docs.isEmpty())) {
                error = e.message ?: "加载失败"
            }
        } finally {
            loading = false
            refreshing = false
        }
    }

    val space = selectedSpace
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hairline = BorderStroke(0.65.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.72f))
    val writableSpaces = remember(spaces) {
        spaces.filter {
            it.optString("myPermission").uppercase() in setOf("OWNER", "ADMIN", "WRITE", "EDIT")
        }
    }

    fun createDocWithSeed(targetSid: Long, finalTitle: String, seedContent: String, fallbackDocType: String) {
        if (creatingDoc || targetSid <= 0) return
        creatingDoc = true
        scope.launch {
            try {
                val created = KbApi.createShareDoc(targetSid, finalTitle, seedContent)
                val docId = created.optLong("id", 0)
                val createdTitle = created.optString("title").ifBlank { finalTitle }
                val createdType = created.optString("docType").ifBlank { fallbackDocType }
                showCreateDocSheet = false
                refreshKey++
                if (docId > 0) {
                    openRoute(
                        "doc-edit/$targetSid/$docId?title=${android.net.Uri.encode(createdTitle)}" +
                            "&docType=${android.net.Uri.encode(createdType)}"
                    )
                } else {
                    Toast.makeText(ctx, "已创建「$createdTitle」", Toast.LENGTH_SHORT).show()
                }
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "创建失败，请检查空间权限或网络", Toast.LENGTH_LONG).show()
            } finally {
                creatingDoc = false
            }
        }
    }

    fun createDocInMobileSpace(targetSid: Long, kind: String, customTitle: String = "") {
        val (defaultTitle, seedContent, docTypeStr) = when (kind) {
            "flowchart" -> Triple("未命名流程图", """<div data-type="flowchart-block" title="流程图"></div>""", "FLOWCHART")
            "mindmap" -> Triple("未命名导图", """<div data-type="mindmap-block" title="思维导图"></div>""", "MINDMAP")
            "sheet" -> Triple("未命名电子表格", """<div data-type="sheet-block" title="电子表格"></div>""", "SHEET")
            else -> Triple("未命名文档", "", "TEXT")
        }
        createDocWithSeed(targetSid, customTitle.trim().ifBlank { defaultTitle }, seedContent, docTypeStr)
    }

    Column(Modifier.fillMaxSize()) {
        if (space == null) {
            com.kb.kbplatform.shell.ui.common.KbPageHeader(title = "文档库") {
                if (writableSpaces.isNotEmpty()) {
                    TextButton(onClick = { showCreateDocSheet = true }) {
                        Text("＋ 新建", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                TextButton(onClick = { showJoinByInvite = true }) {
                    Text("邀请加入", fontSize = 12.5.sp)
                }
                IconButton(onClick = { showSpaceTrash = true }) {
                    Icon(
                        Icons.Filled.RestoreFromTrash,
                        contentDescription = "空间回收站",
                    )
                }
                IconButton(onClick = { showCreateSpace = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "新建空间")
                }
                IconButton(onClick = { openRoute("search") }) {
                    Icon(Icons.Filled.Search, contentDescription = "搜索")
                }
            }
        } else {
            TopBar(
                title = space.optString("name").ifBlank { "文档库" },
                onBack = { selectedSpace = null },
                actions = {
                    val spPerm = space.optString("myPermission").uppercase()
                    val spArchived = space.str("status").uppercase() == "ARCHIVED"
                    if (!spArchived && (spPerm == "OWNER" || spPerm == "ADMIN" || spPerm == "WRITE" || spPerm == "EDIT")) {
                        TextButton(
                            enabled = !creatingDoc,
                            onClick = { showCreateDocSheet = true }
                        ) {
                            Text("＋ 新建", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            enabled = !importingDoc,
                            onClick = { importPicker.launch(arrayOf("*/*")) }
                        ) {
                            Text(if (importingDoc) "导入中…" else "导入", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    IconButton(
                        onClick = {
                            val sid = space.optLong("id", 0)
                            val nm = android.net.Uri.encode(space.optString("name"))
                            openRoute("space-members/$sid?name=$nm")
                        }
                    ) { Icon(Icons.Filled.Group, contentDescription = "成员") }
                    IconButton(onClick = { settingsSpace = space }) {
                        Icon(Icons.Filled.Settings, contentDescription = "空间设置")
                    }
                }
            )
        }

        if (!loading && offline) {
            Text(
                "📴 离线数据 · 保存于 " + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(offlineAt)) + "（连网后自动刷新）",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { if (!refreshing) refreshKey++ },
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (loading) {
                com.kb.kbplatform.shell.ui.common.KbSkeletonList(count = 5)
            } else if (error.isNotEmpty()) {
                KbError(error, onRetry = { refreshKey++ })
            } else if (space == null) {
                if (spaces.isEmpty()) {
                    com.kb.kbplatform.shell.ui.common.KbEmpty("📂", "还没有空间，点右上角「＋」创建一个吧")
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(spaces, key = { idx, s -> "sp_${s.optLong("id", 0)}_$idx" }) { _, s ->
                            val spName = s.optString("name").ifBlank { "未命名空间" }
                            Surface(
                                shape = RoundedCornerShape(15.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = hairline,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                                    .clickable { selectedSpace = s }
                            ) {
                                Row(
                                    Modifier.padding(start = 15.dp, end = 8.dp, top = 13.dp, bottom = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val spaceIcon = when (s.optString("type").uppercase()) {
                                        "PERSONAL" -> Icons.Filled.Person
                                        "PUBLIC" -> Icons.Filled.Public
                                        else -> Icons.Filled.Folder
                                    }
                                    Box(
                                        Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            spaceIcon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    Spacer(Modifier.size(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            spName,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        val typeCn = when (s.optString("type").uppercase()) {
                                            "PUBLIC" -> "公开空间"
                                            "PERSONAL" -> "个人空间"
                                            "TEAM" -> "团队空间"
                                            else -> s.optString("type").ifBlank { "团队空间" }
                                        }
                                        val spProtected = s.optBoolean("noCopy", false) ||
                                            s.optBoolean("noCapture", false) ||
                                            s.optBoolean("watermark", false) ||
                                            s.optBoolean("noExport", false)
                                        val spArchived = s.str("status").uppercase() == "ARCHIVED"
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Text(
                                                "$typeCn · ${s.optLong("memberCount", 0)} 位成员" +
                                                    if (spArchived) " · 已归档" else "",
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (spProtected) {
                                                Icon(
                                                    Icons.Filled.Lock,
                                                    contentDescription = "已启用空间安全保护",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                        }
                                    }
                                    IconButton(onClick = { settingsSpace = s }) {
                                        Icon(
                                            Icons.Filled.MoreVert,
                                            contentDescription = "空间设置",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        }
                    }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
            // 空间内检索与排序（纯本地，口径与桌面端 SharesPanel 一致：标题过滤 + 更新时间/标题/创建时间）
            val q = query.trim()
            val shown = docs
                .filter { q.isBlank() || it.optString("title").contains(q, ignoreCase = true) }
                .let { list ->
                    when (order) {
                        "title" -> list.sortedBy { it.optString("title").lowercase() }
                        "created" -> list.sortedByDescending { it.optString("createdAt") }
                        else -> list.sortedByDescending { it.optString("updatedAt") }
                    }
                }
            // 空间用量：团队空间常有上限，超出前先看到数字
            spaceStorage?.let { st ->
                val used = st.optLong("used", 0)
                val cap = st.optLong("capacity", 0)   // 0 / 缺失 = 不限
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "已用 " + fmtDocBytes(used) + if (cap > 0) " / " + fmtDocBytes(cap) else " / 不限",
                        fontSize = 11.sp,
                        color = if (cap > 0 && used >= cap) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val perm = space.optString("myPermission").uppercase()
                    if (perm == "OWNER" || perm == "ADMIN") {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showCapacity = true }) { Text("扩容", fontSize = 11.sp) }
                    }
                }
            }
            // 空间安全保护状态提示条（开启后对本空间全部文档统一生效）
            val spSecTags = buildList {
                if (space.optBoolean("noCopy", false)) add("禁复制")
                if (space.optBoolean("noCapture", false)) add("防截屏")
                if (space.optBoolean("watermark", false)) add("个人水印")
                if (space.optBoolean("noExport", false)) add("禁导出")
            }
            if (spSecTags.isNotEmpty()) {
                val perm = space.optString("myPermission").uppercase()
                val canAdminHere = perm == "OWNER" || perm == "ADMIN"
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(androidx.compose.ui.graphics.Color(0xFFFFFBEB))
                        .clickable(enabled = canAdminHere) { settingsSpace = space }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "🛡 空间安全保护：" + spSecTags.joinToString(" · "),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = androidx.compose.ui.graphics.Color(0xFF92400E),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (canAdminHere) {
                        Text(
                            "设置",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(13.dp),
                color = MaterialTheme.colorScheme.surface,
                border = hairline,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "搜索当前空间文档标题…",
                                fontSize = 13.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "清除",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KbChip("最近更新", selected = order == "time", onClick = { order = "time" })
                KbChip("标题", selected = order == "title", onClick = { order = "title" })
                KbChip("创建时间", selected = order == "created", onClick = { order = "created" })
            }
            Spacer(Modifier.height(6.dp))
            if (shown.isEmpty()) {
                val canWriteHere = space.optString("myPermission").uppercase() in setOf("OWNER", "ADMIN", "WRITE", "EDIT")
                if (q.isBlank() && canWriteHere) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("这个空间还没有文档", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "支持新建空白文档、流程图、思维导图、电子表格或导入 Office 文件",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        androidx.compose.material3.Button(onClick = { showCreateDocSheet = true }) {
                            Text("＋ 新建文档 / 图表")
                        }
                    }
                } else {
                    com.kb.kbplatform.shell.ui.common.KbEmpty(
                        "🔍",
                        if (q.isBlank()) "这个空间还没有文档" else "没有匹配「$q」的文档"
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(shown, key = { idx, d -> "doc_${d.optLong("docId", d.optLong("id", 0))}_$idx" }) { _, d ->
                        val docId = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0)
                        val title = d.optString("title").ifBlank { "未命名文档" }
                        val kindLabel = when (d.str("docType").uppercase()) {
                            "MINDMAP" -> "思维导图"
                            "FLOWCHART" -> "流程图"
                            "SHEET" -> "表格"
                            else -> null
                        }
                        val isProtected = d.optBoolean("noCapture", false) ||
                            d.optBoolean("noCopy", false) ||
                            d.optBoolean("noExport", false) ||
                            d.optBoolean("watermark", false)
                        val docIcon = when (d.str("docType").uppercase()) {
                            "MINDMAP" -> Icons.Filled.Hub
                            "FLOWCHART" -> Icons.Filled.AccountTree
                            "SHEET" -> Icons.Filled.GridOn
                            else -> Icons.Filled.Description
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = hairline,
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .clickable {
                                    openRoute("reader/${space.optLong("id", 0)}/$docId?title=${android.net.Uri.encode(title)}")
                                }
                        ) {
                            Row(
                                Modifier.padding(start = 14.dp, end = 6.dp, top = 13.dp, bottom = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        docIcon,
                                        contentDescription = null,
                                        tint = if (kindLabel != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        title,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (kindLabel != null) {
                                            Text(
                                                kindLabel,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text("·", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (isProtected) {
                                            Icon(
                                                Icons.Filled.Lock,
                                                contentDescription = "受安全属性保护",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                        Text(
                                            formatDateTime(d.optString("updatedAt")),
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(onClick = { organizing = d }) {
                                    Icon(
                                        Icons.Filled.MoreVert,
                                        contentDescription = "整理文档",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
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
    }

    // 新建共享文档 / 流程图 / 思维导图 / 电子表格底部抽屉
    if (showCreateDocSheet) {
        val currentSid = space?.optLong("id", 0)?.takeIf { it > 0 }
        val defaultSid = currentSid ?: writableSpaces.firstOrNull()?.optLong("id", 0) ?: 0L
        var pickedSid by remember(showCreateDocSheet, defaultSid) { mutableStateOf(defaultSid) }
        var titleInput by remember(showCreateDocSheet) { mutableStateOf("") }
        var templates by remember(showCreateDocSheet) { mutableStateOf<List<JSONObject>>(emptyList()) }
        LaunchedEffect(showCreateDocSheet) {
            try {
                templates = KbApi.docTemplates().objects()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Exception) {
                templates = emptyList()
            }
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { if (!creatingDoc) showCreateDocSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("新建内容", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (currentSid == null && writableSpaces.size > 1) {
                    Text("选择所属空间", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(writableSpaces, key = { it.optLong("id", 0) }) { sp ->
                            val sid = sp.optLong("id", 0)
                            KbChip(
                                sp.optString("name").ifBlank { "未命名空间" },
                                selected = pickedSid == sid,
                                onClick = { pickedSid = sid },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    placeholder = { Text("输入标题（留空使用默认名称）", fontSize = 13.5.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                CreateDocTypeRow(
                    icon = Icons.Filled.Description,
                    title = "空白文档",
                    desc = "原生秒开写作，也支持切网页协同",
                    enabled = !creatingDoc && pickedSid > 0,
                    onClick = { createDocInMobileSpace(pickedSid, "doc", titleInput) },
                )
                CreateDocTypeRow(
                    icon = Icons.Filled.AccountTree,
                    title = "流程图",
                    desc = "节点连线画布，与 Web/桌面实时协同",
                    enabled = !creatingDoc && pickedSid > 0,
                    onClick = { createDocInMobileSpace(pickedSid, "flowchart", titleInput) },
                )
                CreateDocTypeRow(
                    icon = Icons.Filled.Hub,
                    title = "思维导图",
                    desc = "发散整理层级结构与脑图节点",
                    enabled = !creatingDoc && pickedSid > 0,
                    onClick = { createDocInMobileSpace(pickedSid, "mindmap", titleInput) },
                )
                CreateDocTypeRow(
                    icon = Icons.Filled.GridOn,
                    title = "电子表格",
                    desc = "多行列在线表格，支持导出 Excel",
                    enabled = !creatingDoc && pickedSid > 0,
                    onClick = { createDocInMobileSpace(pickedSid, "sheet", titleInput) },
                )
                if (templates.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    Text("从模板快速新建", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(templates, key = { idx, t -> "tpl_${t.optLong("id", 0)}_$idx" }) { _, tpl ->
                            val tName = tpl.optString("name").ifBlank { "未命名模板" }
                            KbChip(
                                tName,
                                selected = false,
                                onClick = {
                                    if (!creatingDoc && pickedSid > 0) {
                                        val finalTitle = titleInput.trim().ifBlank { tName }
                                        createDocWithSeed(pickedSid, finalTitle, tpl.optString("content"), "NORMAL")
                                    }
                                }
                            )
                        }
                    }
                }
                if (space != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    CreateDocTypeRow(
                        icon = Icons.Filled.UploadFile,
                        title = "从本地文件导入",
                        desc = "支持 Word / Excel / WPS / PDF / Markdown",
                        enabled = !importingDoc && !creatingDoc,
                        onClick = {
                            showCreateDocSheet = false
                            importPicker.launch(arrayOf("*/*"))
                        },
                    )
                }
            }
        }
    }

    // 扩容申请：当前空间 + 历史申请记录
    if (showCapacity && space != null) {
        CapacityRequestDialog(
            shareId = space.optLong("id", 0),
            shareName = space.optString("name"),
            currentCapacity = space.optLong("capacity", 0),
            used = spaceStorage?.optLong("used", 0) ?: 0L,
            onClose = { showCapacity = false },
            onSubmitted = { refreshKey++ }
        )
    }

    // 新建团队空间：直接创建被拒（上限/无权限）时可在同一对话框改走「提交创建申请」
    if (showCreateSpace) {
        CreateSpaceDialog(
            onClose = { showCreateSpace = false },
            onCreated = {
                showCreateSpace = false
                refreshKey++
            },
            onRequested = {
                showCreateSpace = false
            }
        )
    }

    // 空间回收站：查看与恢复 30 天内软删的团队空间
    if (showSpaceTrash) {
        var trashItems by remember(showSpaceTrash) { mutableStateOf<List<JSONObject>>(emptyList()) }
        var trashLoading by remember(showSpaceTrash) { mutableStateOf(true) }
        var trashErr by remember(showSpaceTrash) { mutableStateOf("") }
        var restoringId by remember(showSpaceTrash) { mutableStateOf<Long?>(null) }
        LaunchedEffect(showSpaceTrash) {
            trashLoading = true
            trashErr = ""
            try {
                trashItems = KbApi.listShareTrash().objects()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                trashErr = e.message ?: "加载空间回收站失败"
            } finally {
                trashLoading = false
            }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (restoringId == null) showSpaceTrash = false },
            title = { Text("空间回收站", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "已删除的协作空间保留 30 天，恢复后文档、版本与权限一并还原。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (trashErr.isNotBlank()) {
                        Text(trashErr, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                    when {
                        trashLoading -> Text("加载中…", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        trashItems.isEmpty() -> Text("回收站为空", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> Column(
                            Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            trashItems.forEach { t ->
                                val tid = t.optLong("id", 0L)
                                val tName = t.str("name").ifBlank { "未命名空间" }
                                val tOwner = t.str("ownerName").ifBlank { "—" }
                                val tDel = t.str("deletedAt").replace('T', ' ').take(16).ifBlank { "—" }
                                val archived = t.str("status").equals("ARCHIVED", ignoreCase = true)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            if (archived) "$tName · 已归档" else tName,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "所有者：$tOwner · $tDel",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(
                                        enabled = restoringId == null && tid > 0L,
                                        onClick = {
                                            restoringId = tid
                                            trashErr = ""
                                            scope.launch {
                                                try {
                                                    KbApi.restoreShareSpace(tid)
                                                    trashItems = trashItems.filterNot { it.optLong("id", 0L) == tid }
                                                    refreshKey++
                                                    Toast.makeText(ctx, "已恢复「$tName」", Toast.LENGTH_SHORT).show()
                                                } catch (e: kotlinx.coroutines.CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    trashErr = e.message ?: "恢复空间失败"
                                                } finally {
                                                    restoringId = null
                                                }
                                            }
                                        },
                                    ) {
                                        Text(if (restoringId == tid) "恢复中…" else "恢复", fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = restoringId == null, onClick = { showSpaceTrash = false }) { Text("关闭") }
            },
        )
    }

    // 凭邀请链接加入协作空间
    if (showJoinByInvite) {
        var rawInput by remember { mutableStateOf("") }
        var preview by remember { mutableStateOf<JSONObject?>(null) }
        var busy by remember { mutableStateOf(false) }
        var inviteErr by remember { mutableStateOf("") }
        val inviteToken = remember(rawInput) { com.kb.kbplatform.shell.ui.study.StudySelfApi.extractInviteToken(rawInput) }

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!busy) showJoinByInvite = false },
            title = { Text("凭邀请链接加入空间", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("粘贴空间管理员分享的邀请链接或 43 位邀请令牌：", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = rawInput,
                        onValueChange = { rawInput = it; preview = null; inviteErr = "" },
                        placeholder = { Text("https://.../join/...", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (inviteErr.isNotEmpty()) {
                        Text(inviteErr, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                    preview?.let { p ->
                        val spName = p.str("spaceName").ifBlank { "团队空间" }
                        val creator = p.str("creatorName").ifBlank { "空间管理员" }
                        val already = p.optBoolean("alreadyMember", false)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(spName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("邀请人：$creator", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (already) "你已是该空间成员" else "加入后获得只读权限",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            enabled = inviteToken.isNotBlank() && !busy,
                            onClick = {
                                busy = true
                                inviteErr = ""
                                scope.launch {
                                    runCatching {
                                        com.kb.kbplatform.shell.ui.study.StudySelfApi.previewSpaceInvite(inviteToken)
                                    }.onSuccess {
                                        preview = it
                                    }.onFailure {
                                        inviteErr = it.message ?: "邀请链接无效或已失效"
                                    }
                                    busy = false
                                }
                            },
                        ) { Text(if (busy && preview == null) "验证中…" else "预览空间") }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = inviteToken.isNotBlank() && !busy,
                    onClick = {
                        busy = true
                        inviteErr = ""
                        scope.launch {
                            runCatching {
                                com.kb.kbplatform.shell.ui.study.StudySelfApi.redeemSpaceInvite(inviteToken)
                            }.onSuccess { res ->
                                showJoinByInvite = false
                                refreshKey++
                                val nm = res.str("spaceName").ifBlank { "协作空间" }
                                Toast.makeText(ctx, "已加入「$nm」", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                inviteErr = it.message ?: "加入空间失败"
                            }
                            busy = false
                        }
                    },
                ) { Text(if (busy && preview != null) "加入中…" else "确认加入") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showJoinByInvite = false }) { Text("取消") }
            },
        )
    }

    // 空间设置：改名 / 描述 / 安全属性 / 删除（删除仅所有者，后端连带清文档与版本）
    settingsSpace?.let { s ->
        val sid = s.optLong("id", 0)
        if (sid > 0) {
            SpaceSettingsDialog(
                shareId = sid,
                name = s.optString("name"),
                description = s.str("description"),
                myPermission = s.optString("myPermission"),
                type = s.optString("type"),
                initNoCopy = s.optBoolean("noCopy", false),
                initNoCapture = s.optBoolean("noCapture", false),
                initWatermark = s.optBoolean("watermark", false),
                initNoExport = s.optBoolean("noExport", false),
                initStatus = s.str("status").ifEmpty { "ACTIVE" },
                onClose = { settingsSpace = null },
                onSaved = { updated ->
                    if (updated != null) {
                        spaces = spaces.map { if (it.optLong("id", 0) == sid) updated else it }
                        if (selectedSpace?.optLong("id", 0) == sid) selectedSpace = updated
                        settingsSpace = updated
                    }
                    refreshKey++
                },
                onDeleted = {
                    settingsSpace = null
                    selectedSpace = null
                    refreshKey++
                }
            )
        }
    }

    // 文档整理：改标签 / 移动到其他空间（列表项「⋯」进入）
    organizing?.let { d ->
        val sid = space?.optLong("id", 0) ?: 0
        if (sid > 0) {
            DocOrganizeDialog(
                shareId = sid,
                docId = if (d.has("docId")) d.optLong("docId") else d.optLong("id", 0),
                title = d.optString("title"),
                tagsRaw = d.str("tags"),
                spaces = spaces,
                onClose = { organizing = null },
                onDone = { refreshKey++ }
            )
        }
    }
}

@Composable
private fun CreateDocTypeRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 字节 → 人类可读（空间用量展示） */
private fun fmtDocBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1) String.format(java.util.Locale.ROOT, "%.1f GB", gb)
    else String.format(java.util.Locale.ROOT, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
}
