import test from 'node:test'
import assert from 'node:assert/strict'
import { extractHighlightAnchor } from '../src/utils/citeHighlight.js'
import { parseFlashcardsFromAi, parseQuizFromAi } from '../src/utils/aiLearningParse.js'

test('extractHighlightAnchor strips ellipsis and trims cleanly to first clause', () => {
  assert.equal(extractHighlightAnchor('…出差住宿标准每天 500 元。超过标准需审批…'), '出差住宿标准每天 500 元')
  assert.equal(extractHighlightAnchor('  ...   '), '')
  assert.equal(extractHighlightAnchor('短'), '')
  const longText = '这是一段很长的没有标点符号的连续中文配置说明用于验证自动截断到合适长度'
  const anchor = extractHighlightAnchor(longText)
  assert.ok(anchor.length >= 4 && anchor.length <= 26)
})

test('parseFlashcardsFromAi handles fenced JSON and normalizes fields', () => {
  const raw = '好的，卡片如下：\n```json\n[{"front":"Redis 持久化有哪两种？","back":"RDB 与 AOF"},{"q":"AOF 默认刷盘策略？","a":"everysec"}]\n```'
  const cards = parseFlashcardsFromAi(raw)
  assert.equal(cards.length, 2)
  assert.equal(cards[0].front, 'Redis 持久化有哪两种？')
  assert.equal(cards[0].selected, true)
  assert.equal(cards[1].back, 'everysec')
})

test('parseQuizFromAi parses string options and marks correct answer', () => {
  const raw = '```json\n[{"stem":"Nginx 热重载命令？","options":["A. nginx -s reload","B. nginx -s stop"],"answer":"A","analysis":"reload 不断开现有连接"}]\n```'
  const quiz = parseQuizFromAi(raw)
  assert.equal(quiz.length, 1)
  assert.equal(quiz[0].answer, 'A')
  assert.equal(quiz[0].options[0].content, 'nginx -s reload')
  assert.equal(quiz[0].options[0].isCorrect, true)
  assert.equal(quiz[0].options[1].isCorrect, false)
})
