/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.docs

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.ImageDecode
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 原生公开文章创作与编辑页（对标 Web 端 /write 与 /write/edit/:id）：
 * - 支持新建文章（articleId = 0）与编辑已有文章（articleId > 0）
 * - 支持分类选择/新建、标签填写、快捷排版工具栏（H1/H2/粗体/斜体/列表/引用/代码块/分割线/相册插图）
 * - 若旧文章包含表格/内嵌媒体等复杂 HTML，自动切换到「HTML 保真模式」防止误伤排版，也可随时手动切换
 * - 支持「存草稿」与「提交审核 / 直接发布」，以及未保存离开二次确认
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArticleEditScreen(
    articleId: Long = 0L,
    onBack: () -> Unit,
    onSaved: (Long, String) -> Unit = { _, _ -> onBack() },
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val isEdit = articleId > 0L
    val isAdmin = remember {
        TokenStore.info.value?.str("role") == "ADMIN" || TokenStore.hasPerm("POST_MANAGE")
    }

    var loading by remember { mutableStateOf(isEdit) }
    var saving by remember { mutableStateOf(false) }
    var uploadingImg by remember { mutableStateOf(false) }
    var tip by remember { mutableStateOf("") }
    var tipErr by remember { mutableStateOf(false) }

    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var bodyValue by remember { mutableStateOf(TextFieldValue("")) }
    var rawHtmlMode by remember { mutableStateOf(false) }
    var categories by remember { mutableStateOf<List<String>>(emptyList()) }

    var initSnapshot by remember { mutableStateOf("") }
    var confirmDiscard by remember { mutableStateOf(false) }

    fun currentSnap(): String = "$title|$category|$tags|${bodyValue.text}|$rawHtmlMode"
    val isDirty = !loading && currentSnap() != initSnapshot

    fun requestExit() {
        if (isDirty && !saving) confirmDiscard = true else onBack()
    }
    BackHandler(enabled = isDirty && !saving) { confirmDiscard = true }

    LaunchedEffect(articleId) {
        try {
            coroutineScope {
                val catsJob = async {
                    runCatching {
                        val arr = KbApi.docCategories()
                        val list = ArrayList<String>()
                        for (i in 0 until arr.length()) {
                            val s = arr.optString(i).trim()
                            if (s.isNotEmpty() && s != "null" && s !in list) list.add(s)
                        }
                        if (list.isEmpty()) {
                            KbApi.categories().objects().forEach { o ->
                                val n = o.optString("name").trim()
                                if (n.isNotEmpty() && n !in list) list.add(n)
                            }
                        }
                        list
                    }.getOrDefault(emptyList())
                }
                if (isEdit) {
                    val doc = KbApi.articleDetail(articleId)
                    title = doc.str("title")
                    category = doc.str("category")
                    tags = doc.str("tags")
                    val html = doc.str("content")
                    val complex = htmlHasComplexBlocks(html)
                    rawHtmlMode = complex
                    val initialText = if (complex) html else htmlToReadableMarkdown(html)
                    bodyValue = TextFieldValue(initialText)
                }
                categories = catsJob.await()
                initSnapshot = currentSnap()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tip = "加载文章失败：${e.message ?: "请返回重试"}"
            tipErr = true
        } finally {
            loading = false
        }
    }

    fun insertSnippet(prefix: String, suffix: String = "", placeholder: String = "") {
        val tf = bodyValue
        val text = tf.text
        val start = tf.selection.min.coerceIn(0, text.length)
        val end = tf.selection.max.coerceIn(0, text.length)
        val selected = if (end > start) text.substring(start, end) else placeholder
        val inserted = prefix + selected + suffix
        val newText = text.substring(0, start) + inserted + text.substring(end)
        val cursor = start + prefix.length + selected.length
        bodyValue = TextFieldValue(newText, TextRange(cursor))
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null || uploadingImg || saving) return@rememberLauncherForActivityResult
        uploadingImg = true
        tip = "正在上传插图…"
        tipErr = false
        scope.launch {
            var tmp: File? = null
            try {
                val f = withContext(Dispatchers.IO) {
                    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                        ImageDecode.decodeScaled(it, ctx.cacheDir, 1440)
                    } ?: throw IllegalStateException("无法读取所选图片")
                    val out = File(ctx.cacheDir, "art_img_${System.currentTimeMillis()}.jpg")
                    try {
                        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 86, it) }
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                    out
                }
                tmp = f
                val resp = KbApi.uploadFile(f, "image/jpeg")
                val url = resp.optJSONObject("data")?.optString("url").orEmpty()
                    .ifBlank { resp.optString("url").orEmpty() }
                if (url.isBlank()) throw IllegalStateException("未返回图片地址")
                if (rawHtmlMode) {
                    insertSnippet("\n<p><img src=\"$url\" alt=\"图片\" style=\"max-width:100%\" /></p>\n")
                } else {
                    insertSnippet("\n![图片]($url)\n")
                }
                tip = "插图已插入正文"
                tipErr = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tip = "插图上传失败：${e.message ?: "请重试"}"
                tipErr = true
            } finally {
                tmp?.let { runCatching { it.delete() } }
                uploadingImg = false
            }
        }
    }

    fun submit(asDraft: Boolean) {
        val t = title.trim()
        if (t.isEmpty()) {
            tip = "请先填写文章标题"
            tipErr = true
            return
        }
        val rawBody = bodyValue.text.trim()
        if (rawBody.isEmpty()) {
            tip = "请填写文章正文"
            tipErr = true
            return
        }
        if (saving || uploadingImg) return
        saving = true
        tip = ""
        val html = if (rawHtmlMode) rawBody else readableMarkdownToHtml(rawBody)
        scope.launch {
            try {
                val saved = if (isEdit) {
                    val updated = KbApi.updateArticle(
                        id = articleId,
                        title = t,
                        content = html,
                        category = category.trim(),
                        tags = tags.trim(),
                    )
                    if (!asDraft && updated.str("status") == "DRAFT") {
                        runCatching { KbApi.submitDocReview(articleId) }
                    }
                    updated
                } else {
                    KbApi.createArticle(
                        title = t,
                        content = html,
                        category = category.trim(),
                        tags = tags.trim(),
                        draft = asDraft,
                    )
                }
                val savedId = saved.optLong("id", articleId)
                initSnapshot = currentSnap()
                android.widget.Toast.makeText(
                    ctx,
                    when {
                        asDraft -> "已保存至草稿箱"
                        isAdmin -> "文章已发布"
                        else -> "已提交审核"
                    },
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
                onSaved(savedId, t)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tip = "保存失败：${e.message ?: "请稍后重试"}"
                tipErr = true
            } finally {
                saving = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .navigationBarsPadding()
            .imePadding()
    ) {
        TopBar(
            title = if (isEdit) "编辑文章" else "写文章",
            onBack = { requestExit() },
            actions = {
                TextButton(
                    enabled = !loading && !saving && !uploadingImg,
                    onClick = { submit(asDraft = true) },
                ) { Text("存草稿", fontSize = 13.sp) }
                TextButton(
                    enabled = !loading && !saving && !uploadingImg,
                    onClick = { submit(asDraft = false) },
                ) {
                    Text(
                        if (saving) "提交中…" else if (isAdmin && !isEdit) "发布" else if (isEdit) "保存" else "提交审核",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
        )

        if (loading) {
            KbLoading()
            return@Column
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tip.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (tipErr) cs.error.copy(alpha = 0.11f) else cs.primary.copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        tip,
                        fontSize = 12.5.sp,
                        color = if (tipErr) cs.error else cs.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    )
                }
            }

            // 标题与分类/标签卡片
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surface,
                border = BorderStroke(0.8.dp, cs.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { if (it.length <= 120) title = it },
                        label = { Text("文章标题（必填）") },
                        placeholder = { Text("清晰概括核心主题…") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = category,
                            onValueChange = { if (it.length <= 30) category = it },
                            label = { Text("分类") },
                            placeholder = { Text("如：技术分享") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(0.95f),
                        )
                        OutlinedTextField(
                            value = tags,
                            onValueChange = { if (it.length <= 80) tags = it },
                            label = { Text("标签（逗号分隔）") },
                            placeholder = { Text("如：架构,实战") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1.25f),
                        )
                    }

                    if (categories.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            categories.take(12).forEach { c ->
                                val on = category == c
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (on) cs.primary.copy(alpha = 0.13f) else cs.surfaceVariant,
                                    border = BorderStroke(0.8.dp, if (on) cs.primary.copy(alpha = 0.4f) else cs.outline),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { category = if (on) "" else c },
                                ) {
                                    Text(
                                        c,
                                        fontSize = 11.5.sp,
                                        color = if (on) cs.primary else cs.onSurfaceVariant,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 排版工具栏 + 正文编辑卡片
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surface,
                border = BorderStroke(0.8.dp, cs.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!rawHtmlMode) {
                            FmtToolBtn("H1") { insertSnippet("\n# ", "", "一级标题") }
                            FmtToolBtn("H2") { insertSnippet("\n## ", "", "二级标题") }
                            FmtToolBtn("B", bold = true) { insertSnippet("**", "**", "加粗文本") }
                            FmtToolBtn("I") { insertSnippet("*", "*", "斜体") }
                            FmtToolBtn("列表") { insertSnippet("\n- ", "", "列表项") }
                            FmtToolBtn("引用") { insertSnippet("\n> ", "", "引用内容") }
                            FmtToolBtn("代码") { insertSnippet("\n```\n", "\n```\n", "代码片段") }
                            FmtToolBtn("分割线") { insertSnippet("\n---\n") }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = cs.primary.copy(alpha = 0.11f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !uploadingImg && !saving) {
                                    pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (uploadingImg) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = cs.primary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                } else {
                                    Icon(Icons.Outlined.Image, contentDescription = null, tint = cs.primary, modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("插图", fontSize = 12.sp, color = cs.primary, fontWeight = FontWeight.Medium)
                            }
                        }
                        FmtToolBtn(if (rawHtmlMode) "切便捷编辑" else "HTML源码") {
                            val cur = bodyValue.text
                            val nextText = if (rawHtmlMode) htmlToReadableMarkdown(cur) else readableMarkdownToHtml(cur)
                            rawHtmlMode = !rawHtmlMode
                            bodyValue = TextFieldValue(nextText)
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = cs.outline)

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 300.dp)
                            .padding(14.dp),
                    ) {
                        if (bodyValue.text.isEmpty()) {
                            Text(
                                if (rawHtmlMode) "在此编辑 HTML 正文…"
                                else "输入正文内容，支持 Markdown 语法（# 标题、**加粗**、- 列表、> 引用、```代码块）及相册插入图片…",
                                fontSize = 14.sp,
                                lineHeight = 21.sp,
                                color = KbTextDim,
                            )
                        }
                        BasicTextField(
                            value = bodyValue,
                            onValueChange = { bodyValue = it },
                            textStyle = TextStyle(
                                fontSize = if (rawHtmlMode) 13.sp else 14.5.sp,
                                lineHeight = 22.sp,
                                color = cs.onSurface,
                                fontFamily = if (rawHtmlMode) FontFamily.Monospace else FontFamily.Default,
                            ),
                            cursorBrush = SolidColor(cs.primary),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 280.dp),
                        )
                    }
                }
            }

            // 底部双操作按钮
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { submit(asDraft = true) },
                    enabled = !saving && !uploadingImg,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存草稿", fontSize = 14.5.sp)
                }
                Button(
                    onClick = { submit(asDraft = false) },
                    enabled = !saving && !uploadingImg,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.weight(1.35f),
                ) {
                    Text(
                        if (saving) "正在提交…" else if (isAdmin && !isEdit) "立即发布" else if (isEdit) "保存修改" else "提交审核",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("放弃未保存内容？") },
            text = { Text("当前文章有尚未保存的修改，确定直接离开吗？") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; onBack() }) {
                    Text("放弃修改", color = KbRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("继续编辑") }
            },
        )
    }
}

@Composable
private fun FmtToolBtn(label: String, bold: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = cs.surfaceVariant,
        border = BorderStroke(0.6.dp, cs.outline),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            color = cs.onSurface,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
        )
    }
}

