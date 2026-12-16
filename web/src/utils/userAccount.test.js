import test from 'node:test'
import assert from 'node:assert/strict'
import { isLockedRole, isSystemAccount, userLabel, userSubline, userTypeOf } from './userAccount.js'

test('missing or unknown userType is treated as HUMAN (old backend compatible)', () => {
  assert.equal(userTypeOf(undefined), 'HUMAN')
  assert.equal(userTypeOf({}), 'HUMAN')
  assert.equal(userTypeOf({ userType: null }), 'HUMAN')
  assert.equal(userTypeOf({ userType: 'robot' }), 'HUMAN')
  assert.equal(isSystemAccount({ email: 'a@example.com' }), false)
})

test('SYSTEM userType is detected case-insensitively', () => {
  assert.equal(isSystemAccount({ userType: 'SYSTEM' }), true)
  assert.equal(isSystemAccount({ userType: ' system ' }), true)
  assert.equal(isSystemAccount({ userType: 'HUMAN' }), false)
})

test('userLabel falls back from displayName to username to email', () => {
  assert.equal(userLabel({ displayName: '超级管理员', username: 'iam-admin' }), '超级管理员')
  assert.equal(userLabel({ displayName: ' ', username: 'iam-admin', email: '' }), 'iam-admin')
  assert.equal(userLabel({ email: 'a@example.com' }), 'a@example.com')
  assert.equal(userLabel(null), '—')
})

test('userSubline shows email, or @username when email is empty', () => {
  assert.equal(userSubline({ email: 'a@example.com', username: 'a' }), 'a@example.com')
  assert.equal(userSubline({ email: '', username: 'iam-admin' }), '@iam-admin')
  assert.equal(userSubline({}), '')
})

test('only tenant-level platform.admin of a system account is locked', () => {
  const sys = { userType: 'SYSTEM' }
  assert.equal(isLockedRole(sys, 'platform.admin', ''), true)
  assert.equal(isLockedRole(sys, 'Platform.Admin', undefined), true)
  assert.equal(isLockedRole(sys, 'platform.admin', 'desk'), false)
  assert.equal(isLockedRole(sys, 'tenant.admin', ''), false)
  assert.equal(isLockedRole({ userType: 'HUMAN' }, 'platform.admin', ''), false)
  assert.equal(isLockedRole({}, 'platform.admin', ''), false)
})
