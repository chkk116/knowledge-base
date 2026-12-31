<template>
  <div class="page" v-if="data">
    <div class="score-card" :class="{ pass: data.record.passed, wait: data.record.pendingCount > 0 }">
      <div class="num">{{ data.record.score }}</div>
      <div class="txt">
        <template v-if="data.record.pendingCount > 0">待阅卷 · 当前为客观题得分</template>
        <template v-else>{{ data.record.passed ? '及格' : '未及格' }}</template>
      </div>
      <div class="time">用时 {{ Math.round(data.record.durationSec / 60) }} 分 {{ data.record.durationSec % 60 }} 秒</div>
    </div>

    <h2>逐题回顾</h2>
    <div v-for="(it, i) in data.items" :key="it.questionId" class="q" :class="it.pending ? 'wait' : (it.correct ? 'ok' : 'no')">
      <div class="qt">
        <b>{{ i + 1 }}.</b>
        <span class="qt-html" v-html="it.content"></span>
        <em v-if="it.pending">({{ typeText(it.type) }} · 待阅卷 · 满分 {{ it.maxScore }})</em>
        <em v-else>({{ typeText(it.type) }} · 得 {{ it.score }} 分<span v-if="it.maxScore"> / {{ it.maxScore }}</span>)</em>
      </div>
      <div class="ans">
        <span class="lab">你的答案：</span>
        <span :class="it.pending ? '' : (it.correct ? 'good' : 'bad')">{{ showAnswer(it) }}</span>
      </div>

      <!-- 客观题：正确选项；主观题：参考答案（若题库配置了） -->
      <div v-if="it.type !== 'FILL' && it.type !== 'ESSAY'" class="correct">
        <span class="lab">正确答案：</span>
        <div class="opt-list">
          <div v-for="o in correctOptions(it)" :key="o.label" class="opt-row">
            <b>{{ o.label }}</b><span v-html="o.content"></span>
          </div>
          <div v-if="!correctOptions(it).length" class="opt-none">—</div>
        </div>
      </div>
      <div v-else-if="(it.correctAnswer || []).length" class="correct">
        <span class="lab">参考答案：</span>
        <div class="opt-list">
          <div v-for="o in it.correctAnswer" :key="o.label" class="opt-row">
            <b v-if="o.label">{{ o.label }}</b><span v-html="o.content"></span>
          </div>
        </div>
      </div>

      <!-- 阅卷批注：管理员给主观题写的扣分原因 -->
      <div v-if="it.comment" class="cmt">
        <span class="lab">阅卷批注：</span><span>{{ it.comment }}</span>
      </div>

      <div v-if="it.analysis" class="ana">
        <span class="lab">解析：</span><span v-html="it.analysis"></span>
      </div>
      <div v-if="it.sourceDocId && it.sourceShareId" class="src-box">
        <a class="src-link" :href="'/doc-shares/' + it.sourceShareId + '?doc=' + it.sourceDocId" target="_blank" rel="noopener noreferrer">查看原文出处 ↗</a>
        <span v-if="it.sourceQuote" class="src-q">「{{ it.sourceQuote }}」</span>
      </div>
    </div>

    <el-button @click="$router.push('/exams')">返回考试列表</el-button>
  </div>
  <div v-else-if="err" class="tip err-wrap">
    <p>{{ err }}</p>
    <el-button @click="$router.push('/exams')">返回考试列表</el-button>
  </div>
  <div v-else class="tip">加载中…</div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { examRecord } from '../api/training'
import { errMsg } from '../utils/errMsg'

const route = useRoute()
const router = useRouter()
const data = ref(null)
const err = ref('')

const typeText = (t) => ({ SINGLE: '单选', MULTI: '多选', JUDGE: '判断', FILL: '填空', ESSAY: '简答' }[t] || t)
// 你的答案：多选题存的是 "A,B"，展示成「A、B」；主观题原样显示
const showAnswer = (it) => {
  const raw = String(it.userAnswer || '').trim()
  if (!raw) return '（未作答）'
  if (['SINGLE', 'MULTI', 'JUDGE'].includes(it.type)) return raw.split(',').map((s) => s.trim()).filter(Boolean).join('、')
  return raw
}
// 正确答案：逐条列出（审查 r10：原来用「；」拼成一行，长选项挤成一团没法看）
const correctOptions = (it) => (it.options || []).filter((o) => o.isCorrect)

const load = () => {
  err.value = ''
  examRecord(route.params.id)
    .then((r) => { data.value = r.data || r })
    .catch((e) => { err.value = errMsg(e, '考试记录加载失败，可能无权限或记录不存在') })
}
onMounted(load)
</script>