private fun htmlHasComplexBlocks(html: String): Boolean {
    if (html.isBlank()) return false
    val lower = html.lowercase()
    return "<table" in lower || "<video" in lower || "<iframe" in lower || "data-type=" in lower
}

private fun htmlToReadableMarkdown(html: String): String {
    if (html.isBlank()) return ""
    var s = html
    s = s.replace(Regex("<h1[^>]*>(.*?)</h1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) { "\n# ${stripInline(it.groupValues[1])}\n" }
    s = s.replace(Regex("<h2[^>]*>(.*?)</h2>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) { "\n## ${stripInline(it.groupValues[1])}\n" }
    s = s.replace(Regex("<h3[^>]*>(.*?)</h3>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) { "\n### ${stripInline(it.groupValues[1])}\n" }
    s = s.replace(Regex("<pre[^>]*><code[^>]*>(.*?)</code></pre>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) {
        "\n```\n${decodeEntities(it.groupValues[1]).trim()}\n```\n"
    }
    s = s.replace(Regex("<blockquote[^>]*>(.*?)</blockquote>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) {
        "\n> ${stripInline(it.groupValues[1]).trim()}\n"
    }
    s = s.replace(Regex("<img[^>]*src=[\"']([^\"']+)[\"'][^>]*/?>", RegexOption.IGNORE_CASE)) {
        "\n![图片](${it.groupValues[1]})\n"
    }
    s = s.replace(Regex("<li[^>]*>(.*?)</li>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) {
        "\n- ${stripInline(it.groupValues[1]).trim()}"
    }
    s = s.replace(Regex("<hr\\s*/?>", RegexOption.IGNORE_CASE), "\n---\n")
    s = s.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    s = s.replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n\n")
    s = s.replace(Regex("<(strong|b)[^>]*>(.*?)</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) { "**${it.groupValues[2]}**" }
    s = s.replace(Regex("<(em|i)[^>]*>(.*?)</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) { "*${it.groupValues[2]}*" }
    s = s.replace(Regex("<code[^>]*>(.*?)</code>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) { "`${decodeEntities(it.groupValues[1])}`" }
    s = s.replace(Regex("<[^>]+>"), "")
    return decodeEntities(s).replace(Regex("\n{3,}"), "\n\n").trim()
}

private fun stripInline(s: String): String = decodeEntities(s.replace(Regex("<[^>]+>"), ""))

private fun decodeEntities(s: String): String = s
    .replace("&nbsp;", " ")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&amp;", "&")

private fun escapeHtml(s: String): String = s
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

private fun formatInlineMd(raw: String): String {
    var s = escapeHtml(raw)
    s = s.replace(Regex("!\\[([^]]*)]\\(([^)]+)\\)")) {
        val alt = it.groupValues[1].ifBlank { "图片" }
        val url = it.groupValues[2]
        "<img src=\"$url\" alt=\"$alt\" style=\"max-width:100%\" />"
    }
    s = s.replace(Regex("\\[([^]]+)]\\((https?://[^)]+)\\)")) {
        "<a href=\"${it.groupValues[2]}\">${it.groupValues[1]}</a>"
    }
    s = s.replace(Regex("`([^`]+)`")) { "<code>${it.groupValues[1]}</code>" }
    s = s.replace(Regex("\\*\\*([^*]+)\\*\\*")) { "<strong>${it.groupValues[1]}</strong>" }
    s = s.replace(Regex("\\*([^*]+)\\*")) { "<em>${it.groupValues[1]}</em>" }
    return s
}

private fun readableMarkdownToHtml(md: String): String {
    val lines = md.replace("\r\n", "\n").split('\n')
    val sb = StringBuilder()
    var inCode = false
    val codeBuf = StringBuilder()
    var inList = false

    fun closeList() {
        if (inList) {
            sb.append("</ul>")
            inList = false
        }
    }

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            closeList()
            if (!inCode) {
                inCode = true
                codeBuf.setLength(0)
            } else {
                sb.append("<pre><code>").append(escapeHtml(codeBuf.toString().trimEnd())).append("</code></pre>")
                inCode = false
            }
            continue
        }
        if (inCode) {
            codeBuf.append(line).append('\n')
            continue
        }
        when {
            trimmed.isEmpty() -> closeList()
            trimmed == "---" || trimmed == "***" -> {
                closeList()
                sb.append("<hr />")
            }
            trimmed.startsWith("### ") -> {
                closeList()
                sb.append("<h3>").append(formatInlineMd(trimmed.removePrefix("### ").trim())).append("</h3>")
            }
            trimmed.startsWith("## ") -> {
                closeList()
                sb.append("<h2>").append(formatInlineMd(trimmed.removePrefix("## ").trim())).append("</h2>")
            }
            trimmed.startsWith("# ") -> {
                closeList()
                sb.append("<h1>").append(formatInlineMd(trimmed.removePrefix("# ").trim())).append("</h1>")
            }
            trimmed.startsWith("> ") -> {
                closeList()
                sb.append("<blockquote><p>").append(formatInlineMd(trimmed.removePrefix("> ").trim())).append("</p></blockquote>")
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                if (!inList) {
                    sb.append("<ul>")
                    inList = true
                }
                sb.append("<li>").append(formatInlineMd(trimmed.drop(2).trim())).append("</li>")
            }
            else -> {
                closeList()
                sb.append("<p>").append(formatInlineMd(line)).append("</p>")
            }
        }
    }
    closeList()
    if (inCode) {
        sb.append("<pre><code>").append(escapeHtml(codeBuf.toString().trimEnd())).append("</code></pre>")
    }
    return sb.toString()
}
