<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { listBadges, wearBadge } from '../api/kb'
import { useAuthStore } from '../store/auth'
import WornBadge from '../components/WornBadge.vue'
import { BADGE_ICONS, DEFAULT_BADGE_ICON, LOCK_ICON, tierGradient, withAlpha, badgeDef } from '../utils/badgeIcons'
import { errMsg } from '../utils/errMsg'

const auth = useAuthStore()
const loading = ref(true)
const data = ref({ badges: [], earned: 0, total: 0 })
const statusFilter = ref('all')     // all | earned | locked | worn
const tierFilter = ref('')          // '' | 入门 | 进阶 | 高级 | 荣誉
const wornIds = ref([...(auth.user?.wornBadges || [])])   // 当前佩戴的徽章 id 列表（最多 3 枚）
const wearing = ref(false)

const TIERS = ['入门', '进阶', '高级', '荣誉']
const isWorn = (b) => wornIds.value.includes(b.id)

const pct = computed(() => {
  const tot = data.value.total || 0
  if (!tot) return 0
  return Math.min(100, Math.round(((data.value.earned || 0) / tot) * 100))
})

const wornSlots = computed(() => {
  const map = new Map((data.value.badges || []).map(b => [b.id, b]))
  return [0, 1, 2].map(i => {
    const id = wornIds.value[i]
    if (!id) return null
    return map.get(id) || badgeDef(id) || { id, name: id, tier: '荣誉' }
  })
})

async function toggleWear(b) {
  if (wearing.value || !b.earned) return
  const wasWorn = isWorn(b)
  if (!wasWorn && wornIds.value.length >= 3) {
    ElMessage.warning('最多同时佩戴 3 枚勋章，请先卸下一枚')
    return
  }
  const next = wasWorn
    ? wornIds.value.filter(id => id !== b.id)          // 再次点击 → 卸下
    : [...wornIds.value, b.id]                          // 佩戴（上限由后端兜底）
  wearing.value = true
  try {
    const { data: res } = await wearBadge(b.id)        // 后端按 id 在佩戴集合中切换
    const list = Array.isArray(res?.wornBadges) ? res.wornBadges : next
    wornIds.value = [...list]
    if (auth.user) auth.user.wornBadges = [...list]     // 顶栏 / 资料页即时更新
    const nowWorn = list.includes(b.id)
    ElMessage.success(nowWorn ? `已佩戴「${b.name}」` : `已卸下「${b.name}」`)
  } catch (e) {
    ElMessage.error(errMsg(e, '操作失败'))
  } finally {
    wearing.value = false
  }
}

const HEX_OUTER = '50,3 91,27 91,73 50,97 9,73 9,27'
const HEX_INNER = '50,13 82,32 82,68 50,87 18,68 18,32'

const shown = computed(() => {
  let list = data.value.badges || []
  if (statusFilter.value === 'earned') list = list.filter(b => b.earned)
  else if (statusFilter.value === 'locked') list = list.filter(b => !b.earned)
  else if (statusFilter.value === 'worn') list = list.filter(b => isWorn(b))
  if (tierFilter.value) list = list.filter(b => b.tier === tierFilter.value)
  return [...list].sort((a, b) => {
    const wa = isWorn(a), wb = isWorn(b)
    if (wa !== wb) return wa ? -1 : 1
    if (a.earned !== b.earned) return a.earned ? -1 : 1
    const order = { '入门': 0, '进阶': 1, '高级': 2, '荣誉': 3 }
    return (order[a.tier] ?? 9) - (order[b.tier] ?? 9)
  })
})

