import assert from 'node:assert/strict'
import { test } from 'node:test'
import { joinBase, normalizeBase, stripBase, withBase, withoutBase } from './baseUrl.js'

test('normalizeBase 统一成 / 或 /xxx/', () => {
  for (const v of [undefined, null, '', '/', '.', './', '//']) {
    assert.equal(normalizeBase(v), '/')
  }
  assert.equal(normalizeBase('/iam/'), '/iam/')
  assert.equal(normalizeBase('/iam'), '/iam/')
  assert.equal(normalizeBase('iam'), '/iam/')
  assert.equal(normalizeBase('iam/'), '/iam/')
  assert.equal(normalizeBase('//iam//'), '/iam/')
  assert.equal(normalizeBase('/a/b'), '/a/b/')
})

test('base 为 / 时原样返回（本地开发行为不变）', () => {
  assert.equal(joinBase('/', '/api/v1/auth/me'), '/api/v1/auth/me')
  assert.equal(joinBase(undefined, '/login'), '/login')
  assert.equal(stripBase('/', '/login'), '/login')
})

test('joinBase 加前缀，带不带结尾斜杠都一样', () => {
  for (const b of ['/iam/', '/iam', 'iam']) {
    assert.equal(joinBase(b, '/api/v1/auth/me'), '/iam/api/v1/auth/me')
    assert.equal(joinBase(b, '/oauth/authorize?client_id=x'), '/iam/oauth/authorize?client_id=x')
    assert.equal(joinBase(b, '/login'), '/iam/login')
    assert.equal(joinBase(b, '/'), '/iam/')
  }
  assert.equal(joinBase('/a/b/', '/api/v1/x'), '/a/b/api/v1/x')
})

test('joinBase 幂等，不重复加前缀', () => {
  assert.equal(joinBase('/iam/', '/iam/api/v1/x'), '/iam/api/v1/x')
  assert.equal(joinBase('/iam/', '/iam'), '/iam')
  assert.equal(joinBase('/iam/', '/iam/'), '/iam/')
  assert.equal(joinBase('/iam/', '/iam?x=1'), '/iam?x=1')
  const once = joinBase('/iam/', '/api/v1/x')
  assert.equal(joinBase('/iam/', once), once)
  // 只是前缀相同的其他路径不算已带 base
  assert.equal(joinBase('/iam/', '/iamx/api'), '/iam/iamx/api')
})

test('joinBase 不碰完整 URL 和相对路径', () => {
  assert.equal(joinBase('/iam/', 'https://example.com/cb'), 'https://example.com/cb')
  assert.equal(joinBase('/iam/', '//cdn.example.com/a.js'), '//cdn.example.com/a.js')
  assert.equal(joinBase('/iam/', 'api/v1/x'), 'api/v1/x')
  assert.equal(joinBase('/iam/', ''), '')
})

test('stripBase 去前缀', () => {
  assert.equal(stripBase('/iam/', '/iam/login'), '/login')
  assert.equal(stripBase('/iam', '/iam/login'), '/login')
  assert.equal(stripBase('/iam/', '/iam/'), '/')
  assert.equal(stripBase('/iam/', '/iam'), '/')
  assert.equal(stripBase('/iam/', '/login'), '/login')
  assert.equal(stripBase('/iam/', '/iamx/login'), '/iamx/login')
})

test('Node 下没有 import.meta.env，默认 base 为 /', () => {
  assert.equal(withBase('/api/v1/x'), '/api/v1/x')
  assert.equal(withoutBase('/login'), '/login')
})
