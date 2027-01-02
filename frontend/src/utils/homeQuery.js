/**
 * 首页筛选 / 分页与 URL query 的双向同步纯逻辑（无 Vue 依赖，便于单测）。
 *
 * 重点解决体验检查 #1：切换每页条数（pageSize）后，翻页或刷新不再丢失条数导致跳过文章。
 */
export const DEFAULT_HOME_PAGE_SIZE = 16
export const ALLOWED_HOME_PAGE_SIZES = [6, 16, 30, 60]

export function normalizeHomePageSize(v) {
  const n = Number(v)
  return ALLOWED_HOME_PAGE_SIZES.includes(n) ? n : DEFAULT_HOME_PAGE_SIZE
}

export function parseHomeQuery(query = {}) {
  const a = Number(query.author)
  const p = Number(query.page)
  return {
    tag: query.tag ? String(query.tag) : '',
    category: query.cat ? String(query.cat) : '',
    authorId: Number.isInteger(a) && a > 0 ? a : null,
    currentPage: Number.isInteger(p) && p > 0 ? p : 1,
    pageSize: normalizeHomePageSize(query.size),
    sort: query.sort ? String(query.sort) : 'latest',
  }
}

const SYNCED_KEYS = ['tag', 'cat', 'author', 'page', 'size', 'sort']

export function buildHomeQuery(curQuery = {}, state = {}) {
  // 以现有 query 为底：外部带进来的参数（如 ?from=、utm 之类）不该因为改了筛选就被清掉
  const next = { ...curQuery }
  for (const k of SYNCED_KEYS) delete next[k]
  if (state.tag) next.tag = String(state.tag)
  if (state.category) next.cat = String(state.category)
  if (state.authorId) next.author = String(state.authorId)
  if (Number(state.currentPage) > 1) next.page = String(state.currentPage)
  const size = normalizeHomePageSize(state.pageSize)
  if (size !== DEFAULT_HOME_PAGE_SIZE) next.size = String(size)
  if (state.sort && state.sort !== 'latest') next.sort = String(state.sort)
  const same = SYNCED_KEYS.every((k) => String(curQuery[k] || '') === String(next[k] || ''))
  return { next, same }
}
