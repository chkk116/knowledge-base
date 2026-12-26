import axios from 'axios'
import { ElMessage } from 'element-plus'
import { apiBase } from '../utils/runtimeBase'

// 共享 axios 实例：统一 baseURL + 自动附带令牌 + 401 处理
//
// baseURL 说明：
//   网页端（浏览器直接访问）→ 相对路径 '/api'，由 nginx 同源反代到后端，无跨域。
//   App 端（Capacitor 套壳）→ 页面由 WebView 从本地文件加载，相对路径 '/api'
//     会被 Capacitor 判定为「本地资源」而 404，必须走绝对地址。
//   切换逻辑收敛在 utils/runtimeBase.js，本文件不再硬编码。
const api = axios.create({ baseURL: apiBase(), timeout: 15000 })

// 5xx 全局提示的节流时间戳（模块级、跨请求共享）：故障期只提示一次，不刷屏
let lastServerErrAt = 0

// 令牌存活探测（N127）
// 带令牌却收到 401，**不等于**会话失效：可能是某个接口按权限返 401、协同/轮询请求偶发失败，
// 或者某个后台接口在账号权限变更后短暂 401。原实现一律 push('/login')，
// 于是用户会被莫名踢回登录页、还得重过一次滑块（外部测试记录「07:31 登录，07:38 被踢」，
// 而 token TTL 四次实测都是 24h）。
// 这里先用一个不带拦截器的裸实例问一次 /api/auth/me：
//   200        → 令牌有效，这次 401 与登录态无关，只把错误抛给调用方，不跳转；
//   401        → 令牌确实失效，清令牌 + 派发 kb-unauthorized + 跳登录页；
//   网络错误/5xx → 无法判定，按「还活着」处理（宁可让用户多点一次重试，也别误踢）。
const probeHttp = axios.create({ baseURL: apiBase(), timeout: 8000 })
let aliveProbe = null
function tokenAlive(token) {
  if (!aliveProbe) {
    aliveProbe = probeHttp
      .get('/auth/me', { headers: { Authorization: 'Bearer ' + token } })
      .then((r) => r.status === 200)
      .catch((e) => !(e.response && e.response.status === 401))
      .finally(() => { aliveProbe = null })
  }
  return aliveProbe
}

/** 跳登录页：按当前入口选路由表，公开页不踢 */
function redirectToLogin() {
  const mobile = !!window.__KB_MOBILE__
  const loadRouter = mobile ? () => import('../router/mobile') : () => import('../router')
  loadRouter().then((m) => {
    // 用当前地址解析目标路由（首次导航未完成时 currentRoute 还停在 START_LOCATION，
    // 直接读 meta 会误判，所以按 pathname 重新 resolve 一次）
    const r = m.default.resolve(window.location.pathname)
    if (r && r.meta && r.meta.public) return
    m.default.push('/login')
  }).catch(() => {})
}

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('kb_token')
  if (token) config.headers.Authorization = 'Bearer ' + token
  return config
})

api.interceptors.response.use(
  (res) => res,
  async (err) => {
    if (err.response && err.response.status === 401) {
      const token = localStorage.getItem('kb_token')
      if (!token) {
        // 本来就没登录（匿名访问受保护接口）：直接按未登录处理
        redirectToLogin()
        return Promise.reject(err)
      }
      // 探测放后台：原实现 await 之后再 reject，调用方的 catch/finally（loading、错误提示）
      // 会被这一个探测拖住最长 8 秒。这里先按原样把错误抛回去，探测结果只用来决定是否踢人。
      //
      // ⚠️ 确认踢人时也不清离线文档缓存：读路径（getCachedDoc/listCachedDocs）已按 userId
      //   严格过滤，换号/令牌失效后不会读到前任的缓存，清它纯属自伤。
      //   踩坑（2026-10-14）：应用更新/热更期间一次 401 就把整个 cache 表清空，
      //   用户下载的离线文档全部消失。IndexedDB 能跨版本存活，别的东西别再动它。
      const probed = token;
      tokenAlive(probed).then((alive) => {
        if (alive) return          // 令牌有效 → 接口层面的 401，不动登录态
        // 探测期间可能已经换了令牌（本页重新登录 / 别处登录）：只在令牌没变时才清
        if (localStorage.getItem('kb_token') !== probed) return
        localStorage.removeItem('kb_token')
        window.dispatchEvent(new Event('kb-unauthorized'))
        redirectToLogin()
      }).catch(() => { /* 探测本身失败：按未知处理，不踢人 */ })
      return Promise.reject(err)
    }
    // 演示账号写操作被拒（403 + demo:true）：给出统一、明确的「演示账户不能…」提示，
    // 而不是各页面零散的错误文案；标记 err.demo 供调用处识别并静默处理。
    const rdata = err.response && err.response.data
    if (err.response && err.response.status === 403 && rdata && rdata.demo) {
      err.demo = true
      if (!err.__silent && !err.config?.silent) ElMessage.warning(rdata.error || '演示账户不能执行该操作')
      return Promise.reject(err)
    }
    // 网络故障（无 status）：连不上 / 超时 / DNS 失败 / 被 CORS 拦截 / 服务器重启中。
    // 这是弱网与离线时的常态，页面会走本地缓存或空态展示。
    // ⚠️ 不能只看 navigator.onLine —— 手机连着 WiFi 但无外网时 onLine 仍是 true，
    //    旧逻辑会走 5xx 分支、每个失败请求弹一次「服务器异常」→ 刷屏 + 误以为「App 打不开」。
    //    因此对「无响应」一律静默，仅打标记供页面识别（顶部离线条已有提示）。
    const status = err.response && err.response.status
    if (!status) {
      err.network = true
      return Promise.reject(err)
    }
    // 5xx：服务端错误（重启 / 故障）。节流提示：60 秒内只弹一次，避免故障期刷屏。
    if (status >= 500) {
      err.server = true
      const now = Date.now()
      if (!err.__silent && !err.config?.silent && now - lastServerErrAt > 60000) {
        lastServerErrAt = now
        ElMessage.error('服务暂时不可用，请稍后重试')
      }
    }
    return Promise.reject(err)
  }
)

export default api
