<script setup>
import { toDate } from '../../utils/time'
/**
 * 移动端文档阅读页
 *
 * 要点：
 *  - 阅读优先：去掉桌面端的目录树、右侧操作栏，正文全宽（左右 18px 边距）
 *  - 顶部栏随滚动渐显（下滑内容时标题栏半透明过渡），贴近原生阅读 App
 *  - 底部固定「编辑」按钮（有权限时），拇指可达
 *  - 离线可读：优先用本地缓存，无网且无缓存给明确提示
 */
import { computed, nextTick, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessageBox } from 'element-plus'
import { enhanceVideos, bindImgLightbox, absolutizeMedia, absolutizeMediaHtml } from '../../utils/mediaEnhance'
import { useRoute, useRouter } from 'vue-router'
import {
  getShare, getShareDoc, updateShareDocSecurity,
  listDocAnnotations, createDocAnnotation, updateDocAnnotation, deleteDocAnnotation,
} from '../../api/docShare'
import { useAuthStore } from '../../store/auth'
import {
  getUserCard, followUser, unfollowUser,
  toggleLikeGeneric, likeCountGeneric, myLikeIdsGeneric,
} from '../../api/kb'
import MobileCommentSection from './MobileCommentSection.vue'
import { getCachedDoc, cacheDoc } from '../../utils/offlineStore'
import { createFlashcard } from '../../api/flashcard'
import { isBookmarked, toggleBookmark } from '../../utils/bookmarks'
import { toWordHtml, toMarkdown, shareLink, qrDataUrl } from '../../utils/docExport'
import { shareText, saveTextFile, safeName, copyText } from '../../utils/shareOut'
import { recordDocOpen } from '../../utils/readStats'
import { guardClick, releaseClick } from '../../utils/clickGuard'
import { highlightPassageNonDestructive, clearNonDestructiveCiteHighlight } from '../../utils/citeHighlight'
// 只读渲染用 Tiptap 实例：流程图 / 脑图 / 电子表格是 Vue 组件节点（NodeView），
// v-html 渲染不出来（会显示成空白），必须走编辑器内核才能画出来。
import { useEditor, EditorContent } from '@tiptap/vue-3'
import StarterKit from '@tiptap/starter-kit'
import TaskList from '@tiptap/extension-task-list'
import TaskItem from '@tiptap/extension-task-item'
import Table from '@tiptap/extension-table'
import TableRow from '@tiptap/extension-table-row'
import TableHeader from '@tiptap/extension-table-header'
import TableCell from '@tiptap/extension-table-cell'
import MindmapNode from '../../extensions/MindmapNode'
import FlowchartNode from '../../extensions/FlowchartNode'
import SpreadsheetNode from '../../extensions/SpreadsheetNode'
import ImageNode from '../../extensions/ImageNode'
import VideoNode from '../../extensions/VideoNode'

const route = useRoute()
const router = useRouter()

// let + watch 同步：组件复用切换文档时同步参数并重载（外部审查 2026-10-12：
// 原 const 固化，复用后全接口打错目标）
let spaceId = Number(route.params.spaceId)
let docId = Number(route.params.docId)

const doc = ref(null)
const loading = ref(true)
const fromCache = ref(false)
const scrolled = ref(false)
const auth = useAuthStore()

// ---- 文档 / 空间安全属性强制执行（封堵移动 Web 复制/导出/截屏/水印绕过）----
const dvWrapRef = ref(null)
const wmRef = ref(null)
const blurredForCapture = ref(false)
let wmObserver = null

