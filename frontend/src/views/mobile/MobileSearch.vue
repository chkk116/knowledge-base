<script setup>
/**
 * 移动端搜索页
 *
 * 搜「我的文档库」中的全部可读文档：
 *  - 在线走服务端跨空间全文检索 /api/doc-shares/docs/search（匹配标题 + 标签 + 正文纯文本），
 *    带真实总数与分页加载更多，不再受列表接口 content=null 或前端 60 条静默截断限制（体验检查 #2/#4）。
 *  - 离线自动回退到本地 IndexedDB 缓存检索（同样匹配标题 + 标签 + 正文）。
 */
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { searchShareDocs } from '../../api/docShare'
import { listCachedDocs } from '../../utils/offlineStore'

const router = useRouter()
const PAGE_SIZE = 20

const keyword = ref('')
const results = ref([])
const total = ref(0)
const totalIndexed = ref(0)
const page = ref(0)
const hasMore = ref(false)
const loading = ref(false)
const loadingMore = ref(false)
const error = ref('')
const fromOffline = ref(false)
const history = ref(loadHistory())

function loadHistory() {
  try {
    const arr = JSON.parse(localStorage.getItem('kb_m_search_hist') || '[]')
    return Array.isArray(arr) ? arr : []
  } catch { return [] }
}

function plain(html) {
  // DOMParser 替代 div.innerHTML（H9）
  return (new DOMParser().parseFromString(html || '', 'text/html').body.textContent || '').replace(/\s+/g, ' ').trim()
}

function buildOfflineSnippet(text, tags, kwLower) {
  if (text) {
    const idx = text.toLowerCase().indexOf(kwLower)
    if (idx >= 0) {
      const start = Math.max(0, idx - 24)
      const end = Math.min(text.length, start + 88)
      return (start > 0 ? '…' : '') + text.slice(start, end) + (end < text.length ? '…' : '')
    }
    return text.length <= 88 ? text : text.slice(0, 88) + '…'
  }
  return tags ? '标签：' + tags : ''
}

function rememberHistory(k) {
  const v = (k || '').trim()
  if (!v) return
  const list = [v, ...history.value.filter((x) => x !== v)].slice(0, 10)
  history.value = list
  try { localStorage.setItem('kb_m_search_hist', JSON.stringify(list)) } catch { /* ignore */ }
}

let reqSeq = 0
let debounceTimer = null

async function runOfflineSearch(kw, seq) {
  const cached = await listCachedDocs().catch(() => [])
  if (seq !== reqSeq) return
  const kwLower = kw.toLowerCase()
  const matched = []
  for (const c of cached) {
    const title = c.title || ''
    const tags = c.tags || ''
    const text = plain(c.html)
    const titleHit = title.toLowerCase().includes(kwLower)
    const tagHit = tags.toLowerCase().includes(kwLower)
    const bodyHit = text.toLowerCase().includes(kwLower)
    if (!titleHit && !tagHit && !bodyHit) continue
    matched.push({
      id: c.docId,
      shareId: c.spaceId,
      spaceName: c.spaceName || '离线缓存',
      title,
      tags,
      snippet: buildOfflineSnippet(text, tags, kwLower),
      matchedIn: titleHit ? 'title' : (tagHit ? 'tags' : 'content'),
      updatedAt: c.updatedAt || c.cachedAt,
    })
  }
  results.value = matched
  total.value = matched.length
  totalIndexed.value = cached.length
  hasMore.value = false
  page.value = 1
  fromOffline.value = true
  error.value = ''
}

