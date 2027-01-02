<script setup>
import { ref, computed, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, Close, Document, UserFilled, Refresh } from '@element-plus/icons-vue'
import { useRouter, useRoute } from 'vue-router'
import { listPending, approveDoc, rejectDoc, listPendingAvatars, approveAvatar, rejectAvatar } from '../../api/admin'
import { useAuthStore } from '../../store/auth'
import { errMsg } from '../../utils/errMsg'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const canDocs = computed(() => auth.isAdmin || auth.hasPerm('DOC_REVIEW'))
const canAvatars = computed(() => auth.isAdmin || auth.hasPerm('AVATAR_REVIEW'))
const activeTab = ref('docs')

/* ---------- 文章审核 ---------- */
const items = ref([])
const loading = ref(true)
let docsInFlight = false   // N126：初值 true，首帧不闪「暂无数据」；各页 load() 都有 finally 复位
const loadFailed = ref(false)
const docsLoaded = ref(false)

const fmt = (t) => (t ? String(t).replace('T', ' ').slice(0, 16) : '—')
const loadDocs = async () => {
  if (docsInFlight) return
  docsInFlight = true
  loading.value = true
  loadFailed.value = false
  try {
    const { data } = await listPending()
    items.value = Array.isArray(data) ? data : (Array.isArray(data?.content) ? data.content : [])
    docsLoaded.value = true
  } catch (e) {
    loadFailed.value = true
    ElMessage.error(errMsg(e, '加载失败'))
  } finally {
    docsInFlight = false
    loading.value = false
  }
}

const approve = async (d) => {
  try {
    await approveDoc(d.id)
    ElMessage.success('已通过，帖子已公开')
    await loadDocs()
  } catch (e) {
    ElMessage.error(errMsg(e, '操作失败'))
  }
}
const reject = async (d) => {
  try {
    const r = await ElMessageBox.prompt('请填写驳回理由（将退回作者草稿，作者可见，必填）', '驳回审核 · ' + (d.title || ''),
      { confirmButtonText: '确定驳回', cancelButtonText: '取消', inputType: 'textarea',
        inputPlaceholder: '例如：内容不完整 / 含敏感词 / 需补充来源',
        inputValidator: (v) => (v && v.trim()) ? true : '请填写驳回理由后再提交' })
    const reason = (r && r.value) ? r.value.trim() : ''
    await rejectDoc(d.id, reason)
    ElMessage.success('已驳回，退回作者草稿')
    await loadDocs()
  } catch (e) {
    if (e === 'cancel' || e?.action === 'cancel') return
    ElMessage.error(errMsg(e, '操作失败'))
  }
}

/* ---------- 头像审核 ---------- */
const avatars = ref([])
const loadingAv = ref(false)
let avatarsInFlight = false
const loadAvFailed = ref(false)
const avatarsLoaded = ref(false)

const loadAvatars = async () => {
  if (avatarsInFlight) return
  avatarsInFlight = true
  loadingAv.value = true
  loadAvFailed.value = false
  try {
    const { data } = await listPendingAvatars()
    avatars.value = Array.isArray(data) ? data : (Array.isArray(data?.content) ? data.content : [])
    avatarsLoaded.value = true
  } catch (e) {
    loadAvFailed.value = true
    ElMessage.error(errMsg(e, '加载失败'))
  } finally {
    avatarsInFlight = false
    loadingAv.value = false
  }
}

const approveAv = async (row) => {
  try {
    await approveAvatar(row.id)
    ElMessage.success('已通过，新头像已生效')
    await loadAvatars()
  } catch (e) {
    ElMessage.error(errMsg(e, '操作失败'))
  }
}
const rejectAv = async (row) => {
  try {
    await ElMessageBox.confirm(
      '驳回后该用户沿用原头像，其重新提交会再次进入待审。确定驳回 ' + (row.displayName || row.username) + ' 的新头像？',
      '驳回头像',
      { confirmButtonText: '确定驳回', cancelButtonText: '取消', type: 'warning' })
    await rejectAvatar(row.id)
    ElMessage.success('已驳回，沿用原头像')
    await loadAvatars()
  } catch (e) {
    if (e === 'cancel' || e?.action === 'cancel') return
    ElMessage.error(errMsg(e, '操作失败'))
  }
}

const onTabChange = (tab) => {
  if (tab === 'docs' && canDocs.value && !docsLoaded.value) loadDocs()
  if (tab === 'avatars' && canAvatars.value && !avatarsLoaded.value) loadAvatars()
}

const refreshCurrent = () => {
  if (activeTab.value === 'avatars') {
    if (canAvatars.value) loadAvatars()
  } else if (canDocs.value) {
    loadDocs()
  }
}

// 各自按权限就绪独立触发首轮拉取：不再用一次性 tabInited 锁死（N192：旧缓存/鉴权晚到时 canDocs 后变 true 也能立即拉取）
watch(canDocs, (ok) => {
  if (ok && !docsLoaded.value) loadDocs()
  else if (!ok) loading.value = false
}, { immediate: true })

watch(canAvatars, (ok) => {
  if (ok && !avatarsLoaded.value && (route.query.tab === 'avatars' || !canDocs.value)) {
    loadAvatars()
  }
}, { immediate: true })

