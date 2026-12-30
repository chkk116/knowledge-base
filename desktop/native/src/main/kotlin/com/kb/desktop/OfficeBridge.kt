package com.kb.desktop

import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Window
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
import javax.swing.SwingUtilities

/** 本机检测到的外部办公软件类型。 */
enum class OfficeAppKind {
    WPS_WRITER,
    WPS_SHEET,
    MS_WORD,
    MS_EXCEL,
    SYSTEM_DEFAULT,
}

/** 单个可一键唤起的外部办公编辑器选项。 */
data class LocalOfficeApp(
    val kind: OfficeAppKind,
    val label: String,
    val subtitle: String,
    val format: String, // "docx" or "xlsx"
    val exePath: String?,
)

/** 正在使用外部 Office / WPS 编辑的本地会话状态（供监听保存并一键回传）。 */
data class ActiveOfficeSession(
    val shareId: Long,
    val docId: Long,
    val docTitle: String,
    val format: String,
    val appLabel: String,
    val file: File,
    val baselineMtime: Long,
    val baselineSize: Long,
)

/**
 * 桌面端外部 Office / WPS 联动与系统级防截屏工具集：
 * 1. 自动识别本机已安装的 WPS Office（文字/表格）与 Microsoft Office（Word/Excel）；
 * 2. 管理本地临时编辑副本目录（%LOCALAPPDATA%\kb-desktop\office-edit）并支持一键唤起；
 * 3. 调用 Win32 user32.dll!SetWindowDisplayAffinity 实现 Windows 原生窗口系统级防截屏/录屏。
 */
object OfficeBridge {

    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")

    @Volatile
    private var cachedApps: List<LocalOfficeApp>? = null

    /** 检测本机已安装的 WPS 与 Microsoft Office 可执行文件（带缓存，首次约 <30ms）。 */
    fun detectInstalledApps(forceRefresh: Boolean = false): List<LocalOfficeApp> {
        if (!forceRefresh) cachedApps?.let { return it }
        val found = mutableListOf<LocalOfficeApp>()
        if (isWindows) {
            findWpsExe("wps.exe")?.let { exe ->
                found += LocalOfficeApp(OfficeAppKind.WPS_WRITER, "WPS 文字", "用本地 WPS 打开 .docx", "docx", exe)
            }
            findMsOfficeExe("WINWORD.EXE", "Winword.exe")?.let { exe ->
                found += LocalOfficeApp(OfficeAppKind.MS_WORD, "Microsoft Word", "用本地 Word 打开 .docx", "docx", exe)
            }
            findWpsExe("et.exe")?.let { exe ->
                found += LocalOfficeApp(OfficeAppKind.WPS_SHEET, "WPS 表格", "用本地 WPS 表格打开 .xlsx", "xlsx", exe)
            }
            findMsOfficeExe("EXCEL.EXE", "excel.exe")?.let { exe ->
                found += LocalOfficeApp(OfficeAppKind.MS_EXCEL, "Microsoft Excel", "用本地 Excel 打开 .xlsx", "xlsx", exe)
            }
        }
        // 始终提供系统默认关联作为兜底（兼容 LibreOffice / OnlyOffice / macOS / Linux）
        found += LocalOfficeApp(OfficeAppKind.SYSTEM_DEFAULT, "系统默认应用（.docx）", "使用默认文档编辑器打开", "docx", null)
        found += LocalOfficeApp(OfficeAppKind.SYSTEM_DEFAULT, "系统默认应用（.xlsx）", "使用默认表格编辑器打开", "xlsx", null)
        cachedApps = found
        return found
    }

    /** 按文档类型排序可用外部编辑器：表格文档优先展示 Excel / WPS 表格，普通文档优先 Word / WPS 文字。 */
    fun appsForDoc(docType: String?): List<LocalOfficeApp> {
        val all = detectInstalledApps()
        val preferSheet = docType.orEmpty().equals("SHEET", ignoreCase = true)
        val primaryFmt = if (preferSheet) "xlsx" else "docx"
        val primary = all.filter { it.format == primaryFmt }
        val secondary = all.filter { it.format != primaryFmt }
        return primary + secondary
    }

