package com.kb.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import java.nio.file.StandardCopyOption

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

/** 软件平台线性矢量图标徽章（替代廉价单字彩色方块） */
@Composable
private fun SoftwarePlatformBadge(platform: String, size: Int = 40, corner: Int = 10) {
    val key = platform.uppercase()
    val (bg, border, stroke) = when (key) {
        "WINDOWS" -> Triple(Color(0xFFEFF4FF), Color(0xFFD6E4FF), Color(0xFF3B5BDB))
        "ANDROID" -> Triple(Color(0xFFECFDF5), Color(0xFFC6F6D5), Color(0xFF047857))
        else -> Triple(Color(0xFFF1F5F9), Color(0xFFE2E8F0), Color(0xFF475569))
    }
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(corner.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(corner.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size((size * 0.48f).dp)) {
            val w = this.size.width
            val h = this.size.height
            val sw = (w * 0.105f).coerceAtLeast(1.4f)
            val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (key) {
                "WINDOWS" -> {
                    // 极简四格视窗线性图标
                    val gap = w * 0.12f
                    val cell = (w - gap) / 2f
                    val r = CornerRadius(w * 0.10f, w * 0.10f)
                    drawRoundRect(stroke, Offset(0f, 0f), Size(cell, cell), r, style = st)
                    drawRoundRect(stroke, Offset(cell + gap, 0f), Size(cell, cell), r, style = st)
                    drawRoundRect(stroke, Offset(0f, cell + gap), Size(cell, cell), r, style = st)
                    drawRoundRect(stroke, Offset(cell + gap, cell + gap), Size(cell, cell), r, style = st)
                }
                "ANDROID" -> {
                    // 极简移动设备轮廓图标
                    drawRoundRect(
                        stroke,
                        topLeft = Offset(w * 0.22f, h * 0.06f),
                        size = Size(w * 0.56f, h * 0.88f),
                        cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
                        style = st,
                    )
                    drawLine(stroke, Offset(w * 0.40f, h * 0.78f), Offset(w * 0.60f, h * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
                }
                else -> {
                    // 极简安装包/工具箱图标
                    drawRoundRect(
                        stroke,
                        topLeft = Offset(w * 0.10f, h * 0.16f),
                        size = Size(w * 0.80f, h * 0.70f),
                        cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                        style = st,
                    )
                    drawLine(stroke, Offset(w * 0.10f, h * 0.42f), Offset(w * 0.90f, h * 0.42f), strokeWidth = sw)
                    drawLine(stroke, Offset(w * 0.42f, h * 0.16f), Offset(w * 0.42f, h * 0.42f), strokeWidth = sw)
                    drawLine(stroke, Offset(w * 0.58f, h * 0.16f), Offset(w * 0.58f, h * 0.42f), strokeWidth = sw)
                }
            }
        }
    }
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
 * 软件库下载状态（跨页面保持）：面板每次切走都会重组/销毁，进度放 object 里才不会「回来又变成可下载」。
 * - 下载中：进度 + 速度；可取消。
 * - 完成：文件路径 + 完成时间；面板加载时按磁盘文件「认领」，重启后也显示已下载。
 * - 失败：错误文案可重试。
 */
object SoftwareDownloads {
    sealed interface State {
        data object Idle : State

        data class Downloading(val received: Long, val total: Long, val speed: Long) : State {
            val fraction: Float
                get() = if (total > 0) (received.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
            val percent: Int
                get() = if (total > 0) ((received * 100) / total).toInt().coerceIn(0, 100) else 0
        }

        data class Done(val path: String, val finishedAt: Long) : State
        data class Failed(val message: String) : State
    }

    private val _states = kotlinx.coroutines.flow.MutableStateFlow<Map<Long, State>>(emptyMap())
    val states: kotlinx.coroutines.flow.StateFlow<Map<Long, State>> = _states

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )
    private val jobs = java.util.concurrent.ConcurrentHashMap<Long, kotlinx.coroutines.Job>()

    private val stateLock = Any()

    private fun put(id: Long, st: State) {
        // 进度回调在 IO 线程、取消在 UI 线程：读-改-写要加锁，否则两个下载/取消并发会互相覆盖状态
        synchronized(stateLock) { _states.value = _states.value.toMutableMap().apply { this[id] = st } }
    }

    /** 面板加载时认领磁盘上已存在的安装包：切页面/重启后仍显示「已下载」，不会重复引导下载 */
    fun adoptExisting(s: SoftwareItem) {
        val cur = _states.value[s.id]
        if (cur is State.Done || cur is State.Downloading) return
        val f = downloadsDir().resolve(resolveDownloadName(s)).toFile()
        if (!f.isFile || f.length() <= 0) return
        if (s.fileSize > 0 && f.length() != s.fileSize) return
        put(s.id, State.Done(f.absolutePath, f.lastModified()))
    }

    fun start(session: Session, api: ApiClient, s: SoftwareItem) {
        if (jobs[s.id] != null) return
        val dest = downloadsDir().resolve(resolveDownloadName(s))
        val part = dest.resolveSibling(dest.fileName.toString() + ".part")
        put(s.id, State.Downloading(0, s.fileSize, 0))
        val startedAt = System.currentTimeMillis()
        jobs[s.id] = scope.launch {
            try {
                api.downloadSoftwareWithProgress(session.token, s.id, part) { received, total ->
                    val secs = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.5)
                    put(s.id, State.Downloading(received, if (total > 0) total else s.fileSize, (received / secs).toLong()))
                }
                Files.move(part, dest, StandardCopyOption.REPLACE_EXISTING)
                put(s.id, State.Done(dest.toString(), System.currentTimeMillis()))
            } catch (e: Exception) {
                // 取消后用户可能立刻重试：旧协程的 catch 不能再改新任务的状态，也不能删掉新任务正在写的 .part
                if (jobs[s.id] === coroutineContext[kotlinx.coroutines.Job]) {
                    runCatching { Files.deleteIfExists(part) }
                    if (e is kotlinx.coroutines.CancellationException) put(s.id, State.Idle)
                    else put(s.id, State.Failed(e.message ?: "下载失败"))
                }
            } finally {
                jobs.remove(s.id, coroutineContext[kotlinx.coroutines.Job])
            }
        }
    }

    fun cancel(id: Long) {
        jobs.remove(id)?.cancel()
        put(id, State.Idle)
    }

    /** 只打开所在文件夹，不自动执行安装包（刚下载的 exe/msi 直接跑掉太危险） */
    fun openFolder(path: String) {
        runCatching { Desktop.getDesktop().open(File(path).parentFile) }
    }

    fun formatTime(ms: Long): String =
        java.text.SimpleDateFormat("MM-dd HH:mm").format(java.util.Date(ms))
}

/**
 * 用户端：软件库。卡片列表 + 下载（下载完成用系统默认程序打开；APK/EXE/MSI 均交给系统）。
 * 图标用首字色块，避免引网络图片加载器（桌面端没有通用 AsyncImage）。
 */
@Composable
internal fun SoftwarePanel(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    var rows by remember { mutableStateOf<List<SoftwareItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var refreshTip by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<SoftwareItem?>(null) }
    var tick by remember { mutableStateOf(0) }
    // 下载状态放在 SoftwareDownloads（object）里：切换页面回来进度/完成态还在
    val dlStates by SoftwareDownloads.states.collectAsState()

    LaunchedEffect(session.server, session.token, platform, tick) {
        val slot = "software:${platform}:${keyword.trim()}"
        val cached = SwrCache.get<List<SoftwareItem>>(session, slot)
        if (cached != null) rows = cached
        // 有缓存就别闪骨架屏（切页/刷新都先出上次结果），没缓存才 loading
        loading = cached == null
        err = null
        try {
            val list = api.softwareList(session.token, platform.ifBlank { null }, keyword.trim())
            rows = list
            SwrCache.put(session, slot, list)
        } catch (e: Exception) {
            if (!e.canceled()) {
                // 缓存命中且用户正在看列表时，后台刷新失败不该把已有内容整块换成错误页；
                // 保留旧列表，只在提示条里说明刷新失败（没缓存时才走错误态）
                if (rows.isNotEmpty()) refreshTip = "刷新失败：" + (e.message ?: "")
                else err = e.message ?: "加载失败"
            }
        } finally {
            loading = false
        }
    }

    // 列表每次变化都认领已下载文件（切页面/重启后仍显示「已下载」）
    LaunchedEffect(rows) { rows.forEach { SoftwareDownloads.adoptExisting(it) } }

    Column(Modifier.fillMaxSize()) {
        KbColumnHeader("软件库", if (refreshTip.isNotBlank()) refreshTip
            else "下载常用软件；进度与「已下载」状态会保留，切页面回来不用重下") {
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
                val pillSrc = remember { MutableInteractionSource() }
                val pillHovered by pillSrc.collectIsHoveredAsState()
                Text(
                    label,
                    fontSize = 11.5.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) KbAccent else if (pillHovered) KbTextMain else KbTextSub,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (on) KbAccentSoft else if (pillHovered) KbHoverBg else Color.Transparent)
                        .hoverable(pillSrc)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { platform = p }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                loading -> KbSkeletonList(4)
                err != null -> KbEmptyState("!", "加载失败", err ?: "", "重试") { tick++ }
                rows.isEmpty() -> KbEmptyState(MenuKind.SOFTWARE, "暂无上架软件", "管理员上传后会显示在这里")
                else -> {
                    val swListState = rememberLazyListState()
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            Modifier.fillMaxSize().padding(start = 14.dp, end = 18.dp),
                            state = swListState,
                            contentPadding = PaddingValues(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(rows, key = { it.id }) { s ->
                                val cardSrc = remember { MutableInteractionSource() }
                                val cardHovered by cardSrc.collectIsHoveredAsState()
                                KbSurface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .hoverable(cardSrc)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable { detail = s },
                                    shape = RoundedCornerShape(12.dp),
                                    borderColor = if (cardHovered) KbCardBorderHover else KbCardBorder,
                                ) {
                                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        SoftwarePlatformBadge(s.platform, size = 42, corner = 11)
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
                                        SoftwareDownloadAction(s, session, api, dlStates[s.id] ?: SoftwareDownloads.State.Idle)
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(swListState),
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .padding(end = 3.dp, top = 4.dp, bottom = 8.dp),
                            style = defaultScrollbarStyle().copy(
                                thickness = 6.dp,
                                unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.30f),
                                hoverColor = Color(0xFF475569).copy(alpha = 0.60f),
                            ),
                        )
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
                    SoftwarePlatformBadge(s.platform, size = 34, corner = 9)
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
                SelectionContainer {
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
                }
            },
            confirmButton = {
                SoftwareDownloadAction(
                    s, session, api,
                    dlStates[s.id] ?: SoftwareDownloads.State.Idle,
                    idleText = "立即下载",
                )
            },
            dismissButton = { KbGhostAction("关闭") { detail = null } },
        )
    }
}

/** 软件卡 / 详情弹窗共用的下载动作区：按状态渲染进度、完成时间、失败重试。 */
@Composable
private fun SoftwareDownloadAction(
    s: SoftwareItem,
    session: Session,
    api: ApiClient,
    st: SoftwareDownloads.State,
    idleText: String = "下载",
) {
    when (st) {
        is SoftwareDownloads.State.Downloading -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.width(170.dp), horizontalAlignment = Alignment.End) {
                Text(
                    buildString {
                        append("${st.percent}%")
                        if (st.total > 0) append(" · ${swSize(st.received)} / ${swSize(st.total)}")
                        else append(" · ${swSize(st.received)}")
                        if (st.speed > 0) append(" · ${swSize(st.speed)}/s")
                    },
                    fontSize = 10.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                KbProgressBar(st.fraction)
            }
            KbGhostAction("取消") { SoftwareDownloads.cancel(s.id) }
        }
        is SoftwareDownloads.State.Done -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "已下载 · ${SoftwareDownloads.formatTime(st.finishedAt)}",
                fontSize = 10.5.sp, color = KbTileGreen.second, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            KbGhostAction("打开文件夹") { SoftwareDownloads.openFolder(st.path) }
        }
        is SoftwareDownloads.State.Failed -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                st.message, fontSize = 10.5.sp, color = KbTileRose.second,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp),
            )
            KbPrimaryAction("重试") { SoftwareDownloads.start(session, api, s) }
        }
        else -> KbPrimaryAction(idleText) { SoftwareDownloads.start(session, api, s) }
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
    var noteOk by remember { mutableStateOf(true) }
    var q by remember { mutableStateOf("") }
    var platformFilter by remember { mutableStateOf("ALL") }
    var tick by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<SoftwareItem?>(null) }
    var deleteTarget by remember { mutableStateOf<SoftwareItem?>(null) }

    // 切换服务器/账号：重置分页、搜索与删除弹窗，防止跨账号误操作
    LaunchedEffect(session.server, session.token) {
        rows = emptyList()
        total = 0L
        page = 0
        q = ""
        platformFilter = "ALL"
        deleteTarget = null
        edit = null
        open = false
        note = ""
    }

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

    val shownRows = remember(rows, q, platformFilter) {
        val kw = q.trim()
        rows.filter { s ->
            val okPlat = platformFilter == "ALL" || s.platform.equals(platformFilter, ignoreCase = true)
            val okKw = kw.isEmpty() ||
                s.name.contains(kw, ignoreCase = true) ||
                s.category.contains(kw, ignoreCase = true) ||
                s.versionName.contains(kw, ignoreCase = true)
            okPlat && okKw
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            title = "软件库管理",
            subtitle = "共 $total 款软件 · 上传安装包、维护版本信息与上下架",
            onRefresh = { tick++ },
            actions = {
                AdminButton("+ 上传软件", primary = true) { edit = null; open = true }
            },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchBox(q, { q = it }, Modifier.width(240.dp), "筛选本页：名称 / 分类 / 版本")
            SortChip("全部", platformFilter == "ALL") { platformFilter = "ALL" }
            SortChip("Windows", platformFilter == "WINDOWS") { platformFilter = "WINDOWS" }
            SortChip("Android", platformFilter == "ANDROID") { platformFilter = "ANDROID" }
            SortChip("其它", platformFilter == "OTHER") { platformFilter = "OTHER" }
            Spacer(Modifier.weight(1f))
            if (note.isNotEmpty()) {
                AdminChip(
                    note,
                    if (noteOk) Color(0xFFF0FDF4) else Color(0xFFFEF2F2),
                    if (noteOk) Color(0xFF15803D) else AdminErrRed,
                )
            }
        }
        HorizontalDivider(color = KbBorder)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
        ) {
            KbTableHead(listOf("软件" to 3f, "平台" to 0.9f, "分类" to 1f, "版本" to 0.9f, "大小" to 0.9f, "下载" to 0.7f, "状态" to 0.9f, "操作" to 1.85f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList(6)
                    err != null -> AdminError(err ?: "加载失败", { tick++ })
                    shownRows.isEmpty() -> AdminHint(
                        if (q.isNotBlank() || platformFilter != "ALL") "本页没有匹配的软件"
                        else "还没有软件，点击右上角「+ 上传软件」添加"
                    )
                    else -> {
                        val adminSwListState = rememberLazyListState()
                        Box(Modifier.fillMaxSize()) {
                            LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), state = adminSwListState) {
                                items(shownRows, key = { it.id }) { s ->
                                    KbTableRow {
                                        Row(Modifier.weight(3f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            SoftwarePlatformBadge(s.platform, size = 30, corner = 8)
                                            Spacer(Modifier.width(9.dp))
                                            Text(
                                                s.name,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = KbTextMain,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(swPlatform(s.platform), Modifier.weight(0.9f), fontSize = 11.sp, color = KbTextSub)
                                        Text(s.category.ifBlank { "—" }, Modifier.weight(1f), fontSize = 11.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(s.versionName.ifBlank { "—" }, Modifier.weight(0.9f), fontSize = 11.sp, color = KbTextSub, maxLines = 1)
                                        Text(swSize(s.fileSize), Modifier.weight(0.9f), fontSize = 11.sp, color = KbTextSub)
                                        Text("${s.downloadCount}", Modifier.weight(0.7f), fontSize = 11.sp, color = KbTextSub)
                                        Box(Modifier.weight(0.9f)) { KbTag(if (s.enabled) "已上架" else "已下架", if (s.enabled) KbTone.Success else KbTone.Neutral) }
                                        Row(Modifier.weight(1.85f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            AdminButton(if (s.enabled) "下架" else "上架") {
                                                scope.launch {
                                                    try {
                                                        api.adminToggleSoftware(session.token, s.id, !s.enabled)
                                                        note = if (!s.enabled) "已上架「${s.name}」" else "已下架「${s.name}」"
                                                        noteOk = true
                                                        tick++
                                                    } catch (e: Exception) {
                                                        if (!e.canceled()) {
                                                            note = "操作失败：${e.message}"
                                                            noteOk = false
                                                        }
                                                    }
                                                }
                                            }
                                            AdminButton("编辑") { edit = s; open = true }
                                            AdminButton("删除", danger = true) { deleteTarget = s }
                                        }
                                    }
                                }
                            }
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(adminSwListState),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(end = 2.dp, top = 4.dp, bottom = 4.dp),
                                style = defaultScrollbarStyle().copy(
                                    thickness = 6.dp,
                                    unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.30f),
                                    hoverColor = Color(0xFF475569).copy(alpha = 0.60f),
                                ),
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = KbBorder)
            KbPager(total = total, page = page, size = size, onPage = { page = it })
        }
    }

    if (open) {
        SoftwareEditDialog(session, api, edit, onDismiss = { open = false }, onSaved = { note = "已保存"; noteOk = true; open = false; tick++ })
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
                        try {
                            api.adminDeleteSoftware(session.token, s.id)
                            note = "已删除「${s.name}」"
                            noteOk = true
                            // 删掉本页最后一条且不在第一页：回退一页，别停在一页空表
                            if (rows.size == 1 && page > 0) page-- else tick++
                        } catch (e: Exception) {
                            if (!e.canceled()) {
                                note = "删除失败：${e.message}"
                                noteOk = false
                            }
                        }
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
                        val dlgPillSrc = remember { MutableInteractionSource() }
                        val dlgPillHovered by dlgPillSrc.collectIsHoveredAsState()
                        Text(
                            label, fontSize = 11.5.sp,
                            color = if (on) Color.White else KbTextMain,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (on) KbAccent else if (dlgPillHovered) KbBorder else KbHoverBg)
                                .hoverable(dlgPillSrc)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { platform = v }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(category, { category = it }, singleLine = true, shape = RoundedCornerShape(10.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), label = { Text("分类", fontSize = 11.sp) }, modifier = Modifier.weight(1.2f))
                    OutlinedTextField(version, { version = it }, singleLine = true, shape = RoundedCornerShape(10.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), label = { Text("版本", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    OutlinedTextField(sort, { sort = it.filter { c -> c.isDigit() } }, singleLine = true, shape = RoundedCornerShape(10.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), label = { Text("排序", fontSize = 11.sp) }, modifier = Modifier.width(86.dp))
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