<script setup>
import { toDate } from '../../utils/time'
// 注册 wangEditor audio 自定义元素（副作用，须先于编辑器创建执行）
import '../../utils/wangeditorAudio'
import { ref, computed, onMounted, onBeforeUnmount, watch, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import RichEditor from '../../components/RichEditor.vue'
import EmojiPanel from '../../components/EmojiPanel.vue'
import { getDoc, createMyDoc, updateMyDoc, importDoc, getCategoryTree, allTags, listTags, listDocVersions, getDocVersion, restoreDocVersion } from '../../api/kb'
import { updateDoc } from '../../api/admin'
import { uploadFile } from '../../api/file'
import { useAuthStore } from '../../store/auth'
import { useUnsavedGuard } from '../../composables/useUnsavedGuard'
import { splitTags } from '../../utils/text'
import { mergeTagOptions } from '../../utils/tagOptions'
import { errMsg } from '../../utils/errMsg'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const id = route.params.id
const isEdit = !!id

// 文章正文表情：复用评论区的 EmojiPanel，插入 <img class="kb-emoji"> 到编辑器光标处
const editorRef = ref(null)
const insertEmoji = (p) => {
  if (!editorRef.value) return
  if (p.kind === 'img') {
    editorRef.value.insertHtml(`<img class="kb-emoji" src="/emojis/${p.name}.png" alt="表情">`)
  } else {
    editorRef.value.insertHtml(p.text)
  }
}

// 插入语音条：选本地音频 → 上传到 /api/files（复用图片上传通道，后端已放开音频类型）→ 在光标处插入 <audio controls>
const audioInput = ref(null)
const pickAudio = () => audioInput.value?.click()
const onAudioPicked = async (e) => {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file) return
  if (!file.type.startsWith('audio/')) {
    ElMessage.warning('请选择音频文件')
    return
  }
  try {
    const { data } = await uploadFile(file)
    if (data && data.data && data.data.url) {
      editorRef.value?.insertHtml(`<audio controls src="${data.data.url}" style="max-width:100%"></audio>`)
    } else {
      ElMessage.error('音频上传失败')
    }
  } catch {
    ElMessage.error('音频上传失败，请重试')
  }
}

// 标签下拉数据：规范标签表 + 文档里实际用过的标签合并去重。
// 只读规范标签表时，只要管理员没在「标签体系」里建过标签（线上一直是空的），
// 不输入关键词的下拉就永远是「无数据」——而文档标题下的逗号串里明明有几十个标签（N38）。
// 两个来源互不依赖，并发取；任一失败都按空集处理（合并逻辑见 utils/tagOptions）。
const loadTagOptions = async () => {
  const [docRes, canonRes] = await Promise.allSettled([allTags(), listTags()])
  tagOptions.value = mergeTagOptions(
    docRes.status === 'fulfilled' ? docRes.value.data || [] : [],
    canonRes.status === 'fulfilled' ? canonRes.value.data || [] : [],
  )
}

const form = ref({ title: '', category: '', tags: '', content: '' })

// 文档层级归属：由「在该文档下新建」跳转带入（/write?parent=yy），将挂到指定父文档下
const toId = (v) => { const n = Number(v); return v && !Number.isNaN(n) ? n : null }
const parentId = ref(toId(route.query.parent))
const parentTitle = ref('')
const categoryTree = ref([])      // 分类树（发帖选择）
const tagOptions = ref([])        // 规范标签（发帖多选）
const selectedTags = ref([])      // 当前选中的标签名数组（写回 form.tags 逗号串）
const loading = ref(false)
const importing = ref(false)
const fileInput = ref(null)
const currentStatus = ref('')
// 自管全屏写作：整块编辑面板变固定全屏，保存/取消/导入按钮随面板一起、不会错位
const fullscreen = ref(false)
const exitFullscreen = () => { fullscreen.value = false }

// ---------- 草稿自动保存（localStorage，防误关丢稿） ----------
const ready = ref(false) // onMounted 加载完成后再开始监听，避免把已加载内容误写成草稿

