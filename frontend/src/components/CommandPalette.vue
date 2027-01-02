<script setup>
/**
 * 全局命令面板（桌面端）。
 *
 * 用途：按 Ctrl/⌘ + K 唤起，用键盘在「页面 / 文档 / 动作」之间快速跳转，
 * 省得在左侧菜单里一层层点（后台菜单 30+ 项尤其明显）。
 *
 * 设计要点：
 *  - 只做桌面端：手机小屏 + 虚拟键盘下体验差，那种场景「全部文档」页的搜索已够用。
 *    父组件只在非 barePage（登录页 / 独立阅读窗）下挂载本组件。
 *  - 不做全文检索：只匹配标题/页面名/别名，要的是「快」，不是「全」。
 *    正文搜索由「全部文档」页负责。
 *  - 权限：后台页面按 auth.hasPerm 过滤，普通用户搜不到自己进不去的页面。
 *  - 不改数据模型、不引新依赖。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../store/auth'
import { listAllShareDocs } from '../api/docShare'
import { listDocs, listDocsBrief } from '../api/kb'
import { featureMap } from '../api/features'

const router = useRouter()
const auth = useAuthStore()
const flags = ref({})
function flagOpen(k) {
  if (!k) return true
  const st = flags.value[k]
  if (!st) return true
  return st.enabled !== false || st.closeMode === 'MAINTENANCE'
}
async function loadFlags() {
  if (!auth.loggedIn) { flags.value = {}; return }
  try { const { data } = await featureMap(); flags.value = data || {} } catch { /* 静默回落 */ }
}
watch(() => auth.loggedIn, (v) => { if (v) loadFlags(); else flags.value = {} })
onMounted(() => { loadFlags(); window.addEventListener('kb:feature-flags-changed', loadFlags) })
onBeforeUnmount(() => window.removeEventListener('kb:feature-flags-changed', loadFlags))

const open = ref(false)
const query = ref('')
const cursor = ref(0)
const inputEl = ref(null)
const panelEl = ref(null)
const rowEls = ref([])

/** 分组 → 角标配色后缀（新增分组只改这里，不用动模板里的嵌套三元） */
const GROUP_CLASS = { 页面: 'page', 文章: 'art', 文档: 'doc', 动作: 'act', 搜索: 'srch' }

const docs = ref([])
const docsTried = ref(false)   // 只拉一次，失败也不再反复重试

