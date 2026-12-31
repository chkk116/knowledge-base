<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import QRCode from 'qrcode'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ssoOptions, ssoLdapLogin, forgotPwd } from '../api/auth'
import { User, Lock, Promotion, ChatDotRound, ChatLineRound } from '@element-plus/icons-vue'
import { useAuthStore } from '../store/auth'
import SlideCaptcha from '../components/SlideCaptcha.vue'
import SiteFooter from '../components/SiteFooter.vue'
import { resolveUrl } from '../utils/runtimeBase'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const username = ref('')
const password = ref('')
const captchaToken = ref('')
const slidePassed = ref(false)
const loading = ref(false)
/** 忘记密码：已启用 SMTP 时弹窗通过绑定邮箱自助发送重置链接；未启用时引导管理员生成一次性链接 */
const mailEnabled = ref(false)
const forgotOpen = ref(false)
const forgotEmail = ref('')
const forgotBusy = ref(false)
const forgotMsg = ref('')
const forgotOk = ref(false)
const forgotCaptchaOpen = ref(false)
const forgotCaptchaNonce = ref(0)

function showForgot() {
  if (!mailEnabled.value) {
    ElMessageBox.alert(
      '请联系管理员在「用户管理」中为你生成一次性重置链接（30 分钟内有效），打开链接即可自己设置新密码。',
      '忘记密码',
      { confirmButtonText: '知道了' }
    ).catch(() => {})
    return
  }
  forgotEmail.value = ''
  forgotMsg.value = ''
  forgotOk.value = false
  forgotOpen.value = true
}

function submitForgot() {
  const email = forgotEmail.value.trim()
  if (!/^[^@\s]+@[^@\s]+\.[A-Za-z]{2,}$/.test(email)) {
    forgotOk.value = false
    forgotMsg.value = '请输入正确的邮箱地址'
    return
  }
  forgotMsg.value = ''
  forgotCaptchaNonce.value++
  forgotCaptchaOpen.value = true
}

async function onForgotSlideSuccess(token) {
  forgotCaptchaOpen.value = false
  forgotBusy.value = true
  forgotMsg.value = ''
  try {
    const { data } = await forgotPwd(forgotEmail.value.trim(), token)
    forgotOk.value = true
    forgotMsg.value = data?.message || '如果该邮箱已绑定并完成验证，重置链接已发送（30 分钟内有效）。'
  } catch (e) {
    forgotOk.value = false
    forgotMsg.value = e?.response?.data?.error || e?.message || '发送失败，请稍后再试'
  } finally {
    forgotBusy.value = false
  }
}

const captchaOpen = ref(false)
const captchaNonce = ref(0)

// ---------- App 扫一扫登录（2026-11-29） ----------
// 页面生成一张一次性票据 → 显示成二维码 / 8 位登录码 → App（已登录）扫码后调 confirm 绑定 →
// 这里轮询拿到 token 完成登录。二维码里只有随机票据，不含任何令牌，被拍照也无法登录。
const qrMode = ref(false)
const qrImage = ref('')
const qrCode = ref('')
const qrHint = ref('')
let qrTicket = ''
// 票据密钥：只在本页内存里，不进二维码；没有它别人拿到 ticket 也换不到会话
let qrSecret = ''
let qrTimer = 0
let qrGen = 0   // 请求代号：连点刷新时只让最后一次请求落地

function stopQrPolling() {
  qrGen++   // 让还在飞的请求作废，避免卸载/刷新后又被挂上定时器
  if (qrTimer) {
    clearInterval(qrTimer)
    qrTimer = 0
  }
}
onUnmounted(stopQrPolling)

async function startQrLogin() {
  stopQrPolling()
  const gen = ++qrGen   // 连点「刷新」时只让最后一次请求落地
  qrTicket = ''
  qrImage.value = ''
  qrCode.value = ''
  qrHint.value = '正在生成登录码…'
  try {
    const r = await fetch(resolveUrl('/api/auth/qr/ticket'), { method: 'POST' })
    const d = await r.json().catch(() => ({}))
    // 限流等业务失败也是 HTTP 200 + {error}（后端 BizException 走全局处理），所以还要看有没有 ticket
    if (gen !== qrGen) return   // 已被更新的请求取代
    if (!r.ok || !d.ticket) throw new Error(d?.error || '获取登录码失败')
    qrTicket = d.ticket
    qrSecret = d.secret || ''
    qrCode.value = d.code || ''
    const img = await QRCode.toDataURL(d.scanContent || ('KBQR:' + d.ticket), {
      width: 220, margin: 1, errorCorrectionLevel: 'M',
      color: { dark: '#1e2a3f', light: '#ffffff' }
    })
    if (gen !== qrGen) return   // 生成图片期间又点了刷新：这张丢掉，别再起定时器
    qrImage.value = img
    qrHint.value = '用 App「扫一扫」扫码或输入登录码，扫完请在手机上确认登录'
    qrTimer = setInterval(pollQr, 1500)
  } catch (e) {
    qrHint.value = e.message || '获取登录码失败，请重试'
  }
}

async function pollQr() {
  if (!qrTicket) return
  try {
    const r = await fetch(resolveUrl('/api/auth/qr/status?ticket=' + encodeURIComponent(qrTicket)
      + '&secret=' + encodeURIComponent(qrSecret)))
    const d = await r.json().catch(() => ({}))
    if (!r.ok) return   // 限流或网络抖动：下一轮再试，不打断用户
    if (d.status === 'CONFIRMED') {
      stopQrPolling()
      qrTicket = ''
      auth.applySession(d)
      ElMessage.success('扫码登录成功')
      afterLogin()
    } else if (d.status === 'SCANNED') {
      qrHint.value = '已在手机上扫描，请在手机上点击「确认登录」'
    } else if (d.status === 'REJECTED') {
      stopQrPolling()
      qrTicket = ''
      qrImage.value = ''
      qrCode.value = ''
      qrHint.value = '已在手机上拒绝本次登录，请点「刷新二维码」重新获取'
    } else if (d.status === 'EXPIRED' || d.status === 'UNKNOWN') {
      stopQrPolling()
      qrTicket = ''
      qrHint.value = '二维码已过期，点「刷新二维码」重新获取'
    } else {
      qrHint.value = '用 App「扫一扫」扫上面的二维码（或输入登录码），扫完请在手机上确认登录'
    }
  } catch (e) { /* 网络抖动忽略，下一轮重试 */ }
}

function toggleQr() {
  qrMode.value = true
  if (!qrTicket) startQrLogin()
}

/**
 * 桌面端「用 App 扫一扫登录」会打开本页并带 `?qrshow=<ticket>&code=<code>`：
 * 本页只负责把二维码画出来（桌面端没有二维码库），**不轮询、不在这里登录**，
 * 会话由桌面进程用同一张票据自己换走。这样 token 不会经过浏览器。
 */
