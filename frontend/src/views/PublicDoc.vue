<template>
  <div ref="wrapRef" class="pub-wrap" :class="{ nocopy: noCopy, nocapture: noCapture, blurred: blurredForCapture }">
    <div v-if="loading" class="pub-card"><el-skeleton :rows="6" animated /></div>

    <div v-else-if="error" class="pub-card err">
      <div class="err-icon">🔒</div>
      <h2>{{ error }}</h2>
      <p>链接可能已被关闭、已过期，或地址不完整。请联系分享者重新获取。</p>
    </div>

    <div v-else-if="needPwd && !doc" class="pub-card pwd">
      <h2>{{ meta.title || '受保护的文档' }}</h2>
      <p>该文档需要访问密码</p>
      <el-input v-model="pwd" type="password" show-password placeholder="请输入访问密码"
                style="width: 260px; max-width: 100%" @keyup.enter="open" />
      <div class="pwd-actions">
        <el-button type="primary" :loading="opening" @click="open">打开文档</el-button>
      </div>
      <p v-if="pwdErr" class="pwd-err">{{ pwdErr }}</p>
    </div>

    <template v-else-if="doc">
      <header class="pub-head">
        <div class="ph-space">{{ doc.spaceName || '共享文档' }}</div>
        <h1>{{ doc.title }}</h1>
        <div class="ph-meta-row">
          <span class="ph-meta">只读分享 · {{ fmt(doc.updatedAt) }} 更新</span>
          <div v-if="noCopy || noCapture || watermark" class="ph-sec-tags">
            <span v-if="noCopy" class="ph-tag warn">禁止复制</span>
            <span v-if="noCapture" class="ph-tag danger">防截屏 / 禁止打印</span>
            <span v-if="watermark" class="ph-tag info">访问水印</span>
          </div>
        </div>
      </header>
      <article ref="bodyRef" class="pub-body doc-html" @click="onBodyClick"
               v-html="doc.content || '<p>（本文暂无内容）</p>'"></article>
      <footer class="pub-foot">本文由「知识库」分享，内容以原作者发布为准</footer>
      <div v-if="showWatermark" ref="wmRef" class="wm-svg-layer" :style="wmBgStyle" aria-hidden="true" />
      <div v-if="blurredForCapture" class="pub-blur-mask" @click="blurredForCapture = false">
        <div class="pub-blur-card">
          <div class="pbc-title">🛡 防截屏保护已触发</div>
          <div class="pbc-desc">窗口离开焦点时自动隐藏正文，点击此处或切回窗口继续阅读</div>
        </div>
      </div>
    </template>

    <!-- 正文图片全屏灯箱 -->
    <div v-if="lightboxSrc" class="pub-lightbox" @click.self="lightboxSrc = ''">
      <button class="plb-close" type="button" title="关闭 (Esc)" @click="lightboxSrc = ''">✕</button>
      <img :src="lightboxSrc" :alt="lightboxAlt" class="plb-img" />
      <div v-if="lightboxAlt" class="plb-cap">{{ lightboxAlt }}</div>
    </div>
  </div>
</template>

<script setup>
import { toDate } from '../utils/time'
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchPublicDoc, fetchPublicMeta } from '../api/docShare'

const route = useRoute()
const token = String(route.params.token || '')

const loading = ref(true)
const opening = ref(false)
const error = ref('')
const meta = ref({})
const doc = ref(null)
const pwd = ref('')
const pwdErr = ref('')

const wrapRef = ref(null)
const wmRef = ref(null)
const blurredForCapture = ref(false)
const lightboxSrc = ref('')
const lightboxAlt = ref('')
let wmObserver = null

const needPwd = computed(() => !!meta.value.needPassword)
const noCopy = computed(() => !!(doc.value ? doc.value.noCopy : meta.value.noCopy))
const noCapture = computed(() => !!(doc.value ? doc.value.noCapture : meta.value.noCapture))
const watermark = computed(() => !!(doc.value ? doc.value.watermark : meta.value.watermark))
const showWatermark = computed(() => !!(noCopy.value || noCapture.value || watermark.value))

