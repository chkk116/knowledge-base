<template>
  <div class="software-store">
    <div class="hero">
      <div>
        <h2>软件库</h2>
        <p>内部精选办公与工具安装包，按平台筛选，点击查看说明并一键下载。</p>
      </div>
      <div class="hero-stat" v-if="!loading">共 <b>{{ rows.length }}</b> 款</div>
    </div>

    <div class="filters">
      <el-input v-model="keyword" placeholder="搜索软件名称 / 简介…" clearable style="width: 240px"
                @keyup.enter="load" @clear="load" />
      <el-select v-model="platform" clearable placeholder="全部平台" style="width: 136px" @change="load">
        <el-option label="Android" value="ANDROID" />
        <el-option label="Windows" value="WINDOWS" />
        <el-option label="其它" value="OTHER" />
      </el-select>
      <el-radio-group v-model="category" @change="load">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button v-for="c in allCategories" :key="c" :value="c">{{ c }}</el-radio-button>
      </el-radio-group>
    </div>

    <div v-loading="loading" class="grid-wrap">
      <div v-if="rows.length" class="grid">
        <div v-for="s in rows" :key="s.id" class="card" @click="openDetail(s)">
          <div class="top">
            <el-image v-if="s.iconUrl" :src="resolveUrl(s.iconUrl)" fit="cover" class="icon" />
            <div v-else class="icon placeholder" :class="platformClass(s.platform)">
              {{ (s.name || '?').slice(0, 1) }}
            </div>
            <div class="meta">
              <div class="name" :title="s.name">{{ s.name }}</div>
              <div class="tags">
                <el-tag size="small" effect="light" :type="platformTagType(s.platform)">
                  {{ platformLabel(s.platform) }}
                </el-tag>
                <span class="ver" v-if="s.versionName">v{{ s.versionName }}</span>
                <span class="size">{{ fmtSize(s.fileSize) }}</span>
              </div>
            </div>
          </div>
          <p class="summary">{{ s.summary || '暂无简介' }}</p>
          <div class="foot">
            <span class="dl">
              <span v-if="s.category" class="cat-pill">{{ s.category }}</span>
              下载 {{ s.downloadCount || 0 }}
            </span>
            <el-button type="primary" size="small" round @click.stop="download(s)">下载</el-button>
          </div>
        </div>
      </div>
      <el-empty v-else-if="!loading" :description="keyword || platform || category ? '没有符合条件的软件' : '暂无上架软件'" />
    </div>

    <el-dialog v-model="detailOpen" :title="detailItem?.name || '软件详情'" width="520px" align-center>
      <div v-if="detailItem" class="detail">
        <div class="detail-hd">
          <el-image v-if="detailItem.iconUrl" :src="resolveUrl(detailItem.iconUrl)" fit="cover" class="icon lg" />
          <div v-else class="icon lg placeholder" :class="platformClass(detailItem.platform)">
            {{ (detailItem.name || '?').slice(0, 1) }}
          </div>
          <div class="detail-meta">
            <div class="detail-title">
              <span>{{ detailItem.name }}</span>
              <el-tag size="small" :type="platformTagType(detailItem.platform)">{{ platformLabel(detailItem.platform) }}</el-tag>
            </div>
            <div class="detail-sub">
              <span v-if="detailItem.versionName">版本 v{{ detailItem.versionName }}</span>
              <span>大小 {{ fmtSize(detailItem.fileSize) }}</span>
              <span>下载 {{ detailItem.downloadCount || 0 }} 次</span>
            </div>
            <div v-if="detailItem.publisher || detailItem.category" class="detail-sub">
              <span v-if="detailItem.category">分类：{{ detailItem.category }}</span>
              <span v-if="detailItem.publisher">发布：{{ detailItem.publisher }}</span>
            </div>
          </div>
        </div>
        <div v-if="detailItem.summary" class="detail-summary">{{ detailItem.summary }}</div>
        <div v-if="detailItem.description" class="detail-desc">
          <div class="detail-label">功能说明 / 更新日志</div>
          <pre class="detail-pre">{{ detailItem.description }}</pre>
        </div>
      </div>
      <template #footer>
        <el-button @click="detailOpen = false">关闭</el-button>
        <el-button v-if="detailItem" type="primary" @click="download(detailItem)">
          {{ detailItem.platform === 'ANDROID' ? '下载 APK' : '立即下载' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { listSoftware } from '../api/software'
import { resolveUrl } from '../utils/runtimeBase'

const rows = ref([])
const allCategories = ref([])
const loading = ref(true)
const keyword = ref('')
const platform = ref('')
const category = ref('')
const detailOpen = ref(false)
const detailItem = ref(null)

function platformLabel(p) {
  return p === 'ANDROID' ? 'Android' : p === 'WINDOWS' ? 'Windows' : '其它'
}
function platformTagType(p) {
  return p === 'ANDROID' ? 'success' : p === 'WINDOWS' ? 'primary' : 'info'
}
function platformClass(p) {
  return p === 'ANDROID' ? 'is-android' : p === 'WINDOWS' ? 'is-win' : 'is-other'
}
function fmtSize(n) {
  if (!n) return '—'
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(0) + ' KB'
  return (n / 1024 / 1024).toFixed(1) + ' MB'
}

function openDetail(s) {
  detailItem.value = s
  detailOpen.value = true
}

let loadSeq = 0
async function load() {
  const seq = ++loadSeq   // 连续筛选/回车搜索时，慢的旧响应不得覆盖新结果
  loading.value = true
  try {
    const resp = await listSoftware({ keyword: keyword.value.trim(), platform: platform.value, category: category.value })
    if (seq !== loadSeq) return
    const list = Array.isArray(resp) ? resp : (resp?.data || [])
    rows.value = Array.isArray(list) ? list : []
    // 保留全量分类集合：切到某一个分类后不能把其它分类按钮刷没
    const found = rows.value.map((s) => s.category).filter(Boolean)
    if (!category.value && !keyword.value.trim() && !platform.value) {
      allCategories.value = [...new Set(found)]
    } else if (found.length) {
      allCategories.value = [...new Set([...allCategories.value, ...found])]
    }
  } catch (e) {
    if (seq === loadSeq) ElMessage.error(e.response?.data?.error || '加载失败')
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}
onMounted(load)

function download(s) {
  // 走 302 下载接口（累计下载量，浏览器随后请求真实文件）
  s.downloadCount = (s.downloadCount || 0) + 1
  window.open(resolveUrl(`/api/software/${s.id}/download`), '_blank', 'noopener,noreferrer')
}
</script>

<style scoped>
.software-store { max-width: 1120px; margin: 0 auto; padding: 24px 16px 40px; }
.hero { display: flex; justify-content: space-between; align-items: flex-end; gap: 12px; margin-bottom: 18px; flex-wrap: wrap; }
.hero h2 { margin: 0 0 6px; font-size: 22px; color: var(--el-text-color-primary); }
.hero p { margin: 0; color: var(--el-text-color-secondary); font-size: 13px; }
.hero-stat { font-size: 12.5px; color: var(--el-text-color-secondary); }
.hero-stat b { color: var(--el-color-primary); font-size: 15px; }

.filters { display: flex; gap: 10px; flex-wrap: wrap; margin-bottom: 18px; align-items: center; }
.grid-wrap { min-height: 180px; }
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(272px, 1fr)); gap: 14px; }
.card {
  border: 1px solid var(--el-border-color-lighter); border-radius: 14px; padding: 16px;
  background: var(--el-bg-color); display: flex; flex-direction: column; gap: 10px;
  cursor: pointer; transition: transform .16s ease, box-shadow .16s ease, border-color .16s ease;
}
.card:hover {
  transform: translateY(-2px);
  border-color: var(--el-color-primary-light-5);
  box-shadow: 0 8px 22px -12px rgba(15, 23, 42, .14);
}
.top { display: flex; gap: 12px; align-items: center; }
.icon { width: 46px; height: 46px; border-radius: 12px; flex: none; }
.icon.lg { width: 58px; height: 58px; border-radius: 14px; }
.icon.placeholder {
  display: grid; place-items: center; font-weight: 700; font-size: 18px; color: #fff;
}
.icon.lg.placeholder { font-size: 23px; }
.icon.placeholder.is-android { background: linear-gradient(135deg, #34d399, #059669); }
.icon.placeholder.is-win { background: linear-gradient(135deg, #60a5fa, #3b6fe0); }
.icon.placeholder.is-other { background: linear-gradient(135deg, #a78bfa, #6366f1); }

.meta { min-width: 0; flex: 1; }
.name { font-weight: 600; font-size: 14.5px; color: var(--el-text-color-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tags { display: flex; gap: 6px; align-items: center; margin-top: 4px; font-size: 11.5px; color: var(--el-text-color-secondary); flex-wrap: wrap; }
.summary {
  margin: 0; font-size: 12.5px; line-height: 1.55; color: var(--el-text-color-secondary);
  min-height: 38px; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden;
}
.foot { display: flex; justify-content: space-between; align-items: center; margin-top: auto; padding-top: 6px; border-top: 1px solid var(--el-border-color-extra-light); }
.dl { display: inline-flex; align-items: center; gap: 6px; font-size: 11.5px; color: var(--el-text-color-secondary); }
.cat-pill { padding: 1px 7px; border-radius: 999px; background: var(--el-fill-color-light); color: var(--el-text-color-regular); font-size: 11px; }

.detail { display: flex; flex-direction: column; gap: 14px; }
.detail-hd { display: flex; gap: 14px; align-items: center; }
.detail-meta { min-width: 0; flex: 1; }
.detail-title { display: flex; align-items: center; gap: 8px; font-size: 17px; font-weight: 600; color: var(--el-text-color-primary); }
.detail-sub { display: flex; gap: 12px; flex-wrap: wrap; margin-top: 5px; font-size: 12px; color: var(--el-text-color-secondary); }
.detail-summary { font-size: 13.5px; line-height: 1.65; color: var(--el-text-color-regular); padding: 10px 12px; border-radius: 10px; background: var(--el-fill-color-lighter); }
.detail-label { font-size: 12.5px; font-weight: 600; color: var(--el-text-color-primary); margin-bottom: 6px; }
.detail-pre {
  margin: 0; padding: 10px 12px; border-radius: 10px; background: var(--el-fill-color-lighter);
  font-family: inherit; font-size: 13px; line-height: 1.7; color: var(--el-text-color-regular);
  white-space: pre-wrap; word-break: break-word; max-height: 240px; overflow: auto;
}

html.dark .card:hover { box-shadow: 0 8px 24px -10px rgba(0, 0, 0, .5); }
</style>