const canAdminDoc = computed(() => {
  const perm = String(doc.value?.myPerm || '').toUpperCase()
  return perm === 'OWNER' || perm === 'ADMIN' || !!auth.isAdmin
})
const secNoCopy = computed(() => !!doc.value?.noCopy)
const secNoCapture = computed(() => !!doc.value?.noCapture)
const secWatermark = computed(() => !!(doc.value?.watermark || doc.value?.noCapture))
const secNoExport = computed(() => !!doc.value?.noExport)
const secFromSpace = computed(() => !!(
  doc.value?.spaceNoCopy || doc.value?.spaceNoCapture || doc.value?.spaceWatermark || doc.value?.spaceNoExport
))
const secAnyEnabled = computed(() => !!(secNoCopy.value || secNoCapture.value || secWatermark.value || secNoExport.value))
const canExportDoc = computed(() => !secNoExport.value || canAdminDoc.value)
const secBadges = computed(() => {
  const list = []
  if (secNoCopy.value) list.push('禁止复制')
  if (secNoCapture.value) list.push('防截屏/录屏')
  if (secWatermark.value) list.push('个人水印')
  if (secNoExport.value) list.push('禁止导出')
  return list
})
const viewerLabel = computed(() => auth.user?.displayName || auth.user?.username || '内部成员')
const wmBgStyle = computed(() => {
  if (!secWatermark.value) return {}
  const now = new Date()
  const p = (n) => String(n).padStart(2, '0')
  const stamp = `${now.getFullYear()}-${p(now.getMonth() + 1)}-${p(now.getDate())} ${p(now.getHours())}:${p(now.getMinutes())}`
  const text = `${viewerLabel.value} · ${stamp}`.replace(/[&<>'"]/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', "'": '&#39;', '"': '&quot;' }[ch]))
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="320" height="160"><text x="160" y="88" text-anchor="middle" fill="rgba(80,86,110,0.11)" font-size="12.5" font-family="sans-serif" transform="rotate(-22 160 88)">${text}</text></svg>`
  return { backgroundImage: `url("data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}")` }
})

function onSecCopyBlock(e) {
  if (!secNoCopy.value) return
  e.preventDefault()
  window.__kbMsg?.warning('该文档已启用禁止复制保护')
}
function onSecContextMenu(e) {
  if (!secNoCopy.value) return
  e.preventDefault()
}
function onSecBlur() {
  if (secNoCapture.value) blurredForCapture.value = true
}
function onSecVisibility() {
  if (!secNoCapture.value) return
  if (document.visibilityState === 'hidden') blurredForCapture.value = true
}
function onSecFocus() {
  if (blurredForCapture.value && document.visibilityState === 'visible') {
    setTimeout(() => { blurredForCapture.value = false }, 180)
  }
}
function setupWmGuard() {
  if (wmObserver) { wmObserver.disconnect(); wmObserver = null }
  if (!secWatermark.value || !dvWrapRef.value) return
  wmObserver = new MutationObserver(() => {
    const el = wmRef.value
    if (!secWatermark.value || !el) return
    if (el.style.display === 'none' || el.style.visibility === 'hidden' || Number(el.style.opacity || 1) < 0.5) {
      el.style.display = 'block'
      el.style.visibility = 'visible'
      el.style.opacity = '1'
    }
  })
  wmObserver.observe(dvWrapRef.value, { childList: true, subtree: true, attributes: true, attributeFilter: ['style', 'class'] })
}
watch([secWatermark, doc], () => nextTick(setupWmGuard))
watch(secNoCapture, (on) => { if (!on) blurredForCapture.value = false })

// 管理员安全属性弹层（区分所属空间继承项与单文档自身开关）
const secSheet = ref(false)
const secSaving = ref(false)
const secForm = ref({ noCopy: false, noCapture: false, watermark: false, noExport: false })
const secSpaceInh = ref({ noCopy: false, noCapture: false, watermark: false, noExport: false })
function openSecSheet() {
  showMore.value = false
  if (!doc.value) return
  const d = doc.value
  const sp = {
    noCopy: !!d.spaceNoCopy,
    noCapture: !!d.spaceNoCapture,
    watermark: !!d.spaceWatermark,
    noExport: !!d.spaceNoExport,
  }
  secSpaceInh.value = sp
  secForm.value = {
    noCopy: 'docNoCopy' in d ? !!d.docNoCopy : (!!d.noCopy && !sp.noCopy),
    noCapture: 'docNoCapture' in d ? !!d.docNoCapture : (!!d.noCapture && !sp.noCapture),
    watermark: 'docWatermark' in d ? !!d.docWatermark : (!!d.watermark && !sp.watermark),
    noExport: 'docNoExport' in d ? !!d.docNoExport : (!!d.noExport && !sp.noExport),
  }
  secSheet.value = true
}
async function saveDocSecSheet() {
  if (!doc.value || secSaving.value) return
  secSaving.value = true
  try {
    const { data } = await updateShareDocSecurity(spaceId, docId, { ...secForm.value })
    doc.value = { ...doc.value, ...data }
    secSheet.value = false
    window.__kbMsg?.success('文档安全属性已更新')
  } catch (e) {
    window.__kbMsg?.error('保存失败：' + (e?.response?.data?.error || e?.message || '请稍后重试'))
  } finally {
    secSaving.value = false
  }
}

const html = computed(() => doc.value?.content || '')
// 画布文档正文可能只是空段落（<p></p> / <p><br></p>）：无图块/媒体且纯文本为空时也按画布提示处理
const canvasPlainEmpty = computed(() => {
  const h = html.value || ''
  if (!h || /<img|<video|<audio|data-type=/i.test(h)) return false
  return h.replace(/<[^>]*>/g, '').replace(/&nbsp;/gi, ' ').trim() === ''
})
const showCanvasHint = computed(() => !!canvasKindName.value && (html.value.trim() === '' || canvasPlainEmpty.value))
const canvasKindName = computed(() => {
  const t = doc.value?.docType
  if (t === 'MINDMAP') return '思维导图'
  if (t === 'FLOWCHART') return '流程图'
  if (t === 'SHEET') return '在线表格'
  return ''
})

// 只读编辑器：只为把图块（流程图 / 脑图 / 电子表格）正确画出来，不参与协同、不可编辑
const editor = useEditor({
  content: '',
  editable: false,
  extensions: [
    StarterKit.configure({ history: false }),
    TaskList,
    TaskItem.configure({ nested: true }),
    Table, TableRow, TableHeader, TableCell,
    MindmapNode, FlowchartNode, SpreadsheetNode,
    // ⚠️ 必须有这两个：StarterKit 不含 Image / Video 扩展，缺了它们正文里的
    // <img> / <video> 会被 ProseMirror schema 直接丢掉 → App 里看不到图片和视频
    // （网页端用 v-html 所以一直正常，2026-10-11 修）
    ImageNode, VideoNode,
  ],
  editorProps: { attributes: { class: 'm-prose' } },
})
// 内容到位后灌进编辑器——与下方媒体增强合并为单个 watch（外部审查 2026-10-11：
// 两个 watch 各自触发时 setContent 与 nextTick 后的增强存在时序竞争）
onBeforeUnmount(() => {
  clearNonDestructiveCiteHighlight()
  try { editor.value?.destroy() } catch { /* ignore */ }
  document.removeEventListener('selectionchange', onSelectionChange)
  document.removeEventListener('touchend', onTouchEnd)
  document.removeEventListener('mouseup', onTouchEnd)
  window.removeEventListener('blur', onSecBlur)
  window.removeEventListener('focus', onSecFocus)
  document.removeEventListener('visibilitychange', onSecVisibility)
  if (wmObserver) { wmObserver.disconnect(); wmObserver = null }
})
// 移动端选中文字后 WebKit 不会派发 selectionchange，补一次延迟探测
function onTouchEnd() { setTimeout(onSelectionChange, 120) }
onMounted(() => {
  loadDoc(spaceId, docId)
  document.addEventListener('selectionchange', onSelectionChange)
  document.addEventListener('touchend', onTouchEnd)
  document.addEventListener('mouseup', onTouchEnd)
  window.addEventListener('blur', onSecBlur)
  window.addEventListener('focus', onSecFocus)
  document.addEventListener('visibilitychange', onSecVisibility)
})

function openInEditor() {
  const sid = route.params.spaceId
  const did = route.params.docId
  window.location.href = `/doc-shares/${sid}?doc=${did}`
}

// 图片灯箱：点正文图片全屏看原图
const lightboxSrc = ref('')
const citeHighlighted = ref(false)
function clearCite() {
  clearNonDestructiveCiteHighlight()
  citeHighlighted.value = false
}

// ---------- 摘录 / 批注（私人笔记，仅自己可见；不改正文，因此不影响协同编辑） ----------
const annos = ref([])            // 本文档下我的摘录
const annoOpen = ref(false)      // 摘录列表弹层
const annoDraft = ref(null)      // 待保存的摘录 { quote, note, prefix, suffix }
const selTip = ref({ show: false, x: 0, y: 0 })
const pendingSel = ref(null)     // 选中瞬间抓到的文本与锚点（点按钮时选区可能已被清掉）
const ANNO_MAX_QUOTE = 500

async function loadAnnos(sid, did) {
  try {
    const { data } = await listDocAnnotations(sid, did)
    annos.value = Array.isArray(data) ? data : []
  } catch { annos.value = [] }
  await nextTick()
  paintAnnos()
}

/** 选中正文文字 → 浮出「摘录」按钮；只在编辑器正文内生效，避免误抓页面其他文字 */
function onSelectionChange() {
  if (secNoCopy.value || annoDraft.value) { selTip.value.show = false; return }
  const root = editor.value?.view?.dom
  const sel = window.getSelection()
  if (!root || !sel || sel.isCollapsed || !sel.rangeCount) { selTip.value.show = false; return }
  const text = (sel.toString() || '').replace(/\s+/g, ' ').trim()
  if (text.length < 2) { selTip.value.show = false; return }
  const range = sel.getRangeAt(0)
  if (!root.contains(range.commonAncestorContainer)) { selTip.value.show = false; return }
  const rect = range.getBoundingClientRect()
  if (!rect || (!rect.width && !rect.height)) { selTip.value.show = false; return }
  const { before, after } = textAround(root, range)
  pendingSel.value = {
    quote: text.slice(0, ANNO_MAX_QUOTE),
    prefix: before.slice(-60),
    suffix: after.slice(0, 60),
  }
  selTip.value = {
    show: true,
    x: Math.min(Math.max(rect.left + rect.width / 2, 62), window.innerWidth - 62),
    y: Math.max(rect.top - 44, 56),
  }
}

/** 取选区前后文（用于在正文里唯一定位被引用的片段） */
function textAround(root, range) {
  try {
    const pre = document.createRange()
    pre.selectNodeContents(root)
    pre.setEnd(range.startContainer, range.startOffset)
    const post = document.createRange()
    post.selectNodeContents(root)
    post.setStart(range.endContainer, range.endOffset)
    return { before: pre.toString(), after: post.toString() }
  } catch { return { before: '', after: '' } }
}

function startAnno() {
  const p = pendingSel.value
  if (!p || p.quote.length < 2) { selTip.value.show = false; return }
  annoDraft.value = { quote: p.quote, note: '', prefix: p.prefix, suffix: p.suffix }
  selTip.value.show = false
  try { window.getSelection()?.removeAllRanges() } catch { /* ignore */ }
}

// ---------- 选中文字 → 复习卡片 ----------
const cardOpen = ref(false)
const cardSaving = ref(false)
const cardForm = ref({ front: '', back: '' })
const cardQuote = ref('')

/** 背面预填选中的原文；正面留空让用户自己提问（直接背原文记不住） */
function startCard() {
  const p = pendingSel.value
  if (!p || p.quote.length < 2) { selTip.value.show = false; return }
  cardQuote.value = p.quote
  cardForm.value = { front: '', back: p.quote }
  selTip.value.show = false
  try { window.getSelection()?.removeAllRanges() } catch { /* ignore */ }
  cardOpen.value = true
}

async function saveCard() {
  const front = cardForm.value.front.trim()
  const back = cardForm.value.back.trim()
  if (!front || !back) { window.__kbMsg?.warning('正面和背面都要填'); return }
  cardSaving.value = true
  try {
    await createFlashcard({ front, back, source: cardQuote.value, shareId: spaceId, docId })
    cardOpen.value = false
    window.__kbMsg?.success('已生成卡片，可在「复习卡片」里复习')
  } catch (e) {
    window.__kbMsg?.error(e?.response?.data?.error || '生成失败')
  } finally {
    cardSaving.value = false
  }
}

async function confirmAnno() {
  const d = annoDraft.value
  if (!d) return
  try {
    const { data } = await createDocAnnotation(spaceId, docId, {
      quote: d.quote, note: d.note, prefix: d.prefix, suffix: d.suffix,
    })
    annos.value = [data, ...annos.value]
    annoDraft.value = null
    pendingSel.value = null
    window.__kbMsg?.success('已保存摘录')
    await nextTick()
    paintAnnos()
  } catch (e) {
    window.__kbMsg?.error('保存失败：' + (e.response?.data?.error || e.message || '请稍后重试'))
  }
}

async function editAnno(a) {
  let value
  try {
    const r = await ElMessageBox.prompt('修改这条笔记', '编辑笔记', {
      inputValue: a.note || '', inputType: 'textarea',
      confirmButtonText: '保存', cancelButtonText: '取消',
    })
    value = r.value
  } catch { return }   // 取消
  try {
    const { data } = await updateDocAnnotation(a.shareId, a.docId, a.id, value || '')
    const i = annos.value.findIndex((x) => x.id === a.id)
    if (i >= 0) annos.value[i] = data
    window.__kbMsg?.success('已更新')
  } catch (e) {
    window.__kbMsg?.error('更新失败：' + (e.response?.data?.error || e.message || '请稍后重试'))
  }
}

async function removeAnno(a) {
  try {
    await ElMessageBox.confirm('删除这条摘录？笔记内容会一并删除。', '删除摘录', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消',
      confirmButtonClass: 'el-button--danger',
    })
  } catch { return }
  try {
    await deleteDocAnnotation(a.shareId, a.docId, a.id)
    annos.value = annos.value.filter((x) => x.id !== a.id)
    await nextTick()
    paintAnnos()
    window.__kbMsg?.success('已删除')
  } catch (e) {
    window.__kbMsg?.error('删除失败：' + (e.response?.data?.error || e.message || '请稍后重试'))
  }
}

/** 正文里高亮已摘录的片段（尽力而为：跨节点的片段跳过，失败不影响阅读） */
function paintAnnos() {
  const root = editor.value?.view?.dom
  if (!root) return
  try {
    root.querySelectorAll('mark.kb-anno').forEach((m) => {
      const p = m.parentNode
      if (!p) return
      while (m.firstChild) p.insertBefore(m.firstChild, m)
      p.removeChild(m)
      p.normalize()
    })
    if (!annos.value.length) return
    for (const a of annos.value) markQuote(root, a.quote)
  } catch { /* ignore */ }
}

function markQuote(root, quote) {
  const q = (quote || '').trim()
  if (q.length < 2) return
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  let node
  while ((node = walker.nextNode())) {
    const text = node.nodeValue || ''
    const idx = text.indexOf(q)
    if (idx < 0) continue
    try {
      const range = document.createRange()
      range.setStart(node, idx)
      range.setEnd(node, idx + q.length)
      const mark = document.createElement('mark')
      mark.className = 'kb-anno'
      range.surroundContents(mark)
      return
    } catch { /* 跨节点：跳过 */ }
  }
}

// 文档加载抽成函数，供 onMounted 与路由参数 watch 复用（外部审查 2026-10-12：
// 原 spaceId/docId 是 setup 时固化的 const，组件复用切换文档后全接口打错目标）
async function loadDoc(sid, did) {
  loading.value = true
  try {
    const [{ data }, spRes] = await Promise.all([
      getShareDoc(sid, did),
      getShare(sid).catch(() => null),
    ])
    doc.value = data
    spaceArchived.value = String(spRes?.data?.status || '').toUpperCase() === 'ARCHIVED'
    cacheDoc(sid, data).catch(() => {})
    // 本机阅读统计（「我的数据」页与首页概览用）
    try { recordDocOpen(sid, did, data.title, data.content) } catch { /* ignore */ }
    // 社交：关注作者 / 点赞状态（评论由 MobileCommentSection 自行加载，失败不阻塞阅读）
    loadAuthor().catch(() => {})
    loadLikeState().catch(() => {})
    // 我的摘录（失败不阻塞阅读）
    loadAnnos(sid, did)
  } catch (e) {
    // 离线 / 失败：读缓存
    const c = await getCachedDoc(sid, did).catch(() => null)
    if (c) {
      doc.value = { id: did, title: c.title, content: c.html, updatedAt: c.updatedAt }
      fromCache.value = true
    } else {
      window.__kbMsg?.error('无法打开文档：' + (e.response?.data?.error || e.message || '未知错误'))
    }
  } finally {
    loading.value = false
  }
}
onMounted(() => loadDoc(spaceId, docId))
// 组件复用（/doc/1/2 → /doc/1/3）时同步参数并重载
watch([() => route.params.spaceId, () => route.params.docId], ([ns, nd]) => {
  const sid = Number(ns)
  const did = Number(nd)
  if (sid && did && (sid !== spaceId || did !== docId)) {
    spaceId = sid
    docId = did
    loadDoc(sid, did)
  }
})

// 正文渲染后：图片点开放大 + 视频增强（16:9 占位防跳变、倍速/全屏/画中画控制条）
// 渲染根是 Tiptap 的 ProseMirror DOM（EditorContent），不是旧 v-html 容器——
// 旧 proseRef 已随模板删除，必须改取 editor.view.dom，否则灯箱/视频增强/媒体绝对化全部失效（外部复审 2026-10-08）
// 媒体增强（绝对化/视频/灯箱）内部已用 dataset 标记幂等，重复触发不会叠加监听
watch(html, async (v) => {
  // 先用字符串级绝对化：只靠 absolutizeMedia 改 DOM 会在 ProseMirror 的下次渲染被还原
  if (editor.value && v) editor.value.commands.setContent(absolutizeMediaHtml(v), false)
  await nextTick()
  const el = editor.value ? editor.value.view.dom : null
  if (!el) return
  absolutizeMedia(el)
  enhanceVideos(el)
  bindImgLightbox(el, (src) => { if (src) lightboxSrc.value = src })
  const hl = route.query.hl ? String(route.query.hl) : ''
  if (hl) {
    const res = highlightPassageNonDestructive(el, hl)
    citeHighlighted.value = !!res.found
  } else {
    clearCite()
  }
}, { immediate: true })

function onScroll(e) {
  scrolled.value = e.target.scrollTop > 32
}

// ---------- 评论（逻辑收进 MobileCommentSection，targetType=SDOC） ----------
const SDOC_TARGET = 'SDOC'   // 文档点赞挂载类型（评论同用 SDOC，见模板组件）
const commentCount = ref(0)
const cmtRef = ref(null)

function scrollToComments() {
  cmtRef.value?.scrollIntoView?.({ behavior: 'smooth', block: 'start' })
}

// ---------- 关注作者 ----------
const authorCard = ref(null)
const following = ref(false)
const myUid = computed(() => Number(localStorage.getItem('kb_user_id') || 0))
// 作者名优先取用户卡（ownerName 可能为空），避免显示「匿名」（2026-10-13）
const authorName = computed(() =>
  authorCard.value?.displayName || authorCard.value?.username || doc.value?.ownerName || '匿名')
const authorInitial = computed(() => (authorName.value || '?').slice(0, 1).toUpperCase())
const canFollow = computed(() => !!authorCard.value?.id && Number(authorCard.value.id) !== myUid.value)

async function loadAuthor() {
  const uid = doc.value?.ownerId
  if (!uid) return
  try {
    const { data } = await getUserCard(uid)
    authorCard.value = data
    following.value = !!data?.isFollowing
  } catch { /* 拿不到就只显示名字 */ }
}
async function toggleFollow() {
  const uid = authorCard.value?.id || doc.value?.ownerId
  if (!uid) return
  if (Number(uid) === myUid.value) { window.__kbMsg?.warning('不能关注自己'); return }
  try {
    if (following.value) await unfollowUser(uid); else await followUser(uid)
    following.value = !following.value
    window.__kbMsg?.success(following.value ? '已关注' : '已取消关注')
  } catch (e) {
    window.__kbMsg?.warning(e?.response?.data?.error || '操作失败，请稍后重试')
  }
}

// ---------- 点赞（空间文档通用点赞，targetType=SDOC） ----------
const liked = ref(false)
const likeCount = ref(0)
async function onLike() {
  // 连点守卫（N121）：与文章页同口径，挡「在途 + 800ms 时间窗」。
  // key 必须先固化到局部变量：docId 会在路由复用时被重新赋值，
  // 在途期间切文档会让 finally 释放**新** key，旧 key 永久留在 inflight → 回旧文档点赞再也点不动
  const docIdAtClick = docId
  const key = 'like:' + docIdAtClick
  if (!guardClick(key)) return
  try {
    const { data } = await toggleLikeGeneric(SDOC_TARGET, docIdAtClick, doc.value?.ownerId)
    liked.value = !!data?.liked
    likeCount.value = data?.likes ?? likeCount.value
  } catch { window.__kbMsg?.warning('操作失败，请稍后重试') }
  finally { releaseClick(key) }
}
async function loadLikeState() {
  try {
    const [mine, cnt] = await Promise.all([
      myLikeIdsGeneric(SDOC_TARGET).catch(() => ({ data: [] })),
      likeCountGeneric(SDOC_TARGET, docId).catch(() => ({ data: { likes: 0 } })),
    ])
    liked.value = (mine?.data || []).map(Number).includes(docId)
    likeCount.value = cnt?.data?.likes ?? 0
  } catch { /* ignore */ }
}

// ---------- 更多操作（导出 / 分享 / 收藏 / 历史版本） ----------
const showMore = ref(false)
const qrSrc = ref('')
const bookmarked = ref(false)

function openMore() {
  bookmarked.value = isBookmarked(spaceId, docId)
  showMore.value = true
}

// 编辑入口按权限显示（外部审查 2026-10-12）：无权限用户点击也会被服务端拒绝，
// 但入口本身不该暴露。详情接口（getShareDoc）已下发 myPerm ——
// 空间权限 ∪ 文档级权限、文档级优先，取值 OWNER / ADMIN / WRITE / READ ——
// 直接用它即可。原先只比 ownerId，导致空间里被授予「可编辑」的成员在手机上看不到编辑入口。
// 离线缓存里没有 myPerm（只存了标题和 HTML），此时回退成 ownerId 比对，保守不出错。
const WRITABLE_PERMS = ['OWNER', 'ADMIN', 'WRITE']
const spaceArchived = ref(false)
const canEditDoc = computed(() => {
  if (spaceArchived.value) return false
  const perm = String(doc.value?.myPerm || '').toUpperCase()
  if (perm) return WRITABLE_PERMS.includes(perm)
  const oid = doc.value?.ownerId
  const me = Number(localStorage.getItem('kb_user_id') || 0)
  return !!oid && !!me && Number(oid) === me
})
function goEdit() {
  showMore.value = false
  if (!canEditDoc.value) { window.__kbMsg?.warning('你没有编辑这篇文档的权限'); return }
  router.push(`/doc/${spaceId}/${docId}/edit`)
}

function doFav() {
  const on = toggleBookmark({
    spaceId, docId,
    title: doc.value?.title || '未命名文档',
    spaceName: doc.value?.spaceName || '',
  })
  bookmarked.value = on
  showMore.value = false
  window.__kbMsg?.success(on ? '已加入收藏' : '已取消收藏')
}

/** 导出文件：原生走「写缓存 + 系统分享」，Web 走下载；遵守禁止导出安全属性（管理员除外） */
async function exportAs(kind) {
  showMore.value = false
  if (!canExportDoc.value) {
    window.__kbMsg?.warning('该文档已由管理员设为禁止导出')
    return
  }
  const title = doc.value?.title || 'document'
  const body = doc.value?.content || ''
  if (!body) { window.__kbMsg?.warning('文档内容为空'); return }
  try {
    const r = kind === 'word'
      ? await saveTextFile({ filename: safeName(title, 'doc'), content: toWordHtml(title, body), mime: 'application/msword' })
      : await saveTextFile({ filename: safeName(title, 'md'), content: toMarkdown(body, title), mime: 'text/markdown' })
    if (r === 'share') window.__kbMsg?.success('已打开分享面板，可保存到文件或用 WPS 打开')
    else if (r === 'download') window.__kbMsg?.success('已开始下载')
    else window.__kbMsg?.error('导出失败，请重试')
  } catch (e) {
    window.__kbMsg?.error('导出失败：' + ((e && e.message) || e))
  }
}

function link() { return shareLink(spaceId, docId) }

async function doShare() {
  showMore.value = false
  const r = await shareText({ title: doc.value?.title || '知识库文档', text: doc.value?.title || '', url: link() })
  if (r === 'copy') window.__kbMsg?.success('链接已复制到剪贴板')
  else if (!r) window.__kbMsg?.error('分享失败')
}

async function doCopyLink() {
  showMore.value = false
  const ok = await copyText(link())
  ok ? window.__kbMsg?.success('链接已复制') : window.__kbMsg?.error('复制失败')
}

async function doQr() {
  showMore.value = false
  try { qrSrc.value = await qrDataUrl(link()) } catch { window.__kbMsg?.error('二维码生成失败') }
}

function doVersions() {
  showMore.value = false
  router.push(`/versions/${spaceId}/${docId}`)
}

function fmtDate(s) {
  if (!s) return ''
  const d = toDate(s)
  if (Number.isNaN(d.getTime())) return ''
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`
}
</script>

