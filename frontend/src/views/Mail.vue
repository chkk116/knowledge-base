<template>
  <div class="mail">
    <!-- 左：账号与文件夹 -->
    <aside class="mail-nav">
      <div class="mn-head">
        <span class="mn-title">邮件</span>
        <el-tooltip content="绑定新邮箱" placement="bottom">
          <el-button text size="small" @click="openBind"><el-icon><Plus /></el-icon></el-button>
        </el-tooltip>
      </div>

      <div v-if="!accounts.length" class="mn-empty">
        <p>还没有绑定邮箱</p>
        <el-button type="primary" size="small" @click="openBind">绑定邮箱</el-button>
      </div>

      <div v-else class="mn-accounts">
        <div
          v-for="a in accounts" :key="a.id"
          class="mn-acc" :class="{ on: activeId === a.id }"
          @click="pickAccount(a.id)"
        >
          <span class="dot" :class="a.status === 'OK' ? 'ok' : 'err'" />
          <div class="mn-acc-main">
            <div class="mn-acc-mail">{{ a.email }}</div>
            <div class="mn-acc-sub">
              {{ providerName(a.provider) }}
              <template v-if="a.lastSyncAt"> · {{ fromNow(a.lastSyncAt) }}</template>
            </div>
          </div>
          <el-dropdown trigger="click" @command="(cmd) => onAccCmd(cmd, a)">
            <span class="mn-more" @click.stop><el-icon><MoreFilled /></el-icon></span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="sync" :disabled="syncing">立即同步</el-dropdown-item>
                <el-dropdown-item command="retest">重测连接</el-dropdown-item>
                <el-dropdown-item command="signature">签名</el-dropdown-item>
                <el-dropdown-item command="remove" divided>解绑</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>

      <div class="mn-folders">
        <div class="mn-folder" :class="{ on: folder === 'INBOX' && !unreadOnly }" @click="folder = 'INBOX'; unreadOnly = false; loadList()">
          <el-icon><Message /></el-icon><span>收件箱</span>
          <em v-if="total">{{ total }}</em>
        </div>
        <div class="mn-folder" :class="{ on: folder === 'INBOX' && unreadOnly }" @click="folder = 'INBOX'; unreadOnly = true; loadList()">
          <el-icon><Bell /></el-icon><span>未读</span>
        </div>
        <div class="mn-folder" :class="{ on: folder === 'SENT' }" @click="folder = 'SENT'; unreadOnly = false; loadList()">
          <el-icon><Promotion /></el-icon><span>已发送</span>
        </div>
        <div class="mn-folder" :class="{ on: folder === 'DRAFT' }" @click="folder = 'DRAFT'; unreadOnly = false; loadList()">
          <el-icon><EditPen /></el-icon><span>草稿箱</span>
        </div>
        <template v-if="imapFolders.length">
          <div class="mn-sep">服务器文件夹</div>
          <div v-for="f in imapFolders" :key="f"
               class="mn-folder" :class="{ on: folder === f }"
               @click="folder = f; unreadOnly = false; loadList()">
            <el-icon><Folder /></el-icon><span class="ellip">{{ f }}</span>
          </div>
        </template>
      </div>

      <div class="mn-foot">
        <span v-if="syncing" class="mn-sync">同步中…</span>
        <el-button text size="small" @click="syncActive">
          <el-icon><Refresh /></el-icon>刷新
        </el-button>
      </div>
    </aside>

    <!-- 中：邮件列表 -->
    <section class="mail-list">
      <div class="ml-head">
        <el-button type="primary" class="ml-compose-btn" @click="openCompose">
          <el-icon style="margin-right:5px"><EditPen /></el-icon>写信
        </el-button>
        <el-input v-model="keyword" class="ml-search" placeholder="搜索主题 / 发件人" clearable
                  @keyup.enter="loadList" @clear="loadList">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
      </div>
      <div class="ml-body">
        <div v-if="loading" class="ml-hint">加载中…</div>
        <el-empty v-else-if="!messages.length" :image-size="72"
                  :description="accounts.length ? '没有邮件（绑定后首次同步需要几秒）' : '先绑定一个邮箱'" />
        <template v-else>
          <div
            v-for="m in messages" :key="m.id"
            class="ml-item" :class="{ on: current && current.id === m.id, unread: m.unread, active: activeId && m.accountId === activeId }"
            @click="openMessage(m.id)"
          >
            <div class="ml-row1">
              <span v-if="m.unread" class="ml-unread-dot" />
              <span class="ml-av">{{ (m.fromName || m.fromAddr || '?').slice(0, 1).toUpperCase() }}</span>
              <span class="ml-from">{{ m.fromName || m.fromAddr || '未知发件人' }}</span>
              <span class="ml-time">{{ fmtTime(m.sentAt) }}</span>
            </div>
            <div class="ml-subject">
              <span v-if="m.hasAttach" class="clip"><el-icon><Paperclip /></el-icon></span>
              {{ m.subject || '（无主题）' }}
            </div>
            <div class="ml-snippet">{{ m.snippet }}</div>
          </div>
        </template>
      </div>
      <div v-if="total > messages.length" class="ml-more">
        <el-button text size="small" :loading="loadingMore" @click="loadMore">加载更多</el-button>
      </div>
    </section>

    <!-- 右：写作 / 阅读窗 -->
    <section class="mail-read">
      <template v-if="composing">
        <div class="mc-head">
          <span class="mc-title">{{ draft.inReplyTo ? (draft.subject.startsWith('Fwd:') ? '转发' : '回复') : '写信' }}</span>
          <el-button text size="small" @click="composing = false">取消</el-button>
        </div>
        <div class="mc-form">
          <div class="mc-row">
            <label>发件</label>
            <el-select v-model="draft.accountId" size="small" placeholder="选择邮箱" style="width:100%">
              <el-option v-for="a in accounts" :key="a.id" :label="a.email" :value="a.id" />
            </el-select>
          </div>
          <div class="mc-row">
            <label>收件人</label>
            <el-autocomplete
              v-model="draft.to" size="small" style="width:100%"
              :fetch-suggestions="queryContacts" placeholder="a@x.com，多个用逗号分隔"
              value-key="value" />
          </div>
          <div class="mc-row">
            <label>抄送</label>
            <el-input v-model="draft.cc" size="small" placeholder="可选" />
          </div>
          <div class="mc-row">
            <label>主题</label>
            <el-input v-model="draft.subject" size="small" placeholder="主题" />
          </div>
          <el-input v-model="draft.body" type="textarea" :rows="13" resize="none"
                    placeholder="正文…" class="mc-body" />
          <div class="mc-attach">
            <input ref="fileInput" type="file" multiple style="display:none" @change="onPickFiles" />
            <el-button text size="small" @click="fileInput && fileInput.click()">
              <el-icon style="margin-right:4px"><Paperclip /></el-icon>添加附件
            </el-button>
            <div v-for="(f, i) in draft.attachments" :key="i" class="mc-file">
              <span class="ellip">{{ f.name }}</span>
              <em>{{ fmtSize(f.size) }}</em>
              <span class="mc-x" @click="draft.attachments.splice(i, 1)">×</span>
            </div>
            <span v-if="uploading" class="mc-up">上传中…</span>
          </div>
          <div class="mc-foot">
            <span v-if="sendError" class="mc-err">{{ sendError }}</span>
            <el-button text size="small" :loading="savingDraft" @click="doSaveDraft">存草稿</el-button>
            <el-button type="primary" :loading="sending" @click="doSend">发送</el-button>
          </div>
        </div>
      </template>
      <div v-else-if="!current" class="mr-empty">
        <div class="mr-empty-ico"><el-icon :size="30"><Message /></el-icon></div>
        <div class="mr-empty-t">选择一封邮件查看</div>
        <div class="mr-empty-s">{{ accounts.length ? '或点击下方按钮撰写新邮件' : '先绑定邮箱即可同步收发邮件' }}</div>
        <el-button v-if="accounts.length" type="primary" size="small" round @click="openCompose">写邮件</el-button>
        <el-button v-else type="primary" size="small" round @click="openBind">绑定邮箱</el-button>
      </div>
      <template v-else>
        <header class="mr-head">
          <div class="mr-actions">
            <el-button text size="small" @click="reply(false)">回复</el-button>
            <el-button text size="small" @click="reply(true)">全部回复</el-button>
            <el-button text size="small" @click="forward">转发</el-button>
            <el-button text size="small" @click="toggleRead">{{ current.unread ? '标为已读' : '标为未读' }}</el-button>
            <el-button text size="small" type="danger" @click="removeCurrent">删除</el-button>
          </div>
          <h2>{{ current.subject || '（无主题）' }}</h2>
          <div class="mr-meta">
            <el-avatar :size="30" class="mr-avatar">{{ (current.fromName || current.fromAddr || '?').slice(0, 1) }}</el-avatar>
            <div class="mr-from">
              <div class="mr-from-name">{{ current.fromName || current.fromAddr }}</div>
              <div class="mr-from-sub">{{ current.fromAddr }} · {{ fmtFull(current.sentAt) }}</div>
            </div>
            <el-tag v-if="current.unread" size="small" type="warning" effect="plain">未读</el-tag>
          </div>
        </header>

        <div class="mr-attach" v-if="attachments.length">
          <div v-for="(f, i) in attachments" :key="i" class="mr-file">
            <el-icon><Document /></el-icon>
            <span class="fname">{{ f.name }}</span>
            <span class="fsize">{{ fmtSize(f.size) }}</span>
            <a v-if="safeMailHref(f.url)" :href="safeMailHref(f.url)" target="_blank" rel="noopener noreferrer" class="fopen">查看</a>
            <span v-else class="fnosave">未保存</span>
          </div>
        </div>

        <iframe
          v-if="current.htmlBody"
          class="mr-body mr-frame"
          sandbox="allow-popups allow-popups-to-escape-sandbox"
          referrerpolicy="no-referrer"
          :srcdoc="safeMailSrcdoc"
          title="邮件正文"
        />
        <pre class="mr-text" v-else>{{ current.textBody || '（无正文）' }}</pre>
      </template>
    </section>

    <!-- 绑定邮箱 -->
    <el-dialog v-model="bindOpen" title="绑定邮箱" width="520px">
      <div class="bind">
        <div class="bind-providers">
          <div
            v-for="p in providers" :key="p.id"
            class="bind-p" :class="{ on: form.provider === p.id }"
            @click="pickProvider(p)"
          >
            <span class="bp-name">{{ p.name }}</span>
            <span class="bp-type">{{ p.authType === 'OAUTH' ? 'OAuth 授权' : '授权码' }}</span>
          </div>
        </div>

        <template v-if="curProvider">
          <el-alert v-if="curProvider.authType === 'CODE'" type="info" :closable="false" class="bind-tip">
            需要先在邮箱网页版「设置 → 账户」里开启 IMAP 并生成<b>授权码</b>（不是登录密码）。
          </el-alert>
          <el-alert v-else type="info" :closable="false" class="bind-tip">
            点击下方按钮跳转 {{ curProvider.name }} 授权页，授权后自动回到本系统。
          </el-alert>

          <el-form label-width="86px" class="bind-form">
            <el-form-item label="邮箱地址">
              <el-input v-model="form.email" :placeholder="curProvider.emailHint" :disabled="curProvider.authType === 'OAUTH'" />
            </el-form-item>
            <el-form-item v-if="curProvider.authType === 'CODE'" label="授权码">
              <el-input v-model="form.code" type="password" show-password placeholder="邮箱设置里生成的授权码" />
            </el-form-item>
            <template v-if="form.provider === 'CUSTOM'">
              <el-form-item label="IMAP">
                <el-input v-model="form.imapHost" placeholder="imap.example.com" />
              </el-form-item>
              <el-form-item label="SMTP">
                <el-input v-model="form.smtpHost" placeholder="smtp.example.com" />
              </el-form-item>
            </template>
          </el-form>

          <div v-if="bindError" class="bind-err">{{ bindError }}</div>
        </template>
      </div>
      <template #footer>
        <el-button @click="bindOpen = false">取消</el-button>
        <el-button
          v-if="curProvider && curProvider.authType === 'OAUTH'"
          type="primary" :loading="oauthStarting" @click="doOauth"
        >去授权</el-button>
        <el-button
          v-else
          type="primary" :loading="binding" :disabled="!form.email || !form.code" @click="doBind"
        >绑定并同步</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, MoreFilled, Message, Bell, Search, Refresh, Paperclip, Document, EditPen, Promotion, Folder } from '@element-plus/icons-vue'
