import test from 'node:test'
import assert from 'node:assert/strict'
import { parseLocalTime, toDate, fmtDateTime, fromNow } from '../src/utils/time.js'

test('parseLocalTime: 兼容 6 位微秒 LocalDateTime、空格分隔与纯日期，不产生 UTC 偏移', () => {
  const d1 = parseLocalTime('2026-12-14T09:57:24.666092')
  assert.ok(d1 instanceof Date && !Number.isNaN(d1.getTime()))
  assert.equal(d1.getFullYear(), 2026)
  assert.equal(d1.getMonth(), 11)
  assert.equal(d1.getDate(), 14)
  assert.equal(d1.getHours(), 9)
  assert.equal(d1.getMinutes(), 57)

  const d2 = parseLocalTime('2026-12-14 08:05:00')
  assert.equal(d2.getHours(), 8)
  assert.equal(d2.getMinutes(), 5)

  const d3 = parseLocalTime('2026-12-14')
  assert.equal(d3.getDate(), 14)
  assert.equal(d3.getHours(), 0)

  assert.equal(parseLocalTime(''), null)
  assert.equal(parseLocalTime(null), null)
})

test('parseLocalTime: 带 Z / 时区后缀按绝对时间解析（乐观插入的 toISOString）', () => {
  const now = new Date()
  assert.equal(parseLocalTime(now.toISOString()).getTime(), Math.floor(now.getTime()))
  assert.equal(parseLocalTime('2026-12-14T01:00:00.123456Z').getTime(), Date.UTC(2026, 11, 14, 1, 0, 0, 123))
  assert.equal(parseLocalTime('2026-12-14T09:00:00+08:00').getTime(), Date.UTC(2026, 11, 14, 1, 0, 0))
  assert.ok(Number.isNaN(toDate('').getTime()))
  assert.equal(toDate('2026-12-14 08:05:00').getHours(), 8)
})

test('fmtDateTime & fromNow: 微秒字符串稳定输出无残留', () => {
  assert.equal(fmtDateTime('2026-12-14T09:05:59.987654'), '2026-12-14 09:05')
  assert.equal(fromNow(Date.now() - 10 * 1000), '刚刚')
})
