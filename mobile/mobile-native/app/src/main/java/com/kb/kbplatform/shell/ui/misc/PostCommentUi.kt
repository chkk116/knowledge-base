/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.misc

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.ui.common.KbAvatarContent
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONObject

/** 评论区可互动目标（用于 @提及 与 拍一拍 候选人列表） */
internal data class CommentTargetUser(
    val username: String,
    val displayName: String,
    val roleHint: String = "",
)

// ==================== 表情 / 颜文字 / 拍一拍词库（对齐 Web EmojiPanel.vue） ====================

private val TIEBA_EMOJI_ITEMS: List<Pair<Int, String>> = (1..50).map { idx ->
    idx to if (idx == 1) "image_emoticon" else "image_emoticon$idx"
}

private val COMMON_UNICODE_EMOJIS = listOf(
    "😀", "😄", "😁", "😂", "🤣", "😊", "😉", "🥰",
    "😍", "🤩", "😘", "😋", "😜", "🤔", "🤗", "🤭",
    "😎", "🥳", "😅", "😭", "😤", "🤯", "😴", "🥺",
    "👍", "👎", "👏", "🙌", "🙏", "🤝", "💪", "👌",
    "✌️", "👋", "🎉", "🔥", "❤️", "💯", "✨", "🚀",
    "💡", "📌", "☕", "🍻", "🌟", "⚡", "🎯", "🏆",
)

private val KAOMOJI_LIST = listOf(
    "(￣▽￣)~*", "(￣▽￣)", "(￣﹏￣)", "(⊙o⊙)", "(⊙_⊙)", "(≧▽≦)",
    "(╯‵□′)╯︵┻━┻", "(ノ￣▽￣)", "╮(╯▽╰)╭", "(；￣Д￣)", "(￣︶￣)",
    "(＠_＠)", "(°▽°)", "(｡･ω･｡)", "(╯_╰)", "(ノω<。)",
    "Orz", "QAQ", "o(╥﹏╥)o", "(●ˊωˋ●)", "(☆▽☆)", "(✿◡‿◕)",
    "(｀・ω・´)", "(╹◡╹)", "(◕‿◕)", "(/≧▽≦)/", "(ﾉ◕ヮ◕)ﾉ", "ヽ(｡◕‿◕｡)ﾉ",
    "(；′⌒`)", "（￣□￣）", "(・∀・)",
)

private val POKE_TEMPLATES = listOf(
    "的肩膀" to "轻轻拍了拍肩膀",
    "说：写得太棒了！👍" to "夸夸作者 / 楼友",
    "并递上一杯咖啡 ☕" to "送上一杯续命咖啡",
    "的小脑袋" to "调皮拍一拍",
    "催更下一篇 ✨" to "友好催更",
    "并送出一朵小红花 🌺" to "点赞鼓励",
)

private val AVATAR_PALETTE = listOf(
    Color(0xFF1677FF), Color(0xFFF59E0B), Color(0xFF10B981), Color(0xFFEF4444),
    Color(0xFF8B5CF6), Color(0xFF06B6D4), Color(0xFFEC4899), Color(0xFFF97316),
)

private fun hashAvatarColor(name: String): Color {
    var h = 0
    for (ch in name) h = (h * 31 + ch.code)
    val idx = (h and Int.MAX_VALUE) % AVATAR_PALETTE.size
    return AVATAR_PALETTE[idx]
}

internal fun commentDisplayName(c: JSONObject): String =
    c.optString("displayName").takeIf { it.isNotBlank() && it != "null" }
        ?: c.optString("username").takeIf { it.isNotBlank() && it != "null" }
        ?: "匿名"

// ==================== 评论 HTML 编解码（与 Web / 后端 HtmlSanitizer 完全互通） ====================

private val INPUT_TOKEN_RE = Regex(
    """\[表情(\d{1,2})]|\[([^\]\n]{1,80})]\((https?://[^\s)<>"]+|/(?!/)[^\s)<>"]+)\)|https?://[^\s<>()\[\]"'，。；！？、]+"""
)

