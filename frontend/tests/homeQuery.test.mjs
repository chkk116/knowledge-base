import test from 'node:test'
import assert from 'node:assert/strict'
import {
  DEFAULT_HOME_PAGE_SIZE,
  normalizeHomePageSize,
  parseHomeQuery,
  buildHomeQuery,
} from '../src/utils/homeQuery.js'

test('parseHomeQuery restores persisted pageSize and filters without resetting to 16', () => {
  const parsed = parseHomeQuery({ page: '2', size: '6', cat: '运维', tag: 'Linux', sort: 'hot', author: '42' })
  assert.deepEqual(parsed, {
    tag: 'Linux',
    category: '运维',
    authorId: 42,
    currentPage: 2,
    pageSize: 6,
    sort: 'hot',
  })
})

test('parseHomeQuery falls back safely on missing or invalid values', () => {
  const parsed = parseHomeQuery({ page: '-3', size: '999', author: 'oops' })
  assert.equal(parsed.currentPage, 1)
  assert.equal(parsed.pageSize, DEFAULT_HOME_PAGE_SIZE)
  assert.equal(parsed.authorId, null)
  assert.equal(parsed.sort, 'latest')
})

test('buildHomeQuery persists non-default pageSize across page changes and keeps external params', () => {
  const { next, same } = buildHomeQuery(
    { utm_source: 'share', size: '6' },
    { currentPage: 2, pageSize: 6, sort: 'latest', tag: 'Docker', category: '后端', authorId: null }
  )
  assert.equal(same, false)
  assert.deepEqual(next, {
    utm_source: 'share',
    page: '2',
    size: '6',
    tag: 'Docker',
    cat: '后端',
  })
})

test('buildHomeQuery omits default pageSize=16 and reports same=true when unchanged', () => {
  const { next, same } = buildHomeQuery(
    { page: '2' },
    { currentPage: 2, pageSize: 16, sort: 'latest', tag: '', category: '', authorId: null }
  )
  assert.equal(same, true)
  assert.deepEqual(next, { page: '2' })
  assert.equal(normalizeHomePageSize('30'), 30)
  assert.equal(normalizeHomePageSize('0'), 16)
})
