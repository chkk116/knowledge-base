/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.desktop

/**
 * 取消类异常判定（N145）
 *
 * 协程被取消时，OkHttp / ktor 抛的是 CancellationException，message 形如
 * 「StandaloneCoroutine was cancelled」「Job was cancelled」——纯内部实现文案。
 *
 * 桌面端各面板普遍写成 `catch (e: Exception) { err = e.message ?: "加载失败" }`，
 * 而 `catch (Exception)` 会把 CancellationException 一并吞掉。于是「点刷新」
 * 「切页面」取消在途请求时，界面上就冒出一句英文的协程内部错误
 * （外部测试在「我的收藏」点开文档时偶发复现）。
 *
 * 正确做法本应是单独 catch 后 rethrow，但站点太多；统一在赋值前用本函数跳过，
 * 效果等价：取消不是失败，不写错误态。
 */
fun Throwable.canceled(): Boolean {
    if (this is kotlinx.coroutines.CancellationException) return true
    if (this is java.util.concurrent.CancellationException) return true
    val m = message ?: return false
    return m.contains("was cancelled", ignoreCase = true) ||
        m.contains("was canceled", ignoreCase = true) ||
        m.contains("JobCancellationException", ignoreCase = true)
}

/**
 * 在 `catch (e: Exception)` 首行调用：真正的协程取消原样抛回，交给协程框架处理，
 * 不落到「err = e.message」把「StandaloneCoroutine was cancelled」写上界面。
 * 只认 CancellationException 本身（kotlinx 的是 java.util.concurrent 的别名），
 * 普通异常不受影响，同步代码里也不会误抛。
 */
fun Throwable.rethrowCancel() {
    if (this is java.util.concurrent.CancellationException) throw this
}
