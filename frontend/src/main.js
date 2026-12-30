import { createApp } from 'vue'
import { createPinia } from 'pinia'
// Element Plus 按需引入：只注册项目实际用到的组件与指令。
// JS 走 tree-shake（package.json sideEffects 已排除 es 目录）；CSS 用各组件
// 的 style/css 单独引入，替换全量 360KB 的 dist/index.css。
// ⚠️ 新增页面用到新组件时：在下面 import 与 EP_COMPONENTS 各补一行，
// 并在 style 清单里补对应样式，否则组件解析不到（静默空白）或无样式。
import {
  ElAlert, ElAside, ElAutocomplete, ElAvatar, ElAvatarGroup, ElBadge, ElButton, ElCard,
  ElCheckbox, ElCheckboxGroup, ElCol, ElColorPicker, ElContainer, ElDatePicker,
  ElDialog, ElDivider, ElDrawer, ElDropdown, ElDropdownItem, ElDropdownMenu,
  ElEmpty, ElForm, ElFormItem, ElHeader, ElIcon, ElImage, ElInput, ElInputNumber, ElMain,
  ElMenu, ElMenuItem, ElOption, ElPageHeader, ElPagination, ElPopconfirm,
  ElPopover, ElProgress, ElRadio, ElRadioButton, ElRadioGroup, ElRow, ElSelect,
  ElSkeleton, ElSlider, ElSubMenu, ElSwitch, ElTabPane, ElTable, ElTableColumn,
  ElTabs, ElTag, ElTimeline, ElTimelineItem, ElTooltip, ElTree, ElTreeSelect,
  ElDescriptions, ElDescriptionsItem, ElUpload, ElWatermark, ElConfigProvider, ElLoadingDirective,
  ElMessage
} from 'element-plus'
import 'element-plus/theme-chalk/dark/css-vars.css'
// —— 按需样式：56 个组件 + message/message-box/loading（命令式 API/指令）——
import 'element-plus/es/components/alert/style/css'
import 'element-plus/es/components/aside/style/css'
import 'element-plus/es/components/autocomplete/style/css'
import 'element-plus/es/components/avatar/style/css'
import 'element-plus/es/components/avatar-group/style/css'
import 'element-plus/es/components/badge/style/css'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/card/style/css'
import 'element-plus/es/components/checkbox/style/css'
import 'element-plus/es/components/checkbox-group/style/css'
import 'element-plus/es/components/col/style/css'
import 'element-plus/es/components/color-picker/style/css'
import 'element-plus/es/components/container/style/css'
import 'element-plus/es/components/date-picker/style/css'
import 'element-plus/es/components/dialog/style/css'
import 'element-plus/es/components/divider/style/css'
import 'element-plus/es/components/drawer/style/css'
import 'element-plus/es/components/dropdown/style/css'
import 'element-plus/es/components/dropdown-item/style/css'
import 'element-plus/es/components/dropdown-menu/style/css'
import 'element-plus/es/components/empty/style/css'
import 'element-plus/es/components/form/style/css'
import 'element-plus/es/components/form-item/style/css'
import 'element-plus/es/components/header/style/css'
import 'element-plus/es/components/icon/style/css'
import 'element-plus/es/components/image/style/css'
import 'element-plus/es/components/image-viewer/style/css'
import 'element-plus/es/components/input/style/css'
import 'element-plus/es/components/input-number/style/css'
import 'element-plus/es/components/main/style/css'
import 'element-plus/es/components/menu/style/css'
import 'element-plus/es/components/menu-item/style/css'
import 'element-plus/es/components/option/style/css'
import 'element-plus/es/components/page-header/style/css'
import 'element-plus/es/components/pagination/style/css'
import 'element-plus/es/components/popconfirm/style/css'
import 'element-plus/es/components/popover/style/css'
import 'element-plus/es/components/progress/style/css'
import 'element-plus/es/components/radio/style/css'
import 'element-plus/es/components/radio-button/style/css'
import 'element-plus/es/components/radio-group/style/css'
import 'element-plus/es/components/row/style/css'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/skeleton/style/css'
import 'element-plus/es/components/slider/style/css'
import 'element-plus/es/components/sub-menu/style/css'
import 'element-plus/es/components/switch/style/css'
import 'element-plus/es/components/tab-pane/style/css'
import 'element-plus/es/components/table/style/css'
import 'element-plus/es/components/table-column/style/css'
import 'element-plus/es/components/tabs/style/css'
import 'element-plus/es/components/tag/style/css'
import 'element-plus/es/components/timeline/style/css'
import 'element-plus/es/components/timeline-item/style/css'
import 'element-plus/es/components/tooltip/style/css'
import 'element-plus/es/components/tree/style/css'
import 'element-plus/es/components/tree-select/style/css'
import 'element-plus/es/components/descriptions/style/css'
import 'element-plus/es/components/descriptions-item/style/css'
import 'element-plus/es/components/upload/style/css'
import 'element-plus/es/components/watermark/style/css'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import 'element-plus/es/components/loading/style/css'
import 'element-plus/es/components/config-provider/style/css'
import {
  House, EditPen, Files, Star, Medal, Document, DocumentCopy, User,
  CircleClose, UserFilled, Expand, Fold, Sunny, Moon, Bell, Clock, Menu, DataLine, Collection, Notification,   ChatDotRound, Picture, VideoCamera,
  Reading, Notebook, Trophy, ArrowLeft, Close, Check, Folder, InfoFilled,
  Setting, Tools, Edit, Warning, Switch, Delete, Key, Grid, Stamp, OfficeBuilding, Finished, Management, Suitcase, Box, Brush, Cpu, SetUp, Search,
  Upload,   // 侧边栏「我的文件」图标（此前漏注册 → 菜单里图标空白）
  // 2026-10-26 菜单去重：这些原本多条目共用同一个图标，看着像「同一个功能」
  Monitor, Promotion, Connection, Postcard, FolderOpened, Tickets, List, TrendCharts, Operation,
  Memo, PriceTag,
  Compass   // 顶栏「快速跳转」图标（原来漏注册 → 按钮只剩文字）
} from '@element-plus/icons-vue'
import App from './App.vue'
import router from './router'
import { stackTable } from './utils/stackTable'
import './theme.css'
import './ui-polish.css'
import './responsive.css'
import { adoptNativeToken } from './utils/nativeToken.js'
import { isKotlinNativeShell, cleanupNativeShellSw } from './utils/nativeShell.js'

