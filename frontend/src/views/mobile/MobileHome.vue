<script setup>
import { toDate } from '../../utils/time'
/**
 * 移动端首页（体验检查建议三精简版）
 *
 * 首屏优先级（390×844 下「最近文档」提前至 ~330px 首屏可见）：
 *   1. 顶部紧凑问候 + 搜索条 & AI 问答直达
 *   2. 合并后的「今日待办 / 复习」单卡（待同步 / 复习卡片 / 学习计划合一，不再叠三张大卡）
 *   3. 单行快捷区：3 个可自定义常用入口 + 「全部工具」抽屉（去掉与顶栏/底栏重复的搜索/AI/我的文档）
 *   4. 「最近文档」横向卡片（首屏核心）
 *   5. 紧凑公告横条 + 精选文章
 *   6. 我的文档库 + 数据概览 + 每日回顾
 */
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../../store/auth'
import { recentShareDocs, listAllShareDocs } from '../../api/docShare'
import { homeOverview, listAnnouncements, listDocs } from '../../api/kb'
import { getStats } from '../../utils/readStats'
import { listQueuedDocs, listCachedDocs } from '../../utils/offlineStore'
import { studyPlanSummary } from '../../api/studyPlan'
import { flashcardSummary } from '../../api/flashcard'
import { initPlanNotifications } from '../../utils/planNotify'
import { resolveDefaultSpaceId, mySpaces } from '../../utils/spaceResolver'
import { resolveUrl } from '../../utils/runtimeBase'
import { pickRecall, addSkip, docKey, daysAgo } from '../../utils/dailyRecall'
import { extractFirstImage } from '../../utils/text'
import { mobileThemeState } from '../../utils/mobileTheme'
import {
  ALL_MOBILE_TOOLS,
  DEFAULT_PINNED_KEYS,
  MAX_PINNED_TOOLS,
  normalizePinnedKeys,
  resolvePinnedTools,
  togglePinnedKey,
} from '../../utils/mobileTools'

const PINNED_TOOLS_KEY = 'kb_m_pinned_tools'
function loadPinnedKeys() {
  try {
    const raw = JSON.parse(localStorage.getItem(PINNED_TOOLS_KEY) || 'null')
    return normalizePinnedKeys(raw)
  } catch { return [...DEFAULT_PINNED_KEYS] }
}

const router = useRouter()
const auth = useAuthStore()

const loading = ref(true)
const recent = ref([])          // [{ spaceId, spaceName, doc }]
const spaces = ref([])
const offlineDocs = ref([])
const fromCache = ref(false)   // 最近文档是否来自本地缓存（离线提示用）
const spaceId = ref(null)
const overview = ref(null)        // 平台概览（/docs/overview）
const announcements = ref([])     // 公告
const picks = ref([])             // 精选文章（公开文章，Web 首页那批）
const brokenCovers = ref(new Set())
function pickCover(pd) {
  if (mobileThemeState.value.showCovers === false || !pd || brokenCovers.value.has(pd.id)) return ''
  return extractFirstImage(pd.content)
}
function onCoverErr(id) {
  const next = new Set(brokenCovers.value)
  next.add(id)
  brokenCovers.value = next
}
const stats = ref(getStats())     // 本机阅读统计
const planDue = ref(0)            // 到复习时间的学习计划数
const cardDue = ref(0)            // 今天到期的复习卡片数

// 可自定义首页 3 个常用入口 + 「全部工具」底部抽屉
const pinnedKeys = ref(loadPinnedKeys())
const pinnedTools = computed(() => resolvePinnedTools(pinnedKeys.value))
const toolsOpen = ref(false)
const editingTools = ref(false)

function savePinnedKeys(keys) {
  pinnedKeys.value = keys
  try { localStorage.setItem(PINNED_TOOLS_KEY, JSON.stringify(keys)) } catch { /* ignore */ }
}

function onToolClick(tool) {
  if (editingTools.value) {
    const res = togglePinnedKey(pinnedKeys.value, tool.key)
    if (res.limitReached) {
      window.__kbMsg?.info(`首页最多固定 ${MAX_PINNED_TOOLS} 个常用入口，请先取消一个`)
      return
    }
    if (res.changed) savePinnedKeys(res.keys)
    return
  }
  toolsOpen.value = false
  router.push(tool.to)
}

