<script setup>
/**
 * 移动端登录页 v3（2026-10-06）：与 Web 版「同设计语言、不同构图」
 *
 * 与 Web 版的相似感（设计语言一致）：
 *   - 粒子连线动画铺满整页（移动端纯漂移，无鼠标吸引）
 *   - 同一 3D 等距插画（笔记本/平板/服务器）做品牌符号
 *   - 同一套蓝色系（#3b6fe0 族）、同样的「其他登录方式」三图标与忘记密码弹窗
 * 与 Web 版的差异（移动端自己的构图）：
 *   - 不要白色大卡片：表单直接落在柔和渐变底上，输入框用玻璃拟态胶囊（圆角全圆 + 背景模糊）
 *   - 主按钮用品牌渐变胶囊，文案「登 录」大字距（web 是方正实心蓝块）
 *   - 标题左对齐「欢迎回来」+ 轻副标题（web 是居中「欢迎登录」+ Tab）
 *   - 顶部只保留小尺寸插画 + 应用名，给表单留足纵向空间
 * 功能不变：滑动验证码底部弹层、16px 输入框防 iOS 缩放、safe-area、100dvh、暗色模式。
 */
import { ref, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { View, Hide, CircleCloseFilled } from '@element-plus/icons-vue'
import { useAuthStore } from '../../store/auth'
import { ssoOptions, ssoLdapLogin } from '../../api/auth'
import { resolveUrl } from '../../utils/runtimeBase'
import SlideCaptcha from '../../components/SlideCaptcha.vue'
import SiteFooter from '../../components/SiteFooter.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const username = ref('')
const password = ref('')
const pwdEl = ref(null)
const captchaToken = ref('')
const showCaptcha = ref(false)
const busy = ref(false)
const errMsg = ref('')
const showPwd = ref(false)

const ldapEnabled = ref(false)
const ldapMode = ref(false)
const oidcEnabled = ref(false)
const oidcLabel = ref('企业单点登录')
const wechatEnabled = ref(false)
const qqEnabled = ref(false)
const githubEnabled = ref(false)
const giteeEnabled = ref(false)
const wpsEnabled = ref(false)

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
  } catch { /* 身份源未配置时保持普通账密登录 */ }
}

function goAfterLogin() {
  // 扫码等外部入口带 redirect：可能是带 /m/ 前缀的老链接，也可能是不含 base 的 fullPath。
  // 统一去掉 base 再 replace，否则 createWebHistory('/m/') 会拼成 /m/m/xxx；同时拒掉 // 外链。
  let to = String(route.query.redirect || '')
  if (to.startsWith('/m/')) to = to.slice(2)
  if (!to.startsWith('/') || to.startsWith('//') || to.startsWith('/\\')) to = '/home'
  router.replace(to)
}

function startOidc() {
  window.location.href = resolveUrl('/api/auth/sso/oidc/start?origin=' + encodeURIComponent(window.location.origin))
}

function startSocial(provider) {
  window.location.href = resolveUrl(`/api/auth/sso/${provider}/start?origin=` + encodeURIComponent(window.location.origin))
}

function onUserEnter() {
  if (username.value.trim() && !password.value) pwdEl.value?.focus()
  else startLogin()
}

function startLogin() {
  errMsg.value = ''
  if (!username.value.trim()) { errMsg.value = '请输入用户名'; return }
  if (!password.value) { errMsg.value = '请输入密码'; return }
  doLogin()
}

