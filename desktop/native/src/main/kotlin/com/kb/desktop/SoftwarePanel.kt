package com.kb.desktop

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

private fun swSize(n: Long): String = when {
    n <= 0 -> "—"
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format(java.util.Locale.US, "%.0f KB", n / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB", n / 1024.0 / 1024.0)
}

private fun swPlatform(p: String) = when (p.uppercase()) {
    "ANDROID" -> "Android"; "WINDOWS" -> "Windows"; else -> "其它"
}

private fun swPlatformTone(p: String): KbTone = when (p.uppercase()) {
    "ANDROID" -> KbTone.Success
    "WINDOWS" -> KbTone.Primary
    else -> KbTone.Neutral
}

private fun swPlatformTile(p: String): Pair<Color, Color> = when (p.uppercase()) {
    "ANDROID" -> KbTileGreen
    "WINDOWS" -> KbTileBlue
    else -> KbTileViolet
}

/** 还原真实安装包后缀（避免统一写死 .bin 导致 Windows 无法运行 .exe/.msi 安装程序） */
private fun resolveDownloadName(s: SoftwareItem): String {
    val urlExt = s.fileUrl.substringBefore('?').substringAfterLast('.', "").lowercase()
        .takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
    val ext = urlExt ?: when (s.platform.uppercase()) {
        "WINDOWS" -> "exe"
        "ANDROID" -> "apk"
        else -> "bin"
    }
    val base = s.name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").trim('_').ifBlank { "software_${s.id}" }
    return if (base.lowercase().endsWith(".$ext")) base else "$base.$ext"
}

private fun downloadsDir(): java.nio.file.Path {
    val p = Paths.get(System.getProperty("user.home") ?: ".", "Downloads")
    runCatching { Files.createDirectories(p) }
    return p
}

/**
 * 用户端：软件库。卡片列表 + 下载（下载完成用系统默认程序打开；APK/EXE/MSI 均交给系统）。
 * 图标用首字色块，避免引网络图片加载器（桌面端没有通用 AsyncImage）。
 */
@Composable
internal fun SoftwarePanel(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<SoftwareItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var keyword by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("") }
    var busyId by remember { mutableStateOf<Long?>(null) }
    var detail by remember { mutableStateOf<SoftwareItem?>(null) }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }

    LaunchedEffect(session.server, session.token, platform, tick) {
        loading = true
        err = null
        try { rows = api.softwareList(session.token, platform.ifBlank { null }, keyword.trim()) }
        catch (e: Exception) { if (!e.canceled()) err = e.message ?: "加载失败" }
        finally { loading = false }
    }

    fun download(s: SoftwareItem) {
        if (busyId != null) return
        busyId = s.id
        note = "正在下载 ${s.name}…"
        scope.launch {
            try {
                val dest = downloadsDir().resolve(resolveDownloadName(s))
                api.downloadSoftware(session.token, s.id, dest)
                // 下载完只打开所在文件夹，不自动执行安装包：刚下载的 exe/msi 直接跑掉太危险（APK 本来也是开目录）
                val isApk = dest.fileName.toString().lowercase().endsWith(".apk")
                note = if (isApk) "已保存到 ${dest.fileName}（Android 安装包请传到手机安装）"
                       else "已保存到 ${dest.fileName}，可在文件夹中双击安装"
                runCatching { Desktop.getDesktop().open(dest.parent.toFile()) }
            } catch (e: Exception) {
                if (!e.canceled()) note = "下载失败：" + (e.message ?: "")
            } finally { busyId = null }
        }
    }

    Column(Modifier.fillMaxSize()) {
        KbColumnHeader("软件库", "下载常用软件；下载后打开所在文件夹，Android 包请传到手机安装") {
            if (note.isNotEmpty()) Text(note, fontSize = 11.sp, color = KbAccent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 10.dp))
            KbGhostAction("刷新", enabled = !loading) { tick++ }
        }
        HorizontalDivider(color = KbBorder)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchBox(
                value = keyword,
                onValue = { keyword = it },
                placeholder = "搜索软件名称或简介",
                modifier = Modifier.width(240.dp),
            )
            KbGhostAction("搜索") { tick++ }
            Spacer(Modifier.width(4.dp))
            listOf("" to "全部", "WINDOWS" to "Windows", "ANDROID" to "Android", "OTHER" to "其它").forEach { (p, label) ->
                val on = platform == p
                Text(
                    label,
                    fontSize = 11.5.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) KbAccent else KbTextSub,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (on) KbAccentSoft else Color.Transparent)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { platform = p }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                loading -> KbSkeletonList(4)
                err != null -> KbEmptyState("⚠", "加载失败", err ?: "", "重试") { tick++ }
                rows.isEmpty() -> KbEmptyState("📦", "暂无上架软件", "管理员上传后会显示在这里")
                else -> LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(rows, key = { it.id }) { s ->
                        KbSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { detail = s },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                KbGlyphTile(s.name.take(1).ifBlank { "?" }, swPlatformTile(s.platform), size = 42, corner = 11)
                                Column(Modifier.weight(1f).padding(start = 12.dp, end = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(s.name, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        KbTag(swPlatform(s.platform), swPlatformTone(s.platform))
                                        if (s.category.isNotBlank()) KbTag(s.category, KbTone.Neutral)
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        listOfNotNull(s.versionName.takeIf { it.isNotBlank() }?.let { "v$it" }, swSize(s.fileSize), "下载 ${s.downloadCount}").joinToString(" · "),
                                        fontSize = 11.sp, color = KbTextSub,
                                    )
                                    if (s.summary.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(s.summary, fontSize = 11.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                KbPrimaryAction(if (busyId == s.id) "下载中…" else "下载", enabled = busyId == null) { download(s) }
                            }
                        }
                    }
                }
            }
        }
    }

    detail?.let { s ->
        KbDialog(
            onDismissRequest = { detail = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KbGlyphTile(s.name.take(1).ifBlank { "?" }, swPlatformTile(s.platform), size = 34, corner = 9)
                    Column {
                        Text(s.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                        Text(
                            listOfNotNull(swPlatform(s.platform), s.versionName.takeIf { it.isNotBlank() }?.let { "v$it" }, swSize(s.fileSize)).joinToString(" · "),
                            fontSize = 11.sp, color = KbTextSub,
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s.summary.isNotBlank()) {
                        Text(s.summary, fontSize = 12.5.sp, color = KbTextMain, lineHeight = 19.sp)
                    }
                    if (s.description.isNotBlank()) {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(KbHoverBg).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("功能说明 / 更新日志", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                            Text(s.description, fontSize = 12.sp, color = KbTextSub, lineHeight = 18.sp)
                        }
                    }
                    Text(
                        listOfNotNull(
                            s.category.takeIf { it.isNotBlank() }?.let { "分类：$it" },
                            s.publisher.takeIf { it.isNotBlank() }?.let { "发布：$it" },
                            "下载 ${s.downloadCount} 次",
                        ).joinToString(" · "),
                        fontSize = 11.sp, color = KbTextSub,
                    )
                }
            },
            confirmButton = {
                KbPrimaryAction(if (busyId == s.id) "下载中…" else "立即下载", enabled = busyId == null) {
                    download(s)
                    detail = null
                }
            },
            dismissButton = { KbGhostAction("关闭") { detail = null } },
        )
    }
}

