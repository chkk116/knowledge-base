/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.web

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.ApiClient
import com.kb.kbplatform.shell.ui.common.TopBar
import java.io.ByteArrayInputStream
import java.io.File

/**
 * WebView 承载页：原生壳里运行移动 Web 页面（/m/ 路径族）。
 *
 * 令牌桥接（不依赖前端是否实现接收端，宿主侧直接落 localStorage）：
 *  1. 拦截**站内** HTML 文档请求（`/m/` 移动页与 `EmbedScreen` 加载的 `/admin/` 路径 PC 表单都算），
 *     由 OkHttp 取回响应体
 *  2. 在 <head> 后注入 `<script>`：挂 `window.__KB_NATIVE_TOKEN` 并**立刻** `localStorage.setItem('kb_token', …)`
 *  3. 前端 `main-mobile.js` / `main.js` 若将来补了接收端，变量那条路照常可用；没补也不影响登录
 *
 * P1 桥接补全：
 *  - 文件选择：onShowFileChooser → 系统选择器 / 相册；
 *    capture（拍照页 <input capture>）→ ACTION_IMAGE_CAPTURE + FileProvider 落盘 cache
 *  - JS alert/confirm：自绘系统弹窗（默认实现会静默丢弃）
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(
    path: String,
    title: String,
    onBack: () -> Unit,
    extraActions: @Composable RowScope.() -> Unit = {},
    extraFallbackAction: (@Composable () -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val base = AppConfig.effectiveBaseUrl
    var progress by remember(path) { mutableIntStateOf(0) }
    var loading by remember(path) { mutableStateOf(false) }
    var canGoBack by remember(path) { mutableStateOf(false) }
    // 白屏/渲染崩溃兜底：加载失败、渲染进程被系统回收或页面渲染为空时给出可见提示 + 重试 / 浏览器打开
    var pageError by remember(path) { mutableStateOf<String?>(null) }
    var reloadNonce by remember(path) { mutableIntStateOf(0) }
    var renderGone by remember(path) { mutableStateOf(false) }
    fun markPageError(msg: String) { if (pageError == null) pageError = msg }

    val webView = remember(path, reloadNonce) { MutableWebViewHolder() }
    var fileCallback by remember {
        mutableStateOf<android.webkit.ValueCallback<Array<Uri>>?>(null)
    }
    var captureUri by remember { mutableStateOf<Uri?>(null) }

    // 供外部浏览器兜底打开的纯净地址（不附带任何令牌 hash）
    val cleanExternalUrl = remember(base, path) {
        val cleanPath = path.substringBefore('#')
        base + (if (cleanPath.startsWith("/")) cleanPath else "/$cleanPath")
    }
    // 双通道登录态：HTML 注入为主，#__kb_token= 为备（严格校验相对站内路径后才附带令牌）
    val initialLoadUrl = remember(base, path, reloadNonce) {
        val normalized = path.trim()
        val safeRelative = !normalized.startsWith("//") && !normalized.contains('\\') &&
            !normalized.startsWith("http://", ignoreCase = true) && !normalized.startsWith("https://", ignoreCase = true)
        val rawUrl = if (safeRelative) base + (if (normalized.startsWith("/")) normalized else "/$normalized") else base + "/m/"
        val tok = TokenStore.token.value
        if (safeRelative && !tok.isNullOrBlank() && !rawUrl.contains("#")) {
            "$rawUrl#__kb_token=${Uri.encode(tok)}"
        } else {
            rawUrl
        }
    }

    // 只有用户主动点「改用实时预览取景」时才会走到 onPermissionRequest，届时按需申请。
    // 扫码页默认走 <input capture> 的系统相机（不需要 CAMERA 运行时权限），进页面就弹权限框
    // 既多余又会因为用户拒绝而误报「扫码不可用」。
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) Toast.makeText(ctx, "未授予相机权限，实时预览不可用；可用「拍照识别」", Toast.LENGTH_SHORT).show()
    }

    val chooserLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = fileCallback
        fileCallback = null
        if (cb == null) return@rememberLauncherForActivityResult
        val uris = when {
            result.resultCode != Activity.RESULT_OK -> null
            // capture 拍照：结果落在我们传入的 FileProvider URI
            captureUri != null -> arrayOf(captureUri!!)
            else -> {
                val data = result.data
                val list = mutableListOf<Uri>()
                data?.data?.let { list.add(it) }
                val clip = data?.clipData
                if (clip != null) for (i in 0 until clip.itemCount) list.add(clip.getItemAt(i).uri)
                if (list.isEmpty()) null else list.toTypedArray()
            }
        }
        captureUri = null
        runCatching { cb.onReceiveValue(uris) }
    }

    BackHandler(enabled = canGoBack) {
        webView.view?.goBack()
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(
            title = title,
            onBack = {
                if (webView.view?.canGoBack() == true) webView.view?.goBack() else onBack()
            },
            actions = extraActions,
        )
        if (loading && progress < 100) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary
            )
        }
        Box(Modifier.fillMaxSize()) {
            key(path, reloadNonce) {
                if (!renderGone) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { c ->
                            try {
                                WebView(c).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.databaseEnabled = true
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    settings.loadsImagesAutomatically = true
                                    settings.blockNetworkImage = false
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    settings.setSupportMultipleWindows(false)
                                    // 标识 Kotlin 原生壳 UA，前端据此禁用并自愈清理 Service Worker，避免劫持编辑页
                                    runCatching {
                                        val ua = settings.userAgentString.orEmpty()
                                        if (!ua.contains("KbAndroidShell")) {
                                            settings.userAgentString = "$ua KbAndroidShell/1.0"
                                        }
                                    }
                                    // 编辑页 / 协同画布强制不读旧缓存，避免发版后命中旧 HTML 引发 chunk 404 白屏
                                    val isEditorPath = path.contains("/edit") || path.contains("/doc-shares/")
                                    if (isEditorPath || reloadNonce > 0) {
                                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                                        if (reloadNonce > 0) runCatching { clearCache(true) }
                                    }
                                    runCatching {
                                        val cm = CookieManager.getInstance()
                                        cm.setAcceptCookie(true)
                                        cm.setAcceptThirdPartyCookies(this, true)
                                    }
                                    val holder = webView
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldInterceptRequest(
                                            view: WebView,
                                            request: WebResourceRequest
                                        ): WebResourceResponse? = interceptHtml(base, request)

                                        override fun shouldOverrideUrlLoading(
                                            view: WebView,
                                            request: WebResourceRequest
                                        ): Boolean {
                                            val uri = request.url
                                            val scheme = uri.scheme?.lowercase() ?: return true
                                            if (scheme != "http" && scheme != "https") {
                                                openExternal(view, uri)      // mailto / tel / 微信 scheme 等
                                                return true
                                            }
                                            return if (isSameOrigin(base, uri)) {
                                                false                        // 站内：WebView 自己加载（含令牌注入）
                                            } else {
                                                openExternal(view, uri)
                                                true
                                            }
                                        }

                                        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                            if (holder.released) return
                                            holder.blankCheck?.let { view.removeCallbacks(it) }
                                            canGoBack = view.canGoBack()
                                            loading = true
                                            pageError = null
                                        }

                                        override fun onPageFinished(view: WebView, url: String) {
                                            if (holder.released) return
                                            canGoBack = view.canGoBack()
                                            loading = false
                                            // 兜底同步登录态：仅限严格同源页面，严防令牌写入任何第三方站点 localStorage
                                            val sameOriginNow = runCatching { isSameOrigin(base, Uri.parse(url)) }.getOrDefault(false)
                                            if (sameOriginNow) runCatching {
                                                val tok = TokenStore.token.value
                                                val safeTok = tok?.replace("\\", "\\\\")?.replace("\"", "\\\"")?.replace("</", "<\\/")
                                                val syncJs = buildString {
                                                    append("(function(){try{window.__KB_NATIVE_SHELL__=true;")
                                                    if (safeTok != null) {
                                                        append("if(!localStorage.getItem('kb_token')){localStorage.setItem('kb_token',\"").append(safeTok).append("\");}")
                                                    }
                                                    append("if('serviceWorker'in navigator){navigator.serviceWorker.getRegistrations().then(function(rs){rs.forEach(function(r){r.unregister()})})}")
                                                    append("}catch(e){}})()")
                                                }
                                                view.evaluateJavascript(syncJs, null)
                                            }
                                            // 异步挂载白屏兜底：12 秒后既无可见文字也无画布/输入框/编辑器节点才判定白屏，
                                            // 避免流程图/导图/表格等图形画布被误判为「页面空白」。
                                            holder.blankCheck?.let { view.removeCallbacks(it) }
                                            val check = Runnable {
                                                if (holder.released) return@Runnable
                                                try {
                                                    view.evaluateJavascript(
                                                        "(function(){var b=document.body;if(!b)return '0';" +
                                                            "var txt=(b.innerText||'').trim().length;" +
                                                            "var ui=b.querySelectorAll('canvas,svg,input,textarea,.ProseMirror,.tiptap,.de,.kb-fc,.kb-mindmap,.kb-sheet').length;" +
                                                            "return String(txt+ui);})()"
                                                    ) { v ->
                                                        if (holder.released) return@evaluateJavascript
                                                        val n = v?.trim('"')?.toIntOrNull() ?: 0
                                                        if (n == 0) markPageError("页面没有渲染出内容（可能是网络较慢、脚本加载失败或登录态失效）")
                                                    }
                                                } catch (_: Exception) { /* WebView 已销毁 */ }
                                            }
                                            holder.blankCheck = check
                                            view.postDelayed(check, 12_000)
                                        }

                                        override fun onReceivedError(
                                            view: WebView, request: WebResourceRequest, error: WebResourceError
                                        ) {
                                            if (holder.released) return
                                            if (request.isForMainFrame) {
                                                markPageError("加载失败：${error.description}")
                                            }
                                        }

                                        override fun onReceivedHttpError(
                                            view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse
                                        ) {
                                            if (holder.released) return
                                            if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                                                markPageError("服务器返回 ${errorResponse.statusCode}")
                                            }
                                        }

                                        override fun onReceivedSslError(
                                            view: WebView,
                                            handler: SslErrorHandler,
                                            error: SslError
                                        ) {
                                            // 严格校验证书：拒绝不安全连接，同时给用户明确提示而不是留白屏
                                            handler.cancel()
                                            if (!holder.released) {
                                                markPageError("安全连接证书校验未通过，请检查服务器 HTTPS 证书或系统时间")
                                            }
                                        }

                                        /**
                                         * 关键防闪退：Android 8+ 上重型编辑页（TipTap/VueFlow/表格画布）触发 WebView 渲染进程 OOM
                                         * 或 GPU 异常时，若不拦截并返回 true，系统会直接杀掉整个 App 进程（表现为闪退）。
                                         */
                                        override fun onRenderProcessGone(
                                            view: WebView,
                                            detail: RenderProcessGoneDetail?
                                        ): Boolean {
                                            holder.released = true
                                            holder.blankCheck?.let { view.removeCallbacks(it) }
                                            safeDestroyWebView(view)
                                            holder.view = null
                                            val crashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                                detail?.didCrash() == true
                                            } else false
                                            renderGone = true
                                            loading = false
                                            pageError = if (crashed) {
                                                "编辑器网页渲染进程发生异常，已安全拦截避免闪退。可点「重试」重新加载，或在系统浏览器中编辑。"
                                            } else {
                                                "系统内存紧张回收了编辑器渲染进程，点「重试」即可恢复，或在系统浏览器中编辑。"
                                            }
                                            return true
                                        }
                                    }
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                            if (consoleMessage != null && consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                                Log.w("KbWeb", "[JS] ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
                                            }
                                            return super.onConsoleMessage(consoleMessage)
                                        }

                                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                                            if (!holder.released) progress = newProgress
                                        }

                                        override fun onPermissionRequest(request: PermissionRequest) {
                                            val wantsCamera = request.resources.any {
                                                it == PermissionRequest.RESOURCE_VIDEO_CAPTURE
                                            }
                                            if (!wantsCamera || !path.contains("/m/asset")) {
                                                request.deny(); return
                                            }
                                            if (ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                                request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                                            } else {
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                                request.deny()
                                            }
                                        }

                                        override fun onShowFileChooser(
                                            view: WebView,
                                            callback: android.webkit.ValueCallback<Array<Uri>>,
                                            params: WebChromeClient.FileChooserParams
                                        ): Boolean {
                                            fileCallback?.onReceiveValue(null)
                                            fileCallback = callback
                                            try {
                                                val intent: Intent = if (params.isCaptureEnabled) {
                                                    val dir = File(c.cacheDir, "web_capture").apply { mkdirs() }
                                                    val file = File(dir, "cap_${System.currentTimeMillis()}.jpg")
                                                    val uri = FileProvider.getUriForFile(
                                                        c, "${c.packageName}.fileprovider", file
                                                    )
                                                    captureUri = uri
                                                    Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                                                        putExtra(MediaStore.EXTRA_OUTPUT, uri)
                                                        addFlags(
                                                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                                                        )
                                                    }
                                                } else {
                                                    params.createIntent()
                                                }
                                                chooserLauncher.launch(intent)
                                            } catch (e: Exception) {
                                                Toast.makeText(c, "设备上没有可用的相机或文件管理器", Toast.LENGTH_SHORT).show()
                                                fileCallback = null
                                                runCatching { callback.onReceiveValue(null) }
                                            }
                                            return true
                                        }

                                        override fun onJsAlert(
                                            view: WebView, url: String, message: String, result: JsResult
                                        ): Boolean {
                                            val act = findActivity(c)
                                            if (act == null || act.isFinishing || act.isDestroyed) {
                                                result.cancel()
                                                return true
                                            }
                                            return try {
                                                android.app.AlertDialog.Builder(act)
                                                    .setMessage(message)
                                                    .setPositiveButton("确定") { _, _ -> result.confirm() }
                                                    .setOnCancelListener { result.cancel() }
                                                    .show()
                                                true
                                            } catch (_: Exception) {
                                                result.cancel()
                                                true
                                            }
                                        }

                                        override fun onJsConfirm(
                                            view: WebView, url: String, message: String, result: JsResult
                                        ): Boolean {
                                            val act = findActivity(c)
                                            if (act == null || act.isFinishing || act.isDestroyed) {
                                                result.cancel()
                                                return true
                                            }
                                            return try {
                                                android.app.AlertDialog.Builder(act)
                                                    .setMessage(message)
                                                    .setPositiveButton("确定") { _, _ -> result.confirm() }
                                                    .setNegativeButton("取消") { _, _ -> result.cancel() }
                                                    .setOnCancelListener { result.cancel() }
                                                    .show()
                                                true
                                            } catch (_: Exception) {
                                                result.cancel()
                                                true
                                            }
                                        }
                                    }
                                    loadUrl(initialLoadUrl)
                                }.also { webView.view = it }
                            } catch (e: Exception) {
                                markPageError("无法初始化系统 WebView（${e.message ?: "组件不可用"}），请在系统浏览器中打开")
                                android.view.View(c)
                            }
                        },
                        onRelease = { v ->
                            webView.released = true
                            webView.blankCheck?.let { v.removeCallbacks(it) }
                            webView.blankCheck = null
                            if (v is WebView) safeDestroyWebView(v)
                            webView.view = null
                        }
                    )
                }
            }
            // 白屏/异常兜底：加载失败、渲染进程崩溃或渲染为空时盖一层可见提示，支持重试与浏览器打开
            if (pageError != null) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("页面没能正常打开", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        pageError ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        pageError = null
                        renderGone = false
                        reloadNonce++
                    }) { Text("重新加载") }
                    if (extraFallbackAction != null) {
                        Spacer(Modifier.height(8.dp))
                        extraFallbackAction()
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        runCatching {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(cleanExternalUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }.onFailure {
                            Toast.makeText(ctx, "未找到可用的系统浏览器", Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("在系统浏览器中打开") }
                    if (!renderGone) {
                        TextButton(onClick = { pageError = null }) { Text("仍然继续查看") }
                    }
                }
            }
        }
    }
}