private fun escapeHtmlText(s: String): String = s
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

/**
 * 将 App 输入框中的可读内容转为后端 HtmlSanitizer 白名单标准 HTML：
 * - `[表情1]`..`[表情50]` → `<img class="kb-emoji" src="/emojis/image_emoticonN.png" alt="表情">`
 * - `[标题](https://...)` / `[标题](/post/123)` → `<a href="..." target="_blank" rel="noopener noreferrer">标题</a>`
 * - 裸 `https://...` URL → 自动转成可点击 `<a>`（三端可点）
 * - 普通文本严格 HTML 转义，换行转 `<br>`
 */
internal fun serializeCommentInputToHtml(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val sb = StringBuilder(trimmed.length + 64)
    var cursor = 0
    for (m in INPUT_TOKEN_RE.findAll(trimmed)) {
        if (m.range.first > cursor) {
            sb.append(escapeHtmlText(trimmed.substring(cursor, m.range.first)).replace("\n", "<br>"))
        }
        val emojiNum = m.groupValues[1].toIntOrNull()
        val linkLabel = m.groupValues[2]
        val linkHref = m.groupValues[3]
        when {
            emojiNum != null && emojiNum in 1..50 -> {
                val file = if (emojiNum == 1) "image_emoticon" else "image_emoticon$emojiNum"
                sb.append("<img class=\"kb-emoji\" src=\"/emojis/").append(file).append(".png\" alt=\"表情\">")
            }
            linkHref.isNotEmpty() && !linkHref.contains('\\') -> {
                val safeHref = escapeHtmlText(linkHref)
                val safeLabel = escapeHtmlText(linkLabel.ifBlank { linkHref })
                val attrs = if (linkHref.startsWith("http", ignoreCase = true)) {
                    " target=\"_blank\" rel=\"noopener noreferrer\""
                } else ""
                sb.append("<a href=\"").append(safeHref).append("\"").append(attrs).append(">")
                    .append(safeLabel).append("</a>")
            }
            m.value.startsWith("http", ignoreCase = true) -> {
                val safeUrl = escapeHtmlText(m.value)
                sb.append("<a href=\"").append(safeUrl)
                    .append("\" target=\"_blank\" rel=\"noopener noreferrer\">")
                    .append(safeUrl).append("</a>")
            }
            else -> sb.append(escapeHtmlText(m.value))
        }
        cursor = m.range.last + 1
    }
    if (cursor < trimmed.length) {
        sb.append(escapeHtmlText(trimmed.substring(cursor)).replace("\n", "<br>"))
    }
    return sb.toString()
}

private val HTML_BR_RE = Regex("<br\\s*/?>|</p>\\s*<p[^>]*>", RegexOption.IGNORE_CASE)
private val HTML_IMG_TAG_RE = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
private val HTML_ANY_TAG_RE = Regex("<[^>]+>")

/** 评论纯文本提取（复制评论、回复预览摘要用，不泄露裸 HTML 源码） */
internal fun commentPlainPreview(html: String): String {
    if (html.isBlank()) return ""
    return html
        .replace(HTML_BR_RE, "\n")
        .replace(HTML_IMG_TAG_RE, "[表情]")
        .replace(HTML_ANY_TAG_RE, "")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&amp;", "&")
        .trim()
}

