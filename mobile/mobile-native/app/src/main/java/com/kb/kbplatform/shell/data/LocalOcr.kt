/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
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
 * 2. 支持可选轻量图像增强（灰度 + 对比度拉伸），改善暗光/发黄纸张/阴影下的识别率；
 * 3. 按视觉块顺序重组段落：块内自动合并换行（中文不乱插空格），块间用 `\n\n` 分隔，保存成文档排版更干净。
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

    /** 轻量文档增强：去色 + 适度提高对比度与亮度偏移，压暗纸张杂底、突出文字边缘（无 OpenCV 依赖） */
    fun enhanceForDocument(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val gray = ColorMatrix().apply { setSaturation(0f) }
        val contrast = ColorMatrix(
            floatArrayOf(
                1.35f, 0f, 0f, 0f, -42f,
                0f, 1.35f, 0f, 0f, -42f,
                0f, 0f, 1.35f, 0f, -42f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        gray.postConcat(contrast)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(gray)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /** 识别一张图（中文+英文混合），返回整理后的段落文本；失败抛异常由 UI 提示 */
    suspend fun recognize(
        ctx: Context,
        bitmap: Bitmap,
        enhance: Boolean = false,
    ): String = withContext(Dispatchers.Default) {
        val inputBmp = if (enhance) enhanceForDocument(bitmap) else bitmap
        try {
            val image = InputImage.fromBitmap(inputBmp, 0)
            val result = suspendCancellableCoroutine<Text> { cont ->
                client().process(image)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
            }
            formatParagraphs(result)
        } finally {
            if (inputBmp !== bitmap && !inputBmp.isRecycled) inputBmp.recycle()
        }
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