function resetPinnedTools() {
  savePinnedKeys([...DEFAULT_PINNED_KEYS])
}

// 合并「待同步 / 复习卡片 / 学习计划」为单卡待办，减少首屏占位
const todayItems = computed(() => {
  const items = []
  if (offlineDocs.value.length) {
    items.push({
      key: 'offline',
      icon: 'Upload',
      tone: 'orange',
      text: `${offlineDocs.value.length} 篇离线待同步`,
      action: () => openDraft(offlineDocs.value[0].localId),
    })
  }
  if (cardDue.value > 0) {
    items.push({
      key: 'cards',
      icon: 'Postcard',
      tone: 'amber',
      text: `${cardDue.value} 张卡片待复习`,
      action: () => router.push('/cards'),
    })
  }
  if (planDue.value > 0) {
    items.push({
      key: 'plans',
      icon: 'Calendar',
      tone: 'green',
      text: `${planDue.value} 个学习计划到期`,
      action: () => router.push('/plans'),
    })
  }
  return items
})

/** 每日回顾：候选池（最久没更新的几篇）+ 当前光标 */
const recall = ref(null)          // { candidates, cursor }
const recallItem = computed(() => {
  const r = recall.value
  return r && r.candidates && r.candidates.length ? r.candidates[r.cursor % r.candidates.length] : null
})
const recallAge = computed(() => daysAgo(recallItem.value?.doc))

/** 数据源是各空间拉回来的全部文档（不是「最近 6 篇」那批，否则挑来挑去都是新的） */
function loadRecall(all) {
  const r = pickRecall(all)
  if (!r) { recall.value = null; return }
  const idx = Math.max(0, r.candidates.findIndex((x) => x === r.item))
  recall.value = { candidates: r.candidates, cursor: idx }
}
function shuffleRecall() {
  if (recall.value && recall.value.candidates.length > 1) recall.value.cursor = (recall.value.cursor + 1) % recall.value.candidates.length
}
function dismissRecall() {
  const it = recallItem.value
  if (!it) return
  addSkip(docKey(it.doc))
  const left = recall.value.candidates.filter((x) => x !== it)
  if (!left.length) { recall.value = null; return }
  recall.value = { candidates: left, cursor: recall.value.cursor % left.length }
}

const greet = computed(() => {
  const h = new Date().getHours()
  if (h < 6) return '夜深了'
  if (h < 11) return '早上好'
  if (h < 14) return '中午好'
  if (h < 18) return '下午好'
  return '晚上好'
})

const name = computed(() => auth.user?.displayName || auth.user?.username || '朋友')

function fmtTime(s) {
  if (!s) return ''
  const d = toDate(s)
  if (Number.isNaN(d.getTime())) return ''
  const diff = Date.now() - d.getTime()
  const m = 60000, hh = 3600000, dd = 86400000
  if (diff < hh) return Math.max(1, Math.floor(diff / m)) + ' 分钟前'
  if (diff < dd) return Math.floor(diff / hh) + ' 小时前'
  if (diff < dd * 7) return Math.floor(diff / dd) + ' 天前'
  return `${d.getMonth() + 1}月${d.getDate()}日`
}

function plain(html) {
  return String(html || '').replace(/<[^>]*>/g, ' ').replace(/&nbsp;/g, ' ').replace(/\s+/g, ' ').trim()
}

/** 快捷工具角标：复习卡片与学习计划动态显示待复习数 */
function badgeOf(q) {
  if (q.to === '/cards' && cardDue.value > 0) return cardDue.value > 99 ? '99+' : cardDue.value
  if (q.to === '/plans' && planDue.value > 0) return planDue.value > 99 ? '99+' : planDue.value
  return ''
}

/** 公告：弹层看全文（移动端没有独立公告页） */
function openAnn(a) {
  if (!a) return
  window.__kbMsgBox?.alert
    ? window.__kbMsgBox.alert(plain(a.content) || '（无正文）', a.title || '公告', { confirmButtonText: '知道了' })
    : window.__kbMsg?.info(a.title || '公告')
}

