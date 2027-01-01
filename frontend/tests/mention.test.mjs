import test from 'node:test'
import assert from 'node:assert/strict'
import {
  buildMentionCandidates,
  extractMentionQuery,
  filterMentionCandidates,
  replaceTrailingMention,
} from '../src/utils/mention.js'

test('buildMentionCandidates: 作者置顶、评论去重且排除当前登录用户', () => {
  const list = buildMentionCandidates({
    author: { username: 'alice', displayName: '爱丽丝', avatar: '/a.png' },
    comments: [
      { username: 'bob', displayName: '鲍勃' },
      { username: 'alice', displayName: '爱丽丝' },
      { username: 'me', displayName: '我自己' },
      { username: 'bob', displayName: '鲍勃' },
      { username: 'charlie', displayName: 'charlie' },
    ],
    excludeUsername: 'me',
  })
  assert.deepEqual(
    list.map((x) => [x.username, x.displayName, x.tag]),
    [
      ['alice', '爱丽丝', '作者'],
      ['bob', '鲍勃', ''],
      ['charlie', '', ''],
    ],
  )
})

test('extractMentionQuery: 识别行首与分隔符后的 @，跳过邮箱地址', () => {
  assert.deepEqual(extractMentionQuery('@'), { query: '', start: 0 })
  assert.deepEqual(extractMentionQuery('你好 @ali'), { query: 'ali', start: 3 })
  assert.deepEqual(extractMentionQuery('同意，@张三'), { query: '张三', start: 3 })
  assert.equal(extractMentionQuery('联系 foo@bar'), null)
  assert.equal(extractMentionQuery('a.b@c'), null)
  assert.equal(extractMentionQuery('没有触发'), null)
})

test('filterMentionCandidates: 同时匹配用户名与昵称（忽略大小写）', () => {
  const all = [
    { username: 'zhangsan', displayName: '张三', tag: '作者' },
    { username: 'AdminOps', displayName: '运维', tag: '' },
  ]
  assert.equal(filterMentionCandidates(all, 'ops').length, 1)
  assert.equal(filterMentionCandidates(all, '张').length, 1)
  assert.equal(filterMentionCandidates(all, '').length, 2)
})

test('replaceTrailingMention: 替换末尾 @词 或安全追加空格防黏连邮箱字符', () => {
  assert.equal(replaceTrailingMention('请看 @zh', 'zhangsan'), '请看 @zhangsan ')
  assert.equal(replaceTrailingMention('@', 'alice'), '@alice ')
  assert.equal(replaceTrailingMention('hello', 'alice'), 'hello @alice ')
  assert.equal(replaceTrailingMention('你好 ', 'alice'), '你好 @alice ')
})
