<script setup>
import { ref, onMounted, computed, watch, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Monitor, DataLine, Collection, Document } from '@element-plus/icons-vue'
import { listDocs, getCategoryTree, allTags, toggleFavorite, myFavoriteIds, toggleLike, myLikeIds, getUserCard, listAnnouncements, homeOverview } from '../api/kb'
import AnnouncementBar from '../components/AnnouncementBar.vue'
import { useAuthStore } from '../store/auth'
import { useUiStore } from '../store/ui'
import { usePrefsStore } from '../store/prefs'
import { fromNow, fmtDateTime, toDate } from '../utils/time'
import { searchQuery } from '../utils/searchQuery'
import { splitTags, cleanSnippetMarkdown, extractFirstImage } from '../utils/text'
import { resolveUrl } from '../utils/runtimeBase'
import { errMsg } from '../utils/errMsg'
import { guardClick, releaseClick } from '../utils/clickGuard'
import { upgradeDocPath } from '../utils/docCode'
import { DEFAULT_HOME_PAGE_SIZE, parseHomeQuery, buildHomeQuery } from '../utils/homeQuery'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const ui = useUiStore()
const prefs = usePrefsStore()
// 与顶栏搜索框共用同一份查询词（N160）
const q = searchQuery
const author = ref('')        // 按作者搜索（首页搜索框未展示作者输入时使用空值）
const category = ref('')
const categoryTree = ref([])
const tag = ref('')           // 当前选中的标签筛选
const tagOptions = ref([])   // 标签云（{tag,count}）
const posts = ref([])        // 当前页（服务端返回的一页）
const results = ref([])      // 搜索结果（本地分页）
const loading = ref(true)
const error = ref('')        // 列表/搜索加载失败提示
const mode = ref('list')     // 'list' = 全部帖子（服务端分页） | 'search' = 搜索结果

const currentPage = ref(1)
const pageSize = ref(DEFAULT_HOME_PAGE_SIZE)
const total = ref(0)
/** 修改时间比发布时间晚一天以上才算「更新过」：同一天的排版修正不值得单独提一句 */
// 与 utils/time 的 fromNow 同口径：取 yyyy-MM-ddTHH:mm:ss 前 19 位按本地时间解析，
// 后端 LocalDateTime 的 6 位小数秒和可能的 Z 后缀都不会影响判断
function parseLocal(iso) {
  const s = String(iso)
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})/.exec(s)
  if (m) return new Date(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +m[6])
  const d = toDate(s)
  return Number.isNaN(d.getTime()) ? null : d
}

function editedAfter(d) {
  if (!d.updatedAt || !d.createdAt) return false
  const u = parseLocal(d.updatedAt)
  const c = parseLocal(d.createdAt)
  if (!u || !c) return false
  return u.getTime() - c.getTime() > 24 * 3600 * 1000
}

const sort = ref('latest')       // 'latest' 最新发布 | 'updated' 最近更新 | 'hot' 最热（浏览量）
const favIds = ref(new Set())    // 我已收藏的文档 id 集合（用于卡片星标填充态）
const likeIds = ref(new Set())   // 我点过赞的文档 id 集合（用于卡片 👍 填充态）

// 列表模式：直接展示服务端返回的当页；搜索模式：本地按页大小切片
const paged = computed(() => {
  if (mode.value === 'search') {
    const start = (currentPage.value - 1) * pageSize.value
    return results.value.slice(start, start + pageSize.value)
  }
  return posts.value
})

// 统计文案：列表模式用服务端总数，搜索模式用结果数。
// 首帧还在拉数据时 total 是 0，直接显示会闪一下「共 0 条」，看起来像没内容。
const totalText = computed(() => {
  if (loading.value) return '正在加载…'
  return mode.value === 'search' ? ('共 ' + total.value + ' 条结果') : ('共 ' + total.value + ' 条')
})

// 去掉 HTML 标签，得到纯文本摘要（避免卡片里出现 <p><strong> 等源码）
const stripHtml = (html) => {
  if (!html) return ''
  // DOMParser 解析进游离文档，不加载任何资源，<img onerror> 不会触发；
  // div.innerHTML 会真实加载 detached 图片触发 onerror（2026-10-13 审查 H9）
  return (new DOMParser().parseFromString(html, 'text/html').body.textContent || '')
    .replace(/\s+/g, ' ').trim()
}
const snippetOf = (c) => {
  // 正文可能是导入或直接保存的 Markdown，剥完 HTML 标签还要清一层标记
  const text = cleanSnippetMarkdown(stripHtml(c))
  return text.length > 90 ? text.slice(0, 90) + '…' : text
}

// 首页排列方式：默认双列卡片（grid），可选单列列表（list）
const isListLayout = computed(() => prefs.state.homeLayout === 'list')

// 列表封面图：受偏好设置 showCovers 控制；失败过的 id 静默降级为无图（不留破图框）
const brokenCovers = ref(new Set())
const coverOf = (d) => {
  if (!prefs.state.showCovers || !d || brokenCovers.value.has(d.id)) return ''
  return extractFirstImage(d.content)
}
const onCoverErr = (id) => {
  const next = new Set(brokenCovers.value)
  next.add(id)
  brokenCovers.value = next
}

const loadCategories = async () => {
  try { categoryTree.value = (await getCategoryTree()).data || [] } catch (e) {}
}

const loadTags = async () => {
  try { tagOptions.value = (await allTags()).data || [] } catch (e) {}
}

// ---- 首页轻量数据概览（文档总数 / 本周新增 / 成员数；管理员附待审核）----
const ov = ref(null)
const loadOverview = async () => {
  try { ov.value = (await homeOverview()).data || null } catch (e) { /* 静默：概览条不阻塞首页 */ }
}