<template>
  <div ref="dvWrapRef" class="dv" :class="{ 'dv-nocopy': secNoCopy, 'dv-nocapture': secNoCapture, 'dv-blurred': blurredForCapture }">
    <header class="dv-head" :class="{ solid: scrolled }">
      <button class="m-header-act" @click="router.back()"><el-icon :size="20"><ArrowLeft /></el-icon></button>
      <div class="dv-title" :class="{ show: scrolled }">{{ doc?.title || '' }}</div>
      <button class="m-header-act" @click="openMore">
        <el-icon><MoreFilled /></el-icon>
      </button>
    </header>

    <!-- 选中正文文字后浮出的操作气泡：摘录 / 做成卡片 -->
    <div v-if="selTip.show" class="anno-tip-wrap"
         :style="{ left: selTip.x + 'px', top: selTip.y + 'px' }">
      <button type="button" class="anno-tip-btn" @mousedown.prevent @click="startAnno">
        <el-icon><CollectionTag /></el-icon> 摘录
      </button>
      <span class="anno-tip-sep"></span>
      <button type="button" class="anno-tip-btn" @mousedown.prevent @click="startCard">
        <el-icon><Postcard /></el-icon> 卡片
      </button>
    </div>

    <div class="dv-scroll" @scroll="onScroll">
      <div v-if="loading" class="body">
        <div class="m-skel" style="height:26px;width:72%"></div>
        <div class="m-skel" style="height:15px;width:40%;margin-top:12px"></div>
        <div style="margin-top:24px">
          <div v-for="i in 6" :key="i" class="m-skel" style="height:15px;margin-bottom:11px"
               :style="{ width: [96, 88, 92, 75, 90, 60][i - 1] + '%' }"></div>
        </div>
      </div>

      <template v-else-if="doc">
        <div class="body">
          <h1 class="dv-h1">{{ doc.title || '未命名文档' }}</h1>

          <!-- 作者条（对齐 Web 端作者卡：头像 + 名字 + 原创/粉丝 + 关注） -->
          <div class="m-author">
            <img v-if="authorCard?.avatar || doc.ownerAvatar" class="au-ava" :src="authorCard?.avatar || doc.ownerAvatar" alt="" />
            <span v-else class="au-ava none">{{ authorInitial }}</span>
            <div class="au-info">
              <span class="au-name">{{ authorName }}</span>
              <span v-if="authorCard" class="au-sub">{{ authorCard.original || 0 }} 篇原创 · {{ authorCard.fans || 0 }} 粉丝</span>
            </div>
            <button v-if="canFollow" class="follow-mini" :class="{ on: following }"
                    type="button" @click="toggleFollow">{{ following ? '已关注' : '+ 关注' }}</button>
          </div>

          <div class="dv-meta">
            <span>{{ fmtDate(doc.updatedAt || doc.createdAt) }}</span>
            <span v-if="canvasKindName" class="m-chip blue">{{ canvasKindName }}</span>
            <span v-if="fromCache" class="m-chip orange">离线缓存</span>
          </div>
          <div v-if="secAnyEnabled" class="dv-sec-bar">
            <span class="dv-sec-txt">🛡 {{ secFromSpace ? '空间安全保护' : '文档安全保护' }}：{{ secBadges.join(' · ') }}</span>
            <button v-if="canAdminDoc" type="button" class="dv-sec-edit" @click="openSecSheet">调整</button>
          </div>
        </div>
        <div class="body dv-body-stage" @copy="onSecCopyBlock" @cut="onSecCopyBlock" @contextmenu="onSecContextMenu">
          <div v-if="citeHighlighted" class="m-cite-bar">
            <span>已定位到 AI 引用段落</span>
            <button type="button" @click="clearCite">清除</button>
          </div>
          <!-- 走 Tiptap 只读实例渲染：这样流程图 / 脑图 / 电子表格这类组件节点才能画出来 -->
          <EditorContent :editor="editor" />
          <div v-if="showCanvasHint" class="canvas-hint">
            <div class="ch-txt">此文档为「{{ canvasKindName }}」，画布数据保存在协同状态中。</div>
            <button type="button" class="m-btn sm" @click="canEditDoc ? goEdit() : openInEditor()">打开协同画布查看</button>
          </div>
          <p v-else-if="!html" style="color:var(--m-text-dim)">（空文档）</p>
        </div>

        <!-- 评论（二级回复 / 排序 / 表情 / 点赞 / 删除，见 MobileCommentSection） -->
        <div ref="cmtRef" class="body">
          <MobileCommentSection target-type="SDOC" :target-id="docId" @count="(n) => (commentCount = n)" />
        </div>

        <div style="height:90px"></div>
      </template>

      <div v-else class="m-empty">
        <span class="ico"><el-icon :size="30"><Document /></el-icon></span>
        <div>文档不存在或无权访问</div>
        <button class="m-btn sm" style="margin-top:8px" @click="router.back()">返回</button>
      </div>
    </div>

    <!-- 底部操作条：点赞 + 收藏 + 评论 -->
    <div v-if="doc" class="m-actionbar pv-bar">
      <button class="bar-btn" :class="{ on: liked }" @click="onLike">
        <el-icon :size="19"><component :is="liked ? 'StarFilled' : 'Star'" /></el-icon>
        <span>{{ likeCount || '点赞' }}</span>
      </button>
      <button class="bar-btn" :class="{ on: bookmarked }" @click="doFav">
        <el-icon :size="19"><component :is="bookmarked ? 'StarFilled' : 'Star'" /></el-icon>
        <span>{{ bookmarked ? '已收藏' : '收藏' }}</span>
      </button>
      <button class="bar-btn" type="button" @click="annoOpen = true">
        <el-icon :size="19"><Notebook /></el-icon>
        <span>{{ annos.length || '摘录' }}</span>
      </button>
      <button class="bar-btn" type="button" @click="scrollToComments">
        <el-icon :size="19"><ChatDotRound /></el-icon>
        <span>{{ commentCount || '评论' }}</span>
      </button>
    </div>

    <!-- 更多操作面板 -->
    <transition name="sheet-up">
      <div v-if="showMore" class="m-sheet-mask" @click="showMore = false">
        <div class="m-sheet" @click.stop>
          <div class="m-sheet-grip"></div>
          <div class="m-sheet-title">更多操作</div>
          <button v-if="canEditDoc" class="m-sheet-item" @click="goEdit"><span class="mi"><el-icon><EditPen /></el-icon></span>编辑这篇文档</button>
          <button class="m-sheet-item" @click="doFav">
            <span class="mi"><el-icon><component :is="bookmarked ? 'StarFilled' : 'Star'" /></el-icon></span>
            {{ bookmarked ? '取消收藏' : '收藏（稍后读）' }}
          </button>
          <button v-if="canAdminDoc" class="m-sheet-item" @click="openSecSheet"><span class="mi"><el-icon><Lock /></el-icon></span>{{ secAnyEnabled ? '安全属性（保护中）' : '安全属性' }}</button>
          <button v-if="canExportDoc" class="m-sheet-item" @click="exportAs('word')"><span class="mi"><el-icon><Download /></el-icon></span>导出为 Word</button>
          <button v-if="canExportDoc" class="m-sheet-item" @click="exportAs('md')"><span class="mi"><el-icon><Notebook /></el-icon></span>导出为 Markdown</button>
          <button class="m-sheet-item" @click="doShare"><span class="mi"><el-icon><Share /></el-icon></span>分享 / 发送给…</button>
          <button class="m-sheet-item" @click="doCopyLink"><span class="mi"><el-icon><Link /></el-icon></span>复制链接</button>
          <button class="m-sheet-item" @click="doQr"><span class="mi"><el-icon><Picture /></el-icon></span>分享二维码</button>
          <button class="m-sheet-item" @click="doVersions"><span class="mi"><el-icon><Clock /></el-icon></span>历史版本</button>
          <button class="m-sheet-item" @click="annoOpen = true; showMore = false">
            <span class="mi"><el-icon><Notebook /></el-icon></span>我的摘录（{{ annos.length }}）
          </button>
          <button class="m-sheet-item cancel" @click="showMore = false">取消</button>
        </div>
      </div>
    </transition>

    <!-- 我的摘录（本文档） -->
    <transition name="sheet-up">
      <div v-if="annoOpen" class="m-sheet-mask" @click.self="annoOpen = false">
        <div class="m-sheet" @click.stop>
          <div class="m-sheet-grip"></div>
          <div class="m-sheet-title">我的摘录（{{ annos.length }}）</div>
          <div v-if="annos.length" class="anno-list">
            <div v-for="a in annos" :key="a.id" class="anno-item">
              <div class="anno-q">“{{ a.quote }}”</div>
              <div v-if="a.note" class="anno-n">{{ a.note }}</div>
              <div class="anno-meta">
                <span>{{ fmtDate(a.createdAt) }}</span>
                <button type="button" @click="editAnno(a)">编辑</button>
                <button type="button" class="danger" @click="removeAnno(a)">删除</button>
              </div>
            </div>
          </div>
          <div v-else class="anno-empty">还没有摘录。<br />在正文里长按选中文字，点「摘录」即可保存片段并写笔记。</div>
          <button class="m-sheet-item cancel" @click="annoOpen = false">关闭</button>
        </div>
      </div>
    </transition>

    <!-- 保存摘录前：确认片段 + 写笔记 -->
    <transition name="sheet-up">
      <div v-if="annoDraft" class="m-sheet-mask" @click.self="annoDraft = null">
        <div class="m-sheet" @click.stop>
          <div class="m-sheet-grip"></div>
          <div class="m-sheet-title">添加摘录</div>
          <div class="anno-quote">“{{ annoDraft.quote }}”</div>
          <textarea v-model="annoDraft.note" class="anno-note" rows="3"
                    placeholder="写点笔记（可留空）"></textarea>
          <button class="m-sheet-item primary" type="button" @click="confirmAnno">保存摘录</button>
          <button class="m-sheet-item cancel" type="button" @click="annoDraft = null">取消</button>
        </div>
      </div>
    </transition>

    <!-- 选中文字 → 做成复习卡片（背面预填原文，正面让用户提问） -->
    <transition name="sheet-up">
      <div v-if="cardOpen" class="m-sheet-mask" @click.self="cardOpen = false">
        <div class="m-sheet" @click.stop>
          <div class="m-sheet-grip"></div>
          <div class="m-sheet-title">做成复习卡片</div>
          <div class="anno-quote">“{{ cardQuote }}”</div>
          <div class="card-label">正面（问题）</div>
          <textarea v-model="cardForm.front" class="anno-note" rows="2" maxlength="500"
                    placeholder="想让自己记住什么？例如：这条规则的适用场景是什么？"></textarea>
          <div class="card-label">背面（答案，已预填）</div>
          <textarea v-model="cardForm.back" class="anno-note" rows="3" maxlength="5000"></textarea>
          <button class="m-sheet-item primary" type="button" :disabled="cardSaving" @click="saveCard">
            {{ cardSaving ? '保存中…' : '生成卡片' }}
          </button>
          <button class="m-sheet-item cancel" type="button" @click="cardOpen = false">取消</button>
        </div>
      </div>
    </transition>

    <!-- 个人防删水印层 & 防截屏失焦遮罩 -->
    <div v-if="doc && secWatermark" ref="wmRef" class="dv-wm-layer" :style="wmBgStyle" aria-hidden="true" />
    <div v-if="doc && blurredForCapture" class="dv-blur-mask" @click="blurredForCapture = false">
      <div class="dv-blur-card">
        <div class="dbc-t">🛡 防截屏保护已触发</div>
        <div class="dbc-d">页面离开前台时自动遮罩正文，点击继续阅读</div>
      </div>
    </div>

    <!-- 管理员文档安全属性弹层 -->
    <transition name="sheet-up">
      <div v-if="secSheet" class="m-sheet-mask" @click.self="secSheet = false">
        <div class="m-sheet" @click.stop>
          <div class="m-sheet-grip"></div>
          <div class="m-sheet-title">文档安全属性</div>
          <div v-if="secSpaceInh.noCopy || secSpaceInh.noCapture || secSpaceInh.watermark || secSpaceInh.noExport" class="dv-sec-tip">
            标有「空间已启用」的项目由所属空间统一生效，关闭请前往空间设置调整
          </div>
          <label class="dv-sec-sw" :class="{ inh: secSpaceInh.noCopy }">
            <span>禁止复制正文<em v-if="secSpaceInh.noCopy" class="inh-tag">空间已启用</em></span>
            <input type="checkbox" :checked="secForm.noCopy || secSpaceInh.noCopy" :disabled="secSpaceInh.noCopy"
                   @change="(e) => (secForm.noCopy = e.target.checked)" />
          </label>
          <label class="dv-sec-sw" :class="{ inh: secSpaceInh.noCapture }">
            <span>防截屏 / 防录屏<em v-if="secSpaceInh.noCapture" class="inh-tag">空间已启用</em></span>
            <input type="checkbox" :checked="secForm.noCapture || secSpaceInh.noCapture" :disabled="secSpaceInh.noCapture"
                   @change="(e) => (secForm.noCapture = e.target.checked)" />
          </label>
          <label class="dv-sec-sw" :class="{ inh: secSpaceInh.watermark }">
            <span>强制个人水印<em v-if="secSpaceInh.watermark" class="inh-tag">空间已启用</em></span>
            <input type="checkbox" :checked="secForm.watermark || secSpaceInh.watermark" :disabled="secSpaceInh.watermark"
                   @change="(e) => (secForm.watermark = e.target.checked)" />
          </label>
          <label class="dv-sec-sw" :class="{ inh: secSpaceInh.noExport }">
            <span>禁止导出与外部打开<em v-if="secSpaceInh.noExport" class="inh-tag">空间已启用</em></span>
            <input type="checkbox" :checked="secForm.noExport || secSpaceInh.noExport" :disabled="secSpaceInh.noExport"
                   @change="(e) => (secForm.noExport = e.target.checked)" />
          </label>
          <button class="m-sheet-item primary" :disabled="secSaving" @click="saveDocSecSheet">{{ secSaving ? '保存中…' : '保存设置' }}</button>
          <button class="m-sheet-item cancel" @click="secSheet = false">取消</button>
        </div>
      </div>
    </transition>

    <!-- 二维码 -->
    <div v-if="qrSrc" class="qr-mask" @click="qrSrc = ''">
      <div class="qr-box" @click.stop>
        <div class="qr-t">{{ doc?.title || '分享文档' }}</div>
        <img :src="qrSrc" alt="二维码" />
        <div class="qr-d">用手机扫码打开（需登录且有访问权限）</div>
        <button class="qr-btn" @click="doCopyLink">复制链接</button>
      </div>
    </div>

    <!-- 图片灯箱：点正文图片全屏预览，点任意处关闭 -->
    <div v-if="lightboxSrc" class="kb-lightbox" @click="lightboxSrc = ''">
      <img :src="lightboxSrc" alt="" @click.stop />
      <button class="lb-x" type="button" @click="lightboxSrc = ''">×</button>
    </div>
  </div>
