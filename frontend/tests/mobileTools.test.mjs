import test from 'node:test'
import assert from 'node:assert/strict'
import {
  ALL_MOBILE_TOOLS,
  DEFAULT_PINNED_KEYS,
  MAX_PINNED_TOOLS,
  normalizePinnedKeys,
  resolvePinnedTools,
  togglePinnedKey,
} from '../src/utils/mobileTools.js'

test('ALL_MOBILE_TOOLS excludes entries already duplicated in header/TabBar', () => {
  const routes = new Set(ALL_MOBILE_TOOLS.map((t) => t.to))
  assert.equal(routes.has('/search'), false)
  assert.equal(routes.has('/ai'), false)
  assert.equal(routes.has('/docs'), false)
})

test('normalizePinnedKeys deduplicates, strips unknown keys, and caps at 3', () => {
  assert.deepEqual(normalizePinnedKeys(null), DEFAULT_PINNED_KEYS)
  assert.deepEqual(normalizePinnedKeys(['unknown']), DEFAULT_PINNED_KEYS)
  assert.deepEqual(
    normalizePinnedKeys(['exams', 'exams', 'bad', 'courses', 'plans', 'stats']),
    ['exams', 'courses', 'plans']
  )
})

test('togglePinnedKey enforces 1..3 pinned bounds cleanly', () => {
  const r1 = togglePinnedKey(['quick', 'cards', 'discover'], 'exams')
  assert.equal(r1.limitReached, true)
  assert.equal(r1.changed, false)
  assert.equal(r1.keys.length, MAX_PINNED_TOOLS)

  const r2 = togglePinnedKey(r1.keys, 'discover')
  assert.equal(r2.changed, true)
  assert.deepEqual(r2.keys, ['quick', 'cards'])

  const r3 = togglePinnedKey(r2.keys, 'exams')
  assert.equal(r3.changed, true)
  assert.deepEqual(r3.keys, ['quick', 'cards', 'exams'])

  // Cannot unpin the last remaining tool
  const r4 = togglePinnedKey(['quick'], 'quick')
  assert.equal(r4.changed, false)
  assert.deepEqual(r4.keys, ['quick'])

  assert.equal(resolvePinnedTools(r3.keys).length, 3)
})
