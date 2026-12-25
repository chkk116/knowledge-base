<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listMyDocs, deleteMyDoc, submitReview, withdrawReview } from '../api/kb'
import PageBar from '../components/PageBar.vue'
import { errMsg } from '../utils/errMsg'
import { fmtDateTime } from '../utils/time'

const route = useRoute()
const router = useRouter()
const docs = ref([])
const loading = ref(true)
const keyword = ref('')
const statusFilter = ref('ALL')

const STATUS_TABS = [
  { key: 'ALL', label: '全部' },
  { key: 'PUBLISHED', label: '已发布' },
  { key: 'PENDING_REVIEW', label: '待审核' },
  { key: 'DRAFT', label: '草稿' },
  { key: 'BLOCKED', label: '已封禁' },
]

const statusCount = computed(() => {
  const m = { ALL: docs.value.length, PUBLISHED: 0, PENDING_REVIEW: 0, DRAFT: 0, BLOCKED: 0 }
  for (const d of docs.value) {
    if (d.status && m[d.status] !== undefined) m[d.status]++
  }
  return m
})

const filteredDocs = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return docs.value.filter((d) => {
    if (statusFilter.value !== 'ALL' && d.status !== statusFilter.value) return false
    if (!q) return true
    return String(d.title || '').toLowerCase().includes(q)
      || String(d.category || '').toLowerCase().includes(q)
      || String(d.rejectReason || '').toLowerCase().includes(q)
  })
})

// 前端分页：帖子多了分页浏览
const qInt = (v) => {
  const x = Number(v)
  return Number.isInteger(x) && x > 0 ? x : 1
}
const currentPage = ref(qInt(route.query.page))
const pageSize = ref(10)
watch([keyword, statusFilter], () => { currentPage.value = 1 })
// 文章页「返回」会重新挂载本组件；页码写进 URL（replace 不新增历史）才能停回原页
watch(currentPage, (p) => {
  const next = { ...route.query }
  if (p > 1) next.page = String(p)
  else delete next.page
  if (String(route.query.page ?? '') === (p > 1 ? String(p) : '')) return
  router.replace({ query: next })
}, { flush: 'post' })
const total = computed(() => filteredDocs.value.length)
const pagedDocs = computed(() =>
  filteredDocs.value.slice((currentPage.value - 1) * pageSize.value, currentPage.value * pageSize.value)
)

const statusText = (s) => {
  if (s === 'BLOCKED') return '已封禁'
  if (s === 'DRAFT') return '草稿'
  if (s === 'PENDING_REVIEW') return '待审核'
  if (s === 'PUBLISHED') return '已发布'
  return '正常'
}

const load = async () => {
  loading.value = true
  try {
    docs.value = (await listMyDocs()).data || []
    // 删除/操作后当前页可能越界，回退到最后一页
    const maxPage = Math.max(1, Math.ceil(filteredDocs.value.length / pageSize.value))
    if (currentPage.value > maxPage) currentPage.value = maxPage
  } catch (e) {
    ElMessage.error(errMsg(e, '加载我的帖子失败'))
  } finally {
    loading.value = false
  }
}

const clearFilter = () => {
  keyword.value = ''
  statusFilter.value = 'ALL'
}

const edit = (d) => router.push('/write/edit/' + d.id)
const goPost = (d) => router.push('/post/' + d.id)

const submit = async (d) => {
  try {
    await submitReview(d.id)
    ElMessage.success('已提交审核，等待管理员通过')
    await load()
  } catch (e) {
    ElMessage.error(errMsg(e, '提交失败'))
  }
}

const withdraw = async (d) => {
  const published = d.status === 'PUBLISHED'
  const tip = published
    ? '撤回《' + d.title + '》？撤回后文章将下架为草稿，其他人不再可见；发布获得的积分会一并扣回，修改后重新提交审核通过即可恢复。'
    : '撤回《' + d.title + '》的审核申请？撤回后将退回草稿，可修改后再次提交。'
  try {
    await ElMessageBox.confirm(tip, published ? '撤回已发布文章' : '撤回审核', { type: 'warning' })
  } catch {
    return
  }
  try {
    await withdrawReview(d.id)
    ElMessage.success(published ? '已下架，退回草稿' : '已撤回，退回草稿')
    await load()
  } catch (e) {
    ElMessage.error(errMsg(e, '撤回失败'))
  }
}

