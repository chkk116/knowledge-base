/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.scan

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.runtime.Composable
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
import com.kb.kbplatform.shell.data.PdfTools
import com.kb.kbplatform.shell.data.SearchablePdfWriter
import com.kb.kbplatform.shell.ui.common.KbButton
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbBlue
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 扫描编辑器（对标 MobileScanEditor 的多页扫描能力，原生实现，全程离线）：
 * 多页添加（拍照 / 相册 / 导入已有 PDF）→ 逐页旋转 90° / 拉直 / 滤镜（原图/灰度/黑白增强）/ 前后移动 / 删除 →
 * 导出：多页合成 PDF（android.graphics.pdf，存 Documents）→ 打开 / 系统打印 / 分享；或上传图片建文档。
 */
private data class ScanPage(val id: Long, val bitmap: Bitmap, val rotation: Int, val filter: Int)
// filter: 0 原图 / 1 灰度 / 2 黑白增强 / 3 去阴影（局部分块光照归一化）

/** PDF 页宽（A4 300dpi 约 2480px，这里沿用 Web 端的 1240，高度按图片比例算） */
private const val PDF_PAGE_WIDTH = 1240
/** 缩略图长边像素：64dp 在 3x 屏约 192px，再大只是白占内存 */
private const val THUMB_MAX_PX = 192
/** 编辑器总页数上限（拍照 + 相册 + 导入 PDF 合计），防止低端机内存打爆 */
private const val MAX_TOTAL_PAGES = 40

