<script setup>
import { ref, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { search, getCategoryTree } from '../api/kb'
import { fromNow, fmtDateTime } from '../utils/time'
import { escapeHtml, splitTags } from '../utils/text'
import { searchQuery } from '../utils/searchQuery'

const route = useRoute()
const router = useRouter()

// 与顶栏、首页搜索框共用同一份关键词（N160）：在结果页改词，顶栏跟着变；顶栏搜完进结果页，两侧显示一致
const q = searchQuery
const category = ref(route.query.category || '')
const sort = ref(route.query.sort || 'relevance')      // relevance | updated | hot
const days = ref(route.query.days ? Number(route.query.days) : 0)
const tags = ref(route.query.tags || '')
const tab = ref('doc')            // 'doc' = 按文档搜（标题/正文/标签/分类）| 'author' = 按作者名搜其文档
const docResults = ref([])        // 文档维度结果
const authorResults = ref([])     // 作者维度结果（输入当作者名）
const loading = ref(false)
const error = ref('')
const hasSearched = ref(false)
const categoryOptions = ref([])

// 分类下拉必须与发帖/后台用同一套（N18）：
// 原来这里直连 /api/docs/categories（从已发布文档聚合出来的「实际分类」），
// 而发帖页走 getCategoryTree()（后台维护的规范表优先、空则回退聚合）。
// 两套并存时同一个下拉在两个页面显示的 13 项几乎完全不同，用户以为分类丢了。
// getCategoryTree 内部已经做了「规范表 → 聚合」的回退，这里只把树拍平成名字列表。
const loadCategories = async () => {
  try {
    const { data } = await getCategoryTree()
    const names = []
    const walk = (list) => {
      (list || []).forEach((c) => {
        const name = typeof c === 'string' ? c : c?.name
        if (name && !names.includes(name)) names.push(name)
        if (c && typeof c === 'object' && Array.isArray(c.children)) walk(c.children)
      })
    }
    walk(data)
    categoryOptions.value = names
  } catch (e) { categoryOptions.value = [] }
}
loadCategories()

// 关键词高亮：在原文上分段匹配再逐段转义，避免命中 &amp;/&lt; 等实体内部导致标签错乱
const highlight = (text) => {
  const raw = String(text || '')
  const kw = (q.value || '').trim()
  if (!kw) return escapeHtml(raw)
  const safe = kw.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  try {
    const re = new RegExp(safe, 'gi')
    let out = '', last = 0, m
    while ((m = re.exec(raw)) !== null) {
      out += escapeHtml(raw.slice(last, m.index)) + '<mark>' + escapeHtml(m[0]) + '</mark>'
      last = m.index + m[0].length
      if (!m[0].length) break
    }
    return out + escapeHtml(raw.slice(last))
  } catch (e) { return escapeHtml(raw) }
}

// 重新发起搜索（点击搜索按钮或回车）；条件未变时直接重跑 load()，避免 router.push 相同路径被忽略
const doSearch = () => {
  const query = {}
  if (q.value.trim()) query.q = q.value.trim()
  if (category.value) query.category = category.value
  if (sort.value && sort.value !== 'relevance') query.sort = sort.value
  if (days.value) query.days = String(days.value)
  if (tags.value.trim()) query.tags = tags.value.trim()
  const same = ['q', 'category', 'sort', 'days', 'tags'].every(
    (k) => String(route.query[k] || '') === String(query[k] || '')
  )
  if (same) { load(); return }
  router.push({ path: '/search', query })
}

// 路由 query 变化即重新拉取：两个维度并行搜（QQ 式——同一输入分别按文档 / 作者匹配）
// 请求代次守卫（2026-10-13 审查 M12）：连续搜索时慢响应不得覆盖新结果
let loadSeq = 0
const load = async () => {
  const kw = (route.query.q || '').trim()
  const cat = route.query.category || ''
  const so = route.query.sort || 'relevance'
  const dy = route.query.days ? Number(route.query.days) : 0
  const tg = route.query.tags || ''
  if (route.query.tab === 'author' || route.query.tab === 'doc') {
    tab.value = route.query.tab
  }
  q.value = kw
  category.value = cat
  sort.value = so
  days.value = dy
  tags.value = tg
  if (!kw && !cat && !tg) { docResults.value = []; authorResults.value = []; hasSearched.value = false; return }
  const seq = ++loadSeq
  loading.value = true
  error.value = ''
  hasSearched.value = true
  try {
    // 文档维度：关键词匹配标题/正文/标签/分类（hybrid + 排序/时间/标签）
    const p1 = search(kw, cat, '', { sort: so, days: dy, tags: tg })
    // 作者维度：把输入当作者名，走 SearchService 的 author 路径（解析作者名 → 该作者已发布文档）
    // 用 allSettled：作者维度失败不该把文档维度一起拖下水（N150 那次就是这么整页变空的）
    const p2 = kw ? search('', cat, kw) : Promise.resolve({ data: [] })
    const [s1, s2] = await Promise.allSettled([p1, p2])
    if (seq !== loadSeq) return   // 已有更新的搜索，丢弃本次结果
    if (s1.status === 'rejected') throw s1.reason
    docResults.value = s1.value?.data || []
    authorResults.value = s2.status === 'fulfilled' ? (s2.value?.data || []) : []
  } catch (e) {
    if (seq !== loadSeq) return
    error.value = '搜索失败，请稍后重试'
    docResults.value = []
    authorResults.value = []
  } finally { if (seq === loadSeq) loading.value = false }
}

watch(() => route.query, load, { immediate: true })

const openPost = (id) => router.push('/post/' + id)
// 搜索无结果 → 带原关键词去 AI 问答（AiChat 会预填输入框）
const askAi = () => router.push({ path: '/ai/chat', query: q.value ? { q: q.value } : {} })

const docTotal = computed(() => docResults.value.length)
const authorTotal = computed(() => authorResults.value.length)
const list = computed(() => tab.value === 'author' ? authorResults.value : docResults.value)
</script>

<template>
  <div class="page">
    <section class="search">
      <div class="bar">
        <input v-model="q" class="q" placeholder="搜索知识库 / 作者名…" @keyup.enter="doSearch" />
        <button type="button" class="go" @click="doSearch">搜索</button>
      </div>
      <div class="filters">
        <button type="button" class="back" @click="router.push('/')">← 返回首页</button>
        <select v-model="category" @change="doSearch">
          <option value="">全部分类</option>
          <option v-for="c in categoryOptions" :key="c" :value="c">{{ c }}</option>
        </select>
        <select v-model="sort" @change="doSearch" title="排序方式">
          <option value="relevance">按相关度</option>
          <option value="updated">最近更新</option>
          <option value="hot">最热</option>
        </select>
        <select v-model="days" @change="doSearch" title="时间范围">
          <option :value="0">不限时间</option>
          <option :value="7">近 7 天</option>
          <option :value="30">近 30 天</option>
          <option :value="90">近 90 天</option>
        </select>
        <input v-model="tags" class="tags-input" placeholder="标签，逗号分隔" @keyup.enter="doSearch" />
        <span class="hint" v-if="hasSearched && !loading">共 <b>{{ list.length }}</b> 条结果
          <span class="scope-tip" title="协作空间（共享文档）的内容不进入全站搜索与 AI 检索，需进入空间内搜索">仅知识库文章</span>
        </span>
      </div>
    </section>

    <!-- QQ 式双维度切换：同一输入分别按文档 / 作者匹配，各自计数 -->
    <div class="tabs" v-if="hasSearched">
      <button type="button" class="tab" :class="{ on: tab === 'doc' }" @click="tab = 'doc'">文档 ({{ loading ? '…' : docTotal }})</button>
      <button type="button" class="tab" :class="{ on: tab === 'author' }" @click="tab = 'author'">按作者 ({{ loading ? '…' : authorTotal }})</button>
    </div>

    <div class="author-banner" v-if="tab === 'author' && list.length && !loading">
      按作者「<b>{{ q }}</b>」找到 <b>{{ authorTotal }}</b> 篇文档
    </div>

    <section class="list">
      <p v-if="loading" class="state">搜索中…</p>
      <div v-else-if="error" class="state err">
        {{ error }}
        <button type="button" class="retry" @click="load">重试</button>
      </div>

      <!-- 空结果：文档维度为空且作者维度有结果时，引导切到「按作者」 -->
      <div v-else-if="hasSearched && !list.length" class="empty">
        <div class="emoji">🔍</div>
        <h3>没有找到相关内容</h3>
        <p v-if="tab === 'doc' && authorTotal > 0">
          文档中没有与「<b>{{ q }}</b>」匹配的内容。试试上方「按作者 ({{ authorTotal }})」标签，按作者名查找其文档。
        </p>
        <p v-else-if="tab === 'author'">
          没有名为「<b>{{ q }}</b>」的作者，或其暂无已发布文档。
        </p>
        <p v-else>
          没有与「<b>{{ q }}</b>」匹配的文档。试试更换关键词，或
          <a @click="router.push('/')">返回首页浏览全部内容</a>。
        </p>
        <div v-if="tab === 'doc'" class="ai-hint">
          <button type="button" class="ask-ai" @click="askAi">去问 AI</button>
          <span>让 AI 基于知识库帮你找，并告诉你答案出自哪篇文档</span>
        </div>
      </div>

      <ul class="grid" v-else-if="list.length">
        <li v-for="d in list" :key="d.id" class="card" @click="openPost(d.id)">
          <div class="row">
            <span class="title" v-html="highlight(d.title)"></span>
            <span class="side">
              <span class="top" v-if="d.pinned" title="置顶">置顶</span>
              <span class="hot" v-if="d.hot" title="热帖">HOT</span>
              <span class="score" v-if="d.score != null">相关度 {{ Number(d.score).toFixed(1) }}</span>
            </span>
          </div>
          <div class="meta">
            <span class="au" v-if="d.ownerName">👤 {{ d.ownerName }}</span>
            <span class="time" v-if="d.updatedAt">更新于 {{ fromNow(d.updatedAt) }}（{{ fmtDateTime(d.updatedAt) }}）</span>
            <span class="stat" v-if="tab === 'doc' && d.views != null">👁 {{ d.views }}</span>
            <span class="stat" v-if="tab === 'doc' && d.likes">♥ {{ d.likes }}</span>
            <span class="tag" v-if="d.category">{{ d.category }}</span>
            <span class="tag grey" v-for="t in splitTags(d.tags)" :key="t">{{ t }}</span>
          </div>
          <p class="snippet" v-html="highlight(d.snippet)"></p>
        </li>
      </ul>
    </section>
  </div>
</template>

<style scoped>
.scope-tip { margin-left: 8px; padding: 1px 6px; border-radius: 4px; background: #f1f5f9; color: #94a3b8; font-size: 11px; cursor: help; }
.page { max-width: 880px; margin: 0 auto; padding: 24px; color: #0f172a; }
.search .bar { display: flex; gap: 8px; }
.q { flex: 1; padding: 12px 14px; font-size: 15px; border: 1px solid #cbd5e1; border-radius: 10px; outline: none; }
.q:focus { border-color: var(--el-color-primary); }
.go { padding: 12px 18px; border: none; border-radius: 10px; background: var(--el-color-primary); color: #fff; font-size: 15px; cursor: pointer; }
.filters { display: flex; align-items: center; gap: 12px; margin: 10px 0; }
.filters select { padding: 8px 10px; border: 1px solid #cbd5e1; border-radius: 8px; }
.tags-input { padding: 8px 10px; border: 1px solid #cbd5e1; border-radius: 8px; font-size: 13px; min-width: 150px; outline: none; }
.tags-input:focus { border-color: var(--el-color-primary); }
.back { padding: 8px 12px; border: 1px solid #cbd5e1; border-radius: 8px; background: #fff; color: #475569; cursor: pointer; font-size: 14px; flex-shrink: 0; }
.back:hover { border-color: var(--el-color-primary); color: var(--el-color-primary); }
.hint { color: #64748b; font-size: 13px; }
.hint b { color: var(--el-color-primary); }
/* QQ 式双维度 tab */
.tabs { display: flex; gap: 8px; margin: 6px 0 4px; border-bottom: 1px solid #e2e8f0; }
.tab { border: none; background: none; padding: 10px 14px; font-size: 14px; color: #64748b; cursor: pointer; border-bottom: 2px solid transparent; margin-bottom: -1px; }
.tab:hover { color: var(--el-color-primary); }
.tab.on { color: var(--el-color-primary); font-weight: 600; border-bottom-color: var(--el-color-primary); }
.author-banner { padding: 8px 14px; margin: 6px 0 2px; background: var(--el-color-primary-light-9); border: 1px solid var(--el-color-primary-light-7); border-radius: 10px; color: var(--el-color-primary-dark-2); font-size: 13px; }
.author-banner b { color: var(--el-color-primary-dark-2); }
.state { color: #64748b; padding: 12px 0; }
.state.err { color: #ef4444; display: flex; align-items: center; gap: 10px; }
.state .retry { border: 1px solid #ef4444; color: #ef4444; background: #fff; border-radius: 6px; padding: 3px 12px; cursor: pointer; font-size: 13px; }
.state .retry:hover { background: #ef4444; color: #fff; }
.empty { text-align: center; padding: 48px 16px; color: #64748b; }
.empty .emoji { font-size: 44px; }
.empty h3 { margin: 12px 0 6px; color: #334155; }
.empty p { font-size: 14px; line-height: 1.7; }
.empty a { color: var(--el-color-primary); cursor: pointer; }
.ai-hint { margin-top: 18px; display: flex; flex-direction: column; align-items: center; gap: 8px; }
.ask-ai { padding: 9px 20px; border: 0; border-radius: 999px; background: var(--el-color-primary); color: #fff; font-size: 14px; cursor: pointer; }
.ask-ai:hover { background: var(--el-color-primary-dark-2); }
.ai-hint span { font-size: 12.5px; color: #94a3b8; }
.grid { list-style: none; padding: 0; margin: 8px 0 0; display: grid; grid-template-columns: repeat(2, 1fr); gap: 12px; align-items: start; }
.card { border: 1px solid #e2e8f0; border-radius: 12px; padding: 14px; cursor: pointer; transition: .15s; }
.card:hover { border-color: var(--el-color-primary); box-shadow: 0 4px 14px rgba(var(--el-color-primary-rgb, 79, 70, 229), .12); }
.row { display: flex; justify-content: space-between; align-items: center; }
.title { font-weight: 600; font-size: 16px; }
.score { color: var(--el-color-primary); font-size: 12px; }
.side { display: flex; align-items: center; gap: 8px; flex-shrink: 0; }
.hot { display: inline-flex; align-items: center; justify-content: center; padding: 1px 7px; border-radius: 999px; font-size: 11px; font-weight: 700; line-height: 16px; letter-spacing: .5px; color: #dc2626; background: #fee2e2; }
.top { display: inline-flex; align-items: center; justify-content: center; padding: 1px 7px; border-radius: 999px; font-size: 11px; font-weight: 700; line-height: 16px; letter-spacing: .5px; color: #0284c7; background: #e0f2fe; }
/* 暗色下浅底徽章会变成一块亮斑：换成半透明底 + 提亮文字，和首页徽章口径一致 */
html.dark .hot { color: #fca5a5; background: rgb(220 38 38 / .22); }
html.dark .top { color: #7dd3fc; background: rgb(2 132 199 / .22); }
.meta { margin: 6px 0; display: flex; gap: 6px; flex-wrap: wrap; }
.au { color: #64748b; font-size: 12px; }
.time { color: #94a3b8; font-size: 12px; }
.stat { color: #94a3b8; font-size: 12px; }
.tag { background: var(--el-color-primary-light-9); color: var(--el-color-primary); padding: 2px 8px; border-radius: 999px; font-size: 12px; }
.tag.grey { background: #f1f5f9; color: #64748b; }
.snippet { margin: 6px 0 0; color: #475569; font-size: 14px; line-height: 1.5; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
:deep(mark) { background: #fde68a; color: #7c2d12; padding: 0 2px; border-radius: 3px; }

/* 暗色模式适配（原生 input / select / button 不继承 Element 变量，需显式覆盖背景、边框与文字色） */
html.dark .page { color: var(--el-text-color-primary); }
html.dark .q { background: var(--el-fill-color-blank); border-color: var(--el-border-color); color: var(--el-text-color-primary); }
html.dark .q:focus { border-color: var(--el-color-primary); }
html.dark .filters select { background: var(--el-fill-color-blank); border-color: var(--el-border-color); color: var(--el-text-color-primary); }
html.dark .tags-input { background: var(--el-fill-color-blank); border-color: var(--el-border-color); color: var(--el-text-color-primary); }
html.dark .tags-input:focus { border-color: var(--el-color-primary); }
html.dark .stat { color: var(--el-text-color-secondary); }
html.dark .ask-ai { background: var(--el-color-primary); }
html.dark .ai-hint span { color: var(--el-text-color-secondary); }
html.dark .back { background: var(--el-fill-color); border-color: var(--el-border-color); color: var(--el-text-color-regular); }
html.dark .back:hover { border-color: var(--el-color-primary); color: var(--el-color-primary-dark-2); }
html.dark .hint { color: var(--el-text-color-secondary); }
html.dark .hint b { color: var(--el-color-primary-dark-2); }
html.dark .tabs { border-bottom-color: var(--el-border-color-light); }
html.dark .tab { color: var(--el-text-color-secondary); }
html.dark .tab:hover { color: var(--el-color-primary-dark-2); }
html.dark .tab.on { color: var(--el-color-primary-dark-2); border-bottom-color: var(--el-color-primary); }
html.dark .author-banner { background: var(--el-color-primary-light-8); border-color: var(--el-color-primary-light-5); color: var(--el-color-primary-dark-2); }
html.dark .author-banner b { color: var(--el-color-primary-dark-2); }
html.dark .state { color: var(--el-text-color-secondary); }
html.dark .state.err { color: #f87171; }
html.dark .state .retry { background: transparent; border-color: #f87171; color: #f87171; }
html.dark .empty { color: var(--el-text-color-secondary); }
html.dark .empty h3 { color: var(--el-text-color-primary); }
html.dark .empty a { color: var(--el-color-primary-dark-2); }
html.dark .card { background: var(--el-bg-color-overlay); border-color: var(--el-border-color-light); }
html.dark .card:hover { border-color: var(--el-color-primary); box-shadow: 0 4px 14px rgba(0,0,0,.4); }
html.dark .score { color: var(--el-color-primary-dark-2); }
html.dark .au { color: var(--el-text-color-secondary); }
html.dark .time { color: var(--el-text-color-secondary); }
html.dark .tag { background: var(--el-color-primary-light-8); color: var(--el-color-primary-dark-2); }
html.dark .tag.grey { background: var(--el-fill-color); color: var(--el-text-color-secondary); }
html.dark .snippet { color: var(--el-text-color-regular); }
/* mark 为 v-html 动态生成的高亮标签，不带 scoped 属性，用 :deep() 命中 */
html.dark :deep(mark) { background: rgba(250,204,21,.24); color: #fde68a; }

/* ---------- 响应式布局（断点统一 1024 / 640）---------- */
@media (max-width: 1024px) {
  .page { padding: 16px; }
  .filters { flex-wrap: wrap; gap: 10px; }
  .tabs { flex-wrap: wrap; }
  .row { gap: 8px; }
  .title { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
}
@media (max-width: 640px) {
  .page { padding: 12px; }
  .search .bar { flex-wrap: wrap; gap: 8px; }
  .q { flex: 1 1 100%; padding: 10px 12px; font-size: 14px; }
  .go { flex: 1; padding: 10px 14px; font-size: 14px; }
  .filters { gap: 8px; }
  .filters select { flex: 1 1 100%; }
  .tags-input { flex: 1 1 100%; min-width: 0; }
  .back { flex: 1 1 100%; }
  .grid { grid-template-columns: 1fr; gap: 10px; }
  .card { padding: 12px; }
  .title { font-size: 15px; }
  .snippet { font-size: 13px; }
  .empty { padding: 28px 12px; }
}
</style>