let homeLoadPending = false
let homeRecallSeq = 0
// ⚠️ 并发守卫必须用**独立的在途标志**，不能用 loading：loading 初值就是 true（首屏骨架屏），
// 拿它判断会把「首次 load」直接吞掉 → 首页永远停在骨架屏（外部审查 batch 引入的回归）。
let loadingNow = false
async function load() {
  if (loadingNow) { homeLoadPending = true; return }
  loadingNow = true
  loading.value = true
  homeOverview().then((r) => { overview.value = r.data }).catch(() => {})
  listAnnouncements().then((r) => { announcements.value = (r.data || []).filter((a) => a.enabled !== false) }).catch(() => {})
  listDocs(0, 3, 'hot').then((r) => { picks.value = r.data?.content || [] }).catch(() => {})
  stats.value = getStats()
  studyPlanSummary().then((r) => { planDue.value = r.data?.due || 0 }).catch(() => {})
  flashcardSummary().then((r) => { cardDue.value = r.data?.due || 0 }).catch(() => {})
  try {
    // 跨空间最近文档走专用接口 /doc-shares/docs/recent（1 次请求覆盖全部可读空间，体验检查 #6）
    const [list, q, recentRows] = await Promise.all([
      mySpaces(true).catch(() => []),
      listQueuedDocs().catch(() => []),
      recentShareDocs(6).then((r) => (Array.isArray(r.data) ? r.data : [])).catch(() => null),
    ])
    spaces.value = list
    offlineDocs.value = q
    spaceId.value = await resolveDefaultSpaceId().catch(() => null)

    if (Array.isArray(recentRows) && recentRows.length) {
      recent.value = recentRows.map((d) => ({
        spaceId: d.shareId,
        spaceName: d.spaceName || '文档空间',
        doc: d,
      }))
      fromCache.value = false
    } else {
      const cached = await listCachedDocs().catch(() => [])
      recent.value = cached.slice(0, 6).map((c) => ({
        spaceId: c.spaceId, spaceName: c.spaceName || '离线缓存',
        doc: { id: c.docId, title: c.title, updatedAt: c.cachedAt }
      }))
      fromCache.value = recent.value.length > 0
    }

    // 每日回顾：异步拉取全空间轻量元数据（无正文），既覆盖全部空间又不阻塞首屏渲染
    const seq = ++homeRecallSeq
    listAllShareDocs(false)
      .then((r) => {
        if (seq !== homeRecallSeq) return
        const all = (Array.isArray(r.data) ? r.data : []).map((d) => ({
          spaceId: d.shareId,
          spaceName: d.spaceName || '文档空间',
          doc: d,
        }))
        loadRecall(all)
      })
      .catch(() => {})
  } finally {
    loadingNow = false
    loading.value = false
    if (homeLoadPending) { homeLoadPending = false; load() }
  }
}

function openDoc(item) {
  router.push(`/doc/${item.spaceId}/${item.doc.id}`)
}
function openSpace(id) { router.push(`/space/${id}`) }
function openDraft(localId) { router.push(`/draft/${localId}`) }

function onBackOnline() { load() }
onMounted(() => {
  load()
  initPlanNotifications()
  window.addEventListener('online', onBackOnline)
})
onUnmounted(() => window.removeEventListener('online', onBackOnline))
</script>

