/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale

/**
 * 零依赖双层可搜索 PDF 1.4 写入器（纯 Kotlin，不引入 PdfBox）：
 *  - 视觉层：每页嵌入原始扫描 JPEG（`/DCTDecode`），保证版面、印章、批注、脱敏黑框原样呈现；
 *  - 文字层：使用 PDF 标准 `3 Tr`（不可见渲染模式）按 ML Kit `boundingBox` 叠放透明文字，
 *    在 Chrome/PDFium、Adobe Acrobat、WPS、预览等阅读器中可直接选中复制与 Ctrl+F 搜索；
 *  - 字体方案：纯 ASCII 行走内建 `Helvetica`（WinAnsiEncoding），含中文/非 ASCII 行走 PDF 预定义
 *    Type0 CIDFont `STSong-Light` + `UniGB-UTF16-H`（0 KB 字体体积膨胀）。
 *
 * 所有对象偏移均以真实写入字节数计数，保证 `xref` 表与 `startxref` 严格符合 PDF 1.4 规范。
 */
object SearchablePdfWriter {

    /** A4 标准宽度（磅，72pt = 1 inch） */
    const val A4_WIDTH_PT = 595.28f

    data class PdfPageInput(
        val jpegBytes: ByteArray,
        val pixelWidth: Int,
        val pixelHeight: Int,
        val lines: List<LocalOcr.OcrLine>,
    )

    /** 写出完整双层可搜索 PDF 到目标输出流 */
    fun write(pages: List<PdfPageInput>, out: OutputStream, pageWidthPt: Float = A4_WIDTH_PT) {
        require(pages.isNotEmpty()) { "至少需要 1 页才能生成 PDF" }

        val cos = CountingOutputStream(out)
        val offsets = ArrayList<Long>()
        offsets.add(0L) // 对象 0 为 free head

        // PDF 1.4 文件头 + 4 字节高位注释（标识含二进制内容）
        cos.writeAscii("%PDF-1.4\n")
        cos.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

        fun beginObj(): Int {
            val id = offsets.size
            offsets.add(cos.count)
            cos.writeAscii("$id 0 obj\n")
            return id
        }

        fun endObj() {
            cos.writeAscii("\nendobj\n")
        }

        fun writeStreamObj(dictExtras: String, data: ByteArray): Int {
            val id = beginObj()
            cos.writeAscii("<< /Length ${data.size}$dictExtras >>\nstream\n")
            cos.write(data)
            cos.writeAscii("\nendstream")
            endObj()
            return id
        }

        // 1. 预留对象号：Catalog(1), Pages(2), FontAscii(3), FontCjkType0(4), FontCjkCID(5), FontCjkDesc(6)
        val catalogId = beginObj()
        cos.writeAscii("<< /Type /Catalog /Pages 2 0 R >>")
        endObj()

        // Pages 字典需要 kids 列表：先算每页 3 个对象（image, content, page）
        val firstPageObjStart = 7
        val pageIds = pages.indices.map { firstPageObjStart + it * 3 + 2 }
        val pagesId = beginObj()
        cos.writeAscii("<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pages.size} >>")
        endObj()

        check(catalogId == 1 && pagesId == 2)

        // 3: ASCII 字体（Helvetica，保证英文/数字在无 CJK 包阅读器下也能稳定检索）
        val fAsciiId = beginObj()
        cos.writeAscii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        endObj()

        // 4..6: 中文 Type0 CIDFont（PDF 1.4 预定义 CMap UniGB-UTF16-H，不内嵌字库文件）
        val fCjkId = beginObj()
        cos.writeAscii("<< /Type /Font /Subtype /Type0 /BaseFont /STSong-Light /Encoding /UniGB-UTF16-H /DescendantFonts [5 0 R] >>")
        endObj()

        beginObj() // 5
        cos.writeAscii(
            "<< /Type /Font /Subtype /CIDFontType0 /BaseFont /STSong-Light " +
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (GB1) /Supplement 4 >> " +
                "/FontDescriptor 6 0 R /DW 1000 >>"
        )
        endObj()

        beginObj() // 6
        cos.writeAscii(
            "<< /Type /FontDescriptor /FontName /STSong-Light /Flags 4 " +
                "/FontBBox [-250 -143 1000 857] /ItalicAngle 0 /Ascent 857 /Descent -143 " +
                "/CapHeight 857 /StemV 80 >>"
        )
        endObj()

        // 2. 逐页写 Image XObject + 内容流 + Page 字典
        for (p in pages) {
            val pw = p.pixelWidth.coerceAtLeast(1)
            val ph = p.pixelHeight.coerceAtLeast(1)
            val wPt = pageWidthPt
            val hPt = wPt * (ph.toFloat() / pw.toFloat())

            val imgId = writeStreamObj(
                " /Type /XObject /Subtype /Image /Width $pw /Height $ph " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode",
                p.jpegBytes,
            )

            val contentBytes = buildPageStream(wPt, hPt, pw, ph, p.lines)
            val contentId = writeStreamObj("", contentBytes)

            val pageId = beginObj()
            cos.writeAscii(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${fmt(wPt)} ${fmt(hPt)}] " +
                    "/Resources << /XObject << /Im0 $imgId 0 R >> /Font << /F0 $fAsciiId 0 R /F1 $fCjkId 0 R >> >> " +
                    "/Contents $contentId 0 R >>"
            )
            endObj()
            check(pageId in pageIds)
        }