async function doLogin() {
  busy.value = true
  errMsg.value = ''
  try {
    if (ldapMode.value) {
      const { data } = await ssoLdapLogin(username.value.trim(), password.value)
      auth.applySession(data)
    } else {
      // 按风险触发验证码：正常账密直登，仅当服务端返回 CAPTCHA_REQUIRED 时唤出底部滑块
      await auth.login(username.value.trim(), password.value, captchaToken.value)
    }
    showCaptcha.value = false
    goAfterLogin()
  } catch (e) {
    const data = e?.response?.data || {}
    const msg = (e && (e.biz ? e.message : (data.error || data.message || e.message))) || '登录失败'
    const code = data.code || e?.code || ''
    const isCredential = msg.includes('用户名或密码') || msg.includes('密码错误') || msg.includes('禁用')
    const needCaptcha = !ldapMode.value && (code ? code === 'CAPTCHA_REQUIRED' : (!isCredential && !msg.includes('频繁')))
    captchaToken.value = ''
    if (needCaptcha) {
      showCaptcha.value = true
    } else {
      errMsg.value = msg
      showCaptcha.value = false
    }
  } finally {
    busy.value = false
  }
}

const mailEnabled = ref(false)
const forgotOpen = ref(false)
const forgotEmail = ref('')
const forgotBusy = ref(false)
const forgotMsg = ref('')
const forgotOk = ref(false)
const captchaFor = ref('login') // 'login' | 'forgot'

async function loadMailConfig() {
  try {
    const r = await fetch(resolveUrl('/api/public/login-config'))
    if (r.ok) {
      const d = await r.json()
      mailEnabled.value = !!d?.mailEnabled
    }
  } catch { /* 拉不到保持回落提示 */ }
}

function onCaptchaOk(token) {
  showCaptcha.value = false
  if (captchaFor.value === 'forgot') {
    sendForgotEmail(token)
    return
  }
  captchaToken.value = token
  if (username.value.trim() && password.value) doLogin()
}

function onForgot() {
  if (!mailEnabled.value) {
    // 后台未启用 SMTP：回退引导管理员在「用户管理」生成一次性重置链接（30 分钟有效）
    window.__kbMsgBox?.alert(
      '请联系管理员在「用户管理」中为你生成一次性重置链接（30 分钟内有效），打开链接即可自己设置新密码。',
      '忘记密码',
      { confirmButtonText: '知道了' }
    )
    return
  }
  forgotEmail.value = ''
  forgotMsg.value = ''
  forgotOk.value = false
  forgotOpen.value = true
}

function triggerForgotCaptcha() {
  const email = forgotEmail.value.trim()
  if (!/^[^@\s]+@[^@\s]+\.[A-Za-z]{2,}$/.test(email)) {
    forgotOk.value = false
    forgotMsg.value = '请输入正确的邮箱地址'
    return
  }
  forgotMsg.value = ''
  captchaFor.value = 'forgot'
  showCaptcha.value = true
}

async function sendForgotEmail(token) {
  forgotBusy.value = true
  try {
    const r = await fetch(resolveUrl('/api/auth/forgot-password'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: forgotEmail.value.trim(), captchaToken: token }),
    })
    const d = await r.json().catch(() => ({}))
    if (!r.ok || d?.error) throw new Error(d?.error || '发送失败，请稍后再试')
    forgotOk.value = true
    forgotMsg.value = d?.message || '如果该邮箱已绑定并完成验证，重置链接已发送（30 分钟内有效）。'
  } catch (e) {
    forgotOk.value = false
    forgotMsg.value = e?.message || '发送失败，请稍后再试'
  } finally {
    forgotBusy.value = false
    captchaFor.value = 'login'
  }
}

// ---------- 粒子连线动画（移动端漂移版；prefers-reduced-motion 只画静态一帧） ----------
const particleCanvas = ref(null)
let particleRaf = 0
let particleCleanup = null

