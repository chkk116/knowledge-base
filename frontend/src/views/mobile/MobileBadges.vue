<script setup>
/**
 * 移动端「徽章成就」：六边形渐变勋章墙（已获得/未解锁/佩戴中 + 等级筛选）+ 最多佩戴 3 枚
 * 修复：此前模板直接插值 {{ b.icon }}（后端已统一为 Element Plus 图标名，导致显示英文字符而非图标），
 * 现改用 BADGE_ICONS 映射渲染真实线性 SVG 图标 + 渐变六边形徽章底座，并修正多枚佩戴切换逻辑。
 */
import { onMounted, ref, computed } from 'vue'
import { listBadges, wearBadge } from '../../api/kb'
import { useAuthStore } from '../../store/auth'
import WornBadge from '../../components/WornBadge.vue'
import { BADGE_ICONS, DEFAULT_BADGE_ICON, LOCK_ICON, tierGradient, withAlpha, badgeDef } from '../../utils/badgeIcons'
import { errMsg } from '../../utils/errMsg'

const auth = useAuthStore()
const loading = ref(true)
const badges = ref([])
const earnedCount = ref(0)
const total = ref(0)
const wornIds = ref([...(auth.user?.wornBadges || [])])
const wearing = ref(false)
const filter = ref('all')     // all | earned | locked | worn
const tierFilter = ref('')    // '' | 入门 | 进阶 | 高级 | 荣誉

const TIERS = ['入门', '进阶', '高级', '荣誉']
const HEX_OUTER = '50,3 91,27 91,73 50,97 9,73 9,27'
const HEX_INNER = '50,13 82,32 82,68 50,87 18,68 18,32'

const isWorn = (b) => wornIds.value.includes(b.id)
const grad = (b) => tierGradient(b.tier)
const gradId = (b) => 'mbg-' + b.id

const pct = computed(() => total.value ? Math.min(100, Math.round((earnedCount.value / total.value) * 100)) : 0)

const wornSlots = computed(() => {
  const map = new Map(badges.value.map(b => [b.id, b]))
  return [0, 1, 2].map(i => {
    const id = wornIds.value[i]
    if (!id) return null
    return map.get(id) || badgeDef(id) || { id, name: id, tier: '荣誉' }
  })
})

const shown = computed(() => {
  let list = badges.value
  if (filter.value === 'earned') list = list.filter(b => b.earned)
  else if (filter.value === 'locked') list = list.filter(b => !b.earned)
  else if (filter.value === 'worn') list = list.filter(b => isWorn(b))
  if (tierFilter.value) list = list.filter(b => b.tier === tierFilter.value)
  const order = { '入门': 0, '进阶': 1, '高级': 2, '荣誉': 3 }
  return [...list].sort((a, b) => {
    const wa = isWorn(a), wb = isWorn(b)
    if (wa !== wb) return wa ? -1 : 1
    if (a.earned !== b.earned) return a.earned ? -1 : 1
    return (order[a.tier] ?? 9) - (order[b.tier] ?? 9)
  })
})

function tierTagStyle(b) {
  const g = grad(b)
  return { color: g[1], borderColor: withAlpha(g[1], '55'), background: withAlpha(g[1], '18') }
}

function remainText(b) {
  const left = Math.max(0, (b.threshold || 0) - (b.current || 0))
  const unit = { POINTS: '积分', DOCS: '篇', LIKES: '赞', FAVS: '次收藏', FANS: '粉丝', FOLLOWING: '关注', DAYS: '天' }[b.metric] || ''
  return `还差 ${left} ${unit}`
}

async function load() {
  loading.value = true
  try {
    const r = await listBadges().then((x) => x.data || x).catch(() => null)
    badges.value = (r && r.badges) || []
    earnedCount.value = r?.earned ?? badges.value.filter(b => b.earned).length
    total.value = r?.total || badges.value.length
    if (Array.isArray(r?.wornBadges)) {
      wornIds.value = [...r.wornBadges]
      if (auth.user) auth.user.wornBadges = [...r.wornBadges]
    } else {
      wornIds.value = badges.value.filter(b => b.worn).map(b => b.id)
    }
  } finally { loading.value = false }
}

