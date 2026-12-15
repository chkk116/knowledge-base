<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { dmConversations, dmSearchUsers } from '../../api/dm'
import { refreshDmUnread } from '../../store/dm'
import { toDate } from '../../utils/time'

/**
 * 移动端私信会话列表。
 * 入口：消息页顶部「私信」卡片 / 个人主页。
 * 点击进入 /dm/:peerId 聊天页（全屏，隐藏底部 Tab）。
 */
const router = useRouter()
const loading = ref(true)
const convs = ref([])
const kw = ref('')
const newOpen = ref(false)
const newKw = ref('')
const newList = ref([])
const newLoading = ref(false)

const filtered = computed(() => {
  const k = kw.value.trim().toLowerCase()
  if (!k) return convs.value
  return convs.value.filter((c) => (c.name || '').toLowerCase().includes(k) || (c.lastMessage || '').toLowerCase().includes(k))
})

async function openNewDm() {
  newOpen.value = true
  newKw.value = ''
  await searchNewDm()
}
async function searchNewDm() {
  newLoading.value = true
  try {
    const { data } = await dmSearchUsers(newKw.value)
    newList.value = data || []
  } catch {
    newList.value = []
  } finally {
    newLoading.value = false
  }
}
function pickNewUser(u) {
  newOpen.value = false
  router.push('/dm/' + u.id)
}

function fmtTime(t) {
  if (!t) return ''
  const d = toDate(t)
  if (Number.isNaN(d.getTime())) return ''
  const diff = Date.now() - d.getTime()
  if (diff < 60000) return '刚刚'
  if (diff < 3600000) return Math.floor(diff / 60000) + ' 分钟前'
  if (diff < 86400000) return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  if (diff < 86400000 * 7) return Math.floor(diff / 86400000) + ' 天前'
  return `${d.getMonth() + 1}/${d.getDate()}`
}

const preview = (s) => String(s || '').replace(/\[\[(e|t):[A-Za-z0-9_-]+\]\]/g, '[表情]')

function open(c) {
  router.push('/dm/' + c.peerId)
}

onMounted(async () => {
  try {
    const { data } = await dmConversations()
    convs.value = data || []
  } catch (e) {
    convs.value = []
  } finally {
    loading.value = false
  }
  refreshDmUnread().catch(() => {})
})
</script>