/** 页面清单：perm / adminOnly / anyPerm / fullAdminOnly 与路由 meta 保持一致，未授权的不出现在结果里 */
const PAGES = [
  { label: '首页', path: '/', kw: 'home shouye' },
  { label: '共享文档', path: '/doc-shares', kw: 'gongxiang kongjian space' },
  { label: '全部文档', path: '/doc-shares/all', kw: 'quanbu all docs' },
  { label: '知识图谱', path: '/doc-shares/graph', kw: 'tupu graph shuanglian link' },
  { label: '导入本地文档', path: '/doc-shares/import', kw: 'daoru import zip' },
  { label: '写新文章', path: '/write', kw: 'xie wenzhang new post' },
  { label: '我的文章', path: '/my/posts', kw: 'wode wenzhang' },
  { label: 'AI 问答', path: '/ai/chat', kw: 'ai chat wenti agent' },
  { label: '我的 AI 模型', path: '/my-ai-models', kw: 'ai model zidingyi 自定义模型 key' },
  { label: '培训课程', path: '/study/courses', feature: 'courses', kw: 'peixun kecheng course' },
  { label: '在线考试', path: '/exams', kw: 'kaoshi exam' },
  { label: '模拟练习', path: '/exams/practice', kw: 'lianxi practice shuati' },
  { label: '错题本', path: '/exams/wrong', kw: 'cuoti wrong fuxi' },
  { label: '我的成绩', path: '/exams/mine', kw: 'chengji score record' },
  { label: '我的题库（AI 出题）', path: '/my-quiz', kw: 'wodeceti quiz personal' },
  { label: '私信消息', path: '/messages', kw: 'sixin xiaoxi dm chat' },
  { label: '我的邮箱', path: '/mail', feature: 'mail', kw: 'youxiang youjian mail email imap' },
  { label: '我的收藏', path: '/favorites', kw: 'shoucang favorite' },
  { label: '浏览历史', path: '/history', kw: 'liulan history' },
  { label: '我的订阅', path: '/subscriptions', kw: 'dingyue subscribe' },
  { label: '我的文件', path: '/files', kw: 'wenjian file upload' },
  { label: '我的勋章', path: '/badges', kw: 'xunzhang badge' },
  { label: '积分排行', path: '/ranking', feature: 'ranking', kw: 'paihang rank' },
  { label: '积分明细', path: '/points/log', feature: 'points', kw: 'jifen points log' },
  { label: '通知中心', path: '/notifications', kw: 'tongzhi notice' },
  { label: '回收站', path: '/recycle', kw: 'huishouzhan recycle trash' },
  { label: '全文搜索', path: '/search', kw: 'sousuo search' },
  { label: '客户端下载', path: '/download', kw: 'xiazai download app desktop apk exe' },
  { label: '个人资料', path: '/profile', kw: 'geren ziliao profile' },
  { label: 'API 接入指南', path: '/preferences?tab=guide', kw: 'api jiekou 接入 接口 密钥 token developer docs 开发者' },
  { label: '偏好设置', path: '/preferences', kw: 'pianhao shezhi preferences 主题 外观' },

  { label: '数据看板', path: '/admin/stats', perm: 'STATS_VIEW', kw: 'shuju kanban dashboard' },
  { label: '用户管理', path: '/admin/users', perm: 'USER_MANAGE', kw: 'yonghu user' },
  { label: '批量导入用户', path: '/admin/user-import', perm: 'USER_MANAGE', kw: 'piliang daoru import csv xlsx' },
  { label: '角色管理', path: '/admin/roles', perm: 'USER_MANAGE', kw: 'juese role permission' },
  { label: '部门管理', path: '/admin/departments', perm: 'USER_MANAGE', kw: 'bumen department org' },
  { label: '帖子管理', path: '/admin/docs', perm: 'POST_MANAGE', kw: 'tiezi post' },
  { label: '文章审核', path: '/admin/review', perm: 'DOC_REVIEW', kw: 'shenhe review' },
  { label: '头像审核', path: '/admin/review?tab=avatars', perm: 'AVATAR_REVIEW', kw: 'touxiang avatar shenhe review' },
  { label: '分类标签', path: '/admin/taxonomy', perm: 'TAXONOMY_MANAGE', kw: 'fenlei biaoqian taxonomy' },
  { label: '公告管理', path: '/admin/announcements', perm: 'ANNOUNCEMENT_MANAGE', kw: 'gonggao announce' },
  { label: '违禁词管理', path: '/admin/banned-words', perm: 'BANNED_WORDS_MANAGE', kw: 'weijinci banned words' },
  { label: '黑名单', path: '/admin/blacklist', perm: 'BLACKLIST_MANAGE', kw: 'heimingdan blacklist' },
  { label: '举报处理', path: '/admin/reports', perm: 'CORE_MAINTAIN', kw: 'jubao baogao report chuli' },
  { label: '共享文档管理', path: '/admin/doc-shares', perm: 'SHARE_VIEW', kw: 'gongxianguanli share admin' },
  { label: '培训管理', path: '/admin/courses', perm: 'COURSE_MANAGE', kw: 'peixun course' },
  { label: '考试管理', path: '/admin/exams', perm: 'EXAM_MANAGE', kw: 'kaoshi exam' },
  { label: '主观题阅卷', path: '/admin/exam-grading', perm: 'EXAM_MANAGE', kw: 'yuejuan grading pigaifen' },
  { label: '资产管理', path: '/admin/assets', perm: 'ASSET_MANAGE', feature: 'assets', kw: 'zichan asset' },
  { label: '附件管理', path: '/admin/files', adminOnly: true, kw: 'fujian attachment' },
  { label: 'AI 模型管理', path: '/admin/ai-models', perm: 'AI_MANAGE', kw: 'ai moxing model key' },
  { label: 'AI 能力配置', path: '/admin/ai-capabilities', perm: 'AI_MANAGE', kw: 'ai nengli ocr tupian shipin' },
  { label: 'AI 反馈工作台', path: '/admin/ai-feedback', perm: 'AI_MANAGE', kw: 'ai fankui feedback quekou' },
  { label: '集成中心', path: '/admin/integrations', fullAdminOnly: true, kw: 'jicheng integration trtc tuiguang push' },
  { label: '操作审计', path: '/admin/audit', adminOnly: true, anyPerm: ['AUDIT_VIEW'], kw: 'shenji audit log' },
  { label: '登录日志', path: '/admin/login-logs', adminOnly: true, anyPerm: ['LOGIN_LOG_VIEW'], kw: 'denglu login log' },
  { label: '检索测试', path: '/admin/search-test', adminOnly: true, kw: 'jiansuo ceshi search test' },

  { label: '功能开关', path: '/admin/maintain', perm: 'SITE_FEATURE_MANAGE|CORE_MAINTAIN', kw: 'gongneng maintain switch' },
  { label: '系统状态', path: '/admin/system', perm: 'SYSTEM_STATUS_VIEW|CORE_MAINTAIN', kw: 'xitong zhuangtai redis status' },
  { label: '外观设置', path: '/admin/appearance', perm: 'SITE_SETTINGS_MANAGE|CORE_MAINTAIN', kw: 'waiguan appearance theme logo' },
  { label: '水印设置', path: '/admin/watermark', perm: 'SITE_SETTINGS_MANAGE|CORE_MAINTAIN', kw: 'shuiyin watermark' },
  { label: '通知外发', path: '/admin/notify-webhook', perm: 'SITE_SETTINGS_MANAGE|CORE_MAINTAIN', kw: 'webhook tongzhi notify 企微 钉钉' },
  { label: '邮件设置', path: '/admin/mail', perm: 'SITE_SETTINGS_MANAGE|CORE_MAINTAIN', feature: 'mail', kw: 'youjian smtp mail template' },
  { label: '企业登录', path: '/admin/sso-ldap', perm: 'SSO_MANAGE|CORE_MAINTAIN', kw: 'ldap ad sso oidc 域账号 单点登录' },
  { label: '客户端下载配置', path: '/admin/download', perm: 'SITE_SETTINGS_MANAGE|CORE_MAINTAIN', kw: 'xiazai download client' },
  { label: '场景模板', path: '/admin/scenario', perm: 'SITE_SETTINGS_MANAGE|CORE_MAINTAIN', kw: 'changjing scenario 术语 模板' },
  { label: '页脚设置', path: '/admin/site-footer', perm: 'SITE_SETTINGS_MANAGE|CORE_MAINTAIN', kw: 'yejiao footer icp' },
  { label: '登录页二维码', path: '/admin/login-qr', perm: 'SITE_SETTINGS_MANAGE|CORE_MAINTAIN', kw: 'erweima qrcode' }
]