/** remember(path) 需要一个稳定持有者，避免重组期间 WebView 被意外重建 */
private class MutableWebViewHolder {
    var view: WebView? = null
    var blankCheck: Runnable? = null
    @Volatile
    var released: Boolean = false
}

private fun findActivity(ctx: Context): Activity? {
    var cur = ctx
    while (cur is ContextWrapper) {
        if (cur is Activity) return cur
        cur = cur.baseContext
    }
    return null
}

private fun safeDestroyWebView(w: WebView) {
    runCatching {
        w.stopLoading()
        w.webChromeClient = null
        w.webViewClient = WebViewClient()
        (w.parent as? ViewGroup)?.removeView(w)
        w.removeAllViews()
        w.loadUrl("about:blank")
        w.destroy()
    }
}

/** 同源判定：协议 + 主机 + 端口三者一致才算站内（端口缺省按协议补 80/443） */
private fun isSameOrigin(base: String, target: Uri): Boolean {
    val b = try { Uri.parse(base) } catch (e: Exception) { return false }
    val bs = b.scheme?.lowercase() ?: return false
    val ts = target.scheme?.lowercase() ?: return false
    if (bs != ts) return false
    if (!b.host.equals(target.host, ignoreCase = true)) return false
    val bp = if (b.port > 0) b.port else if (bs == "https") 443 else 80
    val tp = if (target.port > 0) target.port else if (ts == "https") 443 else 80
    return bp == tp
}

