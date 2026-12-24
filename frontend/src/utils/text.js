// 文本处理小工具（原先在多个页面各写一份，行为还不一致，这里统一）

/**
 * 拆分标签串。
 * 统一规则：按中英文逗号/分号拆分，**不按空格拆**（标签本身可能含空格，如「Vue 3 组合式 API」）。
 * 原先 CourseManage 会按空格拆，导致含空格标签被切成多个；其余三处只认英文逗号，
 * 于是「好文，推荐」这种中文逗号写法在不同页面渲染结果不一样——现在统一。
 */
export function splitTags(s) {
  if (!s) return []
  return String(s)
    .split(/[,，;；]+/)
    .map((x) => x.trim())
    .filter(Boolean)
}

/**
 * 摘要里的轻量 Markdown 清洗：正文可能是导入或直接保存的 Markdown，
 * 只剥 HTML 标签会把 #、**、[文字](url) 这些符号原样显示在首页卡片上。
 * 只处理展示用摘要，不改动正文，也不做完整 Markdown 解析。
 */
export function cleanSnippetMarkdown(s) {
  return String(s ?? '')
    .replace(/!\[([^\]]*)\]\([^)]*\)/g, '$1')   // 图片 -> alt 文本
    .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')    // 链接 -> 文字
    .replace(/^\s{0,3}#{1,6}\s+/gm, '')          // 标题
    .replace(/^\s{0,3}>\s?/gm, '')               // 引用
    .replace(/^\s{0,3}[-*+]\s+/gm, '')           // 列表符号
    .replace(/(\*\*|__)(.*?)\1/g, '$2')          // 粗体
    .replace(/(\*|_)(.*?)\1/g, '$2')             // 斜体
    .replace(/`([^`]+)`/g, '$1')                 // 行内代码
    .replace(/\s+/g, ' ')
    .trim()
}

/** HTML 转义（& < > " '），用于把纯文本安全地放进 innerHTML/v-html */
export function escapeHtml(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;'
  }[c]))
}

const IMG_TAG_RE = /<img\b[^>]*>/gi
const IMG_SRC_RE = /\bsrc\s*=\s*["']([^"']+)["']/i

/**
 * 提取文章 HTML 的首张可用封面图地址（列表卡片缩略图用）。
 * - 仅放行 / 相对地址、http(s) 与 data:image/；
 * - /uploads/ 路径自动走服务端 /api/thumb 缩略图接口（480 宽，对齐后端 W_LADDER 档位）。
 */
export function extractFirstImage(html, width = 480) {
  if (!html) return ''
  // 依次检查每张 <img>：正文常以表情 <img class="kb-emoji" src="/emojis/..."> 开头，不能当封面
  const tags = String(html).match(IMG_TAG_RE) || []
  for (const tag of tags) {
    if (/kb-emoji/i.test(tag)) continue
    const m = IMG_SRC_RE.exec(tag)
    const raw = m && m[1] ? m[1].trim().replace(/&amp;/g, '&') : ''
    if (!raw || raw.startsWith('//') || raw.startsWith('/emojis/')) continue
    if (raw.startsWith('/uploads/')) {
      const rel = raw.slice('/uploads/'.length)
      return `/api/thumb?src=${encodeURIComponent(rel)}&w=${width}`
    }
    if (/^(https?:\/\/|\/|data:image\/)/i.test(raw)) return raw
  }
  return ''
}
