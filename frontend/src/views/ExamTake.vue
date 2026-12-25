<template>
  <div class="exam" v-if="paper">
    <!-- 顶部信息条：蓝白 -->
    <header class="exam-head">
      <div class="exam-head-inner">
        <div class="exam-title">
          <el-icon class="back" @click="$router.push('/exams')"><ArrowLeft /></el-icon>
          <div>
            <h1>{{ paper.paper.title }}</h1>
            <div class="exam-meta">
              <span>满分 {{ paper.paper.totalScore }}</span>
              <span>及格 {{ paper.paper.passScore }}</span>
              <!-- 题量和限时无关：原来绑在 durationMin 上，不限时试卷就不显示题量 -->
              <span>题量 {{ paper.questions.length }}</span>
            </div>
          </div>
        </div>
        <div v-if="paper.paper.durationMin" class="exam-timer" :class="{ warn: remain <= 60 }">
          <el-icon><Clock /></el-icon>
          <span>{{ fmt(remain) }}</span>
        </div>
      </div>
    </header>

    <div class="exam-body skc-content-box">
      <!-- 答题卡进度 -->
      <div class="exam-progress">
        已答 <b>{{ answered }}</b> / {{ paper.questions.length }} 题
        <el-progress class="exam-bar" :percentage="progress" :stroke-width="6" color="#4379c6" :show-text="false" />
      </div>

      <!-- 答题卡：50 题时靠肉眼滚到底找漏题太痛苦（UI 评审 2026-12-08） -->
      <div class="sheet-wrap">
        <button type="button" class="sheet-toggle" @click="sheetOpen = !sheetOpen">
          {{ sheetOpen ? '收起答题卡' : '答题卡' }}
        </button>
        <div v-if="sheetOpen" class="sheet-mask" @click="sheetOpen = false" />
        <div v-if="sheetOpen" class="sheet">
          <div class="sheet-head">
            <span>已答 <b>{{ answered }}</b> / {{ paper.questions.length }}</span>
            <button v-if="firstUnanswered >= 0" type="button" class="sheet-jump" @click="jumpTo(firstUnanswered)">
              定位未答
            </button>
          </div>
          <div class="sheet-grid">
            <button v-for="(q, i) in paper.questions" :key="'s' + q.id" type="button"
                    class="sheet-cell" :class="{ done: isAnswered(q) }" @click="jumpTo(i)">
              {{ i + 1 }}
            </button>
          </div>
        </div>
      </div>

      <div class="qs">
        <div v-for="(q, i) in paper.questions" :key="q.id" :id="'q-' + q.id" class="q">
          <div class="qt">
            <span class="q-no">{{ i + 1 }}</span>
            <span class="q-text">{{ q.content }}</span>
            <em class="q-type">{{ typeText(q.type) }} · {{ q.score }}分</em>
          </div>

          <div v-if="q.type === 'SINGLE' || q.type === 'JUDGE'" class="opts">
            <label v-for="o in q.options" :key="o.id" class="opt" :class="{ checked: pick[q.id] === o.label }">
              <input type="radio" :name="'q' + q.id" :value="o.label" v-model="pick[q.id]" />
              <span class="opt-mark">{{ o.label }}</span>
              <span class="opt-content">{{ o.content }}</span>
            </label>
          </div>

          <div v-else-if="q.type === 'MULTI'" class="opts">
            <label v-for="o in q.options" :key="o.id" class="opt" :class="{ checked: (multi[q.id] || []).includes(o.label) }">
              <input type="checkbox" :value="o.label" v-model="multi[q.id]" />
              <span class="opt-mark square">{{ o.label }}</span>
              <span class="opt-content">{{ o.content }}</span>
            </label>
          </div>

          <div v-else class="fill">
            <el-input
              v-model="text[q.id]"
              :type="q.type === 'ESSAY' ? 'textarea' : 'text'"
              :rows="q.type === 'ESSAY' ? 4 : 1"
              :placeholder="q.type === 'FILL' ? '请填写答案' : '请作答'"
            />
          </div>
        </div>
      </div>

      <div class="exam-foot">
        <el-button @click="quitExam">退出</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">交卷</el-button>
      </div>
    </div>
  </div>
  <div v-else class="exam-tip">加载试卷中…</div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Clock } from '@element-plus/icons-vue'