import { fromNow, toDate } from '../utils/time'
import { resolveUrl } from '../utils/runtimeBase'
import {
  mailProviders, listMailAccounts, bindMailByCode, startMailOauth,
  retestMailAccount, removeMailAccount, syncMailAccount,
  listMailMessages, getMailMessage, sendMail, markMailRead, deleteMail,
  saveMailDraft, listMailContacts, saveMailSignature, listMailFolders
} from '../api/mail'
import { uploadManagedFile } from '../api/file'

const providers = ref([])
const accounts = ref([])
const activeId = ref(null)
const unreadOnly = ref(false)
const keyword = ref('')
const messages = ref([])
const total = ref(0)
const page = ref(0)
const loading = ref(false)
const loadingMore = ref(false)
const syncing = ref(false)
const current = ref(null)
const folder = ref('INBOX')
const composing = ref(false)
const sending = ref(false)
const sendError = ref('')
const draft = ref({ id: null, accountId: null, to: '', cc: '', subject: '', body: '', inReplyTo: '', references: '', attachments: [] })
const imapFolders = ref([])
const uploading = ref(false)
const savingDraft = ref(false)
const fileInput = ref(null)

const bindOpen = ref(false)
const binding = ref(false)
const oauthStarting = ref(false)
const bindError = ref('')
const form = ref({ provider: 'QQ', email: '', code: '', imapHost: '', smtpHost: '' })
const curProvider = computed(() => providers.value.find((p) => p.id === form.value.provider) || null)

