package com.kb.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kdroidfilter.webview.web.LoadingState
import io.github.kdroidfilter.webview.web.WebContent
import io.github.kdroidfilter.webview.web.WebView
import io.github.kdroidfilter.webview.web.WebViewState
import io.github.kdroidfilter.webview.wry.WryWebViewPanel
import java.awt.Desktop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI

// 共享文档空间（2026-11-16 新增）：左＝我的空间，中＝空间内文档，右＝只读阅读
//   ⚠️ 正文取的是后端 content 字段（HTML 快照）；协同实时正文在 kb_shared_document.yjs_state，
//   REST 不下发（@JsonIgnore），桌面端只读快照属于既定口径，编辑仍在 Web 端。

private val ShareRailBg = Color(0xFFFAFBFC)
private val ShareErrRed = Color(0xFFDC2626)

/** 左侧「全部文档」虚拟空间：spaceId 用这个值表示跨空间视图（真实空间 id 都是正数） */
private const val ALL_SPACES = -1L

@Composable
fun SharesPanel(
    session: Session,
    isSysAdmin: Boolean = false,
    jumpTarget: Pair<Long, Long>? = null,
    onJumpConsumed: () -> Unit = {},
    onEditorModeChange: (Boolean) -> Unit = {},
) {
    val api = remember(session) { ApiClient(session.server) }
    val officeApi = remember(session) { ShareOfficeClient(session.server) }
    val scope = rememberCoroutineScope()
    var spaces by remember { mutableStateOf<List<AgentSpace>>(emptyList()) }
    var spaceId by remember { mutableStateOf<Long?>(null) }
    var docs by remember { mutableStateOf<List<SharedDocItem>>(emptyList()) }
    var docId by remember { mutableStateOf<Long?>(null) }
    // 文档实际所属空间：跨空间视图里 spaceId 是虚拟值，详情/版本/浏览器跳转都要用真实 spaceId
    var docShareId by remember { mutableStateOf<Long?>(null) }
    var detail by remember { mutableStateOf<SharedDocItem?>(null) }
    // 协同正文（本地解析 yjs_state）：拿到就用，拿不到/解析失败回退 content 快照
    var yjsHtml by remember { mutableStateOf<String?>(null) }
    var yjsLive by remember { mutableStateOf(false) }
    // 拿不到协同正文时的原因（404 未部署 / empty 无状态 / parse 解析失败 / tooLarge 超限），
    // 只用于空正文时把「不可解析」换成能照着做的提示
    var yjsNote by remember { mutableStateOf("") }
    // 双链（本文引用 / 被引用），随详情一起加载
    var links by remember { mutableStateOf<DocLinks?>(null) }
    // 当前空间用量（GET /{id}/storage）；跨空间视图下不显示
    var spaceStorage by remember { mutableStateOf<SpaceStorage?>(null) }
    // 空间设置（改名/描述/删除）
    var showSpaceSettings by remember { mutableStateOf(false) }
    // 新建团队空间（达上限时可改为提交创建申请）
    var showCreateSpace by remember { mutableStateOf(false) }
    // 空间回收站（30 天内恢复已软删协作空间）
    var showSpaceTrash by remember { mutableStateOf(false) }
    // 扩容申请（空间管理员提，系统管理员在后台批）
    var showCapacity by remember { mutableStateOf(false) }
    // 内嵌 WebView 协同编辑（真协同）
    var showEditor by remember { mutableStateOf(false) }
    // 消除「套娃菜单栏」：
    //  - spacesCollapsed：收起最左「协作空间」列，在文档列表顶部用下拉直接切换空间（单列浏览）
    //  - navCollapsed：一键收起空间 + 文档两列，给阅读 / 协同编辑让出全宽画布（进入协同编辑自动收起）
    var spacesCollapsed by remember { mutableStateOf(false) }
    var navCollapsed by remember { mutableStateOf(false) }
    var spaceMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showEditor) {
        if (showEditor) navCollapsed = true
        onEditorModeChange(showEditor)
    }
    DisposableEffect(Unit) {
        onDispose { onEditorModeChange(false) }
    }
    // 管理员将当前文档存为团队模板
    var showSaveTemplate by remember { mutableStateOf(false) }

    // 浏览历史跳转直达指定协作空间与文档
    LaunchedEffect(jumpTarget) {
        val target = jumpTarget ?: return@LaunchedEffect
        val (sid, did) = target
        if (sid > 0L && did > 0L) {
            showEditor = false
            spaceId = sid
            docShareId = sid
            docId = did
        }
        onJumpConsumed()
    }

    // 历史版本：既用于手动回滚，也作为「拿不到 /yjs 又没快照」时的兜底正文来源
    var versions by remember { mutableStateOf<List<ApiClient.ShareVersionItem>>(emptyList()) }
    var versionsLoading by remember { mutableStateOf(false) }
    var versionsErr by remember { mutableStateOf<String?>(null) }
    var showVersions by remember { mutableStateOf(false) }
    var versionNote by remember { mutableStateOf("") }
    var versionsTick by remember { mutableStateOf(0) }
    // 空间成员管理（仅 OWNER/ADMIN 能改；后端仍会二次校验）
    var showMembers by remember { mutableStateOf(false) }
    var showJoinByInvite by remember { mutableStateOf(false) }
    val studyInviteClient = remember(session) { StudySelfClient(session.server) }
    // 外部分享链接（`/s/{token}`，只有能管理该文档的人可生成/撤销）
    var showShareLink by remember { mutableStateOf(false) }
    // 文档级权限（单篇覆盖空间权限，能管理该文档的人可改）
    var showDocPerm by remember { mutableStateOf(false) }
    // 文档安全属性（禁止复制 / 防截屏录屏 / 强制水印 / 禁止导出）
    var docSecurity by remember { mutableStateOf(DocSecurityAttrs()) }
    var showDocSecurity by remember { mutableStateOf(false) }
    var screenProtectApplied by remember { mutableStateOf(false) }
    // Office / WPS 外部编辑器联动
    var localOfficeApps by remember { mutableStateOf<List<LocalOfficeApp>>(emptyList()) }
    var activeOffice by remember { mutableStateOf<ActiveOfficeSession?>(null) }
    var officeModified by remember { mutableStateOf(false) }
    var officeBusy by remember { mutableStateOf(false) }
    var officeNotice by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // first=isError
    var importingDoc by remember { mutableStateOf(false) }
    var creatingDoc by remember { mutableStateOf(false) }
    var newDocMenuOpen by remember { mutableStateOf(false) }
    var showCreateDocDialog by remember { mutableStateOf(false) }
    var createDialogKind by remember { mutableStateOf("doc") }
    var showTemplateDialog by remember { mutableStateOf(false) }
    // 新建文档后待自动选中并进入协同编辑器的目标 (shareId, docId)
    var pendingCreatedDoc by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var pendingOpenEditorDocId by remember { mutableStateOf<Long?>(null) }
    var webReloadTick by remember { mutableStateOf(0) }
    // 文档整理：改标签 / 移动到其他空间
    var showOrganize by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        localOfficeApps = withContext(Dispatchers.IO) { OfficeBridge.detectInstalledApps() }
    }

    // Windows 系统级防截屏/录屏：仅在查看或编辑开启 noCapture 的共享文档时生效，切走自动解除
    val shouldProtectScreen = docSecurity.noCapture && docId != null
    DisposableEffect(shouldProtectScreen) {
        if (shouldProtectScreen) {
            screenProtectApplied = Win32ScreenProtect.setProtected(true)
        } else {
            Win32ScreenProtect.setProtected(false)
            screenProtectApplied = false
        }
        onDispose {
            if (shouldProtectScreen) {
                Win32ScreenProtect.setProtected(false)
                screenProtectApplied = false
            }
        }
    }

    // 监听外部 Office / WPS 编辑的本地副本变更（Ctrl+S 保存后立即高亮提示同步）
    LaunchedEffect(activeOffice) {
        val act = activeOffice ?: return@LaunchedEffect
        officeModified = false
        while (true) {
            kotlinx.coroutines.delay(1200)
            val changed = withContext(Dispatchers.IO) {
                act.file.exists() &&
                    (act.file.lastModified() != act.baselineMtime || act.file.length() != act.baselineSize)
            }
            if (changed) officeModified = true
        }
    }
    // 「全部文档」跨空间视图的批量改标签（Web 端 AllDocs 页的对应能力）。
    // 提交要给每篇真实 shareId，空间内那栏的 spaceId 是哨兵 -1，所以只在跨空间视图开放；
    // 空间内单篇改标签走「整理」对话框。
    var picked by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBatchTags by remember { mutableStateOf(false) }
    // 「导出全部」（GET /api/doc-shares/export，zip）：与 Web「全部文档」页的「导出全部」对应。
    // 只在这个跨空间视图出现——后端导出的本就是「我有权限的全部共享文档」，不分空间。
    var exporting by remember { mutableStateOf(false) }
    var exportPath by remember { mutableStateOf<java.nio.file.Path?>(null) }
    var exportErr by remember { mutableStateOf<String?>(null) }

    var spacesLoading by remember { mutableStateOf(true) }
    var docsLoading by remember { mutableStateOf(false) }
    var detailLoading by remember { mutableStateOf(false) }
    var spacesErr by remember { mutableStateOf<String?>(null) }
    var docsErr by remember { mutableStateOf<String?>(null) }
    var detailErr by remember { mutableStateOf<String?>(null) }
    var spacesTick by remember { mutableStateOf(0) }
    var docsTick by remember { mutableStateOf(0) }
    var detailTick by remember { mutableStateOf(0) }
    // 空间内检索与排序（纯本地：标题/标签关键字 + 更新时间/标题）
    var q by remember { mutableStateOf("") }
    var order by remember { mutableStateOf("time") }
    // 标签筛选（与 Web AllDocs 的 tagFilter 同口径：单选、大小写不敏感）。
    // 批量打标签之后要能一键筛出来，否则改完标签在长列表里找不到。
    var tag by remember { mutableStateOf<String?>(null) }
    // 类型 / 时间筛选（对齐 Web 的 typeFilter / timeFilter）：中栏只有 204dp，两组 chips 常驻会吃掉列表高度，
    // 所以收进一个「筛选」对话框里，只在标题行显示当前是否在筛。
    var typeFilter by remember { mutableStateOf<String?>(null) }
    var daysFilter by remember { mutableStateOf<Int?>(null) }
    var showFilter by remember { mutableStateOf(false) }

    // 切换服务器/账号：空间、文档、选中项与已打开的弹窗都属于上一个会话，先清掉再拉，
    // 避免旧 docId/docShareId 配新 token 继续编辑、回滚版本或改权限
    LaunchedEffect(session.server, session.token) {
        spaces = emptyList()
        spaceId = null
        docs = emptyList()
        docId = null
        docShareId = null
        detail = null
        yjsHtml = null
        versionNote = ""
        links = null
        spaceStorage = null
        versions = emptyList()
        showSpaceSettings = false
        showCreateSpace = false
        showCapacity = false
        showEditor = false
        showMembers = false
        showShareLink = false
        showDocPerm = false
        docSecurity = DocSecurityAttrs()
        showDocSecurity = false
        activeOffice = null
        officeModified = false
        officeNotice = null
        showOrganize = false
        showVersions = false
        picked = emptySet()
        showBatchTags = false
        newDocMenuOpen = false
        showCreateDocDialog = false
        showTemplateDialog = false
        pendingCreatedDoc = null
        pendingOpenEditorDocId = null
    }

    // 搜索词或筛选条件一变可见集合就变了，旧勾选留着会批量到当前看不见的文档
    LaunchedEffect(q, tag, typeFilter, daysFilter) { picked = emptySet() }

    /**
     * 导出全部共享文档（zip）到系统「下载」目录。
     * 没有文件选择器：桌面端全量导出是「一键得到一份备份」，弹选择框反而多一步；
     * 完成后把绝对路径摆出来并给「打开所在文件夹」，需要另存为的人自己拖走。
     */
    fun exportAll() {
        if (exporting) return
        exporting = true
        exportPath = null
        exportErr = null
        scope.launch {
            try {
                val home = java.nio.file.Paths.get(System.getProperty("user.home"))
                val downloads = home.resolve("Downloads")
                    .takeIf { java.nio.file.Files.isDirectory(it) } ?: home
                // 带时间戳：一小时内连导两次不会互相覆盖
                val stamp = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                exportPath = api.exportShareDocs(session.token, downloads.resolve("kb-export-$stamp.zip"))
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                exportErr = e.message ?: "导出失败"
            } finally {
                exporting = false
            }
        }
    }

    LaunchedEffect(session.server, session.token, spacesTick) {
        // 手动刷新（spacesTick>0）不吃缓存，避免「点了刷新还是旧列表」
        val cached = if (spacesTick == 0) SwrCache.get<List<AgentSpace>>(session, "shares-spaces") else null
        if (cached != null) spaces = cached
        spacesLoading = spaces.isEmpty()
        spacesErr = null
        try {
            spaces = api.myShares(session.token)
            SwrCache.put(session, "shares-spaces", spaces)
            // 首屏默认落到第一个空间；空间被删/换账号时回落到第一个
            if (spaceId == null || (spaceId != ALL_SPACES && spaces.none { it.id == spaceId })) spaceId = spaces.firstOrNull()?.id
        } catch (e: Exception) {
            e.rethrowCancel()
            spacesErr = e.message ?: "加载失败"
        } finally {
            spacesLoading = false
        }
    }

    // 空间用量：切空间/刷新文档后重拉（失败静默，不显示该行）
    LaunchedEffect(session.server, session.token, spaceId, docsTick) {
        val sid = spaceId
        if (sid == null || sid == ALL_SPACES) {
            spaceStorage = null
            return@LaunchedEffect
        }
        spaceStorage = try {
            api.spaceStorage(session.token, sid)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e   // 切空间时正常取消，别当成失败
        } catch (e: Exception) {
            null
        }
    }

    LaunchedEffect(session.server, session.token, spaceId, docsTick) {
        val sid = spaceId ?: return@LaunchedEffect
        val slot = "shares-docs:$sid"
        // 手动刷新/增删改后的 docsTick>0 不吃缓存；普通切页用缓存做到「秒开」。
        // 处理过的 tick 立即消费掉，否则第一次刷新后 docsTick 永远 >0，后面切空间再也吃不到缓存
        val forceRefresh = docsTick > 0
        if (forceRefresh) docsTick = 0
        val cached = if (!forceRefresh) SwrCache.get<List<SharedDocItem>>(session, slot) else null
        docsLoading = cached == null
        docsErr = null
        docs = cached ?: emptyList()
        docId = null
        docShareId = null
        detail = null
        // 换空间/刷新后旧勾选与旧筛选都已不在列表里：留着会「筛出空列表」，用户以为文档没了
        picked = emptySet()
        tag = null
        typeFilter = null
        daysFilter = null
        // 缓存命中时先把第一篇选中，列表和右侧详情不会有一段空白
        cached?.firstOrNull()?.let { first ->
            docId = first.id
            docShareId = first.takeIf { it.shareId > 0 }?.shareId
        }
        // 缓存命中时用户可能已经在后台请求期间点了别的文档，成功返回不能把他的选择抢回第一篇
        val chosenBeforeFetch = docId
        val pendingTarget = pendingCreatedDoc
        try {
            docs = if (sid == ALL_SPACES) api.allShareDocs(session.token)
            else api.shareDocs(session.token, sid)
            SwrCache.put(session, slot, docs)
            if (pendingTarget != null) {
                // 无论本次列表是否已出现新文档都消费掉，避免后续刷新反复强选它
                pendingCreatedDoc = null
            }
            if (pendingTarget != null && docs.any { it.id == pendingTarget.second }) {
                docShareId = pendingTarget.first
                docId = pendingTarget.second
            } else if (chosenBeforeFetch == null || docs.none { it.id == chosenBeforeFetch }) {
                val first = docs.firstOrNull()
                docId = first?.id
                // 「全部文档」视图下 sid 是虚拟哨兵 -1，不能当 shareId 用，否则后续详情/版本/链接全部 404
                docShareId = first?.takeIf { it.shareId > 0 }?.shareId
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            docsErr = e.message ?: "加载失败"
        } finally {
            docsLoading = false
        }
    }

    LaunchedEffect(session.server, session.token, docShareId, docId, detailTick) {
        val sid = docShareId ?: return@LaunchedEffect
        val did = docId ?: return@LaunchedEffect
        detailLoading = true
        detailErr = null
        detail = null
        docSecurity = DocSecurityAttrs()
        links = null
        try {
            val loaded = api.shareDocDetail(session.token, sid, did)
            detail = loaded
            if (loaded != null) {
                val spName = spaces.firstOrNull { it.id == sid }?.name.orEmpty()
                DesktopHistoryStore.recordSharedDoc(session, sid, did, loaded.title, spName)
            }
            docSecurity = runCatching { officeApi.getDocSecurity(session.token, sid, did) }
                .getOrDefault(DocSecurityAttrs())
            // 双链：本文 [[标题]] 引用了谁 / 谁引用了本文（可选信息，失败不打断阅读）
            links = try {
                api.shareDocLinks(session.token, sid, did)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null   // 双链失败不打断阅读
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            detailErr = e.message ?: "加载失败"
        } finally {
            detailLoading = false
        }
        // 协同正文：relay 每 5s 落库一次，读到的就是准实时内容；解析失败静默回退快照
        yjsHtml = null
        yjsLive = false
        yjsNote = ""
        try {
            val y = api.shareDocYjs(session.token, sid, did)
            val b64 = y?.state
            if (b64.isNullOrBlank()) {
                yjsNote = if (y?.tooLarge == true) "tooLarge" else "empty"
            } else {
                // 协同状态可达 8MB，base64 解码 + 解析放后台线程，别卡住 UI
                val html = withContext(Dispatchers.Default) {
                    YjsHtml.toHtml(java.util.Base64.getDecoder().decode(b64))
                }
                if (!html.isNullOrBlank()) {
                    yjsHtml = html
                    yjsLive = true
                } else {
                    yjsNote = "parse"
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // 回退快照，不打断阅读；记下原因，供空正文时给出准确提示
            yjsNote = e.message ?: "error"
        }

        // 兜底：没有 /yjs（旧 jar）且 content 快照也是空的时候，用最近一个历史版本的
        // yjs_state 解析正文——versions 是早已部署的端点，用户不必等后端升级。
        versionNote = ""
        if (yjsHtml == null && detail?.content.isNullOrBlank()) {
            runCatching { api.shareDocVersions(session.token, sid, did) }.getOrNull()?.let { vs ->
                val v = vs.firstOrNull()
                val html = v?.yjsState?.let { b64 ->
                    withContext(Dispatchers.Default) {
                        runCatching { YjsHtml.toHtml(java.util.Base64.getDecoder().decode(b64)) }.getOrNull()
                    }
                }
                if (!html.isNullOrBlank()) {
                    yjsHtml = html
                    versionNote = "版本 #${v.id}（${fmtSharedTime(v.createdAt)}）"
                }
            }
        }
    }

    // 版本面板打开时才拉列表（后端返回完整实体，含大字段，不能每次进详情都拉）
    LaunchedEffect(session.server, session.token, showVersions, docShareId, docId, versionsTick) {
        if (!showVersions) return@LaunchedEffect
        val sid = docShareId ?: return@LaunchedEffect
        val did = docId ?: return@LaunchedEffect
        versionsLoading = true
        versionsErr = null
        try {
            versions = api.shareDocVersions(session.token, sid, did)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            versionsErr = e.message ?: "版本列表加载失败"
        } finally {
            versionsLoading = false
        }
    }

    val space = spaces.firstOrNull { it.id == (docShareId ?: spaceId) }
    val writableSpaces = remember(spaces) {
        spaces.filter { isEditablePerm(it.myPermission) && !it.status.equals("ARCHIVED", ignoreCase = true) }
    }

    fun openCreateDialog(kind: String) {
        createDialogKind = kind
        showCreateDocDialog = true
    }

    fun createDocWithContent(targetSid: Long, title: String, content: String) {
        if (creatingDoc || targetSid <= 0) return
        val finalTitle = title.trim().ifBlank { "未命名文档" }
        creatingDoc = true
        officeNotice = null
        scope.launch {
            try {
                val createdId = api.createShareDoc(session.token, targetSid, finalTitle, content)
                pendingCreatedDoc = targetSid to createdId
                pendingOpenEditorDocId = createdId
                if (spaceId != targetSid && spaceId != ALL_SPACES) {
                    spaceId = targetSid
                }
                docsTick++
                docShareId = targetSid
                docId = createdId
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                officeNotice = true to (e.message ?: "新建失败")
            } finally {
                creatingDoc = false
            }
        }
    }

    fun createDocInSpace(targetSid: Long, kind: String, customTitle: String = "") {
        val (defaultTitle, seedContent) = when (kind) {
            "flowchart" -> "未命名流程图" to """<div data-type="flowchart-block" title="流程图"></div>"""
            "mindmap" -> "未命名导图" to """<div data-type="mindmap-block" title="思维导图"></div>"""
            "sheet" -> "未命名电子表格" to """<div data-type="sheet-block" title="电子表格"></div>"""
            else -> "未命名文档" to ""
        }
        createDocWithContent(targetSid, customTitle.trim().ifBlank { defaultTitle }, seedContent)
    }

    fun importDocIntoCurrentSpace() {
        val targetSid = spaceId?.takeIf { it > 0 } ?: return
        if (importingDoc) return
        scope.launch {
            val file = withContext(Dispatchers.IO) { OfficeBridge.pickImportFile() } ?: return@launch
            importingDoc = true
            officeNotice = null
            try {
                val res = officeApi.importNewDoc(session.token, targetSid, file)
                docsTick++
                if (res.docId > 0) {
                    docShareId = res.shareId
                    docId = res.docId
                }
                officeNotice = false to "已导入文档「${res.title.ifBlank { file.name }}」"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                officeNotice = true to (e.message ?: "导入文档失败")
            } finally {
                importingDoc = false
            }
        }
    }

    fun openDocInExternalOffice(app: LocalOfficeApp) {
        val sid = docShareId?.takeIf { it > 0 } ?: return
        val did = docId ?: return
        val title = detail?.title?.ifBlank { null } ?: docs.firstOrNull { it.id == did }?.title.orEmpty()
        if (officeBusy) return
        officeBusy = true
        officeNotice = null
        scope.launch {
            try {
                val res = officeApi.exportOffice(session.token, sid, did, title, app.format)
                withContext(Dispatchers.IO) { OfficeBridge.launchApp(app, res.file) }
                activeOffice = ActiveOfficeSession(
                    shareId = sid,
                    docId = did,
                    docTitle = title.ifBlank { "未命名文档" },
                    format = res.format,
                    appLabel = app.label,
                    file = res.file,
                    baselineMtime = res.file.lastModified(),
                    baselineSize = res.file.length(),
                )
                officeModified = false
                officeNotice = false to "已通过「${app.label}」打开本地副本（.${res.format}），保存后可一键同步回共享文档"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                officeNotice = true to (e.message ?: "导出或打开外部编辑器失败")
            } finally {
                officeBusy = false
            }
        }
    }

    fun syncActiveOfficeBack() {
        val act = activeOffice ?: return
        if (officeBusy) return
        officeBusy = true
        officeNotice = null
        scope.launch {
            try {
                officeApi.importOverwriteDoc(session.token, act.shareId, act.docId, act.file, updateTitle = false)
                activeOffice = act.copy(
                    baselineMtime = act.file.lastModified(),
                    baselineSize = act.file.length(),
                )
                officeModified = false
                detailTick++
                docsTick++
                if (showEditor) webReloadTick++
                officeNotice = false to "已将外部修改同步回共享文档（服务端已自动保留历史备份）"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                officeNotice = true to (e.message ?: "同步失败")
            } finally {
                officeBusy = false
            }
        }
    }

    fun importOverwriteCurrentDoc() {
        val sid = docShareId?.takeIf { it > 0 } ?: return
        val did = docId ?: return
        if (officeBusy) return
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                OfficeBridge.pickImportFile("选择 Office / WPS 文件覆盖同步到当前文档")
            } ?: return@launch
            officeBusy = true
            officeNotice = null
            try {
                officeApi.importOverwriteDoc(session.token, sid, did, file, updateTitle = false)
                detailTick++
                docsTick++
                if (showEditor) webReloadTick++
                officeNotice = false to "已从「${file.name}」覆盖同步正文（已自动留存历史备份）"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                officeNotice = true to (e.message ?: "覆盖同步失败")
            } finally {
                officeBusy = false
            }
        }
    }

    // 跨空间视图的标签清单：从当前列表聚合（小写去重、保留原始大小写、按名称排序，与 Web allTags 同口径）
    val allTags = remember(docs) {
        docs.flatMap { d ->
            (d.tags ?: "").split(SHARED_TAG_SEP).map { it.trim() }.filter { it.isNotEmpty() }
        }.groupBy { it.lowercase() }.values.map { it.first() }.sorted()
    }

    val shownDocs = remember(docs, q, order, tag, typeFilter, daysFilter) {
        val kw = q.trim()
        val pickedTag = tag
        val pickedType = typeFilter
        val since = daysFilter?.let { System.currentTimeMillis() - it.toLong() * 86_400_000L }
        val filtered = docs.filter { d ->
            val kwOk = kw.isEmpty() || d.title.contains(kw, ignoreCase = true) ||
                (d.tags?.contains(kw, ignoreCase = true) == true)
            val tagOk = pickedTag == null || (d.tags ?: "").split(SHARED_TAG_SEP)
                .any { it.trim().equals(pickedTag, ignoreCase = true) }
            val typeOk = pickedType == null || effectiveShareDocType(d).equals(pickedType, ignoreCase = true)
            // 时间取不到（空 / 格式异常）时按「不满足」处理：宁可少显示，也不要让陈旧文档混进「近 7 天」
            val timeOk = since == null || (sharedDocMillis(d.updatedAt) ?: 0L) >= since
            kwOk && tagOk && typeOk && timeOk
        }
        if (order == "title") filtered.sortedBy { it.title.lowercase() }
        else filtered.sortedByDescending { it.updatedAt }
    }

    Row(Modifier.fillMaxSize()) {
        // ---- 左：我的协作空间（可收起，消除三层嵌套侧栏） ----
        if (!navCollapsed && !spacesCollapsed) {
            Column(Modifier.width(196.dp).fillMaxHeight().background(ShareRailBg)) {
                KbColumnHeader("协作空间", "我的空间") {
                    KbMiniIconButton("＋", "新建团队空间") { showCreateSpace = true }
                    Spacer(Modifier.width(2.dp))
                    KbMiniIconButton("↗", "凭邀请链接加入空间") { showJoinByInvite = true }
                    Spacer(Modifier.width(2.dp))
                    KbMiniIconButton("↻", "刷新") { spacesTick++ }
                    Spacer(Modifier.width(2.dp))
                    KbMiniIconButton("‹", "收起空间栏") { spacesCollapsed = true }
                }
                HorizontalDivider(color = KbBorder)
                Box(Modifier.weight(1f)) {
                    when {
                        spacesLoading -> ShareHint("加载中…", glyph = "⏳")
                        spacesErr != null -> ShareError(spacesErr ?: "", onRetry = { spacesTick++ })
                        spaces.isEmpty() -> ShareHint("还没有协作空间\n点上方「＋」新建团队空间，或点「↗」凭邀请链接加入")
                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            // 跨空间视图：一次列出所有空间里我可见的文档（后端 /docs/all，带截断护栏）
                            item {
                                AllDocsRow(
                                    sel = spaceId == ALL_SPACES,
                                    count = if (spaceId == ALL_SPACES) docs.size else 0,
                                ) { spaceId = ALL_SPACES }
                            }
                            items(spaces, key = { it.id }) { s ->
                                SpaceRow(s, sel = s.id == spaceId) { spaceId = s.id }
                            }
                        }
                    }
                }
                HorizontalDivider(color = KbBorder)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { showSpaceTrash = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "空间回收站",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = KbTextMain,
                    )
                    Spacer(Modifier.weight(1f))
                    Text("30 天内可恢复 ›", fontSize = 11.sp, color = KbTextSub)
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
        }

        // ---- 中：空间内文档（可与空间栏一起收起，给协同编辑/阅读让出全屏宽度） ----
        if (!navCollapsed) {
            Column(Modifier.width(214.dp).fillMaxHeight()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (spacesCollapsed) {
                        KbMiniIconButton("›", "展开空间栏") { spacesCollapsed = false }
                        Spacer(Modifier.width(4.dp))
                    }
                    Box(Modifier.weight(1f)) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (spacesCollapsed) {
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .clickable { spaceMenuOpen = true }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    } else Modifier
                                ),
                        ) {
                            Text(
                                (if (spaceId == ALL_SPACES) "全部文档" else (space?.name?.ifBlank { "文档" } ?: "文档")) +
                                    if (spacesCollapsed) " ▾" else "",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = KbTextMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                when {
                                    shownDocs.isNotEmpty() -> "${shownDocs.size} 篇文档"
                                    spaceId == null || spaceId == ALL_SPACES -> "选择左侧空间"
                                    else -> "暂无文档"   // 已选空间但加载中/搜索无结果，不再显示误导性的「选择左侧空间」
                                },
                                fontSize = 10.5.sp,
                                color = KbTextSub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (spacesCollapsed) {
                            DropdownMenu(expanded = spaceMenuOpen, onDismissRequest = { spaceMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            (if (spaceId == ALL_SPACES) "● " else "") + "全部文档",
                                            fontSize = 12.sp,
                                            color = if (spaceId == ALL_SPACES) KbPrimary else KbTextMain,
                                        )
                                    },
                                    onClick = { spaceId = ALL_SPACES; spaceMenuOpen = false },
                                )
                                for (s in spaces) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                (if (s.id == spaceId) "● " else "") + s.name.ifBlank { "未命名空间" },
                                                fontSize = 12.sp,
                                                color = if (s.id == spaceId) KbPrimary else KbTextMain,
                                            )
                                        },
                                        onClick = { spaceId = s.id; spaceMenuOpen = false },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("＋ 新建团队空间", fontSize = 12.sp, color = KbPrimary) },
                                    onClick = { spaceMenuOpen = false; showCreateSpace = true },
                                )
                            }
                        }
                    }
                    if (spaceId != null && spaceId != ALL_SPACES) {
                        val curSpace = spaces.firstOrNull { it.id == spaceId }
                        val curArchived = curSpace?.status?.equals("ARCHIVED", ignoreCase = true) == true
                        if (!curArchived && isEditablePerm(curSpace?.myPermission)) {
                            KbMiniIconButton(
                                if (importingDoc) "…" else "⤒",
                                "一键导入 Office / WPS / 文档",
                            ) { importDocIntoCurrentSpace() }
                        }
                        KbMiniIconButton("◎", "成员") { showMembers = true }
                        KbMiniIconButton("⚙", "空间设置") { showSpaceSettings = true }
                    }
                    if (spaceId == ALL_SPACES) {
                        val filtering = typeFilter != null || daysFilter != null
                        KbMiniIconButton(if (filtering) "≡✓" else "≡", if (filtering) "筛选（已启用）" else "筛选") { showFilter = true }
                        KbMiniIconButton(if (exporting) "…" else "⤓", "导出全部（zip）") { exportAll() }
                    }
                    if (spaceId != null) {
                        KbMiniIconButton("↻", "刷新文档") { docsTick++ }
                    }
                    KbMiniIconButton("«", "收起文档目录") { navCollapsed = true }
                }
            // 空间用量（团队空间常有上限，超出前给个直观数字）
            val curSpaceInfo = spaces.firstOrNull { it.id == spaceId }
            val st = spaceStorage
            if (spaceId != null && spaceId != ALL_SPACES && st != null) {
                val cap = st.capacity
                val over = cap != null && cap > 0 && st.used >= cap
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已用 " + fmtShareSize(st.used).ifBlank { "0 B" } +
                            if (cap != null && cap > 0) " / " + fmtShareSize(cap) else " / 不限",
                        fontSize = 10.5.sp,
                        color = if (over) ShareErrRed else KbTextSub,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    )
                    if (curSpaceInfo != null && curSpaceInfo.myPermission.uppercase().let { it == "OWNER" || it == "ADMIN" }) {
                        TextButton(
                            onClick = { showCapacity = true },
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) { Text("扩容", fontSize = 10.5.sp) }
                    }
                }
            }
            // 空间安全保护状态条（开启后立即对空间内全部文档生效；管理员点击直达空间设置）
            if (spaceId != null && spaceId != ALL_SPACES && curSpaceInfo != null && curSpaceInfo.hasSecurity) {
                val secTags = buildList {
                    if (curSpaceInfo.noCopy) add("禁复制")
                    if (curSpaceInfo.noCapture) add("防截屏")
                    if (curSpaceInfo.watermark) add("水印")
                    if (curSpaceInfo.noExport) add("禁导出")
                }
                val canAdminCur = curSpaceInfo.myPermission.uppercase().let { it == "OWNER" || it == "ADMIN" }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0xFFFFFBEB))
                        .border(0.8.dp, Color(0xFFFDE68A), RoundedCornerShape(7.dp))
                        .then(
                            if (canAdminCur) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { showSpaceSettings = true }
                            else Modifier
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text("🛡", fontSize = 11.sp)
                    Text(
                        "空间安全：" + secTags.joinToString("·"),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF92400E),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (canAdminCur) {
                        Text("设置", fontSize = 10.5.sp, color = KbPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // 空间归档只读状态条（归档空间屏蔽新建/编辑/导入/删除，管理员可点「管理」恢复活跃）
            if (spaceId != null && spaceId != ALL_SPACES && curSpaceInfo != null && curSpaceInfo.status.equals("ARCHIVED", ignoreCase = true)) {
                val canAdminCur = curSpaceInfo.myPermission.uppercase().let { it == "OWNER" || it == "ADMIN" }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0xFFF1F5F9))
                        .border(0.8.dp, Color(0xFFCBD5E1), RoundedCornerShape(7.dp))
                        .then(
                            if (canAdminCur) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { showSpaceSettings = true }
                            else Modifier
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        "已归档 · 只读封存",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF475569),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (canAdminCur) {
                        Text("恢复", fontSize = 10.5.sp, color = KbPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // 空间内新建文档 / 流程图 / 思维导图 / 电子表格快捷条（对齐 Web 端「新建 ▾」）
            val activeSpaceForCreate = spaces.firstOrNull { it.id == spaceId }
            val activeSpaceArchived = activeSpaceForCreate?.status?.equals("ARCHIVED", ignoreCase = true) == true
            val canCreateHere = (activeSpaceForCreate != null && !activeSpaceArchived && isEditablePerm(activeSpaceForCreate.myPermission)) ||
                (spaceId == ALL_SPACES && writableSpaces.isNotEmpty())
            if (canCreateHere) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(KbPrimary)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(enabled = !creatingDoc) {
                                if (spaceId == ALL_SPACES) openCreateDialog("doc")
                                else newDocMenuOpen = true
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (creatingDoc) "正在创建…" else "＋ 新建文档 / 图表 ▾",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    val targetSid = activeSpaceForCreate?.id ?: 0L
                    DropdownMenu(expanded = newDocMenuOpen, onDismissRequest = { newDocMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { ShareMenuItemLabel(ShareIconKind.DOC, "空白文档") },
                            onClick = { newDocMenuOpen = false; createDocInSpace(targetSid, "doc") }
                        )
                        DropdownMenuItem(
                            text = { ShareMenuItemLabel(ShareIconKind.FLOWCHART, "流程图") },
                            onClick = { newDocMenuOpen = false; createDocInSpace(targetSid, "flowchart") }
                        )
                        DropdownMenuItem(
                            text = { ShareMenuItemLabel(ShareIconKind.MINDMAP, "思维导图") },
                            onClick = { newDocMenuOpen = false; createDocInSpace(targetSid, "mindmap") }
                        )
                        DropdownMenuItem(
                            text = { ShareMenuItemLabel(ShareIconKind.SHEET, "电子表格") },
                            onClick = { newDocMenuOpen = false; createDocInSpace(targetSid, "sheet") }
                        )
                        HorizontalDivider(color = KbBorder)
                        DropdownMenuItem(
                            text = { ShareMenuItemLabel(ShareIconKind.TEMPLATE, "从模板新建…") },
                            onClick = { newDocMenuOpen = false; showTemplateDialog = true }
                        )
                        DropdownMenuItem(
                            text = {
                                ShareMenuItemLabel(
                                    ShareIconKind.IMPORT,
                                    "导入本地文件（Word / Excel / WPS / PDF / MD）",
                                    tint = KbTextSub,
                                )
                            },
                            onClick = { newDocMenuOpen = false; importDocIntoCurrentSpace() }
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchBox(q, { q = it }, Modifier.weight(1f))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SortChip("最近更新", order == "time") { order = "time" }
                Spacer(Modifier.width(6.dp))
                SortChip("标题", order == "title") { order = "title" }
            }
            // 标签筛选：横向滚动一行（标签个数不定，中栏只有 204dp，换行会吃掉列表高度）
            if (spaceId == ALL_SPACES && allTags.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SortChip("全部标签", tag == null) { tag = null }
                    allTags.forEach { t ->
                        val active = tag?.equals(t, ignoreCase = true) ?: false
                        Spacer(Modifier.width(4.dp))
                        SortChip(t, active) { tag = if (active) null else t }
                    }
                }
            }
            // 批量改标签只在「全部文档」出现：空间内单篇改标签已有「整理」对话框，
            // 而且那栏的 spaceId 是哨兵 -1，拿去提交会 404
            if (spaceId == ALL_SPACES) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (picked.isEmpty()) "勾选文档可批量改标签" else "已选 ${picked.size} 篇",
                        fontSize = 10.5.sp,
                        color = if (picked.isEmpty()) KbTextSub else KbTextMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (picked.isNotEmpty()) {
                        TextButton(onClick = { picked = emptySet() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text("清空", fontSize = 10.5.sp)
                        }
                    }
                    TextButton(
                        enabled = picked.isNotEmpty(),
                        onClick = { showBatchTags = true },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) { Text("批量标签", fontSize = 10.5.sp) }
                }
            }
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = KbBorder)
            officeNotice?.takeIf { it.first }?.let { notice ->
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFFFEF2F2)).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        notice.second,
                        fontSize = 11.5.sp,
                        color = Color(0xFFB91C1C),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { officeNotice = null }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("关闭", fontSize = 11.sp)
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                when {
                    spaceId == null -> ShareHint("先在左侧选择一个空间")
                    docsLoading -> ShareHint("加载中…", glyph = "⏳")
                    docsErr != null -> ShareError(docsErr ?: "", onRetry = { docsTick++ })
                    docs.isEmpty() -> Column(
                        Modifier.fillMaxSize().padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            if (spaceId == ALL_SPACES) "所有空间里都还没有文档" else "这个空间还没有文档",
                            fontSize = 12.5.sp,
                            color = KbTextSub,
                            textAlign = TextAlign.Center,
                        )
                        if (canCreateHere) {
                            Spacer(Modifier.height(10.dp))
                            val targetSid = activeSpaceForCreate?.id ?: writableSpaces.firstOrNull()?.id ?: 0L
                            KbGhostAction("＋ 新建空白文档") {
                                if (spaceId == ALL_SPACES) openCreateDialog("doc")
                                else createDocInSpace(targetSid, "doc")
                            }
                            Spacer(Modifier.height(6.dp))
                            KbGhostAction("新建流程图") {
                                if (spaceId == ALL_SPACES) openCreateDialog("flowchart")
                                else createDocInSpace(targetSid, "flowchart")
                            }
                        }
                    }
                    shownDocs.isEmpty() -> ShareHint(
                        if (tag != null) "没有带标签「$tag」的文档"
                        else if (typeFilter != null || daysFilter != null) "没有符合筛选条件的文档"
                        else "没有匹配的文档"
                    )
                    else -> {
                        val docListState = rememberLazyListState()
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = docListState,
                            contentPadding = PaddingValues(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            items(shownDocs, key = { it.id }) { d ->
                                // 跨空间视图里空间名要从文档自带的 shareId 反查，点选时同步真实 shareId
                                val spaceLabel = spaces.firstOrNull { it.id == d.shareId }?.name
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    if (spaceId == ALL_SPACES) {
                                        // 自绘小方块：Material Checkbox 的 48dp 触摸区会把 204dp 宽的列表行撑高
                                        val checked = d.id in picked
                                        Box(
                                            Modifier
                                                .padding(start = 4.dp)
                                                .size(16.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (checked) KbAccent else Color.Transparent)
                                                .border(1.dp, if (checked) KbAccent else KbBorder, RoundedCornerShape(4.dp))
                                                .pointerHoverIcon(PointerIcon.Hand)
                                                .clickable { picked = if (checked) picked - d.id else picked + d.id },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (checked) Text("✓", fontSize = 10.sp, color = Color.White)
                                        }
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    ShareDocRow(
                                        d,
                                        sel = d.id == docId,
                                        spaceLabel = spaceLabel,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        docId = d.id
                                        docShareId = d.shareId.takeIf { it > 0 }
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(docListState),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp, top = 4.dp, bottom = 4.dp),
                            style = defaultScrollbarStyle().copy(
                                thickness = 6.dp,
                                unhoverColor = Color(0xFF94A3B8).copy(alpha = 0.28f),
                                hoverColor = Color(0xFF475569).copy(alpha = 0.55f),
                            ),
                        )
                    }
                }
            }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
        }

        // ---- 右：只读阅读 / 内嵌协同编辑 ----
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val d = detail
            val editSid = docShareId
            val editDid = docId
            // 切换文档就退出编辑态；若是刚在本页新建的文档，则自动打开实时协同编辑器立即开始写/画
            LaunchedEffect(editSid, editDid) {
                val autoOpenEditor = pendingOpenEditorDocId != null && editDid == pendingOpenEditorDocId
                // 一次性消费：若用户中途改点别的文档，后续再手动点开该文档不应突然弹进编辑器
                pendingOpenEditorDocId = null
                if (autoOpenEditor) {
                    onEditorModeChange(true)
                    navCollapsed = true
                    showEditor = true
                } else {
                    showEditor = false
                }
            }
            if (showEditor && editSid != null && editSid > 0 && editDid != null) {
                val curPerm = d?.myPerm ?: docs.firstOrNull { it.id == editDid }?.myPerm
                val curEditorArchived = spaces.firstOrNull { it.id == editSid }?.status?.equals("ARCHIVED", ignoreCase = true) == true
                ShareWebEditor(
                    session = session,
                    shareId = editSid,
                    docId = editDid,
                    docTitle = d?.title?.ifBlank { null } ?: docs.firstOrNull { it.id == editDid }?.title.orEmpty(),
                    docType = d?.docType ?: docs.firstOrNull { it.id == editDid }?.docType.orEmpty(),
                    security = docSecurity,
                    screenProtectApplied = screenProtectApplied,
                    canAdminDoc = isAdminPerm(curPerm),
                    canWriteDoc = !curEditorArchived && isEditablePerm(curPerm),
                    officeApps = OfficeBridge.appsForDoc(d?.docType),
                    activeOffice = activeOffice?.takeIf { it.docId == editDid && it.shareId == editSid },
                    officeModified = officeModified,
                    officeBusy = officeBusy,
                    officeNotice = officeNotice,
                    reloadSignal = webReloadTick,
                    navCollapsed = navCollapsed,
                    onToggleNav = { navCollapsed = !navCollapsed },
                    onOpenSecurity = { showDocSecurity = true },
                    onOpenExternalOffice = { app -> openDocInExternalOffice(app) },
                    onImportOverwrite = { importOverwriteCurrentDoc() },
                    onSyncActiveOffice = { syncActiveOfficeBack() },
                    onDismissActiveOffice = { activeOffice = null; officeModified = false },
                    onDismissNotice = { officeNotice = null },
                    onExit = {
                        onEditorModeChange(false)
                        showEditor = false
                        navCollapsed = false
                        detailTick++
                    },
                )
            } else when {
                spaceId == null -> Box(Modifier.fillMaxSize().background(Color(0xFFF6F8FC))) {
                    if (navCollapsed) {
                        Box(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                            KbGhostAction("» 展开目录") { navCollapsed = false }
                        }
                    }
                    ShareHint("选择空间与文档后在这里阅读\n点击左侧任意协作空间，即可浏览文档或进入实时协同编辑")
                }
                docId == null -> Box(Modifier.fillMaxSize().background(Color(0xFFF6F8FC))) {
                    if (navCollapsed) {
                        Box(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                            KbGhostAction("» 展开目录") { navCollapsed = false }
                        }
                    }
                    val targetSpaceObj = spaces.firstOrNull { it.id == spaceId }
                    val targetSpaceArchived = targetSpaceObj?.status?.equals("ARCHIVED", ignoreCase = true) == true
                    val targetSid = if (targetSpaceArchived) null else (
                        targetSpaceObj?.takeIf { isEditablePerm(it.myPermission) }?.id
                            ?: writableSpaces.firstOrNull()?.id
                        )
                    Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            if (targetSpaceArchived) "该空间已归档（只读封存）" else "在左侧选择一篇文档，或直接新建",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = KbTextMain,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (targetSpaceArchived) "归档期间不可新建或编辑文档，空间管理员可在「空间设置」中恢复活跃"
                            else "支持空白文档、流程图、思维导图、电子表格与 Office / WPS 导入",
                            fontSize = 12.sp,
                            color = KbTextSub,
                        )
                        if (targetSid != null) {
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                KbPrimaryAction("＋ 新建文档", enabled = !creatingDoc) {
                                    createDocInSpace(targetSid, "doc")
                                }
                                KbGhostAction("流程图") { createDocInSpace(targetSid, "flowchart") }
                                KbGhostAction("思维导图") { createDocInSpace(targetSid, "mindmap") }
                                KbGhostAction("电子表格") { createDocInSpace(targetSid, "sheet") }
                            }
                        }
                    }
                }
                detailLoading -> ShareDocSkeleton()
                detailErr != null -> ShareError(detailErr ?: "", onRetry = { detailTick++ })
                d == null -> ShareDocSkeleton()
                else -> {
                    val docSpaceArchived = (spaces.firstOrNull { it.id == editSid } ?: space)
                        ?.status?.equals("ARCHIVED", ignoreCase = true) == true
                    ShareReader(
                    doc = d,
                    spaceName = space?.name.orEmpty(),
                    spaceArchived = docSpaceArchived,
                    server = session.server,
                    token = session.token,
                    viewerName = session.username,
                    html = yjsHtml ?: d.content.orEmpty(),
                    live = yjsLive,
                    yjsNote = yjsNote,
                    versionNote = versionNote,
                    links = links,
                    security = docSecurity,
                    screenProtectApplied = screenProtectApplied,
                    officeApps = OfficeBridge.appsForDoc(d.docType),
                    activeOffice = activeOffice?.takeIf { it.docId == d.id && it.shareId == editSid },
                    officeModified = officeModified,
                    officeBusy = officeBusy,
                    officeNotice = officeNotice,
                    navCollapsed = navCollapsed,
                    onToggleNav = { navCollapsed = !navCollapsed },
                    onOpenLink = { sid, did ->
                        // 双链跳转：用目标文档自己的空间 id，跨空间也能打开
                        if (sid > 0) {
                            docShareId = sid
                            docId = did
                        }
                    },
                    onOpenVersions = { showVersions = true },
                    onOpenShare = { showShareLink = true },
                    onOpenPerm = { showDocPerm = true },
                    onOpenSecurity = if (isAdminPerm(d.myPerm)) { { showDocSecurity = true } } else null,
                    onSaveAsTemplate = if (isSysAdmin) { { showSaveTemplate = true } } else null,
                    onOpenOrganize = { showOrganize = true },
                    onOpenExternalOffice = { app -> openDocInExternalOffice(app) },
                    onImportOverwrite = { importOverwriteCurrentDoc() },
                    onSyncActiveOffice = { syncActiveOfficeBack() },
                    onDismissActiveOffice = { activeOffice = null; officeModified = false },
                    onDismissNotice = { officeNotice = null },
                    onOpenEditor = if (!docSpaceArchived && isEditablePerm(d.myPerm)) {
                        {
                            // 先同步切好瞬切态与目录收起，避免主侧栏 180ms 动画与 WebView2 挂载叠在一起出黑边
                            onEditorModeChange(true)
                            navCollapsed = true
                            showEditor = true
                        }
                    } else null,
                    onOpenInBrowser = {
                        val sid = docShareId
                        if (sid == null || sid <= 0) {
                            yjsNote = "unknown-space"   // 未知空间不拼 -1 链接
                        } else {
                            openShareInBrowser(session.server, "/doc-shares/$sid?doc=${d.id}")
                        }
                    },
                )
                }
            }
        }
    }

    if (showSaveTemplate && detail != null) {
        SaveAsTemplateDialog(
            session = session,
            api = api,
            defaultName = detail?.title.orEmpty(),
            contentHtml = yjsHtml ?: detail?.content.orEmpty(),
            onClose = { showSaveTemplate = false },
            onSaved = { tplName ->
                showSaveTemplate = false
                officeNotice = false to "已存为文档模板「$tplName」"
            },
        )
    }

    if (showTemplateDialog && writableSpaces.isNotEmpty()) {
        val targetSid = spaces.firstOrNull { it.id == spaceId && isEditablePerm(it.myPermission) }?.id
            ?: writableSpaces.first().id
        DocTemplatePickerDialog(
            session = session,
            api = api,
            onClose = { showTemplateDialog = false },
            onPick = { tpl ->
                showTemplateDialog = false
                createDocWithContent(targetSid, tpl.name, tpl.content)
            },
        )
    }

    if (showCreateDocDialog && writableSpaces.isNotEmpty()) {
        var pickedSid by remember(showCreateDocDialog) { mutableStateOf(writableSpaces.first().id) }
        var pickedKind by remember(showCreateDocDialog) { mutableStateOf(createDialogKind) }
        var titleInput by remember(showCreateDocDialog) { mutableStateOf("") }
        KbDialog(
            onDismissRequest = { showCreateDocDialog = false },
            title = { Text("新建共享文档 / 图表", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("文档类型", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "doc" to "空白文档",
                            "flowchart" to "流程图",
                            "mindmap" to "思维导图",
                            "sheet" to "电子表格",
                        ).forEach { (k, label) ->
                            SortChip(label, pickedKind == k) { pickedKind = k }
                        }
                    }
                    Text("所属空间", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextSub)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        writableSpaces.forEach { sp ->
                            SortChip(sp.name.ifBlank { "未命名空间" }, pickedSid == sp.id) { pickedSid = sp.id }
                        }
                    }
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("标题（留空使用默认名称）", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                KbPrimaryAction(if (creatingDoc) "创建中…" else "立即创建并编辑", enabled = !creatingDoc) {
                    showCreateDocDialog = false
                    createDocInSpace(pickedSid, pickedKind, titleInput)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDocDialog = false }) { Text("取消") }
            },
        )
    }

    // 历史版本面板：查看 / 恢复 / 把当前内容存成新版本
    if (showVersions) {
        val sid = docShareId
        val did = docId
        KbDialog(
            onDismissRequest = { showVersions = false },
            title = { Text("历史版本", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(440.dp).heightIn(max = 420.dp)) {
                    Text(
                        "恢复会写回标题/正文/协同状态，协同端重连后生效；列表里是手动保存的快照。",
                        fontSize = 11.5.sp,
                        color = KbTextSub,
                    )
                    Spacer(Modifier.height(8.dp))
                    when {
                        versionsLoading -> Text("加载中…", fontSize = 12.5.sp, color = KbTextSub)
                        versionsErr != null -> Text(versionsErr ?: "", fontSize = 12.5.sp, color = Color(0xFFDC2626))
                        versions.isEmpty() -> Text(
                            "还没有历史版本。可先点下方「保存当前为新版本」留一个还原点。",
                            fontSize = 12.5.sp, color = KbTextSub,
                        )
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(versions.size) { i ->
                                val v = versions[i]
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(Color(0xFFF8FAFC), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "#${v.id}  ${fmtSharedTime(v.createdAt)}",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = KbTextMain,
                                        )
                                        Text(
                                            (if (v.contentLen > 0) "快照 ${v.contentLen} 字符" else "仅协同状态") +
                                                (if (v.yjsState != null) " · 含协同状态" else ""),
                                            fontSize = 11.sp,
                                            color = KbTextSub,
                                        )
                                    }
                                    TextButton(
                                        enabled = sid != null && did != null,
                                        onClick = {
                                            if (sid == null || did == null) return@TextButton
                                            scope.launch {
                                                runCatching { api.restoreShareDocVersion(session.token, sid, did, v.id) }
                                                    .onSuccess {
                                                        showVersions = false
                                                        detailTick++
                                                    }
                                                    .onFailure { versionsErr = it.message ?: "恢复失败" }
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                    ) { Text("恢复", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row {
                        TextButton(
                            enabled = sid != null && did != null,
                            onClick = {
                                if (sid == null || did == null) return@TextButton
                                scope.launch {
                                    runCatching { api.snapshotShareDoc(session.token, sid, did) }
                                        .onSuccess { versionsTick++ }
                                        .onFailure { versionsErr = it.message ?: "保存版本失败" }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) { Text("保存当前为新版本", fontSize = 12.sp) }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showVersions = false }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("关闭", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }

    // 成员管理：空间 meta（所有者/我的权限/容量）来自 /my 已拉到的 spaces，改动后刷新空间列表
    val memberSpace = spaces.firstOrNull { it.id == spaceId }
    if (showMembers && memberSpace != null) {
        SpaceMembersDialog(
            session = session,
            api = api,
            space = memberSpace,
            onClose = { showMembers = false },
            onChanged = { spacesTick++ },
        )
    }

    if (showJoinByInvite) {
        DesktopRedeemSpaceInviteDialog(
            session = session,
            client = studyInviteClient,
            onJoined = { joinedId, _ ->
                showJoinByInvite = false
                if (joinedId > 0L) spaceId = joinedId
                spacesTick++
            },
            onDismiss = { showJoinByInvite = false },
        )
    }

    // 扩容申请：当前空间 + 历史申请记录
    val capSpace = spaces.firstOrNull { it.id == spaceId }
    if (showCapacity && capSpace != null) {
        CapacityRequestDialog(
            session = session,
            api = api,
            space = capSpace,
            storage = spaceStorage,
            onClose = { showCapacity = false },
            onSubmitted = { spacesTick++ },
        )
    }

    // 新建团队空间：400/403 且提示达上限时，可在同一对话框里改为「提交创建申请」
    if (showCreateSpace) {
        CreateSpaceDialog(
            session = session,
            api = api,
            onClose = { showCreateSpace = false },
            onCreated = { newId ->
                showCreateSpace = false
                spacesTick++
                spaceId = newId
            },
            onRequested = { showCreateSpace = false },
        )
    }

    if (showSpaceTrash) {
        DesktopSpaceTrashDialog(
            session = session,
            onDismiss = { showSpaceTrash = false },
            onRestored = { restoredId ->
                spacesTick++
                spaceId = restoredId
            },
        )
    }

    // 空间设置：改名 / 描述 / 安全属性 / 归档 / 删除（删除仅所有者或系统管理员，后端会连带清文档与版本）
    val settingsSpace = spaces.firstOrNull { it.id == spaceId }
    if (showSpaceSettings && settingsSpace != null) {
        SpaceSettingsDialog(
            session = session,
            api = api,
            officeApi = officeApi,
            space = settingsSpace,
            onClose = { showSpaceSettings = false },
            onSaved = {
                spacesTick++
                docsTick++
                if (docShareId == settingsSpace.id && docId != null) {
                    detailTick++
                    if (showEditor) webReloadTick++
                }
            },
            onDeleted = {
                showSpaceSettings = false
                spacesTick++
                spaceId = null
                docId = null
                docShareId = null
                detail = null
            },
        )
    }

    // 外部分享链接：必须用文档真实 shareId（跨空间视图下 spaceId 是 -1 哨兵）
    val shareSid = docShareId
    val shareDid = docId
    if (showShareLink && shareSid != null && shareSid > 0 && shareDid != null) {
        ShareLinkDialog(
            session = session,
            api = api,
            shareId = shareSid,
            docId = shareDid,
            docTitle = detail?.title.orEmpty(),
            onClose = { showShareLink = false },
        )
    }

    // 文档级权限：同样用真实 shareId；改动后重拉详情（我的权限可能变化）
    if (showDocPerm && shareSid != null && shareSid > 0 && shareDid != null) {
        DocPermDialog(
            session = session,
            api = api,
            shareId = shareSid,
            docId = shareDid,
            docTitle = detail?.title.orEmpty(),
            onClose = { showDocPerm = false },
            onChanged = { detailTick++ },
        )
    }

    // 文档安全属性（管理员配置：禁止复制 / 防截屏录屏 / 强制水印 / 禁止导出与外部打开）
    if (showDocSecurity && shareSid != null && shareSid > 0 && shareDid != null) {
        DocSecurityDialog(
            session = session,
            officeApi = officeApi,
            shareId = shareSid,
            docId = shareDid,
            docTitle = detail?.title.orEmpty(),
            initial = docSecurity,
            onClose = { showDocSecurity = false },
            onSaved = { updated ->
                docSecurity = updated
                showDocSecurity = false
                officeNotice = false to "文档安全属性已更新"
            },
        )
    }

    // 文档整理（重命名 / 标签 / 移动 / 删除）：改动后刷新列表；移动或删除成功后刷新并重置当前选中
    val organizeDoc = detail
    if (showOrganize && shareSid != null && shareSid > 0 && shareDid != null && organizeDoc != null) {
        DocOrganizeDialog(
            session = session,
            api = api,
            shareId = shareSid,
            doc = organizeDoc,
            allSpaces = spaces,
            onClose = { showOrganize = false },
            onChanged = {
                detailTick++
                docsTick++
            },
            onMoved = {
                showOrganize = false
                detailTick++
                docsTick++
            },
            onDeleted = {
                showOrganize = false
                docId = null
                docShareId = null
                detail = null
                docsTick++
            },
        )
    }

    // 类型 / 时间筛选（对齐 Web 的 typeFilter / timeFilter）
    if (showFilter) {
        FilterDialog(
            type = typeFilter,
            days = daysFilter,
            onClose = { showFilter = false },
            onApply = { t, d ->
                typeFilter = t
                daysFilter = d
                showFilter = false
            },
        )
    }

    // 批量改标签（跨空间视图）：把当前所有空间文档列表里被勾选的篇目一次性提交
    if (showBatchTags) {
        val chosen = docs.filter { it.id in picked && it.shareId > 0 }
        BatchTagsDialog(
            session = session,
            api = api,
            docs = chosen,
            onClose = { showBatchTags = false },
            onDone = {
                picked = emptySet()
                docsTick++
            },
        )
    }

    // 导出结果：成功给绝对路径 + 「打开所在文件夹」；失败原样显示后端 error（多为缺 DOC_EXPORT 权限）
    val expPath = exportPath
    val expErr = exportErr
    if (expPath != null || expErr != null) {
        KbDialog(
            onDismissRequest = { exportPath = null; exportErr = null },
            title = {
                Text(
                    if (expPath != null) "导出完成" else "导出失败",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(Modifier.width(470.dp)) {
                    Text(
                        expPath?.toAbsolutePath()?.toString() ?: (expErr ?: ""),
                        fontSize = 12.sp,
                        color = if (expPath != null) KbTextMain else ShareErrRed,
                    )
                    if (expPath != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "内容：你有权限的全部共享文档（zip，含正文快照）。同名文件不会覆盖——文件名带时间戳。",
                            fontSize = 11.sp,
                            color = KbTextSub,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { exportPath = null; exportErr = null },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("关闭", fontSize = 12.sp) }
            },
            dismissButton = if (expPath != null) {
                {
                    TextButton(
                        onClick = {
                            runCatching {
                                java.awt.Desktop.getDesktop().browse(expPath.toAbsolutePath().parent.toUri())
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("打开所在文件夹", fontSize = 12.sp) }
                }
            } else null,
        )
    }
}

private enum class ShareIconKind {
    ALL_DOCS, PERSONAL, TEAM, PUBLIC, DOC, FLOWCHART, MINDMAP, SHEET, TEMPLATE, IMPORT
}

@Composable
private fun ShareMenuItemLabel(kind: ShareIconKind, label: String, tint: Color = KbTextMain) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareVectorIcon(kind = kind, tint = if (tint == KbTextMain) Color(0xFF475569) else tint, modifier = Modifier.size(15.dp))
        Text(label, fontSize = 12.5.sp, color = tint)
    }
}

/** 24×24 精致线性矢量图标（Lucide 风格 1.75px 描边），取代低质单字色块与杂乱系统 emoji */
@Composable
private fun ShareVectorIcon(kind: ShareIconKind, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val k = minOf(size.width, size.height) / 24f
        val st = Stroke(width = 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        withTransform({ scale(k, k, pivot = Offset.Zero) }) {
            when (kind) {
                ShareIconKind.ALL_DOCS -> {
                    // 叠层书页（全部文档）
                    val top = Path().apply {
                        moveTo(12f, 3.2f); lineTo(20.5f, 7.6f); lineTo(12f, 12f); lineTo(3.5f, 7.6f); close()
                    }
                    drawPath(top, tint, style = st)
                    val mid = Path().apply {
                        moveTo(3.5f, 12.2f); lineTo(12f, 16.6f); lineTo(20.5f, 12.2f)
                    }
                    drawPath(mid, tint, style = st)
                    val bot = Path().apply {
                        moveTo(3.5f, 16.4f); lineTo(12f, 20.8f); lineTo(20.5f, 16.4f)
                    }
                    drawPath(bot, tint, style = st)
                }
                ShareIconKind.PERSONAL -> {
                    // 个人笔记本 / 个人空间
                    drawCircle(tint, radius = 3.4f, center = Offset(12f, 8.2f), style = st)
                    val body = Path().apply {
                        moveTo(5.2f, 19.8f)
                        cubicTo(5.6f, 15.8f, 8.3f, 14.2f, 12f, 14.2f)
                        cubicTo(15.7f, 14.2f, 18.4f, 15.8f, 18.8f, 19.8f)
                    }
                    drawPath(body, tint, style = st)
                }
                ShareIconKind.TEAM -> {
                    // 精致协作文件夹
                    val folder = Path().apply {
                        moveTo(3.2f, 6.8f)
                        cubicTo(3.2f, 5.4f, 4.2f, 4.5f, 5.5f, 4.5f)
                        lineTo(9.4f, 4.5f)
                        lineTo(11.3f, 6.8f)
                        lineTo(18.5f, 6.8f)
                        cubicTo(19.8f, 6.8f, 20.8f, 7.8f, 20.8f, 9.1f)
                        lineTo(20.8f, 17.5f)
                        cubicTo(20.8f, 18.8f, 19.8f, 19.8f, 18.5f, 19.8f)
                        lineTo(5.5f, 19.8f)
                        cubicTo(4.2f, 19.8f, 3.2f, 18.8f, 3.2f, 17.5f)
                        close()
                    }
                    drawPath(folder, tint, style = st)
                }
                ShareIconKind.PUBLIC -> {
                    // 公开空间地球
                    drawCircle(tint, radius = 8.4f, center = Offset(12f, 12f), style = st)
                    drawLine(tint, Offset(3.8f, 12f), Offset(20.2f, 12f), strokeWidth = 1.65f, cap = StrokeCap.Round)
                    val mer = Path().apply {
                        moveTo(12f, 3.6f)
                        cubicTo(15.2f, 6.6f, 15.2f, 17.4f, 12f, 20.4f)
                        cubicTo(8.8f, 17.4f, 8.8f, 6.6f, 12f, 3.6f)
                    }
                    drawPath(mer, tint, style = st)
                }
                ShareIconKind.DOC -> {
                    // 折角文档页
                    val page = Path().apply {
                        moveTo(6.2f, 3.2f); lineTo(14.2f, 3.2f); lineTo(18.5f, 7.5f)
                        lineTo(18.5f, 20.8f); lineTo(6.2f, 20.8f); close()
                    }
                    drawPath(page, tint, style = st)
                    val fold = Path().apply {
                        moveTo(14.0f, 3.4f); lineTo(14.0f, 7.8f); lineTo(18.4f, 7.8f)
                    }
                    drawPath(fold, tint, style = st)
                    drawLine(tint, Offset(9.0f, 12.2f), Offset(15.6f, 12.2f), strokeWidth = 1.7f, cap = StrokeCap.Round)
                    drawLine(tint, Offset(9.0f, 15.8f), Offset(14.0f, 15.8f), strokeWidth = 1.7f, cap = StrokeCap.Round)
                }
                ShareIconKind.FLOWCHART -> {
                    // 流程图三节点连线
                    drawRoundRect(tint, topLeft = Offset(3.5f, 3.8f), size = Size(7f, 5.2f), cornerRadius = CornerRadius(1.6f, 1.6f), style = st)
                    drawRoundRect(tint, topLeft = Offset(13.5f, 14.8f), size = Size(7f, 5.2f), cornerRadius = CornerRadius(1.6f, 1.6f), style = st)
                    drawRoundRect(tint, topLeft = Offset(3.5f, 14.8f), size = Size(6.2f, 5.2f), cornerRadius = CornerRadius(1.6f, 1.6f), style = st)
                    val link = Path().apply {
                        moveTo(7f, 9.2f); lineTo(7f, 14.6f)
                        moveTo(7f, 12f); lineTo(17f, 12f); lineTo(17f, 14.6f)
                    }
                    drawPath(link, tint, style = st)
                }
                ShareIconKind.MINDMAP -> {
                    // 思维导图发散节点
                    drawCircle(tint, radius = 2.6f, center = Offset(6.2f, 12f), style = st)
                    drawCircle(tint, radius = 2.1f, center = Offset(18.2f, 6.2f), style = st)
                    drawCircle(tint, radius = 2.1f, center = Offset(18.2f, 12f), style = st)
                    drawCircle(tint, radius = 2.1f, center = Offset(18.2f, 17.8f), style = st)
                    val br = Path().apply {
                        moveTo(8.8f, 12f); lineTo(16.0f, 12f)
                        moveTo(8.6f, 10.8f); cubicTo(12.2f, 10.5f, 12.6f, 6.2f, 16.0f, 6.2f)
                        moveTo(8.6f, 13.2f); cubicTo(12.2f, 13.5f, 12.6f, 17.8f, 16.0f, 17.8f)
                    }
                    drawPath(br, tint, style = st)
                }
                ShareIconKind.SHEET -> {
                    // 电子表格 3×3 栅格
                    drawRoundRect(tint, topLeft = Offset(3.5f, 4f), size = Size(17f, 16f), cornerRadius = CornerRadius(2.4f, 2.4f), style = st)
                    drawLine(tint, Offset(3.6f, 9.2f), Offset(20.4f, 9.2f), strokeWidth = 1.7f)
                    drawLine(tint, Offset(3.6f, 14.6f), Offset(20.4f, 14.6f), strokeWidth = 1.55f)
                    drawLine(tint, Offset(9.8f, 9.2f), Offset(9.8f, 19.8f), strokeWidth = 1.55f)
                    drawLine(tint, Offset(15.2f, 9.2f), Offset(15.2f, 19.8f), strokeWidth = 1.55f)
                }
                ShareIconKind.TEMPLATE -> {
                    // 模板布局
                    drawRoundRect(tint, topLeft = Offset(3.5f, 3.8f), size = Size(17f, 16.4f), cornerRadius = CornerRadius(2.4f, 2.4f), style = st)
                    drawLine(tint, Offset(3.6f, 9.0f), Offset(20.4f, 9.0f), strokeWidth = 1.7f)
                    drawLine(tint, Offset(9.4f, 9.0f), Offset(9.4f, 20.0f), strokeWidth = 1.65f)
                }
                ShareIconKind.IMPORT -> {
                    // 导入上传托盘
                    val tray = Path().apply {
                        moveTo(4f, 15.2f); lineTo(4f, 18.4f)
                        cubicTo(4f, 19.4f, 4.8f, 20.2f, 5.8f, 20.2f)
                        lineTo(18.2f, 20.2f)
                        cubicTo(19.2f, 20.2f, 20f, 19.4f, 20f, 18.4f)
                        lineTo(20f, 15.2f)
                    }
                    drawPath(tray, tint, style = st)
                    drawLine(tint, Offset(12f, 14.8f), Offset(12f, 4.4f), strokeWidth = 1.85f, cap = StrokeCap.Round)
                    val arr = Path().apply {
                        moveTo(8.2f, 8.2f); lineTo(12f, 4.4f); lineTo(15.8f, 8.2f)
                    }
                    drawPath(arr, tint, style = st)
                }
            }
        }
    }
}

@Composable
private fun SpaceIconBadge(kind: ShareIconKind, selected: Boolean) {
    val bg = if (selected) KbPrimary.copy(alpha = 0.11f) else Color(0xFFF1F5F9)
    val fg = if (selected) KbPrimary else Color(0xFF475569)
    val borderColor = if (selected) KbPrimary.copy(alpha = 0.22f) else Color(0xFFE2E8F0)
    Box(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(0.8.dp, borderColor, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        ShareVectorIcon(kind = kind, tint = fg, modifier = Modifier.size(15.dp))
    }
}

@Composable
private fun SpaceRow(s: AgentSpace, sel: Boolean, onClick: () -> Unit) {
    val iconKind = when (s.type.uppercase()) {
        "PERSONAL" -> ShareIconKind.PERSONAL
        "PUBLIC" -> ShareIconKind.PUBLIC
        else -> ShareIconKind.TEAM
    }
    KbSelectCard(selected = sel, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SpaceIconBadge(iconKind, selected = sel)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        s.name.ifBlank { "未命名空间" },
                        fontSize = 12.5.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                        color = KbTextMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (s.hasSecurity) {
                        Text("🛡", fontSize = 10.5.sp)
                    }
                    if (s.status.equals("ARCHIVED", ignoreCase = true)) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFFE2E8F0))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text("归档", fontSize = 9.sp, color = Color(0xFF475569))
                        }
                    }
                }
                val sub = listOfNotNull(
                    spaceTypeLabel(s.type).takeIf { s.type.isNotBlank() },
                    if (s.memberCount > 0) s.memberCount.toString() + " 人" else null,
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(sub, fontSize = 10.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ShareDocRow(
    d: SharedDocItem,
    sel: Boolean,
    spaceLabel: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val docKind = when (d.docType?.uppercase()) {
        "FLOWCHART" -> ShareIconKind.FLOWCHART
        "MINDMAP" -> ShareIconKind.MINDMAP
        "SHEET" -> ShareIconKind.SHEET
        else -> ShareIconKind.DOC
    }
    KbSelectCard(
        selected = sel,
        modifier = modifier,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            val kindBadge = shareDocTypeBadge(d.docType, short = true)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ShareVectorIcon(
                    kind = docKind,
                    tint = if (sel) KbPrimary else Color(0xFF64748B),
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    d.title.ifBlank { "（无标题）" },
                    fontSize = 12.5.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                    color = KbTextMain,
                    maxLines = 2,
                    lineHeight = 17.sp,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (kindBadge != null) {
                    Spacer(Modifier.width(4.dp))
                    KbTag(kindBadge.first, kindBadge.second)
                }
            }
            // 标签：批量改标签后列表里要看得见结果，否则用户会以为没生效（Web 列表同样显示标签）
            val tagList = splitSharedTags(d.tags).take(2)
            if (tagList.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    tagList.forEach { t ->
                        KbTag(t, KbTone.Neutral, maxWidth = 74)
                        Spacer(Modifier.width(4.dp))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!spaceLabel.isNullOrBlank()) {
                    KbTag(spaceLabel, KbTone.Primary, maxWidth = 92)
                    Spacer(Modifier.width(4.dp))
                }
                // 多人共用的空间里标题可能重名，作者是列表里唯一能区分的线索，别为了简洁丢掉
                if (d.ownerName.isNotBlank()) {
                    Text(d.ownerName, fontSize = 10.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 64.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    fmtSharedTime(d.updatedAt).ifBlank { "—" },
                    fontSize = 10.sp,
                    color = KbTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val size = fmtShareSize(d.size)
                if (size.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text("· $size", fontSize = 10.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 左侧「全部文档」入口：跨空间聚合视图，使用精致叠层矢量图标 */
@Composable
private fun AllDocsRow(sel: Boolean, count: Int, onClick: () -> Unit) {
    KbSelectCard(selected = sel, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SpaceIconBadge(ShareIconKind.ALL_DOCS, selected = sel)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "全部文档",
                    fontSize = 12.5.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                    color = KbTextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (sel && count > 0) "$count 篇 · 跨空间" else "跨空间检索",
                    fontSize = 10.5.sp,
                    color = KbTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ShareReader(
    doc: SharedDocItem,
    spaceName: String,
    spaceArchived: Boolean = false,
    server: String,
    token: String = "",
    viewerName: String,
    html: String,
    live: Boolean,
    yjsNote: String = "",
    versionNote: String = "",
    links: DocLinks? = null,
    security: DocSecurityAttrs = DocSecurityAttrs(),
    screenProtectApplied: Boolean = false,
    officeApps: List<LocalOfficeApp> = emptyList(),
    activeOffice: ActiveOfficeSession? = null,
    officeModified: Boolean = false,
    officeBusy: Boolean = false,
    officeNotice: Pair<Boolean, String>? = null,
    navCollapsed: Boolean = false,
    onToggleNav: () -> Unit = {},
    onOpenLink: (Long, Long) -> Unit = { _, _ -> },
    onOpenVersions: () -> Unit = {},
    onOpenShare: () -> Unit = {},
    onOpenPerm: () -> Unit = {},
    onOpenSecurity: (() -> Unit)? = null,
    onSaveAsTemplate: (() -> Unit)? = null,
    onOpenOrganize: () -> Unit = {},
    onOpenExternalOffice: (LocalOfficeApp) -> Unit = {},
    onImportOverwrite: () -> Unit = {},
    onSyncActiveOffice: () -> Unit = {},
    onDismissActiveOffice: () -> Unit = {},
    onDismissNotice: () -> Unit = {},
    onOpenEditor: (() -> Unit)? = null,
    onOpenInBrowser: () -> Unit,
) {
    val blocks = remember(doc.id, html) { DocHtml.parse(html) }
    var lightboxImg by remember(doc.id) { mutableStateOf<Pair<ImageBitmap, String>?>(null) }
    var moreMenuOpen by remember(doc.id) { mutableStateOf(false) }
    val isAdmin = isAdminPerm(doc.myPerm)
    val canWrite = !spaceArchived && isEditablePerm(doc.myPerm)
    val canExport = !security.noExport || isAdmin

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (security.noCopy && ev.type == KeyEventType.KeyDown &&
                    (ev.isCtrlPressed || ev.isMetaPressed) &&
                    (ev.key == Key.C || ev.key == Key.X || ev.key == Key.A)
                ) {
                    true
                } else {
                    false
                }
            },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    // 顶栏 1：精炼操作工具条（不与标题争抢水平宽度，彻底杜绝标题竖排挤压）
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KbGhostAction(if (navCollapsed) "» 展开目录" else "« 收起目录", onClick = onToggleNav)
                        val perm = doc.myPerm
                        if (!perm.isNullOrBlank()) {
                            KbTag(permLabel(perm), KbTone.Neutral)
                        }
                        if (spaceArchived) {
                            KbTag("已归档 · 只读", KbTone.Neutral)
                        }
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (onOpenEditor != null) {
                                KbPrimaryAction("编辑（协同）", onClick = onOpenEditor)
                            }
                            if (canExport) {
                                ShareOfficeMenuButton(
                                    apps = officeApps,
                                    canWrite = canWrite,
                                    busy = officeBusy,
                                    adminOnlyHint = security.noExport && isAdmin,
                                    onOpenApp = onOpenExternalOffice,
                                    onImportOverwrite = onImportOverwrite,
                                )
                            } else {
                                ShareChip("禁止导出", Color(0xFFFEF2F2), ShareErrRed)
                            }
                            if (onOpenSecurity != null) {
                                KbGhostAction(
                                    if (security.anyEnabled) "安全 ●" else "安全属性",
                                    onClick = onOpenSecurity,
                                )
                            }
                            Box {
                                KbGhostAction("更多 ▾") { moreMenuOpen = true }
                                DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("外部分享链接", fontSize = 12.sp) },
                                        onClick = { moreMenuOpen = false; onOpenShare() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("文档成员权限", fontSize = 12.sp) },
                                        onClick = { moreMenuOpen = false; onOpenPerm() },
                                    )
                                    if (!spaceArchived) {
                                        DropdownMenuItem(
                                            text = { Text("整理（标签 / 移动）", fontSize = 12.sp) },
                                            onClick = { moreMenuOpen = false; onOpenOrganize() },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("历史版本", fontSize = 12.sp) },
                                        onClick = { moreMenuOpen = false; onOpenVersions() },
                                    )
                                    if (onSaveAsTemplate != null) {
                                        DropdownMenuItem(
                                            text = { Text("存为文档模板", fontSize = 12.sp) },
                                            onClick = { moreMenuOpen = false; onSaveAsTemplate() },
                                        )
                                    }
                                    HorizontalDivider(color = KbBorder)
                                    DropdownMenuItem(
                                        text = { Text("在浏览器 Web 端打开 ↗", fontSize = 12.sp, color = KbPrimary) },
                                        onClick = { moreMenuOpen = false; onOpenInBrowser() },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    // 顶栏 2：独占整行的大标题（无论目录是否展开都保持横向完整排版）
                    val titleText: @Composable () -> Unit = {
                        Text(
                            doc.title.ifBlank { "（无标题）" },
                            fontSize = 23.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Bold,
                            color = KbTextMain,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (security.noCopy) titleText() else SelectionContainer { titleText() }
                    if (security.anyEnabled) {
                        Spacer(Modifier.height(10.dp))
                        SecurityStatusStrip(
                            security = security,
                            screenProtectApplied = screenProtectApplied,
                            onEdit = onOpenSecurity,
                        )
                    }
                    if (activeOffice != null) {
                        Spacer(Modifier.height(10.dp))
                        ActiveOfficeSyncBanner(
                            session = activeOffice,
                            modified = officeModified,
                            busy = officeBusy,
                            canWrite = canWrite,
                            onSync = onSyncActiveOffice,
                            onReveal = { OfficeBridge.revealInExplorer(activeOffice.file) },
                            onDismiss = onDismissActiveOffice,
                        )
                    }
                    if (officeNotice != null) {
                        Spacer(Modifier.height(10.dp))
                        OfficeNoticeBanner(
                            isError = officeNotice.first,
                            text = officeNotice.second,
                            onDismiss = onDismissNotice,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // 元信息分两行：标签行可横向滚动防挤压，作者/时间单独一行
                    Column(Modifier.fillMaxWidth()) {
                        if (spaceName.isNotBlank() || splitSharedTags(doc.tags).isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (spaceName.isNotBlank()) {
                                    KbTag(spaceName, KbTone.Primary)
                                }
                                shareDocTypeBadge(doc.docType, short = false)?.let { (lbl, tone) ->
                                    KbTag(lbl, tone)
                                }
                                // 正文来源：协同实时（relay 5s 内落库）/ 保存快照
                                if (live) KbTag("协同实时", KbTone.Success)
                                else KbTag("快照", KbTone.Neutral)
                                // 兜底正文来自历史版本时标出来源，别让人误以为是当前内容
                                if (versionNote.isNotBlank()) KbTag(versionNote, KbTone.Warning)
                                for (t in splitSharedTags(doc.tags).take(5)) {
                                    KbTag(t, KbTone.Neutral)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        Text(
                            listOfNotNull(
                                doc.ownerName.takeIf { it.isNotBlank() },
                                "更新于 ${fmtSharedTime(doc.updatedAt)}",
                                fmtShareSize(doc.size).takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            fontSize = 12.sp,
                            color = KbTextSub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = KbBorder)
                    Spacer(Modifier.height(14.dp))
                }
            }
            if (blocks.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text(
                            // 空正文不是「文档坏了」：协同文档的正文只存在 yjs_state 里，
                            // 桌面端要么靠 /yjs 接口本地解析，要么只能读 content 快照
                            when {
                                yjsNote.contains("404") ->
                                    "这篇文档的正文保存在协同状态里，而服务端还没有提供读取接口" +
                                        "（需要部署后端 1.1.3+）。桌面端暂时读不到正文。"
                                shareDocTypeBadge(doc.docType, short = false) != null -> {
                                    val kind = shareDocTypeBadge(doc.docType, short = false)!!.first
                                    "这篇文档为「$kind」，画布结构保存在协同状态中，桌面端只读视图暂不直接绘制该画布；" +
                                        "可点右上角「编辑（协同）」或在浏览器中打开查看完整画布。"
                                }
                                yjsNote == "tooLarge" ->
                                    "这篇文档的协同状态超过 8MB，服务端不下发。请用 Web 端打开阅读。"
                                yjsNote == "parse" ->
                                    "协同状态解析失败（内容可能包含桌面端暂不支持的节点）。请用 Web 端打开。"
                                yjsNote == "empty" ->
                                    "协同状态为空，保存的快照也是空的。请用 Web 端打开确认内容。"
                                doc.content.isNullOrBlank() ->
                                    "这篇文档只在协同编辑器里写过，还没有保存过 HTML 快照，桌面端没有正文可显示。"
                                else ->
                                    "正文里只有桌面端画不出来的块（图块 / 内嵌视频等），" +
                                        "已在上方逐块标注；完整内容请用 Web 端打开。"
                            },
                            fontSize = 13.sp,
                            lineHeight = 21.sp,
                            color = KbTextSub,
                        )
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = onOpenInBrowser, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Text("在浏览器中打开这篇文档 →", fontSize = 13.sp)
                        }
                    }
                }
            } else {
                items(blocks.size) { i ->
                    if (security.noCopy) {
                        DocBlockView(
                            b = blocks[i],
                            server = server,
                            modifier = Modifier.fillMaxWidth(),
                            token = token,
                            onImageClick = { bmp, url -> lightboxImg = bmp to url },
                            onOpenWeb = onOpenInBrowser,
                        )
                    } else {
                        SelectionContainer {
                            DocBlockView(
                                b = blocks[i],
                                server = server,
                                modifier = Modifier.fillMaxWidth(),
                                token = token,
                                onImageClick = { bmp, url -> lightboxImg = bmp to url },
                                onOpenWeb = onOpenInBrowser,
                            )
                        }
                    }
                }
            }
            // 双链：正文里的 [[标题]] 指向谁、谁又指向本文（空则不占版面）
            links?.let { lk ->
                if (lk.out.isNotEmpty() || lk.back.isNotEmpty()) {
                    item { ShareLinksSection(lk, onOpenLink) }
                }
            }
        }
        if (security.watermark || security.noCapture) {
            ShareWatermarkOverlay(viewerName = viewerName)
        }
    }
    lightboxImg?.let { (bmp, url) ->
        DocImageLightbox(bitmap = bmp, url = url, onDismiss = { lightboxImg = null })
    }
}

/**
 * 双链区：`out` = 本文引用的（可能含悬空标题），`back` = 引用本文的。
 * 点击跳转用目标文档自己的 shareId，因此跨空间也能打开。
 */
@Composable
private fun ShareLinksSection(links: DocLinks, onOpenLink: (Long, Long) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        HorizontalDivider(color = KbBorder)
        Spacer(Modifier.height(12.dp))
        if (links.out.isNotEmpty()) {
            Text(
                "本文引用（${links.out.size}）",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = KbTextMain,
            )
            Spacer(Modifier.height(4.dp))
            for (l in links.out) {
                val sid = l.shareId ?: 0L
                val did = l.docId ?: 0L
                val canOpen = l.resolved && sid > 0 && did > 0
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (hovered && canOpen) KbHoverBg else Color.Transparent)
                        .hoverable(interaction)
                        .let { if (canOpen) it.pointerHoverIcon(PointerIcon.Hand) else it }
                        .clickable(enabled = canOpen) { onOpenLink(sid, did) }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (l.resolved) "↗" else "◌",
                        fontSize = 11.sp,
                        color = if (l.resolved) Color(0xFF0369A1) else KbTextSub,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        l.title,
                        fontSize = 12.5.sp,
                        color = if (l.resolved) Color(0xFF0369A1) else KbTextSub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!l.spaceName.isNullOrBlank()) {
                        ShareChip(l.spaceName, Color(0xFFF3F4F6), Color(0xFF6B7280))
                    }
                    if (!l.resolved) {
                        Spacer(Modifier.width(4.dp))
                        Text("未找到该标题", fontSize = 10.5.sp, color = KbTextSub)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (links.back.isNotEmpty()) {
            Text(
                "引用本文（${links.back.size}）",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = KbTextMain,
            )
            Spacer(Modifier.height(4.dp))
            for (l in links.back) {
                val sid = l.shareId ?: 0L
                val did = l.docId ?: 0L
                val canOpen = sid > 0 && did > 0
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (hovered && canOpen) KbHoverBg else Color.Transparent)
                        .hoverable(interaction)
                        .let { if (canOpen) it.pointerHoverIcon(PointerIcon.Hand) else it }
                        .clickable(enabled = canOpen) { onOpenLink(sid, did) }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("↖", fontSize = 11.sp, color = Color(0xFF0369A1))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        l.title,
                        fontSize = 12.5.sp,
                        color = Color(0xFF0369A1),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!l.spaceName.isNullOrBlank()) {
                        ShareChip(l.spaceName, Color(0xFFF3F4F6), Color(0xFF6B7280))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "双链来自正文里的 [[文档标题]]；标题改过的文档会显示为「未找到该标题」",
            fontSize = 10.5.sp,
            color = KbTextSub,
        )
    }
}

private fun effectiveShareDocType(d: SharedDocItem): String {
    val dt = d.docType?.trim()?.uppercase()
    if (dt == "MINDMAP" || dt == "FLOWCHART" || dt == "SHEET") return dt
    return d.contentType?.trim()?.ifEmpty { "TEXT" } ?: "TEXT"
}

private fun shareDocTypeBadge(docType: String?, short: Boolean): Pair<String, KbTone>? =
    when (docType?.trim()?.uppercase()) {
        "MINDMAP" -> (if (short) "导图" else "思维导图") to KbTone.Primary
        "FLOWCHART" -> (if (short) "流程" else "流程图") to KbTone.Warning
        "SHEET" -> (if (short) "表格" else "在线表格") to KbTone.Success
        else -> null
    }

@Composable
private fun ShareChip(text: String, bg: Color, fg: Color) {
    Text(
        text,
        fontSize = 11.sp,
        color = fg,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 140.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun ShareHint(text: String, glyph: String? = null) {
    val parts = text.split("\n")
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 28.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFEEF2FF)),
                contentAlignment = Alignment.Center,
            ) {
                if (glyph != null && glyph != "⏳" && glyph != "⚠") {
                    Text(glyph, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KbPrimary)
                } else if (glyph == "⚠") {
                    Text("!", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFFD97706))
                } else {
                    MenuGlyph(MenuKind.SHARES, KbPrimary, Modifier.size(22.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                parts.firstOrNull().orEmpty(),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = KbTextMain,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp,
            )
            if (parts.size > 1) {
                Spacer(Modifier.height(5.dp))
                Text(
                    parts.drop(1).joinToString("\n"),
                    fontSize = 12.sp,
                    color = KbTextSub,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

/** 共享文档加载骨架屏（纸张式柔和呼吸占位，取代简陋漏斗图标） */
@Composable
private fun ShareDocSkeleton() {
    val pulse by rememberInfiniteTransition(label = "share-doc-skel").animateFloat(
        initialValue = 0.45f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "alpha",
    )
    val barColor = Color(0xFFE5EAF2).copy(alpha = pulse)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFF2F3F5))
            .padding(horizontal = 24.dp, vertical = 22.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 820.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, Color(0xFFEAECEF), RoundedCornerShape(12.dp))
                .padding(horizontal = 42.dp, vertical = 34.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.fillMaxWidth(0.46f).height(24.dp).clip(RoundedCornerShape(7.dp)).background(barColor))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(72.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(barColor))
                Box(Modifier.width(108.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(barColor))
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth(0.95f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(barColor))
            Box(Modifier.fillMaxWidth(0.88f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(barColor))
            Box(Modifier.fillMaxWidth(0.76f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(barColor))
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth(0.92f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(barColor))
            Box(Modifier.fillMaxWidth(0.64f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(barColor))
        }
    }
}

@Composable
private fun ShareError(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, fontSize = 12.sp, color = ShareErrRed, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRetry) { Text("重试", fontSize = 12.sp) }
    }
}

private fun spaceTypeLabel(type: String): String = when (type.uppercase()) {
    "PERSONAL" -> "个人空间"
    "TEAM" -> "团队空间"
    "PROJECT" -> "项目空间"
    "PUBLIC" -> "公开空间"
    else -> type.lowercase()
}

private fun permLabel(perm: String): String = when (perm.uppercase()) {
    "OWNER" -> "所有者"
    "ADMIN" -> "可管理"
    "WRITE", "EDIT" -> "可编辑"
    "READ", "VIEW" -> "只读"
    else -> perm.lowercase()
}

/** 能否改这篇文档（决定是否露出「编辑（协同）」）。与 permLabel 的可编辑口径共用一处，
 *  免得出现「标签写着可编辑、按钮却不给点」这种自相矛盾（服务端历史值里有 EDIT，前端也要认）。 */
private fun isEditablePerm(perm: String?): Boolean =
    perm.orEmpty().uppercase().let { it == "WRITE" || it == "EDIT" || it == "ADMIN" || it == "OWNER" }

private fun isAdminPerm(perm: String?): Boolean =
    perm.orEmpty().uppercase().let { it == "ADMIN" || it == "OWNER" }

// 与 Web splitTags 同口径：按中英文逗号/分号拆分，不按空格拆，保留「Vue 3」类含空格标签
private val SHARED_TAG_SEP = Regex("[,，;；]+")

private fun splitSharedTags(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(SHARED_TAG_SEP).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

/** 字节数 → 人类可读（列表里显示文档占用） */
private fun fmtShareSize(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024L * 1024L -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}

/** "2026-11-13T12:34:56" → "2026-11-13 12:34"（缺省显示 —） */
private fun fmtSharedTime(raw: String?): String {
    if (raw.isNullOrBlank()) return "—"
    return raw.replace('T', ' ').take(16)
}

/** 后端 updatedAt 是 ISO local（`2026-11-29T10:00:00`，可能带毫秒）；取到秒解析，失败返回 null */
private fun sharedDocMillis(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        java.time.LocalDateTime.parse(raw.trim().take(19).replace(' ', 'T'))
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
}

private fun openShareInBrowser(server: String, path: String) {
    val base = server.trimEnd('/')
    val url = if (path.startsWith("http")) path else "$base/${path.trimStart('/')}"
    runCatching { Desktop.getDesktop().browse(URI.create(url)) }
}

/**
 * 空间成员管理（OWNER/ADMIN 可增删改；其他成员只读）。
 *
 * 后端：`GET /{sid}/members`（不含所有者行）、`POST /{sid}/members {userId,permission}`、
 * `PUT /{sid}/members/{userId} {permission}`、`DELETE /{sid}/members/{userId}`、
 * `GET /users?keyword=`（邀请候选，启用账号最多 20 个）。权限值只有 READ / WRITE / ADMIN。
 */
@Composable
private fun SpaceMembersDialog(
    session: Session,
    api: ApiClient,
    space: AgentSpace,
    onClose: () -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var members by remember { mutableStateOf<List<ShareMemberItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var busyId by remember { mutableStateOf<Long?>(null) }
    // 邀请面板
    var inviting by remember { mutableStateOf(false) }
    var kw by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<InviteUserItem>>(emptyList()) }
    var invitePerm by remember { mutableStateOf("WRITE") }
    val canManage = space.myPermission.uppercase().let { it == "OWNER" || it == "ADMIN" }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            members = api.shareMembers(session.token, space.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            err = e.message ?: "成员列表加载失败"
        } finally {
            loading = false
        }
    }

    // 邀请候选：展开面板时按关键词防抖查询（空关键词返回最近 20 个启用账号）
    LaunchedEffect(session.server, session.token, inviting, kw) {
        if (!inviting) return@LaunchedEffect
        kotlinx.coroutines.delay(250)
        candidates = runCatching { api.shareInviteUsers(session.token, kw.trim()) }.getOrDefault(emptyList())
    }

    fun applyPerm(uid: Long, perm: String) {
        busyId = uid
        scope.launch {
            try {
                api.updateShareMember(session.token, space.id, uid, perm)
                note = "已把权限改为「${permLabel(perm)}」"
                tick++
                onChanged()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "改权限失败"
            } finally {
                busyId = null
            }
        }
    }

    fun remove(uid: Long) {
        busyId = uid
        scope.launch {
            try {
                api.removeShareMember(session.token, space.id, uid)
                note = "已移除该成员"
                tick++
                onChanged()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "移除失败"
            } finally {
                busyId = null
            }
        }
    }

    fun invite(u: InviteUserItem) {
        busyId = u.id
        scope.launch {
            try {
                api.addShareMember(session.token, space.id, u.id, invitePerm)
                note = "已邀请「${u.displayName.ifBlank { u.username }}」加入，权限「${permLabel(invitePerm)}」"
                tick++
                onChanged()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "邀请失败"
            } finally {
                busyId = null
            }
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("成员 · ${space.name}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(460.dp)) {
                // meta：所有者 / 我的权限 / 容量占用（后端瞬态字段，缺省不显示）
                Text(
                    "所有者：${space.ownerName.ifBlank { "未知" }} · 我的权限：${permLabel(space.myPermission.ifBlank { "READ" })}" +
                        if (space.capacity > 0) " · 已用 ${fmtShareSize(space.used).ifBlank { "0 B" }} / ${fmtShareSize(space.capacity)}" else "",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
                if (note.isNotEmpty()) {
                    Text(note, fontSize = 11.5.sp, color = ShareErrRed, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = KbBorder)
                Box(Modifier.heightIn(max = 300.dp)) {
                    when {
                        loading -> ShareHint("加载中…", glyph = "⏳")
                        err != null -> ShareError(err ?: "", onRetry = { tick++ })
                        else -> LazyColumn(Modifier.fillMaxWidth()) {
                            // 所有者行（不可改/不可移除）
                            if (space.ownerName.isNotBlank()) {
                                item {
                                    MemberRow(
                                        name = space.ownerName,
                                        sub = "所有者",
                                        perm = "OWNER",
                                        canManage = false,
                                        busy = false,
                                        onPerm = {},
                                        onRemove = {},
                                    )
                                }
                            }
                            if (members.isEmpty()) {
                                item { ShareHint("除所有者外还没有成员\n点下方「邀请成员」添加") }
                            }
                            items(members, key = { it.userId }) { m ->
                                MemberRow(
                                    name = m.displayName.ifBlank { m.username.ifBlank { "用户 ${m.userId}" } },
                                    sub = m.username,
                                    perm = m.permission,
                                    canManage = canManage,
                                    busy = busyId == m.userId,
                                    onPerm = { p -> applyPerm(m.userId, p) },
                                    onRemove = { remove(m.userId) },
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = KbBorder)
                if (!canManage) {
                    Text("只有所有者或「可管理」成员能增删成员", fontSize = 11.sp, color = KbTextSub)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { inviting = !inviting; if (!inviting) kw = "" },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) { Text(if (inviting) "收起邀请" else "＋ 邀请成员", fontSize = 12.sp) }
                        if (inviting) {
                            Text("新成员权限：", fontSize = 11.5.sp, color = KbTextSub)
                            for (p in listOf("READ", "WRITE", "ADMIN")) {
                                SharePermChip(p, selected = invitePerm == p) { invitePerm = p }
                            }
                        }
                    }
                    if (inviting) {
                        OutlinedTextField(
                            value = kw,
                            onValueChange = { kw = it },
                            placeholder = { Text("按用户名 / 昵称搜索", fontSize = 11.5.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Box(Modifier.heightIn(max = 180.dp)) {
                            if (candidates.isEmpty()) {
                                ShareHint("没有可邀请的用户")
                            } else {
                                LazyColumn(Modifier.fillMaxWidth()) {
                                    items(candidates, key = { it.id }) { u ->
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                u.displayName.ifBlank { u.username },
                                                fontSize = 12.5.sp,
                                                color = KbTextMain,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(
                                                enabled = busyId != u.id,
                                                onClick = { invite(u) },
                                                contentPadding = PaddingValues(horizontal = 6.dp),
                                            ) { Text(if (busyId == u.id) "加入中…" else "加入", fontSize = 11.5.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (space.type.uppercase() == "PERSONAL") {
                        Text(
                            "个人空间不支持生成邀请链接；如需邀请他人加入团队空间，请使用团队空间。",
                            fontSize = 11.5.sp,
                            color = KbTextSub,
                        )
                    } else {
                        val inviteClient = remember(session) { StudySelfClient(session.server) }
                        DesktopSpaceInviteSection(
                            session = session,
                            spaceId = space.id,
                            client = inviteClient,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("关闭", fontSize = 12.sp)
            }
        },
    )
}

/** 成员行：可管理时显示「只读 / 可编辑 / 可管理」三档切换 + 移除。 */
@Composable
private fun MemberRow(
    name: String,
    sub: String,
    perm: String,
    canManage: Boolean,
    busy: Boolean,
    onPerm: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(ShareRailBg).border(1.dp, KbBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(name.take(1), fontSize = 11.sp, color = KbTextSub)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 12.5.sp, color = KbTextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank() && sub != name) {
                Text(sub, fontSize = 10.5.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (canManage && perm.uppercase() != "OWNER") {
            for (p in listOf("READ", "WRITE", "ADMIN")) {
                TextButton(
                    enabled = !busy,
                    onClick = { if (p != perm.uppercase()) onPerm(p) },
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    Text(
                        if (perm.uppercase() == p) "● ${permLabel(p)}" else permLabel(p),
                        fontSize = 10.5.sp,
                        color = if (perm.uppercase() == p) ShareErrRed else KbTextSub,
                    )
                }
            }
            TextButton(enabled = !busy, onClick = onRemove, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("移除", fontSize = 10.5.sp, color = ShareErrRed)
            }
        } else {
            ShareChip(permLabel(perm), ShareRailBg, KbTextSub)
        }
    }
}

/** 邀请权限小签（选中态描边） */
@Composable
private fun SharePermChip(perm: String, selected: Boolean, onClick: () -> Unit) {
    ShareToggleChip(permLabel(perm), selected, onClick)
}

/** 通用选择小签（内容原样显示；有效期 / 复制限制这类非权限值用这个） */
@Composable
private fun ShareToggleChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        text,
        fontSize = 10.5.sp,
        color = if (selected || hovered) KbTextMain else KbTextSub,
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) ShareRailBg else if (hovered) KbHoverBg else Color.Transparent)
            .border(1.dp, if (selected) KbTextSub else if (hovered) KbCardBorderHover else KbBorder, RoundedCornerShape(6.dp))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * 外部分享链接（文档级，只有能管理该文档的人可操作）。
 *
 * 后端：`GET|POST|DELETE /{sid}/docs/{docId}/public-link`，POST body `{password?, expireDays?, noCopy}`；
 * 返回 `token/hasPassword/expireAt/noCopy/views`。访问地址是 Web 端 `/s/{token}`（有密码要输密码），
 * 撤销后历史链接立即 404。有效期 0 = 永久。
 */
@Composable
private fun ShareLinkDialog(
    session: Session,
    api: ApiClient,
    shareId: Long,
    docId: Long,
    docTitle: String,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<SharePublicLink?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    // 设置项（默认沿用当前值）
    var pwd by remember { mutableStateOf("") }
    var days by remember { mutableStateOf(0) }
    var noCopy by remember { mutableStateOf(false) }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            val v = api.sharePublicLink(session.token, shareId, docId)
            info = v
            noCopy = v.noCopy
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            err = e.message ?: "分享状态加载失败"
        } finally {
            loading = false
        }
    }

    val url = if (info?.enabled == true && !info!!.token.isNullOrBlank())
        session.server.trimEnd('/') + "/s/" + info!!.token else ""

    fun save() {
        busy = true
        scope.launch {
            try {
                info = api.saveSharePublicLink(
                    session.token, shareId, docId,
                    password = pwd.ifBlank { null },
                    expireDays = days,
                    noCopy = noCopy,
                )
                note = if (url.isBlank()) "已开启外部分享" else "已更新分享设置（链接不变）"
                pwd = ""
                tick++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "生成失败"
            } finally {
                busy = false
            }
        }
    }

    fun copy(text: String) {
        runCatching {
            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(
                java.awt.datatransfer.StringSelection(text), null,
            )
            note = "链接已复制"
        }.onFailure { note = "复制失败：${it.message}" }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("外部分享链接", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(480.dp)) {
                Text(
                    "「${docTitle.ifBlank { "当前文档" }}」· 拿到链接的人无需登录即可只读打开",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
                if (note.isNotEmpty()) {
                    Text(note, fontSize = 11.5.sp, color = ShareErrRed, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(8.dp))
                when {
                    loading -> ShareHint("加载中…", glyph = "⏳")
                    err != null -> ShareError(err ?: "", onRetry = { tick++ })
                    else -> {
                        if (url.isNotBlank()) {
                            Text("访问地址", fontSize = 11.sp, color = KbTextSub)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    url,
                                    fontSize = 11.5.sp,
                                    color = KbTextMain,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { copy(url) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text("复制", fontSize = 11.5.sp)
                                }
                                TextButton(
                                    onClick = { openShareInBrowser(session.server, url) },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                ) { Text("打开", fontSize = 11.5.sp) }
                            }
                            Text(
                                buildString {
                                    append(if (info?.hasPassword == true) "需要密码" else "无密码")
                                    append(" · ")
                                    append(if (!info?.expireAt.isNullOrBlank()) "有效期至 " + fmtSharedTime(info?.expireAt) else "永久有效")
                                    if (info?.noCopy == true) append(" · 禁止复制")
                                    append(" · 已浏览 ${info?.views ?: 0} 次")
                                },
                                fontSize = 11.sp,
                                color = KbTextSub,
                            )
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = KbBorder)
                            Spacer(Modifier.height(8.dp))
                        }
                        // 设置区（已开启时是「更新设置」，未开启时是「开启」）
                        OutlinedTextField(
                            value = pwd,
                            onValueChange = { pwd = it },
                            label = { Text("访问密码（留空 = 无密码）", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("有效期：", fontSize = 11.5.sp, color = KbTextSub)
                            for (d in listOf(0, 7, 30, 90)) {
                                ShareToggleChip(if (d == 0) "永久" else "${d} 天", days == d) { days = d }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("复制限制：", fontSize = 11.5.sp, color = KbTextSub)
                            ShareToggleChip("允许复制", !noCopy) { noCopy = false }
                            ShareToggleChip("禁止复制", noCopy) { noCopy = true }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row {
                            TextButton(enabled = !busy, onClick = { save() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(if (busy) "提交中…" else if (url.isBlank()) "生成链接" else "更新设置", fontSize = 12.sp)
                            }
                            if (url.isNotBlank()) {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        busy = true
                                        scope.launch {
                                            try {
                                                api.revokeSharePublicLink(session.token, shareId, docId)
                                                info = null
                                                note = "已撤销，历史链接立即失效"
                                                tick++
                                            } catch (e: Exception) {
                                                e.rethrowCancel()
                                                note = e.message ?: "撤销失败"
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) { Text("撤销链接", fontSize = 12.sp, color = ShareErrRed) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("关闭", fontSize = 12.sp)
            }
        },
    )
}

/**
 * 文档级权限（单篇覆盖空间权限）。
 *
 * 后端：`GET /{sid}/docs/{docId}/members` → `[{userId,username,displayName,avatar,spacePermission,permission,override}]`
 * （`spacePermission=null` 表示已不在空间里的历史覆盖）；`PUT …/members/{userId} {permission}` 传**与空间权限相同**的
 * 值等于清除单篇设置（返回 `cleared=true`，回退继承）；`DELETE …/members/{userId}` 直接恢复继承。
 * 仅「能管理该文档」的人可查/可改（空间 OWNER/ADMIN，或文档级 ADMIN），其余 403 原文透出。
 */
@Composable
private fun DocPermDialog(
    session: Session,
    api: ApiClient,
    shareId: Long,
    docId: Long,
    docTitle: String,
    onClose: () -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var members by remember { mutableStateOf<List<DocMemberItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var busyId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            members = api.docMembers(session.token, shareId, docId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            err = e.message ?: "文档权限加载失败"
        } finally {
            loading = false
        }
    }

    fun setPerm(m: DocMemberItem, perm: String) {
        busyId = m.userId
        scope.launch {
            try {
                val cleared = api.setDocMember(session.token, shareId, docId, m.userId, perm)
                note = if (cleared) "已恢复继承（与空间权限同为「${permLabel(perm)}」）"
                else "已把这条文档的权限设为「${permLabel(perm)}」"
                tick++
                onChanged()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "改权限失败"
            } finally {
                busyId = null
            }
        }
    }

    fun inherit(m: DocMemberItem) {
        busyId = m.userId
        scope.launch {
            try {
                api.clearDocMember(session.token, shareId, docId, m.userId)
                note = "已恢复继承空间权限"
                tick++
                onChanged()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "恢复继承失败"
            } finally {
                busyId = null
            }
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("文档权限 · ${docTitle.ifBlank { "当前文档" }}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(520.dp)) {
                Text(
                    "单篇可覆盖空间权限；选回与空间相同的档位即自动恢复继承（「单独」标记消失）",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
                if (note.isNotEmpty()) {
                    Text(note, fontSize = 11.5.sp, color = ShareErrRed, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = KbBorder)
                Box(Modifier.heightIn(max = 340.dp)) {
                    when {
                        loading -> ShareHint("加载中…", glyph = "⏳")
                        err != null -> ShareError(err ?: "", onRetry = { tick++ })
                        members.isEmpty() -> ShareHint("这个空间还没有其他成员\n先在「成员」里邀请")
                        else -> LazyColumn(Modifier.fillMaxWidth()) {
                            items(members, key = { it.userId }) { m ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            m.displayName.ifBlank { m.username.ifBlank { "用户 ${m.userId}" } },
                                            fontSize = 12.5.sp,
                                            color = KbTextMain,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "空间：" + permLabel(m.spacePermission ?: "无") +
                                                if (m.override) " · 本篇单独设置" else "",
                                            fontSize = 10.5.sp,
                                            color = if (m.override) ShareErrRed else KbTextSub,
                                        )
                                    }
                                    for (p in listOf("READ", "WRITE", "ADMIN")) {
                                        TextButton(
                                            enabled = busyId != m.userId,
                                            onClick = { if (p != m.permission.uppercase()) setPerm(m, p) },
                                            contentPadding = PaddingValues(horizontal = 4.dp),
                                        ) {
                                            Text(
                                                if (p == m.permission.uppercase()) "● ${permLabel(p)}" else permLabel(p),
                                                fontSize = 10.5.sp,
                                                color = if (p == m.permission.uppercase()) ShareErrRed else KbTextSub,
                                            )
                                        }
                                    }
                                    TextButton(
                                        enabled = busyId != m.userId && m.override,
                                        onClick = { inherit(m) },
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                    ) { Text("继承", fontSize = 10.5.sp, color = KbTextSub) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("关闭", fontSize = 12.sp)
            }
        },
    )
}

/**
 * 文档整理：改标签 / 移动到其他空间。
 *
 * 后端：`PUT …/docs/{docId}/tags {tags:[…]}`（标签在库里是逗号分隔字符串，返回更新后的文档）；
 * `POST …/docs/{docId}/move {targetShareId}`（需空间/文档管理员或**文档所有者**，目标空间要有写权限）。
 */
@Composable
private fun DocTemplatePickerDialog(
    session: Session,
    api: ApiClient,
    onClose: () -> Unit,
    onPick: (DocTemplateItem) -> Unit,
) {
    var list by remember { mutableStateOf<List<DocTemplateItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var kw by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        loading = true
        err = null
        try {
            list = api.docTemplates(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载模板失败"
        } finally {
            loading = false
        }
    }

    val shown = remember(list, kw) {
        val q = kw.trim()
        if (q.isEmpty()) list
        else list.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.category.contains(q, ignoreCase = true) ||
                it.description.contains(q, ignoreCase = true)
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("从模板新建文档", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(500.dp).heightIn(max = 420.dp)) {
                OutlinedTextField(
                    value = kw,
                    onValueChange = { kw = it },
                    placeholder = { Text("搜索模板名称或分类…", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                when {
                    loading -> Text("加载模板中…", fontSize = 12.5.sp, color = KbTextSub)
                    err != null -> Text(err ?: "", fontSize = 12.5.sp, color = ShareErrRed)
                    shown.isEmpty() -> Text(
                        if (list.isEmpty()) "暂无可用模板，管理员可在任意共享文档右上角「更多 → 存为文档模板」创建" else "没有匹配的模板",
                        fontSize = 12.5.sp,
                        color = KbTextSub,
                    )
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(shown, key = { it.id }) { tpl ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFF8FAFC))
                                    .border(1.dp, KbBorder, RoundedCornerShape(8.dp))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { onPick(tpl) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(tpl.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                                        if (tpl.category.isNotBlank()) {
                                            Spacer(Modifier.width(6.dp))
                                            KbTag(tpl.category, KbTone.Neutral)
                                        }
                                    }
                                    if (tpl.description.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            tpl.description,
                                            fontSize = 11.5.sp,
                                            color = KbTextSub,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("使用 →", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbPrimary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("关闭") }
        },
    )
}

/** 管理员将当前共享文档保存为团队文档模板对话框（POST /api/doc-templates）。 */
@Composable
private fun SaveAsTemplateDialog(
    session: Session,
    api: ApiClient,
    defaultName: String,
    contentHtml: String,
    onClose: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember(defaultName) { mutableStateOf(defaultName.ifBlank { "未命名模板" }) }
    var category by remember { mutableStateOf("通用") }
    var desc by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("存为文档模板", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("保存后，团队成员新建共享文档时可在「从模板新建…」中一键套用。", fontSize = 11.5.sp, color = KbTextSub)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("模板名称", fontSize = 11.sp) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("分类（如：会议纪要 / 需求方案 / 周报）", fontSize = 11.sp) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("模板说明（选填）", fontSize = 11.sp) },
                    minLines = 2,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (err != null) {
                    Text(err.orEmpty(), fontSize = 11.5.sp, color = ShareErrRed)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onClose, enabled = !saving) { Text("取消", fontSize = 12.sp) }
                TextButton(
                    enabled = !saving && name.trim().isNotEmpty(),
                    onClick = {
                        saving = true
                        err = null
                        scope.launch {
                            try {
                                val saved = api.createDocTemplate(session.token, name, category, desc, contentHtml)
                                onSaved(saved.name)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                err = e.message ?: "保存模板失败"
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) { Text(if (saving) "保存中…" else "保存模板", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        },
    )
}

@Composable
private fun DocOrganizeDialog(
    session: Session,
    api: ApiClient,
    shareId: Long,
    doc: SharedDocItem,
    allSpaces: List<AgentSpace>,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    onMoved: () -> Unit,
    onDeleted: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var titleInput by remember(doc.id) { mutableStateOf(doc.title) }
    var tags by remember(doc.id) { mutableStateOf(splitSharedTags(doc.tags).joinToString("，")) }
    var note by remember { mutableStateOf("") }
    var noteIsErr by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var movingTo by remember { mutableStateOf<Long?>(null) }
    var confirmingTarget by remember { mutableStateOf<AgentSpace?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    // 只有能写且未归档的空间才能作为目标（后端也会再校验）
    val targets = allSpaces.filter { s ->
        s.id != shareId &&
            !s.status.equals("ARCHIVED", ignoreCase = true) &&
            s.myPermission.uppercase().let { it == "WRITE" || it == "ADMIN" || it == "OWNER" }
    }

    fun saveTitle() {
        val next = titleInput.trim()
        if (next.isEmpty()) {
            noteIsErr = true
            note = "标题不能为空"
            return
        }
        busy = true
        scope.launch {
            try {
                api.renameShareDoc(session.token, shareId, doc.id, next)
                noteIsErr = false
                note = "已重命名为「$next」"
                onChanged()
            } catch (e: Exception) {
                e.rethrowCancel()
                noteIsErr = true
                note = e.message ?: "重命名失败"
            } finally {
                busy = false
            }
        }
    }

    fun saveTags() {
        busy = true
        scope.launch {
            try {
                val list = tags.split(SHARED_TAG_SEP).map { it.trim() }.filter { it.isNotEmpty() }.take(20)
                api.updateShareDocTags(session.token, shareId, doc.id, list)
                noteIsErr = false
                note = if (list.isEmpty()) "已清空标签" else "已保存 " + list.size + " 个标签"
                onChanged()
            } catch (e: Exception) {
                e.rethrowCancel()
                noteIsErr = true
                note = e.message ?: "保存标签失败"
            } finally {
                busy = false
            }
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("整理 · ${doc.title.ifBlank { "当前文档" }}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(500.dp)) {
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        fontSize = 11.5.sp,
                        color = if (noteIsErr) ShareErrRed else KbPrimary,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                Text("文档标题（重命名不影响正文与协同状态）", fontSize = 11.sp, color = KbTextSub)
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = !busy && titleInput.trim().isNotEmpty() && titleInput.trim() != doc.title,
                        onClick = { saveTitle() },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("保存标题", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(10.dp))
                Text("标签（逗号分隔，最多 20 个）", fontSize = 11.sp, color = KbTextSub)
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    singleLine = true,
                    placeholder = { Text("例如：产品，需求，2026", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.padding(top = 4.dp)) {
                    TextButton(enabled = !busy, onClick = { saveTags() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(if (busy) "保存中…" else "保存标签", fontSize = 12.sp)
                    }
                    TextButton(
                        enabled = !busy && tags.isNotEmpty(),
                        onClick = { tags = "" },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("清空输入", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = KbBorder)
                Spacer(Modifier.height(8.dp))
                Text(
                    "移动到其他空间（我的权限为可编辑/可管理的空间才列出；需要你对本文档有管理权或你是作者）",
                    fontSize = 11.sp,
                    color = KbTextSub,
                )
                Spacer(Modifier.height(4.dp))
                Box(Modifier.heightIn(max = 190.dp)) {
                    if (targets.isEmpty()) {
                        ShareHint("没有可移动的目标空间")
                    } else {
                        LazyColumn(Modifier.fillMaxWidth()) {
                            items(targets, key = { it.id }) { s ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            s.name.ifBlank { "空间 ${s.id}" },
                                            fontSize = 12.5.sp,
                                            color = KbTextMain,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            spaceTypeLabel(s.type) + " · " + permLabel(s.myPermission),
                                            fontSize = 10.5.sp,
                                            color = KbTextSub,
                                        )
                                    }
                                    TextButton(
                                        enabled = movingTo == null && !busy,
                                        onClick = { confirmingTarget = s },
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                    ) { Text(if (movingTo == s.id) "移动中…" else "移到这里", fontSize = 11.5.sp) }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = KbBorder)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "删除文档（仅文档所有者或空间/文档管理员可操作）",
                        fontSize = 11.sp,
                        color = KbTextSub,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = !busy,
                        onClick = { confirmDelete = true },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("删除文档", fontSize = 12.sp, color = ShareErrRed, fontWeight = FontWeight.Medium) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("关闭", fontSize = 12.sp)
            }
        },
    )

    if (confirmDelete) {
        KbDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("确认删除「${doc.title.ifBlank { "当前文档" }}」？", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("删除后将移除该文档及其历史版本，且无法撤销，请确认是否继续。", fontSize = 12.sp, color = KbTextSub) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    busy = true
                    scope.launch {
                        try {
                            api.deleteShareDoc(session.token, shareId, doc.id)
                            onDeleted()
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            noteIsErr = true
                            note = e.message ?: "删除失败"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("确认删除", color = ShareErrRed, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }

    // 移动二次确认（不可撤销的整理动作）
    confirmingTarget?.let { target ->
        KbDialog(
            onDismissRequest = { confirmingTarget = null },
            title = { Text("移动到「${target.name.ifBlank { "空间 " + target.id }}」？") },
            text = { Text("移动后本文档会从当前空间消失，历史版本随文档一起走；归属人不变。", fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    val t = target
                    confirmingTarget = null
                    movingTo = t.id
                    busy = true
                    scope.launch {
                        try {
                            api.moveShareDoc(session.token, shareId, doc.id, t.id)
                            noteIsErr = false
                            note = "已移动到「" + t.name.ifBlank { "空间 " + t.id } + "」"
                            onMoved()
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            noteIsErr = true
                            note = e.message ?: "移动失败"
                        } finally {
                            movingTo = null
                            busy = false
                        }
                    }
                }) { Text("确认移动") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingTarget = null }) { Text("取消") }
            },
        )
    }
}

/**
 * 类型 / 时间筛选（对齐 Web「全部文档」的 typeFilter / timeFilter）。
 * 取值与 Web 一致：类型 TEXT/IMAGE/VIDEO/AUDIO/FILE，时间 7/30/90 天。
 */
@Composable
private fun FilterDialog(
    type: String?,
    days: Int?,
    onClose: () -> Unit,
    onApply: (String?, Int?) -> Unit,
) {
    var pickedType by remember { mutableStateOf(type) }
    var pickedDays by remember { mutableStateOf(days) }
    val types: List<Pair<String?, String>> = listOf(
        null to "全部", "TEXT" to "文字",
        "MINDMAP" to "思维导图", "FLOWCHART" to "流程图", "SHEET" to "表格",
        "IMAGE" to "图片", "VIDEO" to "视频", "AUDIO" to "音频", "FILE" to "附件",
    )
    val times: List<Pair<Int?, String>> = listOf(
        null to "全部", 7 to "近 7 天", 30 to "近 30 天", 90 to "近 90 天",
    )

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("筛选文档", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(430.dp)) {
                Text("类型", fontSize = 11.sp, color = KbTextSub)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    types.forEach { (v, label) ->
                        SortChip(label, pickedType == v) { pickedType = v }
                        Spacer(Modifier.width(4.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("更新时间", fontSize = 11.sp, color = KbTextSub)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    times.forEach { (v, label) ->
                        SortChip(label, pickedDays == v) { pickedDays = v }
                        Spacer(Modifier.width(4.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "筛选只作用在当前加载的列表上（与 Web 一致，不做服务端重查）。",
                    fontSize = 10.5.sp, color = KbTextSub,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(pickedType, pickedDays) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("应用", fontSize = 12.sp)
            }
        },
        dismissButton = {
            Row {
                if (pickedType != null || pickedDays != null) {
                    TextButton(
                        onClick = { pickedType = null; pickedDays = null; onApply(null, null) },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("清除", fontSize = 12.sp) }
                }
                TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("取消", fontSize = 12.sp)
                }
            }
        },
    )
}

/**
 * 批量改标签（对齐 Web 端「全部文档」页的批量操作）：一次请求提交全部勾选篇目，
 * 后端逐条处理并返回 {ok, skipped}。skipped 是正常结果（无写权限 / 文档已删），
 * 必须如实展示——只说「成功」会让用户以为全部改完，实际可能一半被跳过。
 * 桌面端没有 Web 的悬浮提示，所以成功后先留着窗口让用户读结果，点「完成」再刷新。
 */
@Composable
private fun BatchTagsDialog(
    session: Session,
    api: ApiClient,
    docs: List<SharedDocItem>,
    onClose: () -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var add by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }

    fun finish() {
        if (done) onDone()
        onClose()
    }

    fun submit() {
        val addList = add.split(SHARED_TAG_SEP).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val rmList = remove.split(SHARED_TAG_SEP).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (docs.isEmpty()) { note = "请先勾选文档"; return }
        if (addList.isEmpty() && rmList.isEmpty()) { note = "请至少填一个要添加或移除的标签"; return }
        busy = true
        note = ""
        scope.launch {
            try {
                val r = api.batchShareDocTags(session.token, docs.map { it.shareId to it.id }, addList, rmList)
                done = true
                note = if (r.skipped.isEmpty()) {
                    "已更新 " + r.ok + " 篇文档的标签"
                } else {
                    "成功 " + r.ok + " 篇，跳过 " + r.skipped.size + " 篇（" +
                        r.skipped.take(2).joinToString("；") + "）"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                note = e.message ?: "批量更新失败"
            } finally {
                busy = false
            }
        }
    }

    KbDialog(
        onDismissRequest = { if (!busy) finish() },
        title = { Text("批量标签 · ${docs.size} 篇", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(470.dp)) {
                Text(
                    "勾选的文档统一追加 / 移除标签；没有写权限或已被删除的会逐篇跳过，不影响其他篇",
                    fontSize = 11.sp,
                    color = KbTextSub,
                )
                Spacer(Modifier.height(8.dp))
                Text("添加标签（逗号分隔）", fontSize = 11.sp, color = KbTextSub)
                OutlinedTextField(
                    value = add,
                    onValueChange = { add = it },
                    singleLine = true,
                    enabled = !busy && !done,
                    placeholder = { Text("例如：产品，需求", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text("移除标签（逗号分隔，忽略大小写）", fontSize = 11.sp, color = KbTextSub)
                OutlinedTextField(
                    value = remove,
                    onValueChange = { remove = it },
                    singleLine = true,
                    enabled = !busy && !done,
                    placeholder = { Text("例如：废弃，草稿", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (note.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(note, fontSize = 11.5.sp, color = if (done) KbTextMain else ShareErrRed)
                }
                if (!done) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "当前勾选：" + docs.take(6).joinToString("、") { it.title.ifBlank { "#" + it.id } } +
                            if (docs.size > 6) " 等 " + docs.size + " 篇" else "",
                        fontSize = 10.5.sp,
                        color = KbTextSub,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        confirmButton = {
            if (done) {
                TextButton(onClick = { finish() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("完成", fontSize = 12.sp)
                }
            } else {
                TextButton(enabled = !busy, onClick = { submit() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(if (busy) "提交中…" else "提交", fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            if (!done) {
                TextButton(enabled = !busy, onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("取消", fontSize = 12.sp)
                }
            }
        },
    )
}

/**
 * 空间设置：改名 / 改描述 / 空间安全属性 / 归档 / 删除。
 *
 * 后端：`PUT /api/doc-shares/{id} {name, description}`、`PUT /api/doc-shares/{id}/security`（需空间管理员 OWNER/ADMIN）；
 * `DELETE /api/doc-shares/{id}`（**仅所有者或系统管理员**），会连带删除该空间全部文档、版本、成员与文档级权限。
 */
@Composable
private fun SpaceSettingsDialog(
    session: Session,
    api: ApiClient,
    officeApi: ShareOfficeClient,
    space: AgentSpace,
    onClose: () -> Unit,
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember(space.id) { mutableStateOf(space.name) }
    var desc by remember(space.id) { mutableStateOf(space.description) }
    var spNoCopy by remember(space.id, space.noCopy) { mutableStateOf(space.noCopy) }
    var spNoCapture by remember(space.id, space.noCapture) { mutableStateOf(space.noCapture) }
    var spWatermark by remember(space.id, space.watermark) { mutableStateOf(space.watermark) }
    var spNoExport by remember(space.id, space.noExport) { mutableStateOf(space.noExport) }
    var note by remember { mutableStateOf("") }
    var noteIsError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    val canEdit = space.myPermission.uppercase().let { it == "OWNER" || it == "ADMIN" }
    val canDelete = space.myPermission.uppercase() == "OWNER"

    val isArchived = space.status.uppercase() == "ARCHIVED"
    val canArchive = canEdit && space.type.uppercase() != "PERSONAL"

    fun toggleArchive() {
        if (!canArchive || busy) return
        val nextStatus = if (isArchived) "ACTIVE" else "ARCHIVED"
        busy = true
        scope.launch {
            try {
                api.updateShareSpace(session.token, space.id, name.trim().ifBlank { space.name }, desc.trim(), status = nextStatus)
                note = if (nextStatus == "ARCHIVED") "空间已设为归档（只读封存，随时可在此恢复）" else "空间已恢复为正常活跃状态"
                noteIsError = false
                onSaved()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "操作失败"
                noteIsError = true
            } finally {
                busy = false
            }
        }
    }

    fun save() {
        if (name.trim().isEmpty()) {
            note = "空间名称不能为空"
            noteIsError = true
            return
        }
        busy = true
        scope.launch {
            try {
                api.updateShareSpace(session.token, space.id, name.trim(), desc.trim())
                officeApi.updateSpaceSecurity(
                    session.token,
                    space.id,
                    DocSecurityAttrs(
                        noCopy = spNoCopy,
                        noCapture = spNoCapture,
                        watermark = spWatermark,
                        noExport = spNoExport,
                    ),
                )
                note = "已保存（空间安全属性已立即对本空间全部文档生效）"
                noteIsError = false
                onSaved()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "保存失败"
                noteIsError = true
            } finally {
                busy = false
            }
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("空间设置 · ${space.name.ifBlank { "空间 " + space.id }}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(480.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "我的权限：${permLabel(space.myPermission.ifBlank { "READ" })} · 类型：${spaceTypeLabel(space.type)}",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
                if (note.isNotEmpty()) {
                    Text(note, fontSize = 11.5.sp, color = if (noteIsError) ShareErrRed else Color(0xFF047857), modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text("名称", fontSize = 11.sp, color = KbTextSub)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    enabled = canEdit && !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text("描述", fontSize = 11.sp, color = KbTextSub)
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    minLines = 2,
                    enabled = canEdit && !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!canEdit) {
                    Spacer(Modifier.height(6.dp))
                    Text("只有空间所有者或「可管理」成员能修改空间设置与安全属性", fontSize = 11.sp, color = KbTextSub)
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = KbBorder)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("🛡 空间安全属性", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    if (spNoCopy || spNoCapture || spWatermark || spNoExport) {
                        KbTag("保护已启用", KbTone.Warning)
                    }
                }
                Text(
                    "开启后立即对本空间内全部现有与新建文档生效；单篇文档仍可在此基础上单独叠加更严格限制。",
                    fontSize = 11.sp,
                    color = KbTextSub,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SecurityToggleRow(
                        title = "空间禁止复制正文",
                        desc = "本空间所有文档均禁用选中、Ctrl+C 与右键复制",
                        checked = spNoCopy,
                        enabled = canEdit && !busy,
                        onCheckedChange = { spNoCopy = it },
                    )
                    SecurityToggleRow(
                        title = "空间防截屏 / 防录屏",
                        desc = "桌面端启用 Windows 系统级防截屏黑屏，App 启用 FLAG_SECURE，Web 开启失焦遮罩与水印",
                        checked = spNoCapture,
                        enabled = canEdit && !busy,
                        onCheckedChange = { spNoCapture = it },
                    )
                    SecurityToggleRow(
                        title = "空间强制个人水印",
                        desc = "本空间所有文档正文区域均平铺查看者姓名与时间戳水印",
                        checked = spWatermark,
                        enabled = canEdit && !busy,
                        onCheckedChange = { spWatermark = it },
                    )
                    SecurityToggleRow(
                        title = "空间禁止导出与外部编辑器打开",
                        desc = "对普通成员屏蔽本空间文档的 Word/Excel/WPS 一键打开与单篇/整库导出（管理员除外）",
                        checked = spNoExport,
                        enabled = canEdit && !busy,
                        onCheckedChange = { spNoExport = it },
                    )
                }
                if (canArchive) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = KbBorder)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("空间归档", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbTextMain)
                                KbTag(if (isArchived) "已归档" else "活跃中", if (isArchived) KbTone.Warning else KbTone.Success)
                            }
                            Text(
                                if (isArchived) "归档期间空间只读封存，恢复活跃后可继续协作编辑"
                                else "暂时停用但保留全部文档与成员关系，可随时恢复",
                                fontSize = 11.sp,
                                color = KbTextSub,
                            )
                        }
                        KbGhostAction(if (isArchived) "恢复活跃" else "设为归档", enabled = !busy) {
                            toggleArchive()
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = KbBorder)
                Spacer(Modifier.height(8.dp))
                if (canDelete) {
                    Text(
                        "危险操作：删除空间会连同该空间的全部文档、历史版本与成员权限一起删除，且不可恢复。",
                        fontSize = 11.sp,
                        color = ShareErrRed,
                    )
                    TextButton(
                        enabled = !busy,
                        onClick = { confirmingDelete = true },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text("删除这个空间", fontSize = 11.5.sp, color = ShareErrRed) }
                } else {
                    Text("只有空间所有者能删除空间", fontSize = 11.sp, color = KbTextSub)
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = canEdit && !busy && !name.trim().isEmpty(), onClick = { save() }) {
                    Text(if (busy) "保存中…" else "保存", fontSize = 12.sp)
                }
                TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("关闭", fontSize = 12.sp)
                }
            }
        },
    )

    if (confirmingDelete) {
        KbDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("确定删除「${space.name.ifBlank { "空间 " + space.id }}」？") },
            text = {
                Text(
                    "该空间的全部文档、历史版本、成员与文档级权限都会被删除。" +
                        "如果只是想暂时停止使用，可在空间设置中直接将其「设为归档」。",
                    fontSize = 12.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    busy = true
                    scope.launch {
                        try {
                            api.deleteShareSpace(session.token, space.id)
                            onDeleted()
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            note = e.message ?: "删除失败"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("确认删除", color = ShareErrRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text("取消") }
            },
        )
    }
}

/**
 * 新建团队空间。
 *
 * `POST /api/doc-shares {name, description, type:"TEAM"}` 需 `SHARE_CREATE`；
 * 非系统管理员团队空间已达上限（2 个）时后端 403 并提示提申请：
 * 此时对话框里出现「提交创建申请」（`POST /api/doc-shares/create-requests`），管理员审批通过后自动建空间。
 * 容量一律 2GB（扩容走扩容申请）。成员在创建后到「成员」里加。
 */
@Composable
private fun CreateSpaceDialog(
    session: Session,
    api: ApiClient,
    onClose: () -> Unit,
    onCreated: (Long) -> Unit,
    onRequested: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // 直接创建被拒（达上限/无权限）后，允许改走「提交申请」
    var needRequest by remember { mutableStateOf(false) }

    fun create() {
        if (name.trim().isEmpty()) {
            note = "空间名称不能为空"
            return
        }
        busy = true
        note = ""
        scope.launch {
            try {
                val s = api.createShareSpace(session.token, name.trim(), desc.trim())
                onCreated(s.id)
            } catch (e: Exception) {
                e.rethrowCancel()
                val msg = e.message ?: "创建失败"
                note = msg
                // 「已达上限」和「没有创建权限」都给申请入口：申请接口本身不再校验 SHARE_CREATE，
                // 没有权限的人正是最需要走申请的（后端文案已改成指向申请入口）
                if (msg.contains("已达上限") || msg.contains("创建申请")) needRequest = true
            } finally {
                busy = false
            }
        }
    }

    fun submitRequest() {
        if (name.trim().isEmpty()) {
            note = "空间名称不能为空"
            return
        }
        busy = true
        scope.launch {
            try {
                api.submitShareCreateRequest(session.token, name.trim(), desc.trim(), emptyList(), reason.trim())
                onRequested()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "提交申请失败"
            } finally {
                busy = false
            }
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("新建团队空间", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(460.dp)) {
                Text(
                    "创建后默认容量 2GB（不够可在「扩容申请」里提）；成员创建后到「成员」里邀请。",
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
                if (note.isNotEmpty()) {
                    Text(note, fontSize = 11.5.sp, color = ShareErrRed, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text("名称", fontSize = 11.sp, color = KbTextSub)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text("描述（可选）", fontSize = 11.sp, color = KbTextSub)
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    minLines = 2,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (needRequest) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = KbBorder)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "直接创建被拒（多为团队空间数量已达上限）。可以改为提交申请，由管理员审批后自动建空间：",
                        fontSize = 11.sp,
                        color = KbTextSub,
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        singleLine = true,
                        placeholder = { Text("申请理由（可选）", fontSize = 11.5.sp) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(
                    enabled = !busy && name.trim().isNotEmpty(),
                    onClick = { if (needRequest) submitRequest() else create() },
                ) {
                    Text(
                        when {
                            busy -> "提交中…"
                            needRequest -> "提交创建申请"
                            else -> "创建"
                        },
                        fontSize = 12.sp,
                    )
                }
                TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("取消", fontSize = 12.sp)
                }
            }
        },
    )
}

/**
 * 扩容申请：选目标容量 + 理由，提交后由系统管理员在后台审批（通过会自动把上限调到申请值）。
 *
 * 后端：`POST …/{sid}/capacity-requests {requestedCapacity, reason}`（需 OWNER/ADMIN；0 = 不限）；
 * `GET …/{sid}/capacity-requests` → 该空间全部申请（含已处理与驳回理由）。
 */
@Composable
private fun CapacityRequestDialog(
    session: Session,
    api: ApiClient,
    space: AgentSpace,
    storage: SpaceStorage?,
    onClose: () -> Unit,
    onSubmitted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<CapacityRequestItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var noteIsError by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    // 目标容量：预设 + 自定义（GB）；0 = 不限
    var targetGb by remember { mutableStateOf(0) }
    var customGb by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            list = api.shareCapacityRequests(session.token, space.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            err = e.message ?: "申请记录加载失败"
        } finally {
            loading = false
        }
    }

    fun submit() {
        val customText = customGb.trim()
        val custom = if (customText.isEmpty()) null else customText.toDoubleOrNull()
        if (customText.isNotEmpty() && (custom == null || custom < 0)) {
            note = "自定义容量需要是不小于 0 的数字（GB，0 表示不限）"
            noteIsError = true
            return
        }
        // 留空才用预设；填了 0 就是不限（后端只拒绝负数）
        val bytes = if (custom != null) (custom * 1024L * 1024L * 1024L).toLong()
                    else targetGb.toLong() * 1024L * 1024L * 1024L
        busy = true
        scope.launch {
            try {
                api.requestShareCapacity(session.token, space.id, bytes, reason.trim())
                note = "已提交扩容申请，等待管理员审批"
                noteIsError = false
                reason = ""
                tick++
                onSubmitted()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = e.message ?: "提交失败"
                noteIsError = true
            } finally {
                busy = false
            }
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("扩容申请 · ${space.name.ifBlank { "空间 " + space.id }}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(500.dp)) {
                val cap = storage?.capacity
                // if/else 必须括起来：Kotlin 里 + 与 if 组合时 else 会贪婪吞掉后面的后缀，
                // 原来「有上限」时「· 已用」整段根本不显示，正好在用户决定申多少容量时误导。
                Text(
                    "当前上限：" + (if (cap != null && cap > 0) fmtShareSize(cap) else "不限") +
                        " · 已用：" + (storage?.let { fmtShareSize(it.used).ifBlank { "0 B" } } ?: "—"),
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                )
                if (note.isNotEmpty()) {
                    Text(note, fontSize = 11.5.sp,
                        color = if (noteIsError) ShareErrRed else Color(0xFF047857),
                        modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text("申请目标容量", fontSize = 11.sp, color = KbTextSub)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    for (g in listOf(4, 8, 16, 32, 64)) {
                        ShareToggleChip("${g} GB", targetGb == g && customGb.isBlank()) {
                            targetGb = g
                            customGb = ""
                        }
                    }
                    ShareToggleChip("不限", targetGb == 0 && customGb.isBlank()) {
                        targetGb = 0
                        customGb = ""
                    }
                }
                OutlinedTextField(
                    value = customGb,
                    onValueChange = { customGb = it },
                    singleLine = true,
                    placeholder = { Text("自定义 GB（留空则用上面的预设；填 0 表示不限）", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    enabled = !busy,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    singleLine = true,
                    placeholder = { Text("申请理由（可选）", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    enabled = !busy,
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = KbBorder)
                Spacer(Modifier.height(8.dp))
                Text("这个空间的申请记录", fontSize = 11.sp, color = KbTextSub)
                Box(Modifier.heightIn(max = 200.dp)) {
                    when {
                        loading -> ShareHint("加载中…", glyph = "⏳")
                        err != null -> ShareError(err ?: "", onRetry = { tick++ })
                        list.isEmpty() -> ShareHint("还没有提交过扩容申请")
                        else -> LazyColumn(Modifier.fillMaxWidth()) {
                            items(list, key = { it.id }) { r ->
                                val color = when (r.status.uppercase()) {
                                    "APPROVED" -> Color(0xFF047857)
                                    "REJECTED" -> ShareErrRed
                                    else -> Color(0xFFAD6800)
                                }
                                val statusText = when (r.status.uppercase()) {
                                    "APPROVED" -> "已通过"
                                    "REJECTED" -> "已驳回"
                                    else -> "待审批"
                                }
                                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            fmtShareSize(r.currentCapacity).ifBlank { "不限" } + " → " +
                                                fmtShareSize(r.requestedCapacity).ifBlank { "不限" },
                                            fontSize = 12.sp,
                                            color = KbTextMain,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(statusText, fontSize = 11.sp, color = color)
                                    }
                                    Text(
                                        fmtSharedTime(r.createdAt) + if (r.reason.isNotBlank()) " · " + r.reason else "",
                                        fontSize = 10.5.sp,
                                        color = KbTextSub,
                                    )
                                    if (r.reviewComment.isNotBlank()) {
                                        Text("审批意见：" + r.reviewComment, fontSize = 10.5.sp, color = KbTextSub)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = !busy, onClick = { submit() }) {
                    Text(if (busy) "提交中…" else "提交申请", fontSize = 12.sp)
                }
                TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("关闭", fontSize = 12.sp)
                }
            }
        },
    )
}

/**
 * 内嵌协同编辑（真协同）：用系统 WebView2 打开 Web 端共享文档编辑器。
 *
 * 登录态**不靠注入 localStorage**，也不走 /sso 中间页：把令牌拼进目标地址的 hash
 * （`#__kb_token=..`），由前端入口 `main.js` 的 `adoptIncomingToken()` 在路由守卫
 * 首次导航之前写进 localStorage，并立刻 `replaceState` 抹掉 hash。
 * 这样一次导航直达，没有「页面先跑、守卫已跳登录」的竞态。
 *
 * 令牌**必须放 hash 不放查询串**：查询串会随 HTML 请求进服务器 access log，也会出现在
 * 子资源 Referer 里；hash 既不发给服务端、也不进 Referer。
 *
 * 前端版本过旧（不认识该参数）会停在 /login：检测到后自动退回 `/sso?token=` 回调通道。
 */
private val ShareEditorCanvasBg = Color(0xFFF2F3F5)
private val ShareEditorAwtBg = java.awt.Color(0xF2, 0xF3, 0xF5)

@Composable
private fun ShareWebEditor(
    session: Session,
    shareId: Long,
    docId: Long,
    docTitle: String,
    docType: String,
    security: DocSecurityAttrs = DocSecurityAttrs(),
    screenProtectApplied: Boolean = false,
    canAdminDoc: Boolean = false,
    canWriteDoc: Boolean = true,
    officeApps: List<LocalOfficeApp> = emptyList(),
    activeOffice: ActiveOfficeSession? = null,
    officeModified: Boolean = false,
    officeBusy: Boolean = false,
    officeNotice: Pair<Boolean, String>? = null,
    reloadSignal: Int = 0,
    navCollapsed: Boolean,
    onToggleNav: () -> Unit,
    onOpenSecurity: () -> Unit = {},
    onOpenExternalOffice: (LocalOfficeApp) -> Unit = {},
    onImportOverwrite: () -> Unit = {},
    onSyncActiveOffice: () -> Unit = {},
    onDismissActiveOffice: () -> Unit = {},
    onDismissNotice: () -> Unit = {},
    onExit: () -> Unit,
) {
    // 没有 WebView2 运行时的话这里会是一块空白面板，连原因都看不出来（文件预览那边已有同款检测）
    val server = session.server.trimEnd('/')
    val editorPath = "/doc-shares/$shareId?doc=$docId"
    if (!hasWebView2Runtime()) {
        Column(Modifier.fillMaxSize().background(ShareEditorCanvasBg)) {
            Box(Modifier.weight(1f)) {
                ShareHint("内嵌编辑需要 WebView2 运行时\n可点击下方按钮在系统浏览器里编辑，或安装 WebView2 后重试", glyph = "⚠")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                KbPrimaryAction("在浏览器中打开", onClick = { openShareInBrowser(server, editorPath) })
            }
            Spacer(Modifier.height(28.dp))
        }
        return
    }
    // embed=1：前端隐藏站点侧边栏/顶栏、空间顶栏与文档列表，只留正文编辑器（浏览器打开仍用完整页面）
    val embedPath = "$editorPath&embed=1"
    val token = java.net.URLEncoder.encode(session.token, "UTF-8")
    val editorUrl = "$server$embedPath#__kb_token=$token"
    val ssoUrl = "$server/sso?token=$token"
    val state = remember(editorUrl) {
        WebViewState(WebContent.Url(editorUrl)).apply {
            // 关键：WebSettings 默认 backgroundColor = Color.Transparent，在 Win32 WebView2 下会落成 RGB(0,0,0) 纯黑底！
            // 显式指定与编辑器画布一致的浅灰底 #F2F3F5 + 不透明，彻底消除首屏与缩放时的黑边闪屏。
            webSettings.backgroundColor = ShareEditorCanvasBg
            webSettings.desktopWebSettings.transparent = false
            webSettings.desktopWebSettings.incognito = true
            webSettings.desktopWebSettings.initScript =
                "try{localStorage.setItem('kb_token',${jsStr(session.token)})}catch(e){}"
        }
    }
    var triedSso by remember(editorUrl) { mutableStateOf(false) }
    var hostPanel by remember(editorUrl) { mutableStateOf<WryWebViewPanel?>(null) }
    var edMoreOpen by remember(editorUrl) { mutableStateOf(false) }

    // 外部 Office / WPS 同步回云端后刷新内嵌协同编辑器，立刻呈现最新正文
    LaunchedEffect(reloadSignal) {
        if (reloadSignal > 0) {
            triedSso = false
            state.content = WebContent.Url(editorUrl)
        }
    }

    // 展开/收起左侧目录后主动触发一次面板重排，确保原生 HWND bounds 立刻贴合不残留缝隙
    LaunchedEffect(navCollapsed) {
        val p = hostPanel ?: return@LaunchedEffect
        javax.swing.SwingUtilities.invokeLater {
            p.revalidate()
            p.repaint()
        }
    }

    // 兜底探测：旧前端不认识 __kb_token → 路由守卫落到 /login。命中即改走 SSO 回调。
    LaunchedEffect(editorUrl) {
        runCatching { state.webSettings.isJavaScriptEnabled = true }
        val onLogin = java.util.concurrent.atomic.AtomicBoolean(false)
        repeat(8) { // 约 6.4s
            kotlinx.coroutines.delay(800)
            if (triedSso) return@LaunchedEffect
            onLogin.set(false)
            state.webView?.evaluateJavaScript(
                "(function(){try{return location.pathname}catch(e){return ''}})()"
            ) { p -> if (p.contains("/login")) onLogin.set(true) }
            kotlinx.coroutines.delay(200)
            if (onLogin.get()) {
                triedSso = true
                state.content = WebContent.Url(ssoUrl)
                return@LaunchedEffect
            }
        }
    }

    val isLoading = state.loadingState !is LoadingState.Finished
    val loadFraction = when (val ls = state.loadingState) {
        is LoadingState.Loading -> ls.progress.coerceIn(0.08f, 0.96f)
        is LoadingState.Initializing -> 0.28f
        else -> 1f
    }
    val typeTag = when (docType.uppercase()) {
        "FLOWCHART" -> "流程图" to Color(0xFF0284C7)
        "MINDMAP" -> "思维导图" to Color(0xFF4F46E5)
        "SHEET" -> "电子表格" to Color(0xFF059669)
        else -> "协同文档" to KbPrimary
    }

    Column(Modifier.fillMaxSize().background(ShareEditorCanvasBg)) {
        // 顶部精炼协同工具栏
        Row(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(Color.White)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KbGhostAction(if (navCollapsed) "» 目录" else "« 收起", onClick = onToggleNav)
            Box(Modifier.width(1.dp).height(16.dp).background(KbBorder))
            Box(
                Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(typeTag.second.copy(alpha = 0.11f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(typeTag.first, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = typeTag.second)
            }
            Text(
                docTitle.ifBlank { "协同编辑" },
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = KbTextMain,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 实时载入/就绪状态胶囊
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isLoading) Color(0xFFEEF2FF) else Color(0xFFECFDF5))
                    .padding(horizontal = 8.dp, vertical = 2.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isLoading) KbPrimary else Color(0xFF10B981)),
                )
                Text(
                    if (isLoading) "载入中…" else "实时协同",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isLoading) KbPrimary else Color(0xFF059669),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (security.noCapture) {
                ShareChip(
                    if (screenProtectApplied) "系统防截屏" else "防截屏",
                    Color(0xFFFEF2F2),
                    ShareErrRed,
                )
            }
            if (!security.noExport || canAdminDoc) {
                ShareOfficeMenuButton(
                    apps = officeApps,
                    canWrite = canWriteDoc,
                    busy = officeBusy,
                    adminOnlyHint = security.noExport && canAdminDoc,
                    onOpenApp = onOpenExternalOffice,
                    onImportOverwrite = onImportOverwrite,
                )
            }
            Box {
                KbGhostAction("更多 ▾") { edMoreOpen = true }
                DropdownMenu(expanded = edMoreOpen, onDismissRequest = { edMoreOpen = false }) {
                    if (canAdminDoc) {
                        DropdownMenuItem(
                            text = { Text(if (security.anyEnabled) "安全属性（保护中）" else "安全属性", fontSize = 12.sp) },
                            onClick = { edMoreOpen = false; onOpenSecurity() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("刷新编辑区", fontSize = 12.sp) },
                        onClick = {
                            edMoreOpen = false
                            triedSso = false
                            state.content = WebContent.Url(editorUrl)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("在浏览器中打开 ↗", fontSize = 12.sp, color = KbPrimary) },
                        onClick = { edMoreOpen = false; openShareInBrowser(server, editorPath) },
                    )
                }
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(KbPrimary.copy(alpha = 0.11f))
                    .border(0.8.dp, KbPrimary.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onExit)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text("完成并返回", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = KbPrimary, maxLines = 1, softWrap = false)
            }
        }
        // 顶栏底部细线：加载期间切换为渐变进度条，就绪后恢复 1dp 分隔线
        if (isLoading) {
            Box(Modifier.fillMaxWidth().height(2.5.dp).background(Color(0xFFE5EAF5))) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(loadFraction)
                        .background(Brush.horizontalGradient(listOf(KbPrimary, Color(0xFF8B5CF6)))),
                )
            }
        } else {
            HorizontalDivider(color = KbBorder)
        }
        if (activeOffice != null) {
            Box(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp)) {
                ActiveOfficeSyncBanner(
                    session = activeOffice,
                    modified = officeModified,
                    busy = officeBusy,
                    canWrite = canWriteDoc,
                    onSync = onSyncActiveOffice,
                    onReveal = { OfficeBridge.revealInExplorer(activeOffice.file) },
                    onDismiss = onDismissActiveOffice,
                )
            }
            HorizontalDivider(color = KbBorder)
        }
        if (officeNotice != null) {
            Box(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp)) {
                OfficeNoticeBanner(
                    isError = officeNotice.first,
                    text = officeNotice.second,
                    onDismiss = onDismissNotice,
                )
            }
            HorizontalDivider(color = KbBorder)
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(ShareEditorCanvasBg)) {
            WebView(
                state = state,
                modifier = Modifier.fillMaxSize().background(ShareEditorCanvasBg),
                onCreated = { panel: WryWebViewPanel ->
                    panel.background = ShareEditorAwtBg
                    panel.isOpaque = true
                    hostPanel = panel
                },
                onDispose = { hostPanel = null },
            )
        }
    }
}

// ==================== 文档安全属性与 Office / WPS 外部编辑器组件 ====================

/** 安全属性激活提示条：直观告知当前生效的防护等级（含 Windows 系统级防截屏状态）。 */
@Composable
private fun SecurityStatusStrip(
    security: DocSecurityAttrs,
    screenProtectApplied: Boolean,
    onEdit: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFFFFFBEB))
            .border(1.dp, Color(0xFFFDE68A), RoundedCornerShape(9.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("🛡", fontSize = 13.sp)
        Text(
            if (security.anyFromSpace) "空间安全保护：" else "文档安全保护：",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF92400E),
        )
        if (security.noCopy) {
            ShareChip("禁止复制", Color(0xFFFEF3C7), Color(0xFF92400E))
        }
        if (security.noCapture) {
            ShareChip(
                if (screenProtectApplied) "防截屏/录屏 · 系统级已开启" else "防截屏/录屏",
                Color(0xFFFEE2E2),
                ShareErrRed,
            )
        }
        if (security.watermark) {
            ShareChip("个人水印", Color(0xFFE0E7FF), KbPrimary)
        }
        if (security.noExport) {
            ShareChip("禁止导出", Color(0xFFFCE7F3), Color(0xFFBE185D))
        }
        Spacer(Modifier.weight(1f))
        if (onEdit != null) {
            TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                Text("调整", fontSize = 11.5.sp)
            }
        }
    }
}

/** 外部 Office / WPS 一键打开菜单按钮（动态展示本机检测到的 WPS 文字/表格、Word/Excel 及覆盖导入）。 */
@Composable
private fun ShareOfficeMenuButton(
    apps: List<LocalOfficeApp>,
    canWrite: Boolean,
    busy: Boolean,
    adminOnlyHint: Boolean,
    onOpenApp: (LocalOfficeApp) -> Unit,
    onImportOverwrite: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(Color(0xFFEEF2FF))
                .border(0.8.dp, KbPrimary.copy(alpha = 0.28f), RoundedCornerShape(7.dp))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(enabled = !busy) { expanded = true }
                .padding(horizontal = 9.dp, vertical = 5.dp),
        ) {
            Text(
                if (busy) "处理中…" else "Office / WPS ▾",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = KbPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (adminOnlyHint) {
                DropdownMenuItem(
                    text = {
                        Text(
                            "已开启禁止导出（仅管理员可用）",
                            fontSize = 11.sp,
                            color = Color(0xFFB45309),
                        )
                    },
                    onClick = {},
                    enabled = false,
                )
            }
            val detected = apps.filter { it.kind != OfficeAppKind.SYSTEM_DEFAULT }
            val defaults = apps.filter { it.kind == OfficeAppKind.SYSTEM_DEFAULT }
            if (detected.isNotEmpty()) {
                for (app in detected) {
                    val accent = when (app.kind) {
                        OfficeAppKind.WPS_WRITER -> Color(0xFFE11D48)
                        OfficeAppKind.WPS_SHEET -> Color(0xFF059669)
                        OfficeAppKind.MS_WORD -> Color(0xFF2563EB)
                        OfficeAppKind.MS_EXCEL -> Color(0xFF15803D)
                        else -> KbPrimary
                    }
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("用 ${app.label} 一键打开", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = accent)
                                Text(app.subtitle, fontSize = 10.5.sp, color = KbTextSub)
                            }
                        },
                        onClick = { expanded = false; onOpenApp(app) },
                    )
                }
                HorizontalDivider(color = KbBorder)
            }
            for (app in defaults) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(app.label, fontSize = 12.sp, color = KbTextMain)
                            Text(app.subtitle, fontSize = 10.5.sp, color = KbTextSub)
                        }
                    },
                    onClick = { expanded = false; onOpenApp(app) },
                )
            }
            if (canWrite) {
                HorizontalDivider(color = KbBorder)
                DropdownMenuItem(
                    text = {
                        Column {
                            Text("⤒ 从 Office / WPS 文件导入覆盖…", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbPrimary)
                            Text("支持 .docx / .xlsx / .xls / .wps / .md，自动留历史备份", fontSize = 10.5.sp, color = KbTextSub)
                        }
                    },
                    onClick = { expanded = false; onImportOverwrite() },
                )
            }
        }
    }
}

/** 外部 Office / WPS 实时联动横幅：监听本地保存并支持一键同步回共享文档。 */
@Composable
private fun ActiveOfficeSyncBanner(
    session: ActiveOfficeSession,
    modified: Boolean,
    busy: Boolean,
    canWrite: Boolean,
    onSync: () -> Unit,
    onReveal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bg = if (modified) Color(0xFFECFDF5) else Color(0xFFEFF6FF)
    val border = if (modified) Color(0xFF6EE7B7) else Color(0xFFBFDBFE)
    val fg = if (modified) Color(0xFF047857) else Color(0xFF1D4ED8)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (modified) Color(0xFF10B981) else Color(0xFF3B82F6)),
        )
        Column(Modifier.weight(1f)) {
            Text(
                if (modified) "检测到本地文件已保存（${session.appLabel}）"
                else "正在使用「${session.appLabel}」编辑本地副本（.${session.format}）",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
            )
            Text(
                if (modified) "点击右侧按钮即可同步覆盖回共享文档，服务端会自动保留旧版本快照"
                else "在 ${session.appLabel} 中按 Ctrl+S 保存后，此处会自动亮起同步提示",
                fontSize = 10.5.sp,
                color = KbTextSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canWrite) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (modified) Color(0xFF059669) else KbPrimary)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(enabled = !busy, onClick = onSync)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    if (busy) "同步中…" else "一键同步回共享文档",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        KbGhostAction("打开目录", onClick = onReveal)
        KbGhostAction("结束", onClick = onDismiss)
    }
}

@Composable
private fun OfficeNoticeBanner(isError: Boolean, text: String, onDismiss: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isError) Color(0xFFFEF2F2) else Color(0xFFF0FDF4))
            .border(1.dp, if (isError) Color(0xFFFECACA) else Color(0xFFBBF7D0), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            fontSize = 11.5.sp,
            color = if (isError) ShareErrRed else Color(0xFF15803D),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text("知道了", fontSize = 11.sp)
        }
    }
}

/** 个人斜纹防泄密水印层（点击穿透，仅渲染在阅读区上方）。 */
@Composable
private fun ShareWatermarkOverlay(viewerName: String) {
    val stamp = remember {
        java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }
    val label = remember(viewerName, stamp) {
        "${viewerName.ifBlank { "内部文档" }} · $stamp"
    }
    val measurer = rememberTextMeasurer()
    val style = remember {
        TextStyle(
            color = Color(0xFF475569).copy(alpha = 0.085f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
    val measured = remember(label) { measurer.measure(label, style) }
    Canvas(Modifier.fillMaxSize()) {
        val stepX = (measured.size.width + 130f).coerceAtLeast(240f)
        val stepY = 140f
        var y = -size.height * 0.2f
        var row = 0
        while (y < size.height * 1.2f) {
            var x = -size.width * 0.2f + if (row % 2 == 1) stepX * 0.5f else 0f
            while (x < size.width * 1.2f) {
                rotate(degrees = -22f, pivot = Offset(x, y)) {
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(x, y),
                    )
                }
                x += stepX
            }
            y += stepY
            row++
        }
    }
}

/** 管理员配置文档安全属性对话框（4 项开关卡片 + 所属空间继承标识 + 全平台防护说明）。 */
@Composable
private fun DocSecurityDialog(
    session: Session,
    officeApi: ShareOfficeClient,
    shareId: Long,
    docId: Long,
    docTitle: String,
    initial: DocSecurityAttrs,
    onClose: () -> Unit,
    onSaved: (DocSecurityAttrs) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 仅绑定文档自身开关（docNo*），避免把空间继承项误固化到单篇文档
    var noCopy by remember(initial) { mutableStateOf(initial.docNoCopy) }
    var noCapture by remember(initial) { mutableStateOf(initial.docNoCapture) }
    var watermark by remember(initial) { mutableStateOf(initial.docWatermark) }
    var noExport by remember(initial) { mutableStateOf(initial.docNoExport) }
    var saving by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    KbDialog(
        onDismissRequest = onClose,
        title = {
            Column {
                Text("文档安全属性", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                Text(
                    docTitle.ifBlank { "未命名文档" },
                    fontSize = 11.5.sp,
                    color = KbTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(Modifier.width(480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initial.anyFromSpace) {
                    Text(
                        "标有「空间已启用」的项目由当前空间统一生效，如需关闭请前往「⚙ 空间设置」调整；其余项目仍可对本篇文档单独开启。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = Color(0xFF92400E),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFFFBEB))
                            .border(1.dp, Color(0xFFFDE68A), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
                SecurityToggleRow(
                    title = "禁止复制正文",
                    desc = if (initial.spaceNoCopy) "由所属空间统一启用并生效；关闭需在「空间设置」中调整"
                    else "禁用文档阅读时的鼠标拖选、Ctrl+C 与右键复制，降低内容直接外泄风险",
                    checked = noCopy || initial.spaceNoCopy,
                    enabled = !initial.spaceNoCopy && !saving,
                    inheritedTag = if (initial.spaceNoCopy) "空间已启用" else null,
                    onCheckedChange = { noCopy = it },
                )
                SecurityToggleRow(
                    title = "防截屏 / 防录屏",
                    desc = if (initial.spaceNoCapture) "由所属空间统一启用并生效；关闭需在「空间设置」中调整"
                    else "桌面端启用 Windows 系统级窗口防截屏（截屏/录屏隐身黑屏），App 端启用 Android FLAG_SECURE，Web 端自动开启失焦遮罩、防打印与水印",
                    checked = noCapture || initial.spaceNoCapture,
                    enabled = !initial.spaceNoCapture && !saving,
                    inheritedTag = if (initial.spaceNoCapture) "空间已启用" else null,
                    onCheckedChange = { noCapture = it },
                )
                SecurityToggleRow(
                    title = "强制个人水印",
                    desc = if (initial.spaceWatermark) "由所属空间统一启用并生效；关闭需在「空间设置」中调整"
                    else "在正文区域平铺当前查看者的账号名与时间戳水印（开启防截屏时也会自动附加）",
                    checked = watermark || initial.spaceWatermark,
                    enabled = !initial.spaceWatermark && !saving,
                    inheritedTag = if (initial.spaceWatermark) "空间已启用" else null,
                    onCheckedChange = { watermark = it },
                )
                SecurityToggleRow(
                    title = "禁止导出与外部编辑器打开",
                    desc = if (initial.spaceNoExport) "由所属空间统一启用并生效；关闭需在「空间设置」中调整"
                    else "对普通成员关闭 Word/Excel/WPS 一键打开与整库/单篇导出权限（管理员仍可操作）",
                    checked = noExport || initial.spaceNoExport,
                    enabled = !initial.spaceNoExport && !saving,
                    inheritedTag = if (initial.spaceNoExport) "空间已启用" else null,
                    onCheckedChange = { noExport = it },
                )
                if (err != null) {
                    Text(err ?: "", fontSize = 11.5.sp, color = ShareErrRed)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onClose, enabled = !saving) { Text("取消", fontSize = 12.sp) }
                TextButton(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        err = null
                        scope.launch {
                            try {
                                val updated = officeApi.updateDocSecurity(
                                    session.token,
                                    shareId,
                                    docId,
                                    DocSecurityAttrs(
                                        noCopy = noCopy,
                                        noCapture = noCapture,
                                        watermark = watermark,
                                        noExport = noExport,
                                        docNoCopy = noCopy,
                                        docNoCapture = noCapture,
                                        docWatermark = watermark,
                                        docNoExport = noExport,
                                    ),
                                )
                                onSaved(updated)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                err = e.message ?: "保存安全属性失败"
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) {
                    Text(if (saving) "保存中…" else "保存属性", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
    )
}

@Composable
internal fun SecurityToggleRow(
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
                    checked -> Color(0xFFF5F8FF)
                    else -> Color(0xFFF8FAFC)
                },
            )
            .border(
                1.dp,
                when {
                    inherited -> Color(0xFFFDE68A)
                    checked -> KbPrimary.copy(alpha = 0.28f)
                    else -> KbBorder
                },
                RoundedCornerShape(10.dp),
            )
            .then(
                if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { onCheckedChange(!checked) }
                else Modifier
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                if (inheritedTag != null) {
                    ShareChip(inheritedTag, Color(0xFFFEF3C7), Color(0xFF92400E))
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(desc, fontSize = 11.sp, lineHeight = 16.sp, color = KbTextSub)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}
