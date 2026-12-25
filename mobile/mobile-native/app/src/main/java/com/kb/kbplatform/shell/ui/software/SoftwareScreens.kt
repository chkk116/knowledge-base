/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.software

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.input.ImeAction
import com.kb.kbplatform.shell.ui.theme.KbToneKind
import com.kb.kbplatform.shell.ui.theme.kbIconGradient
import com.kb.kbplatform.shell.ui.theme.kbTone
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.SoftwareInstaller
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbButton
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbWarn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

private fun iconUrl(u: String?): String? =
    if (u.isNullOrBlank()) null else if (u.startsWith("http")) u else AppConfig.effectiveBaseUrl + u

private fun fmtSize(n: Long): String = when {
    n <= 0 -> "—"
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format(java.util.Locale.US, "%.0f KB", n / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB", n / 1024.0 / 1024.0)
}

private fun platformLabel(p: String) = when (p.uppercase()) {
    "ANDROID" -> "Android"
    "WINDOWS" -> "Windows"
    else -> "其它"
}

private fun platformToneKind(p: String): KbToneKind = when (p.uppercase()) {
    "ANDROID" -> KbToneKind.Green
    "WINDOWS" -> KbToneKind.Blue
    else -> KbToneKind.Purple
}

@Composable
private fun SoftIcon(url: String?, name: String, platform: String = "", size: Int = 46) {
    val full = iconUrl(url)
    val grad = kbIconGradient(platformToneKind(platform))
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size / 4).dp))
            .background(Brush.linearGradient(grad)),
        contentAlignment = Alignment.Center
    ) {
        if (full != null) {
            coil.compose.AsyncImage(model = full, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(name.take(1).ifBlank { "?" }, fontSize = (size / 2.3).sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

/** 用户端：软件库列表（分类/平台/搜索） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoftwareStoreScreen(onBack: () -> Unit, openDetail: (Long, String) -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var allCategories by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }

    var loadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun load(userRefresh: Boolean = false) {
        if (userRefresh) refreshing = true else loading = true
        error = ""
        loadJob?.cancel()   // 快速连点筛选时，旧请求一律取消，慢响应不得覆盖新查询
        loadJob = scope.launch {
            try {
                val list = KbApi.softwareList(category.ifBlank { null }, platform.ifBlank { null }, keyword.trim()).objects()
                items = list
                // 保留全量分类集合：选中某个分类后不再把其它分类胶囊刷没
                val found = list.mapNotNull { it.str("category").takeIf(String::isNotBlank) }.distinct()
                if (category.isBlank() && platform.isBlank() && keyword.isBlank()) {
                    allCategories = found
                } else if (found.isNotEmpty()) {
                    allCategories = (allCategories + found).distinct()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (items.isEmpty() || !userRefresh) error = e.message ?: "加载失败"
            } finally {
                loading = false
                refreshing = false
            }
        }
    }
    LaunchedEffect(Unit) { load(userRefresh = false) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "软件库", onBack = onBack)
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .align(Alignment.CenterHorizontally)
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                placeholder = { Text("搜索软件名称或简介", fontSize = 13.sp) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { load() }),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (keyword.isNotEmpty()) {
                            TextButton(onClick = { keyword = ""; load() }) { Text("清空", fontSize = 12.sp) }
                        }
                        TextButton(onClick = { load() }) { Text("搜索", fontSize = 13.sp) }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KbChip("全部平台", selected = platform == "", onClick = { platform = ""; load() })
                KbChip("Android", selected = platform == "ANDROID", onClick = { platform = "ANDROID"; load() })
                KbChip("Windows", selected = platform == "WINDOWS", onClick = { platform = "WINDOWS"; load() })
                KbChip("其它", selected = platform == "OTHER", onClick = { platform = "OTHER"; load() })
            }
            if (allCategories.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KbChip("全部分类", selected = category == "", onClick = { category = ""; load() })
                    allCategories.forEach { c ->
                        KbChip(c, selected = category == c, onClick = { category = c; load() })
                    }
                }
            }
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { load(userRefresh = true) },
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
        when {
            loading -> Column(Modifier.fillMaxSize()) { KbSkeletonPage(count = 5) }
            error.isNotEmpty() -> KbError("软件库加载失败：$error", onRetry = { load(userRefresh = false) })
            items.isEmpty() -> CenterHint(if (keyword.isNotBlank() || platform.isNotBlank() || category.isNotBlank()) "没有符合条件的软件" else "暂无上架软件")
            else -> LazyColumn(
                Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(items, key = { i, s -> s.optLong("id", -1L).let { if (it == -1L) "s-$i" else it } }) { i, s ->
                    val plat = s.str("platform")
                    val pTone = kbTone(platformToneKind(plat))
                    KbCard(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.kbItemEnter(i),
                        onClick = { openDetail(s.optLong("id", 0), s.str("name")) }
                    ) {
                        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                            SoftIcon(s.str("iconUrl"), s.str("name"), plat)
                            Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(s.str("name"), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                                    Text(
                                        platformLabel(plat),
                                        fontSize = 10.sp, fontWeight = FontWeight.Medium, color = pTone.fg,
                                        modifier = Modifier
                                            .background(pTone.bg, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    listOfNotNull(
                                        s.str("versionName").takeIf { it.isNotBlank() }?.let { "v$it" },
                                        fmtSize(s.optLong("fileSize", 0)),
                                        "下载 ${s.optLong("downloadCount", 0)}"
                                    ).joinToString(" · "),
                                    fontSize = 11.sp, color = KbTextDim
                                )
                                Text(s.str("summary").ifBlank { "暂无简介" }, fontSize = 12.sp, color = KbTextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("›", fontSize = 18.sp, color = KbTextDim)
                        }
                    }
                }
            }
        }
        }
    }
}

/** 用户端：软件详情 + 下载安装 */
@Composable
fun SoftwareDetailScreen(id: Long, titleHint: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var d by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var tip by remember { mutableStateOf("") }
    // 已下载到本地的安装包：授权「安装未知应用」回来后直接装它，不再重下一遍大包
    var localPkg by remember { mutableStateOf<java.io.File?>(null) }

    LaunchedEffect(id) {
        try {
            d = KbApi.softwareDetail(id)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun startDownload() {
        val item = d ?: return
        if (downloading) return
        downloading = true
        progress = 0
        tip = ""
        val fileUrl = item.str("fileUrl")
        val fileName = fileUrl.substringAfterLast('/').ifBlank { item.str("name") + ".bin" }
        scope.launch {
            try {
                val f = localPkg?.takeIf { it.exists() }
                    ?: SoftwareInstaller.download(ctx, id, fileName) { progress = it }.also { localPkg = it }
                when (SoftwareInstaller.install(ctx, f)) {
                    SoftwareInstaller.Result.STARTED -> tip = "已开始安装"
                    SoftwareInstaller.Result.OPENED -> tip = "已打开安装包"
                    SoftwareInstaller.Result.NEED_PERMISSION -> tip = "请允许「安装未知应用」后重试"
                    SoftwareInstaller.Result.FAILED -> tip = "打开安装包失败"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                tip = e.message ?: "下载失败"
            } finally {
                downloading = false
            }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = d?.str("name")?.ifBlank { titleHint } ?: titleHint, onBack = onBack)
        when {
            loading -> KbSkeletonPage(count = 4)
            error.isNotEmpty() -> CenterHint(error)
            d == null -> CenterHint("软件不存在或已下架")
            else -> {
                val item = d!!   // 上一分支已挡住 null
                SelectionContainer {
                    Column(Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DisableSelection {
                                SoftIcon(item.str("iconUrl"), item.str("name"), item.str("platform"), 64)
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(item.str("name"), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    listOfNotNull(platformLabel(item.str("platform")), item.str("versionName").takeIf { it.isNotBlank() }?.let { "v$it" }, fmtSize(item.optLong("fileSize", 0))).joinToString(" · "),
                                    fontSize = 12.sp, color = KbTextDim
                                )
                                Text("下载 ${item.optLong("downloadCount", 0)}" + (item.str("publisher").takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), fontSize = 11.5.sp, color = KbTextDim)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(item.str("summary").ifBlank { "暂无简介" }, fontSize = 13.5.sp)
                        Spacer(Modifier.height(10.dp))
                        DisableSelection {
                            KbButton(
                                text = if (downloading) "下载中 $progress%" else if (item.str("platform").equals("ANDROID", true)) "下载并安装" else "下载",
                                enabled = !downloading,
                                onClick = { startDownload() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (downloading) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                        if (tip.isNotEmpty()) {
                            Text(tip, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                        }
                        val desc = item.str("description")
                        if (desc.isNotBlank()) {
                            Spacer(Modifier.height(18.dp))
                            Text("软件说明", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text(stripHtml(desc), fontSize = 13.sp, lineHeight = 20.sp)
                        }
                    }
                }
            }
        }
    }
}

private val HTML_TAG_RE = Regex("<[^>]+>")

private fun stripHtml(s: String): String =
    s.replace(HTML_TAG_RE, " ")
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&amp;", "&")   // &amp; 放最后：先解它会把 &amp;lt; 误解成 <
        .trim()

// ============================ 管理端 ============================

@Composable
fun AdminSoftwareScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<JSONObject?>(null) }

    var loadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun load(p: Int = page) {
        loading = true
        error = ""
        loadJob?.cancel()
        loadJob = scope.launch {
            try {
                val r = KbApi.adminSoftwarePage(p, 20, keyword.trim())
                rows = r.optJSONArray("content")?.objects().orEmpty()
                total = r.optInt("totalElements", rows.size)
                page = p
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(Unit) { load(0) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "软件库管理", onBack = onBack, actions = {
            TextButton(onClick = { editing = null; showForm = true }) { Text("上传", fontSize = 13.sp) }
        })
        OutlinedTextField(
            value = keyword, onValueChange = { keyword = it }, singleLine = true,
            placeholder = { Text("搜索名称 / 简介", fontSize = 13.sp) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { load(0) }),
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (keyword.isNotEmpty()) TextButton(onClick = { keyword = ""; load(0) }) { Text("清空", fontSize = 12.sp) }
                    TextButton(onClick = { load(0) }) { Text("搜索", fontSize = 13.sp) }
                }
            },
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = KbGreen, modifier = Modifier.padding(horizontal = 16.dp))
        when {
            loading -> KbSkeletonPage(count = 5)
            error.isNotEmpty() -> CenterHint(error)
            rows.isEmpty() -> CenterHint("还没有软件，点右上「上传」添加")
            else -> LazyColumn(
                Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(rows, key = { i, s -> s.optLong("id", -1L).let { if (it == -1L) "as-$i" else it } }) { i, s ->
                    val sid = s.optLong("id", 0)
                    KbCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.kbItemEnter(i)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            SoftIcon(s.str("iconUrl"), s.str("name"), s.str("platform"), 40)
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(s.str("name"), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(platformLabel(s.str("platform")), s.str("versionName").takeIf { it.isNotBlank() }?.let { "v$it" }, fmtSize(s.optLong("fileSize", 0)), if (s.optBoolean("enabled", true)) "已上架" else "已下架").joinToString(" · "),
                                    fontSize = 11.sp, color = if (s.optBoolean("enabled", true)) KbGreen else KbTextDim
                                )
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    // 原来 runCatching 静默吞失败：网络错/无权限时界面毫无变化，以为已下架
                                    try {
                                        KbApi.adminToggleSoftware(sid, !s.optBoolean("enabled", true))
                                        msg = if (s.optBoolean("enabled", true)) "已下架" else "已上架"
                                        load(page)
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (e: Exception) { msg = "操作失败：" + (e.message ?: "") }
                                }
                            }) { Text(if (s.optBoolean("enabled", true)) "下架" else "上架", fontSize = 12.sp) }
                            TextButton(onClick = { editing = s; showForm = true }) { Text("编辑", fontSize = 12.sp) }
                            TextButton(onClick = { deleteTarget = s }) { Text("删除", fontSize = 12.sp, color = KbRed) }
                        }
                    }
                }
            }
        }
        if (!loading && error.isEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                if (page > 0) TextButton(onClick = { load(page - 1) }) { Text("上一页") }
                Text("共 $total 个 · 第 ${page + 1} 页", fontSize = 12.sp, color = KbTextDim, modifier = Modifier.padding(vertical = 12.dp))
                if ((page + 1) * 20 < total) TextButton(onClick = { load(page + 1) }) { Text("下一页") }
            }
        }
    }

    if (showForm) {
        SoftwareFormDialog(ctx, editing, onDismiss = { showForm = false }, onSaved = { msg = "已保存"; showForm = false; load(0) })
    }
    deleteTarget?.let { s ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除软件？") },
            text = { Text("将删除「${s.str("name")}」的条目（不会删除已上传文件）。", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    val sid = s.optLong("id", 0)
                    deleteTarget = null
                    scope.launch {
                        try {
                            KbApi.adminDeleteSoftware(sid)
                            msg = "已删除"
                            // 删掉本页最后一条且不在第一页：回退一页，别停在一页空表
                            load(if (rows.size == 1 && page > 0) page - 1 else page)
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { msg = "删除失败：" + (e.message ?: "") }
                    }
                }) { Text("删除", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun SoftwareFormDialog(
    ctx: Context,
    existing: JSONObject?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.str("name").orEmpty()) }
    var summary by remember { mutableStateOf(existing?.str("summary").orEmpty()) }
    var description by remember { mutableStateOf(existing?.str("description").orEmpty()) }
    var category by remember { mutableStateOf(existing?.str("category")?.ifBlank { "常用工具" } ?: "常用工具") }
    var platform by remember { mutableStateOf(existing?.str("platform")?.ifBlank { "ANDROID" } ?: "ANDROID") }
    var version by remember { mutableStateOf(existing?.str("versionName").orEmpty()) }
    var sort by remember { mutableStateOf((existing?.optInt("sortOrder", 0) ?: 0).toString()) }
    var enabled by remember { mutableStateOf(existing?.optBoolean("enabled", true) ?: true) }
    var fileUrl by remember { mutableStateOf(existing?.str("fileUrl").orEmpty()) }
    var fileSize by remember { mutableStateOf(existing?.optLong("fileSize", 0) ?: 0L) }
    var iconUrl by remember { mutableStateOf(existing?.str("iconUrl").orEmpty()) }
    var uploading by remember { mutableStateOf(false) }
    var tip by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    /** 取系统文件选择器里的真实文件名（copyToCache 出来的临时名恒为 sw_upload_<时间戳>） */
    fun displayNameOf(uri: Uri): String {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    }

    fun copyToCache(uri: Uri, fileName: String): File {
        val safe = fileName.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").ifBlank { "sw_upload_${System.currentTimeMillis()}" }
        val f = File(ctx.cacheDir, safe)
        ctx.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            ?: error("无法读取所选文件")
        return f
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            uploading = true
            tip = ""
            scope.launch {
                val realName = displayNameOf(uri)
                var tmp: File? = null
                try {
                    val f = copyToCache(uri, realName); tmp = f
                    fileSize = f.length()
                    // 安装包走软件库专用上传（/api/files 只收图片/音视频/PDF，apk/exe 会 400）
                    val resp = KbApi.adminSoftwareUpload(f, ctx.contentResolver.getType(uri) ?: "application/octet-stream")
                    val u = resp.optString("url").ifBlank { resp.optJSONObject("data")?.optString("url").orEmpty() }
                    if (u.isBlank()) error("上传未返回地址")
                    fileUrl = u
                    if (name.isBlank()) name = realName.substringBeforeLast('.')
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    tip = "上传失败：" + (e.message ?: "")
                } finally {
                    uploading = false
                    tmp?.delete()   // 传完即删临时副本，别让 cacheDir 无限涨
                }
            }
        }
    }
    val pickIcon = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            uploading = true
            scope.launch {
                var tmp: File? = null
                try {
                    val f = copyToCache(uri, "icon_" + displayNameOf(uri)); tmp = f
                    val resp = KbApi.uploadFile(f, ctx.contentResolver.getType(uri) ?: "image/*")
                    iconUrl = resp.optString("url").ifBlank { resp.optJSONObject("data")?.optString("url").orEmpty() }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    tip = "图标上传失败：" + (e.message ?: "")
                } finally {
                    uploading = false
                    tmp?.delete()
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (existing == null) "上传软件" else "编辑软件") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("名称", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(summary, { summary = it }, singleLine = true, label = { Text("简介", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ANDROID" to "Android", "WINDOWS" to "Windows", "OTHER" to "其它").forEach { (v, label) ->
                        val on = platform == v
                        Text(
                            label, fontSize = 12.sp, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                                .clickable { platform = v }.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(category, { category = it }, singleLine = true, label = { Text("分类", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    OutlinedTextField(version, { version = it }, singleLine = true, label = { Text("版本", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(sort, { sort = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("排序（大在前）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it }, label = { Text("说明 / 更新日志", fontSize = 11.sp) }, minLines = 3, modifier = Modifier.fillMaxWidth())
                Text(
                    if (fileUrl.isBlank()) "尚未上传安装包" else "安装包：" + fileUrl.substringAfterLast('/') + "（${fmtSize(fileSize)}）",
                    fontSize = 11.5.sp, color = if (fileUrl.isBlank()) KbWarn else KbGreen
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { pickFile.launch("*/*") }, enabled = !uploading) { Text(if (uploading) "上传中…" else "选择安装包", fontSize = 12.sp) }
                    TextButton(onClick = { pickIcon.launch("image/*") }, enabled = !uploading) { Text("选择图标", fontSize = 12.sp) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("上架", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                if (tip.isNotEmpty()) Text(tip, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = !saving && !uploading, onClick = {
                if (name.isBlank()) { tip = "请填名称"; return@Button }
                if (fileUrl.isBlank()) { tip = "请上传安装包"; return@Button }
                saving = true
                scope.launch {
                    try {
                        val body = JSONObject()
                            .put("name", name.trim()).put("summary", summary.trim()).put("description", description)
                            .put("category", category.trim().ifBlank { "常用工具" }).put("platform", platform)
                            .put("versionName", version.trim()).put("versionCode", 1)
                            .put("fileUrl", fileUrl).put("fileSize", fileSize)
                            .put("iconUrl", iconUrl).put("enabled", enabled)
                            .put("sortOrder", sort.toIntOrNull() ?: 0)
                        KbApi.adminSaveSoftware(existing?.optLong("id", 0), body)
                        onSaved()
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        tip = "保存失败：" + (e.message ?: "")
                    } finally {
                        saving = false
                    }
                }
            }) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