<template>
  <div class="home">
    <!-- 1. 紧凑问候 + 搜索 & AI 直达 -->
    <header class="hero">
      <div class="hero-top">
        <div class="hero-txt">
          <div class="hero-greet">{{ greet }}，{{ name }}</div>
        </div>
        <button class="hero-avatar" type="button" @click="router.push('/profile')">
          <img v-if="auth.user?.avatar" :src="resolveUrl(auth.user.avatar)" alt="" />
          <span v-else>{{ name.charAt(0) }}</span>
        </button>
      </div>

      <div class="hero-search">
        <button class="searchbar" type="button" @click="router.push('/search')">
          <el-icon><Search /></el-icon>
          <span>搜索文档、标签、正文</span>
        </button>
        <button class="ai-btn" type="button" title="AI 问答" @click="router.push('/ai')">
          <el-icon :size="19"><MagicStick /></el-icon>
        </button>
      </div>
    </header>

    <!-- 2. 今日待办 / 复习单卡（待同步、待复习卡片、到期计划合为一张紧凑卡片） -->
    <div v-if="todayItems.length" class="body">
      <div class="today-card">
        <button v-for="it in todayItems" :key="it.key" class="today-row" :class="it.tone" type="button" @click="it.action()">
          <span class="tr-ico"><el-icon :size="15"><component :is="it.icon" /></el-icon></span>
          <span class="tr-txt">{{ it.text }}</span>
          <el-icon class="tr-arrow" :size="14"><Right /></el-icon>
        </button>
      </div>
    </div>

    <!-- 3. 精简单行快捷入口：3 个可自定义常用入口 + 「全部工具」 -->
    <div class="body">
      <div class="quicks">
        <button v-for="q in pinnedTools" :key="q.key" class="quick" type="button" @click="router.push(q.to)">
          <span class="q-ico" :class="q.color"><el-icon :size="21"><component :is="q.icon" /></el-icon></span>
          <span class="q-txt">{{ q.label }}</span>
          <i v-if="badgeOf(q)" class="q-badge">{{ badgeOf(q) }}</i>
        </button>
        <button class="quick" type="button" @click="editingTools = false; toolsOpen = true">
          <span class="q-ico gray"><el-icon :size="21"><Grid /></el-icon></span>
          <span class="q-txt">全部工具</span>
        </button>
      </div>
    </div>

    <!-- 4. 最近文档：首屏直接可见，继续上次的阅读 -->
    <div v-if="loading" class="body">
      <div class="m-sec-title">最近文档</div>
      <div class="hscroll">
        <div v-for="i in 3" :key="i" class="hcard"><div class="m-skel" style="height:100%"></div></div>
      </div>
    </div>

    <div v-else-if="recent.length" class="body flush-l">
      <div class="m-sec-title pad">最近文档
        <span v-if="fromCache" class="cache-tag">离线缓存</span>
        <button class="more" @click="router.push('/docs')">全部</button></div>
      <div class="hscroll pad">
        <button v-for="(it, i) in recent" :key="i" class="hcard" type="button" @click="openDoc(it)">
          <span class="hc-tag">{{ it.spaceName }}</span>
          <span class="hc-title">{{ it.doc.title || '未命名文档' }}</span>
          <span class="hc-time">{{ fmtTime(it.doc.updatedAt || it.doc.createdAt) }}</span>
        </button>
      </div>
    </div>

    <!-- 5. 紧凑单行公告 -->
    <div v-if="announcements.length" class="body">
      <button class="ann" type="button" @click="openAnn(announcements[0])">
        <span class="ann-ico"><el-icon :size="15"><Bell /></el-icon></span>
        <span class="ann-t">{{ announcements[0].title || '公告' }}</span>
        <span class="ann-c">{{ plain(announcements[0].content) }}</span>
        <el-icon class="ann-arrow" :size="14"><Right /></el-icon>
      </button>
    </div>

    <!-- 6. 精选文章（公开文章，紧随最近文档） -->
    <div v-if="picks.length" class="body">
      <div class="m-sec-title">
        精选文章
        <button class="more" @click="router.push('/discover')">发现更多</button>
      </div>
      <div class="m-card">
        <button v-for="pd in picks" :key="pd.id" class="m-row pick-row" :class="{ 'has-cover': !!pickCover(pd) }" type="button" @click="router.push('/post/' + pd.id)">
          <span v-if="!pickCover(pd)" class="m-ico blue"><el-icon><Document /></el-icon></span>
          <span class="m-row-body">
            <span class="m-row-title" :class="{ 'pick-title-2': !!pickCover(pd) }">{{ pd.title || '未命名文档' }}</span>
            <span class="m-row-desc">{{ pd.ownerName || '匿名' }} · {{ pd.views || 0 }} 次浏览 · {{ pd.likes || 0 }} 赞</span>
          </span>
          <span v-if="pickCover(pd)" class="pick-cover">
            <img :src="resolveUrl(pickCover(pd))" alt="" loading="lazy" @error="onCoverErr(pd.id)" />
          </span>
          <el-icon class="m-row-extra"><Right /></el-icon>
        </button>
      </div>
    </div>

    <!-- 7. 我的文档库 -->
    <div class="body">
      <div class="m-sec-title">
        我的文档库
        <button class="more" @click="router.push('/docs')">全部</button>
      </div>
      <div v-if="loading" class="m-card">
        <div v-for="i in 3" :key="i" style="padding:14px">
          <div class="m-skel" style="height:18px;width:60%"></div>
          <div class="m-skel" style="height:1px;margin-top:12px"></div>
        </div>
      </div>
      <div v-else-if="spaces.length" class="m-card">
        <button v-for="s in spaces.slice(0, 5)" :key="s.id" class="m-row" type="button" @click="openSpace(s.id)">
          <span class="m-ico" :class="s.type === 'PERSONAL' ? '' : 'blue'">
            <el-icon><component :is="s.type === 'PERSONAL' ? 'User' : 'DocumentCopy'" /></el-icon>
          </span>
          <span class="m-row-body">
            <span class="m-row-title">{{ s.name }}</span>
            <span class="m-row-desc">
              {{ s.type === 'PERSONAL' ? '个人空间' : '团队空间' }}{{ s.memberCount ? ' · ' + s.memberCount + ' 人' : '' }}
            </span>
          </span>
          <el-icon class="m-row-extra"><Right /></el-icon>
        </button>
      </div>
      <div v-else class="m-card">
        <div class="m-empty">
          <span class="ico"><el-icon :size="30"><FolderOpened /></el-icon></span>
          <div>还没有文档空间</div>
          <button class="m-btn sm" style="margin-top:4px" @click="router.push('/capture')">拍照建第一篇</button>
        </div>
      </div>
    </div>

    <!-- 8. 数据统计 & 每日回顾（后置，不抢首屏空间） -->
    <div class="body">
      <div class="m-sec-title">数据与回顾</div>
      <button class="ovw" type="button" @click="router.push('/stats')">
        <span class="ovw-item"><span class="ovw-num">{{ overview?.totalDocs ?? '—' }}</span><span class="ovw-lbl">文档</span></span>
        <i></i>
        <span class="ovw-item"><span class="ovw-num">{{ overview?.weekNew ?? '—' }}</span><span class="ovw-lbl">本周新增</span></span>
        <i></i>
        <span class="ovw-item"><span class="ovw-num">{{ stats.streak }}</span><span class="ovw-lbl">连续天数</span></span>
        <i></i>
        <span class="ovw-item"><span class="ovw-num">{{ stats.weekRead }}</span><span class="ovw-lbl">本周阅读</span></span>
      </button>
    </div>

    <div v-if="!loading && recallItem" class="body" style="margin-top:10px">
      <div class="m-card recall">
        <div class="rc-head">
          <span class="rc-meta">
            <span class="rc-space">{{ recallItem.spaceName || '文档空间' }}</span>
            <span class="rc-dot">·</span>
            <span class="rc-age">{{ recallAge }}没更新</span>
          </span>
          <button class="rc-shuffle" type="button" @click="shuffleRecall">换一篇</button>
        </div>
        <div class="rc-title">{{ recallItem.doc.title || '未命名文档' }}</div>
        <div class="rc-tip">翻一翻？它已经躺了 {{ recallAge }}了</div>
        <div class="rc-acts">
          <button class="rc-btn primary" type="button" @click="openDoc(recallItem)">打开这篇</button>
          <button class="rc-btn" type="button" @click="dismissRecall">不再推荐</button>
        </div>
      </div>
    </div>

    <div class="foot-space"></div>

    <!-- 「全部工具」底部抽屉：展示全部 12 项工具，支持自定义固定 3 项到首页 -->
    <div v-if="toolsOpen" class="tools-mask" @click.self="toolsOpen = false">
      <div class="tools-sheet">
        <div class="ts-head">
          <span class="ts-title">{{ editingTools ? `自定义常用（${pinnedKeys.length}/${MAX_PINNED_TOOLS}）` : '全部工具' }}</span>
          <div class="ts-acts">
            <button v-if="editingTools" type="button" class="ts-link" @click="resetPinnedTools">恢复默认</button>
            <button type="button" class="ts-link primary" @click="editingTools = !editingTools">
              {{ editingTools ? '完成' : '自定义常用' }}
            </button>
            <button type="button" class="ts-close" aria-label="关闭" @click="toolsOpen = false">
              <el-icon :size="18"><Close /></el-icon>
            </button>
          </div>
        </div>
        <div v-if="editingTools" class="ts-tip">点击下方工具增减首页快捷入口（最多固定 {{ MAX_PINNED_TOOLS }} 个）</div>
        <div class="ts-grid">
          <button v-for="t in ALL_MOBILE_TOOLS" :key="t.key" type="button"
                  class="quick ts-item" :class="{ pinned: editingTools && pinnedKeys.includes(t.key) }"
                  @click="onToolClick(t)">
            <span class="q-ico" :class="t.color"><el-icon :size="21"><component :is="t.icon" /></el-icon></span>
            <span class="q-txt">{{ t.label }}</span>
            <i v-if="!editingTools && badgeOf(t)" class="q-badge">{{ badgeOf(t) }}</i>
            <span v-if="editingTools && pinnedKeys.includes(t.key)" class="ts-check">
              <el-icon :size="11"><Check /></el-icon>
            </span>
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.home { min-height: 100%; padding-bottom: 8px; }
.body { padding: 0 16px; }
.body.flush-l { padding-left: 0; padding-right: 0; }
.hscroll.pad, .m-sec-title.pad { padding-left: 16px; padding-right: 16px; }

