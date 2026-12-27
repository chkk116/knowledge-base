/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.diagram

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min

/**
 * 原生流程图渲染（Compose，不用 WebView）。
 *
 * 为什么不再套一层 WebView：原生壳的意义就是原生渲染与交互；把图块丢回 WebView
 * 等于退回 Capacitor 套壳。这里用 Vue Flow 存的坐标直接排版，Canvas 画连线、Box 画节点。
 *
 * 崩溃防护（2026-12-27）：
 *  - 所有节点坐标统一做 `isFinite()` 清洗，过滤 NaN / Infinity；
 *  - 统一使用 dp 口径，避免原先把 dp 误当 px 转回 dp 导致高分屏缩成一团；
 *  - 画布总宽高严格上限裁剪（<= 1600dp × 1600dp）并支持横向滚动，防止超大坐标触发 GPU 纹理 OOM；
 *  - 所有 `padding(start, top)` 强制 `coerceAtLeast(0f)`，彻底消除负数 padding 闪退。
 */
@Composable
fun NativeDiagram(data: DiagramData, modifier: Modifier = Modifier) {
    if (data.nodes.isEmpty()) return

    val nodeW = 128f
    val nodeH = 52f
    val gapY = 40f

    // 1) 清洗非法坐标；全 0 或跨度异常极大（> 8000）时改用自动纵向布局，避免超大空白画布撑爆 GPU
    val sanitized = remember(data) {
        data.nodes.map { n ->
            n.copy(
                x = if (n.x.isFinite()) n.x else 0f,
                y = if (n.y.isFinite()) n.y else 0f
            )
        }
    }
    val hasPos = sanitized.any { it.x != 0f || it.y != 0f }
    val rawMinX = sanitized.minOfOrNull { it.x } ?: 0f
    val rawMaxX = sanitized.maxOfOrNull { it.x } ?: 0f
    val rawMinY = sanitized.minOfOrNull { it.y } ?: 0f
    val rawMaxY = sanitized.maxOfOrNull { it.y } ?: 0f
    val spanReasonable = hasPos && (rawMaxX - rawMinX) <= 6000f && (rawMaxY - rawMinY) <= 6000f

    val laid = remember(sanitized, spanReasonable) {
        if (spanReasonable) {
            sanitized
        } else {
            sanitized.mapIndexed { i, n -> n.copy(x = 0f, y = i * (nodeH + gapY)) }
        }
    }
    val minX = laid.minOfOrNull { it.x } ?: 0f
    val minY = laid.minOfOrNull { it.y } ?: 0f
    val maxX = laid.maxOfOrNull { it.x } ?: 0f
    val maxY = laid.maxOfOrNull { it.y } ?: 0f
    val contentW = max(nodeW, (maxX - minX + nodeW).coerceAtLeast(nodeW))
    val contentH = max(nodeH, (maxY - minY + nodeH).coerceAtLeast(nodeH))

    // 2) 统一按 dp 缩放：适配屏幕宽度且严格封顶画布尺寸（防 GPU 纹理超限闪退）
    val availDp = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 48).coerceAtLeast(220).toFloat()
    val fitScale = min(1f, availDp / contentW)
    val maxCanvasScale = min(1600f / contentW, 1600f / contentH)
    val scale = min(maxCanvasScale, max(0.55f, fitScale)).coerceIn(0.25f, 1f)
    val wDp = (contentW * scale).coerceIn(120f, 1600f).dp
    val hDp = (contentH * scale).coerceIn(60f, 1600f).dp

    val edgeColor = MaterialTheme.colorScheme.outline
    val nodeBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    val nodeBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)

    Box(
        modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
            .horizontalScroll(rememberScrollState())
            .padding(8.dp)
    ) {
        Box(Modifier.width(wDp).height(hDp)) {
            // 3) 连线（先画，压在节点下面）
            Canvas(Modifier.width(wDp).height(hDp)) {
                if (size.width <= 0f || size.height <= 0f || contentW <= 0f || contentH <= 0f) return@Canvas
                val sx = size.width / contentW
                val sy = size.height / contentH
                fun cx(n: DNode) = ((n.x - minX + nodeW / 2f) * sx).coerceIn(0f, size.width)
                fun cy(n: DNode) = ((n.y - minY + nodeH / 2f) * sy).coerceIn(0f, size.height)
                val byId = laid.associateBy { it.id }
                data.edges.forEach { e ->
                    val s = byId[e.source] ?: return@forEach
                    val t = byId[e.target] ?: return@forEach
                    val x1 = cx(s); val y1 = cy(s)
                    val x2 = cx(t); val y2 = cy(t)
                    if (!x1.isFinite() || !y1.isFinite() || !x2.isFinite() || !y2.isFinite()) return@forEach
                    drawLine(edgeColor, Offset(x1, y1), Offset(x2, y2), strokeWidth = 1.6f)
                    val dx = x2 - x1; val dy = y2 - y1
                    val len = max(1f, kotlin.math.sqrt(dx * dx + dy * dy))
                    val ux = dx / len; val uy = dy / len
                    val ax = x2 - ux * 10f; val ay = y2 - uy * 10f
                    drawLine(edgeColor, Offset(ax, ay), Offset(ax - uy * 5f - ux * 6f, ay + ux * 5f - uy * 6f), strokeWidth = 1.6f)
                    drawLine(edgeColor, Offset(ax, ay), Offset(ax + uy * 5f - ux * 6f, ay - ux * 5f - uy * 6f), strokeWidth = 1.6f)
                }
            }

            // 4) 节点
            laid.forEach { n ->
                val left = ((n.x - minX) * scale).coerceAtLeast(0f).dp
                val top = ((n.y - minY) * scale).coerceAtLeast(0f).dp
                val boxW = (nodeW * scale).coerceAtLeast(48f).dp
                val boxH = (nodeH * scale).coerceAtLeast(28f).dp
                val isRound = n.shape == "circle" || n.shape == "ellipse"
                Box(
                    Modifier
                        .padding(start = left, top = top)
                        .size(width = boxW, height = boxH)
                        .clip(if (isRound) CircleShape else RoundedCornerShape(8.dp))
                        .background(nodeBg)
                        .border(1.dp, nodeBorder, if (isRound) CircleShape else RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = n.label,
                        fontSize = (13f * scale).coerceIn(9f, 13f).sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
        }
    }
}
