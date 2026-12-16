import { NAV_FOOT, NAV_SECTIONS, NAV_TOP } from './config/nav.js'
import { flattenTree } from './utils/orgTree.js'

const PER_TYPE = 4
const MAX_HITS = 12

const ICONS = new Map(
  [...NAV_TOP, ...NAV_SECTIONS.flatMap((section) => section.items), ...NAV_FOOT].map((item) => [item.to, item.icon])
)

export const RECORD_TYPES = {
  user: { to: '/users', zh: '用户与访问', en: 'Users' },
  org: { to: '/orgs', zh: 'IAM组织', en: 'IAM org' },
  role: { to: '/roles', zh: '角色', en: 'Roles' },
  app: { to: '/apps', zh: '业务产品', en: 'Apps' },
  client: { to: '/clients', zh: 'OAuth 客户端', en: 'OAuth clients' },
  key: { to: '/agent-keys', zh: 'API 密钥', en: 'API keys' },
  permission: { to: '/permissions', zh: '权限码', en: 'Permissions' },
  group: { to: '/permission-groups', zh: '权限套餐', en: 'Permission sets' },
  tenant: { to: '/tenants', zh: '租户', en: 'Tenants' },
  audit: { to: '/audit-logs', zh: '审计日志', en: 'Audit logs' }
}

function icon(to) {
  return ICONS.get(to) || ''
}

function text(value) {
  return String(value ?? '').trim()
}

function same(left, right) {
  return text(left).toLowerCase() === text(right).toLowerCase()
}

/** 列表页按头部搜索词过滤。空搜索返回原列表。 */
export function filterByQuery(rows, query, read) {
  const q = text(query).toLowerCase()
  if (!q) return rows || []
  return (rows || []).filter((row) => read(row).some((part) => text(part).toLowerCase().includes(q)))
}

function take(rows, query, read, map) {
  const q = text(query).toLowerCase()
  const out = []
  for (const row of rows || []) {
    if (read(row).some((part) => text(part).toLowerCase().includes(q))) {
      out.push(map(row))
      if (out.length >= PER_TYPE) break
    }
  }
  return out
}

function record(type, id, label, extra) {
  const meta = RECORD_TYPES[type]
  const name = text(label) || '—'
  return {
    type,
    id,
    to: meta.to,
    label: name,
    extra: extra && !same(extra, name) ? text(extra) : '',
    icon: icon(meta.to)
  }
}

/**
 * 把各类记录收成一份结果。哪怕只有一条也原样返回，交给界面列出来，不在这里直接跳转。
 */
export function buildDataHits(query, source = {}) {
  const q = text(query)
  if (!q) return []
  const batches = [
    (source.users || []).slice(0, PER_TYPE).map((row) => record('user', row.id, row.displayName || row.username || row.email, row.email || row.username)),
    take(flattenTree(source.orgs), q, (row) => [row.name, row.code, row.path], (row) => record('org', row.id, row.name || row.code, row.code)),
    take(source.roles, q, (row) => [row.name, row.code, row.appCode], (row) => record('role', row.id, row.name || row.code, row.code)),
    take(source.apps, q, (row) => [row.name, row.code, row.description], (row) => record('app', row.id, row.name || row.code, row.code)),
    take(source.clients, q, (row) => [row.name, row.clientId, row.appCode], (row) => record('client', row.id, row.name || row.clientId, row.clientId)),
    take(source.keys, q, (row) => [row.name, row.keyPrefix, row.audience, ...(row.scopes || [])], (row) => record('key', row.id, row.name || row.keyPrefix, row.keyPrefix)),
    take(source.permissions, q, (row) => [row.name, row.code, row.appCode], (row) => record('permission', row.id, row.name || row.code, row.code)),
    take(source.groups, q, (row) => [row.name, row.code], (row) => record('group', row.id, row.name || row.code, row.code)),
    take(source.tenants, q, (row) => [row.name, row.code], (row) => record('tenant', row.id, row.name || row.code, row.code)),
    (source.audits || []).slice(0, PER_TYPE).map((row) => record('audit', row.id, row.username || row.action, [row.action, row.targetTable].filter(Boolean).join(' ')))
  ]
  const hits = []
  const rounds = Math.max(0, ...batches.map((batch) => batch.length))
  for (let i = 0; i < rounds && hits.length < MAX_HITS; i += 1) {
    for (const batch of batches) {
      if (!batch[i]) continue
      hits.push(batch[i])
      if (hits.length >= MAX_HITS) break
    }
  }
  return hits
}