/* ---------- 顶部紧凑问候区 ---------- */
.hero {
  padding: calc(env(safe-area-inset-top) + 12px) 16px 14px;
  background: var(--m-primary);
  border-radius: 0 0 22px 22px;
  color: #fff;
}
html.dark .hero { background: var(--m-primary-deep); }
.hero-top { display: flex; align-items: center; gap: 10px; }
.hero-txt { flex: 1 1 auto; min-width: 0; }
.hero-greet { font-size: 18px; font-weight: 700; letter-spacing: -.2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.hero-avatar {
  flex: none; width: 38px; height: 38px; border-radius: 50%;
  border: 2px solid rgba(255, 255, 255, .5); background: rgba(255, 255, 255, .2);
  color: #fff; font-size: 16px; font-weight: 600;
  display: inline-flex; align-items: center; justify-content: center;
  overflow: hidden; cursor: pointer; padding: 0;
}
.hero-avatar img { width: 100%; height: 100%; object-fit: cover; }

.hero-search { margin-top: 10px; display: flex; align-items: center; gap: 8px; }
.searchbar {
  flex: 1 1 auto; min-width: 0; height: 40px;
  border: none; border-radius: 12px;
  background: rgba(255, 255, 255, .2);
  color: rgba(255, 255, 255, .9);
  display: flex; align-items: center; gap: 8px;
  padding: 0 13px; font-size: 14px; cursor: pointer;
  backdrop-filter: blur(6px);
}
.searchbar:active { background: rgba(255, 255, 255, .28); }
.ai-btn {
  flex: none; width: 40px; height: 40px; padding: 0;
  border: none; border-radius: 12px;
  background: rgba(255, 255, 255, .2);
  color: #fff;
  display: inline-flex; align-items: center; justify-content: center;
  cursor: pointer; backdrop-filter: blur(6px);
}
.ai-btn:active { background: rgba(255, 255, 255, .34); }

/* ---------- 今日待办合并单卡 ---------- */
.today-card {
  margin-top: 10px; border-radius: var(--m-radius); overflow: hidden;
  background: var(--m-card); box-shadow: var(--m-shadow);
  border: 1px solid var(--m-border);
}
.today-row {
  width: 100%; border: none; background: transparent; padding: 10px 12px;
  display: flex; align-items: center; gap: 9px; text-align: left; cursor: pointer;
  color: var(--m-text); font-size: 13.5px; font-weight: 500;
}
.today-row + .today-row { border-top: 1px solid var(--m-border); }
.today-row:active { background: var(--m-card-2); }
.tr-ico {
  width: 26px; height: 26px; border-radius: 8px; flex: none;
  display: inline-flex; align-items: center; justify-content: center;
}
.today-row.orange .tr-ico { background: #fff7ed; color: #ea580c; }
.today-row.amber .tr-ico { background: #fefce8; color: #d97706; }
.today-row.green .tr-ico { background: #ecfdf5; color: #059669; }
html.dark .today-row.orange .tr-ico { background: #3b2411; color: #fb923c; }
html.dark .today-row.amber .tr-ico { background: #35290d; color: #fbbf24; }
html.dark .today-row.green .tr-ico { background: #0e2e26; color: #34d399; }
.tr-txt { flex: 1 1 auto; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tr-arrow { flex: none; color: var(--m-text-dim); }

/* ---------- 单行四格快捷区 ---------- */
.quicks {
  display: grid; grid-template-columns: repeat(4, 1fr);
  gap: 8px; margin-top: 12px;
}
.quick {
  position: relative; border: none; background: transparent; padding: 0;
  display: flex; flex-direction: column; align-items: center; gap: 6px;
  cursor: pointer;
}
.q-ico {
  width: 46px; height: 46px; border-radius: 14px;
  display: inline-flex; align-items: center; justify-content: center;
  transition: transform .14s;
}
.quick:active .q-ico { transform: scale(.92); }
.q-ico.grad { background: var(--m-primary-soft); color: var(--m-primary); }
.q-ico.blue { background: #eff8ff; color: #1570ef; }
.q-ico.orange { background: #fff7ed; color: #ea580c; }
.q-ico.green { background: #ecfdf5; color: #059669; }
.q-ico.cyan { background: #ecfeff; color: #0891b2; }
.q-ico.gray { background: #f2f4f7; color: #667085; }
.q-ico.purple { background: #f4f1ff; color: #7c5cff; }
.q-ico.red { background: #fef2f2; color: #dc2626; }
html.dark .q-ico.blue { background: #12253d; color: #60a5fa; }
html.dark .q-ico.orange { background: #3a2411; color: #fb923c; }
html.dark .q-ico.green { background: #0e2e26; color: #34d399; }
html.dark .q-ico.cyan { background: #0e2e33; color: #67e8f9; }
html.dark .q-ico.gray { background: #24262b; color: #98a2b3; }
html.dark .q-ico.purple { background: #241f3d; color: #a78bfa; }
html.dark .q-ico.red { background: #3a1c1c; color: #f87171; }
.q-txt { font-size: 11.5px; color: var(--m-text-sub); line-height: 1.2; }
.q-badge {
  position: absolute; top: -4px; right: 50%; margin-right: -27px;
  min-width: 16px; height: 16px; padding: 0 4px; border-radius: 8px;
  background: #ef4444; color: #fff; font-size: 10px; font-style: normal;
  display: inline-flex; align-items: center; justify-content: center; font-weight: 600;
}

/* ---------- 紧凑单行公告 ---------- */
.ann {
  width: 100%; margin-top: 10px; padding: 9px 12px;
  border: none; border-radius: 12px;
  background: var(--m-primary-soft); color: var(--m-text);
  display: flex; align-items: center; gap: 8px; text-align: left; cursor: pointer;
}
.ann-ico { flex: none; color: var(--m-primary); display: inline-flex; }
.ann-t { flex: none; max-width: 45%; font-size: 13px; font-weight: 600; color: var(--m-text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ann-c { flex: 1 1 auto; min-width: 0; font-size: 12px; color: var(--m-text-sub); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ann-arrow { flex: none; color: var(--m-text-dim); }

/* ---------- 横向卡片（最近文档） ---------- */
.hscroll {
  display: flex; gap: 10px; overflow-x: auto; padding-bottom: 4px;
  scroll-snap-type: x proximity;
}
.hcard {
  flex: none; width: 168px; height: 104px;
  border: none; border-radius: var(--m-radius);
  background: var(--m-card); box-shadow: var(--m-shadow);
  padding: 13px; text-align: left; cursor: pointer;
  display: flex; flex-direction: column; gap: 4px;
  scroll-snap-align: start;
  overflow: hidden;
}
.hcard:active { transform: scale(.98); }
.hc-tag {
  font-size: 10.5px; font-weight: 600; color: var(--m-primary);
  background: var(--m-primary-soft); border-radius: 6px;
  padding: 1px 6px; align-self: flex-start;
  max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.hc-title {
  font-size: 14px; font-weight: 600; color: var(--m-text); line-height: 1.35;
  display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden;
  flex: 1 1 auto;
}
.hc-time { font-size: 11.5px; color: var(--m-text-dim); }

/* ---------- 数据概览 ---------- */
.ovw {
  width: 100%; padding: 13px 6px;
  border: none; border-radius: var(--m-radius); background: var(--m-card);
  box-shadow: var(--m-shadow); cursor: pointer;
  display: flex; align-items: center; justify-content: space-around;
}
.ovw:active { background: var(--m-card-2); }
.ovw-item { flex: 1 1 0; display: flex; flex-direction: column; align-items: center; gap: 2px; }
.ovw-num { font-size: 17px; font-weight: 700; color: var(--m-text); font-variant-numeric: tabular-nums; }
.ovw-lbl { font-size: 11px; color: var(--m-text-dim); }
.ovw i { width: 1px; height: 20px; background: var(--m-border); }

/* ---------- 每日回顾 ---------- */
.rc-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.rc-shuffle {
  border: none; background: transparent; color: var(--m-primary);
  font-size: 12.5px; cursor: pointer; padding: 0;
}

/* 精选文章封面缩略图 */
.pick-row { gap: 12px; }
.pick-row.has-cover :deep(.m-row-extra), .pick-row.has-cover .m-row-extra { display: none; }
.pick-title-2 {
  white-space: normal !important;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  line-height: 1.38;
}
.pick-cover {
  flex: none; width: 80px; height: 58px; border-radius: 9px; overflow: hidden;
  background: var(--m-card-2); border: 1px solid var(--m-border);
}
.pick-cover img { width: 100%; height: 100%; object-fit: cover; object-position: center 22%; display: block; }

/* ---------- 「全部工具」底部抽屉 ---------- */
.tools-mask {
  position: fixed; inset: 0; z-index: 900;
  background: rgba(15, 23, 42, .45);
  display: flex; align-items: flex-end; justify-content: center;
}
.tools-sheet {
  width: 100%; max-width: 520px; max-height: 78vh; overflow-y: auto;
  background: var(--m-card); border-radius: 20px 20px 0 0;
  padding: 14px 16px calc(env(safe-area-inset-bottom) + 20px);
  box-shadow: 0 -10px 30px rgba(15, 23, 42, .2);
}
.ts-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 10px; }
.ts-title { font-size: 15.5px; font-weight: 700; color: var(--m-text); }
.ts-acts { display: flex; align-items: center; gap: 10px; }
.ts-link {
  border: none; background: transparent; font-size: 13px; color: var(--m-text-sub);
  cursor: pointer; padding: 4px 2px;
}
.ts-link.primary { color: var(--m-primary); font-weight: 600; }
.ts-close {
  border: none; background: transparent; color: var(--m-text-dim); cursor: pointer;
  display: inline-flex; align-items: center; padding: 2px;
}
.ts-tip { font-size: 12px; color: var(--m-text-dim); margin: -2px 0 12px; }
.ts-grid {
  display: grid; grid-template-columns: repeat(4, 1fr);
  gap: 14px 8px; padding-top: 4px;
}
.ts-item.pinned .q-ico { box-shadow: 0 0 0 2px var(--m-primary); }
.ts-check {
  position: absolute; top: -3px; right: 50%; margin-right: -25px;
  width: 17px; height: 17px; border-radius: 50%;
  background: var(--m-primary); color: #fff;
  display: inline-flex; align-items: center; justify-content: center;
}

.foot-space { height: 12px; }
</style>
