<script setup>
import { ref, computed, watch } from 'vue'
import { Bell } from '@element-plus/icons-vue'

// 由父组件（Home）传入公告列表；本组件渲染单行紧凑横条（可展开详情）+ 置顶居中弹窗
const props = defineProps({
  items: { type: Array, default: () => [] }
})
const emit = defineEmits(['close'])

const pinnedVisible = ref(false)

// 仅在「刚登录」时弹置顶公告：登录动作会写入 sessionStorage['kb_just_logged_in']，
// 首页公告组件读到该标记且存在置顶公告才弹，弹完即清该标记。
const JUST_LOGIN_KEY = 'kb_just_logged_in'

const pinnedList = computed(() => (props.items || []).filter((a) => a.pinned))
const leadItem = computed(() => (props.items || [])[0] || null)

const expanded = ref(false)
const canExpand = computed(() => {
  const list = props.items || []
  if (list.length > 1) return true
  const first = list[0]
  if (!first) return false
  const content = String(first.content || '')
  return content.length > 48 || content.includes('\n') || URL_RE.test(content)
})

const URL_RE = /(https?:\/\/[^\s，。；、）)】》"'<>]+)/g
const DL_EXT_RE = /\.(zip|rar|7z|tar|gz|tgz|bz2|xz|exe|msi|deb|rpm|dmg|pkg|apk|iso|img|gho|vsix|jar|war|pdf|docx?|xlsx?|pptx?|txt|md|whl|bin|cab|msp|msu)(?=[?#]|$)/i
const DL_HOST_RE = /(^|\.)(download|dl|files|get)\d*\./i
function isDownloadUrl(u) {
  let host = '', path = u.split('?')[0]
  try { const p = new URL(u); host = p.hostname; path = p.pathname } catch { /* ignore */ }
  if (DL_EXT_RE.test(path)) return true
  if (DL_HOST_RE.test(host)) return true
  return /download|下载/i.test(path)
}
function segContent(text) {
  if (!text) return []
  const segs = []
  let last = 0, m, linkNo = 0
  URL_RE.lastIndex = 0
  while ((m = URL_RE.exec(text))) {
    if (m.index > last) segs.push({ t: 'x', v: text.slice(last, m.index) })
    segs.push({ t: 'a', v: m[0], no: ++linkNo, dl: isDownloadUrl(m[0]) })
    last = m.index + m[0].length
  }
  if (last < text.length) segs.push({ t: 'x', v: text.slice(last) })
  return segs
}

function previewText(text) {
  return String(text || '').replace(/\s+/g, ' ').trim()
}

const onCloseCard = () => {
  expanded.value = false
  emit('close')
}

watch(pinnedList, (list) => {
  if (!list.length) return
  if (sessionStorage.getItem(JUST_LOGIN_KEY)) {
    pinnedVisible.value = true
    sessionStorage.removeItem(JUST_LOGIN_KEY)
  } else {
    sessionStorage.removeItem(JUST_LOGIN_KEY)
  }
}, { immediate: true })

const closePinned = () => {
  pinnedVisible.value = false
  sessionStorage.removeItem(JUST_LOGIN_KEY)
}
</script>

<template>
  <div>
    <!-- 单行紧凑公告横条：不占独立侧栏列，点击可就地展开全部公告与链接 -->
    <div v-if="items.length" class="ann-strip" :class="{ 'is-pinned': leadItem?.pinned, 'is-open': expanded }">
      <div class="ann-strip-bar" @click="canExpand && (expanded = !expanded)">
        <el-icon class="ann-head-ic" :size="15"><Bell /></el-icon>
        <span v-if="leadItem?.pinned" class="ann-pin">置顶</span>
        <span class="ann-lead-title">{{ leadItem?.title || '站点公告' }}</span>
        <span v-if="leadItem?.content && !expanded" class="ann-lead-preview">{{ previewText(leadItem.content) }}</span>
        <span v-if="items.length > 1 && !expanded" class="ann-count">共 {{ items.length }} 条</span>
        <button v-if="canExpand" class="ann-expand" type="button" @click.stop="expanded = !expanded">
          {{ expanded ? '收起' : '详情' }}
        </button>
        <button class="ann-close" type="button" title="关闭公告" aria-label="关闭公告" @click.stop="onCloseCard">×</button>
      </div>

      <div v-if="expanded" class="ann-drawer">
        <div
          v-for="item in items"
          :key="item.id"
          :class="['announcement-item', { pinned: item.pinned }]"
        >
          <div class="ann-body">
            <div class="ann-title-row">
              <span v-if="item.pinned" class="ann-pin">置顶</span>
              <span class="ann-title">{{ item.title }}</span>
            </div>
            <div v-if="item.content" class="ann-content">
              <template v-for="(sg, i) in segContent(item.content)" :key="i">
                <a v-if="sg.t === 'a'" class="ann-link" :class="{ dl: sg.dl }" :href="sg.v" target="_blank" rel="noopener"
                   :title="sg.v">{{ sg.v }}</a>
                <span v-else>{{ sg.v }}</span>
              </template>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- 置顶公告：居中悬浮弹窗（登录时弹出，保留原有交互） -->
    <el-dialog
      v-model="pinnedVisible"
      class="ann-pinned-dialog"
      width="480px"
      align-center
      :show-close="false"
    >
      <template #header>
        <div class="ann-pinned-head">
          <el-icon class="ann-pinned-bell"><Bell /></el-icon>
          <span>重要公告</span>
        </div>
      </template>
      <div class="ann-pinned-list">
        <div v-for="a in pinnedList" :key="a.id" class="ann-pinned-card">
          <div class="ann-pinned-title">{{ a.title }}</div>
          <div v-if="a.content" class="ann-pinned-content">{{ a.content }}</div>
        </div>
      </div>
      <template #footer>
        <el-button type="primary" @click="closePinned">我知道了</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ann-strip {
  margin: 8px 0 4px;
  border: 1px solid #e5e7eb;
  border-radius: 10px;
  background: #f8fafc;
  overflow: hidden;
  transition: border-color .15s, background-color .15s;
}
.ann-strip.is-pinned {
  background: #fffbeb;
  border-color: #fde68a;
}
.ann-strip-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 38px;
  padding: 6px 12px;
  cursor: pointer;
}
.ann-head-ic {
  color: #d97706;
  flex-shrink: 0;
}
.ann-pin {
  display: inline-block;
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 4px;
  background: #ef4444;
  color: #fff;
  font-size: 11px;
  font-weight: 600;
  line-height: 16px;
}
.ann-lead-title {
  flex-shrink: 0;
  max-width: 42%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13.5px;
  font-weight: 600;
  color: #1e293b;
}
.ann-lead-preview {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
  color: #64748b;
}
.ann-count {
  flex-shrink: 0;
  padding: 1px 7px;
  border-radius: 999px;
  background: rgba(15, 23, 42, .06);
  color: #475569;
  font-size: 11.5px;
}
.ann-expand {
  margin-left: auto;
  flex-shrink: 0;
  border: none;
  background: transparent;
  font-size: 12.5px;
  color: var(--el-color-primary);
  cursor: pointer;
  padding: 2px 4px;
}
.ann-expand:hover { text-decoration: underline; }
.ann-close {
  margin-left: auto;
  flex-shrink: 0;
  border: none;
  background: transparent;
  font-size: 18px;
  line-height: 1;
  color: #94a3b8;
  cursor: pointer;
  padding: 0 2px;
  transition: color .15s;
}
.ann-expand + .ann-close { margin-left: 6px; }
.ann-close:hover { color: #ef4444; }

.ann-drawer {
  border-top: 1px solid #e5e7eb;
  background: #fff;
}
.announcement-item {
  padding: 10px 14px;
  border-bottom: 1px solid #f1f5f9;
}
.announcement-item:last-child { border-bottom: none; }
.announcement-item.pinned { background: #fefce8; }
.ann-body { display: flex; flex-direction: column; gap: 4px; line-height: 1.55; color: #334155; }
.ann-title-row { display: flex; align-items: center; gap: 6px; }
.ann-title { font-weight: 600; font-size: 13.5px; color: #0f172a; }
.ann-content { color: #475569; font-size: 13px; white-space: pre-wrap; word-break: break-word; line-height: 1.65; }
.ann-link { color: var(--el-color-primary); font-size: 12.5px; text-decoration: none; word-break: break-all; }
.ann-link:hover { text-decoration: underline; }
.ann-link.dl { color: #059669; }
.ann-link.dl:hover { color: #047857; }

/* 居中弹窗 */
.ann-pinned-head { display: flex; align-items: center; gap: 8px; font-weight: 700; color: #b91c1c; font-size: 16px; }
.ann-pinned-bell { color: #ef4444; }
.ann-pinned-list { display: flex; flex-direction: column; gap: 12px; }
.ann-pinned-card { border: 1px solid #fecaca; background: #fef2f2; border-radius: 10px; padding: 12px 14px; }
.ann-pinned-title { font-weight: 700; color: #991b1b; font-size: 15px; }
.ann-pinned-content { margin-top: 6px; color: #7f1d1d; font-size: 13px; line-height: 1.6; white-space: pre-wrap; }

/* 暗色模式适配 */
html.dark .ann-strip { border-color: #2c2d3a; background: #1a1b24; }
html.dark .ann-strip.is-pinned { background: rgba(250, 204, 21, .08); border-color: rgba(250, 204, 21, .28); }
html.dark .ann-head-ic { color: #fbbf24; }
html.dark .ann-lead-title { color: #e7e7ee; }
html.dark .ann-lead-preview { color: #9aa0ad; }
html.dark .ann-count { background: rgba(255, 255, 255, .08); color: #cbd5e1; }
html.dark .ann-expand { color: var(--el-color-primary-dark-2); }
html.dark .ann-close { color: #8b90a0; }
html.dark .ann-close:hover { color: #f87171; }
html.dark .ann-drawer { border-top-color: #2a2b38; background: #15161e; }
html.dark .announcement-item { border-bottom-color: #242533; }
html.dark .announcement-item.pinned { background: rgba(250, 204, 21, .09); }
html.dark .ann-body { color: #c7c8d4; }
html.dark .ann-title { color: #e7e7ee; }
html.dark .ann-content { color: #9aa0ad; }
html.dark .ann-link { color: var(--el-color-primary-dark-2); }
html.dark .ann-link.dl { color: #6ee7b7; }
html.dark .ann-pinned-head { color: #fca5a5; }
html.dark .ann-pinned-bell { color: #f87171; }
html.dark .ann-pinned-card { border-color: rgba(248, 113, 113, .35); background: rgba(239, 68, 68, .12); }
html.dark .ann-pinned-title { color: #fca5a5; }
html.dark .ann-pinned-content { color: #e8b4b4; }
html.dark .ann-pinned-dialog :deep(.el-dialog__header) { background: var(--el-fill-color-light); border-bottom: 1px solid var(--el-border-color-lighter); margin-right: 0; }
html.dark .ann-pinned-dialog :deep(.el-dialog__body) { background: var(--el-bg-color-overlay); padding-top: 16px; }
html.dark .ann-pinned-dialog :deep(.el-dialog__footer) { background: var(--el-bg-color-overlay); border-top: 1px solid var(--el-border-color-lighter); }

@media (max-width: 640px) {
  .ann-lead-title { max-width: 55%; }
}
</style>