const ACTIONS = [
  { label: '导出全部文档', hint: '打包为 zip 下载（需导出权限）', kw: 'daochu export zip', go: () => router.push('/doc-shares/all') },
  { label: '进入共享空间列表', hint: '选择或创建一个协作空间', kw: 'kongjian space create', go: () => router.push('/doc-shares') }
]

const visiblePages = computed(() =>
  PAGES.filter((p) => {
    if (p.feature && !flagOpen(p.feature)) return false
    if (p.fullAdminOnly) return auth.isAdmin
    if (p.adminOnly) {
      const any = p.anyPerm || []
      return auth.isAdmin || (any.length ? any.some((c) => auth.hasPerm(c)) : auth.hasPerm('ADMIN_VIEW'))
    }
    return !p.perm || auth.hasPerm(p.perm)
  }))

/** 主站文章（知识库公开文章，和「共享空间文档」是两套东西） */
const articles = ref([])

const allItems = computed(() => {
  const items = []
  for (const p of visiblePages.value) {
    items.push({ group: '页面', label: p.label, hint: p.path, kw: p.kw, run: () => router.push(p.path) })
  }
  for (const a of ACTIONS) {
    items.push({ group: '动作', label: a.label, hint: a.hint, kw: a.kw, run: a.go })
  }
  for (const a of articles.value) {
    items.push({
      group: '文章',
      label: a.title || '未命名文章',
      hint: [a.category, a.ownerName].filter(Boolean).join(' · ') || '知识库文章',
      kw: '',
      run: () => router.push(`/post/${a.id}`)
    })
  }
  for (const d of docs.value) {
    const tags = Array.isArray(d.tags)
      ? d.tags.join(' ')
      : String(d.tags || '')
    items.push({
      group: '文档',
      label: d.title || '未命名文档',
      hint: [d.spaceName || '文档空间', tags].filter(Boolean).join(' · '),
      kw: '',
      run: () => router.push(`/doc-shares/${d.shareId}?doc=${d.id}`)
    })
  }
  return items
})

