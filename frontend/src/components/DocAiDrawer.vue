<script setup>
/**
 * 文章阅读页「AI 伴读」侧栏抽屉（体验检查建议四）：
 *  - 不离开当前文章即可就地提问（严格限定 scope: { docIds: [doc.id] }，不串答全库噪音）
 *  - 顶部一键串起学习闭环：总结要点 / 生成复习卡片（可勾选存入复习卡片）/ 出 3 道自测题（抽屉内直接作答并可存入个人题库）
 */
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Promotion, VideoPause, Reading, Postcard, Trophy } from '@element-plus/icons-vue'
import { aiAsk, aiAskStream } from '../api/ai'
import { createFlashcard } from '../api/flashcard'
import { selfExamBatchCreate } from '../api/training'
import { useMarkdownView } from '../features/ai/useMarkdownView'
import { parseFlashcardsFromAi, parseQuizFromAi } from '../utils/aiLearningParse'
import { errMsg } from '../utils/errMsg'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  doc: { type: Object, default: null },
  /** 共享文档空间 id：为空时按公开文章（docIds）检索；非空时按共享文档（shareIds + shareDocIds）检索 */
  shareId: { type: Number, default: null },
})
const emit = defineEmits(['update:modelValue'])

const router = useRouter()
const { renderMarkdown } = useMarkdownView()

const messages = ref([])     // [{ role: 'user'|'ai', content, streaming?, cards?, quiz?, saving? }]
const input = ref('')
const busy = ref(false)
const scrollRef = ref(null)
let abortCtrl = null
let convId = null

const docId = computed(() => Number(props.doc?.id) || null)
const shareIdNum = computed(() => Number(props.shareId) || null)
const docTitle = computed(() => props.doc?.title || '当前文档')
const scopeOfDoc = () => {
  if (!docId.value) return null
  if (shareIdNum.value) {
    return { shareIds: [shareIdNum.value], shareDocIds: [docId.value] }
  }
  return { docIds: [docId.value] }
}

watch([docId, shareIdNum], () => {
  abortCtrl?.abort()
  messages.value = []
  input.value = ''
  busy.value = false
  convId = null
})

onBeforeUnmount(() => { abortCtrl?.abort() })

async function scrollToBottom() {
  await nextTick()
  const el = scrollRef.value
  if (el) el.scrollTop = el.scrollHeight
}

function stopGen() {
  abortCtrl?.abort()
}

function openFullAiChat() {
  emit('update:modelValue', false)
  const query = {}
  if (shareIdNum.value && docId.value) {
    query.shareId = String(shareIdNum.value)
    query.shareDocId = String(docId.value)
    query.docTitle = docTitle.value
  } else if (docId.value) {
    query.docId = String(docId.value)
    query.docTitle = docTitle.value
  }
  router.push({ path: '/ai/chat', query })
}

async function askDoc(promptText, displayText = null) {
  const q = String(promptText || '').trim()
  if (!q || busy.value || !docId.value) return
  messages.value.push({ role: 'user', content: displayText || q })
  const aiMsg = { role: 'ai', content: '', streaming: true }
  messages.value.push(aiMsg)
  busy.value = true
  input.value = ''
  await scrollToBottom()

  abortCtrl = new AbortController()
  try {
    let res
    try {
      res = await aiAskStream(q, convId, 'kb', {
        scope: scopeOfDoc(),
        signal: abortCtrl.signal,
        onDelta: (d) => {
          aiMsg.content += d
          messages.value = [...messages.value]
          scrollToBottom()
        },
      })
    } catch (err) {
      if (err && err.status === 404) {
        const { data } = await aiAsk(q, convId, 'kb', {
          scope: scopeOfDoc(),
          signal: abortCtrl.signal,
        })
        res = data
      } else {
        throw err
      }
    }
    if (res?.conversationId) convId = res.conversationId
    aiMsg.content = res?.answer || aiMsg.content || '（暂无返回）'
  } catch (e) {
    const canceled = e && (e.name === 'AbortError' || e.name === 'CanceledError' || e.code === 'ERR_CANCELED')
    if (!aiMsg.content) aiMsg.content = canceled ? '（已停止）' : ('请求失败：' + errMsg(e, '请稍后重试'))
  } finally {
    aiMsg.streaming = false
    messages.value = [...messages.value]
    busy.value = false
    abortCtrl = null
    scrollToBottom()
  }
}