<template>
  <div class="dm-list">
    <div class="m-header">
      <button class="back" type="button" aria-label="返回" @click="router.back()">
        <el-icon :size="18"><ArrowLeft /></el-icon>
      </button>
      <div class="m-title">私信</div>
      <span class="spacer" />
      <button class="act-btn" type="button" aria-label="发起私信" @click="openNewDm">
        <el-icon :size="17"><EditPen /></el-icon>
      </button>
    </div>

    <div class="search-wrap">
      <el-input v-model="kw" size="small" placeholder="搜索会话或消息" clearable>
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
    </div>

    <div class="body">
      <div v-if="loading" class="m-card">
        <div v-for="i in 5" :key="i" style="padding:14px;display:flex;gap:12px">
          <div class="m-skel" style="width:42px;height:42px;border-radius:12px;flex:none"></div>
          <div style="flex:1">
            <div class="m-skel" style="height:15px;width:45%"></div>
            <div class="m-skel" style="height:12px;width:75%;margin-top:8px"></div>
          </div>
        </div>
      </div>

      <div v-else-if="filtered.length" class="m-card">
        <button v-for="c in filtered" :key="c.peerId" class="m-row conv" type="button" @click="open(c)">
          <el-avatar :size="42" :src="c.avatar || undefined">{{ (c.name || '?').slice(0, 1) }}</el-avatar>
          <span class="m-row-body">
            <span class="conv-top">
              <span class="conv-name">{{ c.name }}</span>
              <span class="conv-time">{{ fmtTime(c.lastAt) }}</span>
            </span>
            <span class="conv-bot">
              <span class="conv-msg">{{ c.lastFromMe ? '我：' : '' }}{{ preview(c.lastMessage) }}</span>
              <span v-if="c.unread" class="conv-badge">{{ c.unread > 99 ? '99+' : c.unread }}</span>
            </span>
          </span>
        </button>
      </div>

      <div v-else class="m-card">
        <div class="m-empty">
          <span class="ico"><el-icon :size="30"><ChatDotRound /></el-icon></span>
          <div>{{ kw ? '没有匹配的会话' : '还没有私信' }}</div>
          <p class="tip">{{ kw ? '换个关键词试试' : '点右上角按钮或在作者主页发起私信' }}</p>
        </div>
      </div>
    </div>

    <el-dialog v-model="newOpen" title="发起私信" width="90%" align-center>
      <el-input v-model="newKw" size="small" placeholder="搜索用户名或昵称" clearable @input="searchNewDm" @keyup.enter="searchNewDm">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <div class="new-list">
        <div v-if="newLoading" class="new-hint">搜索中…</div>
        <div v-else-if="!newList.length" class="new-hint">没有匹配的用户</div>
        <button v-for="u in newList" :key="u.id" type="button" class="new-item" @click="pickNewUser(u)">
          <el-avatar :size="32" :src="u.avatar || undefined">{{ (u.displayName || u.username || '?').slice(0, 1) }}</el-avatar>
          <span class="new-info">
            <span class="new-nm">{{ u.displayName || u.username }}</span>
            <span class="new-sub">@{{ u.username }}</span>
          </span>
        </button>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.dm-list { min-height: 100%; background: var(--m-bg); }
.m-header { display: flex; align-items: center; gap: 6px; }
.back {
  width: 32px; height: 32px; border: 0; background: transparent; color: var(--m-text);
  display: inline-flex; align-items: center; justify-content: center; border-radius: 10px; cursor: pointer;
}
.back:active { background: var(--m-border); }
.act-btn {
  width: 32px; height: 32px; border: 0; background: transparent; color: var(--m-primary);
  display: inline-flex; align-items: center; justify-content: center; border-radius: 10px; cursor: pointer;
}
.act-btn:active { background: var(--m-border); }
.spacer { flex: 1; }
.search-wrap { padding: 0 16px 10px; }
.body { padding: 0 16px 16px; }
.new-list { margin-top: 10px; max-height: 280px; overflow-y: auto; display: flex; flex-direction: column; gap: 2px; }
.new-hint { padding: 20px; text-align: center; font-size: 12.5px; color: var(--m-text-dim); }
.new-item {
  width: 100%; border: 0; background: transparent; padding: 8px 6px; border-radius: 8px;
  display: flex; align-items: center; gap: 10px; text-align: left; cursor: pointer;
}
.new-item:active { background: var(--m-border); }
.new-info { display: flex; flex-direction: column; min-width: 0; }
.new-nm { font-size: 13.5px; font-weight: 500; color: var(--m-text); }
.new-sub { font-size: 11px; color: var(--m-text-dim); }

.conv { align-items: center; }
.conv-top { display: flex; align-items: baseline; gap: 8px; }
.conv-name { flex: 1; font-size: 15px; font-weight: 600; color: var(--m-text); }
.conv-time { flex: none; font-size: 11.5px; color: var(--m-text-dim); }
.conv-bot { display: flex; align-items: center; gap: 8px; margin-top: 3px; }
.conv-msg {
  flex: 1; min-width: 0; font-size: 13px; color: var(--m-text-sub);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.conv-badge {
  flex: none; min-width: 17px; height: 17px; padding: 0 5px; border-radius: 9px;
  background: #ef4444; color: #fff; font-size: 10.5px; line-height: 17px; font-weight: 600; text-align: center;
}
.tip { margin: 6px 0 0; font-size: 12px; color: var(--m-text-dim); }
</style>
