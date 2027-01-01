/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 本地 PDF 工具（纯 Android 系统 API，零第三方依赖、完全离线）：
 *  - [importPages]：用系统 PdfRenderer 把已有 PDF 逐页渲染成位图，导入扫描编辑器后可旋转 / 调序 / 删页 / 增强 / 离线识字，再重新合成导出；
 *  - [print]：走系统 PrintManager 打印服务（无线打印机、厂商打印插件或「另存为 PDF」）；
 *  - [share]：通过 FileProvider 分享给微信 / WPS / 邮件等外部应用。
 *
 * 边界：PdfRenderer 只能「渲染」不能「改原文」——导入后每页变成图片，适合扫描件 / 签批件的重排、合并、遮挡与打印；
 * 需要改正文时，用离线识字转成可编辑文档。加密（带打开密码）的 PDF 系统渲染器不支持，会给出明确提示。
 */
object PdfTools {

    /** 单次导入页数上限：每页按 [IMPORT_PAGE_WIDTH] 渲染约 5~6MB（RGB_565），再多低端机会 OOM */
    const val MAX_IMPORT_PAGES = 30

    /** 渲染宽度与导出 PDF 页宽一致（ScanEditor 的 PDF_PAGE_WIDTH），再大只是白占内存 */
    private const val IMPORT_PAGE_WIDTH = 1240

    data class ImportResult(val pages: List<Bitmap>, val totalPages: Int, val truncated: Boolean)

    /**
     * 渲染 PDF 页面为位图。
     * @param limit 本次最多导入的页数（调用方按「编辑器剩余容量」传入）
     */
    suspend fun importPages(ctx: Context, uri: Uri, limit: Int = MAX_IMPORT_PAGES): ImportResult =
        withContext(Dispatchers.IO) {
            // PdfRenderer 需要可 seek 的 fd：部分云盘 / 下载管理器给的是管道流，先拷到缓存再打开最稳
            val dir = File(ctx.cacheDir, "web_capture").apply { mkdirs() }
            val tmp = File(dir, "import_${System.currentTimeMillis()}.pdf")
            try {
                val input = ctx.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("无法读取所选文件")
                input.use { ins -> FileOutputStream(tmp).use { ins.copyTo(it) } }
                if (tmp.length() <= 0L) throw IllegalStateException("所选 PDF 为空文件")

                val pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = try {
                    PdfRenderer(pfd)
                } catch (e: SecurityException) {
                    pfd.close()
                    throw IllegalStateException("该 PDF 已加密（需要打开密码），系统渲染器无法读取")
                } catch (e: java.io.IOException) {
                    pfd.close()
                    throw IllegalStateException("无法解析该 PDF（文件可能已损坏或不是标准 PDF）")
                }
                renderer.use { r ->
                    val total = r.pageCount
                    val take = minOf(total, limit.coerceAtLeast(0))
                    val out = ArrayList<Bitmap>(take)
                    try {
                        for (i in 0 until take) {
                            r.openPage(i).use { page ->
                                val w = IMPORT_PAGE_WIDTH
                                val h = (page.height.toFloat() * w / page.width.coerceAtLeast(1))
                                    .toInt().coerceIn(1, w * 4)
                                // PdfRenderer 只支持 ARGB_8888，且背景透明：先铺白底，否则灰度/OCR 会把透明区当黑色
                                val argb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                argb.eraseColor(Color.WHITE)
                                page.render(argb, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                // 降为 RGB_565 省一半内存（扫描件不需要透明通道）
                                val compact = argb.copy(Bitmap.Config.RGB_565, false) ?: argb
                                if (compact !== argb) argb.recycle()
                                out.add(compact)
                            }
                        }
                    } catch (e: Throwable) {
                        out.forEach { if (!it.isRecycled) it.recycle() }
                        if (e is OutOfMemoryError) throw IllegalStateException("页面太多或分辨率过高，内存不足，请分批导入")
                        throw e
                    }
                    ImportResult(out, total, total > take)
                }
            } finally {
                runCatching { tmp.delete() }
            }
        }

    /** 调起系统打印（需要 Activity 上下文才能弹出打印预览界面；color=true 保留红章/红笔彩色打印） */
    fun print(ctx: Context, file: File, jobName: String, color: Boolean = false): Boolean {
        val activity = ctx.findActivity() ?: return false
        val pm = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false
        val attrs = PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(
                if (color) PrintAttributes.COLOR_MODE_COLOR else PrintAttributes.COLOR_MODE_MONOCHROME
            )
            .build()
        pm.print(jobName, FilePrintAdapter(file, jobName), attrs)
        return true
    }

    /** 清洗自定义导出文件名（去除路径非法字符并限长；为空时回落时间戳文件名） */
    fun sanitizeFileStem(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim('.', ' ', '_')
            .take(40)
        return cleaned.ifEmpty {
            "扫描件_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}"
        }
    }

    /**
     * 在页面画布上叠加可选斜纹水印与底部页码（纯系统 Canvas 绘制，双层 PDF 须在 OCR 完成后再调用以免干扰识字）。
     */
    fun drawDecorations(
        canvas: Canvas,
        width: Int,
        height: Int,
        watermark: String,
        pageIndex: Int,
        totalPages: Int,
        showPageNumber: Boolean,
    ) {
        val wm = watermark.trim()
        if (wm.isNotEmpty()) {
            val wmSize = (width * 0.036f).coerceIn(22f, 56f)
            val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(38, 71, 85, 105)
                textSize = wmSize
                typeface = Typeface.DEFAULT_BOLD
            }
            val textW = wmPaint.measureText(wm).coerceAtLeast(wmSize * 3f)
            val stepX = (textW + width * 0.18f).coerceAtLeast(width * 0.34f)
            val stepY = (height * 0.22f).coerceAtLeast(wmSize * 4.5f)
            canvas.save()
            canvas.rotate(-28f, width * 0.5f, height * 0.5f)
            var y = -height * 0.3f
            while (y < height * 1.4f) {
                var x = -width * 0.3f
                while (x < width * 1.4f) {
                    canvas.drawText(wm, x, y, wmPaint)
                    x += stepX
                }
                y += stepY
            }
            canvas.restore()
        }
        if (showPageNumber && totalPages > 0) {
            val label = "第 ${pageIndex + 1} / $totalPages 页"
            val pnSize = (width * 0.022f).coerceIn(16f, 34f)
            val pnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(175, 71, 85, 105)
                textSize = pnSize
                textAlign = Paint.Align.CENTER
            }
            val padY = (height * 0.022f).coerceAtLeast(pnSize * 1.2f)
            canvas.drawText(label, width * 0.5f, height - padY, pnPaint)
        }
    }

    /** 分享 PDF 给外部应用（微信 / WPS / 邮件 / 网盘） */
    fun share(ctx: Context, file: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(
            Intent.createChooser(send, "分享 PDF").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrDefault(false)

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    /** 直接把已生成的 PDF 文件流给打印框架（页面已是最终版式，不做二次排版） */
    private class FilePrintAdapter(private val file: File, private val name: String) : PrintDocumentAdapter() {
        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?,
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder("$name.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .build()
            callback.onLayoutFinished(info, oldAttributes != newAttributes)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback,
        ) {
            try {
                FileInputStream(file).use { ins ->
                    FileOutputStream(destination.fileDescriptor).use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            if (cancellationSignal?.isCanceled == true) {
                                callback.onWriteCancelled()
                                return
                            }
                            val n = ins.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                    }
                }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message ?: "写入打印数据失败")
            }
        }
    }
}