@Composable
fun ScanEditorScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var pages by remember { mutableStateOf<List<ScanPage>>(emptyList()) }
    var current by remember { mutableIntStateOf(-1) }   // 当前编辑页下标
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var cropPageIdx by remember { mutableIntStateOf(-1) }
    var annotateSource by remember { mutableStateOf<Bitmap?>(null) }
    var annotatePageIdx by remember { mutableIntStateOf(-1) }
    var busy by remember { mutableStateOf(false) }
    var ocrBusy by remember { mutableStateOf(false) }
    var ocrProgress by remember { mutableStateOf("") }
    var ocrText by remember { mutableStateOf("") }
    var ocrTitle by remember { mutableStateOf("") }
    var ocrCopied by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var pdfReady by remember { mutableStateOf<File?>(null) }
    // 生成 PDF 时的页面签名（含模式/id/旋转/滤镜/顺序）：页面或选项改动后打印、分享会自动重新合成
    var pdfSig by remember { mutableStateOf("") }
    var searchablePdf by remember { mutableStateOf(false) }
    var pdfIsSearchable by remember { mutableStateOf(false) }
    var pdfWatermark by remember { mutableStateOf("") }
    var pdfPageNumbers by remember { mutableStateOf(false) }
    var pdfPrintColor by remember { mutableStateOf(false) }
    var pdfFileName by remember { mutableStateOf("") }
    var exportOptsOpen by remember { mutableStateOf(false) }
    var pdfProgress by remember { mutableStateOf("") }
    var importBusy by remember { mutableStateOf(false) }

    // 与 CaptureScreen 同一个坑：FileProvider 只做路径映射、不会创建目录，
    // `cacheDir/web_capture` 不存在时相机写不进去（回调收不到 RESULT_OK），
    // 表现就是「能调起相机、拍完什么都没发生」；相册走 GetContent，所以一直正常。
    // 顺带每次拍照都新建文件名，避免覆盖同一个文件时个别相机写失败。
    var pendingCapture by remember { mutableStateOf<File?>(null) }
    var photoMsg by remember { mutableStateOf("") }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        val f = pendingCapture
        if (r.resultCode != Activity.RESULT_OK || f == null) {
            photoMsg = "没有拿到照片（相机可能没有保存），请重试"
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                try { ImageDecode.decodeScaled(f) } finally { runCatching { f.delete() } }
            }
            if (bmp == null) {
                photoMsg = "照片读取失败（文件为空），请重试"
            } else {
                photoMsg = ""
                pages = pages + ScanPage(System.currentTimeMillis(), bmp, 0, 0)
                if (current < 0) current = 0
            }
        }
    }

    fun takePhoto() {
        // mkdirs() 返回 false 也可能只是目录已存在，所以不看返回值，直接校验目录真的建出来了
        val dir = runCatching { File(ctx.cacheDir, "web_capture").apply { mkdirs() } }.getOrNull()
            ?.takeIf { it.isDirectory }
        if (dir == null) {
            photoMsg = "临时目录不可用，无法拍照"
            return
        }
        val f = File(dir, "scan_${System.currentTimeMillis()}.jpg")
        pendingCapture = f
        runCatching {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            cameraLauncher.launch(
                Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    // 部分厂商相机只从 ClipData 取授权（见 CaptureScreen 同处注释）
                    clipData = android.content.ClipData.newRawUri("", uri)
                    addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            )
        }.onFailure { photoMsg = "没有可用的相机应用" }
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
                    photoMsg = ""
                    pages = pages + ScanPage(System.currentTimeMillis(), bmp, 0, 0)
                    if (current < 0) current = 0
                } else {
                    // 与拍照路径保持一致：解码失败要给提示，否则点了「相册添加」什么都不发生
                    photoMsg = "图片读取失败（可能不是支持的图片格式），请重试"
                }
            }
        }
    }

    // 导入已有 PDF：系统 PdfRenderer 逐页渲染为图片页，之后可与拍照页混排、调序、增强、打印
    val pdfImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val room = MAX_TOTAL_PAGES - pages.size
        if (room <= 0) {
            photoMsg = "最多 $MAX_TOTAL_PAGES 页，请先导出或删除部分页面"
            return@rememberLauncherForActivityResult
        }
        importBusy = true
        photoMsg = ""
        scope.launch {
            try {
                val r = PdfTools.importPages(ctx, uri, minOf(room, PdfTools.MAX_IMPORT_PAGES))
                if (r.pages.isEmpty()) {
                    photoMsg = "该 PDF 没有可导入的页面"
                } else {
                    val base = System.currentTimeMillis()
                    val startIdx = pages.size
                    pages = pages + r.pages.mapIndexed { i, b -> ScanPage(base + i, b, 0, 0) }
                    current = startIdx
                    msg = if (r.truncated) {
                        "已导入前 ${r.pages.size} 页（原文件共 ${r.totalPages} 页，超出单次上限）"
                    } else {
                        "已导入 ${r.pages.size} 页，可调整顺序、旋转、增强后重新导出或打印"
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                photoMsg = e.message ?: "PDF 导入失败"
            } finally {
                importBusy = false
            }
        }
    }

    fun currentPage(): ScanPage? = pages.getOrNull(current)

    fun pageSignature(): String =
        "${if (searchablePdf) "S" else "I"}:${pdfWatermark.trim()}:${if (pdfPageNumbers) 1 else 0}:${pdfFileName.trim()}:" +
            pages.joinToString("|") { "${it.id}:${it.rotation}:${it.filter}" }

    /** 当前页前移 / 后移一位（dir = -1 / +1） */
    fun moveCurrent(dir: Int) {
        val from = current
        val to = from + dir
        if (from !in pages.indices || to !in pages.indices) return
        pages = pages.toMutableList().also {
            val tmp = it[from]; it[from] = it[to]; it[to] = tmp
        }
        current = to
    }

    fun rotateCurrent() {
        val idx = current
        val p = pages.getOrNull(idx) ?: return
        pages = pages.toMutableList().also {
            it[idx] = p.copy(rotation = (p.rotation + 90) % 360)
        }
    }

    fun cycleFilter() {
        val idx = current
        val p = pages.getOrNull(idx) ?: return
        pages = pages.toMutableList().also {
            it[idx] = p.copy(filter = (p.filter + 1) % 4)
        }
    }

    fun deleteCurrent() {
        pages = pages.filterIndexed { i, _ -> i != current }
        current = if (current >= pages.size) pages.size - 1 else current
    }

    /**
     * 旋转 + 滤镜渲染。[maxWidth] > 0 时按比例降采样（缩略图用）：
     * 64dp 的格子没必要拿 2600px 的位图去画，全尺寸位图在低端机上很吃内存。
     * ⚠️ 无损变换（rotation=0 且不缩放）时 createBitmap 会直接返回源位图本身，
     * 调用方 recycle 前必须判同一性，否则会把页面原图回收掉。
     */
    fun renderPage(p: ScanPage, maxWidth: Int = 0): Bitmap {
        val src = p.bitmap
        val scale = if (maxWidth > 0 && src.width > maxWidth) maxWidth.toFloat() / src.width else 1f
        val m = android.graphics.Matrix().apply {
            postRotate(p.rotation.toFloat())
            if (scale != 1f) postScale(scale, scale)
        }
        // createBitmap 会按矩阵算包围盒并把内容平移回 (0,0)：旋转/降采样一步到位，不留中间位图
        val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (p.filter == 0) return rotated
        if (p.filter == 3) {
            val clean = LocalOcr.enhanceForDocument(rotated)
            if (rotated !== src && rotated !== clean) rotated.recycle()
            return clean
        }
        val out = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(
                when (p.filter) {
                    1 -> ColorMatrix().apply { setSaturation(0f) }                       // 灰度
                    else -> ColorMatrix(
                        floatArrayOf(
                            1.3f, 0f, 0f, 0f, -40f,
                            0f, 1.3f, 0f, 0f, -40f,
                            0f, 0f, 1.3f, 0f, -40f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )                                                                   // 黑白增强（高对比）
                }
            )
        }
        canvas.drawBitmap(rotated, 0f, 0f, paint)
        // 像素已经画进 out（软件位图是复制不是引用），中间位图立刻回收
        if (rotated !== src) rotated.recycle()
        return out
    }

    /** 合成 PDF 文件（支持普通图片 PDF、离线 OCR 双层可搜索 PDF、斜纹水印与页码）；返回文件并记录页面签名 */
    suspend fun buildPdf(): File {
        val snapshot = pages
        val wantSearchable = searchablePdf
        val wmText = pdfWatermark.trim()
        val wantPageNo = pdfPageNumbers
        val fileStem = PdfTools.sanitizeFileStem(pdfFileName)
        val sig = pageSignature()
        val file = try {
            if (wantSearchable) {
                val inputs = ArrayList<SearchablePdfWriter.PdfPageInput>(snapshot.size)
                for ((i, p) in snapshot.withIndex()) {
                    pdfProgress = "生成可搜索 PDF (${i + 1}/${snapshot.size})…"
                    val (scaled, ownsScaled) = withContext(Dispatchers.Default) {
                        val bmp = renderPage(p)
                        val w = PDF_PAGE_WIDTH
                        val h = (bmp.height * (PDF_PAGE_WIDTH.toFloat() / bmp.width.coerceAtLeast(1)))
                            .toInt().coerceAtLeast(1)
                        val s = Bitmap.createScaledBitmap(bmp, w, h, true)
                        if (bmp !== p.bitmap && bmp !== s && !bmp.isRecycled) bmp.recycle()
                        s to (s !== p.bitmap)
                    }
                    var decorated: Bitmap? = null
                    try {
                        // 先做 OCR（此时无水印干扰，且黑框脱敏已烧录进 scaled，不会泄漏脱敏内容）
                        val lines = LocalOcr.recognizeWithBoxes(ctx, scaled, enhance = false)
                        val finalBmp = if (wmText.isNotEmpty() || wantPageNo) {
                            withContext(Dispatchers.Default) {
                                val copy = scaled.copy(Bitmap.Config.ARGB_8888, true) ?: scaled
                                if (copy !== scaled) decorated = copy
                                PdfTools.drawDecorations(
                                    Canvas(copy), copy.width, copy.height,
                                    wmText, i, snapshot.size, wantPageNo,
                                )
                                copy
                            }
                        } else {
                            scaled
                        }
                        val jpeg = withContext(Dispatchers.IO) {
                            ByteArrayOutputStream().also { baos ->
                                finalBmp.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                            }.toByteArray()
                        }
                        inputs.add(SearchablePdfWriter.PdfPageInput(jpeg, finalBmp.width, finalBmp.height, lines))
                    } finally {
                        decorated?.let { if (!it.isRecycled) it.recycle() }
                        if (ownsScaled && !scaled.isRecycled) scaled.recycle()
                    }
                }
                withContext(Dispatchers.IO) {
                    val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "scan").apply { mkdirs() }
                    val out = File(dir, "$fileStem.pdf")
                    FileOutputStream(out).use { SearchablePdfWriter.write(inputs, it) }
                    out
                }
            } else {
                withContext(Dispatchers.IO) {
                    val doc = PdfDocument()
                    // 渲染/缩放出来的临时位图：PDF 在 writeTo/close 时才真正光栅化，提前 recycle 会导出空白页
                    val temps = ArrayList<Bitmap>()
                    val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "scan").apply { mkdirs() }
                    val out = File(dir, "$fileStem.pdf")
                    try {
                        snapshot.forEachIndexed { i, p ->
                            val bmp = renderPage(p)
                            if (bmp !== p.bitmap) temps.add(bmp)
                            val w = PDF_PAGE_WIDTH
                            val h = (bmp.height * (PDF_PAGE_WIDTH.toFloat() / bmp.width.coerceAtLeast(1)))
                                .toInt().coerceAtLeast(1)
                            val pageInfo = PdfDocument.PageInfo.Builder(w, h, i + 1).create()
                            val page = doc.startPage(pageInfo)
                            val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
                            if (scaled !== bmp) temps.add(scaled)
                            page.canvas.drawBitmap(scaled, 0f, 0f, null)
                            if (wmText.isNotEmpty() || wantPageNo) {
                                PdfTools.drawDecorations(page.canvas, w, h, wmText, i, snapshot.size, wantPageNo)
                            }
                            doc.finishPage(page)
                        }
                        FileOutputStream(out).use { doc.writeTo(it) }
                        out
                    } finally {
                        doc.close()                          // 失败路径也要关：否则页面资源不释放、文件是空的
                        temps.forEach { if (!it.isRecycled) it.recycle() }
                    }
                }
            }
        } finally {
            pdfProgress = ""
        }
        pdfReady = file
        pdfSig = sig
        pdfIsSearchable = wantSearchable
        return file
    }

    /** 已生成且页面未改动就复用，否则重新合成 */
    suspend fun freshPdf(): File {
        val f = pdfReady
        return if (f != null && f.exists() && pdfSig == pageSignature()) f else buildPdf()
    }

    fun exportPdf() {
        if (pages.isEmpty() || busy) return
        busy = true
        scope.launch {
            try {
                buildPdf()
                msg = ""
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "PDF 导出失败"
            } finally {
                busy = false
            }
        }
    }

    /** 打印 / 分享：先确保 PDF 是当前页面的最新版本 */
    fun withFreshPdf(action: String, block: (File) -> Boolean) {
        if (pages.isEmpty() || busy) return
        busy = true
        scope.launch {
            try {
                val f = freshPdf()
                if (!block(f)) msg = if (action == "print") "当前设备不支持系统打印" else "没有可用的分享应用"
                else msg = ""
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "PDF 生成失败"
            } finally {
                busy = false
            }
        }
    }

    fun saveAsDoc() {
        if (pages.isEmpty() || busy) return
        busy = true
        scope.launch {
            var tmp: File? = null
            try {
                val page = pages.first()
                val f = withContext(Dispatchers.IO) {
                    // 渲染整页（全尺寸位图 + 一次 draw）是重活，别放在主线程上卡一下
                    val first = renderPage(page)
                    try {
                        val dir = File(ctx.cacheDir, "web_capture").apply { mkdirs() }
                        val out = File(dir, "scan_${System.currentTimeMillis()}.jpg")
                        FileOutputStream(out).use {
                            first.compress(Bitmap.CompressFormat.JPEG, 88, it)
                        }
                        out
                    } finally {
                        if (first !== page.bitmap) first.recycle()
                    }
                }
                tmp = f
                val up = KbApi.uploadFile(f, "image/jpeg")
                val imgUrl = up.optJSONObject("data")?.optString("url") ?: up.optString("url")
                if (imgUrl.isBlank()) throw IllegalStateException("上传失败")
                val sid = KbApi.personalShare().optLong("id", 0)
                KbApi.createShareDoc(
                    sid,
                    "扫描件 " + SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date()),
                    "<p><img src=\"$imgUrl\" style=\"max-width:100%\"/></p><p>共 ${pages.size} 页扫描，PDF 已在本地 Documents/scan 目录。</p>"
                )
                msg = "已保存到我的文档"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "保存失败"
            } finally {
                runCatching { tmp?.delete() }
                busy = false
            }
        }
    }

    /** 离线识别单页或全部页文字/表格（复用当前旋转与滤镜） */
    fun runOfflineOcr(allPages: Boolean, tableMode: Boolean = false) {
        val targets = if (allPages) {
            pages.mapIndexed { idx, p -> idx to p }
        } else {
            val idx = current
            val p = pages.getOrNull(idx) ?: return
            listOf(idx to p)
        }
        if (targets.isEmpty() || ocrBusy || busy) return
        ocrBusy = true
        ocrCopied = false
        msg = ""
        scope.launch {
            try {
                val parts = ArrayList<String>()
                for ((step, pair) in targets.withIndex()) {
                    val (pageIdx, page) = pair
                    ocrProgress = if (targets.size > 1) "离线识别中 (${step + 1}/${targets.size})…" else if (tableMode) "离线识表中…" else "离线识别中…"
                    val rendered = withContext(Dispatchers.Default) { renderPage(page) }
                    val text = try {
                        // 已在 renderPage 应用过用户所选滤镜，这里直接传 enhance = false
                        LocalOcr.recognize(ctx, rendered, enhance = false, tableMode = tableMode)
                    } finally {
                        if (rendered !== page.bitmap && !rendered.isRecycled) rendered.recycle()
                    }
                    if (text.isNotBlank()) {
                        parts.add(if (targets.size > 1) "【第 ${pageIdx + 1} 页】\n$text" else text)
                    }
                }
                if (parts.isEmpty()) {
                    msg = "未识别出文字，可尝试切换滤镜「增强 / 去阴影」或旋转方向后重试"
                } else {
                    ocrText = parts.joinToString("\n\n")
                    val modeTag = if (tableMode) "离线识表" else "离线识别"
                    ocrTitle = if (targets.size > 1) "$modeTag（共 ${targets.size} 页）" else "$modeTag（第 ${targets.first().first + 1} 页）"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "离线识别失败"
            } finally {
                ocrBusy = false
                ocrProgress = ""
            }
        }
    }

    /** 把离线识别出的文字直接保存为个人文档 */
    fun saveOcrTextAsDoc() {
        val content = ocrText.trim()
        if (content.isBlank() || busy) return
        busy = true
        msg = ""
        scope.launch {
            try {
                val sid = KbApi.personalShare().optLong("id", 0)
                if (sid <= 0L) throw IllegalStateException("还没有可用空间")
                val title = "扫描识字 " + SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())
                val html = content.split("\n\n").joinToString("") { p ->
                    val esc = p.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    "<p>${esc.replace("\n", "<br/>")}</p>"
                }
                KbApi.createShareDoc(sid, title, html)
                msg = "识别文字已保存到我的文档"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                msg = e.message ?: "保存失败"
            } finally {
                busy = false
            }
        }
    }

    val activeAnnotate = annotateSource
    if (activeAnnotate != null && annotatePageIdx in pages.indices) {
        val originBmp = pages[annotatePageIdx].bitmap
        PdfAnnotateScreen(
            bitmap = activeAnnotate,
            onCancel = {
                if (activeAnnotate !== originBmp && !activeAnnotate.isRecycled) activeAnnotate.recycle()
                annotateSource = null
                annotatePageIdx = -1
            },
            onApply = { marked ->
                if (activeAnnotate !== originBmp && activeAnnotate !== marked && !activeAnnotate.isRecycled) {
                    activeAnnotate.recycle()
                }
                val idx = annotatePageIdx
                pages.getOrNull(idx)?.let { p ->
                    pages = pages.toMutableList().also {
                        // renderPage 已把旋转和滤镜烘进位图，回写后重置 rotation/filter 避免二次叠加
                        it[idx] = p.copy(id = System.currentTimeMillis(), bitmap = marked, rotation = 0, filter = 0)
                    }
                }
                annotateSource = null
                annotatePageIdx = -1
            },
        )
        return
    }

    val activeCrop = cropSource
    if (activeCrop != null && cropPageIdx in pages.indices) {
        val originBmp = pages[cropPageIdx].bitmap
        PerspectiveCropScreen(
            bitmap = activeCrop,
            onCancel = {
                if (activeCrop !== originBmp && !activeCrop.isRecycled) activeCrop.recycle()
                cropSource = null
                cropPageIdx = -1
            },
            onApply = { warped ->
                if (activeCrop !== originBmp && activeCrop !== warped && !activeCrop.isRecycled) activeCrop.recycle()
                val idx = cropPageIdx
                pages.getOrNull(idx)?.let { p ->
                    pages = pages.toMutableList().also {
                        it[idx] = p.copy(id = System.currentTimeMillis(), bitmap = warped, rotation = 0)
                    }
                }
                cropSource = null
                cropPageIdx = -1
            },
        )
        return
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(title = "扫描", onBack = onDone)

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // —— 当前页预览 ——
            val cur = currentPage()
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (cur == null) {
                    Text("拍照、相册添加，或导入已有 PDF 开始处理", fontSize = 13.sp, color = KbBlue)
                } else {
                    // 组合期直接调 renderPage 的话每次重组都要重算一遍全尺寸位图（还会频繁 GC 抖动），
                    // 只有页面/旋转/滤镜变了才重渲染
                    val preview = remember(cur.id, cur.rotation, cur.filter) { renderPage(cur) }
                    Image(
                        preview.asImageBitmap(), null,
                        Modifier.fillMaxSize().padding(8.dp),
                        contentScale = ContentScale.Fit
                    )
                    Text(
                        "${current + 1} / ${pages.size}",
                        fontSize = 11.sp, color = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .background(Color(0x99000000), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            // —— 页面缩略条 ——
            if (pages.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(pages.size) { i ->
                        val p = pages[i]
                        // 缩略图一样要缓存，并且按 THUMB_MAX_PX 降采样：64dp 的格子不需要 2600px 的位图
                        val thumb = remember(p.id, p.rotation, p.filter) { renderPage(p, THUMB_MAX_PX) }
                        Box(
                            Modifier
                                .size(64.dp)
                                .background(
                                    if (i == current) KbBlue else MaterialTheme.colorScheme.surfaceVariant,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { current = i }
                                .padding(2.dp)
                        ) {
                            Image(
                                thumb.asImageBitmap(), null,
                                Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Text(
                                "${i + 1}",
                                fontSize = 10.sp,
                                color = Color.White,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(2.dp)
                                    .background(Color(0x99000000), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }

            // —— 页面操作 ——
            if (cur != null) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val btnPad = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    OutlinedButton(
                        enabled = !ocrBusy,
                        onClick = { rotateCurrent() },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("旋转", fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        enabled = !ocrBusy,
                        onClick = {
                            cropPageIdx = current
                            cropSource = LocalOcr.rotate(cur.bitmap, cur.rotation)
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.Crop, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("拉直", fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        enabled = !ocrBusy,
                        onClick = { cycleFilter() },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.AutoFixHigh, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(listOf("原图", "灰度", "增强", "去阴影")[cur.filter], fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        enabled = !ocrBusy,
                        onClick = { deleteCurrent() },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.DeleteOutline, null, tint = KbRed, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("删除", fontSize = 11.5.sp, color = KbRed, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val movePad = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    OutlinedButton(
                        enabled = !ocrBusy && !busy,
                        onClick = {
                            annotatePageIdx = current
                            annotateSource = renderPage(cur)
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = movePad,
                        modifier = Modifier.weight(if (pages.size > 1) 1.3f else 1f),
                    ) {
                        Icon(Icons.Filled.Draw, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(if (pages.size > 1) "批注 / 脱敏" else "批注 / 脱敏 / 签名", fontSize = 11.5.sp, maxLines = 1)
                    }
                    if (pages.size > 1) {
                        OutlinedButton(
                            enabled = current > 0 && !ocrBusy && !busy,
                            onClick = { moveCurrent(-1) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = movePad,
                            modifier = Modifier.weight(0.9f),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, modifier = Modifier.size(16.dp))
                            Text("前移", fontSize = 11.5.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            enabled = current < pages.lastIndex && !ocrBusy && !busy,
                            onClick = { moveCurrent(1) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = movePad,
                            modifier = Modifier.weight(0.9f),
                        ) {
                            Text("后移", fontSize = 11.5.sp, maxLines = 1)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val ocrPad = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    OutlinedButton(
                        enabled = !ocrBusy && !busy,
                        onClick = { runOfflineOcr(allPages = false, tableMode = false) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = ocrPad,
                        modifier = Modifier.weight(1.2f),
                    ) {
                        Icon(Icons.Filled.DocumentScanner, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(if (ocrBusy) ocrProgress.ifBlank { "识别中…" } else "识字", fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        enabled = !ocrBusy && !busy,
                        onClick = { runOfflineOcr(allPages = false, tableMode = true) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = ocrPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("识表", fontSize = 11.5.sp, maxLines = 1)
                    }
                    if (pages.size > 1) {
                        OutlinedButton(
                            enabled = !ocrBusy && !busy,
                            onClick = { runOfflineOcr(allPages = true, tableMode = false) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = ocrPad,
                            modifier = Modifier.weight(1.2f),
                        ) {
                            Text("识别全部 ${pages.size} 页", fontSize = 11.5.sp, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val addPad = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                OutlinedButton(
                    enabled = !busy && !ocrBusy && !importBusy,
                    onClick = {
                        photoMsg = ""
                        takePhoto()
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = addPad,
                    modifier = Modifier.weight(1f)
                ) { Text("拍照添加", fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(
                    enabled = !busy && !ocrBusy && !importBusy,
                    onClick = { galleryLauncher.launch("image/*") },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = addPad,
                    modifier = Modifier.weight(1f)
                ) { Text("相册添加", fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(
                    enabled = !busy && !ocrBusy && !importBusy,
                    onClick = { pdfImportLauncher.launch(arrayOf("application/pdf")) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = addPad,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.PictureAsPdf, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(if (importBusy) "导入中…" else "导入 PDF", fontSize = 12.sp, maxLines = 1)
                }
            }
            if (photoMsg.isNotEmpty()) {
                Text(
                    photoMsg,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            Spacer(Modifier.height(12.dp))
            // 折叠式导出与打印选项：默认一行摘要保持清爽，展开可调双层识字 / 水印 / 页码 / 彩打 / 文件名
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val summary = buildList {
                    add(if (searchablePdf) "双层可搜索" else "普通 PDF")
                    add(if (pdfPrintColor) "彩色打印" else "黑白省墨")
                    if (pdfWatermark.isNotBlank()) add("水印")
                    if (pdfPageNumbers) add("页码")
                }.joinToString(" · ")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !busy && !ocrBusy) { exportOptsOpen = !exportOptsOpen },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("导出与打印选项", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Text(summary, fontSize = 11.sp, color = KbTextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        if (exportOptsOpen) "收起" else "设置",
                        fontSize = 12.sp,
                        color = KbBlue,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (exportOptsOpen) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !busy && !ocrBusy) { searchablePdf = !searchablePdf },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("可搜索双层 PDF（离线识字叠加）", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text("导出后可选中复制与搜索（脱敏黑框不会泄漏）", fontSize = 10.5.sp, color = KbTextDim)
                        }
                        androidx.compose.material3.Switch(
                            checked = searchablePdf,
                            enabled = !busy && !ocrBusy,
                            onCheckedChange = { searchablePdf = it },
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !busy && !ocrBusy) { pdfPageNumbers = !pdfPageNumbers },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("底部显示页码（第 X / N 页）", fontSize = 12.sp, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(
                            checked = pdfPageNumbers,
                            enabled = !busy && !ocrBusy,
                            onCheckedChange = { pdfPageNumbers = it },
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !busy && !ocrBusy) { pdfPrintColor = !pdfPrintColor },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("彩色打印", fontSize = 12.sp)
                            Text("关闭时默认黑白省墨，开启可保留红章与彩色批注", fontSize = 10.5.sp, color = KbTextDim)
                        }
                        androidx.compose.material3.Switch(
                            checked = pdfPrintColor,
                            enabled = !busy && !ocrBusy,
                            onCheckedChange = { pdfPrintColor = it },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = pdfFileName,
                        onValueChange = { pdfFileName = it.take(40) },
                        singleLine = true,
                        label = { Text("PDF 文件名（选填）", fontSize = 11.5.sp) },
                        placeholder = { Text("留空自动按时间命名", fontSize = 11.5.sp) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = pdfWatermark,
                        onValueChange = { pdfWatermark = it.take(32) },
                        singleLine = true,
                        label = { Text("斜纹水印（选填）", fontSize = 11.5.sp) },
                        placeholder = { Text("如：内部资料 禁止外传", fontSize = 11.5.sp) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("内部资料", "仅供查阅", "清空").forEach { tag ->
                            TextButton(
                                onClick = { pdfWatermark = if (tag == "清空") "" else tag },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) { Text(tag, fontSize = 11.sp) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            KbButton(
                text = when {
                    busy -> pdfProgress.ifBlank { "处理中…" }
                    searchablePdf -> "导出可搜索 PDF（${pages.size} 页）"
                    else -> "导出 PDF（${pages.size} 页）"
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = pages.isNotEmpty() && !busy && !ocrBusy && !importBusy,
                onClick = { exportPdf() }
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = pages.isNotEmpty() && !busy && !ocrBusy && !importBusy,
                    onClick = {
                        val job = PdfTools.sanitizeFileStem(pdfFileName)
                        withFreshPdf("print") { PdfTools.print(ctx, it, job, color = pdfPrintColor) }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Print, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (pdfPrintColor) "彩色打印" else "打印 PDF", fontSize = 12.5.sp, maxLines = 1)
                }
                OutlinedButton(
                    enabled = pages.isNotEmpty() && !busy && !ocrBusy && !importBusy,
                    onClick = { withFreshPdf("share") { PdfTools.share(ctx, it) } },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Share, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("分享 PDF", fontSize = 12.5.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.height(10.dp))
            KbButton(
                text = if (busy) "处理中…" else "上传首页建文档",
                modifier = Modifier.fillMaxWidth(),
                ghost = true,
                enabled = pages.isNotEmpty() && !busy && !ocrBusy && !importBusy,
                onClick = { saveAsDoc() }
            )
            if (ocrText.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                KbCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${ocrTitle.ifBlank { "离线识别结果" }} · ${ocrText.length} 字",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(ocrText))
                                ocrCopied = true
                            }) {
                                Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (ocrCopied) "已复制" else "复制", fontSize = 12.sp)
                            }
                            TextButton(onClick = { ocrText = ""; ocrCopied = false }) {
                                Text("收起", fontSize = 12.sp)
                            }
                        }
                        OutlinedTextField(
                            value = ocrText,
                            onValueChange = { ocrText = it; ocrCopied = false },
                            minLines = 4,
                            maxLines = 10,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        KbButton(
                            text = if (busy) "保存中…" else "保存识别文字为文档",
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && !ocrBusy && ocrText.isNotBlank(),
                            onClick = { saveOcrTextAsDoc() },
                        )
                    }
                }
            }
            if (msg.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(msg, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            pdfReady?.let { f ->
                val stale = pdfSig.isNotEmpty() && pdfSig != pageSignature()
                Spacer(Modifier.height(8.dp))
                KbCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            when {
                                stale -> "PDF 已生成（设置或页面有改动，点打印/分享将自动更新）"
                                pdfIsSearchable -> "已生成双层可搜索 PDF（可选中/检索文字）"
                                else -> "PDF 已生成"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(f.absolutePath, fontSize = 10.sp, color = KbTextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, "application/pdf")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }.onFailure {
                                    Toast.makeText(ctx, "没有可用的 PDF 查看器", Toast.LENGTH_SHORT).show()
                                }
                            }) { Text("打开查看", fontSize = 12.sp) }
                            TextButton(
                                enabled = !busy && pages.isNotEmpty(),
                                onClick = {
                                    val job = PdfTools.sanitizeFileStem(pdfFileName)
                                    withFreshPdf("print") { PdfTools.print(ctx, it, job, color = pdfPrintColor) }
                                },
                            ) { Text("打印", fontSize = 12.sp) }
                            TextButton(
                                enabled = !busy && pages.isNotEmpty(),
                                onClick = { withFreshPdf("share") { PdfTools.share(ctx, it) } },
                            ) { Text("分享", fontSize = 12.sp) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun KbCard(modifier: Modifier, content: @Composable () -> Unit) {
    androidx.compose.material3.Card(
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
    ) { Box { content() } }
}