// 初始化主题：localStorage('kb_theme') 优先，否则跟随系统偏好
const savedTheme = localStorage.getItem('kb_theme')
const prefersDark = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches
if (savedTheme === 'dark' || (savedTheme === null && prefersDark)) {
  document.documentElement.classList.add('dark')
}

// 原生壳 / 桌面 WebView 的登录态：在 createApp 与任何 useAuthStore() 之前落盘（见 utils/nativeToken）
adoptNativeToken({ allowUrl: true })

// Kotlin 原生壳 WebView 自愈清理：防止此前访问 /m/ 时注册的 Service Worker 劫持协同编辑页
if (isKotlinNativeShell()) cleanupNativeShellSw()

const app = createApp(App)

// 按需注册 Element Plus 组件（模板里直接写 <el-xxx> 靠全局注册解析）
const EP_COMPONENTS = {
  ElAlert, ElAside, ElAutocomplete, ElAvatar, ElAvatarGroup, ElBadge, ElButton, ElCard,
  ElCheckbox, ElCheckboxGroup, ElCol, ElColorPicker, ElContainer, ElDatePicker,
  ElDialog, ElDivider, ElDrawer, ElDropdown, ElDropdownItem, ElDropdownMenu,
  ElEmpty, ElForm, ElFormItem, ElHeader, ElIcon, ElImage, ElInput, ElInputNumber, ElMain,
  ElMenu, ElMenuItem, ElOption, ElPageHeader, ElPagination, ElPopconfirm,
  ElPopover, ElProgress, ElRadio, ElRadioButton, ElRadioGroup, ElRow, ElSelect,
  ElSkeleton, ElSlider, ElSubMenu, ElSwitch, ElTabPane, ElTable, ElTableColumn,
  ElTabs, ElTag, ElTimeline, ElTimelineItem, ElTooltip,   ElTree, ElTreeSelect, ElDescriptions, ElDescriptionsItem,
  ElUpload, ElWatermark, ElConfigProvider
}
for (const [key, component] of Object.entries(EP_COMPONENTS)) {
  app.component(key, component)
}
// v-loading 指令（服务端同款 Loading）
app.directive('loading', ElLoadingDirective)

