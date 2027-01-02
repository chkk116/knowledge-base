import test from 'node:test'
import assert from 'node:assert/strict'
import { openSource } from '../src/features/ai/useMarkdownView.js'

function withWindow(run) {
  const calls = []
  const previous = globalThis.window
  globalThis.window = { open: (...args) => calls.push(args) }
  try { run(calls) } finally {
    if (previous === undefined) delete globalThis.window
    else globalThis.window = previous
  }
}

test('公开文档来源对象取 id，不能拼出 [object Object]', () => {
  withWindow((calls) => {
    openSource({ id: 42, title: '报销制度' })
    assert.deepEqual(calls[0], ['/reader/42', '_blank', 'noopener,noreferrer'])
  })
})

test('共享文档来源走带空间鉴权的路径', () => {
  withWindow((calls) => {
    openSource({ shareId: 7, docId: 9, title: '团队文档' })
    assert.deepEqual(calls[0], ['/doc-shares/7?doc=9', '_blank', 'noopener,noreferrer'])
  })
})

test('数字 id 与无 id 对象', () => {
  withWindow((calls) => {
    openSource(123)
    assert.deepEqual(calls[0], ['/reader/123', '_blank', 'noopener,noreferrer'])
    openSource({ title: '没有 id' })
    openSource(null)
    assert.equal(calls.length, 1)
  })
})

test('携带 snippet 时自动附带 hl 定位锚点', () => {
  withWindow((calls) => {
    openSource({ id: 42, title: '报销制度', snippet: '…出差住宿标准每天 500 元。需保留发票…' })
    assert.equal(calls[0][0], '/reader/42?hl=' + encodeURIComponent('出差住宿标准每天 500 元'))
    openSource({ shareId: 7, docId: 9, title: '团队文档', snippet: '…执行 nginx -s reload 生效…' })
    assert.equal(calls[1][0], '/doc-shares/7?doc=9&hl=' + encodeURIComponent('执行 nginx -s reload 生效'))
  })
})
