import test from 'node:test'
import assert from 'node:assert/strict'
import { dateBucketOf, groupConversations } from '../src/features/ai/convGroups.js'

const NOW = new Date(2027, 0, 15, 14, 0, 0) // 2027-01-15 14:00

test('dateBucketOf classifies dates accurately into today/yesterday/week/month/older', () => {
  assert.equal(dateBucketOf('2027-01-15T09:00:00', NOW), 'today')
  assert.equal(dateBucketOf('2027-01-14T23:59:00', NOW), 'yesterday')
  assert.equal(dateBucketOf('2027-01-10T10:00:00', NOW), 'week')
  assert.equal(dateBucketOf('2026-12-25T10:00:00', NOW), 'month')
  assert.equal(dateBucketOf('2026-10-01T10:00:00', NOW), 'older')
})

test('groupConversations separates pinned, groups by date, and filters by search query', () => {
  const convs = [
    { id: 1, title: 'Nginx 排查', updatedAt: '2027-01-15T10:00:00' },
    { id: 2, title: '报销规范', updatedAt: '2026-11-01T10:00:00' },
    { id: 3, title: '昨天讨论', updatedAt: '2027-01-14T10:00:00' },
    { id: 4, title: 'Docker 备份', instructions: '用 Nginx 反向代理', updatedAt: '2027-01-11T10:00:00' },
  ]
  const grouped = groupConversations(convs, { pinnedIds: ['2'], now: NOW })
  assert.deepEqual(grouped.map((g) => g.key), ['pinned', 'today', 'yesterday', 'week'])
  assert.equal(grouped[0].items[0].id, 2)

  const searched = groupConversations(convs, { query: 'nginx', pinnedIds: ['2'], now: NOW })
  assert.deepEqual(searched.map((g) => g.key), ['today', 'week'])
  assert.deepEqual(searched.flatMap((g) => g.items.map((x) => x.id)), [1, 4])
})
