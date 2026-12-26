<script setup>
import { toDate } from '../../utils/time'
/**
 * 移动端「积分明细」：余额与收支概览卡 + 对齐后端类型的筛选 + 按天分组分页明细
 * 修复：此前类型筛选误传 DOC_CREATE（后端为 PUBLISH / LOGIN / HOT / COURSE / EXAM / ADJUST / SYSTEM）
 */
import { onMounted, ref, computed } from 'vue'
import { pointsLogPaged } from '../../api/auth'
import { useAuthStore } from '../../store/auth'
import { getLevel } from '../../utils/level'

const auth = useAuthStore()
const loading = ref(true)
const rows = ref([])
const earned = ref(0)
const spent = ref(0)
const total = ref(0)
const page = ref(0)
const pages = ref(1)
const type = ref('')
const SIZE = 20

const TYPES = [
  { v: '', label: '全部' },
  { v: 'LOGIN', label: '每日登录' },
  { v: 'PUBLISH', label: '发布文章' },
  { v: 'HOT', label: '热帖奖励' },
  { v: 'COURSE', label: '课程学习' },
  { v: 'EXAM', label: '考试奖励' },
  { v: 'ADJUST', label: '管理员调整' },
  { v: 'SYSTEM', label: '系统调整' }
]

const TYPE_META = {
  LOGIN:   { label: '登录', color: '#6366f1' },
  PUBLISH: { label: '发文', color: '#16a34a' },
  HOT:     { label: '热帖', color: '#d97706' },
  COURSE:  { label: '课程', color: '#0284c7' },
  EXAM:    { label: '考试', color: '#7c3aed' },
  ADJUST:  { label: '调整', color: '#475569' },
  SYSTEM:  { label: '系统', color: '#64748b' },
}
const typeLabel = (t) => TYPE_META[(t || '').toUpperCase()]?.label || '变动'
const typeColor = (t) => TYPE_META[(t || '').toUpperCase()]?.color || '#64748b'

const levelInfo = computed(() => getLevel(auth.user?.points || 0))
const pad = (n) => String(n).padStart(2, '0')