const results = computed(() => {
  const q = query.value.trim().toLowerCase()
  if (!q) return allItems.value.slice(0, 10)
  const hit = allItems.value.filter((i) =>
    i.label.toLowerCase().includes(q) || i.hint.toLowerCase().includes(q) || (i.kw || '').includes(q))
  // 有搜索词时，文档的结果通常更想要，提到前面来
  const sorted = hit.sort((a, b) => (a.group === '文档' ? 0 : 1) - (b.group === '文档' ? 0 : 1)).slice(0, 20)
  // 兜底项：面板里没命中不代表站内没有，回车直接去全文搜索。
  // 词必须在这里捕获：pick() 是先关面板（query 置空）再执行 run()，闭包里再读 query 只会拿到空串
  const keyword = query.value.trim()
  sorted.push({
    group: '搜索',
    label: `在知识库中搜索「${keyword}」`,
    hint: '全文搜索（含正文）',
    kw: '',
    run: () => router.push({ path: '/search', query: { q: keyword } })
  })
  return sorted
})

/** 打开时拉一次文档与文章轻量清单（不带正文 HTML，避免传输数 MB 大字段） */
async function fetchBriefArticles() {
  try {
    const r = await listDocsBrief(50)
    if (Array.isArray(r?.data)) return r.data
  } catch (e) {
    // 兼容未升级 /docs/brief 的旧后端
    if (!e?.response || e.response.status === 404) {
      const r2 = await listDocs(0, 50, 'latest')
      return (r2 && r2.data && r2.data.content) || []
    }
  }
  return []
}

async function ensureDocs() {
  if (docsTried.value) return
  docsTried.value = true
  // 两边都要拉，且互不依赖：用 allSettled 并行，任一失败只丢自己那部分
  const [docsRes, artRes] = await Promise.allSettled([
    listAllShareDocs(false),
    fetchBriefArticles()
  ])
  if (docsRes.status === 'fulfilled') {
    const data = docsRes.value && docsRes.value.data
    docs.value = Array.isArray(data) ? data : []
  } else {
    docs.value = []   // 拉不到也不阻塞：页面和动作照样能用
  }
  if (artRes.status === 'fulfilled') {
    articles.value = Array.isArray(artRes.value) ? artRes.value : []
  } else {
    articles.value = []
  }
}

function enter() {
  query.value = ''
  cursor.value = 0
  ensureDocs()
  nextTick(() => inputEl.value?.focus())
}

function close() {
  open.value = false
  query.value = ''
}

function pick(it) {
  if (!it) return
  close()
  it.run()
}

function onKeydown(e) {
  // 中文输入法选词时按上下键是切候选，不是选条目
  if (e.isComposing || e.keyCode === 229) return
  if ((e.ctrlKey || e.metaKey) && (e.key === 'k' || e.key === 'K')) {
    e.preventDefault()
    open.value = !open.value
    if (open.value) enter()
    return
  }
  if (!open.value) return
  if (e.key === 'Escape') { e.preventDefault(); close() }
  else if (e.key === 'ArrowDown') { e.preventDefault(); cursor.value = Math.min(cursor.value + 1, results.value.length - 1) }
  else if (e.key === 'ArrowUp') { e.preventDefault(); cursor.value = Math.max(cursor.value - 1, 0) }
  else if (e.key === 'Enter') { e.preventDefault(); pick(results.value[cursor.value]) }
}

/** 光标移动时把选中行滚进可视区（长列表时键盘选择才看得见） */
// 结果集变了光标要归零：否则高亮停在旧下标上，回车取到 undefined
watch(query, () => { cursor.value = 0 })

