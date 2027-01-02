/**
 * AI 历史会话分组、搜索与置顶纯逻辑（无 Vue/DOM 依赖，便于单测）。
 *
 * 分组顺序：已置顶 → 今天 → 昨天 → 近 7 天 → 近 30 天 → 更早
 */

function parseLocalDate(raw) {
  if (!raw) return null
  if (raw instanceof Date) return Number.isNaN(raw.getTime()) ? null : raw
  const s = String(raw).trim()
  const m = /^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?)?/.exec(s)
  if (m) {
    return new Date(+m[1], +m[2] - 1, +m[3], +(m[4] || 0), +(m[5] || 0), +(m[6] || 0))
  }
  const d = new Date(s)
  return Number.isNaN(d.getTime()) ? null : d
}

function startOfDayMs(d) {
  return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime()
}

const DAY_MS = 24 * 3600 * 1000

export function dateBucketOf(rawDate, now = new Date()) {
  const d = parseLocalDate(rawDate)
  if (!d) return 'older'
  const diffDays = Math.floor((startOfDayMs(now) - startOfDayMs(d)) / DAY_MS)
  if (diffDays <= 0) return 'today'
  if (diffDays === 1) return 'yesterday'
  if (diffDays <= 7) return 'week'
  if (diffDays <= 30) return 'month'
  return 'older'
}

export function groupConversations(conversations = [], { query = '', pinnedIds = [], now = new Date() } = {}) {
  const kw = String(query || '').trim().toLowerCase()
  const pinSet = new Set((pinnedIds || []).map((id) => String(id)))

  const filtered = (conversations || []).filter((c) => {
    if (!c) return false
    if (!kw) return true
    const hay = `${c.title || ''} ${c.instructions || ''}`.toLowerCase()
    return hay.includes(kw)
  })

  const buckets = {
    pinned: [],
    today: [],
    yesterday: [],
    week: [],
    month: [],
    older: [],
  }

  for (const c of filtered) {
    if (pinSet.has(String(c.id))) {
      buckets.pinned.push(c)
    } else {
      const k = dateBucketOf(c.updatedAt || c.createdAt, now)
      buckets[k].push(c)
    }
  }

  const ORDER = [
    ['pinned', '已置顶'],
    ['today', '今天'],
    ['yesterday', '昨天'],
    ['week', '近 7 天'],
    ['month', '近 30 天'],
    ['older', '更早'],
  ]

  const groups = []
  for (const [key, label] of ORDER) {
    if (buckets[key].length) groups.push({ key, label, items: buckets[key] })
  }
  return groups
}
