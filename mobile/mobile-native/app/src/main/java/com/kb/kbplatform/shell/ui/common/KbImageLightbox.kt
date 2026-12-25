/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.common

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 全屏图片灯箱条目：支持高清原图 + 缩略图回落 + 说明文案。
 */
data class LightboxImage(
    val url: String,
    val caption: String = "",
    val fallbackUrl: String? = null,
)

private fun coilImageData(url: String): Any {
    if (!url.startsWith("data:image/", ignoreCase = true)) return url
    val comma = url.indexOf(',')
    if (comma < 0) return url
    val header = url.substring(0, comma)
    if (!header.contains(";base64", ignoreCase = true)) return url
    return runCatching { Base64.decode(url.substring(comma + 1), Base64.DEFAULT) }.getOrDefault(url)
}

private var lightboxLoader: ImageLoader? = null

private fun lightboxImageLoader(ctx: Context): ImageLoader {
    lightboxLoader?.let { return it }
    return ImageLoader.Builder(ctx.applicationContext)
        .components { add(SvgDecoder.Factory()) }
        .crossfade(true)
        .build()
        .also { lightboxLoader = it }
}

/**
 * 全屏可缩放图片查看器（文章正文 / 共享文档 / 文件 / 孤儿附件通用）。
 *
 * 交互：
 * - 单击：原比例时关闭预览；放大态时先还原为 1×
 * - 双击：在 1× 与 2.5× 之间切换
 * - 双指捏合：1× ~ 4× 无级缩放，放大后支持单指拖动平移
 * - 多图：1× 时左右滑动切换，底部也提供上一张 / 下一张按钮
 * - 操作：支持「保存到相册」与「系统分享」
 */
@Composable
fun KbImageLightbox(
    images: List<LightboxImage>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit,
) {
    if (images.isEmpty()) return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val start = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(initialPage = start) { images.size }
    var currentScale by remember { mutableFloatStateOf(1f) }
    var resetSignal by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        currentScale = 1f
    }

    val cur = images[pagerState.currentPage]

    fun runUrlAction(save: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val bmp = fetchLightboxBitmap(ctx, cur.url, cur.fallbackUrl)
                if (bmp == null) {
                    Toast.makeText(ctx, "图片尚未加载完成，请稍后重试", Toast.LENGTH_SHORT).show()
                } else if (save) {
                    saveLightboxBitmap(ctx, bmp)
                } else {
                    shareLightboxBitmap(ctx, bmp)
                }
            } finally {
                busy = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xF5000000)),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = currentScale <= 1.02f && images.size > 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = images[page]
                var useFallback by remember(item.url, item.fallbackUrl) { mutableStateOf(false) }
                val activeUrl = if (useFallback && !item.fallbackUrl.isNullOrBlank()) item.fallbackUrl else item.url

                ZoomableImageCanvas(
                    resetKey = "${pagerState.currentPage}:$resetSignal",
                    onScaleChange = { s ->
                        if (page == pagerState.currentPage) currentScale = s
                    },
                    onSingleTap = {
                        if (currentScale > 1.05f) {
                            resetSignal++
                        } else {
                            onDismiss()
                        }
                    },
                ) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(ctx)
                            .data(coilImageData(activeUrl))
                            .crossfade(true)
                            .build(),
                        imageLoader = lightboxImageLoader(ctx),
                        contentDescription = item.caption.ifBlank { "图片预览" },
                        contentScale = ContentScale.Fit,
                        onError = {
                            if (!useFallback && !item.fallbackUrl.isNullOrBlank() && item.fallbackUrl != item.url) {
                                useFallback = true
                            }
                        },
                        loading = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        },
                        error = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Filled.BrokenImage,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.size(40.dp),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text("图片加载失败", color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            LightboxChrome(
                title = if (images.size > 1) "${pagerState.currentPage + 1} / ${images.size}" else "图片预览",
                caption = cur.caption,
                scale = currentScale,
                busy = busy,
                canPrev = pagerState.currentPage > 0,
                canNext = pagerState.currentPage < images.lastIndex,
                showPagerButtons = images.size > 1,
                onPrev = {
                    scope.launch {
                        if (pagerState.currentPage > 0) pagerState.animateScrollToPage(pagerState.currentPage - 1)
                    }
                },
                onNext = {
                    scope.launch {
                        if (pagerState.currentPage < images.lastIndex) pagerState.animateScrollToPage(pagerState.currentPage + 1)
                    }
                },
                onResetZoom = { resetSignal++ },
                onSave = { runUrlAction(save = true) },
                onShare = { runUrlAction(save = false) },
                onDismiss = onDismiss,
            )
        }
    }
}

