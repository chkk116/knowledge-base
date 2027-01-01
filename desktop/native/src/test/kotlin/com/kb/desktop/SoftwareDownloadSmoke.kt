package com.kb.desktop

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.system.exitProcess

/**
 * 软件库下载回归：本地起 HTTP 服务（带 Content-Length），验证
 * 1) 进度回调有值、单调递增、最后一次等于总大小；
 * 2) 落盘文件字节数与远端完全一致。
 * 运行：gradle runSoftwareDownloadSmoke
 */
fun main() {
    val size = 5 * 1024 * 1024
    val payload = ByteArray(size) { (it % 251).toByte() }
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/api/software/7/download") { ex ->
        ex.responseHeaders.add("Content-Type", "application/octet-stream")
        ex.sendResponseHeaders(200, size.toLong())
        ex.responseBody.use { it.write(payload) }
    }
    server.start()
    val port = server.address.port
    try {
        val api = ApiClient("http://127.0.0.1:$port")
        val dest = Files.createTempFile("sw-smoke", ".bin")
        val progress = mutableListOf<Long>()
        kotlinx.coroutines.runBlocking {
            api.downloadSoftwareWithProgress("t", 7, dest) { received, _ -> progress.add(received) }
        }
        check(Files.size(dest) == size.toLong()) { "文件大小不对: ${Files.size(dest)} != $size" }
        check(progress.isNotEmpty()) { "没有收到进度回调" }
        check(progress.last() == size.toLong()) { "最后一次进度 ${progress.last()} != $size" }
        check(progress == progress.sorted()) { "进度不单调" }
        println("PASS download ${size / 1024 / 1024}MB, progress points=${progress.size}, last=${progress.last()}")

        // ---- 管理器：状态跨调用保持 + 完成后按磁盘文件「认领」 ----
        val home = Files.createTempDirectory("kb-home").toFile()
        System.setProperty("user.home", home.absolutePath)
        val item = SoftwareItem(7, "测试包", "", "", "", "WINDOWS", "1.0", "", size.toLong(), "", "", 0, true)
        val session = Session("http://127.0.0.1:$port", "t", "tester")
        val stateOf: (Long) -> SoftwareDownloads.State = { id -> SoftwareDownloads.states.value[id] ?: SoftwareDownloads.State.Idle }
        check(stateOf(7) is SoftwareDownloads.State.Idle) { "初始应为 Idle" }
        SoftwareDownloads.start(session, api, item)
        check(stateOf(7) is SoftwareDownloads.State.Downloading) { "点击后应立即进入 Downloading" }
        SoftwareDownloads.start(session, api, item) // 重复点击不应再起一个任务
        var st: SoftwareDownloads.State = SoftwareDownloads.State.Idle
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            st = stateOf(7)
            if (st is SoftwareDownloads.State.Done || st is SoftwareDownloads.State.Failed) break
            Thread.sleep(50)
        }
        check(st is SoftwareDownloads.State.Done) { "下载未完成：$st" }
        val doneFile = java.io.File(st.path)
        check(doneFile.length() == size.toLong()) { "完成文件不完整：${doneFile.length()}" }
        check(!java.io.File(doneFile.path + ".part").exists()) { ".part 临时文件未清理" }
        println("PASS manager done at ${SoftwareDownloads.formatTime(st.finishedAt)}")

        // 新条目（模拟重启后内存清空）：磁盘已有同尺寸文件 → adoptExisting 应认领为 Done
        val item2 = item.copy(id = 8)
        val adopted = java.io.File(java.io.File(home, "Downloads"), "测试包.exe")
        adopted.parentFile.mkdirs()
        adopted.writeBytes(payload)
        SoftwareDownloads.adoptExisting(item2)
        check(stateOf(8) is SoftwareDownloads.State.Done) { "已存在文件未被认领" }
        println("PASS adoptExisting 认领已有文件")
    } finally {
        server.stop(0)
    }
    exitProcess(0)
}