private val RICH_HTML_TOKEN_RE = Regex(
    """<img\b[^>]*>|<a\b[^>]*>.*?</a>|<br\s*/?>|</p>\s*<p[^>]*>|<[^>]+>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val TAG_SRC_RE = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
private val TAG_HREF_RE = Regex("""\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
private val A_INNER_RE = Regex("""<a\b[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val PLAIN_INLINE_RE = Regex(
    """(https?://[^\s<>()\[\]"'，。；！？、]+)|(@[\w\u4e00-\u9fa5]+)"""
)
private val INTERNAL_POST_PATH_RE = Regex("""^(?:/m)?/post/(\d+)(?:[/?#].*)?$""")

private fun decodeHtmlEntities(s: String): String = s
    .replace("&nbsp;", " ")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&amp;", "&")

private fun handleCommentLinkClick(ctx: Context, rawHref: String, openRoute: (String) -> Unit) {
    val href = rawHref.trim()
    if (href.isEmpty()) return
    val base = AppConfig.effectiveBaseUrl.trimEnd('/')
    val relPath = when {
        href.startsWith("/") && !href.startsWith("//") -> href
        base.isNotEmpty() && href.startsWith(base, ignoreCase = true) -> href.removePrefix(base)
        else -> null
    }
    if (relPath != null) {
        val postMatch = INTERNAL_POST_PATH_RE.find(relPath)
        if (postMatch != null) {
            val pid = postMatch.groupValues[1].toLongOrNull()
            if (pid != null && pid > 0) {
                openRoute("post/$pid")
                return
            }
        }
    }
    val targetUrl = when {
        href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true) -> href
        href.startsWith("/") && !href.startsWith("//") -> base + href
        else -> return
    }
    runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        Toast.makeText(ctx, "无法打开链接", Toast.LENGTH_SHORT).show()
    }
}

private fun resolveEmojiImageModel(src: String): Any {
    val clean = src.trim()
    // 站内贴吧表情（/emojis/image_emoticon*.png）已打包进 App assets/web/emojis，本地秒出零流量
    val tiebaFile = Regex("""/emojis/(image_emoticon\d*\.png)$""", RegexOption.IGNORE_CASE)
        .find(clean)?.groupValues?.getOrNull(1)
    if (tiebaFile != null) {
        return "file:///android_asset/web/emojis/$tiebaFile"
    }
    val twFile = Regex("""/stickers/twemoji/([a-z0-9-]+\.svg)$""", RegexOption.IGNORE_CASE)
        .find(clean)?.groupValues?.getOrNull(1)
    if (twFile != null) {
        return "file:///android_asset/web/stickers/twemoji/$twFile"
    }
    return if (clean.startsWith("/")) AppConfig.effectiveBaseUrl.trimEnd('/') + clean else clean
}

/**
 * 富文本评论正文：
 * - 行内渲染 `<img class="kb-emoji">` 贴吧/Twemoji 表情图（不显示裸标签）
 * - 解析 `<a href>` 与裸 URL 为可点链接（站内文章原生跳、外链系统浏览器开）
 * - 高亮 `@用户名` 提及
 * - 自动识别「👋 拍了拍」互动评论并用柔和胶囊样式呈现
 */