import { getPaper, startExam, submitExam, abandonExam } from '../api/training'
import { errMsg } from '../utils/errMsg'
import { useUnsavedGuard } from '../composables/useUnsavedGuard'
import { toDate } from '../utils/time'

const route = useRoute()
const router = useRouter()
const paper = ref(null)
const pick = reactive({})       // 单选/判断：questionId -> label
const multi = reactive({})      // 多选：questionId -> [label]
const text = reactive({})       // 填空/简答：questionId -> string
const recordId = ref(null)
const submitting = ref(false)
const submitted = ref(false)     // 交卷成功后放行离开守卫
const remain = ref(0)
// 服务端固化的交卷截止时间（毫秒时间戳）：限时以它为准，不能每次进页面都按整场时长重算，
// 否则刷新/重进就能把本地倒计时重置成满格，界面显示的时间远多于真实剩余时间（服务端仍会拒卷）
const deadlineTs = ref(0)
let timer = null
let unmounted = false   // 卸载标记：异步回调里据此提前返回，防止卸载后重建定时器（H8）

/** 单题是否已作答（答题卡和交卷提示共用同一套判定） */
const isAnswered = (q) => {
  if (!q) return false
  if (q.type === 'MULTI') return (multi[q.id] || []).length > 0
  if (q.type === 'SINGLE' || q.type === 'JUDGE') return !!pick[q.id]
  return !!text[q.id]
}
const answered = computed(() => paper.value
  ? paper.value.questions.filter(isAnswered).length
  : 0)
/** 第一道未答题的下标（-1 = 全答完了） */
const firstUnanswered = computed(() => paper.value
  ? paper.value.questions.findIndex((q) => !isAnswered(q))
  : -1)

// ---- 答题卡 ----
const sheetOpen = ref(false)
function jumpTo(i) {
  const q = paper.value && paper.value.questions[i]
  if (!q) return
  sheetOpen.value = false   // 跳完就收起：覆盖层留着会挡住刚定位到的那道题
  const el = document.getElementById('q-' + q.id)
  if (el) el.scrollIntoView({ behavior: 'smooth', block: 'center' })
}
const progress = computed(() => paper.value
  ? Math.round(answered.value / paper.value.questions.length * 100)
  : 0)

const fmt = (s) => {
  const m = Math.floor(s / 60), ss = s % 60
  return m + ':' + String(ss).padStart(2, '0')
}
const typeText = (t) => ({ SINGLE: '单选', MULTI: '多选', JUDGE: '判断', FILL: '填空', ESSAY: '简答' }[t] || t)

