/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.InputStream

/**
 * 大图安全解码：先测原始尺寸，再按 2 的幂采样，使**长边不超过 maxEdge**。
 *
 * 为什么要限制：手机拍照原图常见 4000×3000（12MP），ARGB_8888 解一张就是 ~48MB；
 * 多页扫描会同时持有多张 Bitmap、OCR 还会再消费一次，低端机上直接 OOM 或触发 GC 抖动。
 * 2600 长边对 OCR 足够（A4 纸 300dpi 约 2480px 宽），再大只会让 Tesseract 更慢。
 *
 * 为什么不复用 `BitmapFactory.decodeStream` + `inSampleSize` 一次搞定：
 * 采样比必须由原始尺寸算出，而 InputStream 不能倒带（mark 对大文件会失效），
 * 所以这里对文件走两次 `decodeFile`、对字节数组走两次 `decodeByteArray`，都是随机访问。
 */
object ImageDecode {
    const val DEFAULT_MAX_EDGE = 2600

    fun decodeScaled(file: File, maxEdge: Int = DEFAULT_MAX_EDGE): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    fun decodeScaled(bytes: ByteArray, maxEdge: Int = DEFAULT_MAX_EDGE): Bitmap? = runCatching {
        if (bytes.isEmpty()) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    /** 相册里拿到的是流：先读成字节再解码，避免 mark/reset 在大文件上失效 */
    fun decodeScaled(input: InputStream, maxEdge: Int = DEFAULT_MAX_EDGE): Bitmap? =
        // 这里已把流读到底，顺手关掉：调用方（ContentResolver）交出来的 FD 不关会泄漏
        runCatching { input.use { decodeScaled(it.readBytes(), maxEdge) } }.getOrNull()

    /** inSampleSize 只接受 2 的幂；长边仍大于 maxEdge 就继续减半 */
    private fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        var longEdge = maxOf(width, height)
        // 条件是「还大于 maxEdge」而不是「减半后仍 ≥ maxEdge」：后者在 (maxEdge, 2×maxEdge] 区间
        // 直接不采样（4000×3000 + maxEdge=2600 会按全尺寸 48MB 解码）
        while (longEdge > maxEdge) {
            longEdge /= 2
            sample *= 2
        }
        return sample
    }
}