watch(cursor, (i) => {
  nextTick(() => {
    const el = rowEls.value[i]
    if (el && el.scrollIntoView) el.scrollIntoView({ block: 'nearest' })
  })
})

/** 点了面板外面就关 */
function onDocClick(e) {
  if (!open.value) return
  if (panelEl.value && !panelEl.value.contains(e.target)) close()
}

onMounted(() => {
  document.addEventListener('keydown', onKeydown, true)
  document.addEventListener('click', onDocClick, true)
  // 顶栏「搜索」按钮 / 其他入口：派发 window 事件即可唤起
  window.addEventListener('kb-open-command-palette', onExternalOpen)
})
onBeforeUnmount(() => {
  document.removeEventListener('keydown', onKeydown, true)
  document.removeEventListener('click', onDocClick, true)
  window.removeEventListener('kb-open-command-palette', onExternalOpen)
})

function onExternalOpen() {
  if (open.value) { close(); return }
  open.value = true
  enter()
}

// 路由变化后自动收起，避免面板挂在旧页面上
watch(() => router.currentRoute.value.fullPath, () => { if (open.value) close() })
</script>

<template>
  <div v-if="open" class="cp-mask">
    <div ref="panelEl" class="cp-panel" role="dialog" aria-label="命令面板">
      <div class="cp-input">
        <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <circle cx="11" cy="11" r="7" /><path d="M20 20l-3.5-3.5" />
        </svg>
        <input
          ref="inputEl"
          v-model="query"
          type="text"
          placeholder="搜索页面、文档，或执行动作…"
          aria-label="命令面板搜索"
        />
        <span class="cp-esc">esc 关闭</span>
      </div>

      <div v-if="results.length" class="cp-list" role="listbox">
        <template v-for="(it, i) in results" :key="it.group + it.label + i">
          <div v-if="i === 0 || results[i - 1].group !== it.group" class="cp-group">{{ it.group }}</div>
          <div
            :ref="(el) => { if (el) rowEls[i] = el }"
            class="cp-row"
            :class="{ on: i === cursor }"
            role="option"
            :aria-selected="i === cursor"
            @mouseenter="cursor = i"
            @click="pick(it)"
          >
            <span class="cp-tag" :class="'g-' + (GROUP_CLASS[it.group] || 'srch')">{{ it.group[0] }}</span>
            <span class="cp-label">{{ it.label }}</span>
            <span class="cp-hint">{{ it.hint }}</span>
            <span v-if="i === cursor" class="cp-enter" aria-hidden="true">↵</span>
          </div>
        </template>
      </div>
      <div v-else class="cp-empty">没有匹配的结果</div>

      <div class="cp-foot">
        <span><b>↑</b> <b>↓</b> 选择</span>
        <span><b>↵</b> 打开</span>
        <span><b>Ctrl/⌘ + K</b> 唤起或收起</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.cp-mask {
  position: fixed; inset: 0; z-index: 3000;
  background: rgba(15, 23, 42, .36);
  backdrop-filter: blur(4px);
  -webkit-backdrop-filter: blur(4px);
  display: flex; align-items: flex-start; justify-content: center;
  padding: 11vh 16px 16px;
  animation: cp-fade .14s ease-out;
}
@keyframes cp-fade {
  from { opacity: 0; }
  to { opacity: 1; }
}
@keyframes cp-pop {
  from { opacity: 0; transform: translateY(-6px) scale(.985); }
  to { opacity: 1; transform: translateY(0) scale(1); }
}
.cp-panel {
  width: min(600px, 100%);
  background: var(--el-bg-color, #fff);
  border: 1px solid var(--kb-line-2, var(--el-border-color, #e5e6eb));
  border-radius: 14px; overflow: hidden;
  box-shadow: 0 18px 48px rgba(15, 23, 42, .16), 0 2px 8px rgba(15, 23, 42, .06);
  animation: cp-pop .16s cubic-bezier(.16, 1, .3, 1);
}
html.dark .cp-panel {
  background: #1b1c26;
  border-color: #2d2e3d;
  box-shadow: 0 20px 52px rgba(0, 0, 0, .5);
}
.cp-input { display: flex; align-items: center; gap: 10px; padding: 13px 16px; border-bottom: 1px solid var(--kb-line, var(--el-border-color-lighter, #eef0f3)); color: var(--el-text-color-placeholder, #909095); }
.cp-input input { flex: 1; min-width: 0; border: 0; outline: 0; background: transparent; font-size: 14.5px; color: var(--el-text-color-primary, #1d2129); }
.cp-input input::placeholder { color: var(--el-text-color-placeholder, #a8a8b3); }
.cp-esc { font-size: 11px; color: var(--el-text-color-secondary, #86909c); background: var(--el-fill-color, #f2f3f5); padding: 2px 7px; border-radius: 5px; white-space: nowrap; }

.cp-list { max-height: 48vh; overflow-y: auto; padding: 6px 8px; }
.cp-group { font-size: 11px; font-weight: 600; letter-spacing: .3px; color: var(--el-text-color-secondary, #86909c); margin: 8px 0 4px 10px; }
.cp-row { position: relative; display: flex; align-items: center; gap: 10px; padding: 8px 10px; border-radius: 9px; cursor: pointer; transition: background-color .12s ease; }
.cp-row.on { background: var(--el-color-primary-light-9, #eef4ff); }
html.dark .cp-row.on { background: rgba(var(--el-color-primary-rgb, 79, 70, 229), .18); }
.cp-tag { flex: none; width: 22px; height: 22px; border-radius: 6px; background: var(--el-fill-color, #f2f3f5); color: var(--el-text-color-secondary, #4e5969); font-size: 11.5px; font-weight: 600; display: flex; align-items: center; justify-content: center; }
.cp-tag.g-page { background: var(--el-color-primary-light-9); color: var(--el-color-primary); }
.cp-tag.g-art  { background: #e0f2fe; color: #0284c7; }
.cp-tag.g-doc  { background: #ecfdf5; color: #059669; }
.cp-tag.g-act  { background: #fef3c7; color: #d97706; }
.cp-tag.g-srch { background: #f3e8ff; color: #7c3aed; }
html.dark .cp-tag.g-page { background: rgba(var(--el-color-primary-rgb, 79, 70, 229), .22); color: var(--el-color-primary-dark-2); }
html.dark .cp-tag.g-art  { background: rgb(2 132 199 / .22); color: #7dd3fc; }
html.dark .cp-tag.g-doc  { background: rgb(5 150 105 / .22); color: #6ee7b7; }
html.dark .cp-tag.g-act  { background: rgb(217 119 6 / .22); color: #fcd34d; }
html.dark .cp-tag.g-srch { background: rgb(124 58 237 / .22); color: #c4b5fd; }
.cp-row.on .cp-tag { background: var(--el-color-primary); color: #fff; }
.cp-label { font-size: 13.5px; font-weight: 500; color: var(--el-text-color-primary, #1d2129); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.cp-hint { flex: 1; min-width: 0; font-size: 11.5px; color: var(--el-text-color-placeholder, #94a3b8); font-family: var(--el-font-family-mono, monospace); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; text-align: right; }
.cp-enter { flex: none; font-size: 11px; color: var(--el-color-primary); background: var(--el-bg-color, #fff); border: 1px solid var(--el-color-primary-light-5); border-radius: 4px; padding: 0 5px; line-height: 16px; }
html.dark .cp-enter { background: rgba(var(--el-color-primary-rgb, 79, 70, 229), .16); border-color: rgba(var(--el-color-primary-rgb, 79, 70, 229), .42); color: var(--el-color-primary-dark-2); }
.cp-empty { padding: 28px; text-align: center; font-size: 13px; color: var(--el-text-color-secondary, #86909c); }
.cp-foot { display: flex; gap: 16px; padding: 9px 16px; border-top: 1px solid var(--kb-line, var(--el-border-color-lighter, #eef0f3)); background: var(--el-fill-color-lighter, #fafbfc); font-size: 11px; color: var(--el-text-color-secondary, #86909c); }
html.dark .cp-foot { background: #161720; border-top-color: #262736; }
.cp-foot b { font-weight: 500; padding: 1px 5px; border-radius: 4px; background: var(--el-fill-color, #eef0f4); border: 1px solid var(--kb-line-2, #e2e8f0); }
html.dark .cp-foot b { background: #262736; border-color: #34354a; }
</style>