const wmBgStyle = computed(() => {
  if (!showWatermark.value) return {}
  const now = new Date()
  const p = (n) => String(n).padStart(2, '0')
  const stamp = `${now.getFullYear()}-${p(now.getMonth() + 1)}-${p(now.getDate())} ${p(now.getHours())}:${p(now.getMinutes())}`
  const title = (doc.value?.title || meta.value.title || '仅供查阅').slice(0, 18)
  const text = `仅供查阅 · ${title} · ${stamp}`
  const esc = text.replace(/[&<>'"]/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', "'": '&#39;', '"': '&quot;' }[ch]))
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="360" height="180"><text x="180" y="96" text-anchor="middle" fill="rgba(80,86,110,0.105)" font-size="13" font-family="Microsoft YaHei, sans-serif" transform="rotate(-22 180 96)">${esc}</text></svg>`
  return { backgroundImage: `url("data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}")` }
})

function setupWmGuard() {
  if (wmObserver) { wmObserver.disconnect(); wmObserver = null }
  if (!showWatermark.value || !wrapRef.value) return
  wmObserver = new MutationObserver(() => {
    const el = wmRef.value
    if (!showWatermark.value || !el) return
    if (el.style.display === 'none' || el.style.visibility === 'hidden' || Number(el.style.opacity || 1) < 0.5) {
      el.style.display = 'block'
      el.style.visibility = 'visible'
      el.style.opacity = '1'
    }
  })
  wmObserver.observe(wrapRef.value, { childList: true, subtree: true, attributes: true, attributeFilter: ['style', 'class'] })
}
watch([showWatermark, doc], () => nextTick(setupWmGuard))

function fmt(v) {
  if (!v) return ''
  const d = toDate(v)
  if (Number.isNaN(d.getTime())) return String(v)
  return d.toLocaleString('zh-CN', { hour12: false })
}

function onBodyClick(e) {
  const img = e.target && e.target.tagName === 'IMG' ? e.target : null
  if (!img || !img.src || img.classList.contains('kb-emoji')) return
  lightboxSrc.value = img.src
  lightboxAlt.value = img.alt || ''
}

async function open() {
  pwdErr.value = ''
  opening.value = true
  try {
    doc.value = await fetchPublicDoc(token, pwd.value)
    document.title = doc.value.title || '共享文档'
  } catch (e) {
    if (e && e.status === 403) pwdErr.value = e.message || '密码不正确'
    else error.value = (e && e.message) || '打不开该文档'
  } finally {
    opening.value = false
  }
}

onMounted(async () => {
  try {
    meta.value = await fetchPublicMeta(token)
    document.title = meta.value.title || '共享文档'
    if (!meta.value.needPassword) await open()
  } catch (e) {
    error.value = e.status === 410 ? '链接已过期' : '链接不存在或已失效'
  } finally {
    loading.value = false
  }
})

// 「禁止复制 / 防截屏」前端软防护
const BLOCKED_EVENTS = ['contextmenu', 'copy', 'cut']
function block(e) { if (noCopy.value) e.preventDefault() }
function onBlur() { if (noCapture.value && doc.value) blurredForCapture.value = true }
function onFocus() { blurredForCapture.value = false }
function onKeydown(e) {
  if (e.key === 'Escape' && lightboxSrc.value) { lightboxSrc.value = ''; return }
  const k = (e.key || '').toLowerCase()
  const mod = e.ctrlKey || e.metaKey
  if (noCopy.value && mod && (k === 'c' || k === 'x' || k === 'a')) {
    e.preventDefault()
    ElMessage.warning('该分享文档已设为禁止复制')
    return
  }
  if (noCapture.value) {
    if (e.key === 'PrintScreen') {
      e.preventDefault()
      blurredForCapture.value = true
      setTimeout(() => { blurredForCapture.value = false }, 1800)
      ElMessage.warning('该文档已开启防截屏保护')
    } else if (mod && (k === 'p' || k === 's')) {
      e.preventDefault()
      ElMessage.warning('该文档已开启防截屏保护，禁止打印或另存页面')
    }
  }
}
onMounted(() => {
  BLOCKED_EVENTS.forEach((ev) => document.addEventListener(ev, block))
  window.addEventListener('blur', onBlur)
  window.addEventListener('focus', onFocus)
  window.addEventListener('keydown', onKeydown, true)
})
onUnmounted(() => {
  if (wmObserver) { wmObserver.disconnect(); wmObserver = null }
  BLOCKED_EVENTS.forEach((ev) => document.removeEventListener(ev, block))
  window.removeEventListener('blur', onBlur)
  window.removeEventListener('focus', onFocus)
  window.removeEventListener('keydown', onKeydown, true)
})
</script>

<style scoped>
.pub-wrap {
  min-height: 100vh;
  background: #f6f7fb;
  padding: 32px 16px 60px;
  position: relative;
}
.pub-wrap.nocopy { user-select: none; -webkit-user-select: none; }
.pub-wrap.blurred .pub-body,
.pub-wrap.blurred .pub-head { filter: blur(14px); pointer-events: none; transition: filter .15s; }
.pub-card {
  max-width: 560px; margin: 8vh auto; background: #fff; border-radius: 14px;
  padding: 28px; box-shadow: 0 8px 28px rgba(23, 26, 51, .07); text-align: center;
}
.pub-card h2 { margin: 0 0 6px; font-size: 18px; }
.pub-card p { color: #8a8f9c; font-size: 13px; line-height: 1.7; margin: 6px 0; }
.err-icon { font-size: 34px; margin-bottom: 6px; }
.pwd .pwd-actions { margin-top: 14px; }
.pwd-err { color: #e5484d !important; }
.pub-head {
  max-width: 860px; margin: 0 auto 14px; background: transparent;
}
.ph-space { font-size: 12px; color: #6d7280; margin-bottom: 6px; }
.pub-head h1 { margin: 0 0 6px; font-size: 26px; line-height: 1.35; color: #16181d; }
.ph-meta-row { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
.ph-meta { font-size: 12px; color: #9aa0ac; }
.ph-sec-tags { display: inline-flex; flex-wrap: wrap; gap: 6px; }
.ph-tag { padding: 2px 8px; border-radius: 999px; font-size: 11px; font-weight: 500; }
.ph-tag.warn { background: #fef3c7; color: #92400e; }
.ph-tag.danger { background: #fee2e2; color: #b91c1c; }
.ph-tag.info { background: #e0e7ff; color: #3730a3; }
.pub-body {
  max-width: 860px; margin: 0 auto; background: #fff; border-radius: 12px;
  padding: 34px 40px; box-shadow: 0 6px 22px rgba(23, 26, 51, .06);
  color: #24262c; font-size: 15px; line-height: 1.8; overflow-wrap: break-word;
}
.pub-foot { max-width: 860px; margin: 18px auto 0; text-align: center; color: #a3a8b4; font-size: 12px; }
/* 防删 SVG 平铺水印层 */
.wm-svg-layer {
  position: fixed; inset: 0; pointer-events: none; z-index: 40;
  background-repeat: repeat;
}
.pub-blur-mask {
  position: fixed; inset: 0; z-index: 999;
  display: flex; align-items: center; justify-content: center;
  background: rgba(15, 23, 42, .24); backdrop-filter: blur(6px); cursor: pointer;
}
.pub-blur-card {
  background: #fff; border: 1px solid #e2e8f0; border-radius: 14px;
  padding: 22px 28px; text-align: center; box-shadow: 0 12px 32px rgba(15, 23, 42, .16);
}
.pbc-title { font-size: 15px; font-weight: 700; color: #0f172a; }
.pbc-desc { font-size: 12.5px; color: #64748b; margin-top: 6px; }
/* 灯箱 */
.pub-lightbox {
  position: fixed; inset: 0; z-index: 2000;
  background: rgba(15, 23, 42, .82); backdrop-filter: blur(4px);
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  padding: 28px;
}
.plb-close {
  position: fixed; top: 18px; right: 22px; width: 38px; height: 38px;
  border: 0; border-radius: 50%; background: rgba(255, 255, 255, .16); color: #fff;
  font-size: 18px; cursor: pointer;
}
.plb-close:hover { background: rgba(255, 255, 255, .28); }
.plb-img { max-width: 92vw; max-height: 82vh; border-radius: 8px; box-shadow: 0 16px 40px rgba(0, 0, 0, .45); }
.plb-cap { margin-top: 12px; color: #e2e8f0; font-size: 13px; }
@media (max-width: 640px) {
  .pub-body { padding: 22px 18px; font-size: 15px; }
  .pub-head h1 { font-size: 21px; }
}
@media print {
  .pub-wrap.nocapture { display: none !important; }
}
/* 正文内的公共排版（内容来自服务端已消毒的 HTML） */
.doc-html :deep(img) { max-width: 100%; height: auto; border-radius: 6px; cursor: zoom-in; }
.doc-html :deep(h1), .doc-html :deep(h2), .doc-html :deep(h3) { margin: 1.2em 0 .5em; line-height: 1.4; }
.doc-html :deep(p) { margin: .6em 0; }
.doc-html :deep(pre) { background: #f5f6fa; padding: 12px 14px; border-radius: 8px; overflow: auto; }
.doc-html :deep(code) { background: #f1f2f6; padding: 1px 5px; border-radius: 4px; font-size: .92em; }
.doc-html :deep(blockquote) { margin: .8em 0; padding: 6px 14px; border-left: 3px solid #d7dae5; color: #5b616e; background: #fafbfd; }
.doc-html :deep(table) { border-collapse: collapse; width: 100%; }
.doc-html :deep(td), .doc-html :deep(th) { border: 1px solid #e6e8ef; padding: 6px 10px; }

html.dark .pub-wrap { background: #12131c; }
html.dark .pub-card { background: #1b1b2e; box-shadow: 0 10px 30px rgba(0, 0, 0, .4); }
html.dark .pub-card h2 { color: #e5e7f0; }
html.dark .pub-head h1 { color: #eef0f7; }
html.dark .ph-space, html.dark .ph-meta, html.dark .pub-foot { color: #8c92a4; }
html.dark .pub-body { background: #1b1b2e; color: #d8dce8; box-shadow: 0 8px 26px rgba(0, 0, 0, .35); }
html.dark .pub-blur-card { background: #1c1c28; border-color: #2f2f40; }
html.dark .pbc-title { color: #f1f5f9; }
html.dark .pbc-desc { color: #9aa0ad; }
html.dark .doc-html :deep(pre) { background: #141522; }
html.dark .doc-html :deep(code) { background: #25263c; color: #e2e8f0; }
html.dark .doc-html :deep(blockquote) { background: #202136; border-left-color: #434668; color: #b4b9cb; }
html.dark .doc-html :deep(td), html.dark .doc-html :deep(th) { border-color: #2f314a; }
</style>