export function presentHit(hit, lang) {
  const meta = RECORD_TYPES[hit.type] || { zh: hit.type, en: hit.type }
  const typeLabel = lang === 'en' ? meta.en : meta.zh
  return {
    key: `${hit.type}:${hit.id}`,
    kind: 'data',
    to: hit.to,
    label: hit.label,
    icon: hit.icon,
    group: hit.extra ? `${typeLabel} · ${hit.extra}` : typeLabel,
    keepQuery: true
  }
}

async function loadSlot(cache, slot, loader) {
  if (!cache[slot]) {
    cache[slot] = loader()
      .then((data) => {
        const list = Array.isArray(data) ? data : []
        cache[slot] = Promise.resolve(list)
        return list
      })
      .catch(() => {
        cache[slot] = null
        return []
      })
  }
  return cache[slot]
}

/** 按当前租户和权限搜人、组织、角色等。过期的一次返回 null。 */
export function createDataSearch(api) {
  const cache = {
    tenantId: null,
    orgs: null,
    roles: null,
    apps: null,
    clients: null,
    keys: null,
    permissions: null,
    groups: null,
    tenants: null
  }
  let ticket = 0

  return async function searchRecords({ query, tenantId, platformAdmin, tenantAdmin }) {
    const q = text(query)
    const id = ++ticket
    if (!q) return []
    if (cache.tenantId !== tenantId) {
      cache.tenantId = tenantId
      cache.orgs = cache.roles = cache.apps = cache.clients = cache.keys = null
    }
    const canTenant = !!(platformAdmin || tenantAdmin) && tenantId
    const userQs = new URLSearchParams({ tenantId: tenantId || '', keyword: q, page: '1', size: String(PER_TYPE) })
    const auditQs = new URLSearchParams({ username: q, limit: String(PER_TYPE), offset: '0' })
    const [users, orgs, roles, apps, clients, keys, permissions, groups, tenants, audits] = await Promise.all([
      canTenant ? api(`/api/v1/users?${userQs}`).then((page) => page?.items || []).catch(() => []) : [],
      canTenant ? loadSlot(cache, 'orgs', () => api(`/api/v1/tenants/${tenantId}/org-units`)) : [],
      canTenant ? loadSlot(cache, 'roles', () => api(`/api/v1/tenants/${tenantId}/roles`)) : [],
      canTenant ? loadSlot(cache, 'apps', () => api(`/api/v1/tenants/${tenantId}/apps`)) : [],
      canTenant ? loadSlot(cache, 'clients', () => api(`/api/v1/tenants/${tenantId}/clients`)) : [],
      canTenant ? loadSlot(cache, 'keys', () => api(`/api/v1/tenants/${tenantId}/agent-keys`)) : [],
      platformAdmin ? loadSlot(cache, 'permissions', () => api('/api/v1/permissions')) : [],
      platformAdmin ? loadSlot(cache, 'groups', () => api('/api/v1/permission-groups')) : [],
      platformAdmin ? loadSlot(cache, 'tenants', () => api('/api/v1/tenants')) : [],
      platformAdmin ? api(`/api/v1/admin-audit-logs?${auditQs}`).then((rows) => (Array.isArray(rows) ? rows : [])).catch(() => []) : []
    ])
    if (id !== ticket) return null
    return buildDataHits(q, { users, orgs, roles, apps, clients, keys, permissions, groups, tenants, audits })
  }
}