function summarizeDoc() {
  askDoc(
    '请基于这篇文章，用清晰的结构总结：1）一句话核心结论；2）3~5 条关键要点；3）读者最容易忽略的注意事项或可执行清单。',
    '总结这篇文章的核心要点'
  )
}

async function generateCards() {
  if (busy.value || !docId.value) return
  messages.value.push({ role: 'user', content: '提炼本文重点，生成复习卡片' })
  const aiMsg = { role: 'ai', content: '正在提炼复习卡片…', streaming: true, cards: [], savedCards: false, saving: false }
  messages.value.push(aiMsg)
  busy.value = true
  await scrollToBottom()

  abortCtrl = new AbortController()
  const prompt =
    '请严格依据这篇文章的内容，提炼 4 张最值得记忆的问/答复习卡片。'
    + '只输出 JSON 数组，不要输出任何额外解释，格式：[{"front":"问题","back":"简明准确的答案"}]'
  try {
    const { data } = await aiAsk(prompt, convId, 'kb', { scope: scopeOfDoc(), signal: abortCtrl.signal })
    if (data?.conversationId) convId = data.conversationId
    const cards = parseFlashcardsFromAi(data?.answer || '')
    if (cards.length) {
      aiMsg.content = `已根据本文提炼 **${cards.length} 张复习卡片**，勾选后可一键存入复习卡：`
      aiMsg.cards = cards
    } else {
      aiMsg.content = data?.answer || '未能解析出结构化卡片，请重试。'
    }
  } catch (e) {
    aiMsg.content = '生成失败：' + errMsg(e, '请稍后重试')
  } finally {
    aiMsg.streaming = false
    messages.value = [...messages.value]
    busy.value = false
    abortCtrl = null
    scrollToBottom()
  }
}

async function saveCards(m) {
  const chosen = (m.cards || []).filter((c) => c.selected)
  if (!chosen.length) { ElMessage.warning('请至少勾选一张卡片'); return }
  m.saving = true
  messages.value = [...messages.value]
  let ok = 0
  try {
    for (const c of chosen) {
      await createFlashcard({
        front: c.front,
        back: c.back,
        source: docTitle.value,
        shareId: shareIdNum.value || undefined,
        docId: docId.value,
      })
      ok++
    }
    m.savedCards = true
    ElMessage.success(`已存入 ${ok} 张复习卡片`)
  } catch (e) {
    ElMessage.error(ok > 0 ? `已存入 ${ok} 张，其余失败` : errMsg(e, '存入失败'))
  } finally {
    m.saving = false
    messages.value = [...messages.value]
  }
}

async function generateQuiz() {
  if (busy.value || !docId.value) return
  messages.value.push({ role: 'user', content: '基于本文出 3 道自测题' })
  const aiMsg = { role: 'ai', content: '正在出题…', streaming: true, quiz: [], savedQuiz: false, saving: false }
  messages.value.push(aiMsg)
  busy.value = true
  await scrollToBottom()

  abortCtrl = new AbortController()
  const prompt =
    '请严格依据这篇文章的内容，出 3 道高质量单选题用于自测。'
    + '只输出 JSON 数组，不要输出任何额外文字，格式：'
    + '[{"stem":"题干","options":["A. 选项1","B. 选项2","C. 选项3","D. 选项4"],"answer":"A","analysis":"简短解析","quote":"原文对应依据"}]'
  try {
    const { data } = await aiAsk(prompt, convId, 'kb', { scope: scopeOfDoc(), signal: abortCtrl.signal })
    if (data?.conversationId) convId = data.conversationId
    const quiz = parseQuizFromAi(data?.answer || '')
    if (quiz.length) {
      aiMsg.content = `已生成 **${quiz.length} 道自测题**，可直接点击选项检验掌握度：`
      aiMsg.quiz = quiz
    } else {
      aiMsg.content = data?.answer || '未能解析出结构化题目，请重试。'
    }
  } catch (e) {
    aiMsg.content = '出题失败：' + errMsg(e, '请稍后重试')
  } finally {
    aiMsg.streaming = false
    messages.value = [...messages.value]
    busy.value = false
    abortCtrl = null
    scrollToBottom()
  }
}

