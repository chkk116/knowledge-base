import test from 'node:test'
import assert from 'node:assert/strict'
import {
  hasAnySecurity,
  formatSecuritySummary,
  buildActiveDocSecurity,
  applyDocSecuritySnapshot,
  syncSpaceSecurityOnDoc,
  buildDocSecurityForm,
} from '../src/features/docShare/docSecurity.js'

test('syncSpaceSecurityOnDoc merges doc-own flags with updated space flags without wiping doc-own rules', () => {
  const doc = {
    noCopy: true, noCapture: false, watermark: true, noExport: false,
    docNoCopy: true, docNoCapture: false, docWatermark: false, docNoExport: false,
    spaceNoCopy: false, spaceNoCapture: false, spaceWatermark: true, spaceNoExport: false,
  }
  // 空间关闭 watermark、开启 noExport
  syncSpaceSecurityOnDoc(doc, { noCopy: false, noCapture: false, watermark: false, noExport: true })
  assert.equal(doc.noCopy, true, '文档自有 noCopy 保持开启')
  assert.equal(doc.watermark, false, '仅来自空间的 watermark 随空间关闭')
  assert.equal(doc.noExport, true, '空间新开启的 noExport 立即生效')
  assert.equal(doc.spaceNoExport, true)
})

test('buildDocSecurityForm separates space-inherited toggles from doc-own form switches', () => {
  const doc = {
    noCopy: true, noCapture: true, watermark: false, noExport: false,
    docNoCopy: false, docNoCapture: true, docWatermark: false, docNoExport: false,
    spaceNoCopy: true, spaceNoCapture: false, spaceWatermark: false, spaceNoExport: false,
  }
  const { inherited, form } = buildDocSecurityForm(doc, { noCopy: true })
  assert.deepEqual(inherited, { noCopy: true, noCapture: false, watermark: false, noExport: false })
  assert.deepEqual(form, { noCopy: false, noCapture: true, watermark: false, noExport: false })
})

test('hasAnySecurity, formatSecuritySummary, buildActiveDocSecurity & applyDocSecuritySnapshot', () => {
  assert.equal(hasAnySecurity({ noCopy: false }), false)
  assert.equal(formatSecuritySummary({ noCopy: true, noExport: true }), '禁止复制 · 禁止导出')
  const target = {}
  applyDocSecuritySnapshot(target, { noCopy: true, spaceNoCopy: true, docNoCopy: false })
  const active = buildActiveDocSecurity(target, { noCopy: true })
  assert.equal(active.noCopy, true)
  assert.equal(active.fromSpace, true)
})
