<script setup>
import { ref, computed } from 'vue'
import { filterMentionCandidates } from '../utils/mention'

const props = defineProps({
  candidates: { type: Array, default: () => [] },
  query: { type: String, default: '' },
  searchable: { type: Boolean, default: false },
  inline: { type: Boolean, default: false },
})
const emit = defineEmits(['select'])

const kw = ref('')
const shown = computed(() => filterMentionCandidates(props.candidates, props.searchable ? kw.value : props.query))

function pick(u) {
  emit('select', u.username)
  kw.value = ''
}
</script>

<template>
  <div class="mp" :class="{ 'mp-inline': inline }">
    <div v-if="searchable" class="mp-search">
      <input v-model="kw" class="mp-ipt" type="text" placeholder="搜索用户名或昵称…" />
    </div>
    <div v-if="inline" class="mp-bar">
      <span class="mp-hint">@ 提及：</span>
      <button v-for="u in shown.slice(0, 8)" :key="u.username" type="button" class="mp-chip"
              @mousedown.prevent @click="pick(u)">
        <span class="mp-chip-n">{{ u.displayName || u.username }}</span>
        <span v-if="u.displayName" class="mp-chip-u">@{{ u.username }}</span>
        <span v-if="u.tag" class="mp-tag">{{ u.tag }}</span>
      </button>
      <span v-if="!shown.length" class="mp-empty-inline">无匹配成员，可继续手动输入</span>
    </div>
    <div v-else class="mp-list">
      <button v-for="u in shown" :key="u.username" type="button" class="mp-item"
              @mousedown.prevent @click="pick(u)">
        <img v-if="u.avatar" :src="u.avatar" alt="" class="mp-av" />
        <span v-else class="mp-av mp-av-t">{{ (u.displayName || u.username).slice(0, 1).toUpperCase() }}</span>
        <span class="mp-meta">
          <span class="mp-name">{{ u.displayName || u.username }}</span>
          <span class="mp-user">@{{ u.username }}</span>
        </span>
        <span v-if="u.tag" class="mp-tag">{{ u.tag }}</span>
      </button>
      <div v-if="!shown.length" class="mp-empty">
        {{ candidates.length ? '无匹配成员' : '暂无可提及成员，也可直接输入 @用户名' }}
      </div>
    </div>
  </div>
</template>

<style scoped>
.mp-search { padding: 2px 0 8px; }
.mp-ipt {
  width: 100%; box-sizing: border-box; height: 32px; padding: 0 10px;
  border: 1px solid var(--el-border-color, #dce3ef); border-radius: 7px;
  background: var(--el-fill-color-blank, #fff); color: var(--el-text-color-primary, #1e293b);
  font-size: 12.5px; outline: none;
}
.mp-ipt:focus { border-color: var(--el-color-primary, #4f46e5); }
.mp-list { max-height: 220px; overflow-y: auto; display: flex; flex-direction: column; gap: 2px; }
.mp-item {
  display: flex; align-items: center; gap: 8px; width: 100%; text-align: left;
  padding: 6px 8px; border: 0; border-radius: 7px; background: transparent;
  cursor: pointer; color: inherit; font-family: inherit;
}
.mp-item:hover { background: var(--el-fill-color-light, #f3f6fb); }
.mp-av {
  width: 24px; height: 24px; border-radius: 50%; object-fit: cover; flex: none;
}
.mp-av-t {
  display: inline-flex; align-items: center; justify-content: center;
  background: var(--el-color-primary-light-8, #e0e7ff); color: var(--el-color-primary, #4f46e5);
  font-size: 11.5px; font-weight: 600;
}
.mp-meta { flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3; }
.mp-name { font-size: 13px; font-weight: 500; color: var(--el-text-color-primary, #1e293b); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mp-user { font-size: 11px; color: var(--el-text-color-secondary, #64748b); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mp-tag {
  flex: none; font-size: 10.5px; padding: 1px 6px; border-radius: 999px;
  background: var(--el-color-primary-light-9, #eef2ff); color: var(--el-color-primary, #4f46e5);
}
.mp-empty { padding: 14px 8px; text-align: center; font-size: 12px; color: var(--el-text-color-secondary, #94a3b8); }

.mp-inline { margin-top: 6px; }
.mp-bar {
  display: flex; flex-wrap: wrap; align-items: center; gap: 6px;
  padding: 6px 8px; border-radius: 8px;
  background: var(--el-fill-color-light, #f5f7fb);
  border: 1px solid var(--el-border-color-lighter, #e5e9f2);
}
.mp-hint { font-size: 11.5px; color: var(--el-text-color-secondary, #64748b); }
.mp-chip {
  display: inline-flex; align-items: center; gap: 4px;
  padding: 3px 8px; border-radius: 999px;
  border: 1px solid var(--el-border-color, #dce3ef);
  background: var(--el-bg-color, #fff); color: var(--el-text-color-primary, #1e293b);
  font-size: 12px; cursor: pointer; font-family: inherit;
}
.mp-chip:hover { border-color: var(--el-color-primary, #4f46e5); color: var(--el-color-primary, #4f46e5); }
.mp-chip-u { font-size: 11px; color: var(--el-text-color-secondary, #64748b); }
.mp-empty-inline { font-size: 11.5px; color: var(--el-text-color-secondary, #94a3b8); }
</style>