<style scoped>
.page { max-width: 860px; margin: 0 auto; padding: 24px 16px 60px; }
.score-card { text-align: center; padding: 22px; border-radius: 16px; background: #fef2f2; border: 1px solid #fecaca; margin-bottom: 22px; }
.score-card.pass { background: #f0fdf4; border-color: #bbf7d0; }
.score-card.wait { background: #fffbeb; border-color: #fde68a; }
.num { font-size: 42px; font-weight: 800; color: #dc2626; }
.score-card.pass .num { color: #16a34a; }
.score-card.wait .num { color: #b45309; }
.txt { color: #64748b; font-size: 14px; }
.time { color: #94a3b8; font-size: 12px; margin-top: 4px; }
h2 { font-size: 17px; margin: 8px 0 14px; }
.q { background: #fff; border: 1px solid #eef2f7; border-radius: 12px; padding: 14px 16px; margin-bottom: 12px; border-left: 4px solid #cbd5e1; }
.q.ok { border-left-color: #16a34a; }
.q.no { border-left-color: #dc2626; }
.q.wait { border-left-color: #f59e0b; }
.cmt { font-size: 13px; margin: 6px 0; color: #b45309; background: #fffbeb; border-radius: 8px; padding: 6px 10px; }
html.dark .cmt { background: #3a2f1a; color: #fbbf24; }
.qt { font-size: 15px; line-height: 1.6; margin-bottom: 10px; }
.qt-html { display: inline; }
.qt-html :deep(p) { margin: 2px 0; }
.qt-html :deep(img) { max-width: 100%; height: auto; border-radius: 6px; }
.qt em { color: #94a3b8; font-style: normal; font-size: 12px; font-weight: 400; margin-left: 6px; }
.ans, .correct { font-size: 13px; margin: 4px 0; display: flex; gap: 4px; }
.opt-list { display: flex; flex-direction: column; gap: 3px; }
.opt-row { display: flex; gap: 6px; line-height: 1.55; color: #16a34a; }
.opt-row b { flex: none; }
.opt-none { color: #94a3b8; }
.lab { color: #94a3b8; flex: none; }
.good { color: #16a34a; }
.bad { color: #dc2626; }
.ana { color: #64748b; font-size: 13px; margin-top: 6px; display: flex; gap: 4px; line-height: 1.6; }
.src-box { margin-top: 8px; padding: 6px 10px; border-left: 3px solid #94a3b8; background: #f8fafc; border-radius: 6px; font-size: 12px; color: #475569; display: flex; flex-wrap: wrap; gap: 6px; align-items: baseline; }
.src-link { color: var(--el-color-primary); text-decoration: none; font-weight: 500; }
.src-q { flex: 1; min-width: 160px; }
html.dark .src-box { background: #141422; border-left-color: #475569; color: #cbd5e1; }
.tip { text-align: center; color: #94a3b8; padding: 60px 0; }
.err-wrap { display: flex; flex-direction: column; align-items: center; gap: 12px; color: #dc2626; }
html.dark .score-card { background: rgba(239, 68, 68, .12); border-color: rgba(248, 113, 113, .32); }
html.dark .score-card.pass { background: rgba(22, 163, 74, .12); border-color: rgba(74, 222, 128, .3); }
html.dark .score-card.wait { background: rgba(245, 158, 11, .12); border-color: rgba(251, 191, 36, .32); }
html.dark .score-card .txt { color: #cbd5e1; }
html.dark .err-wrap { color: #fca5a5; }
html.dark .q { background: #1b1b2e; border-color: #2c2c44; border-left-color: #475569; }
html.dark .q.ok { border-left-color: #16a34a; }
html.dark .q.no { border-left-color: #dc2626; }
html.dark .q.wait { border-left-color: #f59e0b; }

/* ===================== 响应式布局（追加在末尾） ===================== */
@media (max-width: 1024px) {
  .page { padding: 20px 14px 48px; }
  .q { padding: 12px 14px; }
}

@media (max-width: 640px) {
  .page { padding: 14px 12px 40px; }
  .score-card { padding: 16px; margin-bottom: 18px; }
  .num { font-size: 34px; }
  .txt { font-size: 13px; }
  h2 { font-size: 16px; margin: 6px 0 12px; }
  .q { padding: 12px; margin-bottom: 10px; }
  .qt { font-size: 14px; overflow-wrap: anywhere; }
  .ans, .correct { font-size: 12.5px; overflow-wrap: anywhere; }
  .ana { font-size: 12.5px; }
}
</style>