function dayKey(s) {
  const d = toDate(s)
  if (!d || isNaN(d)) return '较早'
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}
function fmtClock(s) {
  const d = toDate(s)
  if (!d || isNaN(d)) return ''
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`
}

const grouped = computed(() => {
  const map = new Map()
  for (const r of rows.value) {
    const k = dayKey(r.createdAt)
    if (!map.has(k)) map.set(k, [])
    map.get(k).push(r)
  }
  return Array.from(map, ([day, items]) => ({ day, items }))
})

async function load(reset = true) {
  if (reset) { page.value = 0 }
  loading.value = true
  try {
    const r = await pointsLogPaged(page.value, SIZE, type.value).then((x) => x.data || x).catch(() => null)
    const content = (r && r.content) || []
    rows.value = reset ? content : [...rows.value, ...content]
    if (r) { earned.value = r.earned || 0; spent.value = r.spent || 0; total.value = r.total || 0; pages.value = r.pages || 1 }
  } finally { loading.value = false }
}
function pickType(v) { type.value = v; load(true) }
function more() { if (page.value + 1 < pages.value) { page.value++; load(false) } }

onMounted(() => load(true))
</script>

<template>
  <div class="pts">
    <div class="m-header">
      <div>
        <div class="m-title">积分明细</div>
        <div class="m-sub">共 {{ total }} 条流水 · 实时入账</div>
      </div>
    </div>

    <div class="body">
      <div class="sum">
        <div class="s-bal">
          <div class="s-num">{{ auth.user?.points ?? 0 }}</div>
          <div class="s-lbl">当前积分 · Lv{{ levelInfo.level }}</div>
        </div>
        <div class="s-side">
          <div class="s-item"><i>累计获得</i><span class="up">+{{ earned }}</span></div>
          <div class="s-item"><i>累计支出</i><span class="down">-{{ spent }}</span></div>
          <div class="s-item"><i>净结余</i><span>{{ earned - spent }}</span></div>
        </div>
      </div>

      <div class="cats">
        <button v-for="t in TYPES" :key="t.v" class="cat" :class="{ on: type === t.v }" @click="pickType(t.v)">{{ t.label }}</button>
      </div>

      <div class="m-card list-card">
        <div v-if="loading && !rows.length" style="padding:14px"><div class="m-skel" style="height:80px"></div></div>
        <div v-else-if="rows.length">
          <template v-for="g in grouped" :key="g.day">
            <div class="day-hd">{{ g.day }} · {{ g.items.length }} 笔</div>
            <div v-for="r in g.items" :key="r.id" class="row">
              <span class="tbadge" :style="{ background: typeColor(r.type) + '1a', color: typeColor(r.type) }">
                {{ typeLabel(r.type) }}
              </span>
              <span class="r-main">
                <span class="r-reason">{{ r.reason || typeLabel(r.type) }}</span>
                <span class="r-time">{{ fmtClock(r.createdAt) }}</span>
              </span>
              <span class="r-right">
                <span class="r-delta" :class="{ up: r.delta > 0, down: r.delta < 0 }">{{ r.delta > 0 ? '+' + r.delta : r.delta }}</span>
                <span class="r-bal">余 {{ r.balance }}</span>
              </span>
            </div>
          </template>
          <button v-if="page + 1 < pages" class="more" :disabled="loading" @click="more">{{ loading ? '加载中…' : '加载更多' }}</button>
        </div>
        <div v-else class="m-empty">
          <span class="ico"><el-icon :size="30"><Coin /></el-icon></span>
          <div>暂无积分记录</div>
        </div>
      </div>
    </div>
    <div style="height:16px"></div>
  </div>
</template>

<style scoped>
.pts { min-height: 100%; }
.body { padding: 0 16px; }
.sum {
  display: flex; align-items: center; gap: 16px;
  background: linear-gradient(135deg, #f59e0b, #ea580c); color: #fff;
  border-radius: var(--m-radius-lg); padding: 18px 20px;
  box-shadow: 0 8px 20px rgba(234,88,12,.26);
}
.s-bal { text-align: left; padding-right: 12px; border-right: 1px solid rgba(255,255,255,.25); }
.s-num { font-size: 32px; font-weight: 800; line-height: 1; font-variant-numeric: tabular-nums; }
.s-lbl { font-size: 11.5px; opacity: .9; margin-top: 5px; white-space: nowrap; }
.s-side { flex: 1; display: flex; flex-direction: column; gap: 6px; }
.s-item { display: flex; justify-content: space-between; font-size: 12.5px; font-variant-numeric: tabular-nums; }
.s-item i { font-style: normal; opacity: .88; }
.s-item span { font-weight: 700; }

.cats { display: flex; gap: 7px; overflow-x: auto; padding: 12px 0 8px; }
.cats::-webkit-scrollbar { display: none; }
.cat {
  flex: none; border: 1px solid var(--m-border); background: var(--m-card); color: var(--m-text-sub);
  font-size: 12px; font-weight: 600; padding: 5px 12px; border-radius: 999px; cursor: pointer; white-space: nowrap;
}
.cat.on { background: var(--m-primary); border-color: var(--m-primary); color: #fff; }

.list-card { padding: 4px 12px; }
.day-hd {
  font-size: 11px; font-weight: 600; color: var(--m-text-dim); padding: 9px 2px 4px;
  border-bottom: 1px dashed var(--m-border); font-variant-numeric: tabular-nums;
}
.row { display: flex; align-items: center; gap: 10px; padding: 11px 2px; border-bottom: 1px solid var(--m-border); }
.row:last-child { border-bottom: none; }
.tbadge { flex: none; font-size: 11px; font-weight: 700; padding: 3px 8px; border-radius: 7px; }
.r-main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.r-reason { font-size: 13.5px; font-weight: 500; color: var(--m-text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.r-time { font-size: 11px; color: var(--m-text-dim); font-variant-numeric: tabular-nums; }
.r-right { flex: none; display: flex; flex-direction: column; align-items: flex-end; gap: 2px; }
.r-delta { font-size: 15.5px; font-weight: 800; color: var(--m-text-dim); font-variant-numeric: tabular-nums; }
.r-delta.up { color: var(--m-success); }
.r-delta.down { color: #dc2626; }
.r-bal { font-size: 10.5px; color: var(--m-text-dim); font-variant-numeric: tabular-nums; }
.more { width: 100%; border: none; background: transparent; color: var(--m-primary); font-size: 13px; font-weight: 600; padding: 12px; cursor: pointer; }
</style>
