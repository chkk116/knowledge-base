/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 本地 OCR（ML Kit 中文文字识别，模型随 APK 打包，离线可用、不传图，无需 Play 服务）。
 *
 * 优化点：
 * 1. 复用单例 `TextRecognizer`，避免每次识别冷启/销毁原生模型；
 * 2. 分块背景光场估计 + 双线性归一化去阴影增强（低内存条带扫描、无 OpenCV 依赖），压平纸张折痕与斜角阴影的同时保留中文细笔画；
 * 3. 按视觉块重组段落；可选 `tableMode` 利用 ML Kit 行坐标重建 Markdown 表格，适合报销单/排班表/清单等结构化扫描件。
 */
object LocalOcr {

    @Volatile
    private var cachedClient: TextRecognizer? = null

    private fun client(): TextRecognizer {
        cachedClient?.let { return it }
        return synchronized(this) {
            cachedClient ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                .also { cachedClient = it }
        }
    }

    /** 旋转图片（90/180/270），非 0 时返回新位图 */
    fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val d = ((degrees % 360) + 360) % 360
        if (d == 0) return src
        val m = Matrix().apply { postRotate(d.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /**
     * 轻量文档去阴影增强（纯 Kotlin、条带化低内存）：
     * 1. 分块取最大亮度估算局部纸面底色（避开文字像素干扰），做两次 3×3 平滑消除块边界；
     * 2. 双线性插值逐像素做光照归一化（lum * 255 / bg），消除斜拍阴影与发黄底色；
     * 3. 柔和白点裁剪 + 轻对比度拉伸，保持中文细笔画抗锯齿边缘不糊断。
     */
    fun enhanceForDocument(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 8 || h < 8) return src
        val work = if (src.config == Bitmap.Config.ARGB_8888) src
            else src.copy(Bitmap.Config.ARGB_8888, false) ?: return src
        try {
            val step = maxOf(16, maxOf(w, h) / 48)
            val gw = (w + step - 1) / step
            val gh = (h + step - 1) / step
            val grid = IntArray(gw * gh)
            val stripH = 64
            val rowBuf = IntArray(w * minOf(stripH, h))

            // Pass 1：条带扫描，统计每个分块内的最大亮度（纸面背景近似）
            var y0 = 0
            while (y0 < h) {
                val rows = minOf(stripH, h - y0)
                work.getPixels(rowBuf, 0, w, 0, y0, w, rows)
                for (ry in 0 until rows) {
                    val gyOff = ((y0 + ry) / step) * gw
                    val pxOff = ry * w
                    var gx = 0
                    var x = 0
                    while (x < w) {
                        val endX = minOf(x + step, w)
                        var localMax = grid[gyOff + gx]
                        for (px in x until endX) {
                            val c = rowBuf[pxOff + px]
                            val lum = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                            if (lum > localMax) localMax = lum
                        }
                        grid[gyOff + gx] = localMax
                        gx++
                        x = endX
                    }
                }
                y0 += rows
            }

            // 平滑背景光场（2 次 3×3 均值滤波），同时设下限防止纯黑块被除以 0 噪点爆炸
            var bg = grid
            val tmp = IntArray(gw * gh)
            repeat(2) {
                for (gy in 0 until gh) {
                    for (gx in 0 until gw) {
                        var sum = 0
                        var cnt = 0
                        for (dy in -1..1) {
                            val ny = gy + dy
                            if (ny !in 0 until gh) continue
                            for (dx in -1..1) {
                                val nx = gx + dx
                                if (nx !in 0 until gw) continue
                                sum += bg[ny * gw + nx]
                                cnt++
                            }
                        }
                        tmp[gy * gw + gx] = maxOf(sum / cnt, 40)
                    }
                }
                System.arraycopy(tmp, 0, bg, 0, bg.size)
            }

            // Pass 2：双线性插值归一化 + 柔和白底压白（保留笔画灰阶）
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val halfStep = step * 0.5f
            val invStep = 1f / step
            y0 = 0
            while (y0 < h) {
                val rows = minOf(stripH, h - y0)
                work.getPixels(rowBuf, 0, w, 0, y0, w, rows)
                for (ry in 0 until rows) {
                    val fy = ((y0 + ry - halfStep) * invStep).coerceIn(0f, (gh - 1).toFloat())
                    val gy0 = fy.toInt()
                    val gy1 = minOf(gy0 + 1, gh - 1)
                    val wy = fy - gy0
                    val row0 = gy0 * gw
                    val row1 = gy1 * gw
                    val pxOff = ry * w
                    for (x in 0 until w) {
                        val fx = ((x - halfStep) * invStep).coerceIn(0f, (gw - 1).toFloat())
                        val gx0 = fx.toInt()
                        val gx1 = minOf(gx0 + 1, gw - 1)
                        val wx = fx - gx0
                        val top = bg[row0 + gx0] + (bg[row0 + gx1] - bg[row0 + gx0]) * wx
                        val bot = bg[row1 + gx0] + (bg[row1 + gx1] - bg[row1 + gx0]) * wx
                        val localBg = (top + (bot - top) * wy).toInt().coerceAtLeast(40)

                        val c = rowBuf[pxOff + x]
                        val lum = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                        val norm = (lum * 255) / localBg
                        val v = when {
                            norm >= 224 -> 255
                            norm <= 60 -> (norm * 0.55f).toInt()
                            else -> ((norm - 60) * 255f / 164f).toInt().coerceIn(0, 255)
                        }
                        rowBuf[pxOff + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                    }
                }
                out.setPixels(rowBuf, 0, w, 0, y0, w, rows)
                y0 += rows
            }
            return out
        } finally {
            if (work !== src && !work.isRecycled) work.recycle()
        }
    }

    /** 单行识别结果及其在原图中的像素矩形框（供双层可搜索 PDF 叠放透明文字层） */
    data class OcrLine(val text: String, val box: Rect)

    /** 识别一张图并返回带像素坐标的文本行列表；失败抛异常 */
    suspend fun recognizeWithBoxes(
        ctx: Context,
        bitmap: Bitmap,
        enhance: Boolean = false,
    ): List<OcrLine> = withContext(Dispatchers.Default) {
        val inputBmp = if (enhance) enhanceForDocument(bitmap) else bitmap
        try {
            val image = InputImage.fromBitmap(inputBmp, 0)
            val result = suspendCancellableCoroutine<Text> { cont ->
                client().process(image)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
            }
            result.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line ->
                    val txt = line.text.trim()
                    val box = line.boundingBox
                    if (txt.isEmpty() || box == null) null else OcrLine(txt, Rect(box))
                }
            }
        } finally {
            if (inputBmp !== bitmap && !inputBmp.isRecycled) inputBmp.recycle()
        }
    }