// 未保存离开守卫：以「加载完成时的表单」为基线，保存成功后重置基线即自动放行
const dirty = ref(false)
let baseline = ''
const syncBaseline = () => { baseline = JSON.stringify(form.value); dirty.value = false }
// 用户点了「离开」＝明确放弃本次编辑。必须记下来：组件卸载时还有一段
// 「真改过就写草稿」的兜底，会把刚清掉的草稿又写回去，下次进来照样问「是否恢复草稿」（N72③）
let abandoned = false
useUnsavedGuard(() => dirty.value, '文章还有未保存的修改，确定离开吗？', {
  // 选了「离开」等于放弃这次编辑：草稿一起清掉，不然下次进来还会问「是否恢复草稿」
  onConfirmLeave: () => {
    abandoned = true
    // 800ms 防抖可能还没到点：不清掉的话，离开后定时器照样触发 writeDraft，把刚清的草稿写回来
    if (saveTimer) { clearTimeout(saveTimer); saveTimer = null }
    clearDraft()
  },
})
watch(form, () => {
  if (!ready.value) return
  // 新建时「空编辑器只点了标签/分类」不算脏，离开不该弹「未保存」（N72）；
  // 但编辑已有文章时，把标题正文全删掉同样是改动，不能因为「现在没内容」就放行离开
  const f = form.value
  const hasContent = !!id || !!f.title.trim() || !isBlankHtml(f.content)
  dirty.value = hasContent && JSON.stringify(f) !== baseline
}, { deep: true })
// 编辑模式下的正文/表单在初始化响应回来之前不渲染，避免用户先输入再被迟到响应整体覆盖（F14）
const loaded = ref(false)
const loadFailed = ref(false) // 正文加载失败：锁定保存，避免用空表单覆盖原文
const draftKey = computed(() => 'kb-draft-' + (id || 'new'))
const pendingDraft = ref(null) // 进入页面时检测到的未提交草稿（用于"恢复/放弃"提示条）
const lastSavedAt = ref(0) // 上次自动保存时间戳（用于提示"已自动保存"）
let saveTimer = null
const loadDraft = () => {
  try {
    const raw = localStorage.getItem(draftKey.value)
    if (!raw) return null
    const d = JSON.parse(raw)
    // 与 writeDraft 同一口径：老版本写下的「无标题 + <p><br></p>」空草稿不该再弹恢复提示
    if (!d || (!d.title && isBlankHtml(d.content))) {
      localStorage.removeItem(draftKey.value)
      return null
    }
    return d
  } catch { return null }
}
// 富文本编辑器「空内容」是 <p><br></p>，按字符串判断非空会存出一份空草稿，
// 于是刚打开 /write 就显示「已自动保存」（N72④）
const isBlankHtml = (h) => {
  const html = String(h || '')
  // 图片/表情在编辑器里就是 <img>，去掉标签后会被误判成空，纯图片的稿子不该被当成空稿丢掉
  if (/<img\b/i.test(html)) return false
  return !html.replace(/<[^>]*>/g, '').replace(/&nbsp;/g, ' ').trim()
}
const writeDraft = () => {
  const { title, category, tags, content } = form.value
  if (!title && isBlankHtml(content)) { clearDraft(); return }
  const payload = { title, category, tags, content, updatedAt: Date.now() }
  localStorage.setItem(draftKey.value, JSON.stringify(payload))
  lastSavedAt.value = payload.updatedAt
}
const clearDraft = () => {
  localStorage.removeItem(draftKey.value)
  pendingDraft.value = null
  lastSavedAt.value = 0   // 提示条跟着草稿走，否则清空后仍显示「已自动保存于 …」
}
const restoreDraft = () => {
  if (!pendingDraft.value) return
  form.value = {
    title: pendingDraft.value.title || '',
    category: pendingDraft.value.category || '',
    tags: pendingDraft.value.tags || '',
    content: pendingDraft.value.content || '',
  }
  selectedTags.value = splitTags(pendingDraft.value.tags)
  pendingDraft.value = null
}
const discardDraft = () => { clearDraft() }
const fmtDraftTime = (ts) =>
  ts ? toDate(ts).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' }) : ''
