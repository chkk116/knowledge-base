/**
 * 移动端首页快捷工具清单与常用入口自定义纯逻辑（无 Vue/DOM 依赖，便于单测）。
 *
 * 体验检查建议三：
 *  - 移除「搜索 / AI 问答 / 我的文档」（顶部搜索条、AI 按钮与底部 TabBar 已有直达入口），
 *    避免 15 个金刚区占满首屏把「最近文档」挤到 ~992px 以下。
 *  - 首页默认只放 3 个常用入口 + 第 4 格「全部工具」，用户可在全部工具抽屉里自由定制 3 个常用入口。
 */
export const MAX_PINNED_TOOLS = 3
export const DEFAULT_PINNED_KEYS = ['quick', 'cards', 'discover']

export const ALL_MOBILE_TOOLS = [
  { key: 'quick', label: '速记', icon: 'EditPen', color: 'cyan', to: '/quick' },
  { key: 'cards', label: '复习卡片', icon: 'Postcard', color: 'orange', to: '/cards' },
  { key: 'discover', label: '发现文章', icon: 'Compass', color: 'green', to: '/discover' },
  { key: 'scan', label: '扫一扫', icon: 'Aim', color: 'purple', to: '/asset?scan=1' },
  { key: 'capture', label: '拍照建文档', icon: 'Camera', color: 'grad', to: '/capture' },
  { key: 'clip', label: '网页剪藏', icon: 'Link', color: 'blue', to: '/clip' },
  { key: 'favorites', label: '我的收藏', icon: 'Star', color: 'orange', to: '/favorites' },
  { key: 'courses', label: '课程', icon: 'Notebook', color: 'blue', to: '/courses' },
  { key: 'exams', label: '考试', icon: 'Trophy', color: 'green', to: '/exams' },
  { key: 'plans', label: '学习计划', icon: 'Calendar', color: 'purple', to: '/plans' },
  { key: 'offline', label: '离线内容', icon: 'Cloudy', color: 'purple', to: '/offline' },
  { key: 'stats', label: '我的数据', icon: 'TrendCharts', color: 'red', to: '/stats' },
]

const TOOL_BY_KEY = new Map(ALL_MOBILE_TOOLS.map((t) => [t.key, t]))

export function normalizePinnedKeys(rawKeys) {
  const seen = new Set()
  const out = []
  if (Array.isArray(rawKeys)) {
    for (const k of rawKeys) {
      if (typeof k === 'string' && TOOL_BY_KEY.has(k) && !seen.has(k)) {
        seen.add(k)
        out.push(k)
        if (out.length >= MAX_PINNED_TOOLS) break
      }
    }
  }
  if (!out.length) return [...DEFAULT_PINNED_KEYS]
  return out
}

export function resolvePinnedTools(keys) {
  return normalizePinnedKeys(keys).map((k) => TOOL_BY_KEY.get(k)).filter(Boolean)
}

export function togglePinnedKey(currentKeys, key) {
  if (!TOOL_BY_KEY.has(key)) {
    return { keys: normalizePinnedKeys(currentKeys), changed: false, limitReached: false }
  }
  const cur = normalizePinnedKeys(currentKeys)
  if (cur.includes(key)) {
    // 至少保留 1 个常用入口，避免首页快捷栏空掉
    if (cur.length <= 1) return { keys: cur, changed: false, limitReached: false }
    return { keys: cur.filter((k) => k !== key), changed: true, limitReached: false }
  }
  if (cur.length >= MAX_PINNED_TOOLS) {
    return { keys: cur, changed: false, limitReached: true }
  }
  return { keys: [...cur, key], changed: true, limitReached: false }
}
