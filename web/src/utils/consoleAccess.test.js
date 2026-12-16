import test from 'node:test'
import assert from 'node:assert/strict'
import { canHardDeleteUsers, hasConsoleAccess } from './consoleAccess.js'

test('consoleAccess field wins when present', () => {
  assert.equal(hasConsoleAccess({ consoleAccess: true }), true)
  assert.equal(hasConsoleAccess({ consoleAccess: false, tenantAdmin: true }), false)
})

test('falls back to platformAdmin || tenantAdmin for old backends', () => {
  assert.equal(hasConsoleAccess({ platformAdmin: true }), true)
  assert.equal(hasConsoleAccess({ tenantAdmin: true }), true)
  assert.equal(hasConsoleAccess({}), false)
  assert.equal(hasConsoleAccess(null), false)
})

test('hard delete needs flag and platform admin', () => {
  assert.equal(canHardDeleteUsers({ userHardDeleteEnabled: true, platformAdmin: true }), true)
  assert.equal(canHardDeleteUsers({ userHardDeleteEnabled: true, platformAdmin: false }), false)
  assert.equal(canHardDeleteUsers({ userHardDeleteEnabled: false, platformAdmin: true }), false)
  assert.equal(canHardDeleteUsers(undefined), false)
})