async function saveQuiz(m) {
  if (!m.quiz?.length) return
  m.saving = true
  messages.value = [...messages.value]
  try {
    const items = m.quiz.map((q) => ({
      question: {
        type: 'SINGLE',
        content: q.stem,
        analysis: q.analysis,
        difficulty: 2,
        category: props.doc?.category || '',
        sourceShareId: shareIdNum.value || null,
        sourceDocId: docId.value,
        sourceQuote: q.quote || null,
      },
      options: q.options.map((o) => ({ label: o.label, content: o.content, isCorrect: !!o.isCorrect })),
    }))
    await selfExamBatchCreate(items)
    m.savedQuiz = true
    ElMessage.success(`已加入个人题库 ${items.length} 道题`)
  } catch (e) {
    ElMessage.error(errMsg(e, '入库失败'))
  } finally {
    m.saving = false
    messages.value = [...messages.value]
  }
}

function onInputKey(e) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    askDoc(input.value)
  }
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    direction="rtl"
    size="430px"
    :modal="false"
    :lock-scroll="false"
    class="doc-ai-drawer"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template #header>
      <div class="dad-head">
        <div class="dad-title-wrap">
          <span class="dad-badge">AI 伴读</span>
          <span class="dad-doc" :title="docTitle">已锁定：{{ docTitle }}</span>
        </div>
        <button type="button" class="dad-open-full" @click="openFullAiChat">全屏对话 ↗</button>
      </div>
    </template>

    <div class="dad-wrap">
      <!-- 学习功能快捷条：总结 / 复习卡片 / 自测出题 -->
      <div class="dad-tools">
        <button type="button" class="dad-tool" :disabled="busy" @click="summarizeDoc">
          <el-icon><Reading /></el-icon><span>总结要点</span>
        </button>
        <button type="button" class="dad-tool" :disabled="busy" @click="generateCards">
          <el-icon><Postcard /></el-icon><span>生成复习卡片</span>
        </button>
        <button type="button" class="dad-tool" :disabled="busy" @click="generateQuiz">
          <el-icon><Trophy /></el-icon><span>出 3 道自测题</span>
        </button>
      </div>

      <!-- 对话流 -->
      <div ref="scrollRef" class="dad-body">
        <div v-if="!messages.length" class="dad-empty">
          <div class="dad-empty-t">针对当前文章随时提问</div>
          <p class="dad-empty-s">回答严格限定在本文内容范围内，不离开当前页面。</p>
          <div class="dad-sugs">
            <button type="button" @click="askDoc('这篇文章的核心步骤或关键结论是什么？')">核心步骤是什么？</button>
            <button type="button" @click="askDoc('文中有哪些容易踩坑或必须注意的前提条件？')">有哪些注意事项？</button>
            <button type="button" @click="askDoc('请用通俗的话给新人解释这篇文章的重点。')">用通俗语言解释</button>
          </div>
        </div>

        <div v-else class="dad-msgs">
          <div v-for="(m, i) in messages" :key="i" class="dad-msg" :class="m.role">
            <div v-if="m.role === 'user'" class="dad-user-bubble">{{ m.content }}</div>
            <div v-else class="dad-ai-box">
              <div class="dad-md" v-html="renderMarkdown(m.content || (m.streaming ? '思考中…' : ''))"></div>

              <!-- 可勾选保存的复习卡片预览 -->
              <div v-if="m.cards && m.cards.length" class="dad-cards">
                <label v-for="(c, ci) in m.cards" :key="ci" class="dad-card-item">
                  <input v-model="c.selected" type="checkbox" :disabled="m.savedCards" />
                  <span class="dad-card-txt">
                    <b>问：{{ c.front }}</b>
                    <span>答：{{ c.back }}</span>
                  </span>
                </label>
                <div class="dad-card-foot">
                  <el-button size="small" type="primary" :loading="m.saving" :disabled="m.savedCards" @click="saveCards(m)">
                    {{ m.savedCards ? '已存入复习卡片' : '一键存入复习卡片' }}
                  </el-button>
                </div>
              </div>

              <!-- 抽屉内可交互自测题 -->
              <div v-if="m.quiz && m.quiz.length" class="dad-quiz">
                <div v-for="(q, qi) in m.quiz" :key="qi" class="dad-q">
                  <div class="dad-q-stem">{{ qi + 1 }}. {{ q.stem }}</div>
                  <div class="dad-q-opts">
                    <button v-for="o in q.options" :key="o.label" type="button" class="dad-q-opt"
                            :class="{
                              picked: q.picked === o.label,
                              right: q.picked && o.isCorrect,
                              wrong: q.picked === o.label && !o.isCorrect,
                            }"
                            @click="q.picked = o.label">
                      <b>{{ o.label }}.</b> {{ o.content }}
                    </button>
                  </div>
                  <div v-if="q.picked" class="dad-q-ans" :class="{ ok: q.picked === q.answer }">
                    <span>{{ q.picked === q.answer ? '✓ 回答正确' : `✗ 正确答案：${q.answer}` }}</span>
                    <p v-if="q.analysis">{{ q.analysis }}</p>
                  </div>
                </div>
                <div class="dad-card-foot">
                  <el-button size="small" type="primary" :loading="m.saving" :disabled="m.savedQuiz" @click="saveQuiz(m)">
                    {{ m.savedQuiz ? '已存入个人题库' : '存入个人题库' }}
                  </el-button>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- 底部输入框 -->
      <div class="dad-input">
        <textarea v-model="input" rows="2" placeholder="针对本文提问…（Enter 发送）"
                  :disabled="busy" @keydown="onInputKey"></textarea>
        <button v-if="!busy" type="button" class="dad-send" :disabled="!input.trim()" @click="askDoc(input)">
          <el-icon><Promotion /></el-icon>
        </button>
        <button v-else type="button" class="dad-send stop" title="停止生成" @click="stopGen">
          <el-icon><VideoPause /></el-icon>
        </button>
      </div>
    </div>
  </el-drawer>