    /** 准备本地编辑副本路径（%LOCALAPPDATA%/kb-desktop/office-edit/s{sid}-d{did}-{title}.{ext}）。 */
    fun prepareLocalFile(shareId: Long, docId: Long, docTitle: String, format: String): File {
        val dir = workspaceDir()
        Files.createDirectories(dir)
        val safeTitle = docTitle
            .ifBlank { "未命名文档" }
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001f]+"""), "_")
            .trim()
            .take(48)
            .ifBlank { "doc" }
        return dir.resolve("s${shareId}-d${docId}-${safeTitle}.$format").toFile()
    }

    /** 启动指定 Office / WPS 程序打开本地副本（失败时回退系统默认关联）。 */
    fun launchApp(app: LocalOfficeApp, file: File) {
        val path = file.absolutePath
        val exe = app.exePath?.takeIf { File(it).isFile }
        if (exe != null) {
            runCatching {
                ProcessBuilder(exe, path).start()
                return
            }
        }
        var lastErr: Exception? = null
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            try {
                Desktop.getDesktop().open(file)
                return
            } catch (e: Exception) {
                // 无默认关联应用 / 无桌面环境：落到下面的兜底，不把含临时路径的异常原文直接展示给用户
                lastErr = e
            }
        }
        if (isWindows) {
            try {
                // 不经 cmd /c start，避免文档标题里的 & ^ % ! 被当成命令元字符解析
                ProcessBuilder("explorer.exe", path).start()
                return
            } catch (e: Exception) {
                lastErr = e
            }
        }
        lastErr?.let { e -> runCatching { System.err.println("[OfficeBridge] 打开 ${file.name} 失败: $e") } }
        throw IllegalStateException("未找到可打开 .${file.extension} 的 Office / WPS 程序：请先安装对应软件，或打开文件所在目录后手动选择程序打开（${lastErr?.javaClass?.simpleName ?: "无可用打开方式"}）", lastErr)
    }

    /** 打开文件所在目录并尽量高亮选中该文件。 */
    fun revealInExplorer(file: File) {
        runCatching {
            if (isWindows && file.exists()) {
                ProcessBuilder("explorer.exe", "/select,${file.absolutePath}").start()
            } else {
                Desktop.getDesktop().open(file.parentFile ?: file)
            }
        }
    }

    /** 弹出系统原生文件选择框，选取可导入的 Office / WPS / 文档文件（需在 EDT 或任意线程调用）。 */
    fun pickImportFile(title: String = "选择要导入的 Office / WPS / 文档文件"): File? {
        var result: File? = null
        val task = Runnable {
            val owner = Window.getWindows().firstOrNull { it.isShowing } as? Frame
            val dlg = FileDialog(owner, title, FileDialog.LOAD)
            dlg.file = "*.docx;*.xlsx;*.xls;*.wps;*.et;*.md;*.html;*.txt;*.pdf"
            dlg.isVisible = true
            val dir = dlg.directory
            val name = dlg.file
            if (!dir.isNullOrBlank() && !name.isNullOrBlank()) {
                result = File(dir, name)
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            task.run()
        } else {
            SwingUtilities.invokeAndWait(task)
        }
        return result
    }

    private fun workspaceDir(): Path {
        val localApp = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
        return if (localApp != null) {
            Paths.get(localApp, "kb-desktop", "office-edit")
        } else {
            Paths.get(System.getProperty("java.io.tmpdir"), "kb-desktop-office")
        }
    }

    private fun findMsOfficeExe(exeName: String, appPathKey: String): String? {
        val pf = System.getenv("ProgramFiles") ?: "C:\\Program Files"
        val pf86 = System.getenv("ProgramFiles(x86)") ?: "C:\\Program Files (x86)"
        val candidates = listOf(
            "$pf\\Microsoft Office\\root\\Office16\\$exeName",
            "$pf86\\Microsoft Office\\root\\Office16\\$exeName",
            "$pf\\Microsoft Office\\Office16\\$exeName",
            "$pf86\\Microsoft Office\\Office16\\$exeName",
            "$pf\\Microsoft Office\\Office15\\$exeName",
            "$pf86\\Microsoft Office\\Office15\\$exeName",
            "$pf\\Microsoft Office\\Office14\\$exeName",
        )
        candidates.firstOrNull { File(it).isFile }?.let { return it }
        return queryRegistryDefault("HKLM\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths\\$appPathKey")
            ?.takeIf { File(it).isFile }
    }

    private fun findWpsExe(exeName: String): String? {
        val localApp = System.getenv("LOCALAPPDATA")
        val pf = System.getenv("ProgramFiles") ?: "C:\\Program Files"
        val pf86 = System.getenv("ProgramFiles(x86)") ?: "C:\\Program Files (x86)"
        val roots = listOfNotNull(
            localApp?.let { "$it\\Kingsoft\\WPS Office" },
            "$pf\\Kingsoft\\WPS Office",
            "$pf86\\Kingsoft\\WPS Office",
        )
        for (rootPath in roots) {
            val root = File(rootPath)
            if (!root.isDirectory) continue
            // 优先匹配最新版本子目录（如 12.1.0.xxxx/office6/wps.exe）
            val direct = File(root, "office6\\$exeName")
            if (direct.isFile) return direct.absolutePath
            val subDirs = root.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.name }.orEmpty()
            for (sub in subDirs) {
                val exe = File(sub, "office6\\$exeName")
                if (exe.isFile) return exe.absolutePath
            }
        }
        // 注册表回退（WPS InstallRoot）
        val regRoot = queryRegistryValue("HKCU\\SOFTWARE\\Kingsoft\\Office\\6.0\\Common", "InstallRoot")
            ?: queryRegistryValue("HKLM\\SOFTWARE\\WOW6432Node\\Kingsoft\\Office\\6.0\\Common", "InstallRoot")
            ?: queryRegistryValue("HKLM\\SOFTWARE\\Kingsoft\\Office\\6.0\\Common", "InstallRoot")
        if (!regRoot.isNullOrBlank()) {
            val f1 = File(regRoot, "office6\\$exeName")
            if (f1.isFile) return f1.absolutePath
            val f2 = File(regRoot, exeName)
            if (f2.isFile) return f2.absolutePath
        }
        return null
    }

    private fun queryRegistryDefault(key: String): String? = queryRegistryValue(key, null)

    private fun queryRegistryValue(key: String, valueName: String?): String? = runCatching {
        val cmd = if (valueName == null) {
            listOf("reg", "query", key, "/ve")
        } else {
            listOf("reg", "query", key, "/v", valueName)
        }
        val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        proc.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
        val regex = Regex("""REG_(?:SZ|EXPAND_SZ)\s+(.+)$""", RegexOption.MULTILINE)
        val raw = regex.find(out)?.groupValues?.getOrNull(1)?.trim()?.trim('"') ?: return null
        raw.takeIf { it.isNotBlank() }
    }.getOrNull()
}

/**
 * Windows 原生窗口防截屏 / 防录屏保护（基于 Win32 SetWindowDisplayAffinity）。
 *
 * 复用 wrywebview 已引入的 JNA 运行时（net.java.dev.jna:jna:5.18.1），通过反射在当前 JVM 进程内
 * 直接调用 user32.dll!SetWindowDisplayAffinity(hWnd, WDA_EXCLUDEFROMCAPTURE=0x11)。
 * - Windows 10 2004+ / Windows 11：截屏、微信/QQ 截图、OBS/系统录屏中本窗口直接隐身或黑屏；
 * - 旧版 Windows 自动回退 WDA_MONITOR (0x01)；
 * - 离开受保护文档时自动恢复 WDA_NONE (0x00)。
 */
object Win32ScreenProtect {

    private const val WDA_NONE = 0x00000000
    private const val WDA_MONITOR = 0x00000001
    private const val WDA_EXCLUDEFROMCAPTURE = 0x00000011

    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")

    /**
     * 对当前 JVM 所有可见顶层窗口开启或关闭防截屏保护。
     * @return 是否至少对一个原生窗口成功生效（系统级保护）。
     */
    fun setProtected(enabled: Boolean): Boolean {
        if (!isWindows) return false
        return runCatching {
            val nativeClass = Class.forName("com.sun.jna.Native")
            val getPtr = nativeClass.getMethod("getComponentPointer", java.awt.Component::class.java)
            val libClass = Class.forName("com.sun.jna.NativeLibrary")
            val user32 = libClass.getMethod("getInstance", String::class.java).invoke(null, "user32")
            val setAffinity = user32.javaClass.getMethod("getFunction", String::class.java)
                .invoke(user32, "SetWindowDisplayAffinity")
            val invokeInt = setAffinity.javaClass.getMethod("invokeInt", Array<Any>::class.java)

            var anyApplied = false
            for (win in Window.getWindows()) {
                if (!win.isDisplayable || !win.isShowing) continue
                val hwnd = runCatching { getPtr.invoke(null, win) }.getOrNull() ?: continue
                if (enabled) {
                    val excludeArgs: Any = arrayOf<Any>(hwnd, WDA_EXCLUDEFROMCAPTURE)
                    var ok = (invokeInt.invoke(setAffinity, excludeArgs) as? Int ?: 0) != 0
                    if (!ok) {
                        val monitorArgs: Any = arrayOf<Any>(hwnd, WDA_MONITOR)
                        ok = (invokeInt.invoke(setAffinity, monitorArgs) as? Int ?: 0) != 0
                    }
                    if (ok) anyApplied = true
                } else {
                    val noneArgs: Any = arrayOf<Any>(hwnd, WDA_NONE)
                    val ok = (invokeInt.invoke(setAffinity, noneArgs) as? Int ?: 0) != 0
                    if (ok) anyApplied = true
                }
            }
            anyApplied
        }.getOrDefault(false)
    }
}