/** 用系统浏览器打开站外链接；无可用应用时静默忽略（不能因为点了外链就崩） */
private fun openExternal(view: WebView, uri: Uri) {
    try {
        view.context.startActivity(
            Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        /* 无浏览器 / 无对应 scheme 处理者：忽略 */
    }
}

private fun interceptHtml(base: String, request: WebResourceRequest): WebResourceResponse? {
    val url = request.url
    val target = url.toString()
    if (!request.method.equals("GET", true)) return null
    // 站内 HTML 文档一律接管，不能再只限 /m/：
    // EmbedScreen 里「数据看板 / 页脚 / 功能开关 / 外观 / 水印 / 登录页二维码」故意加载的是
    // **PC 路由**（/admin/stats 等，桌面页自带响应式断点）。只拦 /m/ 的话这些页面拿不到令牌，
    // 路由守卫会把用户弹回登录页——整块嵌入功能不可用。
    // 仍限定在本站 origin，外部页面一律不代理（避免把任意站点内容塞进 WebView）。
    val origin = base.trimEnd('/')
    if (target != origin && !target.startsWith("$origin/")) return null
    // 只拦文档请求（Accept 含 text/html，兼容部分 WebView 小写 header 名），静态资源与 XHR 放行
    val accept = request.requestHeaders?.entries
        ?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }
        ?.value ?: return null
    if (!accept.contains("text/html", ignoreCase = true)) return null

    return try {
        val resp = ApiClient.http.newCall(
            okhttp3.Request.Builder()
                .url(target)
                .header("User-Agent", ApiClient.USER_AGENT)
                .header("Accept", accept)
                .header("Cache-Control", "no-cache")
                .build()
        ).execute()
        resp.use { r ->
            if (!r.isSuccessful) return null   // 交回 WebView 默认处理
            val ct = r.header("Content-Type").orEmpty()
            if (ct.isNotBlank() && !ct.contains("text/html", ignoreCase = true)) return null
            var html = r.body?.string() ?: return null
            val token = TokenStore.token.value
            val swCleanup = "window.__KB_NATIVE_SHELL__=true;" +
                "try{if('serviceWorker'in navigator){navigator.serviceWorker.getRegistrations().then(function(rs){rs.forEach(function(r){r.unregister()})})}}catch(e){};"
            val js = if (token != null) {
                // 除引号/反斜杠外还要挡 </script>：否则令牌里出现该串会提前闭合注入的 script 块（审查 r14）
                val safe = token.replace("\\", "\\\\").replace("\"", "\\\"").replace("</", "<\\/")
                "<script>${swCleanup}window.__KB_NATIVE_TOKEN=\"$safe\";" +
                    "try{localStorage.setItem('kb_token',window.__KB_NATIVE_TOKEN)}catch(e){}</script>"
            } else {
                // 已登出：连 localStorage 一起清，避免 WebView 里残留旧会话与用户缓存
                "<script>${swCleanup}window.__KB_NATIVE_TOKEN=null;" +
                    "try{localStorage.removeItem('kb_token');localStorage.removeItem('kb_user_cache')}catch(e){}</script>"
            }
            // 手工拼接而不是 replaceFirst 的替换串：替换串里的 $ 和 \ 会被当成组引用解析，
            // 令牌一旦含这类字符就会被悄悄改坏（注入失败但页面不报错）
            val headMatch = Regex("<head([^>]*)>", RegexOption.IGNORE_CASE).find(html)
            if (headMatch != null) {
                val at = headMatch.range.last + 1
                html = html.substring(0, at) + js + html.substring(at)
            }
            WebResourceResponse(
                "text/html",
                "utf-8",
                200,
                "OK",
                mapOf("Cache-Control" to "no-store, no-cache, must-revalidate"),
                ByteArrayInputStream(html.toByteArray(Charsets.UTF_8))
            )
        }
    } catch (e: Exception) {
        null
    }
}