async function renderQrShowMode() {
  const tk = String(route.query.qrshow || '')
  if (!tk) return
  qrMode.value = true
  // 不再直接拿 URL 里的 ticket 画图：票据可以被人做成链接发出去钓鱼，
  // 必须回服务端确认「这张票是在发起登录的那台机器上打开的」才给展示。
  qrHint.value = '正在向发起登录的电脑确认…'
  try {
    const r = await fetch(resolveUrl('/api/auth/qr/show?ticket=' + encodeURIComponent(tk)))
    const d = await r.json().catch(() => ({}))
    if (!r.ok || d.error || !d.scanContent) {
      qrHint.value = d.error || '这张登录码无法在当前设备展示，请回到发起登录的电脑上点「重新获取」'
      return
    }
    qrCode.value = d.code || String(route.query.code || '')
    qrHint.value = '这是你在电脑上发起的登录：用 App「扫一扫」扫码，或把登录码输进 App；登录后本页可关闭'
    qrImage.value = await QRCode.toDataURL(d.scanContent, {
      width: 220, margin: 1, errorCorrectionLevel: 'M',
      color: { dark: '#1e2a3f', light: '#ffffff' }
    })
  } catch (e) {
    qrHint.value = '二维码生成失败，请回到桌面端点「重新获取」'
  }
}

function onSlideSuccess(tk) {
  captchaToken.value = tk
  slidePassed.value = true
  doLogin()
}
function openCaptcha() {
  if (slidePassed.value) return
  captchaOpen.value = true
}
function onCaptchaClose() {
  captchaOpen.value = false
}

/** 登录成功后的统一跳转（密码 / 域账号 / 扫码三条路径共用，避免三份跳转逻辑漂移） */
function afterLogin() {
  // 只认站内相对路径：//evil.com、/\evil.com、http://… 一律回默认页，
  // 否则登录成功后会把人送到外站（pushState 对跨源 URL 还会直接抛错卡在登录页）
  // 所有登录路径统一落首页：原先管理员走 /admin/docs、普通用户走 /，同一个动作两种落地页
  const fallback = '/'
  const rawRedirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  let redirect = (rawRedirect.startsWith('/') && !rawRedirect.startsWith('//') && !rawRedirect.startsWith('/\\'))
    ? rawRedirect
    : fallback
  // App 内（main-mobile.js 会设 window.__KB_MOBILE__）：桌面路由不存在，一律回移动端首页；
  // 仅放行 /m 前缀（外层如需带回某移动端页时会带全路径）
  if (window.__KB_MOBILE__) {
    const r = String(redirect)
    redirect = r.startsWith('/m') ? r : '/home'
  }
  router.push(redirect)
}

async function doLogin() {
  loading.value = true
  try {
    await auth.login(username.value.trim(), password.value, captchaToken.value, '')
    captchaOpen.value = false
    ElMessage.success('登录成功')
    afterLogin()
  } catch (e) {
    const data = e.response?.data || {}
    const msg = data.error || data.message || (e.biz && e.message) || '登录失败'
    const code = data.code || e.code || ''
    slidePassed.value = false
    const isCredential = msg.includes('用户名或密码') || msg.includes('密码错误') || msg.includes('禁用')
    // 服务端给了错误码就按码判断；没有码的旧版本才退回文案启发式。
    // 限流提示不该弹滑块——滑块救不了「10 分钟后再试」，只会让人白拖一次
    const needCaptcha = code ? code === 'CAPTCHA_REQUIRED' : (!isCredential && !msg.includes('频繁'))
    if (needCaptcha) {
      captchaNonce.value++
      captchaOpen.value = true
      ElMessage.error(msg)
    } else {
      captchaOpen.value = false
      ElMessage.error(msg)
    }
  } finally {
    loading.value = false
  }
}

const ldapEnabled = ref(false)
const oidcEnabled = ref(false)
const wechatEnabled = ref(false)
const qqEnabled = ref(false)
const githubEnabled = ref(false)
const giteeEnabled = ref(false)
const wpsEnabled = ref(false)
const oidcLabel = ref('企业单点登录')

function startOidc() {
  // origin 由后端带进回调地址，登录完成后 302 回本站 /sso?token=…
  window.location.href = resolveUrl('/api/auth/sso/oidc/start?origin=' + encodeURIComponent(window.location.origin))
}

// 第三方扫码登录：直接整页跳到后端的 start（后端会 302 到对方的授权页）
function startSocial(provider) {
  window.location.href = resolveUrl(`/api/auth/sso/${provider}/start?origin=` + encodeURIComponent(window.location.origin))
}
const ldapMode = ref(false)

async function loadSsoOptions() {
  try {
    const { data } = await ssoOptions()
    ldapEnabled.value = !!(data && data.ldap)
    oidcEnabled.value = !!(data && data.oidc)
    wechatEnabled.value = !!(data && data.wechat)
    qqEnabled.value = !!(data && data.qq)
    githubEnabled.value = !!(data && data.github)
    giteeEnabled.value = !!(data && data.gitee)
    wpsEnabled.value = !!(data && data.wps)
    if (data && data.oidcLabel) oidcLabel.value = data.oidcLabel
  } catch { /* 身份源未配置/接口异常：保持普通登录 */ }
}

async function doLdapLogin() {
  if (!username.value || !password.value) {
    ElMessage.warning('请输入域账号和密码')
    return
  }
  loading.value = true
  try {
    const { data } = await ssoLdapLogin(username.value.trim(), password.value)
    auth.applySession(data)
    ElMessage.success('登录成功')
    // 走统一跳转：这里原来自己拼了一遍（且没做站内相对路径校验，可被 redirect=//evil.com 带到外站）
    afterLogin()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || (e.biz && e.message) || e.message || '域账号登录失败')
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (ldapMode.value) return doLdapLogin()
  if (!username.value || !password.value) {
    ElMessage.warning('请输入账号和密码')
    return
  }
  if (slidePassed.value) {
    doLogin()
    return
  }
  captchaOpen.value = true
}

// 3D 插画的微妙视差（鼠标移动驱动 transform 微调）
const sceneRef = ref(null)
const onSceneMove = (e) => {
  const el = sceneRef.value
  if (!el) return
  const r = el.getBoundingClientRect()
  const dx = ((e.clientX - r.left) / r.width - 0.5) * 6
  const dy = ((e.clientY - r.top) / r.height - 0.5) * 4
  el.style.setProperty('--rx', dy.toFixed(2) + 'deg')
  el.style.setProperty('--ry', (-dx).toFixed(2) + 'deg')
  el.style.setProperty('--tx', (dx * 1.5).toFixed(1) + 'px')
  el.style.setProperty('--ty', (dy * 1.5).toFixed(1) + 'px')
}
const onSceneLeave = () => {
  const el = sceneRef.value
  if (!el) return
  el.style.setProperty('--rx', '0deg'); el.style.setProperty('--ry', '0deg')
  el.style.setProperty('--tx', '0px');  el.style.setProperty('--ty', '0px')
}