async function fetchSearch(reset = true) {
  const kw = keyword.value.trim()
  if (!kw) {
    reqSeq++
    results.value = []
    total.value = 0
    hasMore.value = false
    page.value = 0
    loading.value = false
    loadingMore.value = false
    error.value = ''
    return
  }
  const targetPage = reset ? 0 : page.value
  const seq = ++reqSeq
  if (reset) {
    loading.value = true
    loadingMore.value = false
  } else {
    loadingMore.value = true
  }
  error.value = ''
  try {
    const { data } = await searchShareDocs({ q: kw, page: targetPage, size: PAGE_SIZE })
    if (seq !== reqSeq) return
    const items = Array.isArray(data?.content) ? data.content : []
    results.value = reset ? items : results.value.concat(items)
    total.value = Number(data?.totalElements ?? results.value.length)
    if (data?.totalIndexed != null) totalIndexed.value = Number(data.totalIndexed)
    hasMore.value = Boolean(data?.hasMore)
    page.value = targetPage + 1
    fromOffline.value = false
  } catch {
    if (seq !== reqSeq) return
    if (reset && typeof navigator !== 'undefined' && navigator.onLine === false) {
      await runOfflineSearch(kw, seq)
    } else {
      error.value = reset ? '搜索失败，请检查网络后重试' : '加载更多失败，点击重试'
    }
  } finally {
    if (seq === reqSeq) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

watch(keyword, () => {
  clearTimeout(debounceTimer)
  if (!keyword.value.trim()) {
    fetchSearch(true)
    return
  }
  debounceTimer = setTimeout(() => fetchSearch(true), 220)
})

function doSearch() {
  clearTimeout(debounceTimer)
  rememberHistory(keyword.value)
  fetchSearch(true)
}

function loadMore() {
  if (loading.value || loadingMore.value || !hasMore.value) return
  fetchSearch(false)
}

function openDoc(it) {
  rememberHistory(keyword.value)
  router.push(`/doc/${it.shareId}/${it.id}`)
}

function useHistory(h) {
  clearTimeout(debounceTimer)
  keyword.value = h
  rememberHistory(h)
  fetchSearch(true)
}

function clearHistory() {
  history.value = []
  try { localStorage.removeItem('kb_m_search_hist') } catch { /* ignore */ }
}

function matchBadge(matchedIn) {
  if (matchedIn === 'tags') return '标签命中'
  if (matchedIn === 'content') return '正文命中'
  return ''
}

onMounted(async () => {
  try {
    const { data } = await searchShareDocs({ q: '', page: 0, size: 1 })
    if (data?.totalIndexed != null) totalIndexed.value = Number(data.totalIndexed)
  } catch {
    const cached = await listCachedDocs().catch(() => [])
    totalIndexed.value = cached.length
    fromOffline.value = true
  }
})

onUnmounted(() => { clearTimeout(debounceTimer) })
</script>

<template>
  <div class="sr">
    <header class="sr-head">
      <button class="m-header-act" @click="router.back()"><el-icon :size="20"><ArrowLeft /></el-icon></button>
      <div class="searchbox">
        <el-icon><Search /></el-icon>
        <input v-model="keyword" placeholder="搜索我的文档（标题 / 标签 / 正文）" autofocus
               @keyup.enter="doSearch" />
        <button v-if="keyword" class="sb-clear" @click="keyword = ''"><el-icon><Close /></el-icon></button>
      </div>
      <button class="sr-go" @click="doSearch">搜索</button>
    </header>

    <div class="body">
      <!-- 未输入：历史记录 -->
      <template v-if="!keyword.trim()">
        <div v-if="history.length" class="m-sec-title">
          搜索历史
          <button class="more" @click="clearHistory">清空</button>
        </div>
        <div v-if="history.length" class="tags">
          <button v-for="h in history" :key="h" class="tag" @click="useHistory(h)">{{ h }}</button>
        </div>

        <div class="m-sec-title">提示</div>
        <div class="m-card">
          <div class="m-row" style="cursor:default">
            <span class="m-ico gray"><el-icon><InfoFilled /></el-icon></span>
            <span class="m-row-body">
              <span class="m-row-title">支持标题、标签与正文检索</span>
              <span class="m-row-desc">
                已覆盖 {{ totalIndexed }} 篇可读文档{{ fromOffline ? '（当前离线缓存）' : '' }}
              </span>
            </span>
          </div>
        </div>
      </template>

      <!-- 有输入：结果 -->
      <template v-else>
        <div v-if="loading" class="m-card">
          <div v-for="i in 3" :key="i" style="padding:14px">
            <div class="m-skel" style="height:16px;width:55%"></div>
            <div class="m-skel" style="height:12px;width:85%;margin-top:9px"></div>
          </div>
        </div>

        <div v-else-if="error && !results.length" class="m-card">
          <div class="m-empty">
            <span class="ico"><el-icon :size="30"><WarningFilled /></el-icon></span>
            <div>{{ error }}</div>
            <button class="m-btn sm" style="margin-top:8px" type="button" @click="fetchSearch(true)">重试</button>
          </div>
        </div>

        <template v-else-if="results.length">
          <div class="res-count">
            找到 {{ total }} 篇
            <span v-if="fromOffline" class="offline-pill">离线缓存</span>
          </div>
          <div class="m-card">
            <button v-for="it in results" :key="it.shareId + '-' + it.id" class="m-row res" type="button" @click="openDoc(it)">
              <span class="m-ico blue"><el-icon><Document /></el-icon></span>
              <span class="m-row-body">
                <span class="m-row-title">{{ it.title || '未命名文档' }}</span>
                <span class="res-meta" v-if="it.spaceName || matchBadge(it.matchedIn)">
                  <span v-if="it.spaceName" class="res-space">{{ it.spaceName }}</span>
                  <span v-if="matchBadge(it.matchedIn)" class="res-match">{{ matchBadge(it.matchedIn) }}</span>
                </span>
                <span class="m-row-desc">{{ it.snippet || '空文档' }}</span>
              </span>
            </button>
          </div>

          <div v-if="error" class="res-more">
            <button class="more-btn err" type="button" @click="loadMore">{{ error }}</button>
          </div>
          <div v-else-if="hasMore" class="res-more">
            <button class="more-btn" type="button" :disabled="loadingMore" @click="loadMore">
              {{ loadingMore ? '加载中…' : `加载更多（已显示 ${results.length} / ${total}）` }}
            </button>
          </div>
          <div v-else-if="total > PAGE_SIZE" class="res-done">— 已显示全部 {{ total }} 篇 —</div>
        </template>

        <div v-else class="m-card">
          <div class="m-empty">
            <span class="ico"><el-icon :size="30"><Search /></el-icon></span>
            <div>没有找到「{{ keyword }}」</div>
          </div>
        </div>
      </template>
      <div style="height:20px"></div>
    </div>
  </div>
</template>

<style scoped>
.sr { min-height: 100%; }
.body { padding: 0 16px; }
.sr-head {
  position: sticky; top: 0; z-index: 30;
  display: flex; align-items: center; gap: 6px;
  padding: calc(env(safe-area-inset-top) + 8px) 12px 8px;
  background: var(--m-bg);
}
.searchbox {
  flex: 1 1 auto; min-width: 0;
  display: flex; align-items: center; gap: 8px;
  height: 40px; padding: 0 12px;
  background: var(--m-card); border-radius: 12px;
  box-shadow: var(--m-shadow); color: var(--m-text-dim);
}
.searchbox input {
  flex: 1 1 auto; min-width: 0; border: none; outline: none;
  background: transparent; font-size: 15px; color: var(--m-text); font-family: inherit;
}
.sb-clear { border: none; background: transparent; color: var(--m-text-dim); padding: 4px; cursor: pointer; }
.sr-go {
  flex: none; border: none; background: transparent;
  color: var(--m-primary); font-size: 15px; font-weight: 600; padding: 6px 2px; cursor: pointer;
}

.tags { display: flex; flex-wrap: wrap; gap: 8px; }
.tag {
  border: none; border-radius: 9px; padding: 0 13px; height: 34px;
  background: var(--m-card); color: var(--m-text-sub);
  font-size: 13.5px; cursor: pointer; box-shadow: var(--m-shadow);
  max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.tag:active { background: var(--m-card-2); }

.res-count { display: flex; align-items: center; gap: 8px; font-size: 12.5px; color: var(--m-text-dim); margin-bottom: 8px; padding-left: 2px; }
.offline-pill {
  padding: 1px 7px; border-radius: 999px; font-size: 11px;
  background: var(--m-card-2); color: var(--m-text-sub);
}
.res { align-items: flex-start; }
.res-meta { display: flex; align-items: center; gap: 6px; margin: 2px 0 3px; font-size: 11.5px; }
.res-space { color: var(--m-text-dim); }
.res-match {
  padding: 0 6px; border-radius: 6px; font-size: 10.5px; line-height: 17px;
  background: var(--m-primary-soft); color: var(--m-primary); font-weight: 500;
}
.res-more { margin-top: 12px; display: flex; justify-content: center; }
.more-btn {
  width: 100%; height: 40px; border-radius: 12px; border: 1px solid var(--m-border);
  background: var(--m-card); color: var(--m-primary); font-size: 13.5px; font-weight: 500;
  cursor: pointer; box-shadow: var(--m-shadow);
}
.more-btn:disabled { opacity: .65; cursor: default; }
.more-btn.err { color: var(--m-danger); border-color: var(--m-danger); }
.res-done { text-align: center; font-size: 12px; color: var(--m-text-dim); padding: 12px 0 4px; }
</style>
