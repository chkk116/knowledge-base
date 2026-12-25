package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 管理模块（2026-11-16）：看板 / 审核 / 用户 / 部门 / 公告 / 审计 / 登录日志
//   权限全部由后端判定（ADMIN 或细粒度码），403 文案原样透出；
//   只做日常运维能闭环的轻操作，重配置（外观/水印/SSO/AI 模型…）仍回 Web 端。
//   列表均取第一页 50 条（不做翻页），避免客户端变成半个后台。




// ---------------- 公告 ----------------

@Composable
internal fun AnnouncementsTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<AdminAnnouncement>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var page by remember { mutableStateOf(0) }
    var size by remember { mutableStateOf(20) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var pinned by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    // 切换服务器/账号：公告列表属于上一个会话，清掉后回到第一页重拉
    LaunchedEffect(session.server, session.token) {
        items = emptyList()
        total = 0L
        page = 0
        creating = false
    }

    LaunchedEffect(session.server, session.token, tick, page, size) {
        loading = true
        err = null
        try {
            val box = api.adminAnnouncementsPage(session.token, page, size)
            items = box.items
            total = box.total
            if (items.isEmpty() && page > 0 && box.total > 0) {
                page = ((box.total - 1) / size).toInt().coerceAtLeast(0)
            }
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2400); toast = null } }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            title = "公告",
            subtitle = "共 $total 条",
            onRefresh = { tick++ },
            actions = {
                AdminButton(if (creating) "收起新建" else "+ 新建公告", primary = !creating) {
                    creating = !creating
                }
            },
        )
        if (creating) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                    .padding(14.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = { Text("公告标题", fontSize = 12.sp, color = KbTextSub) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    placeholder = { Text("公告内容（纯文本 / 简单 HTML）", fontSize = 12.sp, color = KbTextSub) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SortChip(if (pinned) "已选置顶" else "设为置顶", sel = pinned) { pinned = !pinned }
                    Spacer(Modifier.weight(1f))
                    AdminButton("取消", enabled = !busy) { creating = false }
                    AdminButton(if (busy) "发布中…" else "发布公告", primary = true, enabled = !busy) {
                        val t = title.trim()
                        if (t.isEmpty()) { toast = "请填写标题"; return@AdminButton }
                        scope.launch {
                            busy = true
                            try {
                                api.createAnnouncement(session.token, t, body.trim(), pinned)
                                title = ""; body = ""; pinned = false; creating = false
                                toast = "已发布"
                                tick++
                            } catch (e: Exception) {
                                e.rethrowCancel()
                                toast = e.message ?: "发布失败"
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
        ) {
            KbTableHead(listOf("公告" to 3f, "置顶" to 0.8f, "状态" to 0.8f, "时间" to 1.2f, "操作" to 1.8f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList()
                    err != null -> AdminError(err ?: "", { tick++ })
                    items.isEmpty() -> AdminHint("还没有公告")
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(items, key = { it.id }) { a ->
                            KbTableRow {
                                Column(Modifier.weight(3f)) {
                                    Text(
                                        a.title.ifBlank { "（无标题）" },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (a.enabled) KbTextMain else Color(0xFF9CA3AF),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        a.content.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim(),
                                        fontSize = 10.5.sp,
                                        color = KbTextSub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Box(Modifier.weight(0.8f)) { if (a.pinned) KbTag("置顶", KbTone.Warning) }
                                Box(Modifier.weight(0.8f)) {
                                    KbTag(if (a.enabled) "启用" else "已停用", if (a.enabled) KbTone.Success else KbTone.Neutral)
                                }
                                Text(
                                    fmtAdminTime(a.createdAt),
                                    modifier = Modifier.weight(1.2f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(Modifier.weight(1.8f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AdminButton(if (a.pinned) "取消置顶" else "置顶", enabled = !busy) {
                                        scope.launch {
                                            try { api.toggleAnnouncementPin(session.token, a.id); tick++ } catch (e: Exception) { e.rethrowCancel(); toast = e.message ?: "失败" }
                                        }
                                    }
                                    AdminButton(if (a.enabled) "停用" else "启用", danger = a.enabled, enabled = !busy) {
                                        scope.launch {
                                            try { api.toggleAnnouncementEnabled(session.token, a.id); tick++ } catch (e: Exception) { e.rethrowCancel(); toast = e.message ?: "失败" }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = KbBorder)
            KbPager(
                total = total,
                page = page,
                size = size,
                onPage = { page = it },
                onSize = { size = it; page = 0 },
            )
        }
    }
    AdminToast(toast)
}

// ---------------- 违禁词 ----------------

@Composable
internal fun BannedWordsTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var libs by remember { mutableStateOf<List<BannedLibItem>>(emptyList()) }
    var libId by remember { mutableStateOf<Long?>(null) }
    var words by remember { mutableStateOf<List<BannedWordItem>>(emptyList()) }
    var q by remember { mutableStateOf("") }
    var newLib by remember { mutableStateOf("") }
    var newWords by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<Long?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }

    // 切换服务器/账号：词库/违禁词与「待确认删除」都属于上一个会话，清掉再拉
    LaunchedEffect(session.server, session.token) {
        libs = emptyList()
        libId = null
        words = emptyList()
        confirming = null
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            libs = api.bannedLibraries(session.token)
            if (libId == null || libs.none { it.id == libId }) libId = libs.firstOrNull()?.id
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }
    LaunchedEffect(session.server, session.token, libId, tick) {
        val id = libId ?: run { words = emptyList(); return@LaunchedEffect }
        words = runCatching { api.bannedWords(session.token, id) }.getOrDefault(emptyList())
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2400); toast = null } }

    val shown = remember(words, q) {
        val kw = q.trim()
        if (kw.isEmpty()) words else words.filter { it.word.contains(kw, ignoreCase = true) }
    }

    Row(Modifier.fillMaxSize().background(KbBg)) {
        // 左：词库
        Column(Modifier.width(216.dp).fillMaxHeight().background(AdminRailBg)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("词库 (${libs.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { tick++ }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("刷新", fontSize = 11.sp)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = newLib,
                    onValueChange = { newLib = it },
                    placeholder = { Text("新词库名称", fontSize = 11.sp, color = KbTextSub) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                )
                Spacer(Modifier.width(6.dp))
                AdminButton("新建", primary = true, enabled = !busy) {
                    val n = newLib.trim()
                    if (n.isEmpty()) { toast = "请填写词库名称"; return@AdminButton }
                    scope.launch {
                        busy = true
                        try {
                            api.createBannedLibrary(session.token, n, "")
                            newLib = ""
                            toast = "已新建词库"
                            tick++
                        } catch (e: Exception) {
                            e.rethrowCancel()
                            toast = e.message ?: "新建失败"
                        } finally { busy = false }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = KbBorder)
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList()
                    err != null -> AdminError(err ?: "", { tick++ })
                    libs.isEmpty() -> AdminHint("还没有词库")
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        items(libs, key = { it.id }) { l ->
                            val sel = l.id == libId
                            val interaction = remember { MutableInteractionSource() }
                            val hovered by interaction.collectIsHoveredAsState()
                            val rowBg = when {
                                sel -> KbPrimary.copy(alpha = 0.09f)
                                hovered -> Color(0xFFF1F5F9)
                                else -> Color.Transparent
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(rowBg)
                                    .hoverable(interaction)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { libId = l.id }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .width(2.5.dp)
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(if (sel) KbPrimary else Color.Transparent)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            l.name.ifBlank { "未命名" },
                                            fontSize = 12.5.sp,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                            color = when {
                                                sel -> KbPrimary
                                                l.enabled -> KbTextMain
                                                else -> Color(0xFF9CA3AF)
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (l.builtin) {
                                            Spacer(Modifier.width(6.dp))
                                            AdminChip("内置", Color(0xFFF1F5F9), KbTextSub)
                                        }
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        if (l.enabled) "已启用" else "已停用",
                                        fontSize = 10.sp,
                                        color = if (l.enabled) Color(0xFF047857) else KbTextSub,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))

        // 右：词条
        Column(Modifier.weight(1f).fillMaxHeight().background(KbBg)) {
            val lib = libs.firstOrNull { it.id == libId }
            AdminHeader(
                title = "词条",
                subtitle = "${shown.size} / ${words.size}" + (lib?.let { " · ${it.name}" } ?: ""),
                onRefresh = { tick++ },
                actions = {
                    if (lib != null) {
                        AdminButton(if (lib.enabled) "停用此库" else "启用此库", danger = lib.enabled, enabled = !busy) {
                            scope.launch {
                                busy = true
                                try {
                                    api.setBannedLibraryEnabled(session.token, lib.id, !lib.enabled)
                                    toast = if (!lib.enabled) "已启用 ${lib.name}" else "已停用 ${lib.name}"
                                    tick++
                                } catch (e: Exception) {
                                    e.rethrowCancel()
                                    toast = e.message ?: "操作失败"
                                } finally { busy = false }
                            }
                        }
                    }
                },
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SearchBox(q, { q = it }, Modifier.weight(1f), "搜索词条")
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newWords,
                        onValueChange = { newWords = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("新增词条（多个用逗号 / 换行分隔）", fontSize = 11.5.sp, color = KbTextSub) },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = KbPrimary, unfocusedBorderColor = KbBorder),
                    )
                    Spacer(Modifier.width(8.dp))
                    AdminButton("添加词条", primary = true, enabled = !busy && libId != null) {
                        val id = libId ?: return@AdminButton
                        val list = newWords.split(Regex("[,，、;；\\n\\r]+")).map { it.trim() }.filter { it.isNotEmpty() }
                        if (list.isEmpty()) { toast = "请输入词条"; return@AdminButton }
                        scope.launch {
                            busy = true
                            try {
                                api.addBannedWords(session.token, id, list)
                                newWords = ""
                                toast = "已添加 ${list.size} 个词条"
                                tick++
                            } catch (e: Exception) {
                                e.rethrowCancel()
                                toast = e.message ?: "添加失败"
                            } finally { busy = false }
                        }
                    }
                }
            }
            HorizontalDivider(color = KbBorder)
            // 词条一次取一页 100 条并在本地筛选，这里再切页显示，避免长列表滚不完
            var page by remember(shown) { mutableStateOf(0) }
            val pageSize = 40
            val pageWords = remember(shown, page) { shown.drop(page * pageSize).take(pageSize) }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
            ) {
                KbTableHead(listOf("词条" to 4f, "操作" to 1f))
                Box(Modifier.weight(1f)) {
                    when {
                        libId == null -> AdminHint("先在左侧选择词库")
                        shown.isEmpty() -> AdminHint(if (q.isNotBlank()) "没有匹配的词条" else "这个词库还没有词条")
                        else -> LazyColumn(Modifier.fillMaxSize()) {
                            items(pageWords, key = { it.id }) { w ->
                                KbTableRow(vertical = 7) {
                                    Text(
                                        w.word,
                                        fontSize = 12.5.sp,
                                        color = KbTextMain,
                                        modifier = Modifier.weight(4f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (confirming == w.id) {
                                            AdminButton("确认删除", danger = true, enabled = !busy) {
                                                scope.launch {
                                                    busy = true
                                                    try {
                                                        api.deleteBannedWord(session.token, w.id)
                                                        confirming = null
                                                        toast = "已删除"
                                                        tick++
                                                    } catch (e: Exception) {
                                                        e.rethrowCancel()
                                                        toast = e.message ?: "删除失败"
                                                    } finally { busy = false }
                                                }
                                            }
                                            AdminButton("取消", enabled = !busy) { confirming = null }
                                        } else {
                                            AdminButton("删除", danger = true, enabled = !busy) { confirming = w.id }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (shown.isNotEmpty()) {
                    HorizontalDivider(color = KbBorder)
                    KbPager(total = shown.size.toLong(), page = page, size = pageSize, onPage = { page = it })
                }
            }
        }
    }
    AdminToast(toast)
}

// ---------------- 孤儿附件 ----------------

@Composable
internal fun OrphanFilesTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<OrphanFileItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var confirming by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    // 切换服务器/账号：清掉旧列表与「待确认删除」的文件地址，避免删到新账号的同名文件
    LaunchedEffect(session.server, session.token) {
        files = emptyList()
        confirming = null
    }

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            files = api.orphanFiles(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2400); toast = null } }

    val totalBytes = remember(files) { files.sumOf { it.size ?: 0L } }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            "孤儿附件",
            if (totalBytes > 0) "共 ${files.size} 个 · 约 ${fmtAdminSize(totalBytes)}" else "共 ${files.size} 个",
            onRefresh = { tick++ },
        )
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFFFFFBEB))
                .border(1.dp, Color(0xFFFDE68A), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                "仅列出正文与头像均未引用的上传文件；删除不可恢复，请逐个二次确认。",
                fontSize = 11.5.sp,
                color = Color(0xFFB45309),
            )
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
        ) {
            KbTableHead(listOf("文件" to 4f, "大小" to 1f, "操作" to 1.2f))
            Box(Modifier.weight(1f)) {
                when {
                    loading -> KbSkeletonList()
                    err != null -> AdminError(err ?: "", { tick++ })
                    files.isEmpty() -> AdminHint("没有孤儿附件")
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(files, key = { it.url }) { f ->
                            KbTableRow {
                                Column(Modifier.weight(4f)) {
                                    Text(
                                        f.url.substringAfterLast('/'),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = KbTextMain,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        f.url,
                                        fontSize = 10.sp,
                                        color = KbTextSub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    fmtAdminSize(f.size),
                                    modifier = Modifier.weight(1f),
                                    fontSize = 11.sp,
                                    color = KbTextSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(Modifier.weight(1.2f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (confirming == f.url) {
                                        AdminButton("确认删除", danger = true, enabled = !busy) {
                                            scope.launch {
                                                busy = true
                                                try {
                                                    api.deleteOrphanFile(session.token, f.url)
                                                    files = files.filterNot { it.url == f.url }
                                                    confirming = null
                                                    toast = "已删除"
                                                } catch (e: Exception) {
                                                    e.rethrowCancel()
                                                    toast = e.message ?: "删除失败"
                                                } finally { busy = false }
                                            }
                                        }
                                        AdminButton("取消", enabled = !busy) { confirming = null }
                                    } else {
                                        AdminButton("删除", danger = true, enabled = !busy) { confirming = f.url }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    AdminToast(toast)
}

private fun fmtAdminSize(bytes: Long?): String {
    if (bytes == null || bytes <= 0) return ""
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)
    }
}