// 防抖写入：输入后 800ms 落地
watch(form, () => {
  if (!ready.value) return
  if (saveTimer) clearTimeout(saveTimer)
  saveTimer = setTimeout(writeDraft, 800)
}, { deep: true })

// 从文档文件一键导入为帖子（后端解析 .md/.txt/.html/.docx/.pdf）
const onPickFile = () => fileInput.value?.click()
const onFilePicked = async (e) => {
  const file = e.target.files && e.target.files[0]
  e.target.value = ''
  if (!file) return
  importing.value = true
  try {
    const { data } = await importDoc(file)
    form.value.title = data.title || form.value.title
    form.value.content = data.content || form.value.content
    ElMessage.success('已导入到编辑器，可修改后「存草稿」或「提交审核」')
  } catch (err) {
    ElMessage.error(errMsg(err, '导入失败'))
  } finally {
    importing.value = false
  }
}

// Ctrl/⌘ + S 保存（编辑已发布文章 → 保存修改；其余 → 存草稿），不用滚到底部找按钮
function onHotkey(e) {
  if ((e.ctrlKey || e.metaKey) && (e.key === 's' || e.key === 'S')) {
    e.preventDefault()
    if (loading.value || loadFailed.value) return
    // 已发布 / 待审核的文章按 Ctrl+S 只能是「仅保存」：传 'DRAFT' 会把在审的文章撤出审核队列，
    // 作者以为还在排队，实际上已经退回草稿（N 系列：以为提交了其实丢了）
    const keepStatus = isEdit && (currentStatus.value === 'PUBLISHED' || currentStatus.value === 'PENDING_REVIEW')
    save(keepStatus ? null : 'DRAFT')
  }
}
onMounted(() => window.addEventListener('keydown', onHotkey))
onBeforeUnmount(() => window.removeEventListener('keydown', onHotkey))

onMounted(async () => {
  // 标签与分类、正文互不依赖：标签那路先发出去，别排在正文加载前面白等两个往返
  const tagsTask = loadTagOptions()
  try { categoryTree.value = (await getCategoryTree()).data || [] } catch (e) {}
  if (isEdit) {
    try {
      const { data } = await getDoc(id)
      form.value = {
        title: data.title || '',
        category: data.category || '',
        tags: data.tags || '',
        content: data.content || '',
      }
      selectedTags.value = splitTags(data.tags)
      currentStatus.value = data.status || ''
      loaded.value = true          // 正文到位后才放开编辑（F14）
    } catch (e) {
      loadFailed.value = true      // 加载失败：锁住保存，禁止用空初值覆盖已有文档
      loaded.value = true          // 仍渲染表单（按钮 :disabled="loadFailed" 全锁死），否则 v-if="!loaded" 永远转圈
      ElMessage.error('加载文档失败，为避免覆盖原文已锁定保存，请刷新重试')
    }
  } else {
    loaded.value = true
  }
  // 归属提示：把父文档标题查出来，避免只给用户看 id
  if (parentId.value) {
    try { parentTitle.value = ((await getDoc(parentId.value)).data || {}).title || '' } catch (e) {}
  }
  // 进入页面时，若 localStorage 里有未提交草稿，弹出"恢复/放弃"提示
  const d = loadDraft()
  if (d) pendingDraft.value = d
  ready.value = true
  syncBaseline()
  window.addEventListener('keydown', onKeydown)
  await tagsTask   // 标签是下拉数据，晚到也行；这里只等它落完再结束 mounted，避免悬挂的请求
})

const onKeydown = (e) => { if (e.key === 'Escape' && fullscreen.value) fullscreen.value = false }

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  // 只在真改过时留草稿：原来只要标题/正文非空就写，光是打开看一眼再离开，
  // 下次进来就会提示「检测到未提交的本地草稿」，用户以为有东西没存（N72）
  if (!abandoned && ready.value && dirty.value && (form.value.title || !isBlankHtml(form.value.content))) writeDraft()
})

/** 返回上一页；直接打开 /write（没有历史）时回退会原地不动，兜底回列表 */
const goBack = () => {
  if (window.history.length > 1) router.back()
  else router.push(auth.isAdmin ? '/admin/docs' : '/my/posts')
}