// 二维码：前端用 qrcode 包生成 SVG；内容地址由管理后台「登录页二维码」配置（未配置用内置默认）
// 若后台直接上传了二维码图片（wxImage/supportImage），优先显示图片（适合微信群截图类现成码）
// errorCorrectionLevel 'H'：中心有徽章遮挡，需要 30% 纠错才能稳定扫出
const wxImage = ref('')
const supportImage = ref('')
// 个性化二维码列表（2026-10-06）：后台「登录页二维码」可配任意数量，
// 每项 {label 下方文字, content 扫码内容(链接/任意文本), image 可选现成图片}
const qrItems = ref([])
onMounted(loadSsoOptions)
// 桌面端会带 ?qrshow=<ticket> 打开本页：只渲染二维码，不在这里登录
onMounted(renderQrShowMode)
onMounted(async () => {
  startParticles()
  let wxUrl = ''   // 未配置时不展示假二维码（原来是 example.com，扫码跳到无关站点）
  let supportUrl = ''
  let items = null
  try {
    const { data } = await fetch(resolveUrl('/api/public/login-config')).then(r => r.json()).then(d => ({ data: d }))
    if (data?.wxUrl) wxUrl = data.wxUrl
    if (data?.supportUrl) supportUrl = data.supportUrl
    if (data?.wxImage) wxImage.value = data.wxImage
    if (data?.supportImage) supportImage.value = data.supportImage
    mailEnabled.value = !!data?.mailEnabled
    if (data?.items) { try { items = JSON.parse(data.items) } catch (e) { items = null } }
  } catch (e) { /* 拉不到配置就用默认地址，不阻塞登录 */ }
  const opt = { type: 'svg', margin: 1, width: 96, errorCorrectionLevel: 'H', color: { dark: '#1e2a3f', light: '#ffffff' } }


  // 组装渲染列表：items 优先；无 items 时从旧字段迁移，保证向后兼容
  const list = Array.isArray(items) && items.length
    ? items.map((it) => ({ label: String(it.label ?? '').trim(), content: String(it.content ?? '').trim(), image: String(it.image ?? '').trim() }))
    : [
        { label: '微信扫码体验移动版', content: wxUrl, image: wxImage.value },
        { label: '技术支持', content: supportUrl, image: supportImage.value },
      ]
  for (const it of list) {
    if (!it.image && !it.content) continue   // 没有任何可扫码内容的项不渲染
    if (!it.image && it.content) {
      try { it.svg = await QRCode.toString(it.content, opt) } catch (e2) { it.svg = '' }
    }
    qrItems.value.push(it)
  }
})

// 语言切换（当前仅简体中文，预留 UI）
const langOpen = ref(false)
function toggleLang() { langOpen.value = !langOpen.value }
function pickLang(v) { langOpen.value = false; ElMessage.info('暂仅提供简体中文') }

// 离开登录页时停掉动画并解绑监听，避免后台空转
onUnmounted(() => { if (particleCleanup) particleCleanup() })

// ---------- 粒子连线动画（登录页左栏装饰） ----------
const particleCanvas = ref(null)
let particleRaf = 0
let particleCleanup = null

function startParticles() {
  const canvas = particleCanvas.value
  if (!canvas) return
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  // 尊重系统「减少动态效果」偏好：只画一帧静态图，不做动画
  const reduced = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches

  let w = 0, h = 0
  const resize = () => {
    const rect = canvas.getBoundingClientRect()
    const dpr = Math.min(window.devicePixelRatio || 1, 2)
    w = Math.max(1, rect.width); h = Math.max(1, rect.height)
    canvas.width = Math.round(w * dpr)
    canvas.height = Math.round(h * dpr)
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  }
  resize()

  // 数量按整页面积缩放，避免小屏过密
  const count = Math.max(30, Math.min(120, Math.round(w * h / 15000)))
  const rnd = (a, b) => a + Math.random() * (b - a)
  const pts = Array.from({ length: count }, () => {
    const bvx = rnd(-0.58, 0.58), bvy = rnd(-0.58, 0.58)   // 基础漂移速度（调大=更快）
    return { x: rnd(0, w), y: rnd(0, h), vx: bvx, vy: bvy, bvx, bvy, r: rnd(1.1, 2.2) }
  })

  const LINK = 110        // 粒子间连线距离阈值
  const ATTRACT_R = 190   // 鼠标吸引半径
  const CURSOR_LINK = 150 // 光标与粒子的连线距离
  const mouse = { x: 0, y: 0, on: false }
  const onMouse = (e) => {
    const rect = canvas.getBoundingClientRect()
    const x = e.clientX - rect.left, y = e.clientY - rect.top
    mouse.on = x >= 0 && y >= 0 && x <= rect.width && y <= rect.height
    mouse.x = x; mouse.y = y
  }
  const onMouseLeave = () => { mouse.on = false }
  window.addEventListener('mousemove', onMouse)
  document.documentElement.addEventListener('mouseleave', onMouseLeave)

  const isDark = () => document.documentElement.classList.contains('dark')

  function drawFrame() {
    const dark = isDark()
    const dotBase = dark ? '147, 180, 255' : '59, 110, 230'
    const lineBase = dark ? '129, 150, 255' : '79, 70, 229'
    ctx.clearRect(0, 0, w, h)
    for (const p of pts) {
      if (!reduced) {
        // 鼠标吸引：半径内柔和拉向光标，越近吸力越小（不会糊成一团）
        if (mouse.on) {
          const dx = mouse.x - p.x, dy = mouse.y - p.y
          const d = Math.sqrt(dx * dx + dy * dy) || 1
          if (d < ATTRACT_R && d > 26) {
            const f = (1 - d / ATTRACT_R) * 0.045
            p.vx += (dx / d) * f
            p.vy += (dy / d) * f
          }
        }
        // 限速 + 缓慢回归初始漂移，防止速度失控或粒子集体停摆
        p.vx *= 0.985; p.vy *= 0.985
        const sp = Math.hypot(p.vx, p.vy)
        if (sp > 2.6) { p.vx = p.vx / sp * 2.6; p.vy = p.vy / sp * 2.6 }
        if (sp < 0.12) { p.vx += (p.bvx - p.vx) * 0.03; p.vy += (p.bvy - p.vy) * 0.03 }
        p.x += p.vx; p.y += p.vy
        if (p.x < -10) p.x = w + 10; else if (p.x > w + 10) p.x = -10
        if (p.y < -10) p.y = h + 10; else if (p.y > h + 10) p.y = -10
      }
      ctx.beginPath()
      // 暗色模式下点缩小、透明度减半：避免在深色底上呈现刺眼的白点
      ctx.arc(p.x, p.y, dark ? p.r * 0.7 : p.r, 0, Math.PI * 2)
      ctx.fillStyle = `rgba(${dotBase}, ${dark ? 0.32 : 0.5})`
      ctx.fill()
    }
    // 光标连线：吸引半径内的粒子向鼠标拉出更亮的线，突出「吸」的体感
    if (mouse.on && !reduced) {
      for (const p of pts) {
        const dx = mouse.x - p.x, dy = mouse.y - p.y
        const d2 = dx * dx + dy * dy
        if (d2 > CURSOR_LINK * CURSOR_LINK) continue
        const a = (1 - Math.sqrt(d2) / CURSOR_LINK) * (dark ? 0.3 : 0.45)
        ctx.beginPath()
        ctx.moveTo(mouse.x, mouse.y)
        ctx.lineTo(p.x, p.y)
        ctx.strokeStyle = `rgba(${lineBase}, ${a.toFixed(3)})`
        ctx.lineWidth = 1
        ctx.stroke()
      }
    }
    for (let i = 0; i < pts.length; i++) {
      for (let j = i + 1; j < pts.length; j++) {
        const dx = pts[i].x - pts[j].x, dy = pts[i].y - pts[j].y
        const d2 = dx * dx + dy * dy
        if (d2 > LINK * LINK) continue
        const a = (1 - Math.sqrt(d2) / LINK) * (dark ? 0.18 : 0.32)
        ctx.beginPath()
        ctx.moveTo(pts[i].x, pts[i].y)
        ctx.lineTo(pts[j].x, pts[j].y)
        ctx.strokeStyle = `rgba(${lineBase}, ${a.toFixed(3)})`
        ctx.lineWidth = 1
        ctx.stroke()
      }
    }
  }

  const onResize = () => { resize(); drawFrame() }
  window.addEventListener('resize', onResize)

  if (reduced) {
    drawFrame()   // 静态一帧
  } else {
    const loop = () => { drawFrame(); particleRaf = requestAnimationFrame(loop) }
    particleRaf = requestAnimationFrame(loop)
  }

  particleCleanup = () => {
    window.removeEventListener('resize', onResize)
    window.removeEventListener('mousemove', onMouse)
    document.documentElement.removeEventListener('mouseleave', onMouseLeave)
    if (particleRaf) cancelAnimationFrame(particleRaf)
    particleRaf = 0
  }
}
</script>