const remove = async (d) => {
  try {
    await ElMessageBox.confirm('确定将《' + d.title + '》移入回收站？可在「回收站」中恢复，超过保留期或手动彻底删除后将永久消失。', '移入回收站', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteMyDoc(d.id)
    ElMessage.success('已移入回收站')
    await load()
  } catch (e) {
    ElMessage.error(errMsg(e, '移入回收站失败'))
  }
}

onMounted(load)
</script>

<template>
  <div class="mp-page" v-loading="loading">
    <div class="mp-head">
      <div class="mp-title-wrap">
        <h2 class="mp-title">我的文章</h2>
        <span class="hint">草稿需「提交审核」后公开；待审核与已发布文章均可撤回草稿继续编辑</span>
      </div>
      <div class="mp-acts">
        <el-button type="primary" @click="router.push('/write')">写文章</el-button>
        <el-button @click="router.push('/recycle')">回收站</el-button>
      </div>
    </div>

    <div v-if="docs.length" class="mp-filters">
      <div class="mp-pills" role="tablist">
        <button
          v-for="t in STATUS_TABS" :key="t.key" type="button"
          class="mp-pill" :class="{ on: statusFilter === t.key }"
          @click="statusFilter = t.key"
        >
          {{ t.label }}<span class="mp-cnt">{{ statusCount[t.key] }}</span>
        </button>
      </div>
      <el-input
        v-model="keyword"
        clearable
        placeholder="搜索标题、分类或驳回理由…"
        class="mp-search"
      />
    </div>

    <el-empty v-if="!loading && !docs.length" description="你还没有发布过帖子">
      <el-button type="primary" size="small" @click="router.push('/write')">写第一篇文章</el-button>
    </el-empty>
    <el-empty v-else-if="!loading && !filteredDocs.length" description="没有符合筛选条件的文章">
      <el-button size="small" @click="clearFilter">清空筛选</el-button>
    </el-empty>

    <el-table v-stack-table v-else-if="filteredDocs.length" :data="pagedDocs" border stripe>
      <el-table-column prop="id" label="ID" width="70"  class-name="stack-hide" />
      <el-table-column prop="title" label="标题" min-width="220">
        <template #default="{ row }">
          <span class="ttl" @click="goPost(row)">{{ row.title }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="category" label="分类" width="110" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'BLOCKED' ? 'danger' : (row.status === 'PENDING_REVIEW' ? 'warning' : (row.status === 'DRAFT' ? 'info' : 'success'))">
            {{ statusText(row.status) }}
          </el-tag>
        </template>
      </el-table-column>
      <!-- 后端是 LocalDateTime 带 6 位小数秒的 ISO 串，直接渲染会把长串折成两行（N67） -->
      <el-table-column label="更新时间" width="150">
        <template #default="{ row }">
          <span>{{ fmtDateTime(row.updatedAt) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="驳回理由" min-width="200">
        <template #default="{ row }">
          <span v-if="row.rejectReason" class="reason">⚠ {{ row.rejectReason }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="280">
        <template #default="{ row }">
          <el-button size="small" @click="edit(row)">编辑</el-button>
          <el-button size="small" type="primary" v-if="row.status === 'DRAFT'" @click="submit(row)">提交</el-button>
          <el-button size="small" v-if="row.status === 'PENDING_REVIEW' || row.status === 'PUBLISHED'" @click="withdraw(row)">撤回</el-button>
          <el-button size="small" @click="router.push('/post/' + row.id + '/versions')">版本</el-button>
          <el-button size="small" type="danger" @click="remove(row)">移回收站</el-button>
        </template>
      </el-table-column>
    </el-table>

    <PageBar v-if="filteredDocs.length" v-model="currentPage" :total="total" :page-size="pageSize" />
  </div>
</template>

<style scoped>
.mp-page { max-width: 1120px; margin: 0 auto; }
.mp-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 14px; flex-wrap: wrap; }
.mp-title-wrap { display: flex; flex-direction: column; gap: 4px; }
.mp-title { margin: 0; font-size: 20px; font-weight: 600; color: var(--kb-txt, #1e293b); }
.mp-acts { display: flex; align-items: center; gap: 8px; flex-shrink: 0; }
.mp-filters { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 14px; flex-wrap: wrap; }
.mp-pills { display: flex; flex-wrap: wrap; gap: 6px; }
.mp-pill {
  display: inline-flex; align-items: center; gap: 5px;
  border: 1px solid var(--kb-line-2, #e2e8f0); background: var(--el-bg-color, #fff);
  color: var(--kb-txt-2, #475569); border-radius: 999px;
  padding: 5px 12px; font-size: 13px; cursor: pointer; transition: .15s;
}
.mp-pill:hover { border-color: var(--el-color-primary); color: var(--el-color-primary); }
.mp-pill.on { background: var(--el-color-primary); border-color: var(--el-color-primary); color: #fff; font-weight: 500; }
.mp-cnt { font-size: 11.5px; opacity: .78; font-variant-numeric: tabular-nums; }
.mp-search { width: 260px; max-width: 100%; }
/* 分页样式由 PageBar 组件提供 */
.hint { color: #94a3b8; font-size: 13px; }
.reason { color: #b45309; font-size: 13px; }
.muted { color: #cbd5e1; }
.ttl { color: var(--el-color-primary); cursor: pointer; font-weight: 500; }
.ttl:hover { text-decoration: underline; }

/* 暗色模式适配（el-table / el-tag 由 Element 暗色变量自动处理，这里只覆盖自定义文字色） */
html.dark .mp-title { color: var(--el-text-color-primary); }
html.dark .mp-pill { background: #1c1d28; border-color: #2e3042; color: #a8b0bd; }
html.dark .mp-pill:hover { border-color: var(--el-color-primary); color: var(--el-color-primary); }
html.dark .mp-pill.on { background: var(--el-color-primary); border-color: var(--el-color-primary); color: #fff; }
html.dark .hint { color: var(--el-text-color-secondary); }
html.dark .reason { color: #fbbf24; }
html.dark .muted { color: var(--el-text-color-placeholder); }
html.dark .ttl { color: var(--el-color-primary-dark-2); }

/* ============================================================
   响应式：顶部操作栏换行（表格横向溢出由 el-table 自带滚动条处理）
   ============================================================ */
@media (max-width: 1024px) {
  .mp-search { width: 100%; }
}

@media (max-width: 640px) {
  .hint { font-size: 12px; line-height: 1.6; }
}
</style>
