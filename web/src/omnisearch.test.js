import assert from 'node:assert/strict'
import { test } from 'node:test'
import { buildDataHits, createDataSearch, filterByQuery, presentHit } from './omnisearch.js'

test('没有关键字时不返回数据', () => {
  assert.deepEqual(buildDataHits('  ', { users: [{ id: '1', displayName: 'Ye' }] }), [])
})

test('只有一条数据时也留在结果里', () => {
  const hits = buildDataHits('ye', {
    users: [{ id: 'u1', displayName: 'Ye', email: 'ye@example.com', username: 'ye' }]
  })
  assert.equal(hits.length, 1)
  assert.equal(hits[0].type, 'user')
  assert.equal(hits[0].label, 'Ye')
  assert.equal(hits[0].to, '/users')
  assert.equal(presentHit(hits[0], 'zh').group, '用户与访问 · ye@example.com')
})

test('组织树按名称匹配，每种类型最多四条', () => {
  const orgs = [{
    id: 'root',
    name: '总部',
    code: 'hq',
    children: Array.from({ length: 6 }, (_, i) => ({ id: `d${i}`, name: `销售${i}`, code: `s${i}`, children: [] }))
  }]
  const hits = buildDataHits('销售', { orgs })
  assert.equal(hits.length, 4)
  assert.equal(hits.every((hit) => hit.type === 'org'), true)
})

test('列表过滤：空搜索不动，有搜索只留匹配行', () => {
  const rows = [{ name: 'Desk', code: 'desk' }, { name: 'Notes', code: 'notes' }]
  assert.equal(filterByQuery(rows, '', (row) => [row.name, row.code]).length, 2)
  assert.deepEqual(filterByQuery(rows, 'notes', (row) => [row.name, row.code]), [rows[1]])
})

test('数据搜索走接口，同一租户的角色列表只拉一次', async () => {
  const calls = []
  const api = async (path) => {
    calls.push(path)
    if (path.startsWith('/api/v1/users')) return { items: [{ id: 'u1', displayName: 'Ye', email: 'ye@example.com' }] }
    if (path.includes('/roles')) return [{ id: 'r1', name: '管理员', code: 'admin' }]
    if (path.includes('/org-units')) return []
    if (path.includes('/apps')) return []
    if (path.includes('/clients')) return []
    if (path.includes('/agent-keys')) return []
    if (path.startsWith('/api/v1/permissions')) return []
    if (path.startsWith('/api/v1/permission-groups')) return []
    if (path.startsWith('/api/v1/tenants?') || path === '/api/v1/tenants') return []
    if (path.startsWith('/api/v1/admin-audit-logs')) return []
    return []
  }
  const search = createDataSearch(api)
  const first = await search({ query: 'ye', tenantId: 't1', platformAdmin: true, tenantAdmin: true })
  const second = await search({ query: 'ad', tenantId: 't1', platformAdmin: true, tenantAdmin: true })
  assert.equal(first.some((hit) => hit.type === 'user'), true)
  assert.equal(second.some((hit) => hit.type === 'role' && hit.label === '管理员'), true)
  assert.equal(calls.filter((path) => path.includes('/roles')).length, 1)
})

test('后发起的搜索会作废还没返回的前一次', async () => {
  let release
  const gate = new Promise((resolve) => { release = resolve })
  const api = async (path) => {
    if (path.startsWith('/api/v1/users')) {
      await gate
      return { items: [{ id: 'u1', displayName: 'Ye', email: 'ye@example.com' }] }
    }
    return []
  }
  const search = createDataSearch(api)
  const first = search({ query: 'ye', tenantId: 't1', platformAdmin: false, tenantAdmin: true })
  const second = search({ query: 'y', tenantId: 't1', platformAdmin: false, tenantAdmin: true })
  release()
  assert.equal(await first, null)
  assert.equal((await second).length, 1)
})