// status: 'DRAFT' 存草稿 / 'PENDING_REVIEW' 提交审核 / null 仅保存（已发布帖编辑）
const save = async (status) => {
  if (loadFailed.value) {   // 加载失败时空表单一保存就会覆盖原文档（含存草稿路径），一律拦下
    ElMessage.error('文档加载失败，已锁定保存，请刷新重试')
    return
  }
  if (!form.value.title.trim()) {
    ElMessage.warning('请填写标题')
    return
  }
  // 必须用 isBlankHtml：富文本清空后正文是 <p><br></p>，trim() 非空会放过空文章
  if (isBlankHtml(form.value.content)) {
    ElMessage.warning('请填写正文')
    return
  }
  // 发布前确认（N73）：点一下就提交并跳转，误触等于直接把文章对外公开。
  // 只拦「发布」这一种（新建时 status=PUBLISHED，或编辑已发布文章时的「保存修改」），
  // 存草稿/提交审核保持一步到位。
  const isPublish = status === 'PUBLISHED' || (status == null && !(isEdit && currentStatus.value === 'PUBLISHED'))
  if (isPublish) {
    try {
      await ElMessageBox.confirm(
        '发布后这篇文章立即对所有访客可见，不进审核队列。确定发布？',
        '确认发布',
        { type: 'warning', confirmButtonText: '发布', cancelButtonText: '再检查一下' },
      )
    } catch { return }
  }
  // 普通用户修改已发布的文章，后端会打回 PENDING_REVIEW（并可能暂扣积分），
  // 前端原来一句说明都没有，用户点完「保存修改」发现文章从首页消失，以为丢稿
  if (isEdit && !auth.isAdmin && currentStatus.value === 'PUBLISHED' && status !== 'DRAFT') {
    try {
      await ElMessageBox.confirm(
        '这篇文章已发布。保存后会重新进入审核队列，审核通过前访客看不到。继续吗？',
        '保存后需要重新审核',
        { type: 'warning', confirmButtonText: '继续保存', cancelButtonText: '取消' },
      )
    } catch { return }
  }
  loading.value = true
  try {
    form.value.tags = selectedTags.value.join(',')
    const payload = { ...form.value }
    if (status) payload.status = status
    // 层级归属（新建时生效；编辑接口只采纳标题/正文/分类/标签，不会覆盖层级）
    if (parentId.value) payload.parentId = parentId.value
    // 提示要按**后端实际落库的状态**给：原来管理员点「发布」传的 status 是 null，
    // 后端存成草稿，前端却提示「已存草稿」——用户以为发出去了，首页却没有（UI 评审 2026-12-08）
    let saved = null
    if (isEdit) {
      // 管理员可改任意帖子；普通用户只能改自己的
      const r = auth.isAdmin ? await updateDoc(id, payload) : await updateMyDoc(id, payload)
      saved = r?.data || null
    } else {
      const r = await createMyDoc(payload)
      saved = r?.data || null
    }
    const finalStatus = (saved && saved.status) || status
    // 状态没变就是「保存修改」，不能提示「已发布」——管理员编辑已发布文章点保存，
    // 原来会弹「已发布」并跳走，像刚执行了一次发布
    if (isEdit && finalStatus === currentStatus.value) ElMessage.success('已保存')
    else if (finalStatus === 'PUBLISHED') ElMessage.success('已发布')
    else if (finalStatus === 'PENDING_REVIEW') ElMessage.success('已提交审核，等待管理员通过')
    else if (finalStatus === 'DRAFT') ElMessage.success('已存草稿')
    else ElMessage.success('已保存')
    clearDraft() // 保存成功后清掉本地草稿
    syncBaseline()
    // 新建成功后立刻转入编辑模式：否则「存草稿」后仍是 create 模式，
    // 再点保存/发布会再建一篇（同一内容的多篇草稿就是这么来的）
    if (!isEdit && saved && saved.id) {
      // /write 与 /write/edit/:id 是两条路由记录，跳过去会重新挂载组件、重新读 id，
      // 之后就真的是「在编辑刚建的这篇」了
      router.replace('/write/edit/' + saved.id)
    }
    // 存草稿就留在原地：原来一律 router.push 跳走，用户想「顺手存一下继续写」都做不到
    if (finalStatus === 'DRAFT') {
      ElMessage.info('已保存，可以继续编辑')
    } else {
      router.push(auth.isAdmin ? '/admin/docs' : '/my/posts')
    }
  } catch (e) {
    ElMessage.error(errMsg(e, '保存失败'))
  } finally {
    loading.value = false
  }
}

