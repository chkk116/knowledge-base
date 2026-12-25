<script setup>
import { ref, computed, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useHistoryStore } from '../store/history'
import { fromNow } from '../utils/time'
import PageBar from '../components/PageBar.vue'

const router = useRouter()
const history = useHistoryStore()

const items = computed(() => history.items)
const keyword = ref('')
const filteredItems = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  if (!q) return items.value
  return items.value.filter((h) =>
    String(h.title || '').toLowerCase().includes(q)
    || String(h.category || '').toLowerCase().includes(q)
    || String(h.author || '').toLowerCase().includes(q))
})

// 前端分页：浏览历史多了分页浏览
const currentPage = ref(1)
const pageSize = ref(12)
const total = computed(() => filteredItems.value.length)
const pagedItems = computed(() =>
  filteredItems.value.slice((currentPage.value - 1) * pageSize.value, currentPage.value * pageSize.value)
)
watch(keyword, () => { currentPage.value = 1 })
// 删除单条或搜索变化后当前页可能越界，回退到最后一页
watch(() => filteredItems.value.length, (len) => {
  const maxPage = Math.max(1, Math.ceil(len / pageSize.value))
  if (currentPage.value > maxPage) currentPage.value = maxPage
})

const goPost = (id) => router.push('/post/' + id)
// 清空是破坏性操作且不可恢复，必须二次确认（历史记录无回收站）
const clearAll = async () => {
  try {
    await ElMessageBox.confirm('确定清空全部浏览历史？此操作不可恢复。', '清空浏览历史', {
      type: 'warning', confirmButtonText: '清空', cancelButtonText: '取消',
    })
  } catch { return }
  history.clear()
  ElMessage.success('已清空浏览历史')
}
const rm = (id) => history.remove(id)
</script>

<template>
  <div class="hist">
    <div class="top">
      <h2>浏览历史</h2>
      <div class="top-right" v-if="items.length">
        <el-input v-model="keyword" clearable placeholder="搜索标题、分类或作者…" class="hist-search" size="small" />
        <el-button size="small" text type="danger" @click="clearAll">清空</el-button>
      </div>
    </div>

    <el-empty v-if="!items.length" description="还没有浏览记录，去看看文章吧" />
    <el-empty v-else-if="!filteredItems.length" description="没有匹配的浏览记录">
      <el-button size="small" @click="keyword = ''">清空搜索</el-button>
    </el-empty>

    <ul v-else class="hlist">
      <li v-for="h in pagedItems" :key="h.id" class="hi" @click="goPost(h.id)">
        <div class="ht">
          <span class="title">{{ h.title }}</span>
          <el-popconfirm title="删除这条浏览记录？" confirm-button-text="删除" cancel-button-text="取消"
                         :width="200" @confirm="rm(h.id)">
            <template #reference>
              <button class="x" @click.stop title="删除这条">×</button>
            </template>
          </el-popconfirm>
        </div>
        <div class="hm">
          <span v-if="h.category" class="cat">{{ h.category }}</span>
          <span v-if="h.author" class="au">{{ h.author }}</span>
          <span class="tm">浏览于 {{ fromNow(h.time) }}</span>
          <span class="vw">👁 {{ h.views || 0 }}</span>
        </div>
      </li>
    </ul>

    <PageBar v-if="filteredItems.length" v-model="currentPage" :total="total" :page-size="pageSize" />
  </div>
</template>

<style scoped>
.hist { max-width: 860px; margin: 0 auto; color: #0f172a; }
/* 分页样式由 PageBar 组件提供 */
.top { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 12px; flex-wrap: wrap; }
.top h2 { font-size: 20px; margin: 0; }
.top-right { display: flex; align-items: center; gap: 8px; }
.hist-search { width: 220px; }
.hlist { list-style: none; padding: 0; margin: 0; }
.hi {
  padding: 12px 14px; border: 1px solid #eef2f7; border-radius: 10px;
  margin-bottom: 10px; background: #fff; cursor: pointer; transition: .15s;
}
.hi:hover { border-color: var(--el-color-primary-light-5); box-shadow: 0 2px 8px rgba(var(--el-color-primary-rgb, 99, 102, 241), .08); }
.ht { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.title { font-weight: 600; color: #1e293b; font-size: 15px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.x {
  flex: none; border: none; background: none; color: #94a3b8; cursor: pointer;
  font-size: 18px; line-height: 1; padding: 0 2px;
}
.x:hover { color: #ef4444; }
.hm { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; margin-top: 6px; color: #94a3b8; font-size: 12px; }
.cat { color: var(--el-color-primary); background: var(--el-color-primary-light-9); padding: 1px 8px; border-radius: 10px; }
.au { color: #475569; }

/* 暗色适配 */
html.dark .hist { color: #e7e9ee; }
html.dark .hi { background: #181820; border-color: #2c2c36; }
html.dark .hi:hover { border-color: var(--el-color-primary); }
html.dark .title { color: #e7e9ee; }
html.dark .cat { background: var(--el-color-primary-light-8); color: var(--el-color-primary-dark-2); }
html.dark .au { color: #c2c6d2; }

/* ---------- 响应式布局（断点统一 1024 / 640）---------- */
@media (max-width: 1024px) {
  .hist { max-width: 100%; }
  .hi { padding: 12px 14px; }
}
@media (max-width: 640px) {
  .top { margin-bottom: 10px; }
  .top h2 { font-size: 18px; }
  .hi { padding: 10px 12px; margin-bottom: 8px; }
  .ht { gap: 8px; }
  .title { font-size: 14px; }
  .hm { gap: 8px; font-size: 11px; }
}
</style>
