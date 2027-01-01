package com.kb.desktop

/**
 * 桌面端正文 HTML 音视频解析与媒体 URL 校验回归测试（gradle runDocHtmlMediaSmoke）。
 */
fun main() {
    // 1. wangEditor / TipTap 常见的 <video><source src="..."></video>（嵌套 source + 结束标签 + 回退文本）
    val html1 = """
        <p>前文介绍</p>
        <div data-w-e-type="video" data-w-e-is-void>
            <video controls="true"><source src="/uploads/demo-video.mp4" type="video/mp4"/>您的浏览器不支持视频</video>
        </div>
        <p>后文总结</p>
    """.trimIndent()
    val b1 = DocHtml.parse(html1)
    val m1 = b1.filterIsInstance<DbMedia>()
    check(m1.size == 1) { "嵌套 source 视频应只解析出 1 个 DbMedia，实际: $b1" }
    check(m1[0].kind == "video" && m1[0].src == "/uploads/demo-video.mp4") { "视频 src 错误: ${m1[0]}" }
    check(b1.filterIsInstance<DbPara>().none { it.spans.text.contains("不支持视频") }) {
        "video 回退文本不应泄露成段落: $b1"
    }

    // 2. 直写 src 的 <audio> 与段落内嵌 <video>
    val html2 = """
        <audio controls src="/uploads/voice.mp3"></audio>
        <p>请观看演示<video src="https://cdn.example.com/clip.webm" title="操作演示">不支持</video></p>
        <iframe src="https://player.example.com/embed/1" title="外链视频"></iframe>
    """.trimIndent()
    val b2 = DocHtml.parse(html2)
    val m2 = b2.filterIsInstance<DbMedia>()
    check(m2.size == 3) { "应解析出 3 个媒体块，实际(${m2.size}): $b2" }
    check(m2[0].kind == "audio" && m2[0].src == "/uploads/voice.mp3") { "音频块错误: ${m2[0]}" }
    check(m2[1].kind == "video" && m2[1].src == "https://cdn.example.com/clip.webm" && m2[1].title == "操作演示") {
        "段落内视频块错误: ${m2[1]}"
    }
    check(m2[2].kind == "iframe" && m2[2].src == "https://player.example.com/embed/1") { "iframe 块错误: ${m2[2]}" }
    val p2 = b2.filterIsInstance<DbPara>().map { it.spans.text }.joinToString("|")
    check(p2 == "请观看演示") { "段落内视频回退文本泄露: $p2" }

    // 2b. 整篇只有一个裸 <video><source>（无外层 div/p），不能被 ParserDelegator 归进隐式 <head> 吞掉
    val bSolo = DocHtml.parse("""<video controls><source src="/uploads/solo.mp4" type="video/mp4"></video>""")
    val mSolo = bSolo.filterIsInstance<DbMedia>()
    check(mSolo.size == 1 && mSolo[0].kind == "video" && mSolo[0].src == "/uploads/solo.mp4") {
        "裸 video 片段解析失败: $bSolo"
    }

    // 3. resolveDocMediaUrl 安全边界
    val srv = "https://kb.example.com/"
    check(resolveDocMediaUrl("/uploads/a.mp4", srv) == "https://kb.example.com/uploads/a.mp4")
    check(resolveDocMediaUrl("https://cdn.example.com/b.mp3", srv) == "https://cdn.example.com/b.mp3")
    check(resolveDocMediaUrl("//evil.com/x.mp4", srv) == "") { "协议相对地址必须拦截" }
    check(resolveDocMediaUrl("javascript:alert(1)", srv) == "") { "javascript 伪协议必须拦截" }
    check(resolveDocMediaUrl("file:///C:/Windows/win.ini", srv) == "") { "file 协议必须拦截" }
    check(resolveDocMediaUrl("data:text/html,hi", srv) == "") { "data 协议必须拦截" }

    // 4. 用户等级换算与 Web utils/level.js 10 档阈值对齐
    val lv1 = userLevelOf(0)
    check(lv1.level == 1 && lv1.title == "萌新" && lv1.pointsToNext == 50L) { "Lv1 异常: $lv1" }
    val lv7 = userLevelOf(2000)
    check(lv7.level == 7 && lv7.title == "大V" && lv7.nextTitle == "文章宗师" && lv7.pointsToNext == 1500L) {
        "Lv7 异常: $lv7"
    }
    val lvMax = userLevelOf(12345)
    check(lvMax.level == 10 && lvMax.title == "帖子王" && lvMax.nextTitle == null && lvMax.progress == 1f) {
        "满级异常: $lvMax"
    }

    // 5. <mark> 高亮、<del> 删除线与 wangEditor / TipTap 待办清单解析
    val richHtml = """
        <p>普通文本<mark>重点高亮</mark>与<del>废弃</del>结尾</p>
        <div data-w-e-type="todo"><input type="checkbox" disabled checked> 已完成待办</div>
        <div data-w-e-type="todo"><input type="checkbox" disabled> 未完成待办</div>
        <ul data-type="taskList">
            <li data-checked="true"><p>TipTap 已勾</p></li>
            <li data-checked="false"><p>TipTap 未勾</p></li>
        </ul>
    """.trimIndent()
    val rb = DocHtml.parse(richHtml)
    val para = rb.filterIsInstance<DbPara>().firstOrNull()
    check(para != null && para.spans.text == "普通文本重点高亮与废弃结尾") { "高亮段落解析异常: $rb" }
    check(para.spans.spanStyles.any { it.start == 4 && it.end == 8 }) { "缺少 <mark> 高亮样式 span: ${para.spans.spanStyles}" }
    check(para.spans.spanStyles.any { it.start == 9 && it.end == 11 }) { "缺少 <del> 删除线样式 span: ${para.spans.spanStyles}" }
    val todos = rb.filterIsInstance<DbTodo>()
    check(todos.size == 4) { "应解析出 4 条待办，实际(${todos.size}): $rb" }
    check(todos[0].checked && todos[0].spans.text.trim() == "已完成待办") { "待办 0 异常: ${todos[0]}" }
    check(!todos[1].checked && todos[1].spans.text.trim() == "未完成待办") { "待办 1 异常: ${todos[1]}" }
    check(todos[2].checked && todos[2].spans.text.trim() == "TipTap 已勾") { "待办 2 异常: ${todos[2]}" }
    check(!todos[3].checked && todos[3].spans.text.trim() == "TipTap 未勾") { "待办 3 异常: ${todos[3]}" }

    println("DOC_HTML_MEDIA_SMOKE_OK")
}