// ---------- 文档版本历史 ----------
const versionsDrawer = ref(false)
const versions = ref([])
const loadingVersions = ref(false)
const versionDetail = ref(null)
const loadingDetail = ref(false)

const openVersions = async () => {
  versionsDrawer.value = true
  versionDetail.value = null
  loadingVersions.value = true
  try {
    const { data } = await listDocVersions(id)
    versions.value = data || []
  } catch (e) {
    ElMessage.error('加载版本历史失败')
  } finally {
    loadingVersions.value = false
  }
}

const viewVersion = async (v) => {
  loadingDetail.value = true
  try {
    const { data } = await getDocVersion(id, v.id)
    versionDetail.value = data
  } catch (e) {
    ElMessage.error('加载版本详情失败')
  } finally {
    loadingDetail.value = false
  }
}

const restoreVersion = async (v) => {
  try {
    await ElMessageBox.confirm('将把当前内容替换为该历史版本（当前内容会另存为一版，可再回滚）。确定恢复？', '恢复历史版本', { type: 'warning' })
  } catch {
    return
  }
  try {
    await restoreDocVersion(id, v.id)
    const { data } = await getDoc(id)
    // 恢复完要同步基线：否则刚恢复完直接离开会误弹「有未保存的修改」
    form.value = {
      title: data.title || '',
      category: data.category || '',
      tags: data.tags || '',
      content: data.content || '',
    }
    selectedTags.value = splitTags(data.tags)
    currentStatus.value = data.status || ''
    ElMessage.success('已恢复到该版本')
    versionsDrawer.value = false
    clearDraft()
    syncBaseline()   // 刚恢复完内容就是库里的最新版，不同步的话离开时会误弹未保存提示
  } catch (e) {
    ElMessage.error(errMsg(e, '恢复失败'))
  }
}
</script>

