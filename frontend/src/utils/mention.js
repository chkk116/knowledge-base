/**
 * 评论区 @提及 候选与输入联想纯函数（与后端 NotificationService.notifyMention 口径对齐）：
 *  - 后端按 `@([\w\u4e00-\u9fa5]+)` 匹配登录用户名（findByUsername），且跳过邮箱地址中的 `@`；
 *  - 本模块构造去重候选人（作者优先 + 评论参与者，排除本人），并在输入 `@` 时识别联想词。
 */

const EMAIL_LOCAL_RE = /[A-Za-z0-9._%+-]/
const TRAILING_MENTION_RE = /@([\w\u4e00-\u9fa5]{0,24})$/

/**
 * 汇总评论区可 @ 提及的候选用户（作者优先 + 评论区去重参与者，排除当前登录用户）。
 * @param {object} opts
 * @param {{ username?: string, displayName?: string, avatar?: string } | null} [opts.author]
 * @param {Array<object>} [opts.comments]
 * @param {string} [opts.excludeUsername]
 */
export function buildMentionCandidates({ author = null, comments = [], excludeUsername = '' } = {}) {
  const skip = String(excludeUsername || '').trim()
  const seen = new Set()
  const list = []

  const add = (raw, tag = '') => {
    if (!raw) return
    const username = String(raw.username || '').trim()
    if (!username || username === skip || seen.has(username)) return
    seen.add(username)
    const displayName = String(raw.displayName || '').trim()
    list.push({
      username,
      displayName: displayName && displayName !== username ? displayName : '',
      avatar: raw.avatar || '',
      tag,
    })
  }

  if (author) add(author, '作者')
  for (const c of (comments || [])) {
    add({ username: c.username || c.userName, displayName: c.displayName, avatar: c.avatar })
  }
  return list
}

/**
 * 从光标前文本中提取正在输入的 `@关键词`；若 `@` 紧跟在邮箱本地字符后（如 foo@bar）返回 null。
 * @param {string} textBeforeCaret
 * @returns {{ query: string, start: number } | null}
 */
export function extractMentionQuery(textBeforeCaret) {
  const s = String(textBeforeCaret || '')
  const m = TRAILING_MENTION_RE.exec(s)
  if (!m) return null
  const at = m.index
  if (at > 0 && EMAIL_LOCAL_RE.test(s[at - 1])) return null
  return { query: m[1], start: at }
}

/** 按关键词（匹配用户名或昵称，不区分大小写）筛选候选人 */
export function filterMentionCandidates(candidates, query = '') {
  const q = String(query || '').trim().toLowerCase()
  if (!q) return candidates || []
  return (candidates || []).filter((c) =>
    c.username.toLowerCase().includes(q) || (c.displayName && c.displayName.toLowerCase().includes(q))
  )
}

/**
 * 将纯文本末尾正在输入的 `@关键词` 替换为 `@username `；若末尾无正在输入的 `@`，则安全追加。
 */
export function replaceTrailingMention(text, username) {
  const s = String(text || '')
  const u = String(username || '').trim()
  if (!u) return s
  const hit = extractMentionQuery(s)
  if (hit) {
    return s.slice(0, hit.start) + '@' + u + ' '
  }
  const needSpace = s.length > 0 && EMAIL_LOCAL_RE.test(s[s.length - 1])
  return s + (needSpace ? ' ' : '') + '@' + u + ' '
}

/**
 * 读取 contenteditable 输入框内当前光标前的 `@关键词`（不跨元素，不破坏已插入的表情图）。
 * 返回 `{ query, start, node, offset }` 或 null。
 */
export function readCaretMention(el) {
  if (!el || typeof window === 'undefined') return null
  const sel = window.getSelection()
  if (!sel || !sel.rangeCount) return null
  const range = sel.getRangeAt(0)
  if (!range.collapsed || !el.contains(range.startContainer)) return null
  const node = range.startContainer
  if (node.nodeType !== 3) return null
  const before = (node.textContent || '').slice(0, range.startOffset)
  const hit = extractMentionQuery(before)
  if (!hit) return null
  return { query: hit.query, start: hit.start, node, offset: range.startOffset }
}

/**
 * 在 contenteditable 评论框光标处插入 `@username `；
 * 若光标前正在输入 `@关键词`（replaceActive=true），原地替换为 `@username `，保留其余表情和排版。
 */
export function insertMentionInEditable(el, username, replaceActive = true) {
  if (!el || !username || typeof window === 'undefined') return
  el.focus()
  const sel = window.getSelection()
  if (!sel) return
  if (replaceActive) {
    const active = readCaretMention(el)
    if (active) {
      const r = document.createRange()
      r.setStart(active.node, active.start)
      r.setEnd(active.node, active.offset)
      sel.removeAllRanges()
      sel.addRange(r)
      document.execCommand('insertText', false, '@' + username + ' ')
      return
    }
  }
  if (!sel.rangeCount || !el.contains(sel.getRangeAt(0).commonAncestorContainer)) {
    const r = document.createRange()
    r.selectNodeContents(el)
    r.collapse(false)
    sel.removeAllRanges()
    sel.addRange(r)
  }
  // 光标前若紧挨邮箱本地字符，补一个空格以免后端按邮箱跳过提及
  const cur = sel.getRangeAt(0)
  let prefix = ''
  if (cur.collapsed && cur.startContainer.nodeType === 3 && cur.startOffset > 0) {
    const prev = (cur.startContainer.textContent || '')[cur.startOffset - 1]
    if (prev && EMAIL_LOCAL_RE.test(prev)) prefix = ' '
  }
  document.execCommand('insertText', false, prefix + '@' + username + ' ')
}