</template>

<style scoped>
.dad-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; width: 100%; min-width: 0; }
.dad-title-wrap { display: flex; align-items: center; gap: 8px; min-width: 0; flex: 1; }
.dad-badge {
  flex: none; padding: 2px 8px; border-radius: 999px; font-size: 12px; font-weight: 600;
  background: var(--el-color-primary-light-9, #eef2ff); color: var(--el-color-primary);
}
.dad-doc { font-size: 12.5px; color: #64748b; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dad-open-full {
  flex: none; border: none; background: transparent; color: var(--el-color-primary);
  font-size: 12px; cursor: pointer; padding: 2px 4px;
}
.dad-open-full:hover { text-decoration: underline; }

.dad-wrap { display: flex; flex-direction: column; height: 100%; gap: 10px; }
.dad-tools { display: flex; gap: 6px; flex-wrap: wrap; flex: none; }
.dad-tool {
  flex: 1 1 auto; display: inline-flex; align-items: center; justify-content: center; gap: 5px;
  height: 32px; padding: 0 10px; border-radius: 8px; border: 1px solid #e2e8f0;
  background: #f8fafc; color: #334155; font-size: 12.5px; font-family: inherit; cursor: pointer;
  transition: all .15s;
}
.dad-tool:hover:not(:disabled) { border-color: var(--el-color-primary); color: var(--el-color-primary); background: #eef2ff; }
.dad-tool:disabled { opacity: .55; cursor: not-allowed; }

.dad-body { flex: 1 1 auto; min-height: 0; overflow-y: auto; padding-right: 4px; }
.dad-empty { padding: 28px 8px; text-align: center; }
.dad-empty-t { font-size: 15px; font-weight: 600; color: #1e293b; }
.dad-empty-s { font-size: 12.5px; color: #94a3b8; margin: 6px 0 16px; }
.dad-sugs { display: flex; flex-direction: column; gap: 8px; }
.dad-sugs button {
  border: 1px solid #e2e8f0; background: #fff; color: #334155; border-radius: 9px;
  padding: 9px 12px; font-size: 13px; text-align: left; cursor: pointer; transition: all .15s;
}
.dad-sugs button:hover { border-color: var(--el-color-primary); color: var(--el-color-primary); background: #f8faff; }

.dad-msgs { display: flex; flex-direction: column; gap: 12px; padding-bottom: 8px; }
.dad-msg.user { display: flex; justify-content: flex-end; }
.dad-user-bubble {
  max-width: 86%; padding: 8px 12px; border-radius: 12px 12px 4px 12px;
  background: var(--el-color-primary); color: #fff; font-size: 13.5px; line-height: 1.55;
  white-space: pre-wrap; word-break: break-word;
}
.dad-ai-box {
  background: #f8fafc; border: 1px solid #eef0f4; border-radius: 12px; padding: 10px 12px;
  font-size: 13.5px; line-height: 1.65; color: #1e293b;
}
.dad-md :deep(p) { margin: 0 0 8px; }
.dad-md :deep(p:last-child) { margin-bottom: 0; }
.dad-md :deep(ul), .dad-md :deep(ol) { margin: 4px 0 8px; padding-left: 18px; }
.dad-md :deep(pre) { background: #1e293b; color: #e2e8f0; padding: 8px 10px; border-radius: 8px; overflow-x: auto; font-size: 12px; }

.dad-cards { margin-top: 10px; display: flex; flex-direction: column; gap: 8px; }
.dad-card-item {
  display: flex; align-items: flex-start; gap: 8px; padding: 8px 10px; border-radius: 8px;
  background: #fff; border: 1px solid #e2e8f0; cursor: pointer;
}
.dad-card-txt { display: flex; flex-direction: column; gap: 3px; font-size: 12.5px; line-height: 1.5; }
.dad-card-txt b { color: #0f172a; }
.dad-card-txt span { color: #475569; }
.dad-card-foot { display: flex; justify-content: flex-end; margin-top: 4px; }

.dad-quiz { margin-top: 10px; display: flex; flex-direction: column; gap: 10px; }
.dad-q { background: #fff; border: 1px solid #e2e8f0; border-radius: 9px; padding: 10px; }
.dad-q-stem { font-weight: 600; font-size: 13px; color: #0f172a; margin-bottom: 8px; line-height: 1.5; }
.dad-q-opts { display: flex; flex-direction: column; gap: 5px; }
.dad-q-opt {
  border: 1px solid #e2e8f0; background: #f8fafc; color: #334155; border-radius: 7px;
  padding: 6px 9px; font-size: 12.5px; text-align: left; cursor: pointer; transition: all .14s;
}
.dad-q-opt:hover { border-color: var(--el-color-primary); }
.dad-q-opt.right { background: #ecfdf5; border-color: #10b981; color: #065f46; }
.dad-q-opt.wrong { background: #fef2f2; border-color: #ef4444; color: #991b1b; }
.dad-q-ans { margin-top: 7px; padding-top: 6px; border-top: 1px dashed #e2e8f0; font-size: 12px; color: #dc2626; }
.dad-q-ans.ok { color: #059669; }
.dad-q-ans p { margin: 4px 0 0; color: #475569; line-height: 1.5; }

.dad-input {
  flex: none; display: flex; align-items: flex-end; gap: 8px;
  border: 1px solid #dce1ec; border-radius: 10px; padding: 8px 10px; background: #fff;
}
.dad-input:focus-within { border-color: var(--el-color-primary); }
.dad-input textarea {
  flex: 1; min-width: 0; border: none; outline: none; resize: none; background: transparent;
  font-size: 13.5px; font-family: inherit; color: #0f172a; line-height: 1.5;
}
.dad-send {
  flex: none; width: 34px; height: 34px; border: none; border-radius: 8px;
  background: var(--el-color-primary); color: #fff; cursor: pointer;
  display: inline-flex; align-items: center; justify-content: center;
}
.dad-send:disabled { opacity: .45; cursor: not-allowed; }
.dad-send.stop { background: #ef4444; }

html.dark .dad-tool { background: #1e1f2d; border-color: #2f3144; color: #cbd5e1; }
html.dark .dad-tool:hover:not(:disabled) { background: #26264f; color: #a5b4fc; }
html.dark .dad-empty-t { color: #e7e7ee; }
html.dark .dad-sugs button { background: #1b1b29; border-color: #2d2e42; color: #cbd5e1; }
html.dark .dad-ai-box { background: #1a1b28; border-color: #2c2d3e; color: #e2e8f0; }
html.dark .dad-card-item, html.dark .dad-q { background: #141521; border-color: #2a2b3d; }
html.dark .dad-card-txt b, html.dark .dad-q-stem { color: #f1f5f9; }
html.dark .dad-card-txt span, html.dark .dad-q-ans p { color: #94a3b8; }
html.dark .dad-q-opt { background: #1d1e2c; border-color: #2f3144; color: #cbd5e1; }
html.dark .dad-input { background: #1a1b28; border-color: #2f3144; }
html.dark .dad-input textarea { color: #e7e7ee; }
</style>
