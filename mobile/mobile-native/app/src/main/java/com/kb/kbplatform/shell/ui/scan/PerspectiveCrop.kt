/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.scan

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.ImageDecode
import com.kb.kbplatform.shell.ui.theme.KbBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 原生四角透视裁剪 / 文档拉直（基于系统 Matrix.setPolyToPoly，零第三方依赖）：
 * 用于拍摄斜视角纸张或白板后拉直成正矩形，显著提升离线 OCR 与 PDF 导出效果。
 */
object PerspectiveCrop {

    val DEFAULT_CORNERS: List<Offset> = listOf(
        Offset(0.08f, 0.08f), // 左上
        Offset(0.92f, 0.08f), // 右上
        Offset(0.92f, 0.92f), // 右下
        Offset(0.08f, 0.92f), // 左下
    )

    /**
     * 按归一化四角（顺序：左上、右上、右下、左下）执行透视投影变换并裁剪出正矩形。
     * 若四边形退化导致矩阵求解失败，安全返回原图副本/原图。
     */
    fun warp(src: Bitmap, normCorners: List<Offset>, maxEdge: Int = ImageDecode.DEFAULT_MAX_EDGE): Bitmap {
        if (normCorners.size != 4 || src.width <= 0 || src.height <= 0) return src
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val tl = Offset(normCorners[0].x.coerceIn(0f, 1f) * w, normCorners[0].y.coerceIn(0f, 1f) * h)
        val tr = Offset(normCorners[1].x.coerceIn(0f, 1f) * w, normCorners[1].y.coerceIn(0f, 1f) * h)
        val br = Offset(normCorners[2].x.coerceIn(0f, 1f) * w, normCorners[2].y.coerceIn(0f, 1f) * h)
        val bl = Offset(normCorners[3].x.coerceIn(0f, 1f) * w, normCorners[3].y.coerceIn(0f, 1f) * h)

        val topW = hypot((tr.x - tl.x).toDouble(), (tr.y - tl.y).toDouble())
        val botW = hypot((br.x - bl.x).toDouble(), (br.y - bl.y).toDouble())
        val leftH = hypot((bl.x - tl.x).toDouble(), (bl.y - tl.y).toDouble())
        val rightH = hypot((br.x - tr.x).toDouble(), (br.y - tr.y).toDouble())

        var outW = maxOf(topW, botW).roundToInt().coerceAtLeast(64)
        var outH = maxOf(leftH, rightH).roundToInt().coerceAtLeast(64)
        val longEdge = maxOf(outW, outH)
        if (longEdge > maxEdge) {
            val scale = maxEdge.toFloat() / longEdge.toFloat()
            outW = (outW * scale).roundToInt().coerceAtLeast(64)
            outH = (outH * scale).roundToInt().coerceAtLeast(64)
        }

        val srcPts = floatArrayOf(tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y)
        val dstPts = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) return src

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, matrix, paint)
        return out
    }
}

/**
 * 全屏交互式四角透视裁剪界面：支持拖动 4 个角点贴合纸张四角，内置 3×3 对齐网格。
 */