/**
 * 管理端：软件库。表格 + 上传（JFileChooser 选文件 → /files/mine → 保存条目）+ 上下架/删除。
 */
@Composable
internal fun SoftwareAdminTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<SoftwareItem>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var page by remember { mutableStateOf(0) }
    val size = 15
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<SoftwareItem?>(null) }
    var deleteTarget by remember { mutableStateOf<SoftwareItem?>(null) }

    LaunchedEffect(session.server, session.token, page, tick) {
        loading = true
        err = null
        try {
            val box = api.adminSoftwarePage(session.token, page, size)
            rows = box.items; total = box.total
        } catch (e: Exception) {
            if (!e.canceled()) err = e.message ?: "加载失败"
        } finally { loading = false }
    }

    Column(Modifier.fillMaxSize()) {
        KbColumnHeader("软件库管理", "上传安装包、维护信息、上下架") {
            if (note.isNotEmpty()) Text(note, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.padding(end = 10.dp))
            KbGhostAction("刷新") { tick++ }
            Spacer(Modifier.width(8.dp))
            KbPrimaryAction("上传") { edit = null; open = true }
        }
        HorizontalDivider(color = KbBorder)
        KbTableHead(listOf("软件" to 3f, "平台" to 0.9f, "分类" to 1f, "版本" to 0.9f, "大小" to 0.9f, "下载" to 0.8f, "状态" to 0.9f, "操作" to 1.8f))
        Box(Modifier.weight(1f)) {
            when {
                loading -> KbSkeletonList(6)
                err != null -> KbEmptyState("⚠", "加载失败", err ?: "", "重试") { tick++ }
                rows.isEmpty() -> KbEmptyState("📦", "还没有软件", "点右上「上传」添加")
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(rows, key = { it.id }) { s ->
                        KbTableRow {
                            Text(s.name, Modifier.weight(3f), fontSize = 12.5.sp, color = KbTextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(swPlatform(s.platform), Modifier.weight(0.9f), fontSize = 11.sp, color = KbTextSub)
                            Text(s.category.ifBlank { "—" }, Modifier.weight(1f), fontSize = 11.sp, color = KbTextSub, maxLines = 1)
                            Text(s.versionName.ifBlank { "—" }, Modifier.weight(0.9f), fontSize = 11.sp, color = KbTextSub)
                            Text(swSize(s.fileSize), Modifier.weight(0.9f), fontSize = 11.sp, color = KbTextSub)
                            Text("${s.downloadCount}", Modifier.weight(0.8f), fontSize = 11.sp, color = KbTextSub)
                            Box(Modifier.weight(0.9f)) { KbTag(if (s.enabled) "已上架" else "已下架", if (s.enabled) KbTone.Success else KbTone.Neutral) }
                            Row(Modifier.weight(1.8f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AdminButton(if (s.enabled) "下架" else "上架") {
                                    scope.launch {
                                        runCatching { api.adminToggleSoftware(session.token, s.id, !s.enabled) }
                                            .onSuccess { tick++ }.onFailure { note = "操作失败：${it.message}" }
                                    }
                                }
                                AdminButton("编辑") { edit = s; open = true }
                                AdminButton("删除", danger = true) { deleteTarget = s }
                            }
                        }
                    }
                }
            }
        }
        KbPager(total = total, page = page, size = size, onPage = { page = it })
    }

    if (open) {
        SoftwareEditDialog(session, api, edit, onDismiss = { open = false }, onSaved = { note = "已保存"; open = false; tick++ })
    }
    deleteTarget?.let { s ->
        KbDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("确认删除软件？") },
            text = { Text("将删除「${s.name}」，删除后用户端不可再下载。", fontSize = 12.5.sp, color = KbTextSub) },
            confirmButton = {
                KbPrimaryAction("确认删除") {
                    deleteTarget = null
                    scope.launch {
                        runCatching { api.adminDeleteSoftware(session.token, s.id) }
                            .onSuccess {
                                note = "已删除「${s.name}」"
                                // 删掉本页最后一条且不在第一页：回退一页，别停在一页空表
                                if (rows.size == 1 && page > 0) page-- else tick++
                            }
                            .onFailure { note = "删除失败：${it.message}" }
                    }
                }
            },
            dismissButton = { KbGhostAction("取消") { deleteTarget = null } },
        )
    }
}