const providerName = (id) => (providers.value.find((p) => p.id === id) || {}).name || id

const attachments = computed(() => {
  if (!current.value || !current.value.attachments) return []
  try { return JSON.parse(current.value.attachments) || [] } catch { return [] }
})

function safeMailHref(raw) {
  const u = String(raw || '').trim()
  if (!u || u.includes('\\')) return ''
  if (/^https?:\/\//i.test(u) || /^mailto:/i.test(u)) return u
  if (u.startsWith('/') && !u.startsWith('//')) return u
  return ''
}

/** 邮件 HTML 采用 DOMParser 白名单净化 + 零权限 sandbox iframe 隔离（杜绝脚本与凭证窃取） */
const safeMailSrcdoc = computed(() => {
  const raw = String(current.value?.htmlBody || '')
  if (!raw) return ''
  const doc = new DOMParser().parseFromString(raw, 'text/html')
  doc.querySelectorAll('script,iframe,frame,object,embed,applet,form,input,button,select,textarea,meta,link,base,svg,math,noscript').forEach(el => el.remove())
  const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_ELEMENT)
  let el = walker.nextNode()
  while (el) {
    for (const attr of Array.from(el.attributes)) {
      const k = attr.name.toLowerCase()
      const v = String(attr.value || '').trim()
      if (k.startsWith('on') || k === 'srcdoc' || k === 'formaction' || k === 'action' || k === 'xlink:href') {
        el.removeAttribute(attr.name)
        continue
      }
      if (k === 'href') {
        const clean = safeMailHref(v)
        if (!clean) el.removeAttribute(attr.name)
        else el.setAttribute('href', clean)
      } else if (k === 'src' || k === 'poster') {
        const okSrc = /^https?:\/\//i.test(v)
          || (v.startsWith('/') && !v.startsWith('//') && !v.includes('\\'))
          || /^data:image\/(png|jpe?g|gif|webp|bmp);base64,/i.test(v)
        if (!okSrc) el.removeAttribute(attr.name)
      }
    }
    if (el.tagName === 'A' && el.hasAttribute('href')) {
      el.setAttribute('target', '_blank')
      el.setAttribute('rel', 'noopener noreferrer')
    }
    el = walker.nextNode()
  }
  const style = 'body{margin:0;padding:16px 22px 28px;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","Microsoft YaHei",sans-serif;font-size:13.5px;line-height:1.8;color:#334155;background:#fff;word-break:break-word;}img{max-width:100%;height:auto;}table{border-collapse:collapse;max-width:100%;}td,th{border:1px solid #e5e7eb;padding:4px 8px;}a{color:#2563eb;}'
  return `<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8"><style>${style}</style></head><body>${doc.body.innerHTML}</body></html>`
})