function startParticles() {
  const canvas = particleCanvas.value
  if (!canvas) return
  const ctx = canvas.getContext('2d')
  if (!ctx) return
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

  const count = Math.max(26, Math.min(70, Math.round(w * h / 12000)))
  const rnd = (a, b) => a + Math.random() * (b - a)
  const pts = Array.from({ length: count }, () => {
    const bvx = rnd(-0.5, 0.5), bvy = rnd(-0.5, 0.5)
    return { x: rnd(0, w), y: rnd(0, h), vx: bvx, vy: bvy, bvx, bvy, r: rnd(1.1, 2.1) }
  })

  const LINK = 110
  const isDark = () => document.documentElement.classList.contains('dark')

  function drawFrame() {
    const dark = isDark()
    const dotBase = dark ? '147, 180, 255' : '59, 110, 230'
    const lineBase = dark ? '129, 150, 255' : '79, 70, 229'
    ctx.clearRect(0, 0, w, h)
    for (const p of pts) {
      if (!reduced) {
        p.vx *= 0.985; p.vy *= 0.985
        const sp = Math.hypot(p.vx, p.vy)
        if (sp > 2.2) { p.vx = p.vx / sp * 2.2; p.vy = p.vy / sp * 2.2 }
        if (sp < 0.12) { p.vx += (p.bvx - p.vx) * 0.03; p.vy += (p.bvy - p.vy) * 0.03 }
        p.x += p.vx; p.y += p.vy
        if (p.x < -10) p.x = w + 10; else if (p.x > w + 10) p.x = -10
        if (p.y < -10) p.y = h + 10; else if (p.y > h + 10) p.y = -10
      }
      ctx.beginPath()
      ctx.arc(p.x, p.y, dark ? p.r * 0.7 : p.r, 0, Math.PI * 2)
      ctx.fillStyle = `rgba(${dotBase}, ${dark ? 0.32 : 0.5})`
      ctx.fill()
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
  if (reduced) drawFrame()
  else {
    const loop = () => { drawFrame(); particleRaf = requestAnimationFrame(loop) }
    particleRaf = requestAnimationFrame(loop)
  }
  particleCleanup = () => {
    window.removeEventListener('resize', onResize)
    if (particleRaf) cancelAnimationFrame(particleRaf)
    particleRaf = 0
  }
}
onMounted(() => { startParticles(); loadSsoOptions(); loadMailConfig() })
onUnmounted(() => { if (particleCleanup) particleCleanup() })
</script>

<template>
  <div class="login">
    <canvas ref="particleCanvas" class="particles" aria-hidden="true"></canvas>

    <!-- 顶部：小尺寸品牌区（插画 + 应用名），构图与 Web 的「左半屏大插画」区分开 -->
    <div class="brand">
      <svg viewBox="0 0 520 360" class="brand-3d" preserveAspectRatio="xMidYMid meet" aria-hidden="true">
        <defs>
          <linearGradient id="mScreenG" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="#cfe1ff"/><stop offset="1" stop-color="#9bbcff"/>
          </linearGradient>
          <linearGradient id="mLaptopG" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="#eef4ff"/><stop offset="1" stop-color="#c8d6f4"/>
          </linearGradient>
          <linearGradient id="mCardG" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stop-color="#ffffff"/><stop offset="1" stop-color="#e0eaff"/>
          </linearGradient>
          <linearGradient id="mServerG" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="#5fa1ff"/><stop offset="1" stop-color="#2f6fe6"/>
          </linearGradient>
          <linearGradient id="mTabletG" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stop-color="#7cb0ff"/><stop offset="1" stop-color="#4f86e6"/>
          </linearGradient>
        </defs>
        <ellipse cx="260" cy="295" rx="200" ry="22" fill="#bcd3ff" opacity=".55"/>
        <g transform="translate(60 110)">
          <path d="M0 110 L180 90 L180 0 L0 20 Z" fill="url(#mLaptopG)" stroke="#a8c0e8" stroke-width="1"/>
          <path d="M14 102 L166 84 L166 14 L14 32 Z" fill="url(#mScreenG)"/>
          <g transform="translate(28 36)">
            <rect width="48" height="36" rx="3" fill="url(#mCardG)" stroke="#bcd2f0" stroke-width=".6"/>
            <rect x="56" width="62" height="36" rx="3" fill="url(#mCardG)" stroke="#bcd2f0" stroke-width=".6"/>
            <circle cx="68" cy="20" r="6" fill="#3b82f6"/>
            <rect x="80" y="14" width="32" height="3" rx="1" fill="#7da3e6"/>
            <rect x="14" y="6" width="22" height="3" rx="1" fill="#7da3e6"/>
            <rect x="14" y="14" width="34" height="2.5" rx="1" fill="#a8c0e8"/>
            <circle cx="86" cy="58" r="8" fill="#3b82f6"/>
            <rect x="60" y="50" width="20" height="3" rx="1" fill="#7da3e6"/>
            <rect x="60" y="58" width="28" height="2.5" rx="1" fill="#a8c0e8"/>
          </g>
          <path d="M-10 110 L190 90 L210 110 L10 132 Z" fill="#dee8f7" stroke="#a8c0e8" stroke-width="1"/>
        </g>
        <g transform="translate(248 138)">
          <rect width="92" height="118" rx="6" fill="url(#mTabletG)" stroke="#3978e6" stroke-width="1"/>
          <rect x="6" y="6" width="80" height="106" rx="3" fill="#eef4ff"/>
          <g transform="translate(14 14)">
            <circle cx="6" cy="6" r="6" fill="#3b82f6"/>
            <rect x="18" y="3" width="48" height="3" rx="1" fill="#5a86cc"/>
            <rect x="18" y="10" width="32" height="2.5" rx="1" fill="#9bb8e8"/>
            <circle cx="6" cy="28" r="6" fill="#7cb0ff"/>
            <rect x="18" y="25" width="44" height="3" rx="1" fill="#5a86cc"/>
            <rect x="18" y="32" width="36" height="2.5" rx="1" fill="#9bb8e8"/>
          </g>
        </g>
        <g transform="translate(140 220)">
          <path d="M0 24 L72 0 L144 24 L72 48 Z" fill="url(#mServerG)" stroke="#2a5fcc" stroke-width=".8"/>
          <path d="M0 24 L0 84 L72 108 L72 48 Z" fill="#4f86e6" stroke="#2a5fcc" stroke-width=".8"/>
          <path d="M72 48 L72 108 L144 84 L144 24 Z" fill="#2f6fe6" stroke="#2a5fcc" stroke-width=".8"/>
          <g transform="translate(36 12)">
            <rect width="72" height="4" rx="1" fill="#1d4fa6" opacity=".4"/>
            <rect y="6" width="72" height="4" rx="1" fill="#1d4fa6" opacity=".4"/>
            <rect y="12" width="72" height="4" rx="1" fill="#1d4fa6" opacity=".4"/>
          </g>
          <g transform="translate(8 50)">
            <circle cx="0" cy="0" r="2.5" fill="#7fffd4"/>
            <circle cx="10" cy="2" r="2.5" fill="#ffd166"/>
            <circle cx="20" cy="4" r="2.5" fill="#7fffd4"/>
          </g>
        </g>
      </svg>
      <div class="brand-name">知识库</div>
    </div>

    <!-- 表单区：无卡片、玻璃胶囊输入、渐变主按钮 -->
    <div class="zone">
      <h2 class="hi">欢迎回来</h2>
      <p class="sub">登录你的账号，继续沉淀知识</p>

      <label class="pill">
        <el-icon class="p-ico"><User /></el-icon>
        <input v-model="username" type="text" :placeholder="ldapMode ? '请输入域账号' : '请输入账号'"
               autocomplete="username" @keyup.enter="onUserEnter" />
        <button v-if="username" class="p-eye" type="button" aria-label="清空账号" @click="username = ''; errMsg = ''">
          <el-icon><CircleCloseFilled /></el-icon>
        </button>
      </label>
      <label class="pill">
        <el-icon class="p-ico"><Lock /></el-icon>
        <input ref="pwdEl" v-model="password" :type="showPwd ? 'text' : 'password'" placeholder="请输入密码"
               autocomplete="current-password" @keyup.enter="startLogin" />
        <button class="p-eye" type="button" :aria-label="showPwd ? '隐藏密码' : '显示密码'" @click="showPwd = !showPwd">
          <el-icon><component :is="showPwd ? View : Hide" /></el-icon>
        </button>
      </label>

      <div v-if="errMsg" class="err">
        <el-icon><WarningFilled /></el-icon>{{ errMsg }}
      </div>

      <button class="cta" :disabled="busy" @click="startLogin">
        <el-icon v-if="busy" class="rot"><Loading /></el-icon>
        <span>{{ busy ? '登录中…' : (ldapMode ? '域账号登录' : '登  录') }}</span>
      </button>

      <div v-if="ldapEnabled" class="sso-switch">
        <span @click="ldapMode = !ldapMode; errMsg = ''">{{ ldapMode ? '← 返回普通登录' : '使用域账号（AD/LDAP）登录' }}</span>
      </div>
      <div v-if="oidcEnabled && !ldapMode" class="sso-switch">
        <span @click="startOidc">{{ oidcLabel }}</span>
      </div>

      <!-- 第三方登录：与桌面 Web 对齐，仅在后台配置启用后展示，杜绝无响应死按钮 -->
      <template v-if="wechatEnabled || qqEnabled || giteeEnabled || wpsEnabled || githubEnabled">
        <div class="divider"><span>其他登录方式</span></div>
        <div class="socials">
          <a v-if="wechatEnabled" class="so so-wechat" title="微信登录" @click="startSocial('wechat')"><el-icon><ChatDotRound /></el-icon></a>
          <a v-if="qqEnabled" class="so so-qq" title="QQ 登录" @click="startSocial('qq')"><el-icon><ChatLineRound /></el-icon></a>
          <a v-if="giteeEnabled" class="so so-gitee" title="Gitee 登录" @click="startSocial('gitee')"><span class="so-txt">G</span></a>
          <a v-if="wpsEnabled" class="so so-wps" title="WPS 登录" @click="startSocial('wps')"><span class="so-txt">W</span></a>
          <a v-if="githubEnabled" class="so so-github" title="GitHub 登录" @click="startSocial('github')">
            <svg viewBox="0 0 16 16" width="19" height="19" aria-hidden="true">
              <path fill="#fff" d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27s1.36.09 2 .27c1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.01 8.01 0 0 0 16 8c0-4.42-3.58-8-8-8z"/>
            </svg>
          </a>
        </div>
      </template>
      <div class="forgot"><span @click="onForgot">忘记密码？</span></div>
    </div>

    <!-- 备案号统一展示：手机浏览器与 App 内都显示。
         工信部要求网站底部展示备案号；App 里多显示一次不算违规（少显示才有风险），
         用户也要求两端一致。 -->
    <SiteFooter compact />

    <transition name="sheet-up">
      <div v-if="forgotOpen" class="m-sheet-mask" @click.self="forgotOpen = false">
        <div class="m-sheet" style="padding:18px 20px calc(env(safe-area-inset-bottom) + 20px)">
          <div class="m-sheet-grip"></div>
          <div class="m-sheet-title">通过邮箱找回密码</div>
          <p style="margin:6px 0 12px;font-size:12.5px;color:#64748b;line-height:1.55">
            输入已绑定并验证的邮箱，我们会发送一次性重置链接（30 分钟内有效）。若未收到或未绑定邮箱，请联系管理员生成。
          </p>
          <div class="pill" style="margin-bottom:10px">
            <input v-model="forgotEmail" type="email" placeholder="请输入绑定邮箱"
                   style="flex:1;border:none;outline:none;background:transparent;font-size:14px" />
          </div>
          <p v-if="forgotMsg" :style="{ margin: '0 0 10px', fontSize: '12.5px', lineHeight: 1.5, color: forgotOk ? '#059669' : '#dc2626' }">
            {{ forgotMsg }}
          </p>
          <button type="button" class="m-btn" style="width:100%" :disabled="forgotBusy" @click="triggerForgotCaptcha">
            {{ forgotBusy ? '发送中…' : '发送重置链接' }}
          </button>
        </div>
      </div>
    </transition>

    <transition name="sheet-up">
      <div v-if="showCaptcha" class="m-sheet-mask" @click.self="showCaptcha = false; captchaFor = 'login'">
        <div class="m-sheet captcha-sheet">
          <div class="m-sheet-grip"></div>
          <div class="m-sheet-title">完成安全验证</div>
          <SlideCaptcha @success="onCaptchaOk" @close="showCaptcha = false; captchaFor = 'login'" />
        </div>
      </div>
    </transition>
  </div>
</template>

<style scoped>
.login {
  position: relative;
  min-height: 100vh; min-height: 100dvh;
  background: var(--m-bg);
  padding-bottom: calc(env(safe-area-inset-bottom) + 22px);
  box-sizing: border-box; overflow: hidden;
  display: flex; flex-direction: column;
}
.particles { position: absolute; inset: 0; width: 100%; height: 100%; z-index: 1; pointer-events: none; }

/* 品牌区：插画缩小并居中，应用名用渐变字 */
.brand { position: relative; z-index: 2; text-align: center; padding-top: clamp(14px, 4vh, 34px); }
.brand-3d {
  width: min(58%, 250px); display: block; margin: 0 auto;
  filter: drop-shadow(0 14px 20px rgba(64,102,196,.2));
}
.brand-name {
  margin-top: -6px; font-size: 21px; font-weight: 700; letter-spacing: 6px;
  color: var(--m-primary);
}

/* 表单区：左对齐标题 + 玻璃胶囊，构图与 Web 白卡明显区分 */
.zone {
  position: relative; z-index: 2; flex: 1 1 auto;
  width: 100%; max-width: 440px; margin: 0 auto; box-sizing: border-box;
  padding: clamp(10px, 3vh, 26px) 26px 0;
}
.hi { margin: 0; font-size: 25px; font-weight: 700; color: #1e2a3f; letter-spacing: 1px; }
.sub { margin: 6px 0 22px; font-size: 13.5px; color: #8b95ac; }

.pill {
  display: flex; align-items: center; gap: 11px;
  height: 50px; padding: 0 18px; margin-bottom: 14px;
  background: rgba(255, 255, 255, .86);
  backdrop-filter: blur(10px); -webkit-backdrop-filter: blur(10px);
  border-radius: 16px;
  box-shadow: 0 0 0 1px rgba(59, 111, 224, .12) inset, 0 8px 20px -14px rgba(28, 52, 108, .22);
  transition: box-shadow .2s, background-color .2s;
}
.pill:focus-within {
  background: #fff;
  box-shadow: 0 0 0 1.5px #3b6fe0 inset, 0 0 0 3.5px rgba(59, 111, 224, .12);
}
.p-ico { color: #8b95ac; flex: none; font-size: 17px; transition: color .2s; }
.pill:focus-within .p-ico { color: #3b6fe0; }
.pill input {
  flex: 1 1 auto; min-width: 0; height: 100%;
  border: none; outline: none; background: transparent;
  /* 16px 起：低于该值 iOS 聚焦会强制放大页面 */
  font-size: 16px; color: #1e2a3f; font-family: inherit;
}
.pill input:-webkit-autofill {
  -webkit-box-shadow: 0 0 0 1000px #fff inset !important;
  -webkit-text-fill-color: #1e2a3f !important;
}
.pill input::placeholder { color: #9aa5bd; }
.p-eye { border: none; background: transparent; color: #8b95ac; padding: 6px; display: inline-flex; }
.p-eye:active { color: #3b6fe0; }

.err { display: flex; align-items: center; gap: 6px; color: #dc2626; font-size: 13px; margin: 0 6px 12px; }

/* 渐变胶囊主按钮（web 是方正实心蓝块，这里刻意不同） */
.cta {
  display: flex; align-items: center; justify-content: center; gap: 8px;
  width: 100%; height: 52px; margin-top: 6px;
  border: none; border-radius: 999px; color: #fff;
  font-size: 16px; font-weight: 600; letter-spacing: 6px; text-indent: 6px;
  background: var(--m-primary);
  box-shadow: 0 12px 24px -10px rgba(22, 119, 255, .45);
  transition: transform .15s, box-shadow .2s;
}
.cta:active { transform: scale(.98); box-shadow: 0 8px 18px -10px rgba(22, 119, 255, .45); }
.cta:disabled { opacity: .75; }
.rot { animation: kb-rot 1s linear infinite; }
@keyframes kb-rot { to { transform: rotate(360deg); } }

.divider { display: flex; align-items: center; gap: 12px; font-size: 12px; color: #9aa5bd; margin: 24px 0 14px; }
.divider::before, .divider::after { content: ''; flex: 1; height: 1px; background: rgba(59, 111, 224, .12); }
.socials { display: flex; justify-content: center; gap: 18px; }
.so {
  width: 42px; height: 42px; border-radius: 50%;
  display: grid; place-items: center; color: #fff; font-size: 19px;
}
.so:active { transform: scale(.93); }
.so-wechat { background: #07c160; box-shadow: 0 8px 16px -6px rgba(7, 193, 96, .5); }
.so-qq     { background: #12B7F5; box-shadow: 0 8px 16px -6px rgba(18, 183, 245, .5); }
.so-gitee  { background: #c71d23; box-shadow: 0 8px 16px -6px rgba(199, 29, 35, .5); }
.so-wps    { background: #2b6cf6; box-shadow: 0 8px 16px -6px rgba(43, 108, 246, .5); }
.so-github { background: #24292f; box-shadow: 0 8px 16px -6px rgba(36, 41, 47, .5); }
.so-txt    { font-size: 17px; font-weight: 700; line-height: 1; }
.sso-switch { margin-top: 12px; text-align: center; font-size: 13px; color: #3b6fe0; }
.sso-switch span { cursor: pointer; }

.forgot { margin-top: 18px; text-align: center; font-size: 12.5px; }
.forgot span { color: #6b7a99; cursor: pointer; }
.forgot span:active { color: #3b6fe0; }

.captcha-sheet { padding-bottom: calc(env(safe-area-inset-bottom) + 18px); }

/* ===== 暗色：同 Web 登录页深蓝系 ===== */
html.dark .login { background: var(--m-bg); }
html.dark .brand-name { color: var(--m-primary); }
html.dark .hi { color: #e6ecf7; }
html.dark .sub { color: #7688ab; }
html.dark .pill {
  background: rgba(18, 30, 56, .72);
  box-shadow: 0 0 0 1px #25344f inset, 0 8px 22px -12px rgba(0, 0, 0, .6);
}
html.dark .pill:focus-within {
  background: rgba(22, 36, 66, .92);
  box-shadow: 0 0 0 1.5px #4a78c8 inset, 0 0 0 4px rgba(74, 120, 200, .16);
}
html.dark .pill input { color: #e6ecf7; }
html.dark .pill input::placeholder { color: #5d6985; }
html.dark .pill input:-webkit-autofill {
  -webkit-box-shadow: 0 0 0 1000px #162442 inset !important;
  -webkit-text-fill-color: #e6ecf7 !important;
}
html.dark .p-ico, html.dark .p-eye { color: #6e7a96; }
html.dark .pill:focus-within .p-ico { color: #6ea0ff; }
html.dark .sso-switch { color: #6ea0ff; }
html.dark .divider::before, html.dark .divider::after { background: #1f2d4d; }
html.dark .divider { color: #6e7a96; }
html.dark .forgot span { color: #8ea0c5; }

/* 小屏收敛 */
@media (max-width: 350px) {
  .zone { padding-left: 18px; padding-right: 18px; }
  .brand-3d { width: 68%; }
}
</style>