async function toggleWear(b) {
  if (wearing.value || !b.earned) return
  const wasWorn = isWorn(b)
  if (!wasWorn && wornIds.value.length >= 3) {
    window.__kbMsg?.warning('最多同时佩戴 3 枚勋章')
    return
  }
  wearing.value = true
  try {
    const res = await wearBadge(b.id).then(x => x.data || x)
    const list = Array.isArray(res?.wornBadges)
      ? res.wornBadges
      : (wasWorn ? wornIds.value.filter(id => id !== b.id) : [...wornIds.value, b.id])
    wornIds.value = [...list]
    badges.value = badges.value.map(x => ({ ...x, worn: list.includes(x.id) }))
    if (auth.user) auth.user.wornBadges = [...list]
    const nowWorn = list.includes(b.id)
    window.__kbMsg?.success(nowWorn ? `已佩戴「${b.name}」` : `已卸下「${b.name}」`)
  } catch (e) {
    window.__kbMsg?.error(errMsg(e, '操作失败'))
  } finally { wearing.value = false }
}

onMounted(load)
</script>

<template>
  <div class="bg">
    <div class="m-header">
      <div>
        <div class="m-title">徽章成就</div>
        <div class="m-sub">已点亮 {{ earnedCount }} / {{ total }} 枚 · 最多同时佩戴 3 枚</div>
      </div>
    </div>

    <div class="body">
      <!-- 顶部解锁进度 + 当前佩戴展架 -->
      <div class="hero" v-if="!loading">
        <div class="hero-top">
          <div>
            <div class="hero-num"><b>{{ earnedCount }}</b><span> / {{ total }}</span></div>
            <div class="hero-lbl">解锁进度 {{ pct }}%</div>
          </div>
          <div class="hero-slots">
            <div v-for="(slot, idx) in wornSlots" :key="idx" class="hslot" :class="{ on: !!slot }"
                 @click="slot && toggleWear(slot)">
              <WornBadge v-if="slot" :badge-id="slot.id" :size="28" />
              <span v-else class="hslot-empty">+</span>
            </div>
          </div>
        </div>
        <div class="hero-bar"><i :style="{ width: pct + '%' }"></i></div>
      </div>

      <!-- 状态 + 等级筛选 -->
      <div class="filters" v-if="!loading && badges.length">
        <div class="seg">
          <button type="button" :class="{ on: filter === 'all' }" @click="filter = 'all'">全部</button>
          <button type="button" :class="{ on: filter === 'earned' }" @click="filter = 'earned'">已获得</button>
          <button type="button" :class="{ on: filter === 'locked' }" @click="filter = 'locked'">未解锁</button>
          <button type="button" :class="{ on: filter === 'worn' }" @click="filter = 'worn'">佩戴中</button>
        </div>
        <div class="tier-row">
          <button type="button" class="tp" :class="{ on: tierFilter === '' }" @click="tierFilter = ''">全等级</button>
          <button v-for="t in TIERS" :key="t" type="button" class="tp" :class="{ on: tierFilter === t }"
                  @click="tierFilter = tierFilter === t ? '' : t">{{ t }}</button>
        </div>
      </div>

      <div v-if="loading" class="grid">
        <div v-for="n in 6" :key="n" class="m-card skel"><div class="m-skel" style="height:140px"></div></div>
      </div>

      <template v-else-if="shown.length">
        <div class="grid">
          <div v-for="b in shown" :key="b.id" class="badge" :class="{ lock: !b.earned, worn: isWorn(b) }">
            <span v-if="isWorn(b)" class="worn-dot" :style="{ background: grad(b)[1] }">佩戴中</span>
            <div class="medal">
              <svg viewBox="0 0 100 100" class="hex" aria-hidden="true">
                <defs>
                  <linearGradient :id="gradId(b)" x1="0" y1="0" x2="1" y2="1">
                    <stop offset="0%" :stop-color="grad(b)[0]" />
                    <stop offset="100%" :stop-color="grad(b)[1]" />
                  </linearGradient>
                </defs>
                <polygon :points="HEX_OUTER"
                  :fill="b.earned ? `url(#${gradId(b)})` : 'none'"
                  :stroke="b.earned ? `url(#${gradId(b)})` : 'rgba(120,130,150,.38)'"
                  stroke-width="5" stroke-linejoin="round" />
                <polygon :points="HEX_INNER"
                  :fill="b.earned ? 'rgba(255,255,255,.16)' : 'rgba(148,163,184,.08)'"
                  :stroke="b.earned ? 'rgba(255,255,255,.45)' : 'rgba(120,130,150,.26)'"
                  stroke-width="1.5" />
              </svg>
              <component :is="BADGE_ICONS[b.id] || DEFAULT_BADGE_ICON" class="mi" />
              <span v-if="!b.earned" class="lock-ic-wrap"><component :is="LOCK_ICON" class="lock-ic" /></span>
            </div>

            <div class="bn">{{ b.name }}</div>
            <span class="tier-tag" v-if="b.tier" :style="tierTagStyle(b)">{{ b.tier }}</span>
            <div class="bd">{{ b.desc }}</div>

            <template v-if="b.earned">
              <button type="button" class="wear-btn" :class="{ on: isWorn(b) }"
                      :style="isWorn(b) ? { background: `linear-gradient(135deg, ${grad(b)[0]}, ${grad(b)[1]})` } : {}"
                      :disabled="wearing || (!isWorn(b) && wornIds.length >= 3)" @click="toggleWear(b)">
                {{ isWorn(b) ? '卸下' : (wornIds.length >= 3 ? '已满 3 枚' : '佩戴') }}
              </button>
            </template>
            <template v-else>
              <div class="pg">
                <i :style="{ width: (b.progress || 0) + '%', background: `linear-gradient(90deg, ${grad(b)[0]}, ${grad(b)[1]})` }"></i>
              </div>
              <div class="ptxt">{{ remainText(b) }} · {{ b.current || 0 }}/{{ b.threshold }}</div>
            </template>
          </div>
        </div>
      </template>

      <div v-else class="m-card">
        <div class="m-empty"><div>{{ badges.length ? '该筛选下暂无徽章' : '暂无徽章' }}</div></div>
      </div>
    </div>
    <div style="height:16px"></div>
  </div>
