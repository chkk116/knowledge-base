<script setup>
/**
 * 移动端「积分排行」：我的名次战绩卡 + 前三领奖台 + 相对进度榜单
 * 复用 api/auth.js 的 ranking
 * 返回：{ top:[{rank,username,displayName,avatar,points}], me:{rank,points,username}, total }
 */
import { onMounted, ref, computed } from 'vue'
import { ranking } from '../../api/auth'
import { getLevel } from '../../utils/level'
import { resolveUrl } from '../../utils/runtimeBase'

const loading = ref(true)
const top = ref([])
const me = ref(null)
const total = ref(0)

async function load() {
  loading.value = true
  try {
    const r = await ranking().then((x) => x.data || x).catch(() => null)
    top.value = (r && r.top) || []
    me.value = r?.me || null
    total.value = r?.total || 0
  } finally { loading.value = false }
}

function avatar(u) { return u.avatar ? resolveUrl(u.avatar) : '' }

const maxPts = computed(() => Math.max(1, top.value[0]?.points || 1))
const podium = computed(() => {
  const t = top.value.slice(0, 3)
  if (t.length === 3) return [t[1], t[0], t[2]]
  return t
})
const rest = computed(() => (top.value.length > 3 ? top.value.slice(3) : []))
const myLevel = computed(() => getLevel(me.value?.points || 0))
const beatPct = computed(() => {
  if (!me.value?.rank || total.value <= 1) return 0
  return Math.max(0, Math.round(((total.value - me.value.rank) / total.value) * 100))
})
const gapToAbove = computed(() => {
  if (!me.value?.rank || me.value.rank <= 1) return null
  const prev = top.value.find(u => u.rank === me.value.rank - 1)
  if (!prev || prev.points <= (me.value.points || 0)) return null
  return prev.points - (me.value.points || 0)
})

onMounted(load)
</script>

<template>
  <div class="rk">
    <div class="m-header">
      <div>
        <div class="m-title">积分排行</div>
        <div class="m-sub">实时汇总发文、学习与互动积分，展示前 20 名</div>
      </div>
    </div>

    <div class="body">
      <!-- 我的战绩卡 -->
      <div v-if="me" class="me">
        <div class="me-l">
          <div class="me-top">
            <span class="me-rank">{{ me.rank > 0 ? `第 ${me.rank} 名` : '暂未上榜' }}</span>
            <span class="me-lv">Lv{{ myLevel.level }} · {{ myLevel.title }}</span>
          </div>
          <div class="me-txt">
            共 {{ total }} 人参与
            <template v-if="beatPct > 0"> · 领先 {{ beatPct }}%</template>
            <template v-if="gapToAbove != null"> · 距前一名差 {{ gapToAbove }} 分</template>
          </div>
        </div>
        <div class="me-r">
          <div class="me-pts">{{ me.points }}</div>
          <div class="me-plbl">我的积分</div>
        </div>
      </div>

      <div v-if="loading" class="m-card"><div style="padding:14px"><div class="m-skel" style="height:120px"></div></div></div>

      <template v-else-if="top.length">
        <!-- 前三领奖台 -->
        <div class="podium">
          <div v-for="u in podium" :key="u.rank" class="pod" :class="['r' + u.rank, { self: me && u.username === me.username }]">
            <div class="pod-crown">{{ u.rank === 1 ? '榜首' : `第 ${u.rank} 名` }}</div>
            <div class="pod-av" :style="avatar(u) ? { backgroundImage: `url(${avatar(u)})` } : {}">
              <template v-if="!avatar(u)">{{ (u.displayName || u.username || '?').slice(0, 1).toUpperCase() }}</template>
            </div>
            <div class="pod-nm">{{ u.displayName || u.username }}</div>
            <div class="pod-lv">Lv{{ getLevel(u.points).level }}</div>
            <div class="pod-pt">{{ u.points }} <i>分</i></div>
          </div>
        </div>

        <!-- 其余榜单 -->
        <div class="m-card list-card" v-if="rest.length">
          <div v-for="u in rest" :key="u.rank" class="row" :class="{ self: me && u.username === me.username }">
            <span class="rank">#{{ u.rank }}</span>
            <span class="av" :style="avatar(u) ? { backgroundImage: `url(${avatar(u)})` } : {}">
              <template v-if="!avatar(u)">{{ (u.displayName || u.username || '?').slice(0, 1).toUpperCase() }}</template>
            </span>
            <div class="who">
              <div class="nm-line">
                <span class="nm">{{ u.displayName || u.username }}</span>
                <span v-if="me && u.username === me.username" class="me-tag">我</span>
                <span class="lv-tag">Lv{{ getLevel(u.points).level }}</span>
              </div>
              <div class="rbar"><i :style="{ width: Math.max(5, Math.round((u.points / maxPts) * 100)) + '%' }"></i></div>
            </div>
            <span class="pt">{{ u.points }}<i>分</i></span>
          </div>
        </div>
      </template>

      <div v-else class="m-card"><div class="m-empty"><div>暂无排行数据</div></div></div>
    </div>
    <div style="height:16px"></div>
  </div>
