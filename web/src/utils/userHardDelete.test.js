import test from 'node:test'
import assert from 'node:assert/strict'
import { confirmEmailMatches, hardDeleteBlockReason } from './userHardDelete.js'

test('blocks system account, self and accounts without email', () => {
  const me = { id: 'me' }
  assert.equal(hardDeleteBlockReason({ id: 'x', userType: 'SYSTEM', email: 'a@b.com' }, me), '系统账号不能删除')
  assert.equal(hardDeleteBlockReason({ id: 'me', email: 'a@b.com' }, me), '不能删除自己的账号')
  assert.match(hardDeleteBlockReason({ id: 'x', email: ' ' }, me), /没有邮箱/)
  assert.equal(hardDeleteBlockReason({ id: 'x', email: 'a@b.com' }, me), '')
})

test('confirm email must match exactly (trim only)', () => {
  assert.equal(confirmEmailMatches(' a@b.com ', 'a@b.com'), true)
  assert.equal(confirmEmailMatches('A@b.com', 'a@b.com'), false)
  assert.equal(confirmEmailMatches('a@b.co', 'a@b.com'), false)
  assert.equal(confirmEmailMatches('', ''), false)
  assert.equal(confirmEmailMatches(undefined, 'a@b.com'), false)
})