// ---- 标签筛选面板：默认收起不占首屏高度，已选标签在筛选条保持可见 ----
const tagPanelOpen = ref(false)
const showAllTags = ref(false)
const sortedTags = computed(() => [...tagOptions.value].sort((a, b) => (b.count || 0) - (a.count || 0)))
const visibleTags = computed(() => {
  const sorted = sortedTags.value
  if (showAllTags.value || sorted.length <= 10) return sorted
  const top = sorted.slice(0, 10)
  // 当前选中的标签即使在长尾里也保持可见，避免点选后「消失」
  if (tag.value && !top.some(t => t.tag === tag.value)) {
    const sel = sorted.find(t => t.tag === tag.value)
    if (sel) top.push(sel)
  }
  return top
})
// 折起时实际显示的条数以 visibleTags 为准：选中的标签在长尾时会被补进来，
// 用 length-10 会把「更多 N」多算一个
const hiddenTagCount = computed(() => Math.max(0, sortedTags.value.length - visibleTags.value.length))
// 展开后也只放进固定高度滚动区，几百上千个标签都不会把整页撑爆
const displayTags = computed(() => showAllTags.value ? sortedTags.value : visibleTags.value)

// ---- 卡片分类徽章：按分类关键词映射图标与配色（视觉锚点）----
const CAT_RULES = [
  [/linux|运维|服务器|网络|系统|部署|clamav|windows|麒麟|ubuntu|终端|安全|防火墙/i, { icon: Monitor, cls: 'ops' }],
  [/mysql|java|vue|前端|api|rest|代码|python|sql|搜索|设计|脚本|程序|js|html/i, { icon: DataLine, cls: 'dev' }],
  [/制度|规范|方案|报告|演练|复盘|总结|公告|管理|流程|制度/i, { icon: Collection, cls: 'biz' }],
]
const catBadge = (cat) => {
  for (const [re, v] of CAT_RULES) { if (cat && re.test(cat)) return v }
  return { icon: Document, cls: 'def' }
}

// 拆分逗号分隔的标签串为数组（用于卡片/详情展示与点击）

// 点击标签：切换筛选（再点取消），回到列表模式加载
const onTagClick = (t) => {
  tag.value = (tag.value === t) ? '' : t
  mode.value = 'list'
  q.value = ''
  // 不再清空分类：后端 listPublicFiltered 本来就支持 分类+标签+作者 组合下推，
  // 前端这里清空会让用户以为「选了标签，分类就没了」（UI 评审 2026-12-08）
  authorId.value = null
  authorName.value = ''
  currentPage.value = 1
  loadPosts()
}

// 按作者筛选（来自帖子详情「他的全部文章」）
const authorId = ref(null)
const authorName = ref('')
const clearAuthor = () => {
  authorId.value = null
  authorName.value = ''
  mode.value = 'list'
  currentPage.value = 1
  loadPosts()
}

// 服务端分页：只拉当前页，不拉全量（最省资源）
// 请求序号：快速切标签/翻页时，慢的旧请求回来不能覆盖新结果，也不能替新请求关掉 loading
let loadSeq = 0
// ---- 筛选状态与 URL 同步（UI 评审 2026-12-08）----
// 原来筛选只存在内存里：翻到第 3 页点进一篇文章，按浏览器「后退」会全部重置回第 1 页。
// 现在把 标签/分类/作者/页码/排序 都写进 query，后退能原样回来。
let applyingQuery = false
const readQuery = () => {
  const parsed = parseHomeQuery(route.query)
  tag.value = parsed.tag
  category.value = parsed.category
  authorId.value = parsed.authorId
  currentPage.value = parsed.currentPage
  pageSize.value = parsed.pageSize
  sort.value = parsed.sort
}
const writeQuery = () => {
  const { next, same } = buildHomeQuery(route.query, {
    tag: tag.value,
    category: category.value,
    authorId: authorId.value,
    currentPage: currentPage.value,
    pageSize: pageSize.value,
    sort: sort.value,
  })
  if (same) return
  applyingQuery = true
  router.replace({ query: next }).finally(() => { nextTick(() => { applyingQuery = false }) })
}

watch(() => route.query, async () => {
  if (applyingQuery) return          // 自己写的，不要反过来再触发一次加载
  const prevAuthor = authorId.value
  readQuery()
  mode.value = 'list'
  if (!authorId.value) {
    authorName.value = ''
  } else if (authorId.value !== prevAuthor) {
    authorName.value = ''
    const targetAuthor = authorId.value
    getUserCard(targetAuthor)
      .then((r) => {
        if (authorId.value === targetAuthor && r?.data) {
          authorName.value = r.data.displayName || r.data.username || ''
        }
      })
      .catch(() => {})
  }
  loadPosts()
})

/** 清空首页所有筛选并回到第一页 */
const clearFilters = () => {
  tag.value = ''
  category.value = ''
  authorId.value = null
  authorName.value = ''
  mode.value = 'list'
  q.value = ''
  currentPage.value = 1
  loadPosts()
}

