// 归一化输入：兼容 LocalDateTime 字符串 / Date 对象 / 毫秒时间戳（如浏览历史的 Date.now()），统一转成字符串
function toStr(v) {
  if (v === null || v === undefined || v === '') return ''
  if (v instanceof Date) v = v.getTime()
  if (typeof v === 'number') {
    const d = new Date(v)
    if (isNaN(d.getTime())) return ''
    const p = n => String(n).padStart(2, '0')
    return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
  }
  return String(v)
}

// 安全解析后端 LocalDateTime（含 6 位微秒，如 2026-08-15T09:57:24.051307）或纯日期 YYYY-MM-DD 为本地 Date；
// 避免 Safari / 旧 WebView 对 6 位小数秒或空格分隔抛 Invalid Date，以及纯日期被当 UTC 偏移 8 小时。
export function parseLocalTime(iso) {
  const s = toStr(iso).trim()
  if (!s) return null
  // 带时区后缀（前端乐观插入的 toISOString() 是 ...Z）按绝对时间解析，否则会被当本地时间偏 8 小时
  if (/(Z|[+-]\d{2}:?\d{2})$/i.test(s) && /\d{2}:\d{2}/.test(s)) {
    const z = new Date(s.replace(/(\.\d{3})\d+/, '$1'))
    if (!isNaN(z.getTime())) return z
    // 明确带时区却解析不了：宁可判失败，也不能把偏移删掉按本地时间算（那会整体偏 8 小时）
    return null
  }
  const m = /^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?)?/.exec(s)
  if (m) {
    const [y, mo, d, h, mi, sec] = [+m[1], +m[2], +m[3], +(m[4] || 0), +(m[5] || 0), +(m[6] || 0)]
    // 只校验格式不校验范围的话，2026-13-01 / 02-31 / 25:00 会被 Date 静默滚到下个月/下一天，
    // 得到一个「看起来合法」的错误时间；这里超范围一律当解析失败
    if (mo < 1 || mo > 12 || d < 1 || d > 31 || h > 23 || mi > 59 || sec > 59) return null
    const dt = new Date(y, mo - 1, d, h, mi, sec)
    // 月份溢出（如 2 月 31 日）会让 Date 自动进位，回读一次确认没有滚到别的日期
    if (dt.getMonth() !== mo - 1 || dt.getDate() !== d) return null
    return dt
  }
  const d = new Date(s)
  return isNaN(d.getTime()) ? null : d
}

// 同 parseLocalTime，但解析失败返回 Invalid Date 而不是 null，便于直接替换 new Date(x) 的老代码
export function toDate(iso) {
  return parseLocalTime(iso) || new Date(NaN)
}

// 把后端 LocalDateTime 字符串（如 2026-08-15T09:57:24.051307）格式化成友好的相对时间/日期
// 不再精确到秒和毫秒，避免卡片上出现一长串时间戳。
export function fromNow(iso) {
  iso = toStr(iso)
  if (!iso) return ''
  const date = parseLocalTime(iso)
  if (!date) return iso
  const diff = (Date.now() - date.getTime()) / 1000
  if (diff < 60) return '刚刚'
  if (diff < 3600) return Math.floor(diff / 60) + ' 分钟前'
  if (diff < 86400) return Math.floor(diff / 3600) + ' 小时前'
  if (diff < 86400 * 30) return Math.floor(diff / 86400) + ' 天前'
  // 超过 30 天直接显示日期
  return iso.slice(0, 10)
}

// 格式化成「YYYY-MM-DD HH:mm」（去掉秒/毫秒），用于同时展示具体日期时间
export function fmtDateTime(iso) {
  iso = toStr(iso)
  if (!iso) return ''
  const d = parseLocalTime(iso)
  if (!d) return iso
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