</template>

<style scoped>
.dv { height: 100%; display: flex; flex-direction: column; }
.body { padding: 0 18px; }

.dv-head {
  position: sticky; top: 0; z-index: 30; flex: none;
  display: flex; align-items: center; gap: 6px;
  padding: calc(env(safe-area-inset-top) + 8px) 8px 8px;
  background: var(--m-bg);
  transition: background-color .2s, box-shadow .2s;
}
.dv-head.solid { background: var(--m-card); box-shadow: 0 1px 0 var(--m-border); }
.dv-title {
  flex: 1 1 auto; min-width: 0; text-align: center;
  font-size: 15.5px; font-weight: 600;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  opacity: 0; transition: opacity .2s;
}
.dv-title.show { opacity: 1; }

.dv-scroll { flex: 1 1 auto; min-height: 0; overflow-y: auto; -webkit-overflow-scrolling: touch; }

/* 底部条：收藏按钮 + 编辑按钮 */
.bar { display: flex; align-items: center; gap: 10px; }
.bar .m-btn { flex: 1 1 auto; }
.bar-fav {
  flex: none; width: 48px; height: 48px; border-radius: 12px; cursor: pointer;
  border: 1px solid var(--m-border); background: var(--m-card); color: var(--m-text-dim);
  display: inline-flex; align-items: center; justify-content: center;
}
.bar-fav.on { color: var(--m-warn); border-color: var(--m-warn); }

