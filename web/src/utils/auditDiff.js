import { computed } from 'vue'
import { lang } from '../i18n'

/** 审计流水展示：表名/动作随界面语言切换，diff 拆行、值格式化。 */

const TABLE_TEXT = {
  users: ['用户', 'Users'],
  user_roles: ['用户角色', 'User roles'],
  user_app_assignments: ['应用开通', 'App assignments'],
  tenant_memberships: ['租户成员', 'Tenant memberships'],
  credentials: ['登录凭据', 'Credentials'],
  role_permissions: ['角色权限码', 'Role permissions'],
  role_permission_groups: ['角色权限组', 'Role permission sets'],
  permission_groups: ['权限组', 'Permission sets'],
  permissions: ['权限码', 'Permissions'],
  roles: ['角色', 'Roles'],
  tenants: ['租户', 'Tenants'],
  apps: ['业务产品', 'Apps'],
  org_units: ['部门', 'Departments'],
  user_external_ids: ['外部 ID', 'External IDs'],
  federated_identities: ['第三方绑定', 'Linked accounts'],
  clients: ['OAuth 客户端', 'OAuth clients'],
  agents: ['AI 智能体', 'AI agents'],
  agent_api_keys: ['API 密钥', 'API keys']
}

export const TABLE_LABELS = computed(() => {
  const en = lang.value === 'en'
  return Object.fromEntries(Object.entries(TABLE_TEXT).map(([key, [zh, enText]]) => [key, en ? enText : zh]))
})

export const ACTION_META = computed(() => {
  const en = lang.value === 'en'
  return {
    create: { label: en ? 'Create' : '新增', type: 'success' },
    update: { label: en ? 'Update' : '修改', type: 'warning' },
    delete: { label: en ? 'Delete' : '删除', type: 'danger' }
  }
})

export function tableLabel(table) {
  return TABLE_LABELS.value[table] || table || '—'
}

export function actionMeta(action) {
  return ACTION_META.value[action] || { label: action || '—', type: 'info' }
}

/** 把后端 diff（{字段: {before, after}}）转成表格行；没有 diff 时用前后快照兜底。 */
export function diffEntries(log) {
  const diff = log?.diff
  if (diff && typeof diff === 'object' && Object.keys(diff).length) {
    return Object.entries(diff).map(([field, change]) => ({
      field,
      before: change?.before ?? null,
      after: change?.after ?? null
    }))
  }
  const before = isObject(log?.beforeSnapshot) ? log.beforeSnapshot : {}
  const after = isObject(log?.afterSnapshot) ? log.afterSnapshot : {}
  const keys = [...new Set([...Object.keys(before), ...Object.keys(after)])]
  return keys
    .filter((k) => JSON.stringify(before[k] ?? null) !== JSON.stringify(after[k] ?? null))
    .map((field) => ({ field, before: before[field] ?? null, after: after[field] ?? null }))
}

/** 数组字段（如权限码列表）拆成「新增 / 移除」，比整段对比好读。 */
export function listDelta(before, after) {
  if (!Array.isArray(before) && !Array.isArray(after)) return null
  const b = new Set((before || []).map(String))
  const a = new Set((after || []).map(String))
  return {
    added: [...a].filter((x) => !b.has(x)),
    removed: [...b].filter((x) => !a.has(x))
  }
}

export function formatValue(value) {
  if (value === null || value === undefined || value === '') return '∅'
  if (Array.isArray(value)) return value.length ? value.join(', ') : '[]'
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}

export function summarize(log, max = 3) {
  const en = lang.value === 'en'
  const rows = diffEntries(log)
  if (!rows.length) return '—'
  const head = rows.slice(0, max).map((r) => {
    const delta = listDelta(r.before, r.after)
    if (delta) {
      const parts = []
      if (delta.added.length) parts.push(`+${delta.added.length}`)
      if (delta.removed.length) parts.push(`-${delta.removed.length}`)
      return `${r.field}: ${parts.join(' ') || (en ? 'order only' : '顺序变化')}`
    }
    return `${r.field}: ${truncate(formatValue(r.before))} → ${truncate(formatValue(r.after))}`
  })
  const sep = en ? '; ' : '；'
  return rows.length > max
    ? `${head.join(sep)}${en ? `, ${rows.length} fields` : ` 等 ${rows.length} 项`}`
    : head.join(sep)
}

function truncate(s, n = 24) {
  return s.length > n ? `${s.slice(0, n)}…` : s
}

function isObject(v) {
  return v && typeof v === 'object' && !Array.isArray(v)
}
