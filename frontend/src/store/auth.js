import { searchQuery } from '../utils/searchQuery'
import { defineStore } from 'pinia'
import { ref, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { login as apiLogin, me as apiMe } from '../api/auth'
import { isFullAdminPerms } from '../utils/permCodes'

// 权限码 → 中文名（后台菜单、用户管理、头像下拉统一复用，避免各页面各自维护漂移）
export const PERM_LABELS = {
  USER_MANAGE: '用户管理',
  DOC_REVIEW: '文章审核',
  POST_MANAGE: '帖子管理',
  STATS_VIEW: '数据看板',
  BLACKLIST_MANAGE: '黑名单管理',
  TAXONOMY_MANAGE: '分类标签管理',
  ANNOUNCEMENT_MANAGE: '公告管理',
  COURSE_MANAGE: '培训管理',
  EXAM_MANAGE: '考试管理',
  SHARE_CREATE: '创建团队空间',
  SHARE_VIEW: '共享文档管理（查看）',
  SHARE_DELETE: '共享文档管理（删除空间）',
  SHARE_CAPACITY: '共享文档管理（容量分配）',
  CORE_MAINTAIN: '功能开关与站点设置',
  SITE_FEATURE_MANAGE: '功能开关',
  SITE_SETTINGS_MANAGE: '站点配置（水印/外观/页脚/通知/下载）',
  SSO_MANAGE: '企业登录配置',
  SYSTEM_STATUS_VIEW: '系统状态（含 Redis 开关）',
  DOC_EXPORT: '文档导出',
  BANNED_WORDS_MANAGE: '违禁词管理',
  DOC_SHARE: '共享文档管理（旧权限，已拆分）',
  ASSET_MANAGE: '资产管理',
  SOFTWARE_MANAGE: '软件库管理',
  AVATAR_REVIEW: '头像审核',
  AI_MANAGE: 'AI 模型管理',
  AUDIT_VIEW: '操作审计',
  LOGIN_LOG_VIEW: '登录日志',
  ADMIN_VIEW: '后台只读浏览（审计/日志/附件等）',
  DEMO_MODE: '演示权限（只读，禁止改动数据）',
}

/** 将权限码转为中文名；未知码原样返回 */
export function permLabel(code) {
  return PERM_LABELS[code] || code
}

export const useAuthStore = defineStore('auth', () => {
  // 多标签页共用一个 localStorage 令牌键：一个页登录/退出，其它页还拿着旧值和旧用户信息，
  // 表现为「并发会话登录异常」（N14）。用 BroadcastChannel 把令牌变更即时广播出去。
  const authChannel = typeof BroadcastChannel !== 'undefined' ? new BroadcastChannel('kb-auth') : null

  const token = ref(localStorage.getItem('kb_token') || '')
  /** 非敏感令牌指纹（32 位 FNV-1a）：绑定 kb_user_cache 与当前 kb_token，防止换 token 后读出上一账号的旧角色/权限（N192） */
  function tokenTag(t) {
    if (!t) return ''
    let h = 0x811c9dc5
    for (let i = 0; i < t.length; i++) {
      h ^= t.charCodeAt(i)
      h = Math.imul(h, 0x01000193)
    }
    return (h >>> 0).toString(16)
  }
  function parseCachedUser(forToken) {
    if (!forToken) return null
    try {
      const raw = localStorage.getItem('kb_user_cache')
      if (!raw) return null
      const parsed = JSON.parse(raw)
      if (!parsed || parsed.__tk !== tokenTag(forToken)) return null
      return toUser(parsed)
    } catch { return null }
  }
  // 首屏仅当缓存指纹与当前 kb_token 一致时才直接还原，避免换令牌后旧权限残留导致路由守卫跳过 fetchMe
  const user = ref(parseCachedUser(token.value))
  const loggedIn = ref(!!token.value)
  // 与后端 TokenClaims.isAdmin() 对齐：role=ADMIN，或权限码覆盖管理员全集，都算管理员。
  // 原先只认 role，全权限角色在后台能进管理页、发文时却只有「提交审核」没有「发布」。
  const isAdmin = computed(() => {
    if (!user.value) return false
    if (user.value.role === 'ADMIN') return true
    const perms = permissions.value
    if (perms.includes('*')) return true
    return isFullAdminPerms(perms)
  })
  // 细粒度权限码数组（如 ['USER_MANAGE','DOC_REVIEW']）；ADMIN 角色隐式拥有全部
  const permissions = computed(() => {
    if (!user.value) return []
    if (user.value.role === 'ADMIN') return ['*']
    const p = user.value.permissions
    if (!p || typeof p !== 'string' || !p.trim()) return []
    return p.split(',').map(s => s.trim()).filter(Boolean)
  })

  /** 是否拥有某权限码（ADMIN 或包含该码或通配 * 即视为拥有；兼容旧 DOC_SHARE 码 = 拥有全部 SHARE_* 细分权限） */
  /**
   * 是否持有权限码。支持 "A|B" 形式（任一命中即通过）—— 用于「新细分码 或 总码」的兼容，
   * 例如 'SITE_FEATURE_MANAGE|CORE_MAINTAIN'：勾了新的细分码或老的站点总码都能进。
   */
  function hasPerm(code) {
    if (isAdmin.value) return true
    const perms = permissions.value
    const codes = Array.isArray(code) ? code : String(code || '').split('|').filter(Boolean)
    if (codes.some((c) => perms.includes(c) || perms.includes('*'))) return true
    if (codes.some((c) => c.startsWith('SHARE_') && perms.includes('DOC_SHARE'))) return true
    return false
  }

  /**
   * 是否演示账号（携带 DEMO_MODE 只读约束标记）。
   * 演示账号：后台各页面照常可打开查看，但所有保存/删除/发布等写操作被服务端拒绝，
   * 前端据此把编辑入口降级为只读并把点击转成「演示账户不能…」提示。
   * 真实 ADMIN 即便带标记也不受影响（ADMIN 隐式全权优先）。
   */
  const isDemo = computed(() => {
    if (isAdmin.value) return false
    return permissions.value.includes('DEMO_MODE')
  })

  /** 统一的演示拦截提示；返回 true 表示已拦截（调用处直接 return） */
  function demoBlock(action) {
    const what = action ? `不能${action}` : '不能执行该操作'
    ElMessage.warning(`演示账户${what}，请使用正式账号`)
    return true
  }

  // 把演示状态同步到 window，供 main.js 的全局点击拦截（无法直接访问 pinia）判断
  watch(isDemo, (v) => { window.__kbIsDemo = () => !!v }, { immediate: true })

  // 防止启动阶段路由守卫与 App.vue onMounted 并发调用 fetchMe() 连发两次 /api/auth/me（体验检查 #8）
  let fetchMeInFlight = null
  let fetchMeInFlightToken = ''
  let lastFetchMeAt = 0
  let lastFetchMeToken = ''

  function applyToken(t, broadcast = true) {
    const next = t || ''
    if (token.value !== next) {
      fetchMeInFlight = null
      fetchMeInFlightToken = ''
      lastFetchMeAt = 0
      lastFetchMeToken = ''
    }
    token.value = next
    if (next) localStorage.setItem('kb_token', next)
    else localStorage.removeItem('kb_token')
    loggedIn.value = !!next
    // 接收别的标签页广播时不要回传，否则两个页会互相来回广播
    if (broadcast && authChannel) authChannel.postMessage({ type: 'token', token: token.value })
  }

  function toUser(data) {
    return {
      id: data.id || 0,
      username: data.username,
      role: data.role,
      permissions: data.permissions || '',
      displayName: data.displayName,
      avatar: data.avatar || '',
      // 头像审核状态：avatarPending=待审新头像 URL（null=无待审），avatarStatus=PENDING/APPROVED/REJECTED
      avatarPending: data.avatarPending || null,
      avatarStatus: data.avatarStatus || 'APPROVED',
      email: data.email || '',
      bio: data.bio || '',
      gender: data.gender || '',
      hideGender: !!data.hideGender,
      createdAt: data.createdAt || '',
      points: data.points || 0,
      departmentId: data.departmentId || null,
      departmentName: data.departmentName || '',
      position: data.position || '',
      employeeNo: data.employeeNo || '',
      deptLeader: !!data.deptLeader,
      aiPersona: data.aiPersona || '',
      displayBadge: data.displayBadge || '',
      // 佩戴的勋章 id 列表（最多 3 枚）；优先取后端 wornBadges 数组，旧字段 displayBadge 单值/逗号串兜底
      wornBadges: Array.isArray(data.wornBadges) ? data.wornBadges
        : (data.displayBadge ? String(data.displayBadge).split(',').map(s => s.trim()).filter(Boolean) : []),
    }
  }

  async function login(username, password, captchaToken, captchaCode) {
    // 注意：后端 LoginRequest 字段名为 captcha（非前端变量名 captchaCode）
    const { data } = await apiLogin({ username, password, captchaToken, captcha: captchaCode })
    // 业务失败（密码错/限流/验证码过期等）后端返回 200 + { ok:false, error }，不抛 HTTP 错误
    if (data && data.ok === false) {
      const err = new Error(data.error || '登录失败')
      err.biz = true
      // 服务端可能带机器可读错误码（如 CAPTCHA_REQUIRED）：调用方按码分支，别匹配文案
      if (data.code) err.code = data.code
      throw err
    }
    searchQuery.value = ''   // 与 applySession 同口径：新登录不带上一任的搜索词（N164）
    applyToken(data.token)
    user.value = toUser(data)
    cacheUser(user.value, data.token)
    // 标记「刚登录」，供首页置顶公告仅在此刻弹出（刷新/直达不弹）
    sessionStorage.setItem('kb_just_logged_in', '1')
    return data
  }

  /** 外部身份源（LDAP/OIDC）登录成功后，用同一套逻辑落地会话 */
  function applySession(data) {
    if (!data || !data.token) throw new Error('登录响应缺少令牌')
    // 换人登录：把上一位用户留在顶栏/首页搜索框里的关键词清掉（N164：重新登录后两个框还挂着旧词、列表却是全量）
    searchQuery.value = ''
    applyToken(data.token)
    user.value = toUser(data)
    cacheUser(user.value, data.token)
    sessionStorage.setItem('kb_just_logged_in', '1')
    return data
  }

  async function fetchMe(force = false) {
    // 记住发起时的令牌：多标签广播换号/退出后，晚到的旧响应会把新账号覆盖掉
    const atStart = token.value
    if (!atStart) {
      // 离线冷启动兜底：token 可能来自本地缓存，user 从缓存恢复
      restoreCachedUser()
      return
    }
    if (!force) {
      if (fetchMeInFlight && fetchMeInFlightToken === atStart) return fetchMeInFlight
      if (lastFetchMeToken === atStart && user.value && Date.now() - lastFetchMeAt < 2000) return
    }
    const run = (async () => {
      try {
        const { data } = await apiMe()
        if (token.value !== atStart) return
        user.value = toUser(data)
        loggedIn.value = true
        cacheUser(user.value)
        lastFetchMeToken = atStart
        lastFetchMeAt = Date.now()
      } catch (e) {
        if (token.value !== atStart) return
        // 关键区分：
        //  - 401/403：token 真的失效 → 清空登录态
        //  - 网络错误（离线/超时）：**不能**清 token，否则断网一刷新就被登出，
        //    离线写文档的能力也没了。此时回退到本地缓存的用户信息。
        const status = e && (e.status || (e.response && e.response.status))
        if (status === 401 || status === 403) {
          applyToken('')
          user.value = null
          clearCachedUser()
        } else {
          restoreCachedUser()
          if (!user.value) loggedIn.value = !!token.value
        }
      }
    })()
    fetchMeInFlight = run
    fetchMeInFlightToken = atStart
    try {
      await run
    } finally {
      if (fetchMeInFlight === run) {
        fetchMeInFlight = null
        fetchMeInFlightToken = ''
      }
    }
  }

  /** 缓存用户信息（绑定当前 token 指纹，供离线时恢复界面且不串号） */
  function cacheUser(u, t = token.value) {
    if (!u || !t) return
    try { localStorage.setItem('kb_user_cache', JSON.stringify({ ...u, __tk: tokenTag(t) })) } catch { /* 忽略 */ }
  }
  function restoreCachedUser() {
    if (user.value) return
    const restored = parseCachedUser(token.value)
    if (!restored) return
    user.value = restored
    loggedIn.value = !!token.value
  }
  function clearCachedUser() {
    try { localStorage.removeItem('kb_user_cache') } catch { /* 忽略 */ }
  }

  /** 更新个人资料（昵称 / 头像 / 邮箱 / 简介 / 性别 / 隐藏性别）后同步到本地状态 */
  function setProfile(data) {
    user.value = toUser(data)
    cacheUser(user.value)
  }

  function logout() {
    applyToken('')
    user.value = null
    clearCachedUser()
    searchQuery.value = ''   // 登出后别再让下一个登录的人在搜索框里看到上一位的关键词（N164）
    // ⚠️ 登出不再清离线文档缓存（2026-10-14 修）：读写路径均已按 userId 严格隔离
    //   （cacheDoc 标记 userId + mine() 过滤），换号后读不到前任的缓存，清了纯属自伤——
    //   此前「版本更新过程中一次 401 → 登出 → 清缓存」会让用户下载的离线文档全部消失。
    //   待同步草稿（queue 表）本来就保留待下次联网同步。
  }

  if (authChannel) {
    authChannel.onmessage = (e) => {
      const m = e.data || {}
      if (m.type !== 'token' || m.token === token.value) return
      const hadToken = !!token.value
      applyToken(m.token, false)
      searchQuery.value = ''   // 换号或退出：无论是哪种，旧关键词都不该留下
      if (!m.token) {
        user.value = null
        clearCachedUser()
      } else {
        // 换号（另一页直接登录，不经过登出广播）：先丢掉旧账号资料，
        // 否则 fetchMe 走网络错误分支时 restoreCachedUser 会因 user 已存在而直接返回，
        // 旧账号的 role / 权限会一直挂在新令牌上
        if (hadToken) { user.value = null; clearCachedUser() }
        // 只拿到令牌，用户资料还是旧的：重新拉一次 /auth/me 同步权限与头像
        fetchMe()
      }
    }
  }

  return { token, user, loggedIn, isAdmin, isDemo, permissions, hasPerm, demoBlock, login, applySession, fetchMe, setProfile, logout }
})