</template>

<style scoped>
.bg { min-height: 100%; }
.body { padding: 0 16px; }

.hero {
  background: linear-gradient(135deg, #4f46e5, #6366f1 60%, #8b5cf6);
  color: #fff; border-radius: var(--m-radius-lg); padding: 16px 18px;
  box-shadow: 0 8px 22px rgba(99, 102, 241, .26); margin-bottom: 12px;
}
.hero-top { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.hero-num { font-variant-numeric: tabular-nums; line-height: 1.1; }
.hero-num b { font-size: 28px; font-weight: 800; }
.hero-num span { font-size: 14px; opacity: .82; }
.hero-lbl { font-size: 12px; opacity: .88; margin-top: 3px; }
.hero-slots { display: flex; align-items: center; gap: 7px; }
.hslot {
  width: 38px; height: 38px; border-radius: 12px; display: grid; place-items: center;
  background: rgba(255,255,255,.16); border: 1px dashed rgba(255,255,255,.45);
}
.hslot.on { border-style: solid; background: rgba(255,255,255,.24); cursor: pointer; }
.hslot-empty { font-size: 16px; opacity: .7; }
.hero-bar { height: 6px; border-radius: 999px; background: rgba(255,255,255,.22); overflow: hidden; margin-top: 12px; }
.hero-bar i { display: block; height: 100%; background: #fff; border-radius: 999px; transition: width .4s ease; }

.filters { display: flex; flex-direction: column; gap: 8px; margin-bottom: 12px; }
.seg { display: grid; grid-template-columns: repeat(4, 1fr); gap: 4px; background: var(--m-card-2); padding: 3px; border-radius: 11px; }
.seg button {
  border: none; background: transparent; padding: 6px 4px; border-radius: 8px;
  font-size: 12.5px; font-weight: 600; color: var(--m-text-dim); cursor: pointer;
}
.seg button.on { background: var(--m-card); color: var(--m-primary); box-shadow: 0 1px 3px rgba(0,0,0,.08); }
.tier-row { display: flex; gap: 6px; overflow-x: auto; padding-bottom: 2px; }
.tier-row::-webkit-scrollbar { display: none; }
.tp {
  flex: none; border: 1px solid var(--m-border); background: var(--m-card); color: var(--m-text-sub);
  font-size: 11.5px; font-weight: 600; padding: 4px 11px; border-radius: 999px; cursor: pointer;
}
.tp.on { background: var(--m-primary-soft); border-color: var(--m-primary); color: var(--m-primary); }

.grid { display: grid; grid-template-columns: 1fr 1fr; gap: 11px; }
.skel { padding: 12px; }
.badge {
  position: relative; display: flex; flex-direction: column; align-items: center; gap: 5px;
  padding: 16px 11px 13px; background: var(--m-card); border-radius: var(--m-radius-lg);
  border: 1px solid var(--m-border); box-shadow: var(--m-shadow); text-align: center;
}
.badge.worn { border-color: var(--m-primary); box-shadow: 0 0 0 1.5px var(--m-primary), var(--m-shadow); }
.badge.lock { opacity: .9; }
.worn-dot {
  position: absolute; top: 8px; right: 8px; font-size: 9.5px; font-weight: 700;
  color: #fff; padding: 1px 6px; border-radius: 999px;
}

.medal { position: relative; width: 64px; height: 64px; margin: 2px 0 4px; }
.hex { width: 100%; height: 100%; display: block; }
.mi {
  position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%);
  width: 28px; height: 28px; color: #fff; z-index: 1;
}
.badge.lock .mi { color: var(--m-text-dim); opacity: .7; }
.lock-ic-wrap {
  position: absolute; right: 1px; bottom: 2px; width: 18px; height: 18px; border-radius: 50%;
  background: rgba(15,23,42,.82); border: 1.5px solid #fff; display: grid; place-items: center; z-index: 2;
}
.lock-ic { width: 10px; height: 10px; color: #fff; }

.bn { font-size: 14px; font-weight: 700; color: var(--m-text); line-height: 1.25; }
.tier-tag { font-size: 10px; font-weight: 700; padding: 1px 7px; border-radius: 999px; border: 1px solid; }
.bd { font-size: 11px; color: var(--m-text-dim); line-height: 1.4; min-height: 30px; margin-bottom: 2px; }

.wear-btn {
  width: 100%; margin-top: auto; border: 1px solid var(--m-border); background: var(--m-card-2);
  color: var(--m-primary); font-size: 12px; font-weight: 700; padding: 6px 0; border-radius: 9px; cursor: pointer;
}
.wear-btn.on { border-color: transparent; color: #fff; }
.wear-btn:disabled { opacity: .55; cursor: default; }

.pg { width: 88%; height: 5px; border-radius: 999px; background: var(--m-border); overflow: hidden; margin-top: auto; }
.pg i { display: block; height: 100%; border-radius: 999px; }
.ptxt { font-size: 10.5px; color: var(--m-text-dim); font-variant-numeric: tabular-nums; margin-top: 2px; }
</style>
