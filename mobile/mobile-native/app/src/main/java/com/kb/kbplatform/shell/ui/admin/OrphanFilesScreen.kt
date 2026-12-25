/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbImageLightbox
import com.kb.kbplatform.shell.ui.common.LightboxImage
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.kbItemEnter
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 孤儿附件清理（ADMIN_VIEW 可看，**仅完全管理员可删**）。
 *
 * “孤儿”= 上传目录里存在、但没被任何文档正文 / 用户头像（含待审）/「我的文件」在册记录引用的文件。
 * 后端全量扫描后服务端分页；这里只做浏览 + 按类型/关键字过滤 + 单删。
 *
 * 安全考虑：删除不可逆且涉及磁盘文件，按钮仅 `role == ADMIN` 可见（后端 requireAdmin 亦只认管理员），
 * ADMIN_VIEW 只读用户进来只能看不能删，避免误删他人附件。
 */
/** 逐行渲染都会用到：必须只编译一次，别在组合里 new Regex */
private val IMG_RE = Regex("\\.(png|jpe?g|gif|webp|bmp|svg)(\\?|$)")
private val AUDIO_RE = Regex("\\.(mp3|wav|ogg|webm|m4a|flac|aac)$")

@Composable
fun AdminOrphanFilesScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val info by TokenStore.info.collectAsState()
    val isAdmin = info?.optString("role") == "ADMIN"

    var kind by remember { mutableStateOf("all") }
    var keyword by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(1) }
    val size = 20
    var resp by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var delTarget by remember { mutableStateOf<JSONObject?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }

    fun load() {
        loading = true
        error = ""
        scope.launch {
            try {
                resp = KbApi.adminOrphanFiles(page, size, kind, keyword.trim())
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(kind, page) { load() }

    val items = resp?.optJSONArray("content")?.objects().orEmpty()
    val imageGallery = remember(items) {
        val imgs = ArrayList<LightboxImage>()
        val idxByUrl = HashMap<String, Int>()
        items.forEach { f ->
            val u = f.optString("url")
            if (u.isNotBlank() && IMG_RE.containsMatchIn(u.lowercase())) {
                val full = if (u.startsWith("http")) u else AppConfig.effectiveBaseUrl + u
                idxByUrl[u] = imgs.size
                imgs.add(LightboxImage(url = full, caption = u.substringAfterLast('/').ifBlank { u }))
            }
        }
        imgs to idxByUrl
    }
    val total = resp?.optInt("total", 0) ?: 0
    val imgCount = resp?.optInt("imageCount", 0) ?: 0
    val audioCount = resp?.optInt("audioCount", 0) ?: 0
    val otherCount = resp?.optInt("otherCount", 0) ?: 0
    val pages = if (total <= size) 1 else (total + size - 1) / size

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(title = "孤儿附件", onBack = onBack)
        // 顶部筛选与搜索条与下方列表保持 720dp 居中限宽，避免平板横屏上通栏、下居中
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .align(Alignment.CenterHorizontally)
        ) {
            if (msg.isNotEmpty()) {
                Text(msg, fontSize = 12.sp,
                    color = if (msg.startsWith("已")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
            }
            // 统计条
            Text(
                "图片 $imgCount · 音频 $audioCount · 其它 $otherCount · 当前筛选 $total 个",
                fontSize = 11.5.sp, color = KbTextDim,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
            // 类型筛选
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("all" to "全部", "image" to "图片", "audio" to "音频", "other" to "其它").forEach { (k, label) ->
                    KbChip(text = label, selected = kind == k, onClick = { kind = k; page = 1 })
                }
            }
            // 关键字 + 搜索（支持软键盘回车直搜与一键清空）
            val triggerSearch = { if (page != 1) page = 1 else load() }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    singleLine = true,
                    placeholder = { Text("按路径关键字过滤", fontSize = 12.sp) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { triggerSearch() }),
                    trailingIcon = if (keyword.isNotEmpty()) {
                        {
                            TextButton(onClick = { keyword = ""; triggerSearch() }) { Text("清空", fontSize = 11.sp) }
                        }
                    } else null,
                    modifier = Modifier.weight(1f)
                )
                // page 变化本身就会触发 LaunchedEffect(kind, page) → load()；
                // 再手动 load() 会为同一页并发发两次请求（第一页时 page 不变，才需要手动触发）
                TextButton(onClick = triggerSearch) { Text("搜索", fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(4.dp))
        when {
            loading -> KbSkeletonPage(count = 6)
            error.isNotEmpty() -> CenterHint(error)
            items.isEmpty() -> CenterHint("没有孤儿附件，存储很干净 🎉")
            else -> LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(items, key = { i, f -> f.optString("url", "o-$i") }) { i, f ->
                    val url = f.optString("url")
                    val fileSize = f.optLong("size", 0L)
                    KbCard(
                        modifier = Modifier.kbItemEnter(i),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val imgIdx = imageGallery.second[url]
                            FileThumb(
                                url = url,
                                onClick = if (imgIdx != null) ({ previewIndex = imgIdx }) else null,
                            )
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(
                                    url.substringAfterLast('/').ifBlank { url },
                                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(
                                        fmtSize(fileSize),
                                        kindLabel(url),
                                        url.takeIf { it.isNotBlank() }?.let { s ->
                                            s.substringBeforeLast('/', "").ifBlank { "/" }
                                        }
                                    ).joinToString(" · "),
                                    fontSize = 11.sp, color = KbTextDim,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isAdmin) {
                                TextButton(onClick = { delTarget = f }) {
                                    Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
        // 分页
        if (!loading && error.isEmpty() && pages > 1) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { if (page > 1) page-- }, enabled = page > 1) { Text("‹ 上一页", fontSize = 12.sp) }
                Text("  $page / $pages  ", fontSize = 12.sp, color = KbTextDim)
                TextButton(onClick = { if (page < pages) page++ }, enabled = page < pages) { Text("下一页 ›", fontSize = 12.sp) }
            }
        }
    }

    delTarget?.let { f ->
        val url = f.optString("url")
        AlertDialog(
            onDismissRequest = { if (!deleting) delTarget = null },
            title = { Text("删除该附件？") },
            text = {
                Text("将永久删除磁盘文件：\n${url.substringAfterLast('/').ifBlank { url }}\n\n删除后不可恢复，且引用它的文档会裂图（正常不应被引用，请确认）。", fontSize = 13.sp)
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        if (deleting) return@TextButton
                        deleting = true
                        // 先不关弹窗：关掉后「删除中…」永远没机会渲染，请求在途也看不出状态；
                        // 成功/失败后再关
                        scope.launch {
                            try {
                                KbApi.adminDeleteOrphanFile(url)
                                msg = "已删除附件"
                                delTarget = null
                                // 当前页删空则回退一页
                                if (items.size == 1 && page > 1) page-- else load()
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                msg = "删除失败：" + (e.message ?: "")
                            } finally {
                                deleting = false
                                delTarget = null
                            }
                        }
                    }
                ) { Text(if (deleting) "删除中…" else "删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { delTarget = null }) { Text("取消") } }
        )
    }

    previewIndex?.let { idx ->
        KbImageLightbox(
            images = imageGallery.first,
            initialIndex = idx,
            onDismiss = { previewIndex = null },
        )
    }
}

@Composable
private fun FileThumb(url: String, onClick: (() -> Unit)? = null) {
    val lower = url.lowercase()
    val isImage = IMG_RE.containsMatchIn(lower)
    val full = if (url.startsWith("http")) url else AppConfig.effectiveBaseUrl + url
    Box(
        Modifier
            .size(46.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(KbTextDim.copy(alpha = 0.1f))
            .then(if (isImage && onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (isImage) {
            coil.compose.AsyncImage(
                model = full,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(if (kindLabel(url) == "音频") "🎵" else "📄", fontSize = 20.sp)
        }
    }
}

private fun kindLabel(url: String): String {
    val u = url.lowercase()
    return when {
        IMG_RE.containsMatchIn(u) -> "图片"
        AUDIO_RE.containsMatchIn(u) -> "音频"
        else -> "其它"
    }
}

private fun fmtSize(bytes: Long): String = when {
    bytes <= 0 -> "—"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}