// 按需注册 Element Plus 图标（仅注册实际用到的图标，避免全量注册撑大主包）
const icons = {
  House, EditPen, Files, Star, Medal, Document, DocumentCopy, User,
  CircleClose, UserFilled, Expand, Fold, Sunny, Moon, Bell, Clock, Menu, DataLine, Collection, Notification,   ChatDotRound, VideoCamera, Picture,
  Reading, Notebook, Trophy, ArrowLeft, Close, Check, Folder, InfoFilled,
  Setting, Tools, Edit, Warning, Switch, Delete, Key, Grid, Stamp, OfficeBuilding, Finished, Management, Suitcase, Box, Brush, Cpu, SetUp, Search,
  Upload,   // 侧边栏「我的文件」图标
  Compass   // 顶栏「快速跳转」（原来只在模板里用了，没注册 → 图标空白）
}
for (const [key, component] of Object.entries(icons)) {
  app.component(key, component)
}

// 全局指令：窄屏把 el-table 转成卡片堆叠列表（详见 utils/stackTable.js）
app.directive('stack-table', stackTable)

// 演示账号只读拦截（全局、捕获阶段）：
// 演示账号（auth.isDemo）点击「保存/新建/删除/发布…」等写操作按钮时，直接弹出统一提示并阻止事件继续，
// 无需逐页改造。真实的兜底仍在服务端（403 + {demo:true}）。
// 注意：本文件不直接依赖 pinia 实例，演示状态通过 window.__kbIsDemo 由 store 侧同步（见 store/auth.js）。
const DEMO_WRITE_BTN = /保存|提交|确认|确定|新建|新增|添加|创建|删除|移除|编辑|修改|发布|通过|驳回|导入|上传|重命名|停用|启用|重置|恢复|清空|审批|发放|调整|设默认|绑定|解绑|同意|拒绝/
document.addEventListener('click', (e) => {
  if (typeof window.__kbIsDemo !== 'function' || !window.__kbIsDemo()) return
  const t = e.target
  const btn = t && t.closest && t.closest('button, .el-button, [role="button"]')
  if (!btn) return
  if (btn.disabled || btn.classList.contains('is-disabled')) return
  const text = (btn.innerText || btn.textContent || '').trim()
  if (!text || !DEMO_WRITE_BTN.test(text)) return
  // 只读弹窗（ElMessageBox 的「确定 / 取消」）里没有输入控件，点确定只是关掉提示，
  // 拦下来反而让人以为页面坏了（UI 评审 2026-12-08）
  // 注意只能取最外层 .el-message-box：写成 「.el-message-box, .el-message-box__btns」时
  // closest 会先命中最靠内的按钮行（__btns），里面永远查不到输入框 → 带输入框的 prompt 也被放行
  const box = btn.closest('.el-message-box')
  if (box && !box.querySelector('input, textarea, .el-select, .el-checkbox, .el-radio')) return
  e.preventDefault()
  e.stopPropagation()
  if (e.stopImmediatePropagation) e.stopImmediatePropagation()
  ElMessage.warning('演示账户不能执行写操作（' + text.replace(/\s+/g, '') + '），请使用正式账号')
}, true)