</template>

<style scoped>
.rk { min-height: 100%; }
.body { padding: 0 16px; }
.me {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  background: linear-gradient(135deg, #4f86ff, #6366f1);
  color: #fff; border-radius: var(--m-radius-lg); padding: 16px 18px;
  box-shadow: 0 8px 20px rgba(99,102,241,.28); margin-bottom: 14px;
}
.me-top { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.me-rank { font-size: 20px; font-weight: 800; font-variant-numeric: tabular-nums; }
.me-lv { font-size: 11px; padding: 2px 8px; border-radius: 999px; background: rgba(255,255,255,.2); font-weight: 600; }
.me-txt { font-size: 11.5px; opacity: .9; margin-top: 5px; }
.me-r { text-align: right; flex: none; }
.me-pts { font-size: 24px; font-weight: 800; line-height: 1; font-variant-numeric: tabular-nums; }
.me-plbl { font-size: 10.5px; opacity: .85; margin-top: 3px; }

.podium { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; align-items: end; margin-bottom: 12px; }
.pod {
  background: var(--m-card); border: 1px solid var(--m-border); border-radius: 16px;
  padding: 12px 8px 14px; text-align: center; box-shadow: var(--m-shadow);
  display: flex; flex-direction: column; align-items: center; gap: 4px;
}
.pod.r1 { padding-top: 16px; border-color: rgba(245, 158, 11, .55); background: linear-gradient(180deg, rgba(254,243,199,.38), var(--m-card) 55%); }
.pod.r2 { border-color: rgba(148, 163, 184, .45); }
.pod.r3 { border-color: rgba(217, 119, 6, .4); }
.pod.self { box-shadow: 0 0 0 1.5px var(--m-primary), var(--m-shadow); }
.pod-crown { font-size: 10.5px; font-weight: 700; padding: 2px 8px; border-radius: 999px; margin-bottom: 4px; }
.pod.r1 .pod-crown { background: #fef3c7; color: #b45309; }
.pod.r2 .pod-crown { background: #f1f5f9; color: #475569; }
.pod.r3 .pod-crown { background: #ffedd5; color: #9a3412; }
.pod-av {
  width: 42px; height: 42px; border-radius: 50%; background: var(--m-primary-soft) center/cover;
  color: var(--m-primary); display: grid; place-items: center; font-weight: 800; font-size: 16px;
}
.pod.r1 .pod-av { width: 48px; height: 48px; font-size: 18px; background-color: #fef3c7; color: #b45309; }
.pod-nm { font-size: 13px; font-weight: 700; color: var(--m-text); max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.pod-lv { font-size: 10px; color: var(--m-text-dim); }
.pod-pt { font-size: 15px; font-weight: 800; color: var(--m-primary); font-variant-numeric: tabular-nums; margin-top: 2px; }
.pod.r1 .pod-pt { color: #d97706; font-size: 16px; }
.pod-pt i { font-size: 10px; font-style: normal; font-weight: 500; color: var(--m-text-dim); }

.list-card { padding: 4px 12px; }
.row { display: flex; align-items: center; gap: 10px; padding: 11px 2px; border-bottom: 1px solid var(--m-border); }
.row:last-child { border-bottom: none; }
.row.self { background: var(--m-primary-soft); margin: 0 -8px; padding: 11px 10px; border-radius: 10px; border-bottom-color: transparent; }
.rank { flex: none; width: 28px; font-size: 13px; font-weight: 700; color: var(--m-text-dim); font-variant-numeric: tabular-nums; }
.av {
  flex: none; width: 34px; height: 34px; border-radius: 50%; background: var(--m-primary-soft) center/cover;
  color: var(--m-primary); display: grid; place-items: center; font-weight: 700; font-size: 14px;
}
.who { flex: 1; min-width: 0; }
.nm-line { display: flex; align-items: center; gap: 5px; }
.nm { font-size: 13.5px; font-weight: 600; color: var(--m-text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.me-tag { flex: none; font-size: 9.5px; font-weight: 700; color: #fff; background: var(--m-primary); padding: 0 5px; border-radius: 4px; }
.lv-tag { flex: none; font-size: 10px; color: var(--m-text-dim); }
.rbar { height: 4px; border-radius: 999px; background: var(--m-border); overflow: hidden; margin-top: 6px; }
.rbar i { display: block; height: 100%; border-radius: 999px; background: linear-gradient(90deg, #6366f1, #38bdf8); }
.pt { flex: none; font-size: 15px; font-weight: 700; color: var(--m-primary); font-variant-numeric: tabular-nums; }
.pt i { font-size: 10px; font-style: normal; margin-left: 2px; color: var(--m-text-dim); font-weight: 500; }
</style>