/* 更多面板里的图标 */
.mi { display: inline-flex; width: 22px; color: var(--m-text-sub); }

/* 二维码弹层 */
.qr-mask { position: fixed; inset: 0; z-index: 2500; background: var(--m-mask); display: grid; place-items: center; padding: 24px; }
.qr-box {
  background: var(--m-card); border-radius: 16px; padding: 20px 20px 18px;
  text-align: center; width: 100%; max-width: 300px;
}
.qr-t { font-size: 15px; font-weight: 600; color: var(--m-text); margin-bottom: 14px;
  display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.qr-box img { width: 200px; height: 200px; display: block; margin: 0 auto; border-radius: 8px; }
.qr-d { margin-top: 12px; font-size: 12px; color: var(--m-text-dim); line-height: 1.6; }
.qr-btn {
  margin-top: 14px; width: 100%; height: 40px; border-radius: 10px; border: none;
  background: var(--m-primary); color: #fff; font-size: 14.5px; cursor: pointer;
}
.dv-h1 { font-size: 23px; line-height: 1.35; margin: 4px 0 8px; letter-spacing: -.4px; }
.dv-meta { display: flex; align-items: center; gap: 8px; font-size: 12.5px; color: var(--m-text-dim); margin-bottom: 18px; }
/* 图块提示条 */
.dv-blocks {
  display: flex; align-items: center; gap: 10px; flex-wrap: wrap;
  margin: -8px 0 16px; padding: 9px 12px; border-radius: 10px;
  background: var(--m-card-2); border: 1px solid var(--m-border);
}
.dv-blocks-t { flex: 1 1 auto; font-size: 12.5px; color: var(--m-text-dim); }
.dv-blocks-btn {
  flex: none; border: none; border-radius: 8px; padding: 6px 12px;
  background: var(--m-primary); color: #fff; font-size: 12.5px; cursor: pointer;
}

/* 图片灯箱（.kb-video-bar 样式在全局 responsive.css，v-html 动态节点吃不到 scoped） */
.kb-lightbox {
  position: fixed; inset: 0; z-index: 3000;
  background: rgba(0, 0, 0, .92);
  display: grid; place-items: center;
}
.kb-lightbox img { max-width: 100%; max-height: 100%; object-fit: contain; }
.kb-lightbox .lb-x {
  position: absolute; top: calc(env(safe-area-inset-top) + 12px); right: 14px;
  width: 38px; height: 38px; border-radius: 50%; border: none;
  background: rgba(255, 255, 255, .16); color: #fff; font-size: 20px;
}

/* 元信息分隔点 */
.dv-meta .dot { opacity: .5; }

/* 底部条：点赞 / 收藏 / 评论 */
.pv-bar { gap: 10px; }
.bar-btn {
  flex: 1 1 0; height: 44px; border-radius: 12px; cursor: pointer;
  display: inline-flex; align-items: center; justify-content: center; gap: 6px;
  border: 1px solid var(--m-border); background: var(--m-card); color: var(--m-text-sub); font-size: 14.5px;
}
.bar-btn.on { color: var(--m-warn); border-color: var(--m-warn); background: var(--m-card); }

/* 关注作者 */
.follow-mini {
  margin-left: 6px; padding: 2px 9px; border-radius: 999px;
  border: 1px solid var(--m-primary); background: transparent; color: var(--m-primary);
  font-size: 11.5px; cursor: pointer;
}
.follow-mini.on { border-color: var(--m-border); color: var(--m-text-dim); }

/* ---------- 摘录 / 批注 ---------- */
/* 选中文字后浮出的气泡（position:fixed，按选区中心定位） */
.anno-tip-wrap {
  position: fixed; z-index: 2100; transform: translate(-50%, -100%);
  display: inline-flex; align-items: center;
  padding: 5px 4px; border-radius: 999px;
  background: var(--m-primary); color: #fff;
  box-shadow: 0 6px 18px rgba(15, 23, 42, .28);
}
.anno-tip-btn {
  display: inline-flex; align-items: center; gap: 4px;
  padding: 4px 10px; border: none; border-radius: 999px;
  background: transparent; color: #fff; font-size: 13px; font-family: inherit; cursor: pointer;
}
.anno-tip-btn:active { transform: scale(.96); }
.anno-tip-sep { width: 1px; height: 14px; background: rgba(255, 255, 255, .35); }
/* 卡片弹层里的字段标签 */
.card-label { margin: 10px 0 5px; font-size: 12px; color: var(--m-text-dim, #86909c); }

/* 正文里的摘录高亮 */
.m-prose mark.kb-anno {
  background: rgba(255, 177, 64, .28); color: inherit;
  border-bottom: 2px solid rgba(255, 143, 0, .65);
  border-radius: 3px; padding: 0 1px;
}
html.dark .m-prose mark.kb-anno { background: rgba(255, 177, 64, .22); }

.anno-list { max-height: 44vh; overflow-y: auto; padding: 0 16px 6px; }
.anno-item { padding: 12px 0; }
.anno-item + .anno-item { border-top: 1px solid var(--m-border); }
.anno-q {
  font-size: 13.5px; line-height: 1.6; color: var(--m-text);
  display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden;
}
.anno-n { margin-top: 7px; font-size: 13px; line-height: 1.6; color: var(--m-primary); white-space: pre-wrap; }
.anno-meta { margin-top: 8px; display: flex; align-items: center; gap: 14px; font-size: 11.5px; color: var(--m-text-dim); }
.anno-meta button {
  border: none; background: transparent; color: var(--m-text-sub);
  font-size: 11.5px; font-family: inherit; cursor: pointer; padding: 0;
}
.anno-meta button.danger { color: #e5484d; }
.anno-empty { padding: 18px 24px 22px; text-align: center; font-size: 13px; line-height: 1.8; color: var(--m-text-dim); }
.anno-quote {
  margin: 0 16px 10px; padding: 11px 13px; border-radius: 12px;
  background: var(--m-card-2); border: 1px solid var(--m-border);
  font-size: 13.5px; line-height: 1.6; color: var(--m-text);
  max-height: 22vh; overflow-y: auto;
}
.anno-note {
  display: block; width: calc(100% - 32px); margin: 0 16px 12px; box-sizing: border-box;
  padding: 11px 13px; border: 1px solid var(--m-border); border-radius: 12px;
  background: var(--m-bg); color: var(--m-text); font-size: 14px; font-family: inherit;
  line-height: 1.6; resize: none; outline: none;
}
.anno-note:focus { border-color: var(--m-primary); }
.m-sheet-item.primary { color: var(--m-primary); font-weight: 600; }
.canvas-hint {
  margin: 8px 0 12px; padding: 14px 16px; border-radius: 12px;
  background: var(--m-card-2); border: 1px solid var(--m-border);
  display: flex; flex-direction: column; align-items: flex-start; gap: 10px;
}
.canvas-hint .ch-txt { font-size: 13.5px; line-height: 1.6; color: var(--m-text-sub); }
/* ---- 移动 Web 安全属性防护样式 ---- */
.dv-nocopy .dv-body-stage, .dv-nocopy .dv-body-stage :deep(*) {
  user-select: none !important; -webkit-user-select: none !important; -webkit-touch-callout: none !important;
}
.dv-blurred .dv-scroll { filter: blur(14px); pointer-events: none; }
.dv-sec-bar {
  display: flex; align-items: center; justify-content: space-between; gap: 8px;
  padding: 8px 12px; margin: -6px 0 14px; border-radius: 10px;
  background: #fffbeb; border: 1px solid #fde68a; color: #92400e; font-size: 12px; font-weight: 500;
}
.dv-sec-txt { flex: 1; min-width: 0; }
.dv-sec-edit { border: none; background: transparent; color: var(--m-primary); font-size: 12px; font-weight: 600; cursor: pointer; flex: none; }
.dv-wm-layer {
  position: fixed; inset: 0; z-index: 1500; pointer-events: none; background-repeat: repeat;
}
.dv-blur-mask {
  position: fixed; inset: 0; z-index: 2600; background: rgba(15, 23, 42, .68);
  backdrop-filter: blur(12px); display: grid; place-items: center; padding: 24px;
}
.dv-blur-card {
  background: var(--m-card); border-radius: 14px; padding: 20px 22px; text-align: center; max-width: 300px;
}
.dbc-t { font-size: 15px; font-weight: 600; color: var(--m-text); }
.dbc-d { font-size: 12.5px; color: var(--m-text-dim); margin-top: 6px; line-height: 1.5; }
.dv-sec-tip { font-size: 11.5px; color: #92400e; background: #fffbeb; padding: 8px 14px; margin: 0 16px 6px; border-radius: 8px; line-height: 1.5; }
.dv-sec-sw {
  display: flex; align-items: center; justify-content: space-between; gap: 10px;
  padding: 12px 16px; font-size: 14px; border-bottom: 1px solid var(--m-border);
}
.dv-sec-sw.inh { background: rgba(254, 243, 199, .35); }
.inh-tag {
  font-style: normal; font-size: 10.5px; font-weight: 600; color: #92400e;
  background: #fef3c7; padding: 1px 6px; border-radius: 999px; margin-left: 6px;
}
@media print { .dv-nocapture { display: none !important; } }
</style>