        // 3. 交叉引用表（每个条目严格 20 字节：`%010d %05d n \n`）
        val xrefOffset = cos.count
        cos.writeAscii("xref\n0 ${offsets.size}\n")
        cos.writeAscii("0000000000 65535 f \n")
        for (i in 1 until offsets.size) {
            cos.writeAscii(String.format(Locale.ROOT, "%010d 00000 n \n", offsets[i]))
        }

        // 4. Trailer
        cos.writeAscii(
            "trailer\n<< /Size ${offsets.size} /Root 1 0 R >>\n" +
                "startxref\n$xrefOffset\n%%EOF\n"
        )
        cos.flush()
    }

    /** 构造单页内容流：底层画扫描图像 + 顶层 `3 Tr` 不可见文字层 */
    private fun buildPageStream(
        wPt: Float,
        hPt: Float,
        pxW: Int,
        pxH: Int,
        lines: List<LocalOcr.OcrLine>,
    ): ByteArray {
        val sx = wPt / pxW.toFloat()
        val sy = hPt / pxH.toFloat()
        val buf = ByteArrayOutputStream(128 + lines.size * 80)

        fun put(s: String) = buf.write(s.toByteArray(Charsets.US_ASCII))

        // 图像层
        put("q\n${fmt(wPt)} 0 0 ${fmt(hPt)} 0 0 cm\n/Im0 Do\nQ\n")

        if (lines.isNotEmpty()) {
            put("BT\n3 Tr\n") // 3 Tr = 不可见（不描边不填充），可选中可检索
            for (line in lines) {
                val cleaned = line.text.filter { it >= ' ' }.trim()
                if (cleaned.isEmpty()) continue
                val box = line.box
                val boxW = (box.width().coerceAtLeast(1) * sx)
                val boxH = (box.height().coerceAtLeast(1) * sy)
                val fontSize = boxH.coerceIn(4f, 120f)
                val x = (box.left * sx).coerceIn(0f, wPt)
                val y = (hPt - box.bottom * sy + fontSize * 0.14f).coerceIn(0f, hPt)

                val hasNonAscii = cleaned.any { it.code > 0x7F }
                val emFactor = cleaned.sumOf { if (it.code > 0x7F) 1.0 else 0.52 }.toFloat()
                val estW = (emFactor * fontSize).coerceAtLeast(1f)
                val tz = ((boxW / estW) * 100f).coerceIn(25f, 350f)

                if (hasNonAscii) {
                    put("/F1 ${fmt(fontSize)} Tf ${fmt(tz)} Tz 1 0 0 1 ${fmt(x)} ${fmt(y)} Tm <${toUtf16BeHex(cleaned)}> Tj\n")
                } else {
                    put("/F0 ${fmt(fontSize)} Tf ${fmt(tz)} Tz 1 0 0 1 ${fmt(x)} ${fmt(y)} Tm (${escapePdfAscii(cleaned)}) Tj\n")
                }
            }
            put("ET\n")
        }
        return buf.toByteArray()
    }

    private fun fmt(v: Float): String = String.format(Locale.ROOT, "%.2f", v)

    private fun toUtf16BeHex(s: String): String {
        val bytes = s.toByteArray(Charsets.UTF_16BE)
        val hex = "0123456789ABCDEF"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }

    private fun escapePdfAscii(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            if (ch.code !in 0x20..0x7E) continue
            when (ch) {
                '\\', '(', ')' -> sb.append('\\').append(ch)
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            count += len
        }

        override fun flush() = delegate.flush()

        fun writeAscii(s: String) {
            write(s.toByteArray(Charsets.US_ASCII))
        }
    }
}
