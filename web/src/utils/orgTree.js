/** 部门树的纯函数：展开、裁剪、给下拉框打「不可选」标记。部门页和用户页共用。 */

export function flattenTree(nodes, acc = []) {
  for (const n of nodes || []) {
    acc.push(n)
    flattenTree(n.children, acc)
  }
  return acc
}

export function pruneTree(nodes, keep) {
  return (nodes || []).filter(keep).map((n) => ({ ...n, children: pruneTree(n.children, keep) }))
}

export function isActive(node) {
  return node?.status === 'ACTIVE'
}

/** path 等于 basePath 或在其之下（以 / 为边界，避免 /a 误匹配 /ab）。 */
export function isSelfOrDescendant(path, basePath) {
  return !!basePath && (path === basePath || String(path).startsWith(`${basePath}/`))
}

/**
 * 下拉候选：每个节点加 label 和 unselectable。
 * - activeOnly：停用部门不可选（作上级部门时用；后端也会拒绝）
 * - excludePath：排除自己和自己的子孙，避免成环
 */
export function toOptions(nodes, { activeOnly = false, excludePath = '' } = {}) {
  return (nodes || []).map((n) => ({
    ...n,
    label: isActive(n) ? n.name : `${n.name}（已停用）`,
    unselectable: (activeOnly && !isActive(n)) || isSelfOrDescendant(n.path, excludePath),
    children: toOptions(n.children, { activeOnly, excludePath })
  }))
}