<template>
  <div class="edit" :class="{ 'writing-fullscreen': fullscreen }">
    <el-page-header @back="goBack" :content="isEdit ? '编辑文章' : '写文章'" />
    <el-alert
      v-if="pendingDraft"
      type="warning" :closable="false" class="draft-tip"
      :title="'检测到未提交的本地草稿（保存于 ' + fmtDraftTime(pendingDraft.updatedAt) + '），是否恢复？'"
    >
      <template #default>
        <el-button size="small" type="primary" @click="restoreDraft">恢复草稿</el-button>
        <el-button size="small" @click="discardDraft">放弃</el-button>
      </template>
    </el-alert>
    <div class="autosaved" v-else-if="lastSavedAt">✓ 已暂存到本机（尚未提交）· {{ fmtDraftTime(lastSavedAt) }}</div>
    <el-alert
      v-if="!auth.isAdmin"
      title="提交后由管理员通过才会对外公开；审核通过前仅你和管理员可见"
      type="info" :closable="false" style="margin: 14px 0;"
    />
    <div v-if="!loaded" class="postedit-loading" element-loading-text="正在加载正文…" v-loading="true"></div>
    <el-form v-else label-width="80px" style="margin-top: 18px;">
      <el-alert v-if="parentId" type="info" :closable="false" show-icon class="parent-tip">
        <template #title>
          将创建为「{{ parentTitle || ('#' + parentId) }}」的子文档
        </template>
      </el-alert>
      <el-form-item label="标题">
        <el-input v-model="form.title" placeholder="文章标题" />
      </el-form-item>
      <el-form-item label="分类">
        <el-tree-select v-model="form.category" :data="categoryTree" node-key="name"
          :props="{ label: 'name', children: 'children' }" placeholder="如：教程" clearable style="width:100%" />
      </el-form-item>
      <el-form-item label="标签">
        <el-select v-model="selectedTags" multiple filterable allow-create default-first-option
          placeholder="选择或输入标签" style="width:100%">
          <el-option v-for='t in tagOptions' :key='t.id' :label="t.name + '（' + t.count + '）'" :value='t.name' />
        </el-select>
      </el-form-item>
      <el-form-item label="正文">
        <div class="editor-extra">
          <el-popover placement="bottom-start" trigger="click" :width="300" popper-class="emoji-pop">
            <template #reference>
              <el-button size="small" text>😊 表情</el-button>
            </template>
            <EmojiPanel @insert="insertEmoji" />
          </el-popover>
          <el-button size="small" text @click="pickAudio">🎵 语音</el-button>
          <input ref="audioInput" type="file" accept="audio/*" hidden @change="onAudioPicked" />
        </div>
        <RichEditor ref="editorRef" v-model="form.content" />
      </el-form-item>
      <el-form-item>
        <template v-if="isEdit && currentStatus === 'PUBLISHED'">
          <el-button type="primary" :loading="loading" :disabled="loadFailed" @click="save(null)">保存修改</el-button>
        </template>
        <template v-else-if="auth.isAdmin">
          <el-button :loading="loading" :disabled="loadFailed" @click="save('DRAFT')">存草稿</el-button>
          <el-button type="primary" :loading="loading" :disabled="loadFailed" @click="save('PUBLISHED')">发布</el-button>
        </template>
        <template v-else>
          <el-button :loading="loading" :disabled="loadFailed" @click="save('DRAFT')">存草稿</el-button>
          <el-button type="primary" :loading="loading" :disabled="loadFailed" @click="save('PENDING_REVIEW')">提交</el-button>
        </template>
        <el-button :loading="importing" @click="onPickFile">
          <span v-if="!importing">从文档导入</span>
          <span v-else>导入中…</span>
        </el-button>
        <el-button @click="goBack">取消</el-button>
        <el-button v-if="isEdit" @click="openVersions">历史版本</el-button>
        <el-button @click="fullscreen = !fullscreen">
          <span v-if="!fullscreen">全屏写作</span>
          <span v-else>退出全屏</span>
        </el-button>
        <input ref="fileInput" type="file" accept=".md,.markdown,.txt,.text,.html,.htm,.docx,.pdf"
               style="display:none" @change="onFilePicked" />
      </el-form-item>
    </el-form>

    <!-- 版本历史抽屉：列出历史版本，可查看/恢复 -->
    <el-drawer v-model="versionsDrawer" title="历史版本" direction="rtl" size="460px">
      <div v-loading="loadingVersions">
        <div v-if="!versions.length" class="ver-empty">暂无历史版本（首次保存修改后才会生成）</div>
        <el-timeline v-else>
          <el-timeline-item
            v-for="v in versions"
            :key="v.id"
            :timestamp="(v.createdAt || '').replace('T', ' ').slice(0, 19)"
            placement="top"
          >
            <div class="ver-item">
              <div class="ver-meta">
                <span class="ver-editor">编辑者 #{{ v.editorId || '-' }}</span>
                <el-button size="small" text type="primary" @click="viewVersion(v)">查看</el-button>
                <el-button size="small" text type="warning" @click="restoreVersion(v)">恢复此版本</el-button>
              </div>
              <div class="ver-title">{{ v.title || '(无标题)' }}</div>
            </div>
          </el-timeline-item>
        </el-timeline>
      </div>

      <el-divider v-if="versionDetail">版本内容</el-divider>
      <div v-if="versionDetail" v-loading="loadingDetail" class="ver-detail">
        <div class="ver-detail-title">{{ versionDetail.title }}</div>
        <div class="ver-detail-body content" v-html="versionDetail.content || ''"></div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.postedit-loading { min-height: 320px; }
