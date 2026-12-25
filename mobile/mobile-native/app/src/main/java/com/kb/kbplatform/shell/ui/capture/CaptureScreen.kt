/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.capture

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.kb.kbplatform.shell.ui.scan.PerspectiveCropScreen
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbGreen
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.kb.kbplatform.shell.data.ImageDecode
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.LocalOcr
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbButton
import com.kb.kbplatform.shell.ui.common.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 拍照建文档（TabBar 中央 ＋ · 对标 MobileCapture.vue 的主流程）：
 * 拍照/相册（自动 EXIF 校正）→ 预览可旋转/文档增强 → 本地 OCR（ML Kit 中文离线识别，不传图）或在线 OCR → 可编辑文本 → 选空间 → 保存为文档。
 */
@Composable
fun CaptureScreen(onDone: () -> Unit, openRoute: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var stage by remember { mutableStateOf("pick") }          // pick | preview | review
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var rotation by remember { mutableIntStateOf(0) }
    var enhance by remember { mutableStateOf(false) }
    var ocrText by remember { mutableStateOf("") }
    var ocrSource by remember { mutableStateOf("") }
    var ocrLoading by remember { mutableStateOf(false) }
    var ocrError by remember { mutableStateOf("") }
    var copiedTip by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var doneMsg by remember { mutableStateOf("") }
    var spaces by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var chosen by remember { mutableIntStateOf(-1) }
    var showPicker by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    // 预览位图缓存：仅在原图/旋转/增强切换时重算
    val displayPhoto = remember(photo, rotation, enhance) {
        val base = photo ?: return@remember null
        val r = LocalOcr.rotate(base, rotation)
        if (enhance) {
            val e = LocalOcr.enhanceForDocument(r)
            if (r !== base && !r.isRecycled) r.recycle()
            e
        } else {
            r
        }
    }

    LaunchedEffect(Unit) {
        runCatching { spaces = KbApi.myShares().objects() }
    }

    // 本次拍照要写入的文件。**每次点「拍照」都新建**并先 mkdirs：
    // 1) FileProvider 只做路径映射，不会替调用方建目录；`cacheDir/web_capture` 不存在时，
    //    相机往这个 content:// 写会失败、返回不到 RESULT_OK，表现就是「拍完什么都没发生」，
    //    而「从相册选择」不经过文件写入，所以一直是正常的；
    // 2) 复用同一个文件（remember + 固定文件名）时，个别相机在覆盖写入时也会失败。
    var pendingCapture by remember { mutableStateOf<File?>(null) }
    var photoError by remember { mutableStateOf("") }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        val f = pendingCapture
        if (r.resultCode != Activity.RESULT_OK || f == null) {
            photoError = "没有拿到照片（相机可能没有保存），请重试"
            return@rememberLauncherForActivityResult
        }
        // 按长边采样解码 + EXIF 校正放 IO 线程，避免拍照原图卡顿主线程；临时文件读取后清理
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                try { ImageDecode.decodeScaled(f) } finally { runCatching { f.delete() } }
            }
            if (bmp == null) {
                photoError = "照片读取失败（文件为空），请重试"
            } else {
                photoError = ""
                rotation = 0
                enhance = false
                photo = bmp
                stage = "preview"
            }
        }
    }

    fun takePhoto() {
        val dirOk = runCatching { File(ctx.cacheDir, "web_capture").apply { mkdirs() } }.getOrNull()
        if (dirOk == null) {
            photoError = "临时目录不可用，无法拍照"
            return
        }
        val f = File(dirOk, "cap_${System.currentTimeMillis()}.jpg")
        pendingCapture = f
        runCatching {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            cameraLauncher.launch(
                Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    // 部分厂商相机（MIUI/EMUI 等）只从 ClipData 里取授权，光有 EXTRA_OUTPUT + flag
                    // 时仍会写失败；带上 ClipData 才稳（授权随 Intent 一起传播给相机进程）。
                    clipData = android.content.ClipData.newRawUri("", uri)
                    addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            )
        }.onFailure {
            photoError = "没有可用的相机应用"
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.use { ImageDecode.decodeScaled(it, ctx.cacheDir) }
                }
                if (bmp != null) {
                    photoError = ""
                    rotation = 0
                    enhance = false
                    photo = bmp
                    stage = "preview"
                }
            }
        }
    }

    fun startOcr() {
        val bmp = displayPhoto ?: photo ?: return
        ocrLoading = true
        ocrError = ""
        copiedTip = false
        scope.launch {
            try {
                // displayPhoto 已经应用过旋转/增强，直接传 enhance=false 避免重复处理
                val text = LocalOcr.recognize(ctx, bmp, enhance = false)
                if (text.isBlank()) throw IllegalStateException("没有识别出文字，可尝试「旋转」或开启「文档增强」后重试")
                ocrText = text
                ocrSource = if (enhance) "离线识别（已增强）" else "离线识别"
                stage = "review"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                ocrError = e.message ?: "识别失败"
            } finally {
                ocrLoading = false
            }
        }
    }

    /**
     * 在线识别：把当前旋转/增强后的照片压成 JPEG 传给服务端 OCR（vision 模型链），只识别不落库（persist=false）。
     */
    fun startOnlineOcr() {
        val bmp = displayPhoto ?: photo ?: return
        ocrLoading = true
        ocrError = ""
        copiedTip = false
        scope.launch {
            var tmp: File? = null
            try {
                val f = withContext(Dispatchers.IO) {
                    val dir = File(ctx.cacheDir, "web_capture").apply { mkdirs() }
                    val out = File(dir, "ocr_${System.currentTimeMillis()}.jpg")
                    out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    out
                }
                tmp = f
                val sid: Long = if (chosen >= 0) {
                    spaces.getOrNull(chosen)?.optLong("id", 0) ?: 0L
                } else {
                    KbApi.personalShare().optLong("id", 0)
                }
                if (sid <= 0L) throw IllegalStateException("还没有可用的空间，请先离线识别或在网页端建一个空间")
                val res = KbApi.ocrShareDoc(sid, f, "image/jpeg", persist = false)
                val text = htmlToPlainText(res.optString("content"))
                if (text.isBlank()) throw IllegalStateException("没有识别出文字，换张更清晰的图试试")
                ocrText = text
                ocrSource = "在线识别"
                stage = "review"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                ocrError = (e.message ?: "在线识别失败") + "（可改用离线识别）"
            } finally {
                tmp?.let { runCatching { it.delete() } }
                ocrLoading = false
            }
        }
    }

    fun save() {
        if (saving) return
        val sid = if (chosen >= 0) spaces.getOrNull(chosen)?.optLong("id", 0) else -1L
        scope.launch {
            saving = true
            try {
                val target: Long = if (sid != null && sid > 0) sid else KbApi.personalShare().optLong("id", 0)
                val title = ocrText.lineSequence().firstOrNull { it.isNotBlank() }
                    ?.take(24)?.ifBlank { null }
                    ?: "拍照文档 " + SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())
                val paragraphs = ocrText.split(Regex("\n{2,}"))
                    .filter { it.isNotBlank() }
                    .joinToString("") { "<p>${it.replace("\n", "<br>")}</p>" }
                KbApi.createShareDoc(target, title, paragraphs.ifBlank { "<p></p>" })
                doneMsg = "已保存到「${spaces.getOrNull(chosen)?.optString("name").orEmpty().ifBlank { "我的文档" }}」"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "保存失败（已存为离线草稿）"
                com.kb.kbplatform.shell.data.DraftStore.enqueue(
                    ctx, if (chosen >= 0) spaces.getOrNull(chosen)?.optLong("id", 0) else null,
                    ocrText.lineSequence().firstOrNull { it.isNotBlank() }?.take(24) ?: "拍照文档", ocrText
                )
            } finally {
                saving = false
            }
        }
    }

    val activeCrop = cropSource
    if (activeCrop != null) {
        PerspectiveCropScreen(
            bitmap = activeCrop,
            onCancel = {
                if (activeCrop !== photo && !activeCrop.isRecycled) activeCrop.recycle()
                cropSource = null
            },
            onApply = { warped ->
                if (activeCrop !== photo && activeCrop !== warped && !activeCrop.isRecycled) activeCrop.recycle()
                photo = warped
                rotation = 0
                cropSource = null
            },
        )
        return
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(title = "拍照建文档", onBack = if (stage == "pick") onDone else {
            { stage = if (stage == "review") "preview" else "pick" }
        })

        when {
            doneMsg.isNotEmpty() -> {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(70.dp))
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(KbGreen.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.CheckCircle, null, tint = KbGreen, modifier = Modifier.size(36.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(doneMsg, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(22.dp))
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = {
                            doneMsg = ""; photo = null; rotation = 0; enhance = false; ocrText = ""; stage = "pick"
                        }, modifier = Modifier.weight(1f)) { Text("再来一张") }
                        Button(onClick = onDone, modifier = Modifier.weight(1f)) { Text("完成") }
                    }
                }
            }
            stage == "pick" -> {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(KbBlue.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.DocumentScanner, null, tint = KbBlue, modifier = Modifier.size(38.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("把纸质资料拍下来，识别成文档（离线 / 在线都行）", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(26.dp))
                    com.kb.kbplatform.shell.ui.common.KbButton(text = "拍 照", modifier = Modifier.fillMaxWidth(), onClick = {
                        photoError = ""
                        takePhoto()
                    })
                    if (photoError.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(photoError, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    KbButton(text = "从相册选择", modifier = Modifier.fillMaxWidth(), ghost = true, onClick = {
                        galleryLauncher.launch("image/*")
                    })
                    Spacer(Modifier.height(12.dp))
                    com.kb.kbplatform.shell.ui.common.KbButton(
                        text = "多页扫描（旋转/滤镜/PDF）",
                        modifier = Modifier.fillMaxWidth(),
                        ghost = true,
                        onClick = { openRoute("scan") }
                    )
                }
            }
            stage == "preview" -> {
                val bmp = displayPhoto
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    if (bmp != null) {
                        Image(
                            bmp.asImageBitmap(), null,
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Fit
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    // 预处理工具条：旋转 90° + 透视拉直 + 轻量文档增强
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val btnPad = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        OutlinedButton(
                            enabled = !ocrLoading,
                            onClick = { rotation = (rotation + 90) % 360 },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = btnPad,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.RotateRight, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (rotation == 0) "旋转" else "${rotation}°", fontSize = 12.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            enabled = !ocrLoading && photo != null,
                            onClick = {
                                val base = photo ?: return@OutlinedButton
                                cropSource = LocalOcr.rotate(base, rotation)
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = btnPad,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Crop, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("拉直", fontSize = 12.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            enabled = !ocrLoading,
                            onClick = { enhance = !enhance },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = btnPad,
                            colors = if (enhance) androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                                containerColor = KbBlue.copy(alpha = 0.1f),
                                contentColor = KbBlue,
                            ) else androidx.compose.material3.ButtonDefaults.outlinedButtonColors(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.AutoFixHigh, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (enhance) "已增强" else "增强", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    if (ocrError.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(ocrError, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(10.dp))
                    KbButton(
                        text = if (ocrLoading) "识别中…" else "在线识别（更准，需联网）",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !ocrLoading,
                        onClick = { startOnlineOcr() }
                    )
                    Spacer(Modifier.height(8.dp))
                    KbButton(
                        text = if (ocrLoading) "识别中…" else "离线识别（不传图，离线可用）",
                        modifier = Modifier.fillMaxWidth(),
                        ghost = true,
                        enabled = !ocrLoading,
                        onClick = { startOcr() }
                    )
                }
            }
            else -> {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (ocrLoading) "正在重新识别…"
                            else if (ocrSource.isNotEmpty()) "$ocrSource · ${ocrText.length} 字"
                            else "识别结果（${ocrText.length} 字）",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (photo != null) {
                            val isOnline = ocrSource.startsWith("在线")
                            TextButton(
                                enabled = !ocrLoading && !saving,
                                onClick = { if (isOnline) startOcr() else startOnlineOcr() },
                            ) {
                                Text(if (isOnline) "切离线重识" else "切在线重识", fontSize = 12.sp)
                            }
                        }
                        TextButton(
                            enabled = ocrText.isNotBlank() && !ocrLoading,
                            onClick = {
                                clipboard.setText(AnnotatedString(ocrText))
                                copiedTip = true
                            },
                        ) {
                            Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (copiedTip) "已复制" else "复制", fontSize = 12.sp)
                        }
                    }
                    if (ocrError.isNotEmpty()) {
                        Text(
                            ocrError,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    OutlinedTextField(
                        value = ocrText,
                        onValueChange = { ocrText = it; copiedTip = false },
                        minLines = 8,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clickable { showPicker = true }
                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Text("存入空间：", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            spaces.getOrNull(chosen)?.optString("name").orEmpty().ifBlank { "我的文档（默认）" },
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.CenterEnd)
                        )
                    }
                    if (error.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    KbButton(text = if (saving) "保存中…" else "保存为文档", modifier = Modifier.fillMaxWidth(), enabled = !saving, onClick = {
                        save()
                    })
                }
            }
        }
    }

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("选择目标空间") },
            text = {
                Column {
                    spaces.forEachIndexed { i, s ->
                        Text(
                            s.optString("name").ifBlank { "未命名空间" },
                            fontSize = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { chosen = i; showPicker = false }
                                .padding(vertical = 10.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("取消") } }
        )
    }
}

/** 服务端 OCR 返回的是 `<p>…</p><br>` 形式的 HTML，这里转回纯文本给可编辑框用。 */
private fun htmlToPlainText(html: String): String {
    if (html.isBlank()) return ""
    return html
        .replace(Regex("(?i)<br\\s*/?>"), "\n")
        .replace(Regex("(?i)</p\\s*>"), "\n\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&amp;", "&")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}
