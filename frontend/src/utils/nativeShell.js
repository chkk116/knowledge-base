/**
 * 原生壳（Kotlin WebView 套壳）内嵌页面的 Service Worker 自愈清理：
 * SW 会劫持导航、绕过原生层令牌注入并返回旧 chunk，导致共享文档编辑页空白。
 * 只卸载 SW 并清理 sw.js 自身的 kb-mobile- 缓存桶，不动同源其它功能的 Cache Storage。
 */
export function isKotlinNativeShell() {
  try {
    if (typeof window === 'undefined') return false
    if (window.__KB_NATIVE_SHELL__) return true
    return typeof navigator !== 'undefined' && /KbAndroidShell|KbNativeShell/i.test(navigator.userAgent || '')
  } catch (e) {
    return false
  }
}

export function cleanupNativeShellSw() {
  if (typeof navigator === 'undefined' || !('serviceWorker' in navigator)) return
  navigator.serviceWorker.getRegistrations().then((regs) => {
    regs.forEach((r) => { r.unregister().catch(() => {}) })
  }).catch(() => {})
  if (typeof caches !== 'undefined' && caches.keys) {
    caches.keys().then((keys) => {
      keys.filter((k) => typeof k === 'string' && k.startsWith('kb-mobile-'))
        .forEach((k) => { caches.delete(k).catch(() => {}) })
    }).catch(() => {})
  }
}