@Composable
fun PerspectiveCropScreen(
    bitmap: Bitmap,
    onCancel: () -> Unit,
    onApply: (Bitmap) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var corners by remember(bitmap) { mutableStateOf(PerspectiveCrop.DEFAULT_CORNERS) }
    var activeIdx by remember { mutableIntStateOf(-1) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var warping by remember { mutableStateOf(false) }

    // 计算 ContentScale.Fit 下图片在容器内的实际绘制区域
    val fitRect = remember(boxSize, bitmap.width, bitmap.height) {
        if (boxSize.width <= 0 || boxSize.height <= 0 || bitmap.width <= 0 || bitmap.height <= 0) {
            FitRect(0f, 0f, 1f, 1f)
        } else {
            val bw = boxSize.width.toFloat()
            val bh = boxSize.height.toFloat()
            val imgRatio = bitmap.width.toFloat() / bitmap.height.toFloat()
            val boxRatio = bw / bh
            if (imgRatio > boxRatio) {
                val drawW = bw
                val drawH = bw / imgRatio
                FitRect(0f, (bh - drawH) / 2f, drawW, drawH)
            } else {
                val drawH = bh
                val drawW = bh * imgRatio
                FitRect((bw - drawW) / 2f, 0f, drawW, drawH)
            }
        }
    }

    val touchRadiusPx = with(density) { 48.dp.toPx() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
    ) {
        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(enabled = !warping, onClick = onCancel) {
                Text("取消", color = Color(0xFFCBD5E1), fontSize = 14.sp)
            }
            Text(
                "透视拉直",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(
                enabled = !warping,
                onClick = { corners = PerspectiveCrop.DEFAULT_CORNERS },
            ) {
                Text("重置", color = Color(0xFF93C5FD), fontSize = 14.sp)
            }
        }

        // 交互画布
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .onSizeChanged { boxSize = it }
                .pointerInput(fitRect) {
                    detectDragGestures(
                        onDragStart = { start ->
                            var best = -1
                            var bestDist = touchRadiusPx
                            corners.forEachIndexed { idx, norm ->
                                val px = Offset(
                                    fitRect.left + norm.x * fitRect.width,
                                    fitRect.top + norm.y * fitRect.height,
                                )
                                val d = hypot((start.x - px.x).toDouble(), (start.y - px.y).toDouble()).toFloat()
                                if (d < bestDist) {
                                    bestDist = d
                                    best = idx
                                }
                            }
                            activeIdx = best
                        },
                        onDragEnd = { activeIdx = -1 },
                        onDragCancel = { activeIdx = -1 },
                        onDrag = { change, dragAmount ->
                            val idx = activeIdx
                            if (idx in 0..3 && fitRect.width > 1f && fitRect.height > 1f) {
                                change.consume()
                                val cur = corners[idx]
                                val next = Offset(
                                    (cur.x + dragAmount.x / fitRect.width).coerceIn(0f, 1f),
                                    (cur.y + dragAmount.y / fitRect.height).coerceIn(0f, 1f),
                                )
                                corners = corners.toMutableList().also { it[idx] = next }
                            }
                        },
                    )
                }
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
            Canvas(Modifier.fillMaxSize()) {
                val pts = corners.map {
                    Offset(fitRect.left + it.x * fitRect.width, fitRect.top + it.y * fitRect.height)
                }
                if (pts.size == 4) {
                    val quad = Path().apply {
                        moveTo(pts[0].x, pts[0].y)
                        lineTo(pts[1].x, pts[1].y)
                        lineTo(pts[2].x, pts[2].y)
                        lineTo(pts[3].x, pts[3].y)
                        close()
                    }
                    // 半透明选区高亮
                    drawPath(quad, color = KbBlue.copy(alpha = 0.14f))

                    // 内部 3×3 透视辅助网格，方便对齐文字行
                    val gridColor = Color.White.copy(alpha = 0.35f)
                    for (t in listOf(1f / 3f, 2f / 3f)) {
                        val top = lerp(pts[0], pts[1], t)
                        val bot = lerp(pts[3], pts[2], t)
                        drawLine(gridColor, top, bot, strokeWidth = 1.dp.toPx())
                        val left = lerp(pts[0], pts[3], t)
                        val right = lerp(pts[1], pts[2], t)
                        drawLine(gridColor, left, right, strokeWidth = 1.dp.toPx())
                    }

                    // 四边形主描边
                    drawPath(quad, color = KbBlue, style = Stroke(width = 2.dp.toPx()))

                    // 四个可拖拽角点手柄
                    pts.forEachIndexed { idx, pt ->
                        val isActive = idx == activeIdx
                        val radius = (if (isActive) 14.dp else 11.dp).toPx()
                        drawCircle(Color.White, radius = radius, center = pt)
                        drawCircle(
                            color = KbBlue,
                            radius = radius,
                            center = pt,
                            style = Stroke(width = 2.5.dp.toPx()),
                        )
                        drawCircle(KbBlue, radius = 3.dp.toPx(), center = pt)
                    }
                }
            }
        }

        // 底部提示与确认按钮
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "拖动 4 个角点贴合文档边缘，拉直后离线识别更清晰",
                color = Color(0xFF94A3B8),
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(10.dp))
            Button(
                enabled = !warping,
                onClick = {
                    warping = true
                    scope.launch {
                        val warped = withContext(Dispatchers.Default) {
                            PerspectiveCrop.warp(bitmap, corners)
                        }
                        warping = false
                        onApply(warped)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = KbBlue),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (warping) "正在拉直…" else "应用拉直", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private data class FitRect(val left: Float, val top: Float, val width: Float, val height: Float)

private fun lerp(a: Offset, b: Offset, t: Float): Offset =
    Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
