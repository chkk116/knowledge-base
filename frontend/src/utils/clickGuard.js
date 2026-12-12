/**
 * 连点守卫（N121）
 *
 * 只挡「请求在途」是不够的：点赞/收藏这类切换接口通常几十毫秒就返回，
 * 用户快速连点 4 次时每次点击都落在上一个请求返回**之后**，
 * 在途守卫形同虚设 —— 4 次请求依次生效，虽然最终状态回到原点，
 * 但每次都写审计、发/撤通知，且中间态会闪（外部测试连续五场复现）。
 *
 * 因此这里做双重去重：
 *   1. 在途标记：同一 key 的请求未返回前，后续点击直接丢弃；
 *   2. 时间窗：请求返回后仍在 windowMs 内，后续点击也丢弃。
 *
 * 用法：
 *   if (!guardClick('like:' + id)) return
 *   try { ... } finally { releaseClick('like:' + id) }
 *
 * 注意 releaseClick 只清在途标记，时间窗照常计时 —— 否则「返回即放行」
 * 又退回到只挡并发的旧行为。
 */

/** 默认时间窗：800ms。人手连点的间隔通常在 100~250ms，800ms 足够挡住连点又不影响正常二次操作 */
const DEFAULT_WINDOW_MS = 800

const inflight = new Set()
const lastAt = new Map()

/** 超过这个规模就清理过期条目，避免长时间停留的页面无限增长 */
const PRUNE_AT = 500

function prune(now, windowMs) {
  if (lastAt.size <= PRUNE_AT) return
  const keepFrom = now - windowMs * 4
  for (const [k, t] of lastAt) {
    if (t < keepFrom) lastAt.delete(k)
  }
}

/**
 * 申请一次执行许可。
 * @param {string} key 目标标识（同一按钮的多次点击必须用同一个 key）
 * @param {number} [windowMs] 时间窗，默认 800ms
 * @returns {boolean} true 表示本次可以执行，false 表示应直接丢弃
 */
export function guardClick(key, windowMs = DEFAULT_WINDOW_MS) {
  const k = String(key)
  if (inflight.has(k)) return false
  const now = Date.now()
  const prev = lastAt.get(k)
  if (prev !== undefined && now - prev < windowMs) return false
  inflight.add(k)
  lastAt.set(k, now)
  prune(now, windowMs)
  return true
}

/** 释放在途标记（成功/失败都要调，一般放 finally） */
export function releaseClick(key) {
  inflight.delete(String(key))
}