const load = () => {
  getPaper(route.params.id).then(r => {
    if (unmounted) return   // 卸载后迟到的响应：不建定时器、不触发自动交卷（2026-10-13 审查 H8）
    paper.value = r.data || r
    // 服务端只在「已开考且未超时」时下发题目。GET 不再 403 之后，直接访问 / 超时后刷新的
    // 场景会拿到 started=false + 空题目：页面会变成「0 题卷」，既不能作答又可能误交白卷。
    if (paper.value.started !== true) {
      ElMessage.warning(paper.value.expired ? '考试已超时结束，请重新开始' : '请先开始考试')
      router.push('/exams')
      return
    }
    // 多选题选中集合预初始化：checkbox v-model 绑到 undefined 会被当布尔开关，后续 .includes 直接崩（2026-10-13 审查 C5）
    paper.value.questions.forEach(q => {
      if (q.type === 'MULTI' && !Array.isArray(multi[q.id])) multi[q.id] = []
    })
    if (paper.value.paper.durationMin) {
      if (timer) clearInterval(timer)   // 防止重复进入时叠出多个倒计时
      // 有服务端截止时间就按它算剩余；缺失（旧记录/不限时）才退回按整场时长计时
      remain.value = deadlineTs.value
        ? Math.max(0, Math.round((deadlineTs.value - Date.now()) / 1000))
        : paper.value.paper.durationMin * 60
      timer = setInterval(() => {
        remain.value--
        if (remain.value <= 0) { clearInterval(timer); doSubmit() }
      }, 1000)
    }
  }).catch(e => { ElMessage.error(errMsg(e, '试卷加载失败')); router.push('/exams') })
}
// 防泄题：必须先 start 成功（拿到 recordId）才拉题目；start 被前置校验拦截时绝不加载试卷
const begin = () => startExam(route.params.id)
  .then(r => {
    const rec = r.data || r
    recordId.value = rec.id
    // 复用进行中的记录时，服务端会回传该记录真实的 deadlineAt
    // 用 toDate 解析：后端 6 位微秒 LocalDateTime 在旧 Safari/WebView 里 new Date() 会得 NaN，倒计时直接失效
    const dl = rec.deadlineAt ? toDate(rec.deadlineAt).getTime() : 0
    deadlineTs.value = Number.isNaN(dl) ? 0 : dl
    load()
  })
  .catch(e => {
    ElMessage.error(errMsg(e, '开始考试失败'))
    router.push('/exams')
  })

const buildItems = () => paper.value.questions.map(q => {
  let answer
  if (q.type === 'MULTI') answer = multi[q.id] || []
  else if (q.type === 'SINGLE' || q.type === 'JUDGE') answer = pick[q.id] ? [pick[q.id]] : []
  else answer = text[q.id] ? [text[q.id]] : []
  return { questionId: q.id, answer }
})

const submit = async () => {
  if (!recordId.value) { ElMessage.warning('考试未开始'); return }
  if (submitting.value || submitted.value) return
  // 交卷二次确认（N68）：此前点一下就直接交卷，误点无法挽回
  try {
    await ElMessageBox.confirm(
      `已作答 ${answered.value} / ${paper.value.questions.length} 题。交卷后立即出成绩且不能修改，确定交卷？`,
      '确认交卷', { type: 'warning', confirmButtonText: '交卷', cancelButtonText: '继续作答' })
  } catch { return }
  doSubmit()
}

const doSubmit = () => {
  if (!recordId.value) { ElMessage.warning('考试未开始'); return }
  if (submitting.value) return   // 倒计时归零自动交卷与手动点击可能同时触发，只放行一次
  submitting.value = true
  submitExam(route.params.id, recordId.value, buildItems())
    .then(() => { submitted.value = true; clearInterval(timer); router.push('/exams/records/' + recordId.value) })
    .catch(e => { submitting.value = false; ElMessage.error(errMsg(e, '交卷失败')) })
}

// 退出即作废：调后端删掉进行中记录，避免留下 0 分未及格、还占掉一次考试机会
async function quitExam() {
  try {
    await ElMessageBox.confirm('退出后本次作答作废，不计入考试次数。确定退出？', '退出考试', { type: 'warning' })
  } catch { return }
  try {
    if (recordId.value) await abandonExam(recordId.value)
  } catch (e) { /* 作废失败也不拦用户退出 */ }
  submitted.value = true   // 标志置位，避免离开守卫再弹一次
  clearInterval(timer)
  router.push('/exams')
}

// 试卷加载后到交卷前，误点侧边栏 / 返回 / 退出 / 关标签页都要先确认
useUnsavedGuard(() => !submitted.value && !!paper.value, '考试尚未交卷，离开会丢失本次作答，确定离开吗？', {
  // 一题未答就离开：直接作废进行中记录，不占考试次数、不留下 0 分记录（E1/N57）
  onConfirmLeave: async () => {
    if (answered.value === 0 && recordId.value) {
      try { await abandonExam(recordId.value) } catch { /* 作废失败只是留下一条待结算记录 */ }
    }
  },
})

onMounted(() => { begin() })
onUnmounted(() => { unmounted = true; clearInterval(timer) })
</script>

