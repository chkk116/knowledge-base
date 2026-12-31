/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.scan

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Rectangle
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.ui.theme.KbBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * 扫描页 / PDF 页轻量批注与脱敏编辑（零第三方依赖，纯 Compose Canvas + android.graphics.Canvas）：
 *  - 白框遮盖（涂白抹除旧字/隐私信息，适合填表覆写）
 *  - 黑框脱敏（永久烧录成黑色像素，不可逆）
 *  - 荧光高亮（半透明标记笔）
 *  - 手写笔 / 签名（黑 / 蓝 / 红）
 *  - 文字标注（点选落点，可选白底覆写）
 *
 * 所有几何坐标以图像自身归一化 [0..1] 存储，保证预览框尺寸与导出位图严格像素对齐。
 */
private enum class AnnotateTool(val label: String) {
    WHITE_OUT("涂白"),
    REDACT("脱敏"),
    HIGHLIGHT("高亮"),
    PEN("签名笔"),
    TEXT("文字"),
}

private sealed class PageMark {
    data class MaskRect(
        val x0: Float, val y0: Float, val x1: Float, val y1: Float,
        val colorArgb: Int,
    ) : PageMark()

    data class FreeStroke(
        val points: List<Offset>,
        val colorArgb: Int,
        val widthRatio: Float, // 相对图宽的比例
        val alpha: Int,        // 0..255
    ) : PageMark()

    data class TextStamp(
        val x: Float, val y: Float,
        val text: String,
        val colorArgb: Int,
        val sizeRatio: Float,  // 字号相对图宽的比例
        val whiteBack: Boolean,
    ) : PageMark()
}

private object PdfAnnotator {
    /** 将批注层烧录到源位图副本上（不修改原 bitmap；若无批注直接返回原图） */
    fun bake(src: Bitmap, marks: List<PageMark>): Bitmap {
        if (marks.isEmpty()) return src
        val out = src.copy(Bitmap.Config.ARGB_8888, true) ?: return src
        val w = out.width.toFloat()
        val h = out.height.toFloat()
        val canvas = AndroidCanvas(out)
        val rectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            style = Paint.Style.FILL
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.FILL
        }

        for (m in marks) {
            when (m) {
                is PageMark.MaskRect -> {
                    rectPaint.color = m.colorArgb
                    val l = minOf(m.x0, m.x1) * w
                    val t = minOf(m.y0, m.y1) * h
                    val r = maxOf(m.x0, m.x1) * w
                    val b = maxOf(m.y0, m.y1) * h
                    canvas.drawRect(l, t, r, b, rectPaint)
                }

                is PageMark.FreeStroke -> {
                    if (m.points.isEmpty()) continue
                    strokePaint.color = m.colorArgb
                    strokePaint.alpha = m.alpha
                    strokePaint.strokeWidth = (m.widthRatio * w).coerceAtLeast(2f)
                    if (m.points.size == 1) {
                        val p = m.points[0]
                        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = m.colorArgb
                            alpha = m.alpha
                            style = Paint.Style.FILL
                        }
                        canvas.drawCircle(p.x * w, p.y * h, strokePaint.strokeWidth * 0.5f, dotPaint)
                    } else {
                        val path = AndroidPath().apply {
                            moveTo(m.points[0].x * w, m.points[0].y * h)
                            for (i in 1 until m.points.size) {
                                lineTo(m.points[i].x * w, m.points[i].y * h)
                            }
                        }
                        canvas.drawPath(path, strokePaint)
                    }
                }

                is PageMark.TextStamp -> {
                    val fontSize = (m.sizeRatio * w).coerceAtLeast(16f)
                    textPaint.color = m.colorArgb
                    textPaint.textSize = fontSize
                    val lines = m.text.split("\n")
                    val fm = textPaint.fontMetrics
                    val lineH = (fm.descent - fm.ascent) * 1.15f
                    val startX = m.x * w
                    val startY = m.y * h
                    if (m.whiteBack) {
                        var maxLineW = 0f
                        for (line in lines) maxLineW = maxOf(maxLineW, textPaint.measureText(line))
                        val pad = fontSize * 0.22f
                        canvas.drawRect(
                            RectF(
                                startX - pad,
                                startY - pad,
                                startX + maxLineW + pad,
                                startY + lineH * lines.size - (lineH - (fm.descent - fm.ascent)) + pad,
                            ),
                            bgPaint,
                        )
                    }
                    var baseline = startY - fm.ascent
                    for (line in lines) {
                        canvas.drawText(line, startX, baseline, textPaint)
                        baseline += lineH
                    }
                }
            }
        }
        return out
    }
}