const grad = (b) => tierGradient(b.tier)
const gradId = (b) => 'bg-' + b.id
const cardStyle = (b) => {
  const g = grad(b)
  return b.earned
    ? { '--c1': g[0], '--c2': g[1], '--glow': withAlpha(g[1], '66') }
    : { '--c1': g[0], '--c2': g[1], '--glow': 'transparent' }
}
const tierTagStyle = (b) => {
  const g = grad(b)
  return { color: g[1], borderColor: withAlpha(g[1], '66'), background: withAlpha(g[1], '14') }
}
const progressText = (b) => {
  if (b.earned) return '已解锁'
  const left = Math.max(0, b.threshold - b.current)
  const unit = { POINTS: '积分', DOCS: '篇', LIKES: '赞', FAVS: '次收藏', FANS: '粉丝', FOLLOWING: '关注', DAYS: '天' }[b.metric] || ''
  return `还差 ${left} ${unit}`
}

onMounted(async () => {
  loading.value = true
  try {
    const { data: d } = await listBadges()
    data.value = d || { badges: [], earned: 0, total: 0 }
    if (Array.isArray(d?.wornBadges)) {
      wornIds.value = [...d.wornBadges]
      if (auth.user) auth.user.wornBadges = [...d.wornBadges]
    }
  } catch (e) {
    data.value = { badges: [], earned: 0, total: 0 }
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="badges-page">
    <!-- 荣誉总览横幅：解锁进度 + 当前佩戴展架 -->
    <section class="hero">
      <div class="hero-main">
        <div class="hero-title-row">
          <h1>我的勋章</h1>
          <span class="pct-pill" v-if="!loading">完成度 {{ pct }}%</span>
        </div>
        <p class="sub">勋章由你的积分、文章、获赞、粉丝等实时数据自动解锁，佩戴后将展示于顶栏与个人名片</p>
        <div class="hero-prog" v-if="!loading">
          <div class="hp-nums">
            <span class="hp-cur">{{ data.earned }}</span>
            <span class="hp-sep">/</span>
            <span class="hp-tot">{{ data.total }} 枚已解锁</span>
          </div>
          <div class="hp-bar"><i :style="{ width: pct + '%' }"></i></div>
        </div>
      </div>

      <div class="worn-rack">
        <div class="rack-hd">
          <span>正在佩戴</span>
          <b>{{ loading ? '…' : wornIds.length }} / 3</b>
        </div>
        <div class="rack-slots">
          <div v-for="(slot, idx) in wornSlots" :key="idx" class="slot" :class="{ filled: !!slot }"
               @click="slot && toggleWear(slot)" :title="slot ? `点击卸下「${slot.name}」` : '点击下方已解锁勋章即可佩戴'">
            <template v-if="slot">
              <WornBadge :badge-id="slot.id" :size="34" />
              <span class="slot-nm">{{ slot.name }}</span>
            </template>
            <template v-else>
              <span class="slot-empty">+</span>
              <span class="slot-nm dim">空位</span>
            </template>
          </div>
        </div>
      </div>
    </section>

    <div class="toolbar">
      <div class="tiers">
        <button class="tier" :class="{ on: statusFilter === 'all' }" @click="statusFilter = 'all'">全部</button>
        <button class="tier" :class="{ on: statusFilter === 'earned' }" @click="statusFilter = 'earned'">
          已获得 ({{ loading ? '…' : data.earned }})
        </button>
        <button class="tier" :class="{ on: statusFilter === 'locked' }" @click="statusFilter = 'locked'">
          未解锁 ({{ loading ? '…' : Math.max(0, data.total - data.earned) }})
        </button>
        <button class="tier" :class="{ on: statusFilter === 'worn' }" @click="statusFilter = 'worn'">
          佩戴中 ({{ loading ? '…' : wornIds.length }})
        </button>
      </div>
      <div class="tier-pills">
        <button class="tp" :class="{ on: tierFilter === '' }" @click="tierFilter = ''">全等级</button>
        <button v-for="t in TIERS" :key="t" class="tp" :class="{ on: tierFilter === t }"
                @click="tierFilter = tierFilter === t ? '' : t">{{ t }}</button>
      </div>
    </div>

    <div v-if="loading" class="grid">
      <div v-for="n in 8" :key="n" class="card skel-card">
        <div class="skel-hex"></div>
        <div class="skel-line w60"></div>
        <div class="skel-line w80"></div>
      </div>
    </div>
    <div v-else-if="shown.length === 0" class="empty">
      <template v-if="statusFilter === 'earned'">
        还没有已获得的勋章，去 <a @click="$router.push('/write')">写第一篇</a> 或 <a @click="$router.push('/')">逛逛知识库</a> 解锁吧～
      </template>
      <template v-else>
        当前筛选条件下暂无勋章，试试切换「全部」查看全部勋章进度
      </template>
    </div>

    <div v-else class="grid">
      <div v-for="b in shown" :key="b.id" class="card" :class="{ locked: !b.earned, worn: isWorn(b) }" :style="cardStyle(b)">
        <span v-if="isWorn(b)" class="worn-ribbon">佩戴中</span>
        <div class="medal">
          <svg viewBox="0 0 100 100" class="hex" aria-hidden="true">
            <defs>
              <linearGradient :id="gradId(b)" x1="0" y1="0" x2="1" y2="1">
                <stop offset="0%" :stop-color="grad(b)[0]" />
                <stop offset="100%" :stop-color="grad(b)[1]" />
              </linearGradient>
            </defs>
            <polygon class="hex-outer" :points="HEX_OUTER"
              :fill="b.earned ? `url(#${gradId(b)})` : 'none'"
              :stroke="b.earned ? `url(#${gradId(b)})` : 'rgba(120,130,150,.4)'"
              stroke-width="5" stroke-linejoin="round" />
            <polygon class="hex-inner" :points="HEX_INNER"
              :fill="b.earned ? 'rgba(255,255,255,.16)' : 'rgba(148,163,184,.08)'"
              :stroke="b.earned ? 'rgba(255,255,255,.5)' : 'rgba(120,130,150,.3)'"
              stroke-width="1.4" />
          </svg>
          <component :is="BADGE_ICONS[b.id] || DEFAULT_BADGE_ICON" class="mi" />
          <span v-if="!b.earned" class="lock"><component :is="LOCK_ICON" class="lock-ic" /></span>
        </div>
        <div class="info">
          <div class="name">{{ b.name }}</div>
          <div class="desc">{{ b.desc }}</div>
          <span class="tier-tag" :style="tierTagStyle(b)">{{ b.tier }}</span>
        </div>
        <div class="foot">
          <div class="bar" v-if="!b.earned">
            <div class="fill" :style="{ width: b.progress + '%', background: `linear-gradient(90deg, ${grad(b)[0]}, ${grad(b)[1]})` }"></div>
          </div>
          <div class="status" :class="{ ok: b.earned }">
            <span v-if="b.earned">✓ 已解锁</span>
            <span v-else>{{ progressText(b) }} · {{ b.current }}/{{ b.threshold }}</span>
          </div>
          <button v-if="b.earned" class="wear-btn" :class="{ on: isWorn(b) }"
                  :disabled="wearing || (!isWorn(b) && wornIds.length >= 3)" @click="toggleWear(b)">
            {{ isWorn(b) ? '卸下' : (wornIds.length >= 3 ? '已满 3 枚' : '佩戴') }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.badges-page { max-width: 1020px; margin: 0 auto; padding: 8px 4px 48px; }

/* 顶部荣誉总览横幅 */
.hero {
  display: flex; align-items: stretch; justify-content: space-between; gap: 20px; flex-wrap: wrap;
  background: linear-gradient(135deg, #f5f7ff 0%, #ffffff 55%, #f8fafc 100%);
  border: 1px solid #e6eaf4; border-radius: 20px; padding: 22px 24px; margin-bottom: 18px;
}
.hero-main { flex: 1 1 360px; display: flex; flex-direction: column; justify-content: center; }
.hero-title-row { display: flex; align-items: center; gap: 10px; }
.hero h1 { font-size: 24px; font-weight: 800; letter-spacing: -.3px; color: #0f172a; margin: 0; }
.pct-pill {
  font-size: 11.5px; font-weight: 700; color: var(--el-color-primary);
  background: var(--el-color-primary-light-9); border: 1px solid var(--el-color-primary-light-7);
  padding: 2px 10px; border-radius: 999px; font-variant-numeric: tabular-nums;
}
.sub { font-size: 13px; color: #64748b; margin: 6px 0 0; max-width: 560px; line-height: 1.5; }
.hero-prog { margin-top: 14px; max-width: 420px; }
.hp-nums { display: flex; align-items: baseline; gap: 3px; margin-bottom: 6px; font-variant-numeric: tabular-nums; }
.hp-cur { font-size: 24px; font-weight: 800; color: var(--el-color-primary); line-height: 1; }
.hp-sep { font-size: 16px; color: #cbd5e1; }
.hp-tot { font-size: 13px; color: #64748b; }
.hp-bar { height: 7px; border-radius: 999px; background: #e8ecf4; overflow: hidden; }
.hp-bar i { display: block; height: 100%; border-radius: 999px; background: linear-gradient(90deg, var(--el-color-primary), #16a34a); transition: width .4s ease; }

.worn-rack {
  flex: 0 0 auto; min-width: 248px;
  background: rgba(255,255,255,.85); border: 1px solid #e6eaf4; border-radius: 16px;
  padding: 12px 16px; display: flex; flex-direction: column; justify-content: space-between;
}
.rack-hd { display: flex; align-items: center; justify-content: space-between; font-size: 12px; color: #64748b; font-weight: 600; margin-bottom: 10px; }
.rack-hd b { color: var(--el-color-primary); font-variant-numeric: tabular-nums; }
.rack-slots { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }
.slot {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 5px;
  padding: 8px 6px; border-radius: 12px; border: 1px dashed #cbd5e1; background: #f8fafc;
  min-width: 68px; transition: all .15s ease;
}
.slot.filled { border-style: solid; border-color: #dbe4ff; background: #fff; cursor: pointer; }
.slot.filled:hover { transform: translateY(-2px); border-color: var(--el-color-primary-light-5); box-shadow: 0 4px 12px rgba(79,70,229,.12); }
.slot-empty { width: 34px; height: 34px; border-radius: 50%; display: grid; place-items: center; color: #94a3b8; font-size: 16px; background: #eef2f7; }
.slot-nm { font-size: 11px; font-weight: 600; color: #334155; max-width: 64px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.slot-nm.dim { color: #94a3b8; font-weight: 500; }

.toolbar { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 16px; }
.tiers { display: inline-flex; flex-wrap: wrap; background: #f1f5f9; border-radius: 10px; padding: 3px; }
.tier { border: none; background: transparent; padding: 6px 13px; border-radius: 8px; cursor: pointer; font-size: 13px; color: #64748b; font-weight: 600; }
.tier.on { background: #fff; color: var(--el-color-primary); box-shadow: 0 1px 3px rgba(0,0,0,.08); }
.tier-pills { display: inline-flex; flex-wrap: wrap; gap: 6px; }
.tp {
  border: 1px solid #e2e8f0; background: #fff; color: #64748b; font-size: 12px; font-weight: 600;
  padding: 5px 11px; border-radius: 999px; cursor: pointer; transition: all .15s ease;
}
.tp:hover { border-color: var(--el-color-primary-light-5); color: var(--el-color-primary); }
.tp.on { background: var(--el-color-primary-light-9); border-color: var(--el-color-primary-light-5); color: var(--el-color-primary); }

.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 14px; }
.card {
  position: relative; overflow: hidden;
  background: #fff; border: 1px solid #eef2f7; border-radius: 18px; padding: 20px 18px 16px;
  display: flex; flex-direction: column; align-items: center; text-align: center;
  transition: transform .18s ease, box-shadow .18s ease, border-color .18s ease;
}
.card::before {
  content: ''; position: absolute; inset: 0 0 auto 0; height: 3px;
  background: linear-gradient(90deg, var(--c1, var(--el-color-primary)), var(--c2, #8b5cf6));
  opacity: 0; transition: opacity .18s ease;
}
.card:not(.locked):hover { transform: translateY(-3px); box-shadow: 0 14px 34px rgba(var(--el-color-primary-rgb, 79, 70, 229), .14); border-color: var(--el-color-primary-light-6); }
.card:not(.locked):hover::before { opacity: 1; }
.card.locked { background: #fafbfc; }
.card.worn { border-color: var(--c2, #8b5cf6); box-shadow: 0 0 0 2px color-mix(in srgb, var(--c2, #8b5cf6) 38%, transparent), 0 10px 26px rgba(var(--el-color-primary-rgb, 79, 70, 229), .14); }
.card.worn::before { opacity: 1; }
.worn-ribbon {
  position: absolute; top: 10px; right: 10px; font-size: 10.5px; font-weight: 700;
  padding: 2px 8px; border-radius: 999px; color: #fff;
  background: linear-gradient(135deg, var(--c1, var(--el-color-primary)), var(--c2, #8b5cf6));
}

.medal { position: relative; width: 80px; height: 80px; margin: 2px auto 14px; filter: drop-shadow(0 10px 20px var(--glow, transparent)); }
.card:not(.locked) .medal { animation: badge-bob 3.4s ease-in-out infinite; }
.card.locked .medal { filter: grayscale(1) drop-shadow(0 6px 12px rgba(15,23,42,.12)); opacity: .85; }
.medal::after {
  content: ''; position: absolute; inset: 0; pointer-events: none; z-index: 2;
  clip-path: polygon(50% 3%, 91% 27%, 91% 73%, 50% 97%, 9% 73%, 9% 27%);
  background: linear-gradient(115deg, transparent 38%, rgba(255,255,255,.6) 50%, transparent 62%);
  background-size: 250% 100%;
  background-position: 150% 0;
  animation: badge-shine 3.8s ease-in-out infinite;
}
.card.locked .medal::after { display: none; }
.hex { width: 100%; height: 100%; display: block; }
.mi { position: absolute; left: 50%; top: 50%; transform: translate(-50%,-50%); width: 34px; height: 34px; color: #fff; z-index: 1; }
.card.locked .mi { color: #94a3b8; }
.lock { position: absolute; right: 2px; bottom: 4px; width: 20px; height: 20px; display: flex; align-items: center; justify-content: center; background: rgba(15,23,42,.82); border: 1.5px solid rgba(255,255,255,.85); border-radius: 50%; z-index: 3; }
.lock-ic { width: 11px; height: 11px; color: #fff; }

.info { flex: 1; }
.name { font-size: 16px; font-weight: 750; color: #0f172a; }
.desc { font-size: 12px; color: #64748b; margin-top: 5px; line-height: 1.5; }
.tier-tag { display: inline-block; font-size: 11px; font-weight: 700; padding: 2px 9px; border-radius: 999px; border: 1px solid; margin-top: 9px; }

.foot { width: 100%; margin-top: 14px; }
.bar { height: 6px; border-radius: 999px; background: #eef2f7; overflow: hidden; margin-bottom: 7px; }
.bar .fill { height: 100%; border-radius: 999px; transition: width .5s ease; }
.status { font-size: 12px; color: #94a3b8; font-weight: 600; font-variant-numeric: tabular-nums; }
.status.ok { color: #16a34a; margin-bottom: 8px; }

.wear-btn {
  width: 100%; padding: 7px 0; border-radius: 10px; cursor: pointer;
  font-size: 13px; font-weight: 700; border: 1.5px solid #e2e8f0; background: #fff; color: var(--el-color-primary);
  transition: all .15s ease;
}
.wear-btn:hover:not(:disabled) { border-color: var(--el-color-primary-light-5); background: var(--el-color-primary-light-9); }
.wear-btn.on { background: linear-gradient(135deg, var(--c1, var(--el-color-primary)), var(--c2, #8b5cf6)); border-color: transparent; color: #fff; box-shadow: 0 6px 16px rgba(var(--el-color-primary-rgb, 79, 70, 229), .28); }
.wear-btn:disabled { opacity: .6; cursor: default; }

.skel-card { min-height: 220px; justify-content: center; gap: 12px; }
.skel-hex { width: 72px; height: 72px; border-radius: 18px; background: #eef2f7; animation: skel 1.2s ease-in-out infinite; }
.skel-line { height: 12px; border-radius: 6px; background: #eef2f7; animation: skel 1.2s ease-in-out infinite; }
.skel-line.w60 { width: 60%; }
.skel-line.w80 { width: 80%; }
@keyframes skel { 0%,100% { opacity: .55; } 50% { opacity: 1; } }

.empty { color: #94a3b8; font-size: 14px; padding: 48px 0; text-align: center; }
.empty a { color: var(--el-color-primary); cursor: pointer; }

@keyframes badge-bob {
  0%, 100% { transform: translateY(0); filter: drop-shadow(0 8px 16px var(--glow)); }
  50% { transform: translateY(-5px); filter: drop-shadow(0 16px 26px var(--glow)); }
}
@keyframes badge-shine {
  0% { background-position: 150% 0; }
  55%, 100% { background-position: -60% 0; }
}

html.dark .hero { background: linear-gradient(135deg, #1b1b2b 0%, #171722 100%); border-color: #2c2c3a; }
html.dark .hero h1 { color: #e8e8f0; }
html.dark .hp-bar { background: #2c2c3a; }
html.dark .worn-rack { background: #1e1e2c; border-color: #2c2c3a; }
html.dark .slot { background: #161622; border-color: #323244; }
html.dark .slot.filled { background: #232334; border-color: #3b3b54; }
html.dark .slot-empty { background: #262638; }
html.dark .slot-nm { color: #d6d9e6; }
html.dark .tiers { background: #23232e; }
html.dark .tier { color: #9aa0b4; }
html.dark .tier.on { background: #2c2c3a; color: var(--el-color-primary-dark-2); }
html.dark .tp { background: #1b1b26; border-color: #2c2c3a; color: #9aa0b4; }
html.dark .tp.on { background: rgba(99,102,241,.18); border-color: var(--el-color-primary); color: var(--el-color-primary-dark-2); }
html.dark .card { background: #1b1b26; border-color: #2c2c3a; }
html.dark .card.locked { background: #16161f; }
html.dark .card:not(.locked):hover { box-shadow: 0 14px 34px rgba(var(--el-color-primary-rgb, 99, 102, 241), .26); border-color: var(--el-color-primary-light-5); }
html.dark .card::before { opacity: .9; }
html.dark .name { color: #e8e8f0; }
html.dark .desc { color: #9aa0b4; }
html.dark .status { color: #8b8fa0; }
html.dark .bar { background: #2c2c3a; }
html.dark .wear-btn { background: #232334; border-color: #343448; }
html.dark .skel-hex, html.dark .skel-line { background: #262636; }

@media (max-width: 640px) {
  .hero { padding: 16px; gap: 14px; }
  .hero h1 { font-size: 20px; }
  .worn-rack { width: 100%; min-width: 0; }
  .grid { grid-template-columns: repeat(auto-fill, minmax(150px, 1fr)); gap: 10px; }
  .card { padding: 16px 12px 12px; }
  .medal { width: 68px; height: 68px; }
  .mi { width: 30px; height: 30px; }
}

@media (prefers-reduced-motion: reduce) {
  .card:not(.locked) .medal, .medal::after { animation: none !important; }
  .card:not(.locked) .medal { transform: none; }
}
</style>