@Composable
internal fun RichCommentText(
    rawHtml: String,
    openRoute: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    val bodyColor = MaterialTheme.colorScheme.onSurface
    val isPoke = remember(rawHtml) {
        val plain = commentPlainPreview(rawHtml)
        plain.startsWith("👋 拍了拍") || plain.startsWith("拍了拍 @")
    }

    val linkStyles = remember(primary) {
        TextLinkStyles(
            style = SpanStyle(
                color = primary,
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium,
            )
        )
    }

    val parsed = remember(rawHtml, primary) {
        val emojiMap = LinkedHashMap<String, String>()
        val annotated = buildAnnotatedString {
            fun appendStyledPlain(text: String) {
                if (text.isEmpty()) return
                var pos = 0
                for (pm in PLAIN_INLINE_RE.findAll(text)) {
                    if (pm.range.first > pos) append(text.substring(pos, pm.range.first))
                    val urlHit = pm.groupValues[1]
                    val mentionHit = pm.groupValues[2]
                    if (urlHit.isNotEmpty()) {
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = "url",
                                styles = linkStyles,
                                linkInteractionListener = { handleCommentLinkClick(ctx, urlHit, openRoute) },
                            )
                        ) { append(urlHit) }
                    } else if (mentionHit.isNotEmpty()) {
                        val prevChar = if (pm.range.first > 0) text[pm.range.first - 1] else ' '
                        val looksLikeEmail = prevChar.isLetterOrDigit() || prevChar in "._%+-"
                        if (looksLikeEmail) {
                            append(mentionHit)
                        } else {
                            withStyle(SpanStyle(color = primary, fontWeight = FontWeight.SemiBold)) {
                                append(mentionHit)
                            }
                        }
                    }
                    pos = pm.range.last + 1
                }
                if (pos < text.length) append(text.substring(pos))
            }

            var cursor = 0
            for (m in RICH_HTML_TOKEN_RE.findAll(rawHtml)) {
                if (m.range.first > cursor) {
                    appendStyledPlain(decodeHtmlEntities(rawHtml.substring(cursor, m.range.first)))
                }
                val tag = m.value
                val lower = tag.lowercase()
                when {
                    lower.startsWith("<br") || lower.startsWith("</p") -> append("\n")
                    lower.startsWith("<img") -> {
                        val src = TAG_SRC_RE.find(tag)?.groupValues?.getOrNull(1).orEmpty()
                        if (src.isNotBlank()) {
                            val key = "em_${emojiMap.size}"
                            emojiMap[key] = src
                            appendInlineContent(key, "[表情]")
                        }
                    }
                    lower.startsWith("<a") -> {
                        val href = decodeHtmlEntities(TAG_HREF_RE.find(tag)?.groupValues?.getOrNull(1).orEmpty())
                        val inner = decodeHtmlEntities(
                            A_INNER_RE.find(tag)?.groupValues?.getOrNull(1)
                                ?.replace(HTML_ANY_TAG_RE, "")
                                .orEmpty()
                        ).ifBlank { href }
                        if (href.isNotBlank()) {
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = "href",
                                    styles = linkStyles,
                                    linkInteractionListener = { handleCommentLinkClick(ctx, href, openRoute) },
                                )
                            ) { append(inner) }
                        } else {
                            append(inner)
                        }
                    }
                    // 忽略其它包裹标签
                }
                cursor = m.range.last + 1
            }
            if (cursor < rawHtml.length) {
                appendStyledPlain(decodeHtmlEntities(rawHtml.substring(cursor)))
            }
        }
        annotated to emojiMap
    }

    val inlineContent = remember(parsed.second) {
        parsed.second.mapValues { (_, src) ->
            InlineTextContent(
                placeholder = Placeholder(
                    width = 20.sp,
                    height = 20.sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                )
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(resolveEmojiImageModel(src)).crossfade(false).build(),
                    contentDescription = "表情",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 1.dp),
                )
            }
        }
    }

    if (isPoke) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f))
                .border(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            SelectionContainer {
                Text(
                    text = parsed.first,
                    inlineContent = inlineContent,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = bodyColor,
                )
            }
        }
    } else {
        SelectionContainer(modifier = modifier) {
            Text(
                text = parsed.first,
                inlineContent = inlineContent,
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
                color = bodyColor,
            )
        }
    }
}

// ==================== 评论区头部（评论总数 + 最新 / 最热排序） ====================

@Composable
internal fun CommentListHeader(
    totalCount: Int,
    sort: String,
    onSortChange: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "评论",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (totalCount > 0) {
            Spacer(Modifier.width(6.dp))
            Text(
                "$totalCount",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                    .padding(horizontal = 7.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf("latest" to "最新", "hot" to "最热").forEach { (k, lbl) ->
                val on = sort == k
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .clickable { onSortChange(k) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        lbl,
                        fontSize = 11.5.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) MaterialTheme.colorScheme.primary else KbTextDim,
                    )
                }
            }
        }
    }
}

// ==================== 评论卡片（头像 + 双击头像拍一拍晃动 + 富文本 + 快捷操作） ====================