.parent-tip { margin-bottom: 14px; }
.edit { max-width: 960px; margin: 0 auto; color: #0f172a; }
.editor-extra { margin-bottom: 6px; }
.editor-extra :deep(.el-button) { color: var(--el-color-primary); }
.draft-tip { margin: 14px 0; }
.draft-tip :deep(.el-alert__content) { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.autosaved { color: #16a34a; font-size: 13px; margin: 10px 0 0; }
/* 自管全屏写作：整块面板固定全屏，操作按钮随面板一起、不再错位 */
.edit.writing-fullscreen {
  position: fixed; inset: 0; z-index: 3000; max-width: none; margin: 0;
  background: #fff; overflow: auto; padding: 18px 24px 24px;
}
.edit.writing-fullscreen :deep(.w-editor) { height: calc(100vh - 300px); }
.ver-empty { color: #94a3b8; font-size: 13px; padding: 12px 0; }
.ver-item { padding: 2px 0; }
.ver-meta { display: flex; align-items: center; gap: 8px; }
.ver-editor { font-size: 12px; color: #64748b; }
.ver-title { margin-top: 4px; font-weight: 600; color: #0f172a; }
.ver-detail { max-height: 50vh; overflow: auto; }
.ver-detail-title { font-weight: 700; margin-bottom: 8px; color: #111827; }
.ver-detail-body { font-size: 14px; line-height: 1.7; color: #334155; }

/* 暗色模式适配（页面正文色、全屏写作底色、自动保存提示、版本历史文字等硬编码浅色） */
html.dark .edit { color: var(--el-text-color-primary); }
html.dark .editor-extra :deep(.el-button) { color: var(--el-color-primary-dark-2); }
html.dark .autosaved { color: #4ade80; }
html.dark .edit.writing-fullscreen { background: var(--el-bg-color); color: var(--el-text-color-primary); }
html.dark .ver-empty { color: var(--el-text-color-secondary); }
html.dark .ver-editor { color: var(--el-text-color-secondary); }
html.dark .ver-title { color: var(--el-text-color-primary); }
html.dark .ver-detail-title { color: var(--el-text-color-primary); }
html.dark .ver-detail-body { color: var(--el-text-color-regular); }

/* wangEditor 内部 DOM 由 JS 生成、不带 scoped 属性，必须用 :deep() 命中；仅作用于本页编辑器 */
html.dark .edit :deep(.w-e-toolbar) { background-color: var(--el-bg-color-overlay) !important; border-color: var(--el-border-color) !important; }
html.dark .edit :deep(.w-e-toolbar .w-e-bar-item button) { color: var(--el-text-color-regular) !important; }
html.dark .edit :deep(.w-e-text-container) { background-color: var(--el-bg-color-overlay) !important; }
html.dark .edit :deep(.w-e-text-container .w-e-text) { color: var(--el-text-color-primary) !important; }

/* ===== 响应式（统一断点 1024 / 640，只写布局与尺寸） ===== */
@media (max-width: 1024px) {
  .edit { max-width: 100%; }
  .el-form { margin-top: 14px !important; }
  .editor-extra { display: flex; flex-wrap: wrap; gap: 6px; }
  /* wangEditor：工具栏允许换行，编辑区不许撑破容器 */
  .edit :deep(.w-e-toolbar) { flex-wrap: wrap; max-width: 100%; height: auto; }
  .edit :deep(.w-e-text-container) { max-width: 100%; }
}
@media (max-width: 640px) {
  .edit { padding: 0 2px; }
  .el-form { margin-top: 10px !important; }
  .editor-extra :deep(.el-button) { padding-left: 6px; padding-right: 6px; }
  .edit :deep(.el-form-item__content) { flex-wrap: wrap; gap: 8px; }
  .edit :deep(.el-form-item__content) > .el-button { margin-left: 0; flex: 1 1 auto; }
  .draft-tip { margin: 10px 0; }
  .draft-tip :deep(.el-alert__content) { gap: 8px; }
  .edit.writing-fullscreen { padding: 12px 14px 18px; }
  .edit.writing-fullscreen :deep(.w-editor) { height: calc(100vh - 260px); }
  .ver-detail { max-height: 44vh; }
}
</style>
