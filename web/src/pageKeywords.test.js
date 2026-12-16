import assert from 'node:assert/strict'
import { test } from 'node:test'
import { matchPageKeywords } from './pageKeywords.js'

test('搜「修改」能找到修改登录密码', () => {
  const hits = matchPageKeywords('修改', 'zh', { platformAdmin: true, tenantAdmin: true })
  assert.equal(hits.some((hit) => hit.label === '修改登录密码' && hit.action === 'account'), true)
})

test('租户管理员看不到仅平台管理员的页面词', () => {
  const hits = matchPageKeywords('新建租户', 'zh', { platformAdmin: false, tenantAdmin: true })
  assert.equal(hits.length, 0)
})