<template>
  <div class="login-page">
    <!-- 粒子连线动画：铺满整页，带鼠标吸引；纯 Canvas，无第三方依赖 -->
    <canvas ref="particleCanvas" class="particles-canvas" aria-hidden="true"></canvas>
    <!-- 左侧：浅蓝渐变 + 3D 插画 + 底部二维码区 -->
    <aside class="login-hero">
      <div class="hero-bg"></div>
      <div ref="sceneRef" class="hero-scene" @mousemove="onSceneMove" @mouseleave="onSceneLeave">
        <!-- 等距 3D 插画：笔记本 + 平板 + 服务器堆叠（纯 SVG） -->
        <svg viewBox="0 0 520 360" class="hero-3d" preserveAspectRatio="xMidYMid meet">
          <defs>
            <linearGradient id="screenG" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stop-color="#cfe1ff"/><stop offset="1" stop-color="#9bbcff"/>
            </linearGradient>
            <linearGradient id="laptopBodyG" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stop-color="#eef4ff"/><stop offset="1" stop-color="#c8d6f4"/>
            </linearGradient>
            <linearGradient id="cardG" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0" stop-color="#ffffff"/><stop offset="1" stop-color="#e0eaff"/>
            </linearGradient>
            <linearGradient id="serverG" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stop-color="#5fa1ff"/><stop offset="1" stop-color="#2f6fe6"/>
            </linearGradient>
            <linearGradient id="tabletG" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0" stop-color="#7cb0ff"/><stop offset="1" stop-color="#4f86e6"/>
            </linearGradient>
            <radialGradient id="glowG" cx="50%" cy="55%" r="55%">
              <stop offset="0" stop-color="rgba(255,255,255,.95)"/>
              <stop offset="1" stop-color="rgba(255,255,255,0)"/>
            </radialGradient>
            <filter id="softS" x="-20%" y="-20%" width="140%" height="140%">
              <feGaussianBlur stdDeviation="2"/>
            </filter>
          </defs>

          <!-- 桌面投光（柔和地面光晕） -->
          <ellipse cx="260" cy="295" rx="200" ry="22" fill="#bcd3ff" opacity=".55" filter="url(#softS)"/>

          <!-- 笔记本电脑 -->
          <g transform="translate(60 110)">
            <!-- 屏幕 -->
            <path d="M0 110 L180 90 L180 0 L0 20 Z" fill="url(#laptopBodyG)" stroke="#a8c0e8" stroke-width="1"/>
            <path d="M14 102 L166 84 L166 14 L14 32 Z" fill="url(#screenG)"/>
            <!-- 屏幕上的 UI 抽象（卡片堆叠） -->
            <g transform="translate(28 36)">
              <rect width="48" height="36" rx="3" fill="url(#cardG)" stroke="#bcd2f0" stroke-width=".6"/>
              <rect x="56" width="62" height="36" rx="3" fill="url(#cardG)" stroke="#bcd2f0" stroke-width=".6"/>
              <circle cx="68" cy="20" r="6" fill="#3b82f6"/>
              <rect x="80" y="14" width="32" height="3" rx="1" fill="#7da3e6"/>
              <rect x="80" y="22" width="22" height="2.5" rx="1" fill="#a8c0e8"/>
              <rect x="14" y="6" width="22" height="3" rx="1" fill="#7da3e6"/>
              <rect x="14" y="14" width="34" height="2.5" rx="1" fill="#a8c0e8"/>
              <rect x="14" y="22" width="18" height="2.5" rx="1" fill="#a8c0e8"/>
              <circle cx="86" cy="58" r="8" fill="#3b82f6"/>
              <rect x="60" y="50" width="20" height="3" rx="1" fill="#7da3e6"/>
              <rect x="60" y="58" width="28" height="2.5" rx="1" fill="#a8c0e8"/>
            </g>
            <!-- 底座 -->
            <path d="M-10 110 L190 90 L210 110 L10 132 Z" fill="#dee8f7" stroke="#a8c0e8" stroke-width="1"/>
            <path d="M70 108 L130 105 L134 116 L74 119 Z" fill="#bcccf0" opacity=".7"/>
          </g>

          <!-- 平板（叠在笔记本右侧） -->
          <g transform="translate(248 138)">
            <rect width="92" height="118" rx="6" fill="url(#tabletG)" stroke="#3978e6" stroke-width="1"/>
            <rect x="6" y="6" width="80" height="106" rx="3" fill="#eef4ff"/>
            <!-- 平板上的列表 -->
            <g transform="translate(14 14)">
              <circle cx="6" cy="6" r="6" fill="#3b82f6"/>
              <rect x="18" y="3" width="48" height="3" rx="1" fill="#5a86cc"/>
              <rect x="18" y="10" width="32" height="2.5" rx="1" fill="#9bb8e8"/>
              <circle cx="6" cy="28" r="6" fill="#7cb0ff"/>
              <rect x="18" y="25" width="44" height="3" rx="1" fill="#5a86cc"/>
              <rect x="18" y="32" width="36" height="2.5" rx="1" fill="#9bb8e8"/>
              <circle cx="6" cy="50" r="6" fill="#a8c8ff"/>
              <rect x="18" y="47" width="40" height="3" rx="1" fill="#5a86cc"/>
              <rect x="18" y="54" width="28" height="2.5" rx="1" fill="#9bb8e8"/>
            </g>
          </g>

          <!-- 服务器（叠在左下角，等距多层） -->
          <g transform="translate(140 220)">
            <!-- 顶面 -->
            <path d="M0 24 L72 0 L144 24 L72 48 Z" fill="url(#serverG)" stroke="#2a5fcc" stroke-width=".8"/>
            <!-- 正面 -->
            <path d="M0 24 L0 84 L72 108 L72 48 Z" fill="#4f86e6" stroke="#2a5fcc" stroke-width=".8"/>
            <!-- 右侧面 -->
            <path d="M72 48 L72 108 L144 84 L144 24 Z" fill="#2f6fe6" stroke="#2a5fcc" stroke-width=".8"/>
            <!-- 顶面细节（散热口） -->
            <g transform="translate(36 12)">
              <rect width="72" height="4" rx="1" fill="#1d4fa6" opacity=".4"/>
              <rect y="6" width="72" height="4" rx="1" fill="#1d4fa6" opacity=".4"/>
              <rect y="12" width="72" height="4" rx="1" fill="#1d4fa6" opacity=".4"/>
            </g>
            <!-- 正面小灯 -->
            <g transform="translate(8 50)">
              <circle cx="0" cy="0" r="2.5" fill="#7fffd4"/>
              <circle cx="10" cy="2" r="2.5" fill="#ffd166"/>
              <circle cx="20" cy="4" r="2.5" fill="#7fffd4"/>
            </g>
          </g>

          <!-- 高光圆斑（暗色模式见 .glow-orb / #glowG 覆盖，避免变成刺眼白斑） -->
          <circle class="glow-orb" cx="360" cy="120" r="40" fill="url(#glowG)" opacity=".6"/>
          <circle class="glow-orb" cx="170" cy="190" r="60" fill="url(#glowG)" opacity=".4"/>
        </svg>
      </div>

      <!-- 底部二维码区：后台「登录页二维码」可个性化配置（数量/文案/内容/图片） -->
      <div class="hero-qr">
        <div v-for="(it, i) in qrItems" :key="i" class="qr-item">
          <div class="qr-box">
            <img v-if="it.image" :src="resolveUrl(it.image)" class="qr-img" alt="" />
            <div v-else-if="it.svg" class="qr-real" v-html="it.svg"></div>
            <div v-else class="qr-empty">未配置</div>
            <div class="qr-badge" :class="i % 2 ? 'sup' : 'wx'">{{ (it.label || '?').charAt(0) }}</div>
          </div>
          <div class="qr-cap">{{ it.label || '扫码' }}</div>
        </div>
      </div>
    </aside>

    <!-- 右侧：登录区 -->
    <main class="login-main">
      <div class="lang-switch">
        <el-dropdown trigger="click" @command="pickLang">
          <span class="lang-trigger">简体中文<i class="el-icon--right"><el-icon><Promotion /></el-icon></i></span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="zh">简体中文</el-dropdown-item>
              <el-dropdown-item command="en" disabled>English（暂未提供）</el-dropdown-item>
              <el-dropdown-item command="tw" disabled>繁體中文（暂未提供）</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>

      <div class="login-card-wrap">
        <h1 class="welcome-title">欢迎登录</h1>

        <div class="tabs">
          <span class="tab clickable" :class="{ active: !qrMode }" @click="qrMode = false">密码登录</span>
          <span class="tab clickable" :class="{ active: qrMode }" @click="toggleQr">扫码登录</span>
        </div>

        <!-- 扫码登录：App 已登录时扫一扫即可登录网页；也可把 8 位登录码输进 App -->
        <div v-if="qrMode" class="qr-login">
          <div class="qr-login-box">
            <img v-if="qrImage" :src="qrImage" alt="扫码登录二维码" />
            <div v-else class="qr-login-empty">生成中…</div>
          </div>
          <div v-if="qrCode" class="qr-login-code">登录码 {{ qrCode }}</div>
          <div class="qr-login-hint">{{ qrHint }}</div>
          <el-button text size="small" @click="startQrLogin">刷新二维码</el-button>
        </div>

        <el-form v-else @submit.prevent="submit" class="login-form">
          <!-- autocomplete 必须显式声明：否则浏览器和密码管理器无法稳定自动填充（UI 评审 P0）。
               username 框也要绑回车——原来只有密码框能回车提交，账号框按回车没反应。 -->
          <el-input v-model="username" placeholder="请输入账号" :prefix-icon="User" size="large" class="login-input"
                    name="username" autocomplete="username" @keyup.enter="submit" />
          <el-input v-model="password" type="password" show-password placeholder="请输入密码"
                    :prefix-icon="Lock" size="large" class="login-input"
                    name="password" autocomplete="current-password" @keyup.enter="submit" />
          <div v-if="slidePassed" class="captcha-state passed">✓ 已通过安全验证</div>

          <el-button type="primary" size="large" class="login-submit" :loading="loading" @click="submit">
            {{ ldapMode ? '域账号登录' : '立即登录' }}
          </el-button>
          <div v-if="ldapEnabled" class="ldap-switch">
            <span @click="ldapMode = !ldapMode">{{ ldapMode ? '← 返回普通登录' : '使用域账号（AD/LDAP）登录' }}</span>
          </div>
          <div v-if="ldapMode" class="ldap-hint">使用公司域账号登录，密码由域控校验，本站不保存。</div>
          <div v-if="oidcEnabled && !ldapMode" class="ldap-switch">
            <span @click="startOidc">{{ oidcLabel }}</span>
          </div>
        </el-form>

        <!-- 第三方登录：**只在后台配好 AppID/Secret 后出现**，没配置就整块不渲染 -->
        <div v-if="wechatEnabled || qqEnabled || githubEnabled || giteeEnabled || wpsEnabled" class="other-login">
          <div class="divider"><span>其他登录方式</span></div>
          <div class="other-icons">
            <a v-if="wechatEnabled" class="oa oa-wechat" title="微信扫码登录" @click="startSocial('wechat')">
              <el-icon><ChatDotRound /></el-icon>
            </a>
            <a v-if="qqEnabled" class="oa oa-qq" title="QQ 登录" @click="startSocial('qq')">
              <el-icon><ChatLineRound /></el-icon>
            </a>
            <a v-if="giteeEnabled" class="oa oa-gitee" title="Gitee 登录" @click="startSocial('gitee')">
              <span class="oa-g">G</span>
            </a>
            <a v-if="wpsEnabled" class="oa oa-wps" title="WPS 登录" @click="startSocial('wps')">
              <span class="oa-w">W</span>
            </a>
            <a v-if="githubEnabled" class="oa oa-github" title="GitHub 登录" @click="startSocial('github')">
              <svg viewBox="0 0 16 16" width="20" height="20" aria-hidden="true">
                <path fill="#fff" d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27s1.36.09 2 .27c1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.01 8.01 0 0 0 16 8c0-4.42-3.58-8-8-8z"/>
              </svg>
            </a>
          </div>
        </div>

        <div class="footer-tip">
          <span @click="showForgot">忘记密码？</span>
          <i class="ft-sep">·</i>
          <span @click="router.push('/privacy')">隐私政策</span>
          <i class="ft-sep">·</i>
          <span @click="router.push('/disclaimer')">免责声明</span>
        </div>
      </div>

      <!-- 登录页也需展示备案信息（合规要求：网站底部可见） -->
      <SiteFooter plain class="login-footer" />
    </main>

    <!-- 点登录后弹出的滑块验证码 -->
    <div v-if="captchaOpen" class="captcha-mask" @click.self="onCaptchaClose">
      <div class="captcha-pop">
        <SlideCaptcha :key="captchaNonce" @success="onSlideSuccess" @close="onCaptchaClose" />
      </div>
    </div>

    <!-- 自助邮箱找回密码（仅在后台已启用 SMTP 时弹出） -->
    <el-dialog v-model="forgotOpen" title="通过邮箱找回密码" width="420px" :close-on-click-modal="false">
      <p style="margin:0 0 12px;font-size:13px;color:#64748b;line-height:1.6">
        输入账号已绑定并验证的邮箱，我们会向该邮箱发送一次性重置链接（30 分钟内有效）。若未收到或未绑定邮箱，请联系管理员生成重置链接。
      </p>
      <el-input v-model="forgotEmail" placeholder="请输入绑定邮箱（如 name@example.com）" clearable
                :disabled="forgotBusy" @keyup.enter="submitForgot" />
      <p v-if="forgotMsg" :style="{ margin: '10px 0 0', fontSize: '12.5px', lineHeight: 1.5, color: forgotOk ? '#059669' : '#dc2626' }">
        {{ forgotMsg }}
      </p>
      <template #footer>
        <el-button @click="forgotOpen = false">关闭</el-button>
        <el-button type="primary" :loading="forgotBusy" @click="submitForgot">发送重置链接</el-button>
      </template>
    </el-dialog>

    <!-- 找回密码滑块验证码 -->
    <div v-if="forgotCaptchaOpen" class="captcha-mask" @click.self="forgotCaptchaOpen = false">
      <div class="captcha-pop">
        <SlideCaptcha :key="forgotCaptchaNonce" @success="onForgotSlideSuccess" @close="forgotCaptchaOpen = false" />
      </div>
    </div>
  </div>
