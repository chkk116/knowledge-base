/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.TokenStore
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 软件库下载安装：从 `/api/software/{id}/download` 下载（带令牌，OkHttp 自动跟随 302 到上传目录），
 * 完成后 APK 调系统安装器（FileProvider + canRequestPackageInstalls），其它类型用 ACTION_VIEW 打开。
 *
 * 文件落在 filesDir/software/（FileProvider 的 files-path "." 已覆盖），不覆盖更新用的 update.apk。
 */
object SoftwareInstaller {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)  // 安装包大，读超时放宽
        .followRedirects(true)
        .build()

    enum class Result { STARTED, NEED_PERMISSION, OPENED, FAILED }

    /** 下载到本地，onProgress 0~100（-1 表示未知总长）。返回 File。 */
    suspend fun download(ctx: Context, softwareId: Long, fileName: String, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(AppConfig.effectiveBaseUrl + "/api/software/$softwareId/download")
                .header("User-Agent", "KbNativeShell")
                .apply { TokenStore.token.value?.let { header("Authorization", "Bearer $it") } }
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("下载失败（HTTP ${resp.code}）")
                val body = resp.body ?: error("下载失败：响应为空")
                val dir = File(ctx.filesDir, "software").apply { mkdirs() }
                val safe = fileName.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").ifBlank { "software_$softwareId.bin" }
                val out = File(dir, safe)
                val total = body.contentLength()
                body.byteStream().use { input ->
                    out.outputStream().use { os ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        while (true) {
                            // 页面被销毁时协程取消：阻塞 read 不会自己停，这里每轮检查一次并中止 call，
                            // 否则离开详情页后下载还会在后台继续跑
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            read += n
                            if (total > 0) onProgress(((read * 100) / total).toInt())
                        }
                    }
                }
                onProgress(100)
                out
            }
        }

    /** 打开/安装已下载文件。APK 走系统安装器；其它用 ACTION_VIEW。 */
    fun install(ctx: Context, file: File): Result {
        if (!file.exists()) return Result.FAILED
        val isApk = file.name.lowercase().endsWith(".apk")
        if (isApk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            runCatching {
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return Result.NEED_PERMISSION
        }
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val mime = if (isApk) "application/vnd.android.package-archive" else "application/octet-stream"
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            if (isApk) Result.STARTED else Result.OPENED
        } catch (e: Exception) {
            android.util.Log.e("KbSoftware", "打开失败: ${e.javaClass.simpleName}: ${e.message}", e)
            Result.FAILED
        }
    }
}
