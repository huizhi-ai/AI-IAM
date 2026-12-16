/**
 * 角色功能权限的纯计算逻辑（不依赖 Vue / 接口），方便复用和单测。
 * 一个角色对某个权限码的来源有三种：直接授予、来自权限组、继承自父角色。
 * 只有“直接授予”可以在矩阵里勾选修改，另外两种只读展示。
 */

export const MATRIX_KINDS = ['MENU', 'BUTTON']

const MODULE_LABELS = {
  home: '工作台',
  tasks: '任务',
  records: '记录',
  template: '模版管理',
  sys: '系统设置'
}

/** 权限是否属于指定应用（按 permissions.appCode === apps.code）。无 appCode 时不限。 */
export function matchesAppCode(permissionOrCode, appCode, permissionByCode) {
  if (!appCode) return true
  if (permissionOrCode && typeof permissionOrCode === 'object') {
    return permissionOrCode.appCode === appCode
  }
  const p = permissionByCode?.get(permissionOrCode)
  if (p) return p.appCode === appCode
  // 无目录信息时：套餐 code 与应用编码对齐的兜底
  const c = String(permissionOrCode || '')
  return c === appCode || c.startsWith(`${appCode}.`)
}

/** 应用角色只展示本应用 MENU/BUTTON/非特权 SCOPE；租户全局角色（无 appCode）展示全部。 */
export function filterPermissionsForApp(permissions, appCode, kinds = MATRIX_KINDS) {
  const kindSet = kinds instanceof Set ? kinds : new Set(kinds)
  return (permissions || []).filter((p) =>
    kindSet.has(p.kind)
    && !(p.kind === 'SCOPE' && p.privilegedMachineOnly)
    && matchesAppCode(p, appCode))
}

/**
 * 套餐是否属于该应用：有成员则全部成员的 appCode 须一致；空套餐则看套餐 code。
 */
export function filterGroupsForApp(groups, appCode, permissionByCode) {
  if (!appCode) return groups || []
  return (groups || []).filter((g) => {
    const codes = g.permissionCodes || []
    if (!codes.length) return matchesAppCode(g.code, appCode, permissionByCode)
    return codes.every((c) => matchesAppCode(c, appCode, permissionByCode))
  })
}

/** 取某应用下、指定类型的权限码，并按模块分组；MENU 排在 BUTTON 前面。 */
export function groupPermissionsByModule(permissions, appCode, kinds = MATRIX_KINDS) {
  const modules = new Map()
  const head = appCode ? `${appCode}.` : ''
  permissions
    .filter((p) =>
      (!appCode || p.appCode === appCode)
      && kinds.includes(p.kind)
      && !(p.kind === 'SCOPE' && p.privilegedMachineOnly))
    .sort((a, b) => kindRank(a.kind, kinds) - kindRank(b.kind, kinds) || a.code.localeCompare(b.code))
    .forEach((p) => {
      const rest = head && p.code.startsWith(head) ? p.code.slice(head.length) : p.code
      const key = rest.split('.')[0] || rest
      if (!modules.has(key)) {
        modules.set(key, { key, label: MODULE_LABELS[key] || key, items: [] })
      }
      modules.get(key).items.push(p)
    })
  return [...modules.values()]
}

function kindRank(kind, kinds = MATRIX_KINDS) {
  const i = kinds.indexOf(kind)
  return i < 0 ? kinds.length : i
}

/**
 * 计算某个角色每个权限码的只读来源（权限组 / 继承），不含直接授予。
 * 返回 Map<code, string>，值是给人看的来源说明。
 */
export function inheritedSources(role, rolesById, groupsByCode) {
  const sources = new Map()
  const visited = new Set()
  let current = role
  let depth = 0
  while (current && !visited.has(current.id)) {
    visited.add(current.id)
    const viaParent = depth > 0 ? `继承自 ${current.code}` : null
    if (viaParent) {
      for (const code of current.permissionCodes || []) {
        if (!sources.has(code)) sources.set(code, viaParent)
      }
    }
    for (const groupCode of current.permissionGroupCodes || []) {
      const group = groupsByCode.get(groupCode)
      for (const code of group?.permissionCodes || []) {
        if (!sources.has(code)) {
          sources.set(code, viaParent ? `${viaParent}（权限组 ${groupCode}）` : `权限组 ${groupCode}`)
        }
      }
    }
    current = current.includesRoleId ? rolesById.get(current.includesRoleId) : null
    depth++
  }
  return sources
}

/**
 * 保存时要提交的直接权限码：保留矩阵外（例如 API/SCOPE、其他应用）的原有直接码，
 * 矩阵内的以勾选结果为准。后端是整体替换语义，所以必须带上矩阵外的码。
 */
export function buildDirectCodes(originalDirect, matrixCodes, checkedInMatrix) {
  const inMatrix = new Set(matrixCodes)
  const kept = (originalDirect || []).filter((c) => !inMatrix.has(c))
  return [...new Set([...kept, ...checkedInMatrix])].sort()
}

export function sameCodes(a, b) {
  const left = a || []
  const right = b || []
  if (left.length !== right.length) return false
  const s = new Set(left)
  return right.every((c) => s.has(c))
}