watch([canDocs, canAvatars, () => route.query.tab], ([okDoc, okAv, qTab]) => {
  if (qTab === 'avatars' && okAv) {
    activeTab.value = 'avatars'
    if (!avatarsLoaded.value) loadAvatars()
  } else if (qTab === 'docs' && okDoc) {
    activeTab.value = 'docs'
    if (!docsLoaded.value) loadDocs()
  } else if (activeTab.value === 'docs' && !okDoc && okAv) {
    activeTab.value = 'avatars'
    if (!avatarsLoaded.value) loadAvatars()
  } else if (activeTab.value === 'avatars' && !okAv && okDoc) {
    activeTab.value = 'docs'
    if (!docsLoaded.value) loadDocs()
  }
}, { immediate: true })
</script>

<template>
  <div class="rq-page">
    <div class="page-head">
      <div class="head-icon"><el-icon :size="22"><Document /></el-icon></div>
      <div class="head-text">
        <h2>审核中心</h2>
        <p>帖子审核：通过后公开可见；头像审核：通过后新头像才对外展示</p>
      </div>
      <el-tag v-if="activeTab === 'docs'" type="warning" effect="plain" round>待审核 {{ items.length }} 篇</el-tag>
      <el-tag v-else type="warning" effect="plain" round>待审核 {{ avatars.length }} 个头像</el-tag>
      <el-button size="small" :icon="Refresh" :loading="activeTab === 'docs' ? loading : loadingAv" @click="refreshCurrent">刷新</el-button>
    </div>

    <el-card shadow="never" class="panel">
      <el-tabs v-if="canDocs || canAvatars" v-model="activeTab" @tab-change="onTabChange">
        <!-- 文章审核 -->
        <el-tab-pane v-if="canDocs" name="docs">
          <template #label>
            <span class="tab-label"><el-icon><Document /></el-icon> 帖子审核</span>
          </template>
          <el-table v-stack-table :data="items" v-loading="loading"
            :empty-text="loading ? '加载中…' : (loadFailed ? '加载失败，请点击右上角刷新重试' : '没有待审核的帖子 🎉')">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column label="标题" min-width="260">
              <template #default="{ row }">
                <span class="link" @click="router.push('/post/' + row.id)">{{ row.title }}</span>
              </template>
            </el-table-column>
            <el-table-column label="作者" width="140">
              <template #default="{ row }">{{ row.ownerName || ('#' + row.ownerId) }}</template>
            </el-table-column>
            <el-table-column label="提交时间" width="170">
              <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="180">
              <template #default="{ row }">
                <el-button size="small" type="success" :icon="Check" @click="approve(row)">通过</el-button>
                <el-button size="small" type="danger" plain :icon="Close" @click="reject(row)">驳回</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 头像审核 -->
        <el-tab-pane v-if="canAvatars" name="avatars" lazy>
          <template #label>
            <span class="tab-label"><el-icon><UserFilled /></el-icon> 头像审核</span>
          </template>
          <el-table :data="avatars" v-loading="loadingAv"
            :empty-text="loadingAv ? '加载中…' : (loadAvFailed ? '加载失败，请点击右上角刷新重试' : '没有待审核的头像 🎉')">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column label="用户" width="150">
              <template #default="{ row }">
                <span>{{ row.displayName }}</span>
                <span class="sub">{{ row.username }}</span>
              </template>
            </el-table-column>
            <el-table-column label="当前头像" width="110" align="center">
              <template #default="{ row }">
                <img v-if="row.avatar" :src="row.avatar" class="av-thumb old" alt="当前头像" />
                <span v-else class="av-default">默认</span>
              </template>
            </el-table-column>
            <el-table-column label="待审新头像" width="110" align="center">
              <template #default="{ row }">
                <img :src="row.avatarPending" class="av-thumb new" alt="待审头像" />
              </template>
            </el-table-column>
            <el-table-column label="待审地址" min-width="200">
              <template #default="{ row }">
                <span class="av-url">{{ row.avatarPending }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="180">
              <template #default="{ row }">
                <el-button size="small" type="success" :icon="Check" @click="approveAv(row)">通过</el-button>
                <el-button size="small" type="danger" plain :icon="Close" @click="rejectAv(row)">驳回</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<style scoped>
.page-head { display: flex; align-items: center; gap: 14px; margin-bottom: 18px; flex-wrap: wrap; }
.head-icon {
  width: 46px; height: 46px; border-radius: 12px; display: flex; align-items: center; justify-content: center;
  background: #fef3c7; color: #d97706; flex-shrink: 0;
}
.head-text { flex: 1; min-width: 220px; }
.head-text h2 { margin: 0; font-size: 20px; font-weight: 700; color: #1e293b; }
.head-text p { margin: 4px 0 0; font-size: 13px; color: #94a3b8; }
.panel { border-radius: 14px; }
.link { color: var(--el-color-primary); cursor: pointer; }
.link:hover { text-decoration: underline; }
.tab-label { display: inline-flex; align-items: center; gap: 6px; }
.sub { margin-left: 6px; font-size: 12px; color: #94a3b8; }
.av-thumb { width: 52px; height: 52px; border-radius: 50%; object-fit: cover; }
.av-thumb.old { opacity: .65; }
.av-thumb.new { box-shadow: 0 0 0 2px var(--el-color-primary); }
.av-default {
  display: inline-block; padding: 2px 10px; border-radius: 999px; background: #f1f5f9; color: #64748b; font-size: 12px;
}
.av-url { font-size: 12px; color: #94a3b8; word-break: break-all; }

html.dark .head-text h2 { color: var(--el-text-color-primary); }
html.dark .link { color: var(--el-color-primary-dark-2); }
html.dark .av-default { background: #334155; color: #94a3b8; }
html.dark .head-icon { background: rgb(217 119 6 / .2); color: #fcd34d; }
</style>