const loadPosts = async () => {
  writeQuery()
  const seq = ++loadSeq
  loading.value = true
  error.value = ''
  try {
    const res = await listDocs(currentPage.value - 1, pageSize.value, sort.value, tag.value, category.value, authorId.value || undefined)
    if (seq !== loadSeq) return   // 已有更新的请求发出，这次结果作废
    posts.value = res.data.content || []
    total.value = res.data.totalElements || 0
  } catch (e) {
    if (seq !== loadSeq) return
    error.value = '帖子加载失败，请稍后重试'
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

// 切换分类：进入列表模式，清除关键词与标签，按分类重新加载（解决之前纯分类筛选无效的问题）
const onCategoryChange = () => {
  mode.value = 'list'
  q.value = ''
  // 同上：保留已选标签，两者可以叠加
  authorId.value = null
  authorName.value = ''
  currentPage.value = 1
  loadPosts()
}

const onPageChange = (p) => {
  currentPage.value = p
  if (mode.value === 'list') loadPosts()
}

const onSizeChange = (s) => {
  pageSize.value = s
  currentPage.value = 1
  if (mode.value === 'list') loadPosts()
  else total.value = results.value.length
}

// 空输入点搜索：输入框抖动 + 轻提示，不跳转（避免整页被 /search 替换造成"刷新"观感）
const shakeBox = ref(false)
const onEmptySearch = () => {
  shakeBox.value = false
  requestAnimationFrame(() => { shakeBox.value = true })
  setTimeout(() => { shakeBox.value = false }, 500)
  ElMessage.warning('请输入内容')
}

const doSearch = () => {
  // 空输入不跳转：已选分类或标签时允许直接带筛选跳搜索页（体验检查 #5）
  if (!q.value.trim() && !category.value && !tag.value && !author.value.trim()) { onEmptySearch(); return }
  const query = {}
  if (q.value.trim()) query.q = q.value.trim()
  if (category.value) query.category = category.value
  if (tag.value) query.tags = tag.value
  router.push({ path: '/search', query })
}

const reset = () => {
  mode.value = 'list'
  results.value = []
  currentPage.value = 1
  q.value = ''
  category.value = ''
  tag.value = ''
  loadPosts()
}

const docHref = (id) => upgradeDocPath('/post/' + id) || ('/post/' + id)
const openPost = (id) => router.push('/post/' + id)
const onTitleClick = (e, id) => {
  // 保留 Ctrl/Cmd/Shift/中键 新标签页打开原生行为；普通左键走 SPA 导航且不冒泡到卡片
  if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) {
    e.stopPropagation()
    return
  }
  e.preventDefault()
  e.stopPropagation()
  openPost(id)
}

// 切换排序（列表模式）：重置到第一页并按新排序拉取
const onSortChange = () => {
  currentPage.value = 1
  if (mode.value === 'list') loadPosts()
}

// 登录后拉取我已收藏 / 已点赞的文档 id，用于卡片 ★ 与 👍 填充态
const loadMyMarks = async () => {
  if (!auth.loggedIn) { favIds.value = new Set(); likeIds.value = new Set(); return }
  try { favIds.value = new Set((await myFavoriteIds()).data || []) } catch (e) {}
  try { likeIds.value = new Set((await myLikeIds()).data || []) } catch (e) {}
}

// 同一篇的收藏/点赞请求在途时忽略再次点击：服务端会翻转两次（净无变化），
// 但两个响应先后不定，本地集合与计数就可能和真实状态对不上。
// 光挡在途不够 —— 接口几十毫秒就回来，连点 4 次每次都在上一个响应之后，
// 因此统一走 guardClick 的「在途 + 800ms 时间窗」（N121，列表页连续五场复现）。
// 收藏 / 取消收藏（卡片上，@click.stop 不触发打开详情）
const onToggleFav = async (d) => {
  if (!auth.loggedIn) {
    ElMessage.warning('请先登录')
    router.push('/login')
    return
  }
  if (!guardClick('fav:' + d.id)) return
  try {
    const { data } = await toggleFavorite(d.id)
    const next = new Set(favIds.value)
    if (data.favorited) next.add(d.id); else next.delete(d.id)
    favIds.value = next
    ElMessage({ type: 'success', message: data.favorited ? '已收藏' : '已取消收藏', grouping: true })
  } catch (e) {
    ElMessage.error(errMsg(e, '操作失败'))
  } finally {
    releaseClick('fav:' + d.id)
  }
}

// 点赞 / 取消点赞（卡片上，@click.stop 不触发打开详情），即时刷新该卡片点赞数
const onToggleLike = async (d) => {
  if (!auth.loggedIn) {
    ElMessage.warning('请先登录')
    router.push('/login')
    return
  }
  if (!guardClick('like:' + d.id)) return
  try {
    const { data } = await toggleLike(d.id)
    const next = new Set(likeIds.value)
    if (data.liked) next.add(d.id); else next.delete(d.id)
    likeIds.value = next
    d.likes = data.likes
  } catch (e) {
    ElMessage.error(errMsg(e, '操作失败'))
  } finally {
    releaseClick('like:' + d.id)
  }
}

// 公告（右侧边栏卡片 + 置顶居中弹窗的数据源）；按用户维度持久化已关闭的公告 ID（N195）：
// 刷新页面后已关闭的旧公告保持隐藏，但管理员新发布的公告（新 ID）仍会自动浮现；概览栏可一键恢复显示。
const announcements = ref([])
const annDismissKey = computed(() => 'kb_dismissed_ann_' + (auth.user?.id || auth.user?.username || 'guest'))
function readDismissedAnnIds(key) {
  try {
    const raw = localStorage.getItem(key)
    const arr = raw ? JSON.parse(raw) : []
    return new Set(Array.isArray(arr) ? arr.map((x) => Number(x)).filter((n) => Number.isFinite(n)) : [])
  } catch { return new Set() }
}
const dismissedAnnIds = ref(readDismissedAnnIds(annDismissKey.value))
watch(annDismissKey, (k) => { dismissedAnnIds.value = readDismissedAnnIds(k) })

const visibleAnnouncements = computed(() =>
  announcements.value.filter((a) => !dismissedAnnIds.value.has(Number(a.id)))
)
const hiddenAnnCount = computed(() =>
  Math.max(0, announcements.value.length - visibleAnnouncements.value.length)
)

function saveDismissedAnnIds(setObj) {
  dismissedAnnIds.value = new Set(setObj)
  try { localStorage.setItem(annDismissKey.value, JSON.stringify([...dismissedAnnIds.value])) } catch { /* 忽略 */ }
}
const onAnnClose = () => {
  const next = new Set(dismissedAnnIds.value)
  for (const a of visibleAnnouncements.value) {
    if (a && a.id != null) next.add(Number(a.id))
  }
  saveDismissedAnnIds(next)
  ui.closeAnnCard()
}
const restoreAnnouncements = () => {
  saveDismissedAnnIds(new Set())
  ui.openAnnCard()
}
const loadAnnouncements = async () => {
  try { announcements.value = (await listAnnouncements()).data || [] } catch (e) { /* 静默 */ }
}

onMounted(async () => {
  loadCategories(); loadTags(); loadAnnouncements(); loadOverview()
  readQuery()
  if (authorId.value) {
    try { const c = (await getUserCard(authorId.value)).data; authorName.value = c.displayName || c.username } catch (e) {}
    mode.value = 'list'
  }
  loadPosts(); loadMyMarks()
})
</script>

<template>
  <div class="page">
    <section class="search">
      <!-- 桌面宽屏（>1000px）统一使用顶栏搜索，避免两个相同输入框叠在一起；仅在窄屏顶栏搜索收起时展示本行 -->
      <div class="bar home-search-mobile-only">
        <input v-model="q" class="q" :class="{ shake: shakeBox }" placeholder="搜索知识库…" @keyup.enter="doSearch" />
        <button type="button" class="go" @click="doSearch">搜索</button>
        <button type="button" class="go ghost" v-if="mode === 'search'" @click="reset">查看全部</button>
      </div>
      <div class="filters">
        <el-select v-model="sort" size="default" style="width: 146px" @change="onSortChange">
          <el-option label="最新发布" value="latest" />
          <el-option label="最近更新" value="updated" />
          <el-option label="最热（浏览量）" value="hot" />
          <el-option label="最多评论" value="comments" />
          <el-option label="最多收藏" value="favorites" />
        </el-select>
        <el-tree-select v-model="category" :data="categoryTree" node-key="name"
          :props="{ label: 'name', children: 'children' }"
          placeholder="全部分类" clearable @change="onCategoryChange"
          style="width: 185px" />
        <button v-if="tagOptions.length" type="button" class="tag-filter-btn"
                :class="{ open: tagPanelOpen, active: !!tag }"
                :aria-expanded="tagPanelOpen"
                @click="tagPanelOpen = !tagPanelOpen">
          <span>标签筛选</span>
          <span v-if="!tag" class="tf-cnt">{{ tagOptions.length }}</span>
          <span class="tf-caret">{{ tagPanelOpen ? '▴' : '▾' }}</span>
        </button>
        <!-- 已选标签即使面板收起也保持可见，支持一键清除 -->
        <button v-if="tag" type="button" class="active-tag-pill" title="点击清除标签筛选" @click="onTagClick(tag)">
          <span># {{ tag }}</span>
          <span class="atp-x">×</span>
        </button>
        <span class="hint">{{ totalText }}</span>
        <div class="layout-toggle" role="group" aria-label="文章排列方式">
          <button type="button" class="lt-btn" :class="{ on: prefs.state.homeLayout !== 'list' }"
                  title="双列卡片" @click="prefs.set({ homeLayout: 'grid' })">
            <svg viewBox="0 0 16 16" width="14" height="14" fill="currentColor" aria-hidden="true">
              <rect x="1.5" y="1.5" width="5.5" height="5.5" rx="1.2"/>
              <rect x="9" y="1.5" width="5.5" height="5.5" rx="1.2"/>
              <rect x="1.5" y="9" width="5.5" height="5.5" rx="1.2"/>
              <rect x="9" y="9" width="5.5" height="5.5" rx="1.2"/>
            </svg>
            <span>双列</span>
          </button>
          <button type="button" class="lt-btn" :class="{ on: prefs.state.homeLayout === 'list' }"
                  title="单列列表" @click="prefs.set({ homeLayout: 'list' })">
            <svg viewBox="0 0 16 16" width="14" height="14" fill="currentColor" aria-hidden="true">
              <rect x="1.5" y="2" width="13" height="2.6" rx="1"/>
              <rect x="1.5" y="6.7" width="13" height="2.6" rx="1"/>
              <rect x="1.5" y="11.4" width="13" height="2.6" rx="1"/>
            </svg>
            <span>列表</span>
          </button>
        </div>
      </div>
      <div class="ov-bar" v-if="ov">
        <span class="ov-item"><b>{{ ov.totalDocs }}</b> 篇文档</span>
        <span class="ov-dot"></span>
        <span class="ov-item">本周新增 <b>{{ ov.weekNew }}</b></span>
        <span class="ov-dot"></span>
        <span class="ov-item"><b>{{ ov.members }}</b> 位成员</span>
        <template v-if="ov.pendingReview != null">
          <span class="ov-dot"></span>
          <a class="ov-item warn ov-link" :href="'/admin/review'" @click.prevent="$router.push('/admin/review')">待审核 <b>{{ ov.pendingReview }}</b></a>
        </template>
        <template v-if="hiddenAnnCount > 0">
          <span class="ov-dot"></span>
          <button type="button" class="ov-ann-restore" @click="restoreAnnouncements">显示公告({{ hiddenAnnCount }})</button>
        </template>
      </div>
      <div class="tagcloud" v-if="tagPanelOpen && tagOptions.length">
        <span class="chipwrap" :class="{ expanded: showAllTags }">
          <button type="button" v-for="t in displayTags" :key="t.tag"
                  class="chip" :class="{ on: tag === t.tag }"
                  @click="onTagClick(t.tag)">{{ t.tag }}<i v-if="t.count">·{{ t.count }}</i></button>
        </span>
        <button v-if="hiddenTagCount > 0 || showAllTags" type="button"
                class="chip more" @click="showAllTags = !showAllTags">
          {{ showAllTags ? '收起' : '更多 ' + hiddenTagCount }}
        </button>
      </div>
      <div class="author-banner" v-if="authorId">
        <span>作者：<b>{{ authorName || ('#' + authorId) }}</b> 的全部文章</span>
        <button type="button" class="clear" @click="clearAuthor">×</button>
      </div>
    </section>

    <!-- 公告：改为单行紧凑横条，不再占右侧 280px 整列空白（置顶公告弹窗保留） -->
    <AnnouncementBar v-if="visibleAnnouncements.length" :items="visibleAnnouncements" @close="onAnnClose" />

    <div class="content">
    <section class="list">
      <!-- 骨架屏：原来一行「加载中…」，列表出来后页面会大幅跳动 -->
      <ul v-if="loading" class="grid skeleton-grid" :class="prefs.state.homeLayout === 'list' ? 'layout-list' : 'layout-grid'">
        <li v-for="n in 4" :key="'sk' + n" class="card sk-card">
          <div class="sk sk-title"></div>
          <div class="sk sk-line"></div>
          <div class="sk sk-line short"></div>
          <div class="sk sk-foot"></div>
        </li>
      </ul>
      <div v-else-if="error" class="state err">
        {{ error }}
        <button type="button" class="retry" @click="loadPosts">重试</button>
      </div>
      <ul class="grid" :class="prefs.state.homeLayout === 'list' ? 'layout-list' : 'layout-grid'" v-else-if="paged.length">
        <li v-for="d in paged" :key="d.id" class="card" @click="openPost(d.id)">
          <div class="card-body">
            <div class="card-main">
              <!-- 第一层：分类图标 + 标题链接 + 徽标/收藏 -->
              <div class="row">
                <span class="cat-badge" :class="'b-' + catBadge(d.category).cls" :title="d.category">
                  <el-icon><component :is="catBadge(d.category).icon" /></el-icon>
                </span>
                <a class="title title-link" :href="docHref(d.id)" @click="onTitleClick($event, d.id)">{{ d.title }}</a>
                <span class="side">
                  <span class="top" v-if="d.pinned" title="置顶">置顶</span>
                  <span class="hot" v-if="d.hot" title="热帖">HOT</span>
                  <button type="button" class="fav" :class="{ on: favIds.has(d.id) }"
                          :title="favIds.has(d.id) ? '取消收藏' : '收藏'"
                          @click.stop="onToggleFav(d)">{{ favIds.has(d.id) ? '★' : '☆' }}</button>
                  <span class="score" v-if="d.score != null">相关度 {{ Number(d.score).toFixed(2) }}</span>
                </span>
              </div>
              <!-- 第二层：正文摘要 + 可选右侧缩略图 -->
              <div class="card-excerpt-row">
                <p class="snippet">{{ d.snippet || snippetOf(d.content) }}</p>
                <div v-if="coverOf(d) && !isListLayout" class="card-cover card-cover-inline">
                  <!-- App 内置资源模式下相对路径会被当成本地文件 → 与 PostDetail 一致过 resolveUrl -->
                  <img :src="resolveUrl(coverOf(d))" :alt="d.title" loading="lazy" @error="onCoverErr(d.id)" />
                </div>
              </div>
              <!-- 第三层：底部信息栏（左：作者/时间/分类标签；右：阅读与点赞） -->
              <div class="card-foot">
                <div class="foot-left">
                  <span class="author" v-if="d.ownerName">
                    <svg class="ic-svg" viewBox="0 0 24 24" width="13" height="13" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/></svg>{{ d.ownerName }}
                  </span>
                  <span class="time" v-if="d.createdAt || d.updatedAt" :title="'发布于 ' + fmtDateTime(d.createdAt || d.updatedAt)">{{ fromNow(d.createdAt || d.updatedAt) }}</span>
                  <span class="time upd" v-if="editedAfter(d)" :title="'最后修改：' + fmtDateTime(d.updatedAt)">· 更新于 {{ fromNow(d.updatedAt) }}</span>
                  <span class="tag" v-if="d.category">{{ d.category }}</span>
                  <span class="tag grey" v-for="t in splitTags(d.tags).slice(0, 3)" :key="t" @click.stop="onTagClick(t)">{{ t }}</span>
                </div>
                <div class="foot-stats">
                  <span class="stat"><svg class="ic-svg" viewBox="0 0 24 24" width="13" height="13" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z"/><circle cx="12" cy="12" r="3"/></svg>{{ d.views || 0 }}</span>
                  <button type="button" class="stat like" :class="{ on: likeIds.has(d.id) }"
                          :title="likeIds.has(d.id) ? '取消点赞' : '点赞'"
                          @click.stop="onToggleLike(d)"><svg class="ic-svg" viewBox="0 0 24 24" width="13" height="13" fill="currentColor"><path d="M2 21h2V9H2v12zm20-10.09c0-.58-.47-1.05-1.05-1.05H13.8l.94-4.57.03-.32c0-.41-.17-.79-.44-1.06L13.3 1.3 6.72 7.9A1.98 1.98 0 0 0 5.3 9.3v10c0 1.1.9 2 2 2h9c.83 0 1.54-.5 1.84-1.22l3.02-7.05c.09-.23.14-.47.14-.73v-1.91z"/></svg>{{ d.likes || 0 }}</button>
                </div>
              </div>
            </div>
            <div v-if="coverOf(d) && isListLayout" class="card-cover card-cover-side">
              <!-- App 内置资源模式下相对路径会被当成本地文件 → 与 PostDetail 一致过 resolveUrl -->
              <img :src="resolveUrl(coverOf(d))" :alt="d.title" loading="lazy" @error="onCoverErr(d.id)" />
            </div>
          </div>
        </li>
      </ul>
      <div v-else class="empty-state">
        <svg class="es-ico" viewBox="0 0 96 72" width="96" height="72" aria-hidden="true">
          <rect x="20" y="8" width="52" height="60" rx="7" fill="#eef2ff" stroke="#c7d2fe" stroke-width="2"/>
          <path d="M30 24h32M30 34h32M30 44h20" stroke="#a5b4fc" stroke-width="3" stroke-linecap="round"/>
          <circle cx="70" cy="54" r="13" fill="#4f46e5"/>
          <path d="M70 48v12M64 54h12" class="es-plus" stroke="#fff" stroke-width="3" stroke-linecap="round"/>
        </svg>
        <template v-if="tag || category || authorId">
          <p class="es-title">没有符合条件的文档</p>
          <p class="es-sub">换个关键词，或者清空筛选看看全部</p>
          <el-button size="small" @click="clearFilters">清空筛选</el-button>
        </template>
        <template v-else>
          <p class="es-title">还没有文档</p>
          <p class="es-sub">写下第一篇，把知识沉淀下来</p>
          <el-button type="primary" size="small" @click="router.push('/write')">写第一篇文章</el-button>
        </template>
      </div>

      <el-pagination v-if="!loading && total > 0"
        class="pager" background
        layout="prev, pager, next, sizes, total"
        :total="total" :page-size="pageSize" :page-sizes="[6, 16, 30, 60]"
        :current-page="currentPage"
        @current-change="onPageChange" @size-change="onSizeChange" />
    </section>
    </div>
  </div>
</template>

<style scoped>
.page { max-width: 1280px; margin: 0 auto; padding: 18px 24px 24px; color: #0f172a; box-sizing: border-box; width: 100%; }
/* 主内容区：用 container-type 按实际内容宽决定单列/双列（修 1080px 窗口拥挤，体验检查建议二） */
.content { display: flex; gap: 20px; align-items: flex-start; margin-top: 6px; }
.list { flex: 1; min-width: 0; container-type: inline-size; container-name: home-list; }
.ov-ann-restore {
  border: none; background: transparent; padding: 0; cursor: pointer;
  font-size: inherit; color: #64748b; transition: color .15s;
}
.ov-ann-restore:hover { color: var(--el-color-primary); text-decoration: underline; }
.search .bar { display: flex; gap: 8px; }
/* 宽屏（>1000px）已由顶栏统一搜索承接，隐藏首页重复搜索框 */
.home-search-mobile-only { display: none; margin-bottom: 10px; }
@media (max-width: 1000px) {
  .home-search-mobile-only { display: flex; }
}
.tag-filter-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 32px; padding: 0 11px;
  border-radius: 8px; border: 1px solid #dce1ec; background: #fff; color: #475569;
  font-size: 13px; font-family: inherit; cursor: pointer; transition: border-color .15s, color .15s, background-color .15s;
}
.tag-filter-btn:hover, .tag-filter-btn.open { border-color: var(--el-color-primary); color: var(--el-color-primary); }
.tag-filter-btn.active { background: var(--el-color-primary-light-9); border-color: var(--el-color-primary-light-5); color: var(--el-color-primary); font-weight: 500; }
.tf-cnt { font-size: 11.5px; color: #94a3b8; }
.tf-caret { font-size: 11px; opacity: .75; }
.active-tag-pill {
  display: inline-flex; align-items: center; gap: 5px; height: 28px; padding: 0 10px;
  border-radius: 999px; border: none; background: var(--el-color-primary); color: #fff;
  font-size: 12.5px; font-family: inherit; cursor: pointer; transition: filter .15s;
}
.active-tag-pill:hover { filter: brightness(1.07); }
.atp-x { font-size: 14px; line-height: 1; opacity: .85; }
html.dark .tag-filter-btn { background: #1c1d27; border-color: #2f3240; color: #cbd5e1; }
html.dark .tag-filter-btn:hover, html.dark .tag-filter-btn.open { border-color: var(--el-color-primary); color: #a5b4fc; }
html.dark .tag-filter-btn.active { background: rgba(79, 70, 229, .22); border-color: rgba(129, 140, 248, .45); color: #c7d2fe; }
.q { flex: 1; min-width: 0; padding: 12px 14px; font-size: 15px; border: 1px solid #cbd5e1; border-radius: 10px; outline: none; }
.q:focus { border-color: var(--el-color-primary); }
.q.shake { border-color: #ef4444; animation: kb-shake .45s; }
@keyframes kb-shake {
  0%, 100% { transform: translateX(0); }
  20% { transform: translateX(-7px); }
  40% { transform: translateX(7px); }
  60% { transform: translateX(-5px); }
  80% { transform: translateX(5px); }
}
.go { flex: none; white-space: nowrap; padding: 12px 18px; border: none; border-radius: 10px; background: var(--el-color-primary); color: #fff; font-size: 15px; cursor: pointer; }
.go.ghost { background: #e2e8f0; color: #334155; }
.filters { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; margin: 2px 0 8px; }
.layout-toggle { margin-left: auto; display: inline-flex; align-items: center; padding: 2px; border-radius: 9px; background: #f1f5f9; border: 1px solid #e2e8f0; gap: 2px; }
.lt-btn { display: inline-flex; align-items: center; gap: 4px; height: 28px; padding: 0 9px; border: none; border-radius: 7px; background: transparent; color: #64748b; font-size: 12.5px; font-family: inherit; cursor: pointer; transition: background-color .15s, color .15s, box-shadow .15s; }
.lt-btn:hover:not(.on) { color: #334155; }
.lt-btn.on { background: #fff; color: var(--el-color-primary); font-weight: 600; box-shadow: 0 1px 3px rgba(15, 23, 42, .08); }
html.dark .layout-toggle { background: #1c1d27; border-color: #2c2d3a; }
html.dark .lt-btn { color: #8b90a0; }
html.dark .lt-btn:hover:not(.on) { color: #d5d8e2; }
html.dark .lt-btn.on { background: #292a38; color: var(--el-color-primary-dark-2); box-shadow: 0 1px 3px rgba(0, 0, 0, .35); }
.tagcloud { display: flex; flex-wrap: nowrap; align-items: flex-start; gap: 8px; margin: 8px 0 4px; padding: 10px 12px; border-radius: 10px; background: #f8fafc; border: 1px solid #e2e8f0; }
html.dark .tagcloud { background: #191a24; border-color: #2c2d3a; }
.tagcloud .lbl { color: #94a3b8; font-size: 13px; flex-shrink: 0; line-height: 26px; }
.tagcloud .chipwrap { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; flex: 1; min-width: 0; }
.tagcloud .chipwrap.expanded { max-height: 172px; overflow-y: auto; padding: 2px 6px 2px 0; }
.tagcloud .chip.more { border: 1px dashed #cbd5e1; background: transparent; color: #94a3b8; flex-shrink: 0; }
.tagcloud .chip.more:hover { color: var(--el-color-primary); border-color: var(--el-color-primary-light-5); }
/* 轻量数据概览条 */
.ov-bar { display: flex; align-items: center; gap: 10px; margin: 10px 0 2px; font-size: 13px; color: #64748b; }
.ov-bar b { color: #334155; font-weight: 600; font-variant-numeric: tabular-nums; }
.ov-item.warn b { color: #dc2626; }
.ov-dot { width: 3px; height: 3px; border-radius: 50%; background: #cbd5e1; }
html.dark .ov-bar { color: #7b8190; }
html.dark .ov-bar b { color: #e7e7ee; }
html.dark .ov-item.warn b { color: #f87171; }
html.dark .ov-dot { background: #3a3b45; }
html.dark .tagcloud .chip.more { border-color: #3a3b45; color: #7b8190; }
.chip { border: 1px solid #e2e8f0; background: #f8fafc; color: #475569; border-radius: 999px; padding: 4px 12px; font-size: 13px; cursor: pointer; transition: .15s; }
.chip:hover { border-color: var(--el-color-primary); color: var(--el-color-primary); }
.chip.on { background: var(--el-color-primary); border-color: var(--el-color-primary); color: #fff; }
.chip i { font-style: normal; opacity: .7; margin-left: 2px; }
.author-banner { display: flex; align-items: center; gap: 10px; margin: 8px 0 2px; padding: 8px 14px; background: var(--el-color-primary-light-9); border: 1px solid var(--el-color-primary-light-7); border-radius: 10px; color: var(--el-color-primary-dark-2); font-size: 13px; }
.author-banner .clear { margin-left: auto; border: none; background: none; color: var(--el-color-primary); font-size: 16px; cursor: pointer; line-height: 1; }
.author-banner .clear:hover { color: var(--el-color-primary-dark-2); }
html.dark .author-banner { background: var(--el-color-primary-light-8); border-color: var(--el-color-primary-light-5); color: var(--el-color-primary-dark-2); }
html.dark .author-banner .clear { color: var(--el-color-primary-dark-2); }
html.dark .author-banner .clear:hover { color: #fff; }
.tag.grey { cursor: pointer; }
.tag.grey:hover { background: #e2e8f0; color: #334155; }
.hint { color: #64748b; font-size: 13px; }
.state { color: #64748b; padding: 12px 0; }
/* 空状态：插图 + 主次文案 + 明确的下一步操作 */
.empty-state { display: flex; flex-direction: column; align-items: center; gap: 6px; padding: 34px 16px 40px; text-align: center; }
.es-ico { margin-bottom: 4px; }
.ov-link { color: inherit; text-decoration: none; cursor: pointer; }
.ov-link:hover { text-decoration: underline; }
/* ---- 骨架屏 ---- */
.sk-card { pointer-events: none; }
.sk {
  background: linear-gradient(90deg, var(--kb-line) 25%, var(--kb-line-2) 37%, var(--kb-line) 63%);
  background-size: 400% 100%;
  animation: sk-shimmer 1.4s ease infinite;
  border-radius: 6px;
}
.sk-title { height: 16px; width: 62%; margin-bottom: 12px; }
.sk-line { height: 12px; width: 100%; margin-bottom: 8px; }
.sk-line.short { width: 74%; }
.sk-foot { height: 11px; width: 40%; margin-top: 14px; }
@keyframes sk-shimmer { 0% { background-position: 100% 50%; } 100% { background-position: 0 50%; } }
@media (prefers-reduced-motion: reduce) { .sk { animation: none; } }
.es-title { margin: 0; font-size: 15px; font-weight: 600; color: #334155; }
.es-sub { margin: 0 0 8px; font-size: 12.5px; color: #94a3b8; }
html.dark .es-title { color: #e2e8f0; }
html.dark .es-sub { color: #8b8fa3; }
html.dark .empty-state .es-ico rect { fill: #23233a; stroke: #3a3a6b; }
/* 只染文档线条，别把圆里的白色「+」也涂掉（深色下会糊成一团看不清） */
html.dark .empty-state .es-ico path:not(.es-plus) { stroke: #6b73a8; }
.state.err { color: #ef4444; display: flex; align-items: center; gap: 10px; }
.state .retry { border: 1px solid #ef4444; color: #ef4444; background: #fff; border-radius: 6px; padding: 3px 12px; cursor: pointer; font-size: 13px; }
.state .retry:hover { background: #ef4444; color: #fff; }
.grid { list-style: none; padding: 0; margin: 8px 0 0; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
/* 按内容区实际宽度自动降为单列（解决 1080px 等中等视口双列过窄的问题） */
@container home-list (max-width: 760px) {
  .grid.layout-grid { grid-template-columns: minmax(0, 1fr); }
}
/* 首页排列方式：默认双列卡片（标题/元信息占满整卡宽，摘要与右侧缩略图并排，有图/无图等高不空旷）；可选单列横排列表 */
.grid.layout-list { grid-template-columns: minmax(0, 1fr); gap: 10px; }
.card { min-width: 0; display: flex; flex-direction: column; border: 1px solid #e2e8f0; border-radius: 12px; padding: 14px 16px; cursor: pointer; transition: .15s;
  /* 屏外卡片跳过布局/绘制：长列表滚动不卡、保留的显示列表内存骤降（旧机友好，零行为风险） */
  content-visibility: auto; contain-intrinsic-size: auto 176px; }
.card:hover { border-color: var(--el-color-primary); box-shadow: 0 4px 14px rgba(var(--el-color-primary-rgb, 79, 70, 229), .12); }
.card-body { display: flex; gap: 18px; align-items: stretch; flex: 1; }
.grid.layout-grid .card-body { align-items: stretch; }
.card-main { flex: 1; min-width: 0; display: flex; flex-direction: column; }
.card-excerpt-row { display: flex; align-items: flex-start; gap: 12px; margin-top: 8px; flex: 1 1 auto; }
.card-excerpt-row .snippet { flex: 1; min-width: 0; margin: 0; }
.card-foot {
  margin-top: 12px; padding-top: 9px; border-top: 1px solid #f1f5f9;
  display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap;
}
.foot-left { display: flex; align-items: center; gap: 6px 8px; flex-wrap: wrap; min-width: 0; }
.foot-stats { display: inline-flex; align-items: center; gap: 10px; flex-shrink: 0; }
html.dark .card-foot { border-top-color: #242633; }
.card-cover { border-radius: 8px; overflow: hidden; flex-shrink: 0; border: 1px solid #e2e8f0; background: #f8fafc; }
.card-cover-inline { width: 126px; height: 80px; }
.card-cover-side { width: 168px; height: 104px; border-radius: 10px; }
.card-cover img { width: 100%; height: 100%; object-fit: cover; object-position: center 22%; display: block; }
.grid.layout-grid .title { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; line-height: 1.4; }
.grid.layout-grid .snippet { -webkit-line-clamp: 3; font-size: 13.5px; line-height: 1.6; }
html.dark .card-cover { border-color: #2f3240; background: #1f222d; }
.row { display: flex; align-items: center; gap: 9px; }
.row .title { flex: 1; min-width: 0; }
/* 分类徽章：扁平化——淡色底 + 单色图标，去掉渐变与投影（原来是彩色渐变方块，视觉太重） */
.cat-badge { width: 34px; height: 34px; border-radius: 9px; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; }
.cat-badge .el-icon { font-size: 18px; }
.b-ops { background: #e0f2fe; color: #0284c7; }
.b-dev { background: #e0e7ff; color: var(--el-color-primary); }
.b-biz { background: #fef3c7; color: #d97706; }
.b-def { background: #f1f5f9; color: #64748b; }
html.dark .b-ops { background: rgb(2 132 199 / .18); color: #7dd3fc; }
html.dark .b-dev { background: rgb(79 70 229 / .2); color: #a5b4fc; }
html.dark .b-biz { background: rgb(217 119 6 / .2); color: #fcd34d; }
html.dark .b-def { background: rgb(100 116 139 / .2); color: #94a3b8; }
.title { font-weight: 600; font-size: 16px; }
.title-link { color: inherit; text-decoration: none; }
.title-link:hover { color: var(--el-color-primary); }
.title-link:focus-visible { color: var(--el-color-primary); text-decoration: underline; outline: 2px solid var(--el-color-primary); outline-offset: 2px; border-radius: 4px; }
.score { color: var(--el-color-primary); font-size: 12px; }
.side { display: flex; align-items: center; gap: 8px; flex-shrink: 0; }
.hot { display: inline-flex; align-items: center; justify-content: center; padding: 1px 7px; border-radius: 999px; font-size: 11px; font-weight: 700; line-height: 16px; letter-spacing: .5px; color: #dc2626; background: #fee2e2; }
.top { display: inline-flex; align-items: center; justify-content: center; padding: 1px 7px; border-radius: 999px; font-size: 11px; font-weight: 700; line-height: 16px; letter-spacing: .5px; color: #0284c7; background: #e0f2fe; }
.fav { border: none; background: none; cursor: pointer; font-size: 18px; color: #cbd5e1; padding: 0 2px; line-height: 1; transition: .15s; }
.fav:hover { color: #f59e0b; transform: scale(1.15); }
.fav.on { color: #f59e0b; }
.meta { margin: 6px 0; display: flex; align-items: center; gap: 6px 8px; flex-wrap: wrap; }
.author { display: inline-flex; align-items: center; gap: 4px; color: #475569; font-size: 12px; font-weight: 600; }
.author::after { content: '·'; margin-left: 2px; color: #cbd5e1; font-weight: 400; }
.time { color: #94a3b8; font-size: 12px; }
.time.upd { color: #b7c2d0; }   /* 更新时间比发布时间更淡，只作补充信息 */
.tag { background: var(--el-color-primary-light-9); color: var(--el-color-primary); padding: 2px 8px; border-radius: 999px; font-size: 12px; }
.tag.grey { background: #f1f5f9; color: #64748b; }
.stat { color: #94a3b8; font-size: 12px; align-self: center; }
.like { border: none; background: none; cursor: pointer; padding: 0 2px; color: #94a3b8; font-size: 12px; transition: .15s; }
.like:hover { color: #ef4444; transform: scale(1.1); }
.like.on { color: #ef4444; }
.ic-svg { vertical-align: -2px; }
.snippet { margin: 6px 0 0; color: #475569; font-size: 14px; line-height: 1.55;
  display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.pager { margin-top: 18px; justify-content: center; }

/* 暗色模式适配：theme.css 已覆盖 .page/.card/.snippet/.tag/.chip/.state/.author 等通用类，
   此处只补它未覆盖的少数项（次要按钮、错误重试按钮、点赞计数） */
html.dark .go.ghost { background: #2a2a35; color: #c7c8d4; }
html.dark .go.ghost:hover { background: #33333f; color: #e7e7ee; }
html.dark .state .retry { background: var(--el-fill-color-blank); }
html.dark .like { color: #8b8fa0; }

/* ---------- 响应式布局（断点统一 1024 / 640）---------- */
@media (max-width: 1024px) {
  .page { padding: 16px; }
  /* 内容 + 右侧公告栏：单列，公告栏移到列表下方 */
  .content { flex-direction: column; gap: 14px; }
  .side-rail { width: 100%; position: static; }
  .filters { flex-wrap: wrap; gap: 10px; }
  .row { gap: 8px; }
  .title { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
}
@media (max-width: 640px) {
  .page { padding: 12px; }
  .search .bar { flex-wrap: wrap; gap: 8px; }
  .q { flex: 1 1 100%; padding: 10px 12px; font-size: 14px; }
  .go { flex: 1; padding: 10px 14px; font-size: 14px; }
  .filters { gap: 8px; }
  .filters :deep(.el-select) { width: 100% !important; }
  .layout-toggle { display: none; }
  /* minmax(0, 1fr) + min-width:0 让卡片真能缩到容器宽以下；
     否则 1fr 会被 min-content 撑开（标题/标签/按钮连写一行时超 375px 视口） */
  .grid, .grid.layout-grid, .grid.layout-list { grid-template-columns: minmax(0, 1fr); gap: 10px; }
  .card { padding: 12px; min-width: 0; }
  .row { gap: 8px; min-width: 0; }
  .title { font-size: 15px; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .side { flex-wrap: wrap; row-gap: 4px; }
  .meta { flex-wrap: wrap; gap: 6px; font-size: 12px; }
  .snippet { font-size: 13px; }
  /* 窄屏（<=640px）单列，侧图改顶部全宽，内联图收紧为紧凑右侧缩略图 */
  .card-body, .grid.layout-grid .card-body { flex-direction: column-reverse; align-items: stretch; gap: 10px; }
  .card-cover-side { width: 100%; height: 148px; }
  .card-cover-inline { width: 104px; height: 70px; }
  .author-banner { padding: 8px 12px; }
}

</style>