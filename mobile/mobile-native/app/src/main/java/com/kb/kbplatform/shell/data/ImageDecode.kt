/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/**
 * 大图安全解码：先测原始尺寸，再按 2 的幂采样，使**长边不超过 maxEdge**，
 * 并自动应用 EXIF 方向旋转/镜像（避免厂商相机竖拍变成横图，导致预览歪斜与离线 OCR 识别率暴跌）。
 */
object ImageDecode {
    const val DEFAULT_MAX_EDGE = 2600

    fun decodeScaled(file: File, maxEdge: Int = DEFAULT_MAX_EDGE): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@runCatching null
        val orientation = runCatching {
            ExifInterface(file.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        applyExifOrientation(bmp, orientation)
    }.getOrNull()

    fun decodeScaled(bytes: ByteArray, maxEdge: Int = DEFAULT_MAX_EDGE): Bitmap? = runCatching {
        if (bytes.isEmpty()) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@runCatching null
        val orientation = runCatching {
            ByteArrayInputStream(bytes).use {
                ExifInterface(it)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        applyExifOrientation(bmp, orientation)
    }.getOrNull()

    /**
     * 相册流安全解码（推荐）：先流式写入 cacheDir 临时文件再走 File 随机采样解码，
     * 避免 20~40MB 超大原图 `readBytes()` 直接撑爆堆内存；解码完成自动删除临时文件。
     */
    fun decodeScaled(input: InputStream, cacheDir: File, maxEdge: Int = DEFAULT_MAX_EDGE): Bitmap? =
        runCatching {
            val tmp = File.createTempFile("img_dec_", ".tmp", cacheDir)
            try {
                input.use { src -> tmp.outputStream().use { dst -> src.copyTo(dst) } }
                decodeScaled(tmp, maxEdge)
            } finally {
                runCatching { tmp.delete() }
            }
        }.getOrNull()

    /** 相册里拿到的是流：先读成字节再解码，避免 mark/reset 在大文件上失效（兼容无 cacheDir 调用方） */
    fun decodeScaled(input: InputStream, maxEdge: Int = DEFAULT_MAX_EDGE): Bitmap? =
        runCatching { input.use { decodeScaled(it.readBytes(), maxEdge) } }.getOrNull()

    private fun applyExifOrientation(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return src
        }
        val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (rotated !== src) src.recycle()
        return rotated
    }

    /** inSampleSize 只接受 2 的幂；长边仍大于 maxEdge 就继续减半 */
    private fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        var longEdge = maxOf(width, height)
        while (longEdge > maxEdge) {
            longEdge /= 2
            sample *= 2
        }
        return sample
    }
}