<style scoped>
.exam { min-height: 100%; background: #f4f6f9; }
html.dark .exam { background: #0e0e1a; }
.exam-tip { text-align: center; color: #94a3b8; padding: 60px 0; }

/* 顶部信息条 */
.exam-head { background: #fff; border-bottom: 1px solid #e8eef6; position: sticky; top: 0; z-index: 10; }
html.dark .exam-head { background: #1b1b2e; border-bottom-color: #2c2c44; }
.exam-head-inner { max-width: 860px; margin: 0 auto; padding: 14px 16px; display: flex; align-items: center; justify-content: space-between; }
.exam-title { display: flex; align-items: center; gap: 12px; }
.back { font-size: 20px; color: var(--el-color-primary); cursor: pointer; }
html.dark .back { color: var(--el-color-primary-dark-2); }
.exam-title h1 { margin: 0; font-size: 19px; color: #25396f; }
html.dark .exam-title h1 { color: #cdd6f4; }
.exam-meta { color: #94a3b8; font-size: 13px; display: flex; gap: 14px; margin-top: 4px; }
.exam-timer { display: flex; align-items: center; gap: 6px; font-size: 18px; font-weight: 700; color: var(--el-color-primary); font-variant-numeric: tabular-nums; }
html.dark .exam-timer { color: var(--el-color-primary-dark-2); }
.exam-timer.warn { color: #ef6d59; }

/* 主体 */
.exam-body { padding: 20px 16px 60px; }
.exam-progress { color: #5a6b86; font-size: 13px; margin-bottom: 16px; display: flex; align-items: center; gap: 10px; }
html.dark .exam-progress { color: #a6adc8; }
.exam-progress b { color: var(--el-color-primary); font-variant-numeric: tabular-nums; }
html.dark .exam-progress b { color: var(--el-color-primary-dark-2); }
.exam-bar { flex: 1; max-width: 280px; }

.q { background: #fff; border: 1px solid #eef2f7; border-radius: 14px; padding: 18px 20px; margin-bottom: 14px; box-shadow: 0 2px 10px rgba(67,121,198,.05); }
html.dark .q { background: #1b1b2e; border-color: #2c2c44; }
.qt { font-size: 15px; line-height: 1.6; margin-bottom: 14px; color: #25396f; display: flex; gap: 10px; align-items: flex-start; }
html.dark .qt { color: #cdd6f4; }
.q-no { flex: 0 0 24px; height: 24px; border-radius: 7px; background: var(--el-color-primary); color: #fff; font-size: 13px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; font-variant-numeric: tabular-nums; }
html.dark .q-no { background: var(--el-color-primary); color: #fff; }
.q-text { flex: 1; }
.q-type { color: #94a3b8; font-style: normal; font-size: 12px; font-weight: 400; white-space: nowrap; }

.opts { display: flex; flex-direction: column; gap: 10px; padding-left: 34px; }
.opt { display: flex; gap: 10px; align-items: center; cursor: pointer; font-size: 14px; padding: 10px 12px; border: 1px solid #eef2f7; border-radius: 10px; transition: all .15s; }
html.dark .opt { border-color: #2c2c44; }
.opt:hover { border-color: var(--el-color-primary-light-5); background: var(--el-color-primary-light-9); }
html.dark .opt:hover { background: var(--el-color-primary-light-9); border-color: var(--el-color-primary-light-5); }
.opt input { display: none; }
.opt-mark { flex: 0 0 26px; height: 26px; border-radius: 50%; border: 1.5px solid var(--el-color-primary-light-5); color: var(--el-color-primary); font-size: 13px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; transition: all .15s; }
.opt-mark.square { border-radius: 7px; }
html.dark .opt-mark { border-color: var(--el-color-primary-light-5); color: var(--el-color-primary-dark-2); }
.opt.checked { border-color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
html.dark .opt.checked { border-color: var(--el-color-primary); background: var(--el-color-primary-light-8); }
.opt.checked .opt-mark { background: var(--el-color-primary); color: #fff; border-color: var(--el-color-primary); }
html.dark .opt.checked .opt-mark { background: var(--el-color-primary); border-color: var(--el-color-primary); color: #fff; }
.opt-content { line-height: 1.5; }

.fill { padding-left: 34px; }
.exam-foot { display: flex; justify-content: flex-end; gap: 12px; margin-top: 22px; }

/* ===================== 响应式布局（追加在末尾） ===================== */
@media (max-width: 1024px) {
  .exam-head-inner { padding: 12px 14px; }
  .exam-body { padding: 16px 14px 48px; }
  .q { padding: 16px; }
  .opts, .fill { padding-left: 20px; }
}

@media (max-width: 640px) {
  .exam-head-inner { padding: 10px 12px; gap: 10px; }
  .exam-title { gap: 8px; min-width: 0; }
  .exam-title h1 { font-size: 16px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .exam-meta { gap: 10px; font-size: 12px; flex-wrap: wrap; }
  .exam-timer { font-size: 16px; }

  /* 答题进度条：独占一行，不再挤压标题 */
  .exam-progress { flex-wrap: wrap; gap: 8px; font-size: 12.5px; }
  .exam-bar { flex: 1 1 100%; max-width: 100%; }

  .exam-body { padding: 14px 12px 40px; }
  .q { padding: 14px 12px; margin-bottom: 12px; }
  .qt { font-size: 14px; gap: 8px; flex-wrap: wrap; }
  .q-type { margin-left: 32px; }

  /* 选项：整行可点、长内容自动换行 */
  .opts { padding-left: 0; gap: 8px; }
  .opt { padding: 10px; font-size: 13.5px; }
  .opt-content { flex: 1; min-width: 0; overflow-wrap: anywhere; }
  .fill { padding-left: 0; }

  .exam-foot { gap: 10px; }
  .exam-foot :deep(.el-button) { flex: 1 1 calc(50% - 5px); margin-left: 0; }
}


/* ---- 答题卡 ---- */
/* 不用 sticky：.exam-head 已经 sticky 在 top:0，两个一起粘会互相覆盖 */
.sheet-wrap { position: relative; z-index: 20; display: flex; justify-content: flex-end; padding: 6px 0; }
.sheet-mask { position: fixed; inset: 0; z-index: 19; }
.sheet-toggle {
  border: 1px solid var(--kb-line-2); background: #fff; color: #334155;
  border-radius: 999px; padding: 5px 14px; font-size: 12.5px; cursor: pointer;
}
.sheet-toggle:hover { border-color: var(--el-color-primary); color: var(--el-color-primary); }
.sheet {
  position: absolute; right: 0; top: 38px; width: 260px; padding: 12px;
  background: #fff; border: 1px solid var(--kb-line); border-radius: 12px;
  box-shadow: 0 12px 32px rgba(16, 24, 40, .14);
}
.sheet-head { display: flex; align-items: center; justify-content: space-between; font-size: 12.5px; color: #475569; margin-bottom: 8px; }
.sheet-jump {
  border: 0; background: transparent; color: var(--el-color-primary); font-size: 12px; cursor: pointer; padding: 0;
}
.sheet-grid { display: grid; grid-template-columns: repeat(6, 1fr); gap: 6px; }
.sheet-cell {
  height: 30px; border-radius: 6px; border: 1px solid var(--kb-line-2);
  background: #fff; color: #64748b; font-size: 12px; cursor: pointer;
}
.sheet-cell.done { background: var(--el-color-primary); border-color: var(--el-color-primary); color: #fff; }
html.dark .sheet-toggle, html.dark .sheet, html.dark .sheet-cell { background: var(--el-bg-color-overlay); color: #cbd5e1; }
html.dark .sheet-head { color: #cbd5e1; }   /* 漏了这条时「已答 x / y」是浅底深字，暗色下几乎看不见 */
html.dark .sheet-cell.done { background: var(--el-color-primary); color: #fff; }
</style>