@Composable
private fun SoftwareEditDialog(
    session: Session,
    api: ApiClient,
    existing: SoftwareItem?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var summary by remember { mutableStateOf(existing?.summary.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category?.ifBlank { "常用工具" } ?: "常用工具") }
    var platform by remember { mutableStateOf(existing?.platform?.ifBlank { "WINDOWS" } ?: "WINDOWS") }
    var version by remember { mutableStateOf(existing?.versionName.orEmpty()) }
    var sort by remember { mutableStateOf((existing?.sortOrder ?: 0).toString()) }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }
    var fileUrl by remember { mutableStateOf("") }
    var fileSize by remember { mutableStateOf(existing?.fileSize ?: 0L) }
    var uploading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var tip by remember { mutableStateOf("") }

    fun pickAndUpload() {
        val chooser = javax.swing.JFileChooser().apply {
            dialogTitle = "选择安装包"
            fileFilter = javax.swing.filechooser.FileNameExtensionFilter("安装包 (apk/exe/msi/zip/dmg/pkg)", "apk", "exe", "msi", "zip", "dmg", "pkg")
        }
        if (chooser.showOpenDialog(null) != javax.swing.JFileChooser.APPROVE_OPTION) return
        val f = chooser.selectedFile
        uploading = true
        tip = ""
        scope.launch {
            try {
                val url = api.uploadSoftwareFile(session.token, f, "application/octet-stream")
                if (url.isNullOrBlank()) error("上传未返回地址")
                fileUrl = url
                fileSize = f.length()
                if (name.isBlank()) name = f.nameWithoutExtension
                val low = f.name.lowercase()
                if (low.endsWith(".apk")) platform = "ANDROID"
                else if (low.endsWith(".exe") || low.endsWith(".msi")) platform = "WINDOWS"
            } catch (e: Exception) {
                if (!e.canceled()) tip = "上传失败：" + (e.message ?: "")
            } finally { uploading = false }
        }
    }

    KbDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (existing == null) "上传软件" else "编辑软件") },
        text = {
            Column(Modifier.heightInMs(420).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), label = { Text("名称", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(summary, { summary = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), label = { Text("简介", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("WINDOWS" to "Windows", "ANDROID" to "Android", "OTHER" to "其它").forEach { (v, label) ->
                        val on = platform == v
                        Text(
                            label, fontSize = 11.5.sp,
                            color = if (on) Color.White else KbTextMain,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (on) KbAccent else KbHoverBg)
                                .clickable { platform = v }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(category, { category = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), label = { Text("分类", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    OutlinedTextField(version, { version = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), label = { Text("版本", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(description, { description = it }, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), label = { Text("说明 / 更新日志", fontSize = 11.sp) }, minLines = 3, modifier = Modifier.fillMaxWidth())
                Text(
                    if (fileUrl.isBlank()) (if (existing?.fileUrl?.isNotBlank() == true) "沿用原安装包" else "尚未选择安装包")
                    else "已上传：" + fileUrl.substringAfterLast('/') + "（${swSize(fileSize)}）",
                    fontSize = 11.sp, color = if (fileUrl.isBlank() && existing?.fileUrl.isNullOrBlank()) KbTextSub else KbAccent
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KbGhostAction(if (uploading) "上传中…" else "选择安装包", enabled = !uploading) { pickAndUpload() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(enabled, onCheckedChange = { enabled = it })
                        Text("上架", fontSize = 11.5.sp)
                    }
                }
                if (tip.isNotEmpty()) Text(tip, fontSize = 11.5.sp, color = AdminErrRed)
            }
        },
        confirmButton = {
            KbPrimaryAction(if (saving) "保存中…" else "保存", enabled = !saving && !uploading) {
                if (name.isBlank()) { tip = "请填名称"; return@KbPrimaryAction }
                if (fileUrl.isBlank() && existing?.fileUrl.isNullOrBlank()) { tip = "请选择安装包"; return@KbPrimaryAction }
                saving = true
                scope.launch {
                    try {
                        val body = kotlinx.serialization.json.buildJsonObject {
                            put("name", kotlinx.serialization.json.JsonPrimitive(name.trim()))
                            put("summary", kotlinx.serialization.json.JsonPrimitive(summary.trim()))
                            put("description", kotlinx.serialization.json.JsonPrimitive(description))
                            put("category", kotlinx.serialization.json.JsonPrimitive(category.trim().ifBlank { "常用工具" }))
                            put("platform", kotlinx.serialization.json.JsonPrimitive(platform))
                            put("versionName", kotlinx.serialization.json.JsonPrimitive(version.trim()))
                            put("enabled", kotlinx.serialization.json.JsonPrimitive(enabled))
                            put("sortOrder", kotlinx.serialization.json.JsonPrimitive(sort.toIntOrNull() ?: 0))
                            if (fileUrl.isNotBlank()) {
                                put("fileUrl", kotlinx.serialization.json.JsonPrimitive(fileUrl))
                                put("fileSize", kotlinx.serialization.json.JsonPrimitive(fileSize))
                            }
                        }
                        api.adminSaveSoftware(session.token, existing?.id, body)
                        onSaved()
                    } catch (e: Exception) {
                        if (!e.canceled()) tip = "保存失败：" + (e.message ?: "")
                    } finally { saving = false }
                }
            }
        },
        dismissButton = { KbGhostAction("取消") { onDismiss() } },
    )
}

/** KbDialog 内容区限高（避免长表单顶出屏幕） */
private fun Modifier.heightInMs(px: Int) = this.then(Modifier.height(px.dp))