    /** 识别一张图（中文+英文混合），返回整理后的段落文本或 Markdown 表格；失败抛异常由 UI 提示 */
    suspend fun recognize(
        ctx: Context,
        bitmap: Bitmap,
        enhance: Boolean = false,
        tableMode: Boolean = false,
    ): String = withContext(Dispatchers.Default) {
        val inputBmp = if (enhance) enhanceForDocument(bitmap) else bitmap
        try {
            val image = InputImage.fromBitmap(inputBmp, 0)
            val result = suspendCancellableCoroutine<Text> { cont ->
                client().process(image)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
            }
            if (tableMode) formatTableMarkdown(result, inputBmp.width) else formatParagraphs(result)
        } finally {
            if (inputBmp !== bitmap && !inputBmp.isRecycled) inputBmp.recycle()
        }
    }

    private data class Frag(val text: String, val box: Rect)

    /**
     * 基于 ML Kit 行坐标重建 Markdown 表格：
     * - 纵轴重叠度/中心距聚类成视觉行；
     * - 从多列行聚类列起始横坐标；若有效列 ≥ 2 且多列行 ≥ 2，则输出对齐的 Markdown 表格，
     *   其余单列标题/说明文字原样保留在表格前后；否则退回普通段落排版。
     */
    private fun formatTableMarkdown(result: Text, imageWidth: Int): String {
        val frags = result.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val txt = line.text.trim()
                val box = line.boundingBox
                if (txt.isEmpty() || box == null) null else Frag(txt, box)
            }
        }
        if (frags.size < 4) return formatParagraphs(result)

        val heights = frags.map { it.box.height().coerceAtLeast(1) }.sorted()
        val medianH = heights[heights.size / 2]

        // 1. 聚类成视觉行
        val byY = frags.sortedWith(compareBy({ it.box.centerY() }, { it.box.left }))
        val rows = ArrayList<MutableList<Frag>>()
        for (f in byY) {
            val hit = rows.lastOrNull()?.let { last ->
                val ref = last.first().box
                val overlap = minOf(ref.bottom, f.box.bottom) - maxOf(ref.top, f.box.top)
                val minH = minOf(ref.height(), f.box.height()).coerceAtLeast(1)
                overlap >= minH * 0.45f || kotlin.math.abs(ref.centerY() - f.box.centerY()) <= minH * 0.55f
            } ?: false
            if (hit) rows.last().add(f) else rows.add(mutableListOf(f))
        }
        rows.forEach { r -> r.sortBy { it.box.left } }

        val multiRows = rows.filter { it.size >= 2 }
        if (multiRows.size < 2) return formatParagraphs(result)

        // 2. 从多列行聚类列 X 起点
        val colGap = maxOf((medianH * 1.4f).toInt(), (imageWidth * 0.045f).toInt())
        val colXs = ArrayList<Int>()
        for (x in multiRows.flatMap { r -> r.map { it.box.left } }.sorted()) {
            val idx = colXs.indexOfFirst { kotlin.math.abs(it - x) <= colGap }
            if (idx < 0) colXs.add(x) else colXs[idx] = (colXs[idx] + x) / 2
        }
        colXs.sort()
        if (colXs.size < 2) return formatParagraphs(result)

        // 3. 按表区段输出：连续多列区域（及其间夹杂的少量单列续行）渲染为 Markdown 表格
        val firstTable = rows.indexOfFirst { it.size >= 2 }
        val lastTable = rows.indexOfLast { it.size >= 2 }
        val sb = StringBuilder()

        fun appendProse(range: IntRange) {
            for (i in range) {
                val line = rows[i].joinToString(" ") { it.text }.trim()
                if (line.isNotEmpty()) sb.append(line).append('\n')
            }
        }
        fun escCell(s: String): String = s.replace("|", "\\|").replace("\n", " ").trim()

        if (firstTable > 0) {
            appendProse(0 until firstTable)
            sb.append('\n')
        }
        var headerEmitted = false
        for (i in firstTable..lastTable) {
            val cells = Array(colXs.size) { StringBuilder() }
            for (f in rows[i]) {
                var best = 0
                var bestDist = Int.MAX_VALUE
                for (c in colXs.indices) {
                    val d = kotlin.math.abs(f.box.left - colXs[c])
                    if (d < bestDist) { bestDist = d; best = c }
                }
                if (cells[best].isNotEmpty()) cells[best].append(' ')
                cells[best].append(f.text)
            }
            sb.append("| ")
                .append(cells.joinToString(" | ") { escCell(it.toString()) })
                .append(" |\n")
            if (!headerEmitted) {
                sb.append("| ").append(colXs.joinToString(" | ") { "---" }).append(" |\n")
                headerEmitted = true
            }
        }
        if (lastTable < rows.lastIndex) {
            sb.append('\n')
            appendProse((lastTable + 1)..rows.lastIndex)
        }
        return sb.toString().trim().ifBlank { formatParagraphs(result) }
    }

    /** 将 ML Kit 的文本块按「上→下、左→右」整理为可读段落 */
    private fun formatParagraphs(result: Text): String {
        val blocks = result.textBlocks
        if (blocks.isEmpty()) return result.text.trim()
        val sorted = blocks.sortedWith(
            compareBy<Text.TextBlock>(
                { (it.boundingBox?.top ?: 0) / 36 },   // 粗分行，容忍轻微拍照倾斜
                { it.boundingBox?.left ?: 0 },
            )
        )
        return sorted.mapNotNull { block ->
            val merged = mergeLines(block.lines.map { it.text.trim() }.filter { it.isNotEmpty() })
            merged.takeIf { it.isNotEmpty() }
        }.joinToString("\n\n").ifBlank { result.text.trim() }
    }

    /** 合并同一段落内的自动换行：中文/全角之间不插空格，英文单词间保留空格，显式句末保留换行 */
    private fun mergeLines(lines: List<String>): String {
        if (lines.isEmpty()) return ""
        val sb = StringBuilder()
        for (line in lines) {
            if (sb.isEmpty()) {
                sb.append(line)
                continue
            }
            val prev = sb[sb.length - 1]
            val next = line[0]
            when {
                prev in "。！？；：.!?;:" -> sb.append('\n').append(line)
                prev.isAsciiWord() && next.isAsciiWord() -> sb.append(' ').append(line)
                else -> sb.append(line)
            }
        }
        return sb.toString()
    }

    private fun Char.isAsciiWord(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
}