// 表单回车提交绕过了按钮点击：在输入框里按回车时同样拦下
document.addEventListener('keydown', (e) => {
  if (e.key !== 'Enter' || e.isComposing) return
  if (typeof window.__kbIsDemo !== 'function' || !window.__kbIsDemo()) return
  const t = e.target
  if (!t || !t.closest) return
  const field = t.closest('input, textarea')
  if (!field) return
  // 只拦「表单/弹窗里的回车提交」：顶栏搜索、命令面板、按编号查询这类只读回车照常走，
  // 否则会出现「弹了警告但搜索还是执行」的自相矛盾
  const scope = field.closest('form, .el-dialog, .el-message-box')
  if (!scope) return
  // 多行文本框里的回车是编辑正文，Ctrl/⌘+Enter 是各编辑器的提交快捷键，都不拦
  if (field.tagName === 'TEXTAREA') return
  e.preventDefault()
  e.stopPropagation()
  ElMessage.warning('演示账户不能提交，请使用正式账号')
}, true)

// 全局错误兜底：把未捕获异常显示成页面底部浮条（避免 Vite 红色浮层反复闪屏）
function reportError(msg) {
  console.error(msg)
  let el = document.getElementById('kb-error-banner')
  if (!el) {
    el = document.createElement('div')
    el.id = 'kb-error-banner'
    el.style.cssText = 'position:fixed;left:12px;bottom:12px;max-width:90vw;z-index:99999;background:#7f1d1d;color:#fff;padding:10px 14px;border-radius:8px;font:12px/1.5 ui-monospace,monospace;white-space:pre-wrap;box-shadow:0 6px 24px rgba(0,0,0,.3);cursor:pointer;max-height:40vh;overflow:auto'
    el.onclick = () => el.remove()
    document.body.appendChild(el)
  }
  // 生产环境不要把完整堆栈糊给最终用户（既吓人又泄露内部结构）：
  // 只给一句温和提示，堆栈留在控制台和 console.error 里
  if (import.meta.env.DEV) {
    el.textContent = '⚠️ 运行时报错（点我关闭）：\n' + msg
  } else {
    el.textContent = '页面出现了一点异常，刷新一下通常就好（点我关闭）'
    el.style.background = '#334155'
    el.style.font = '13px/1.6 system-ui,sans-serif'
  }
}
window.__kbError = reportError
app.config.errorHandler = (err, _vm, info) => reportError((err && err.stack) || String(err) + '\n' + info)
// ResizeObserver loop 是浏览器在布局重排时的无害警告（Element Plus 表格/分页常见），不应当作运行时错误兜出红条
// 另：reportAllChanges / startTime 来自外部注入的 web-vitals 性能探针（浏览器扩展或企业监控脚本，非本应用代码），
// 其 PerformanceObserver 偶发读到 undefined entry 抛错，与本应用功能无关，同样过滤，避免红条刷屏。
window.addEventListener('error', (e) => {
  const m = e.message || (e.error && e.error.message) || ''
  // ResizeObserver loop 是浏览器在布局重排时的无害警告（Element Plus 常见）；
  // reportAllChanges/startTime 是外部注入的 web-vitals 探针（扩展/监控脚本）偶发抛错。
  // 两者均为已知无害项：preventDefault 连控制台打印一并静默，其余错误照常上报红条。
  if (m.includes('ResizeObserver loop completed with undelivered notifications')) { e.preventDefault(); return }
  if (m.includes('reportAllChanges') || m.includes("reading 'startTime'") || m.includes('reading "startTime"')) { e.preventDefault(); return }
  reportError((e.error && e.error.stack) || e.message)
})
window.addEventListener('unhandledrejection', (e) => reportError('Promise: ' + ((e.reason && e.reason.stack) || e.reason)))