/**
 * 全屏可缩放 Bitmap 查看器（用于私信等已解码内存位图预览）。
 */
@Composable
fun KbBitmapLightbox(
    bitmap: Bitmap,
    caption: String = "",
    busy: Boolean = false,
    onShare: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val imgBmp = remember(bitmap) { bitmap.asImageBitmap() }
    var currentScale by remember { mutableFloatStateOf(1f) }
    var resetSignal by remember { mutableStateOf(0) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xF5000000)),
        ) {
            ZoomableImageCanvas(
                resetKey = "$resetSignal",
                onScaleChange = { currentScale = it },
                onSingleTap = {
                    if (currentScale > 1.05f) resetSignal++ else onDismiss()
                },
            ) {
                Image(
                    bitmap = imgBmp,
                    contentDescription = caption.ifBlank { "图片预览" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            LightboxChrome(
                title = "图片预览",
                caption = caption,
                scale = currentScale,
                busy = busy,
                canPrev = false,
                canNext = false,
                showPagerButtons = false,
                onPrev = {},
                onNext = {},
                onResetZoom = { resetSignal++ },
                onSave = onSave,
                onShare = onShare,
                onDismiss = onDismiss,
            )
        }
    }
}

/**
 * 缩放与平移画布：1× 时不消费单指横滑，确保与 HorizontalPager 翻页零冲突；
 * 双指捏合实时缩放（1×~4×），放大后支持边界钳制平移，双击在 1× 与 2.5× 间切换。
 */
@Composable
private fun ZoomableImageCanvas(
    resetKey: String,
    onScaleChange: (Float) -> Unit,
    onSingleTap: () -> Unit,
    content: @Composable () -> Unit,
) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var offset by remember(resetKey) { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(resetKey) {
        scale = 1f
        offset = Offset.Zero
        onScaleChange(1f)
    }

    fun clampOffset(raw: Offset, s: Float): Offset {
        if (s <= 1f || boxSize.width <= 0 || boxSize.height <= 0) return Offset.Zero
        val maxX = (boxSize.width * (s - 1f)) / 2f
        val maxY = (boxSize.height * (s - 1f)) / 2f
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .pointerInput(resetKey) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tap ->
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val target = 2.5f
                            val cx = boxSize.width / 2f
                            val cy = boxSize.height / 2f
                            val raw = Offset((cx - tap.x) * (target - 1f), (cy - tap.y) * (target - 1f))
                            scale = target
                            offset = clampOffset(raw, target)
                        }
                        onScaleChange(scale)
                    },
                )
            }
            .pointerInput(resetKey) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (pressedCount >= 2 || scale > 1.02f) {
                            val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val nextOffset = if (nextScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                clampOffset(offset + panChange, nextScale)
                            }
                            if (nextScale != scale || nextOffset != offset) {
                                scale = nextScale
                                offset = nextOffset
                                onScaleChange(scale)
                            }
                            if (pressedCount >= 2 || scale > 1.02f) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (scale < 1.02f) {
                        scale = 1f
                        offset = Offset.Zero
                        onScaleChange(1f)
                    }
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun LightboxChrome(
    title: String,
    caption: String,
    scale: Float,
    busy: Boolean,
    canPrev: Boolean,
    canNext: Boolean,
    showPagerButtons: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onResetZoom: () -> Unit,
    onSave: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        // 顶栏：渐变遮罩 + 计数/还原缩放/关闭
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xB8000000), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.padding(start = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            if (scale > 1.05f) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable(onClick = onResetZoom)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        String.format(java.util.Locale.US, "%.1f× 还原", scale),
                        color = Color.White,
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f)),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "关闭", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }

        Spacer(Modifier.weight(1f))

        // 底栏：图片说明 + 翻页/保存/分享
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (caption.isNotBlank()) {
                Text(
                    caption,
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showPagerButtons) {
                    LightboxPillButton(
                        enabled = canPrev,
                        onClick = onPrev,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "上一张",
                            tint = Color.White.copy(alpha = if (canPrev) 1f else 0.35f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (onSave != null) {
                    LightboxPillButton(enabled = !busy, onClick = onSave) {
                        Icon(Icons.Filled.Download, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (busy) "处理中…" else "保存", color = Color.White, fontSize = 12.5.sp)
                    }
                }
                if (onShare != null) {
                    LightboxPillButton(enabled = !busy, onClick = onShare) {
                        Icon(Icons.Filled.Share, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("分享", color = Color.White, fontSize = 12.5.sp)
                    }
                }
                if (showPagerButtons) {
                    LightboxPillButton(
                        enabled = canNext,
                        onClick = onNext,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "下一张",
                            tint = Color.White.copy(alpha = if (canNext) 1f else 0.35f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (showPagerButtons) "双击或双指缩放 · 左右滑切图 · 单击退出" else "双击或双指缩放 · 单击退出",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun LightboxPillButton(
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = if (enabled) 0.16f else 0.08f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

private suspend fun fetchLightboxBitmap(ctx: Context, url: String, fallbackUrl: String?): Bitmap? =
    withContext(Dispatchers.IO) {
        val loader = lightboxImageLoader(ctx)
        suspend fun loadOne(target: String): Bitmap? {
            val req = ImageRequest.Builder(ctx)
                .data(coilImageData(target))
                .allowHardware(false)
                .build()
            val res = loader.execute(req)
            if (res !is SuccessResult) return null
            val d = res.drawable
            return if (d is BitmapDrawable) d.bitmap else runCatching { d.toBitmap() }.getOrNull()
        }
        loadOne(url) ?: fallbackUrl?.takeIf { it.isNotBlank() && it != url }?.let { loadOne(it) }
    }

private suspend fun saveLightboxBitmap(ctx: Context, bmp: Bitmap) {
    val name = "kb_img_${System.currentTimeMillis()}.jpg"
    val res = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/知识库")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("无法创建相册条目")
                ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    ?: throw IllegalStateException("无法写入相册")
            } else {
                val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "知识库").apply { mkdirs() }
                File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            }
        }
    }
    res.onSuccess {
        Toast.makeText(ctx, "已保存到相册（Pictures/知识库）", Toast.LENGTH_SHORT).show()
    }.onFailure { e ->
        Toast.makeText(ctx, e.message ?: "保存失败", Toast.LENGTH_SHORT).show()
    }
}

private suspend fun shareLightboxBitmap(ctx: Context, bmp: Bitmap) {
    val res = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(ctx.cacheDir, "web_capture").apply { mkdirs() }
            val f = File(dir, "share_${System.currentTimeMillis()}.jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        }
    }
    res.onSuccess { uri ->
        val intent = Intent(Intent.ACTION_SEND)
            .setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching {
            ctx.startActivity(Intent.createChooser(intent, "分享图片"))
        }.onFailure {
            Toast.makeText(ctx, "未找到可分享的应用", Toast.LENGTH_SHORT).show()
        }
    }.onFailure { e ->
        Toast.makeText(ctx, e.message ?: "准备分享失败", Toast.LENGTH_SHORT).show()
    }
}