@Composable
internal fun RichCommentCard(
    c: JSONObject,
    liked: Boolean,
    indent: Boolean = false,
    mine: Boolean = false,
    parentDisplayName: String = "",
    onLikedChange: (Boolean) -> Unit,
    onReply: () -> Unit,
    onPoke: (username: String, displayName: String) -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
    onOpenUser: (Long) -> Unit,
    onOpenRoute: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val cid = c.optLong("id", 0)
    val uid = c.optLong("userId", 0)
    val username = c.optString("username").ifBlank { "匿名" }
    val display = commentDisplayName(c)
    val avatar = c.optString("avatar").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
    val avatarUrl = remember(avatar) {
        when {
            avatar.isBlank() -> ""
            avatar.startsWith("http", ignoreCase = true) -> avatar
            else -> AppConfig.effectiveBaseUrl.trimEnd('/') + "/" + avatar.trimStart('/')
        }
    }
    var likes by remember(cid, c.optInt("likes")) { mutableIntStateOf(c.optInt("likes")) }
    val wobble = remember { Animatable(0f) }
    var justPoked by remember { mutableStateOf(false) }

    fun triggerAvatarPoke() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            justPoked = true
            for (deg in listOf(-16f, 16f, -11f, 11f, -5f, 5f, 0f)) {
                wobble.animateTo(deg, tween(45))
            }
            kotlinx.coroutines.delay(900)
            justPoked = false
        }
        if (username != "匿名") onPoke(username, display)
    }

    KbCard(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .padding(start = if (indent) 24.dp else 0.dp)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 头像：单击看主页，双击触发微信同款「拍一拍」晃动
                Box(
                    modifier = Modifier
                        .size(if (indent) 28.dp else 32.dp)
                        .graphicsLayer { rotationZ = wobble.value }
                        .clip(CircleShape)
                        .background(hashAvatarColor(display).copy(alpha = 0.16f))
                        .pointerInput(uid, username) {
                            detectTapGestures(
                                onTap = { if (uid > 0) onOpenUser(uid) },
                                onDoubleTap = { triggerAvatarPoke() },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    KbAvatarContent(
                        url = avatarUrl,
                        fallbackText = display,
                        fontSize = if (indent) 12.sp else 13.sp,
                        tint = hashAvatarColor(display),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            display,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable(enabled = uid > 0) { onOpenUser(uid) },
                        )
                        if (indent && parentDisplayName.isNotBlank()) {
                            Text(
                                "回复 $parentDisplayName",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (justPoked) {
                            Text(
                                "拍了拍!",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Text(
                        formatDateTime(c.optString("createdAt")),
                        fontSize = 10.5.sp,
                        color = KbTextDim,
                    )
                }
            }

            Spacer(Modifier.height(7.dp))
            RichCommentText(
                rawHtml = c.optString("content"),
                openRoute = onOpenRoute,
                modifier = Modifier.padding(start = if (indent) 36.dp else 40.dp),
            )
            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (indent) 32.dp else 36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CommentMiniAction(
                    icon = Icons.Outlined.ChatBubbleOutline,
                    label = "回复",
                    tint = KbTextDim,
                    onClick = onReply,
                )
                if (username != "匿名") {
                    CommentMiniAction(
                        icon = Icons.Filled.WavingHand,
                        label = "拍一拍",
                        tint = KbTextDim,
                        onClick = { triggerAvatarPoke() },
                    )
                }
                CommentMiniAction(
                    icon = Icons.Filled.ContentCopy,
                    label = "复制",
                    tint = KbTextDim,
                    onClick = {
                        val plain = commentPlainPreview(c.optString("content"))
                        if (plain.isNotBlank()) {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("comment", plain))
                            Toast.makeText(ctx, "已复制评论", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
                Spacer(Modifier.weight(1f))
                if (mine) {
                    CommentMiniAction(
                        icon = Icons.Filled.DeleteOutline,
                        label = "删除",
                        tint = KbRed,
                        onClick = onDelete,
                    )
                } else {
                    CommentMiniAction(
                        icon = Icons.Filled.Flag,
                        label = "举报",
                        tint = KbTextDim,
                        onClick = onReport,
                    )
                }
                // 点赞胶囊
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (liked) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            else Color.Transparent
                        )
                        .clickable {
                            scope.launch {
                                runCatching { KbApi.toggleCommentLike(cid) }
                                    .onSuccess { (on, n) -> onLikedChange(on); likes = n }
                                    .onFailure { onError(it.message ?: "点赞失败") }
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (liked) "取消点赞" else "点赞",
                        tint = if (liked) MaterialTheme.colorScheme.primary else KbTextDim,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        "$likes",
                        fontSize = 11.5.sp,
                        fontWeight = if (liked) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (liked) MaterialTheme.colorScheme.primary else KbTextDim,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentMiniAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(13.dp))
        Text(label, fontSize = 11.5.sp, color = tint)
    }
}

// ==================== 富互动评论输入栏（表情面板 + 插入链接 + 拍一拍 + @提及） ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PostCommentComposer(
    input: String,
    onInputChange: (String) -> Unit,
    posting: Boolean,
    replyTo: JSONObject?,
    onCancelReply: () -> Unit,
    mentionTargets: List<CommentTargetUser>,
    defaultPokeTarget: CommentTargetUser?,
    onSendRaw: (rawText: String, parentIdOverride: Long?) -> Unit,
) {
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var emojiOpen by remember { mutableStateOf(false) }
    var emojiTab by remember { mutableStateOf("unicode") } // unicode | tieba | kaomoji
    var showLinkDialog by remember { mutableStateOf(false) }
    var showPokeDialog by remember { mutableStateOf(false) }
    var showMentionDialog by remember { mutableStateOf(false) }

    fun appendToken(token: String) {
        onInputChange(input + token)
    }

    // 输入 `@关键词` 时自动弹出快捷候选条（排除邮箱中的 `@`）
    val inlineMentionMatch = remember(input) {
        val m = Regex("@([\\w\\u4e00-\\u9fa5]{0,24})$").find(input)
        if (m == null) null
        else {
            val at = m.range.first
            if (at > 0 && "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._%+-"
                    .indexOf(input[at - 1]) >= 0
            ) null else (at to m.groupValues[1])
        }
    }
    val inlineMentionHits = remember(inlineMentionMatch, mentionTargets) {
        val hit = inlineMentionMatch ?: return@remember emptyList()
        val q = hit.second.lowercase()
        if (q.isEmpty()) mentionTargets
        else mentionTargets.filter { u ->
            u.username.lowercase().contains(q) || u.displayName.lowercase().contains(q)
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        // 输入 `@` 实时联想快捷条
        if (inlineMentionMatch != null && inlineMentionHits.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("@提及", fontSize = 11.sp, color = KbTextDim)
                inlineMentionHits.take(8).forEach { u ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                            .clickable {
                                val next = input.substring(0, inlineMentionMatch.first) + "@${u.username} "
                                onInputChange(next)
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            u.displayName.ifBlank { u.username },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                        if (u.roleHint.isNotBlank()) {
                            Text(u.roleHint, fontSize = 10.sp, color = KbTextDim)
                        }
                    }
                }
            }
        }

        // 回复提示胶囊
        replyTo?.let { r ->
            val rName = commentDisplayName(r)
            val rPreview = commentPlainPreview(r.optString("content")).take(22)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.09f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "回复 @$rName" + if (rPreview.isNotBlank()) "：$rPreview" else "",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "取消回复",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCancelReply)
                        .padding(2.dp),
                )
            }
        }

        // 输入行：圆角多行输入框 + 主色发送钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { onInputChange(it) },
                placeholder = {
                    Text(
                        if (replyTo != null) "回复 @${commentDisplayName(replyTo)}…"
                        else "说点什么，支持表情 / 链接 / 拍一拍…",
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                ),
                textStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.weight(1f),
            )
            val canSend = input.isNotBlank() && !posting
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (canSend) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .clickable(enabled = canSend) {
                        emojiOpen = false
                        onSendRaw(input, replyTo?.optLong("id"))
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (posting) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "发送评论",
                        tint = if (canSend) Color.White else KbTextDim,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }

        // 互动工具条：表情 / 链接 / 拍一拍 / @提及
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ComposerToolChip(
                icon = Icons.Filled.SentimentSatisfiedAlt,
                label = "表情",
                active = emojiOpen,
                onClick = {
                    val next = !emojiOpen
                    emojiOpen = next
                    if (next) keyboard?.hide()
                },
            )
            ComposerToolChip(
                icon = Icons.Filled.Link,
                label = "链接",
                active = false,
                onClick = {
                    emojiOpen = false
                    showLinkDialog = true
                },
            )
            ComposerToolChip(
                icon = Icons.Filled.WavingHand,
                label = "拍一拍",
                active = false,
                onClick = {
                    emojiOpen = false
                    showPokeDialog = true
                },
            )
            ComposerToolChip(
                icon = Icons.Filled.AlternateEmail,
                label = "提及",
                active = false,
                onClick = {
                    emojiOpen = false
                    if (mentionTargets.isEmpty()) {
                        appendToken("@")
                    } else {
                        showMentionDialog = true
                    }
                },
            )
        }

        // 内联表情面板（常用 Emoji / 贴吧经典 50 张 / 颜文字 31 个）
        AnimatedVisibility(
            visible = emojiOpen,
            enter = fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(150)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .border(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                    .padding(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("unicode" to "常用", "tieba" to "贴吧经典", "kaomoji" to "颜文字").forEach { (k, lbl) ->
                        val on = emojiTab == k
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else Color.Transparent
                                )
                                .clickable { emojiTab = k }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                lbl,
                                fontSize = 12.sp,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (on) MaterialTheme.colorScheme.primary else KbTextDim,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { emojiOpen = false },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    ) { Text("收起", fontSize = 11.5.sp, color = KbTextDim) }
                }

                when (emojiTab) {
                    "unicode" -> LazyVerticalGrid(
                        columns = GridCells.Fixed(8),
                        modifier = Modifier.fillMaxWidth().height(176.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(COMMON_UNICODE_EMOJIS) { em ->
                            Box(
                                modifier = Modifier
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { appendToken(em) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(em, fontSize = 21.sp)
                            }
                        }
                    }
                    "tieba" -> LazyVerticalGrid(
                        columns = GridCells.Fixed(7),
                        modifier = Modifier.fillMaxWidth().height(176.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(TIEBA_EMOJI_ITEMS, key = { it.first }) { (idx, file) ->
                            Box(
                                modifier = Modifier
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { appendToken("[表情$idx]") },
                                contentAlignment = Alignment.Center,
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx)
                                        .data("file:///android_asset/web/emojis/$file.png")
                                        .build(),
                                    contentDescription = "表情$idx",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxWidth().height(176.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(KAOMOJI_LIST) { km ->
                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                                    .clickable { appendToken(km) }
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(km, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------- 插入链接弹窗 ----------
    if (showLinkDialog) {
        var linkUrl by remember { mutableStateOf("") }
        var linkLabel by remember { mutableStateOf("") }
        var linkErr by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            title = { Text("插入链接", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = linkUrl,
                        onValueChange = { linkUrl = it; linkErr = "" },
                        label = { Text("链接地址（https:// 或 /post/编号）", fontSize = 12.sp) },
                        placeholder = { Text("https://example.com", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = linkLabel,
                        onValueChange = { linkLabel = it },
                        label = { Text("显示文字（选填）", fontSize = 12.sp) },
                        placeholder = { Text("如：参考文档 / 官网链接", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                                if (clipText.startsWith("http", ignoreCase = true) || clipText.startsWith("/")) {
                                    linkUrl = clipText
                                    linkErr = ""
                                } else {
                                    Toast.makeText(ctx, "剪贴板里没有检测到链接", Toast.LENGTH_SHORT).show()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) { Text("从剪贴板粘贴链接", fontSize = 12.sp) }
                    }
                    if (linkErr.isNotEmpty()) {
                        Text(linkErr, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val u = linkUrl.trim()
                    val valid = (u.startsWith("http://", ignoreCase = true) ||
                        u.startsWith("https://", ignoreCase = true) ||
                        (u.startsWith("/") && !u.startsWith("//"))) && !u.contains('\\') && !u.any { it.isWhitespace() }
                    if (!valid) {
                        linkErr = "请输入以 http://、https:// 或 / 开头的有效链接"
                        return@TextButton
                    }
                    val label = linkLabel.trim().ifBlank { u.removePrefix("https://").removePrefix("http://").take(26) }
                    val prefix = if (input.isNotEmpty() && !input.last().isWhitespace()) " " else ""
                    appendToken("$prefix[$label]($u) ")
                    showLinkDialog = false
                }) { Text("插入") }
            },
            dismissButton = {
                TextButton(onClick = { showLinkDialog = false }) { Text("取消") }
            },
        )
    }

    // ---------- 拍一拍互动弹窗 ----------
    if (showPokeDialog) {
        val initialTarget = remember(replyTo, defaultPokeTarget, mentionTargets) {
            replyTo?.let { r ->
                val u = r.optString("username").takeIf { it.isNotBlank() && it != "null" }
                if (u != null) CommentTargetUser(u, commentDisplayName(r), "回复对象") else null
            } ?: defaultPokeTarget ?: mentionTargets.firstOrNull()
        }
        var pickedTarget by remember { mutableStateOf(initialTarget) }
        var pickedSuffix by remember { mutableStateOf(POKE_TEMPLATES.first().first) }
        var customSuffix by remember { mutableStateOf("") }

        val targetMention = pickedTarget?.let { "@${it.username}" } ?: "作者"
        val effectiveSuffix = customSuffix.trim().ifBlank { pickedSuffix }
        val previewSentence = "👋 拍了拍 $targetMention $effectiveSuffix"

        AlertDialog(
            onDismissRequest = { showPokeDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.WavingHand, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
                    Text("拍一拍", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (mentionTargets.isNotEmpty()) {
                        Text("拍谁", fontSize = 12.sp, color = KbTextDim)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            mentionTargets.take(8).forEach { t ->
                                val on = pickedTarget?.username == t.username
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (on) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        .clickable { pickedTarget = t }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        t.displayName + if (t.roleHint.isNotBlank()) "·${t.roleHint}" else "",
                                        fontSize = 12.sp,
                                        color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                    Text("选一句互动动作", fontSize = 12.sp, color = KbTextDim)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        POKE_TEMPLATES.forEach { (suffix, _) ->
                            val on = customSuffix.isBlank() && pickedSuffix == suffix
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    )
                                    .border(
                                        0.8.dp,
                                        if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        RoundedCornerShape(9.dp),
                                    )
                                    .clickable {
                                        pickedSuffix = suffix
                                        customSuffix = ""
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    suffix,
                                    fontSize = 12.sp,
                                    color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = customSuffix,
                        onValueChange = { customSuffix = it.take(32) },
                        placeholder = { Text("或自定义后缀，如：并点了个赞", fontSize = 12.5.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // 效果预览
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            previewSentence,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            val sep = if (input.isNotEmpty() && !input.last().isWhitespace()) " " else ""
                            appendToken(sep + previewSentence)
                            showPokeDialog = false
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) { Text("填入输入框", fontSize = 12.5.sp) }
                    TextButton(
                        enabled = !posting,
                        onClick = {
                            showPokeDialog = false
                            onSendRaw(previewSentence, replyTo?.optLong("id"))
                        },
                    ) { Text("直接拍一拍", fontWeight = FontWeight.SemiBold) }
                }
            },
            dismissButton = {
                TextButton(onClick = { showPokeDialog = false }) { Text("取消") }
            },
        )
    }

    // ---------- @提及用户选择弹窗 ----------
    if (showMentionDialog) {
        AlertDialog(
            onDismissRequest = { showMentionDialog = false },
            title = { Text("@ 提及TA（对方会收到站内通知）", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    mentionTargets.take(12).forEach { t ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    val sep = if (input.isNotEmpty() && !input.last().isWhitespace()) " " else ""
                                    appendToken("$sep@${t.username} ")
                                    showMentionDialog = false
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(hashAvatarColor(t.displayName).copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    t.displayName.take(1).uppercase(),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = hashAvatarColor(t.displayName),
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(t.displayName, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                                Text("@${t.username}", fontSize = 11.sp, color = KbTextDim)
                            }
                            if (t.roleHint.isNotBlank()) {
                                Text(
                                    t.roleHint,
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showMentionDialog = false }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun ComposerToolChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(15.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = tint,
        )
    }
}
