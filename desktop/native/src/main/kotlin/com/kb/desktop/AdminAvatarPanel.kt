package com.kb.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * 头像审核（AVATAR_REVIEW，2026-12-13）。
 *
 * 业务：用户在资料页换头像后，新图只挂 avatarPending，展示侧只读 avatar 字段——
 * 未过审的新头像对外零暴露。管理员在此对比「当前生效 → 待审新图」，通过即转正，
 * 驳回则丢弃待审、原头像不动（后端 AdminAvatarController）。
 *
 * 渲染说明：桌面工程此前从不显示头像（UserAvatar 只画首字），没有现成图片组件可用。
 * 这里用 Skia 的 loadImageBitmap 直接解 PNG/JPEG 并做内存缓存；SVG（dicebear 默认图）
 * 解不了就回落名字首字——待审头像通常是用户上传的位图，够用。
 */
private val avatarHttp: HttpClient = HttpClient.newBuilder()
    .followRedirects(HttpClient.Redirect.NORMAL)
    .connectTimeout(Duration.ofSeconds(8))
    .build()

private val avatarImgCache = java.util.Collections.synchronizedMap(
    object : LinkedHashMap<String, ImageBitmap>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 96
    }
)

@Composable
internal fun AvatarReviewTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var list by remember { mutableStateOf<List<AdminPendingAvatar>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var busyId by remember { mutableStateOf<Long?>(null) }
    var reload by remember { mutableStateOf(0) }
    var rejectTarget by remember { mutableStateOf<AdminPendingAvatar?>(null) }

    LaunchedEffect(session.server, session.token, reload) {
        loading = true
        err = null
        note = ""   // 重新拉列表后，上一次的「通过失败/已通过」都不再代表当前状态
        try {
            list = api.adminPendingAvatars(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun approve(id: Long) {
        if (busyId != null) return
        busyId = id
        scope.launch {
            try {
                api.adminApproveAvatar(session.token, id)
                note = "已通过一位用户的新头像"
                reload++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "通过失败：" + (e.message ?: "")
            } finally {
                busyId = null
            }
        }
    }

    fun reject(u: AdminPendingAvatar) {
        if (busyId != null) return
        busyId = u.id
        scope.launch {
            try {
                api.adminRejectAvatar(session.token, u.id)
                note = "已驳回一位用户的新头像"
                reload++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "驳回失败：" + (e.message ?: "")
            } finally {
                busyId = null
            }
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            title = "头像审核",
            subtitle = if (list.isEmpty()) "用户新头像先待审、对外不显示；通过后立即生效，驳回则保留原头像"
            else "共 ${list.size} 位用户待审 · 通过即转正，驳回保留原头像",
            onRefresh = { reload++ },
        )
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(4) }
            err != null -> AdminError(err ?: "加载失败", { reload++ })
            list.isEmpty() -> AdminHint("没有待审核的头像\n用户提交新头像后会出现在这里")
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.fillMaxWidth().widthIn(max = 880.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (note.isNotEmpty()) {
                        val ok = note.startsWith("已")
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                                .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(note, fontSize = 12.sp, color = if (ok) Color(0xFF15803D) else AdminErrRed)
                        }
                    }
                    for (u in list) {
                        val name = u.displayName.ifBlank { u.username }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                AvatarBubble(u.avatar, session.server, name, strong = false)
                                Spacer(Modifier.height(4.dp))
                                Text("原头像", fontSize = 10.sp, color = KbTextSub)
                            }
                            Text("→", fontSize = 18.sp, color = KbTextSub, modifier = Modifier.padding(horizontal = 12.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                AvatarBubble(u.avatarPending, session.server, name, strong = true)
                                Spacer(Modifier.height(4.dp))
                                Text("待审新图", fontSize = 10.sp, color = KbPrimary, fontWeight = FontWeight.Medium)
                            }
                            Column(Modifier.weight(1f).padding(start = 18.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        name, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                                        color = KbTextMain, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    AdminChip("待审核", Color(0xFFFFFBEB), Color(0xFFB45309))
                                }
                                Spacer(Modifier.height(2.dp))
                                Text("@" + u.username, fontSize = 11.5.sp, color = KbTextSub)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AdminButton(
                                    if (busyId == u.id) "处理中…" else "通过",
                                    primary = true,
                                    enabled = busyId == null,
                                ) { approve(u.id) }
                                AdminButton("驳回", danger = true, enabled = busyId == null) { rejectTarget = u }
                            }
                        }
                    }
                }
            }
        }
    }

    rejectTarget?.let { u ->
        val name = u.displayName.ifBlank { u.username }
        KbDialog(
            onDismissRequest = { rejectTarget = null },
            title = { Text("驳回该头像？") },
            text = { Text("将丢弃「$name」提交的新头像，原头像保持不变并通知本人。此操作不可撤销。", fontSize = 12.5.sp) },
            confirmButton = {
                KbPrimaryAction("确认驳回") {
                    val target = u
                    rejectTarget = null
                    reject(target)
                }
            },
            dismissButton = { KbGhostAction("取消") { rejectTarget = null } },
        )
    }
}