</template>

<style scoped>
/* ============== 双栏布局 ============== */
.login-page {
  position: relative;            /* 粒子画布的定位基准 */
  height: 100vh; display: flex;
  background: #fff;
  overflow: hidden;
}

/* ---- 左栏：浅蓝渐变 + 3D 插画 ---- */
.login-hero {
  position: relative; flex: 0 0 45%; max-width: 45%;
  /* 刻意不设 z-index：粒子画布(z-index:1)覆盖全页、在左栏上方飘动是预期视觉（2026-09-21 确认，
     勿按「画布在内容层之下」的旧注释抬高本栏，否则左栏粒子被背景挡没） */
  overflow: hidden;
  background: linear-gradient(160deg, #d6e4ff 0%, #eaf1ff 35%, #f4f8ff 70%, #f9fbff 100%);
}
.hero-bg {
  position: absolute; inset: 0; pointer-events: none;
  /* 底色给一层浅蓝渐变：原来两道都是白/近白，插画（本身是淡色）压在上面几乎融进背景 */
  /* 注意图层顺序：CSS 多背景里先写的在上层，不透明的线性渐变必须放最后（最底层），
     否则它会把上面两层径向柔光整片盖住 */
  background:
    radial-gradient(60% 50% at 20% 30%, rgba(255,255,255,.55), rgba(255,255,255,0) 60%),
    radial-gradient(50% 40% at 85% 80%, rgba(160,190,255,.55), rgba(160,190,255,0) 70%),
    linear-gradient(135deg, #f3f7ff 0%, #e6eeff 55%, #eef3ff 100%);
}
/* 粒子连线画布：铺满整页，z-index:1 介于背景与内容之间——左栏 hero 刻意不设 z-index 让粒子在其上飘动（预期视觉），
   仅右侧 .login-main 抬到 z-index:2 保持正文输入区在粒子之下不被遮挡 */
.particles-canvas {
  position: absolute; inset: 0; width: 100%; height: 100%;
  z-index: 1; pointer-events: none;
}
.hero-scene {
  position: absolute; inset: 0;
  display: grid; place-items: center;
  --rx: 0deg; --ry: 0deg; --tx: 0px; --ty: 0px;
  transform: perspective(1200px) rotateX(var(--rx)) rotateY(var(--ry));
  transition: transform .4s cubic-bezier(.2,.8,.2,1);
}
.hero-3d {
  width: min(92%, 540px); height: auto;
  transform: translate(var(--tx), var(--ty));
  transition: transform .25s ease;
  filter: drop-shadow(0 30px 40px rgba(64,102,196,.25));
}

/* ---- 左栏底部二维码 ---- */
.hero-qr {
  position: absolute; left: 36px; bottom: 32px;
  display: flex; gap: 22px;
  z-index: 2;
}
.qr-item { display: flex; flex-direction: column; align-items: center; gap: 8px; }
.qr-box {
  position: relative;
  width: 96px; height: 96px; padding: 6px;
  background: #fff; border-radius: 8px;
  box-shadow: 0 8px 18px -8px rgba(28,52,108,.25), 0 0 0 1px rgba(28,52,108,.04);
}
.qr-real { width: 100%; height: 100%; display: block; }
.qr-real :deep(svg) { width: 100%; height: 100%; display: block; }
.qr-img { width: 100%; height: 100%; object-fit: contain; display: block; border-radius: 4px; }
.qr-badge {
  position: absolute; left: 50%; top: 50%;
  transform: translate(-50%, -50%);
  width: 22px; height: 22px; border-radius: 5px;
  display: grid; place-items: center;
  color: #fff; font-size: 13px; font-weight: 700;
  box-shadow: 0 0 0 2px #fff;
}
.qr-badge.wx  { background: #22c55e; }
.qr-badge.sup { background: var(--el-color-primary); }
.qr-empty { height: 100%; display: grid; place-items: center; color: #94a3b8; font-size: 12px; background: #f8fafc; border-radius: 4px; }
.qr-cap { font-size: 12px; color: #6b7a99; }

/* ---- 右栏：登录卡 ---- */
.login-main {
  flex: 1; min-width: 0; position: relative; z-index: 2;
  /* 纵向排列：登录卡片在上，备案页脚在下（原为横向 flex，页脚会被挤到卡片右侧） */
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  /* 右侧不再纯白：两团极淡的冷色光斑 + 微渐变，与左栏呼应（F：登录页右侧太白） */
  background:
    radial-gradient(46% 38% at 86% 12%, rgba(210,226,255,.5), rgba(210,226,255,0) 70%),
    radial-gradient(42% 36% at 12% 92%, rgba(214,230,255,.45), rgba(214,230,255,0) 70%),
    linear-gradient(180deg, #fdfeff 0%, #f6f9ff 100%);
  padding: 40px;
}
/* 登录页页脚：与卡片同宽、视觉弱化 */
.login-footer { width: 360px; max-width: 100%; margin-top: 18px; border-top: none; padding: 0; }
.lang-switch { position: absolute; top: 22px; right: 26px; }
.lang-trigger {
  display: inline-flex; align-items: center; gap: 6px;
  padding: 5px 12px; border-radius: 6px;
  background: #fff; border: 1px solid #e5e9f2;
  font-size: 13px; color: #5b6478; cursor: pointer;
  transition: all .2s;
}
.lang-trigger:hover { border-color: #c7d0e3; background: #f7f9fd; }

.login-card-wrap {
  /* 上下 auto 外边距把剩余空间均分：卡片视觉居中，
     卡片下方的 auto 空间同时把页脚顶到栏底（内容不足一屏时页脚贴底） */
  margin-top: auto; margin-bottom: auto;
  width: 360px; max-width: 100%; min-width: 0;
  padding: 32px 32px 28px;
  background: #fff; border-radius: 12px;
  box-shadow: 0 14px 38px -16px rgba(28,52,108,.18), 0 0 0 1px rgba(28,52,108,.04);
}
.welcome-title {
  margin: 0 0 18px; font-size: 18px; font-weight: 600;
  color: #1e2a3f; text-align: center;
}

/* ---- Tab ---- */
.tabs { display: flex; gap: 24px; margin: 0 0 22px; padding: 0 4px; border-bottom: 1px solid #eef1f6; }
.tab {
  position: relative; padding: 0 2px 12px;
  font-size: 14px; color: #8b95ac; cursor: default;
  transition: color .2s;
}
.tab.active { color: #3b6fe0; font-weight: 600; }
.tab.active::after {
  content: ''; position: absolute; left: 0; right: 0; bottom: -1px; height: 2px;
  background: #3b6fe0; border-radius: 2px;
}

/* ---- 表单 ---- */
.login-form { display: flex; flex-direction: column; gap: 14px; }

/* ---- 扫码登录（App 扫一扫）---- */
.tab.clickable { cursor: pointer; }
.qr-login { display: flex; flex-direction: column; align-items: center; gap: 10px; padding: 4px 0 6px; }
.qr-login-box {
  width: 220px; height: 220px; border-radius: 12px; background: #fff;
  box-shadow: 0 0 0 1px #eef1f6 inset;
  display: flex; align-items: center; justify-content: center; overflow: hidden;
}
.qr-login-box img { width: 100%; height: 100%; display: block; }
.qr-login-empty { font-size: 12px; color: #8b95ac; }
.qr-login-code { font-size: 13px; letter-spacing: 2px; font-weight: 600; color: #1e2a3f; }
.qr-login-hint { font-size: 12px; color: #8b95ac; text-align: center; line-height: 1.6; min-height: 38px; }
html.dark .qr-login-box { background: #fff; box-shadow: 0 0 0 1px #25344f inset; }
html.dark .qr-login-code { color: #dce6f7; }
.login-input :deep(.el-input__wrapper) {
  min-height: 44px;
  border-radius: 8px !important; background: #f6f8fc !important;
  box-shadow: 0 0 0 1px #e2e7f1 inset !important;
  padding: 0 14px;
  transition: background-color .2s, box-shadow .2s;
}
.login-input :deep(.el-input__wrapper:hover) {
  background: #f9fbff !important;
  box-shadow: 0 0 0 1px #c7d1e5 inset !important;
}
.login-input :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1.5px #3b6fe0 inset, 0 0 0 3.5px rgba(59,111,224,.11) !important;
  background: #fff !important;
}
.login-input :deep(.el-input__prefix-inner) {
  color: #94a3b8; font-size: 16px; margin-right: 4px;
  transition: color .2s;
}
.login-input :deep(.el-input__wrapper.is-focus .el-input__prefix-inner) {
  color: #3b6fe0;
}
.login-input :deep(.el-input__inner) {
  height: 42px; color: #1e2a3f; font-size: 14px;
  outline: none !important;
}
.login-input :deep(.el-input__inner::placeholder) { color: #9aa5bd; }
/* 消除浏览器自动填充在内部 input 上涂出的异色矩形块 */
.login-input :deep(.el-input__inner:-webkit-autofill),
.login-input :deep(.el-input__inner:-webkit-autofill:hover) {
  -webkit-box-shadow: 0 0 0 1000px #f6f8fc inset !important;
  -webkit-text-fill-color: #1e2a3f !important;
  caret-color: #1e2a3f;
}
.login-input :deep(.el-input__wrapper.is-focus .el-input__inner:-webkit-autofill) {
  -webkit-box-shadow: 0 0 0 1000px #fff inset !important;
}

.captcha-state { font-size: 12px; color: #94a3b8; text-align: left; }
.captcha-state.passed { color: #22c55e; font-weight: 600; }

.login-submit {
  margin-top: 6px; height: 44px; font-size: 14px; font-weight: 500; letter-spacing: 2px;
  background: #3b6fe0 !important; border-color: #3b6fe0 !important;
  border-radius: 8px;
}
.login-submit:hover { background: #2e5fc8 !important; border-color: #2e5fc8 !important; }

/* ---- 其他登录方式 ---- */
.other-login { margin-top: 18px; }
.divider {
  display: flex; align-items: center; gap: 12px;
  font-size: 12px; color: #9aa5bd;
  margin-bottom: 14px;
}
.divider::before, .divider::after {
  content: ''; flex: 1; height: 1px; background: #eef1f6;
}
.other-icons { display: flex; justify-content: center; gap: 14px; }
.oa {
  width: 34px; height: 34px; border-radius: 8px;
  display: grid; place-items: center; cursor: pointer;
  color: #fff; font-size: 18px;
  transition: transform .2s, box-shadow .2s;
}
.oa:hover { transform: translateY(-2px); }
.oa-wechat { background: #07c160; box-shadow: 0 6px 14px -4px rgba(7,193,96,.45); }
.oa-github { background: #24292f; box-shadow: 0 6px 14px -4px rgba(36,41,47,.45); }
.oa-gitee { background: #c71d23; box-shadow: 0 6px 14px -4px rgba(199,29,35,.45); }
.oa-gitee .oa-g { font-size: 17px; font-weight: 700; color: #fff; line-height: 1; }
.oa-qq     { background: #12B7F5; box-shadow: 0 6px 14px -4px rgba(18,183,245,.45); }
.oa-wecom  { background: #2f87f5; box-shadow: 0 6px 14px -4px rgba(47,135,245,.45); }
.oa-wps    { background: #2b6cf6; box-shadow: 0 6px 14px -4px rgba(43,108,246,.45); }
.oa-wps .oa-w { font-size: 15px; font-weight: 700; color: #fff; line-height: 1; }

.footer-tip { margin-top: 18px; text-align: center; font-size: 12px; color: #9aa5bd; }
.footer-tip span { cursor: pointer; color: #6b7a99; }
.footer-tip span:hover { color: #3b6fe0; text-decoration: underline; }
.footer-tip .ft-sep { margin: 0 6px; color: #c3ccdd; font-style: normal; }

/* ---- 滑块验证码弹窗 ---- */
.captcha-mask {
  position: fixed; inset: 0; z-index: 1000;
  background: rgba(15,23,42,0.45);
  display: flex; align-items: center; justify-content: center;
}
.captcha-pop { width: 348px; }

/* ============== 暗色 ============== */
html.dark .login-hero {
  background: linear-gradient(160deg, #0f1a3a 0%, #15224a 50%, #0c1530 100%);
}
html.dark .hero-bg {
  background:
    radial-gradient(60% 50% at 20% 30%, rgba(80,120,220,.22), rgba(80,120,220,0) 60%),
    radial-gradient(50% 40% at 85% 80%, rgba(40,80,180,.25), rgba(40,80,180,0) 70%);
}
html.dark .hero-3d { filter: drop-shadow(0 30px 40px rgba(0,0,0,.55)) brightness(1.05); }
/* 高光圆斑在暗色下会把白斑映得很突兀：换成淡蓝微光并大幅压暗 */
html.dark .glow-orb { opacity: .16; }
html.dark #glowG stop { stop-color: rgba(126,170,255,.6); }
html.dark #glowG stop:last-child { stop-color: rgba(126,170,255,0); }
html.dark .qr-box { background: #f4f6fb; }
html.dark .qr-cap { color: #8ea0c5; }

html.dark .login-main {
  background:
    radial-gradient(46% 38% at 86% 12%, rgba(44,68,120,.35), rgba(44,68,120,0) 70%),
    radial-gradient(42% 36% at 12% 92%, rgba(36,54,96,.3), rgba(36,54,96,0) 70%),
    #0c1428;
}
html.dark .lang-trigger { background: #15203a; border-color: #2a3858; color: #b9c4dc; }
html.dark .lang-trigger:hover { background: #1c2a48; }
html.dark .login-card-wrap {
  background: #14213b; border: 1px solid #1f2d4d;
  box-shadow: 0 14px 38px -16px rgba(0,0,0,.7), 0 0 0 1px rgba(255,255,255,.03);
}
html.dark .welcome-title { color: #e6ecf7; }
html.dark .tabs { border-bottom-color: #1f2d4d; }
html.dark .tab { color: #6e7a96; }
html.dark .tab.active { color: #6ea0ff; }
html.dark .tab.active::after { background: #6ea0ff; }
html.dark .login-input :deep(.el-input__wrapper) {
  background: #0e1830 !important; box-shadow: 0 0 0 1px #25344f inset !important;
}
html.dark .login-input :deep(.el-input__wrapper:hover) { box-shadow: 0 0 0 1px #324367 inset !important; }
html.dark .login-input :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1.5px #5588df inset, 0 0 0 3.5px rgba(85,136,223,.18) !important;
  background: #12203c !important;
}
html.dark .login-input :deep(.el-input__prefix-inner) { color: #6e7e9e; }
html.dark .login-input :deep(.el-input__wrapper.is-focus .el-input__prefix-inner) { color: #6ea0ff; }
html.dark .login-input :deep(.el-input__inner) { color: #e6ecf7; }
html.dark .login-input :deep(.el-input__inner:-webkit-autofill),
html.dark .login-input :deep(.el-input__inner:-webkit-autofill:hover) {
  -webkit-box-shadow: 0 0 0 1000px #0e1830 inset !important;
  -webkit-text-fill-color: #e6ecf7 !important;
  caret-color: #e6ecf7;
}
html.dark .login-input :deep(.el-input__wrapper.is-focus .el-input__inner:-webkit-autofill) {
  -webkit-box-shadow: 0 0 0 1000px #12203c inset !important;
}
html.dark .login-submit { background: #2f6fd6 !important; border-color: #2f6fd6 !important; }
html.dark .login-submit:hover { background: #4a85e6 !important; border-color: #4a85e6 !important; }
html.dark .divider { color: #6e7a96; }
html.dark .divider::before, html.dark .divider::after { background: #1f2d4d; }
html.dark .footer-tip span { color: #8ea0c5; }

/* ============== 响应式 ============== */
@media (max-width: 1024px) {
  .login-hero { flex-basis: 42%; max-width: 42%; }
  .hero-qr { left: 22px; bottom: 22px; gap: 16px; }
  .qr-box { width: 80px; height: 80px; }
  .login-main { padding: 32px 24px; box-sizing: border-box; }
  .login-card-wrap { max-width: 360px; min-width: 0; }
}
@media (max-width: 768px) {
  .login-page { flex-direction: column; height: auto; min-height: 100vh; min-height: 100dvh; overflow-x: hidden; }
  .login-hero { flex-basis: auto; max-width: 100%; height: 200px; }
  .hero-3d { width: min(62%, 300px); }
  /* 手机端隐藏二维码：避免叠在插画上，也符合移动端登录页惯例 */
  .hero-qr { display: none; }
  .login-main { padding: 28px 16px 40px; width: 100%; box-sizing: border-box; }
  /* App 全面屏底部安全区（页脚不被手势条压住） */
  .login-main { padding-bottom: calc(env(safe-area-inset-bottom) + 40px); }
  .login-card-wrap { width: 100%; max-width: 380px; min-width: 0; padding: 22px 20px; }
  .login-form { min-width: 0; }
  .lang-switch { top: 14px; right: 14px; }
  /* 16px 起：低于该值 iOS Safari/WebView 聚焦会强制放大页面 */
  .login-input :deep(.el-input__inner) { font-size: 16px !important; }
  .login-submit { height: 44px; }
  .login-footer { margin-top: 14px; }
}
@media (max-width: 640px) {
  .captcha-pop { width: calc(100vw - 24px); max-width: 348px; }
  .captcha-pop :deep(.slide-captcha) { width: 100%; max-width: 100%; padding: 12px 12px 10px; }
  .captcha-pop :deep(.sc-stage) { width: 100%; max-width: 320px; height: 160px; }
  .captcha-pop :deep(.sc-bg) { width: 100%; height: 100%; }
  .captcha-pop :deep(.sc-bar) { width: 100%; max-width: 320px; }
}

.ldap-switch { margin-top: 10px; text-align: center; font-size: 12.5px; color: var(--el-color-primary); cursor: pointer; }
.ldap-hint { margin-top: 6px; text-align: center; font-size: 12px; color: #9aa0ac; }
</style>