// ---------- 跨域 iframe 登录态桥接（App 内的管理页） ----------
// 场景：App 里「管理页」是 iframe 嵌本页 —— 父页跑在 Capacitor 的 https://localhost（本地包），
// 子页（本页）跑在站点域名，**跨域 → localStorage 不共享** → 子页拿不到 kb_token
// → 被路由守卫弹到登录页（用户明明在 App 里登录过了）。
// 父页 MobileEmbed 会在 iframe 加载后 postMessage 一个 { type:'kb:auth', token }。
// 安全：只接受受信任来源（Capacitor 本地容器 / 本站自身），其余一律忽略。
;(function initAuthBridge() {
  // http://localhost 在 Android 上用不到，收掉：白名单越宽，可注入 token 的来源越多（外部复审 2026-10-09）
  const TRUSTED = ['https://localhost', 'capacitor://localhost', location.origin]
  window.addEventListener('message', (ev) => {
    const d = ev.data
    if (!d || d.type !== 'kb:auth' || typeof d.token !== 'string' || !d.token) return
    if (!TRUSTED.includes(ev.origin)) return
    let cur = ''
    try { cur = localStorage.getItem('kb_token') || '' } catch { return }
    if (cur === d.token) return                     // 同一个 token，什么都不用做（避免刷新循环）
    try { localStorage.setItem('kb_token', d.token) } catch { return }
    // 落盘后要让路由守卫重跑：停在登录页就直奔 redirect 目标，否则原地刷新
    try {
      const u = new URL(location.href)
      if (u.pathname === '/login') {
        // open redirect 防护：只接受同源站内路径，拦下 //、/\、反斜杠绕过（外部复审 2026-10-09）
        let redirect = u.searchParams.get('redirect') || '/'
        if (!redirect.startsWith('/') || redirect.startsWith('//') || redirect.startsWith('/\\')) {
          redirect = '/'
        } else {
          try {
            if (new URL(redirect, location.origin).origin !== location.origin) redirect = '/'
          } catch { redirect = '/' }
        }
        location.replace(redirect)
      } else location.reload()
    } catch { location.reload() }
  })
})()


/* ---- 新版本检测（构建时注入 meta app-version）：部署后无需用户手动强刷 ----
 * 场景：SPA 内路由切换不会重新拉取 JS，用户会一直跑内存里的旧 bundle；
 * 每 10 分钟 / 切回标签页时比对线上 index.html 的版本号，发现新版弹「立即刷新」。
 */
;(function watchVersion() {
  const cur = document.querySelector('meta[name="app-version"]')?.getAttribute('content') || ''
  if (!cur) return
  let busy = false
  let shown = false
  const probe = async () => {
    if (busy || shown || document.hidden) return
    busy = true
    try {
      const res = await fetch('/index.html?_v=' + Date.now(), { cache: 'no-store' })
      if (res.ok) {
        const m = (await res.text()).match(/name="app-version" content="([^"]+)"/)
        if (m && m[1] && m[1] !== cur) showBar()
      }
    } catch { /* 离线/网络异常忽略 */ } finally { busy = false }
  }
  const showBar = () => {
    shown = true
    if (document.getElementById('kb-update-bar')) return
    const el = document.createElement('div')
    el.id = 'kb-update-bar'
    el.style.cssText = 'position:fixed;left:50%;transform:translateX(-50%);top:14px;z-index:99999;display:flex;align-items:center;gap:10px;padding:8px 14px;border-radius:999px;background:#4f46e5;color:#fff;font-size:13px;box-shadow:0 8px 24px rgba(79,70,229,.35)'
    el.innerHTML = '<span>检测到新版本，刷新后生效</span><button type="button" style="border:0;background:#fff;color:#4f46e5;border-radius:999px;padding:3px 10px;font-size:12px;cursor:pointer">立即刷新</button>'
    el.querySelector('button').addEventListener('click', () => location.reload())
    document.body.appendChild(el)
  }
  setTimeout(probe, 8 * 1000)             // 启动 8 秒后首查（部署后切回页面很快就能看到提示）
  setInterval(probe, 10 * 60 * 1000)
  document.addEventListener('visibilitychange', () => { if (!document.hidden) probe() })
})()

app.use(createPinia()).use(router).mount('#app')
// 首屏占位要等「首次导航完成」再撤：mount() 是同步返回的，这时路由守卫的登录态核验（弱网最长 6s）
// 与首屏 chunk 下载都还没结束，提前撤掉等于又露出一段白屏。isReady 在导航 settle 后 resolve。
router.isReady().catch(() => {}).finally(() => document.getElementById('boot-loading')?.remove())