/** 头像单张上限：待审头像都是用户上传的小图，超过这个量级说明 URL 有问题，别整包读进内存 */
private const val AVATAR_MAX_BYTES = 3 * 1024 * 1024

/**
 * 取一张头像位图：data: URI 本地解码，http(s) 限流下载。
 * 原来只走 HttpClient，而 data:image/... 是 updateProfile 明确允许的头像值，
 * HttpClient 只认 http/https → 这类头像必然抛异常并被吞掉，界面永远只剩名字首字。
 */
private fun loadAvatarBitmap(url: String): ImageBitmap? = try {
    if (url.startsWith("data:")) {
        val comma = url.indexOf(',')
        val meta = if (comma > 0) url.substring(0, comma) else ""
        if (comma < 0 || !meta.contains(";base64", ignoreCase = true)) null
        else {
            val raw = java.util.Base64.getDecoder().decode(url.substring(comma + 1))
            if (raw.size > AVATAR_MAX_BYTES) null else loadImageBitmap(java.io.ByteArrayInputStream(raw))
        }
    } else {
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .header("User-Agent", "kb-desktop/${AppInfo.versionName}")
            .GET().build()
        val resp = avatarHttp.send(req, HttpResponse.BodyHandlers.ofInputStream())
        if (resp.statusCode() >= 300) null
        else resp.body().use { input ->
            val buf = java.io.ByteArrayOutputStream(16 * 1024)
            val chunk = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                total += n
                if (total > AVATAR_MAX_BYTES) return null   // 超限立刻放弃，不继续读
                buf.write(chunk, 0, n)
            }
            val bytes = buf.toByteArray()
            if (bytes.isEmpty()) null else loadImageBitmap(java.io.ByteArrayInputStream(bytes))
        }
    }
} catch (e: Exception) {
    null
}

@Composable
private fun AvatarBubble(url: String, server: String, seed: String, strong: Boolean) {
    val px = if (strong) 64 else 52
    val resolved = remember(url, server) { if (url.isBlank()) "" else resolveDocImgUrl(url, server) }
    var bmp by remember(resolved) { mutableStateOf(avatarImgCache[resolved]) }
    var failed by remember(resolved) { mutableStateOf(false) }

    LaunchedEffect(resolved) {
        if (bmp == null && resolved.isNotEmpty() && !failed) {
            val got = withContext(Dispatchers.IO) { loadAvatarBitmap(resolved) }
            if (got != null) {
                avatarImgCache[resolved] = got
                bmp = got
            } else {
                failed = true
            }
        }
    }

    Box(
        Modifier
            .size(px.dp)
            .clip(CircleShape)
            .background(if (strong) KbAccent.copy(alpha = 0.14f) else KbCardBorder),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                seed.ifBlank { "?" }.take(1),
                fontSize = (px / 3).sp,
                fontWeight = FontWeight.SemiBold,
                color = if (strong) KbAccent else KbTextSub,
            )
        }
    }
}