function fmtTime(t) {
  if (!t) return ''
  const d = toDate(t)
  const now = new Date()
  const sameDay = d.toDateString() === now.toDateString()
  if (sameDay) return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  if (d.getFullYear() === now.getFullYear()) return `${d.getMonth() + 1}月${d.getDate()}日`
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function fmtFull(t) {
  if (!t) return ''
  const d = toDate(t)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

function fmtSize(n) {
  if (!n) return ''
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(0) + ' KB'
  return (n / 1024 / 1024).toFixed(1) + ' MB'
}

async function loadProviders() {
  try { providers.value = (await mailProviders()).data || [] } catch { providers.value = [] }
}

async function loadAccounts() {
  try { accounts.value = (await listMailAccounts()).data || [] } catch { accounts.value = [] }
  if (!activeId.value && accounts.value.length) activeId.value = null
}

async function loadList(more = false) {
  if (more) loadingMore.value = true
  else { loading.value = true; page.value = 0 }
  try {
    const params = { page: page.value, size: 30, folder: folder.value }
    if (activeId.value) params.accountId = activeId.value
    if (keyword.value.trim()) params.q = keyword.value.trim()
    const { data } = await listMailMessages(params)
    const items = data.items || []
    messages.value = more ? [...messages.value, ...items] : items
    total.value = data.total || 0
  } catch (e) {
    if (!more) messages.value = []
  } finally {
    loading.value = false
    loadingMore.value = false
  }
  // 未读过滤是前端过滤（后端按账号/关键词即可，保持接口简单）
  if (unreadOnly.value) messages.value = messages.value.filter((m) => m.unread)
}

function loadMore() {
  page.value += 1
  loadList(true)
}

function pickAccount(id) {
  activeId.value = activeId.value === id ? null : id
  loadList()
}

async function openMessage(id) {
  try {
    const m = (await getMailMessage(id)).data
    if (folder.value === 'DRAFT') {
      // 草稿点开继续编辑，不进入阅读态
      sendError.value = ''
      let atts = []
      try { atts = m.attachments ? JSON.parse(m.attachments) : [] } catch { atts = [] }
      draft.value = {
        id: m.id, accountId: m.accountId, to: m.toAddrs || '', cc: '',
        subject: m.subject || '', body: m.textBody || '', inReplyTo: '', references: '',
        attachments: atts || [],
      }
      composing.value = true
      return
    }
    current.value = m
    if (current.value.unread) {
      // 本地标记已读即可（不回写 IMAP，不动用户的邮箱状态）
      markMailRead(id, true).catch(() => {})
      current.value.unread = false
      const row = messages.value.find((m) => m.id === id)
      if (row) row.unread = false
    }
  } catch (e) {
    ElMessage.error('读取邮件失败')
  }
}

// ---------- 写信 / 回复 / 转发 / 删除 ----------
function defaultAccountId() {
  return activeId.value || accounts.value[0]?.id || null
}

function openCompose() {
  sendError.value = ''
  draft.value = {
    id: null, accountId: defaultAccountId(), to: '', cc: '', subject: '', body: '',
    inReplyTo: '', references: '', attachments: [],
  }
  appendSignature()
  composing.value = true
}

/** 选中的发件账户有签名时，写信/回复正文末尾补上（已有就不重复加） */
function appendSignature() {
  const acc = accounts.value.find((a) => a.id === draft.value.accountId)
  const sig = acc && acc.signature ? acc.signature : ''
  if (!sig) return
  if (draft.value.body.includes(sig)) return
  draft.value.body = (draft.value.body ? draft.value.body.replace(/\n+$/, '') + '\n\n' : '') + sig
}

/** 收件人补全：从历史发件人里取 */
async function queryContacts(q, cb) {
  const kw = String(q || '').split(/[,;，；]/).pop().trim()
  if (!kw) { cb([]); return }
  try {
    const { data } = await listMailContacts(kw)
    cb((data || []).slice(0, 8).map((v) => ({ value: v })))
  } catch { cb([]) }
}

async function onPickFiles(e) {
  const files = Array.from(e.target.files || [])
  e.target.value = ''
  if (!files.length) return
  uploading.value = true
  try {
    for (const f of files) {
      if (f.size > 50 * 1024 * 1024) { ElMessage.warning(f.name + ' 超过 50MB，已跳过'); continue }
      const { data } = await uploadManagedFile(f)
      draft.value.attachments.push({ name: data.name || f.name, size: data.size || f.size, url: data.url })
    }
  } catch (err) {
    ElMessage.error(err?.response?.data?.error || '附件上传失败')
  } finally {
    uploading.value = false
  }
}

async function doSaveDraft() {
  if (!draft.value.accountId) { sendError.value = '请选择发件邮箱'; return }
  savingDraft.value = true
  sendError.value = ''
  try {
    const { data } = await saveMailDraft({
      id: draft.value.id || undefined,
      accountId: draft.value.accountId,
      to: draft.value.to,
      subject: draft.value.subject,
      body: draft.value.body,
      attachments: draft.value.attachments || [],
    })
    draft.value.id = data.id
    ElMessage.success('已存草稿')
    if (folder.value === 'DRAFT') await loadList()
  } catch (e) {
    sendError.value = e?.response?.data?.error || '保存草稿失败'
  } finally {
    savingDraft.value = false
  }
}

/** 切账户后把签名补上（只在写作面板里） */
watch(() => draft.value.accountId, () => { if (composing.value) appendSignature() })

/** 选账户/切文件夹时加载服务器文件夹列表 */
watch(activeId, async (id) => {
  imapFolders.value = []
  if (!id) return
  try { imapFolders.value = ((await listMailFolders(id)).data || []).filter((f) => f !== 'INBOX') } catch { imapFolders.value = [] }
}, { immediate: true })

function reply(all) {
  const m = current.value
  if (!m) return
  const to = all
    ? [m.fromAddr, m.toAddrs].filter(Boolean).join(', ')
    : (m.fromAddr || '')
  sendError.value = ''
  draft.value = {
    accountId: accounts.value.find((a) => a.id === m.accountId)?.id || defaultAccountId(),
    to,
    cc: '',
    subject: /^re:/i.test(m.subject || '') ? m.subject : 'Re: ' + (m.subject || ''),
    body: '\n\n-------- 原邮件 --------\n' + (m.textBody || '').slice(0, 4000),
    inReplyTo: m.messageId || '',
    references: m.messageId || '',
  }
  composing.value = true
}

function forward() {
  const m = current.value
  if (!m) return
  sendError.value = ''
  draft.value = {
    accountId: accounts.value.find((a) => a.id === m.accountId)?.id || defaultAccountId(),
    to: '',
    cc: '',
    subject: /^fwd:/i.test(m.subject || '') ? m.subject : 'Fwd: ' + (m.subject || ''),
    body: '\n\n-------- 转发邮件 --------\n发件人：' + (m.fromAddr || '') +
      '\n时间：' + fmtFull(m.sentAt) + '\n\n' + (m.textBody || '').slice(0, 4000),
    inReplyTo: '',
    references: m.messageId || '',
  }
  composing.value = true
}

async function doSend() {
  if (!draft.value.accountId) { sendError.value = '请选择发信邮箱'; return }
  if (!draft.value.to.trim()) { sendError.value = '请填写收件人'; return }
  sending.value = true
  sendError.value = ''
  try {
    const payload = {
      accountId: draft.value.accountId,
      to: draft.value.to.split(/[,;，；]/).map((x) => x.trim()).filter(Boolean),
      cc: draft.value.cc.split(/[,;，；]/).map((x) => x.trim()).filter(Boolean),
      subject: draft.value.subject,
      body: draft.value.body,
    }
    if (draft.value.inReplyTo) payload.inReplyTo = draft.value.inReplyTo
    if (draft.value.references) payload.references = draft.value.references
    await sendMail(payload)
    if (draft.value.id) { try { await deleteMail(draft.value.id, false) } catch { /* 草稿清不掉不阻塞 */ } }
    composing.value = false
    ElMessage.success('已发送')
    folder.value = 'SENT'
    await loadList()
  } catch (e) {
    sendError.value = e?.response?.data?.error || e.message || '发送失败'
  } finally {
    sending.value = false
  }
}

async function toggleRead() {
  if (!current.value) return
  const next = !current.value.unread
  try {
    await markMailRead(current.value.id, !next)
    current.value.unread = next
    const row = messages.value.find((m) => m.id === current.value.id)
    if (row) row.unread = next
  } catch (e) {
    ElMessage.error('操作失败')
  }
}

async function removeCurrent() {
  if (!current.value) return
  try {
    await ElMessageBox.confirm('删除后会同时在邮箱服务器上删除该邮件，不可恢复。确定删除？', '删除邮件', { type: 'warning' })
  } catch { return }
  try {
    await deleteMail(current.value.id)
    messages.value = messages.value.filter((m) => m.id !== current.value.id)
    current.value = null
    ElMessage.success('已删除')
  } catch (e) {
    ElMessage.error('删除失败')
  }
}

async function syncActive() {
  if (!accounts.value.length) { ElMessage.info('先绑定一个邮箱'); return }
  syncing.value = true
  try {
    let added = 0
    for (const a of accounts.value) {
      try { const { data } = await syncMailAccount(a.id); added += data.added || 0 } catch (e) { /* 单个失败不影响其它 */ }
    }
    await loadAccounts()
    await loadList()
    ElMessage.success(added > 0 ? `已同步 ${added} 封新邮件` : '已是最新')
  } finally {
    syncing.value = false
  }
}

async function onAccCmd(cmd, a) {
  if (cmd === 'sync') {
    syncing.value = true
    try {
      const { data } = await syncMailAccount(a.id)
      await loadAccounts(); await loadList()
      ElMessage.success(data.added > 0 ? `已同步 ${data.added} 封` : '已是最新')
    } catch (e) { ElMessage.error('同步失败') } finally { syncing.value = false }
  } else if (cmd === 'retest') {
    try {
      const { data } = await retestMailAccount(a.id)
      ElMessage[data.status === 'OK' ? 'success' : 'error'](data.status === 'OK' ? '连接正常' : (data.lastError || '连接失败'))
      await loadAccounts()
    } catch (e) { ElMessage.error('重测失败') }
  } else if (cmd === 'signature') {
    try {
      const { value } = await ElMessageBox.prompt('写信时自动追加在正文末尾', '账户签名', {
        inputType: 'textarea',
        inputValue: a.signature || '',
        inputPlaceholder: '例如：北寻·浅光 / 内网运维',
      })
      await saveMailSignature(a.id, value || '')
      await loadAccounts()
      ElMessage.success('签名已保存')
    } catch { /* 取消 */ }
  } else if (cmd === 'remove') {
    try {
      await ElMessageBox.confirm(`解绑 ${a.email}？已同步的邮件会一并删除。`, '解绑邮箱', { type: 'warning' })
      await removeMailAccount(a.id)
      await loadAccounts()
      if (!accounts.value.length) { messages.value = []; current.value = null }
      loadList()
    } catch (e) { /* 取消 */ }
  }
}

function openBind() {
  bindError.value = ''
  form.value = { provider: 'QQ', email: '', code: '', imapHost: '', smtpHost: '' }
  bindOpen.value = true
}

function pickProvider(p) {
  form.value.provider = p.id
  form.value.email = ''
  form.value.code = ''
  form.value.imapHost = p.imapHost || ''
  form.value.smtpHost = p.smtpHost || ''
  bindError.value = ''
}

async function doBind() {
  binding.value = true
  bindError.value = ''
  try {
    const payload = {
      provider: form.value.provider,
      email: form.value.email.trim(),
      code: form.value.code.trim(),
    }
    if (form.value.provider === 'CUSTOM') {
      payload.imapHost = form.value.imapHost.trim()
      payload.smtpHost = form.value.smtpHost.trim()
    }
    const { data } = await bindMailByCode(payload)
    bindOpen.value = false
    ElMessage.success(`已绑定 ${data.email}，正在同步…`)
    await loadAccounts()
    await loadList()
  } catch (e) {
    bindError.value = e?.response?.data?.error || e.message || '绑定失败'
  } finally {
    binding.value = false
  }
}

async function doOauth() {
  oauthStarting.value = true
  try {
    const { data } = await startMailOauth(form.value.provider)
    const u = String(data?.url || '').trim()
    if (!/^https:\/\//i.test(u)) throw new Error('授权地址无效')
    window.open(u, 'kb-mail-oauth', 'width=560,height=680')
  } catch (e) {
    bindError.value = e?.response?.data?.error || e.message || '无法发起授权'
  } finally {
    oauthStarting.value = false
  }
}

function onOauthMsg(ev) {
  if (ev.origin !== window.location.origin) return
  const d = ev?.data
  if (!d || d.type !== 'kb-mail-oauth') return
  bindOpen.value = false
  if (d.ok) {
    ElMessage.success('邮箱已绑定，正在同步…')
    loadAccounts().then(() => loadList())
  } else {
    ElMessage.error('授权未完成')
  }
}

onMounted(async () => {
  window.addEventListener('message', onOauthMsg)
  // 服务商预设与已绑邮箱列表互不依赖：并发拉取，少等 1 个 RTT
  await Promise.all([loadProviders(), loadAccounts()])
  await loadList()
})

onBeforeUnmount(() => window.removeEventListener('message', onOauthMsg))
</script>

<style scoped>
.mail { display: flex; width: 100%; box-sizing: border-box; height: calc(100vh - 152px); min-height: 520px; background: #fff; border: 1px solid #ebeef5; border-radius: 12px; overflow: hidden; }
.mail-nav { width: 236px; flex: none; border-right: 1px solid #eef0f3; display: flex; flex-direction: column; background: #fafbfc; }
.mn-head { display: flex; align-items: center; justify-content: space-between; padding: 12px 14px 8px; }
.mn-title { font-size: 15px; font-weight: 600; color: #1e293b; }
.mn-empty { padding: 20px 16px; text-align: center; color: #94a3b8; font-size: 12.5px; }
.mn-empty p { margin: 0 0 10px; }
.mn-accounts { overflow: auto; }
.mn-acc { display: flex; align-items: center; gap: 8px; padding: 9px 12px; cursor: pointer; border-left: 3px solid transparent; }
.mn-acc:hover { background: #f1f5f9; }
.mn-acc.on { background: var(--el-color-primary-light-9); border-left-color: var(--el-color-primary); }
.dot { width: 7px; height: 7px; border-radius: 50%; flex: none; }
.dot.ok { background: #16a34a; }
.dot.err { background: #dc2626; }
.mn-acc-main { min-width: 0; flex: 1; }
.mn-acc-mail { font-size: 12.5px; color: #1e293b; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.mn-acc-sub { font-size: 11px; color: #94a3b8; }
.mn-more { color: #94a3b8; cursor: pointer; }
.mn-folders { padding: 10px 8px; border-top: 1px solid #eef0f3; }
.mn-folder { display: flex; align-items: center; gap: 8px; padding: 7px 8px; border-radius: 7px; font-size: 12.5px; color: #475569; cursor: pointer; }
.mn-folder:hover { background: #f1f5f9; }
.mn-folder.on { background: var(--el-color-primary-light-9); color: var(--el-color-primary); font-weight: 500; }
.mn-folder em { margin-left: auto; font-style: normal; font-size: 11px; color: #94a3b8; }
.mn-foot { margin-top: auto; padding: 8px 12px; border-top: 1px solid #eef0f3; display: flex; align-items: center; justify-content: space-between; }
.mn-sync { font-size: 11px; color: var(--el-color-primary); }

.mail-list { width: 332px; flex: none; border-right: 1px solid #eef0f3; display: flex; flex-direction: column; background: #fff; }
.ml-head { padding: 12px; display: flex; flex-direction: column; gap: 8px; border-bottom: 1px solid #f2f4f7; box-sizing: border-box; }
.ml-compose-btn { width: 100%; height: 34px; border-radius: 9px; font-weight: 500; }
.ml-search { width: 100%; }
.ml-search :deep(.el-input__wrapper) { border-radius: 9px; background: #f8fafc; box-shadow: 0 0 0 1px #e5e7eb inset; padding: 1px 10px; }
.ml-search :deep(.el-input__wrapper.is-focus) { background: #fff; box-shadow: 0 0 0 1.5px var(--el-color-primary) inset; }
.ml-search :deep(.el-input__inner) { height: 30px; font-size: 12.5px; }
.ml-body { flex: 1; overflow: auto; }
.ml-hint { padding: 24px; text-align: center; color: #94a3b8; font-size: 12.5px; }
.ml-item { position: relative; padding: 11px 14px; border-bottom: 1px solid #f4f6f8; cursor: pointer; transition: background .12s; }
.ml-item:hover { background: #f8fafc; }
.ml-item.on { background: linear-gradient(90deg, rgba(var(--el-color-primary-rgb, 79, 70, 229), .09), rgba(var(--el-color-primary-rgb, 79, 70, 229), .02)); }
.ml-item.on::before { content: ''; position: absolute; left: 0; top: 8px; bottom: 8px; width: 3px; border-radius: 0 3px 3px 0; background: var(--el-color-primary); }
.ml-item.unread .ml-from { font-weight: 600; color: #0f172a; }
.ml-item.unread .ml-subject { font-weight: 600; color: #0f172a; }
.ml-row1 { display: flex; align-items: center; gap: 6px; }
.ml-unread-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--el-color-primary); flex: none; }
.ml-av { width: 22px; height: 22px; border-radius: 50%; flex: none; background: rgba(var(--el-color-primary-rgb, 79, 70, 229), .12); color: var(--el-color-primary); font-size: 11px; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; }
.ml-from { font-size: 12.5px; color: #475569; flex: 1; min-width: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ml-time { font-size: 11px; color: #94a3b8; flex: none; }
.ml-subject { margin-top: 4px; font-size: 13px; color: #1e293b; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.clip { color: #64748b; margin-right: 4px; font-size: 11px; }
.ml-snippet { margin-top: 2px; font-size: 11.5px; color: #94a3b8; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ml-more { padding: 6px; text-align: center; border-top: 1px solid #f1f5f9; }

.mail-read { flex: 1; min-width: 0; display: flex; flex-direction: column; }
.mr-empty { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 8px; background: #f8f9fc; text-align: center; }
.mr-empty-ico { width: 60px; height: 60px; border-radius: 18px; background: linear-gradient(135deg, rgba(var(--el-color-primary-rgb, 79, 70, 229), .12), rgba(var(--el-color-primary-rgb, 79, 70, 229), .04)); color: var(--el-color-primary); display: grid; place-items: center; margin-bottom: 4px; }
.mr-empty-t { font-size: 14.5px; font-weight: 600; color: #334155; }
.mr-empty-s { font-size: 12.5px; color: #94a3b8; margin-bottom: 4px; }
.mr-head { padding: 18px 22px 10px; border-bottom: 1px solid #f1f5f9; }
.mr-head h2 { margin: 0 0 10px; font-size: 17px; color: #0f172a; line-height: 1.45; }
.mr-meta { display: flex; align-items: center; gap: 10px; }
.mr-avatar { background: var(--el-color-primary); color: #fff; font-size: 13px; }
.mr-from-name { font-size: 12.5px; color: #1e293b; }
.mr-from-sub { font-size: 11px; color: #94a3b8; }
.mr-attach { padding: 10px 22px; display: flex; flex-wrap: wrap; gap: 8px; border-bottom: 1px solid #f1f5f9; }
.mr-file { display: flex; align-items: center; gap: 6px; padding: 5px 9px; border: 1px solid #e5e7eb; border-radius: 7px; font-size: 11.5px; color: #475569; }
.fsize { color: #94a3b8; }
.fopen { color: var(--el-color-primary); text-decoration: none; }
.fnosave { color: #cbd5e1; }
.mr-body { flex: 1; overflow: auto; padding: 16px 22px 28px; font-size: 13.5px; line-height: 1.8; color: #334155; }
.mr-frame { width: 100%; border: 0; padding: 0; background: #fff; min-height: 240px; }
.mr-body :deep(img) { max-width: 100%; }
.mr-body :deep(table) { border-collapse: collapse; }
.mr-body :deep(td), .mr-body :deep(th) { border: 1px solid #e5e7eb; padding: 4px 8px; }
.mr-text { flex: 1; overflow: auto; margin: 0; padding: 16px 22px 28px; font-family: inherit; font-size: 13.5px; line-height: 1.8; color: #334155; white-space: pre-wrap; word-break: break-word; }

.mn-sep { padding: 8px 10px 4px; font-size: 10.5px; color: #b0b8c4; }
.ellip { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.mc-attach { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.mc-file { display: flex; align-items: center; gap: 5px; padding: 3px 8px; border: 1px solid #e5e7eb; border-radius: 6px; font-size: 11.5px; color: #475569; max-width: 220px; }
.mc-file em { font-style: normal; color: #94a3b8; font-size: 10.5px; }
.mc-x { cursor: pointer; color: #94a3b8; }
.mc-up { font-size: 11px; color: var(--el-color-primary); }
.mc-head { display: flex; align-items: center; justify-content: space-between; padding: 12px 20px; border-bottom: 1px solid #f1f5f9; }
.mc-title { font-size: 14px; font-weight: 600; color: #0f172a; }
.mc-form { flex: 1; overflow: auto; padding: 14px 20px 20px; display: flex; flex-direction: column; gap: 10px; }
.mc-row { display: flex; align-items: center; gap: 8px; }
.mc-row label { width: 48px; flex: none; font-size: 12px; color: #94a3b8; }
.mc-body :deep(.el-textarea__inner) { font-size: 13.5px; line-height: 1.8; }
.mc-foot { display: flex; align-items: center; justify-content: flex-end; gap: 10px; }
.mc-err { color: #dc2626; font-size: 12px; }
.mr-actions { display: flex; gap: 2px; margin-bottom: 6px; flex-wrap: wrap; }

.bind-providers { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 12px; }
.bind-p { padding: 7px 11px; border: 1px solid #e5e7eb; border-radius: 8px; cursor: pointer; display: flex; flex-direction: column; min-width: 118px; }
.bind-p:hover { border-color: var(--el-color-primary-light-5); }
.bind-p.on { border-color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
.bp-name { font-size: 12.5px; color: #1e293b; }
.bp-type { font-size: 10.5px; color: #94a3b8; }
.bind-tip { margin-bottom: 12px; }
.bind-err { color: #dc2626; font-size: 12px; margin-top: 6px; }

/* ===== 暗色模式 =====
   这套样式原本全写死浅色，夜间模式下只有顶栏变黑、三栏仍是白底，夜里刺眼。
   底色与文字统一走 Element Plus 的暗色变量，跟着主题走，不另造一套色板。 */
html.dark .mail { background: var(--el-bg-color); border-color: var(--el-border-color-light); }

html.dark .mail-nav,
html.dark .mail-list { background: var(--el-bg-color-page); border-right-color: var(--el-border-color-light); }
html.dark .ml-head { border-bottom-color: var(--el-border-color-lighter); }
html.dark .ml-search :deep(.el-input__wrapper) { background: #23232e; box-shadow: 0 0 0 1px #2e3040 inset; }
html.dark .ml-search :deep(.el-input__wrapper.is-focus) { background: #23232e; box-shadow: 0 0 0 1.5px var(--el-color-primary) inset; }
html.dark .mr-empty { background: #13131a; }
html.dark .mr-empty-t { color: #d7dae2; }
html.dark .mr-empty-s { color: #7b8190; }

html.dark .mn-acc:hover,
html.dark .mn-folder:hover,
html.dark .ml-item:hover { background: var(--el-fill-color-light); }

html.dark .mn-acc.on,
html.dark .mn-folder.on,
html.dark .ml-item.on { background: var(--el-color-primary-light-8); }
html.dark .mn-folder.on { color: var(--el-color-primary-dark-2); }
html.dark .mn-acc.on { border-left-color: var(--el-color-primary); }

html.dark .mn-title,
html.dark .mn-acc-mail,
html.dark .ml-subject,
html.dark .mr-from-name,
html.dark .mc-title,
html.dark .mr-head h2 { color: var(--el-text-color-primary); }

html.dark .ml-item.unread .ml-from,   /* 基础规则权重更高（.ml-item.unread .ml-from），这里要单独盖 */
html.dark .mn-folder,
html.dark .ml-from,
html.dark .clip,
html.dark .mr-file,
html.dark .mc-file,
html.dark .bp-name { color: var(--el-text-color-regular); }

html.dark .mn-empty,
html.dark .mn-acc-sub,
html.dark .mn-more,
html.dark .mn-folder em,
html.dark .mn-sep,
html.dark .ml-hint,
html.dark .ml-time,
html.dark .ml-snippet,
html.dark .mr-empty,
html.dark .mr-from-sub,
html.dark .fsize,
html.dark .mc-file em,
html.dark .mc-x,
html.dark .mc-row label,
html.dark .bp-type { color: var(--el-text-color-secondary); }

html.dark .mn-foot,
html.dark .mn-folders,
html.dark .mn-sep,
html.dark .ml-item,
html.dark .ml-more,
html.dark .mr-head,
html.dark .mr-attach,
html.dark .mc-head { border-color: var(--el-border-color-lighter); }

html.dark .mr-file,
html.dark .mc-file,
html.dark .bind-p { border-color: var(--el-border-color); }
html.dark .bind-p:hover { border-color: var(--el-color-primary); }
html.dark .bind-p.on { border-color: var(--el-color-primary); background: var(--el-color-primary-light-8); }

html.dark .fopen,
html.dark .mn-sync,
html.dark .mc-up { color: var(--el-color-primary-dark-2); }
html.dark .fnosave { color: var(--el-text-color-disabled); }
html.dark .mr-empty-ico { color: var(--el-text-color-disabled); }

/* 邮件正文保持白纸：来信 HTML 多半自带浅色底和深色字，
   整块刷黑会让没写颜色的邮件变成黑底黑字。这里只在外面套一层深色留白。 */
html.dark .mr-body,
html.dark .mr-text {
  background: #fff;
  color: #334155;
  /* 滚动条跟随 color-scheme 走：不锁成 light 的话白底卡片上会挂一条深色滚动条 */
  color-scheme: light;
  border-radius: 8px;
  margin: 14px 18px 20px;
  padding: 16px 18px;
}
html.dark .mr-body :deep(td),
html.dark .mr-body :deep(th) { border-color: #e5e7eb; }

@media (max-width: 1024px) {
  .mail-nav { width: 190px; }
  .mail-list { width: 280px; }
}
@media (max-width: 640px) {
  .mail { flex-direction: column; }
  .mail-nav, .mail-list { width: 100%; border-right: none; border-bottom: 1px solid #eef0f3; }
  .mail-nav { max-height: 190px; }
  .mail-list { max-height: 46vh; }
  .mail-read { flex: 1; }
}

/* 窄屏下三栏竖排，下边框也要跟着暗色走 */
@media (max-width: 640px) {
  html.dark .mail-nav,
  html.dark .mail-list { border-bottom-color: var(--el-border-color-light); }
}
</style>