private val INK_COLORS = listOf(
    0xFF111827.toInt() to "黑",
    0xFF1D4ED8.toInt() to "蓝",
    0xFFDC2626.toInt() to "红",
)

private val TEXT_SIZES = listOf(
    0.026f to "小",
    0.036f to "中",
    0.050f to "大",
)

@Composable
fun PdfAnnotateScreen(
    bitmap: Bitmap,
    onCancel: () -> Unit,
    onApply: (Bitmap) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var tool by remember { mutableStateOf(AnnotateTool.WHITE_OUT) }
    var inkArgb by remember { mutableIntStateOf(INK_COLORS[0].first) }
    var textSizeRatio by remember { mutableFloatStateOf(TEXT_SIZES[1].first) }
    var textWhiteBack by remember { mutableStateOf(true) }
    var marks by remember { mutableStateOf<List<PageMark>>(emptyList()) }
    var liveStroke by remember { mutableStateOf<PageMark.FreeStroke?>(null) }
    var liveRect by remember { mutableStateOf<PageMark.MaskRect?>(null) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var saving by remember { mutableStateOf(false) }

    // 文字标注弹窗
    var textAnchor by remember { mutableStateOf<Offset?>(null) }
    var draftText by remember { mutableStateOf("") }

    // 计算 ContentScale.Fit 下图片在容器里的实际绘制矩形
    fun fitRect(size: IntSize): RectF {
        if (size.width <= 0 || size.height <= 0 || bitmap.width <= 0 || bitmap.height <= 0) {
            return RectF(0f, 0f, 1f, 1f)
        }
        val scale = minOf(size.width.toFloat() / bitmap.width, size.height.toFloat() / bitmap.height)
        val dw = bitmap.width * scale
        val dh = bitmap.height * scale
        val left = (size.width - dw) * 0.5f
        val top = (size.height - dh) * 0.5f
        return RectF(left, top, left + dw, top + dh)
    }

    fun toNorm(pos: Offset, rect: RectF): Offset = Offset(
        x = ((pos.x - rect.left) / rect.width().coerceAtLeast(1f)).coerceIn(0f, 1f),
        y = ((pos.y - rect.top) / rect.height().coerceAtLeast(1f)).coerceIn(0f, 1f),
    )

    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF111827))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // —— 顶栏 ——
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(enabled = !saving, onClick = onCancel) {
                Text("取消", color = Color(0xFFE5E7EB), fontSize = 14.sp)
            }
            Text(
                "批注 / 脱敏 / 签名",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                enabled = marks.isNotEmpty() && !saving,
                onClick = { marks = marks.dropLast(1) },
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Undo,
                    contentDescription = "撤回",
                    tint = if (marks.isNotEmpty() && !saving) Color.White else Color(0xFF6B7280),
                    modifier = Modifier.size(18.dp),
                )
            }
            TextButton(
                enabled = marks.isNotEmpty() && !saving,
                onClick = { marks = emptyList() },
            ) {
                Icon(
                    Icons.Filled.DeleteSweep,
                    contentDescription = "清空",
                    tint = if (marks.isNotEmpty() && !saving) Color(0xFFFCA5A5) else Color(0xFF6B7280),
                    modifier = Modifier.size(18.dp),
                )
            }
            Button(
                enabled = !saving,
                onClick = {
                    if (marks.isEmpty()) {
                        onCancel()
                        return@Button
                    }
                    saving = true
                    val snapshot = marks
                    scope.launch {
                        val out = withContext(Dispatchers.Default) { PdfAnnotator.bake(bitmap, snapshot) }
                        saving = false
                        onApply(out)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = KbBlue),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(if (saving) "合成中…" else "完成", fontSize = 13.sp, color = Color.White)
            }
        }

        // —— 画布预览与手势区 ——
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .onSizeChanged { boxSize = it }
                .pointerInput(tool, inkArgb) {
                    if (tool == AnnotateTool.TEXT) {
                        detectTapGestures { offset ->
                            val fr = fitRect(boxSize)
                            if (offset.x in fr.left..fr.right && offset.y in fr.top..fr.bottom) {
                                draftText = ""
                                textAnchor = toNorm(offset, fr)
                            }
                        }
                    } else {
                        detectDragGestures(
                            onDragStart = { start ->
                                val fr = fitRect(boxSize)
                                val pt = toNorm(start, fr)
                                when (tool) {
                                    AnnotateTool.WHITE_OUT -> liveRect = PageMark.MaskRect(pt.x, pt.y, pt.x, pt.y, android.graphics.Color.WHITE)
                                    AnnotateTool.REDACT -> liveRect = PageMark.MaskRect(pt.x, pt.y, pt.x, pt.y, android.graphics.Color.BLACK)
                                    AnnotateTool.HIGHLIGHT -> liveStroke = PageMark.FreeStroke(listOf(pt), 0xFFFDE047.toInt(), 0.042f, 96)
                                    AnnotateTool.PEN -> liveStroke = PageMark.FreeStroke(listOf(pt), inkArgb, 0.0065f, 255)
                                    AnnotateTool.TEXT -> Unit
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val fr = fitRect(boxSize)
                                val pt = toNorm(change.position, fr)
                                liveRect?.let { liveRect = it.copy(x1 = pt.x, y1 = pt.y) }
                                liveStroke?.let { s ->
                                    val last = s.points.lastOrNull()
                                    if (last == null || abs(pt.x - last.x) + abs(pt.y - last.y) > 0.003f) {
                                        liveStroke = s.copy(points = s.points + pt)
                                    }
                                }
                            },
                            onDragEnd = {
                                liveRect?.let { r ->
                                    if (abs(r.x1 - r.x0) > 0.008f || abs(r.y1 - r.y0) > 0.008f) {
                                        marks = marks + r
                                    }
                                }
                                liveStroke?.let { s -> marks = marks + s }
                                liveRect = null
                                liveStroke = null
                            },
                            onDragCancel = {
                                liveRect = null
                                liveStroke = null
                            },
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(Modifier.fillMaxSize()) {
                val fr = fitRect(IntSize(size.width.toInt(), size.height.toInt()))
                val dw = fr.width()
                val dh = fr.height()
                val ox = fr.left
                val oy = fr.top

                val allMarks = buildList {
                    addAll(marks)
                    liveRect?.let { add(it) }
                    liveStroke?.let { add(it) }
                }
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.DEFAULT_BOLD
                    style = Paint.Style.FILL
                }
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    style = Paint.Style.FILL
                }

                for (m in allMarks) {
                    when (m) {
                        is PageMark.MaskRect -> {
                            val l = ox + minOf(m.x0, m.x1) * dw
                            val t = oy + minOf(m.y0, m.y1) * dh
                            val w = abs(m.x1 - m.x0) * dw
                            val h = abs(m.y1 - m.y0) * dh
                            drawRect(Color(m.colorArgb), Offset(l, t), Size(w, h))
                            if (m.colorArgb == android.graphics.Color.WHITE) {
                                drawRect(
                                    Color(0x6694A3B8),
                                    Offset(l, t),
                                    Size(w, h),
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                            }
                        }

                        is PageMark.FreeStroke -> {
                            val sw = (m.widthRatio * dw).coerceAtLeast(2f)
                            val c = Color(m.colorArgb).copy(alpha = m.alpha / 255f)
                            if (m.points.size == 1) {
                                val p = m.points[0]
                                drawCircle(c, sw * 0.5f, Offset(ox + p.x * dw, oy + p.y * dh))
                            } else if (m.points.size > 1) {
                                val path = Path().apply {
                                    moveTo(ox + m.points[0].x * dw, oy + m.points[0].y * dh)
                                    for (i in 1 until m.points.size) {
                                        lineTo(ox + m.points[i].x * dw, oy + m.points[i].y * dh)
                                    }
                                }
                                drawPath(path, c, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }

                        is PageMark.TextStamp -> {
                            drawIntoCanvas { dc ->
                                val nc = dc.nativeCanvas
                                val fontSize = (m.sizeRatio * dw).coerceAtLeast(12f)
                                textPaint.color = m.colorArgb
                                textPaint.textSize = fontSize
                                val lines = m.text.split("\n")
                                val fm = textPaint.fontMetrics
                                val lineH = (fm.descent - fm.ascent) * 1.15f
                                val startX = ox + m.x * dw
                                val startY = oy + m.y * dh
                                if (m.whiteBack) {
                                    var maxW = 0f
                                    for (line in lines) maxW = maxOf(maxW, textPaint.measureText(line))
                                    val pad = fontSize * 0.22f
                                    nc.drawRect(
                                        RectF(
                                            startX - pad,
                                            startY - pad,
                                            startX + maxW + pad,
                                            startY + lineH * lines.size - (lineH - (fm.descent - fm.ascent)) + pad,
                                        ),
                                        bgPaint,
                                    )
                                }
                                var baseline = startY - fm.ascent
                                for (line in lines) {
                                    nc.drawText(line, startX, baseline, textPaint)
                                    baseline += lineH
                                }
                            }
                        }
                    }
                }
            }
        }

        // —— 提示文案 ——
        val tip = when (tool) {
            AnnotateTool.WHITE_OUT -> "拖动框选要涂白遮盖的区域（可再选「文字」覆写）"
            AnnotateTool.REDACT -> "拖动框选敏感内容（完成后永久烧录为黑框，导出不可还原）"
            AnnotateTool.HIGHLIGHT -> "涂抹需要突出标注的条款内容"
            AnnotateTool.PEN -> "自由手写批注或签名"
            AnnotateTool.TEXT -> "轻点页面任意位置放置文字标注"
        }
        Text(
            tip,
            color = Color(0xFF9CA3AF),
            fontSize = 11.5.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )

        // —— 颜色 / 字号子选项 ——
        if (tool == AnnotateTool.PEN || tool == AnnotateTool.TEXT) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                INK_COLORS.forEach { (argb, name) ->
                    val on = inkArgb == argb
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (on) Color(0xFF374151) else Color.Transparent)
                            .border(1.dp, if (on) Color.White else Color(0xFF4B5563), RoundedCornerShape(999.dp))
                            .clickable { inkArgb = argb }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(argb)))
                        Text(name, color = Color.White, fontSize = 11.5.sp)
                    }
                }
                if (tool == AnnotateTool.TEXT) {
                    Spacer(Modifier.weight(1f))
                    TEXT_SIZES.forEach { (ratio, label) ->
                        val on = textSizeRatio == ratio
                        Text(
                            label,
                            color = if (on) Color.White else Color(0xFF9CA3AF),
                            fontSize = 12.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (on) KbBlue else Color(0xFF1F2937))
                                .clickable { textSizeRatio = ratio }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }

        // —— 底部工具栏 ——
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xFF1F2937))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                AnnotateTool.WHITE_OUT to Icons.Filled.Rectangle,
                AnnotateTool.REDACT to Icons.Filled.BorderColor,
                AnnotateTool.HIGHLIGHT to Icons.Filled.Edit,
                AnnotateTool.PEN to Icons.Filled.Draw,
                AnnotateTool.TEXT to Icons.Filled.TextFields,
            ).forEach { (t, icon) ->
                val on = tool == t
                Column(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (on) KbBlue else Color(0xFF374151))
                        .clickable { tool = t }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(t.label, color = Color.White, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }

    val anchor = textAnchor
    if (anchor != null) {
        AlertDialog(
            onDismissRequest = { textAnchor = null },
            title = { Text("添加文字标注", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        placeholder = { Text("输入要写入页面的文字（可换行）", fontSize = 12.5.sp) },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { textWhiteBack = !textWhiteBack },
                    ) {
                        Checkbox(checked = textWhiteBack, onCheckedChange = { textWhiteBack = it })
                        Text("加白底（用于覆盖原字填写）", fontSize = 12.5.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = draftText.isNotBlank(),
                    onClick = {
                        marks = marks + PageMark.TextStamp(
                            x = anchor.x,
                            y = anchor.y,
                            text = draftText.trimEnd(),
                            colorArgb = inkArgb,
                            sizeRatio = textSizeRatio,
                            whiteBack = textWhiteBack,
                        )
                        textAnchor = null
                    },
                ) { Text("放置", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { textAnchor = null }) { Text("取消") }
            },
        )
    }
}
