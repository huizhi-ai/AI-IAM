/**
 * 「钉钉导入组织架构」的纯函数：组织树、勾选（全选 / 反选）、右侧导入预览分组、导入请求。
 * 不依赖 Vue，便于 node --test 单测。
 */

export const deptKey = (id) => `d:${id}`
export const userKey = (deptId, userid) => `u:${deptId}:${userid}`

/** 钉钉部门 + 员工 → el-tree 数据；同一人在多个部门时每个部门下各出现一次。 */
export function buildDingTree(depts, users) {
  const byId = new Map()
  for (const d of depts || []) {
    byId.set(d.dingDeptId, {
      key: deptKey(d.dingDeptId),
      type: 'dept',
      dingDeptId: d.dingDeptId,
      parentDingDeptId: d.parentDingDeptId,
      label: d.name,
      dept: d,
      order: d.order ?? 0,
      childDepts: [],
      users: []
    })
  }
  for (const u of users || []) {
    for (const deptId of u.deptIds || []) {
      const node = byId.get(deptId)
      if (!node) continue
      node.users.push({
        key: userKey(deptId, u.dingUserid),
        type: 'user',
        dingUserid: u.dingUserid,
        deptId,
        label: u.name,
        leader: (u.leaderDeptIds || []).includes(deptId),
        user: u
      })
    }
  }
  const roots = []
  for (const node of byId.values()) {
    const parent = node.parentDingDeptId != null ? byId.get(node.parentDingDeptId) : null
    if (parent && parent !== node) parent.childDepts.push(node)
    else roots.push(node)
  }
  const finish = (node) => {
    node.childDepts.sort((a, b) => a.order - b.order || a.dingDeptId - b.dingDeptId)
    node.users.sort((a, b) => Number(b.leader) - Number(a.leader) || String(a.label).localeCompare(String(b.label), 'zh'))
    node.childDepts.forEach(finish)
    node.children = [...node.childDepts, ...node.users]
    node.totalUsers = node.users.length + node.childDepts.reduce((s, c) => s + c.totalUsers, 0)
    return node
  }
  return roots.sort((a, b) => a.order - b.order || a.dingDeptId - b.dingDeptId).map(finish)
}

export function collectKeys(nodes, type, acc = []) {
  for (const n of nodes || []) {
    if (!type || n.type === type) acc.push(n.key)
    collectKeys(n.children, type, acc)
  }
  return acc
}

/** 反选：只对员工叶子取反（部门勾选状态由 el-tree 按子节点自动推导）。 */
export function invertUserKeys(allUserKeys, checkedKeys) {
  const checked = new Set(checkedKeys || [])
  return (allUserKeys || []).filter((k) => !checked.has(k))
}

/**
 * 勾选结果 → 预览分组（每个钉钉部门一组）。existing 是已有预览，会合并（不丢已改的名字/上级）。
 * checkedNodes：el-tree getCheckedNodes() 的结果（含部门和员工）。
 */
export function mergePreview(existing, checkedNodes, deptsById) {
  const groups = new Map((existing || []).map((g) => [g.dingDeptId, { ...g, users: [...g.users] }]))
  const ensure = (deptId) => {
    if (!groups.has(deptId)) {
      const d = deptsById.get(deptId) || { dingDeptId: deptId, name: String(deptId) }
      groups.set(deptId, {
        dingDeptId: deptId,
        dingName: d.name,
        dingParentDeptId: d.parentDingDeptId ?? null,
        name: d.name,
        importedOrgUnitId: d.importedOrgUnitId || null,
        importedOrgUnitName: d.importedOrgUnitName || null,
        mode: d.importedOrgUnitId ? 'LINK' : 'CREATE',
        targetOrgUnitId: d.importedOrgUnitId || null,
        parentType: 'root',
        parentOrgUnitId: null,
        parentDingDeptId: null,
        users: []
      })
    }
    return groups.get(deptId)
  }
  for (const n of checkedNodes || []) {
    if (n.type === 'dept') ensure(n.dingDeptId)
    if (n.type === 'user') {
      const g = ensure(n.deptId)
      if (!g.users.some((u) => u.dingUserid === n.dingUserid)) g.users.push({ ...n.user })
    }
  }
  // 上级钉钉部门也在预览里：默认挂到它下面（保持钉钉层级）；上级被移出预览则回到顶级
  for (const g of groups.values()) {
    const parentInPreview = g.dingParentDeptId != null && groups.has(g.dingParentDeptId)
    if (g.parentType === 'root' && parentInPreview) {
      g.parentType = 'import'
      g.parentDingDeptId = g.dingParentDeptId
    }
    if (g.parentType === 'import' && !groups.has(g.parentDingDeptId)) {
      g.parentType = 'root'
      g.parentDingDeptId = null
    }
  }
  return orderGroups([...groups.values()])
}

/** 上级在前（与后端处理顺序一致），同层按钉钉部门 id。 */
export function orderGroups(groups) {
  const byId = new Map(groups.map((g) => [g.dingDeptId, g]))
  const depth = (g, seen = new Set()) => {
    if (g.parentType !== 'import' || !byId.has(g.parentDingDeptId) || seen.has(g.dingDeptId)) return 0
    seen.add(g.dingDeptId)
    return 1 + depth(byId.get(g.parentDingDeptId), seen)
  }
  return [...groups].sort((a, b) => depth(a) - depth(b) || a.dingDeptId - b.dingDeptId)
}

export function removeGroup(groups, dingDeptId) {
  const rest = groups.filter((g) => g.dingDeptId !== dingDeptId).map((g) => ({ ...g }))
  for (const g of rest) {
    if (g.parentType === 'import' && g.parentDingDeptId === dingDeptId) {
      g.parentType = 'root'
      g.parentDingDeptId = null
    }
  }
  return rest
}

/** 预览分组 → 树。parentType=import 且上级也在预览里时嵌套，人员挂在所属部门下。 */
export function buildPreviewTree(groups) {
  const nodes = (groups || []).map((g) => ({
    type: 'dept',
    dingDeptId: g.dingDeptId,
    group: g,
    children: []
  }))
  const byId = new Map(nodes.map((n) => [n.dingDeptId, n]))
  const roots = []
  for (const node of nodes) {
    const parentId = node.group.parentType === 'import' ? node.group.parentDingDeptId : null
    const parent = parentId != null ? byId.get(parentId) : null
    if (parent && parent !== node) parent.children.push(node)
    else roots.push(node)
  }
  const finish = (node) => {
    const depts = node.children.filter((child) => child.type === 'dept')
    depts.forEach(finish)
    const people = (node.group.users || []).map((user) => ({
      type: 'user',
      dingUserid: user.dingUserid,
      deptId: node.dingDeptId,
      user,
      label: user.name || user.dingUserid
    }))
    node.children = [...depts, ...people]
    return node
  }
  return roots.map(finish)
}

/** 把人员从原部门移到目标部门。同一个人已在目标部门时只从原部门去掉。 */
export function movePreviewUser(groups, fromDeptId, userid, toDeptId) {
  if (fromDeptId === toDeptId) return groups
  const next = (groups || []).map((g) => ({ ...g, users: [...(g.users || [])] }))
  const from = next.find((g) => g.dingDeptId === fromDeptId)
  const to = next.find((g) => g.dingDeptId === toDeptId)
  if (!from || !to) return groups
  const index = from.users.findIndex((u) => u.dingUserid === userid)
  if (index < 0) return groups
  const [user] = from.users.splice(index, 1)
  if (!to.users.some((u) => u.dingUserid === userid)) to.users.push(user)
  return next
}

function previewDescendant(groups, ancestorId, deptId, seen = new Set()) {
  if (ancestorId === deptId || seen.has(deptId)) return ancestorId === deptId
  seen.add(deptId)
  const node = (groups || []).find((g) => g.dingDeptId === deptId)
  if (!node || node.parentType !== 'import' || node.parentDingDeptId == null) return false
  return previewDescendant(groups, ancestorId, node.parentDingDeptId, seen)
}

/** 拖部门改上级。parentDingDeptId 为空 = 顶级。成环或拖到自己下面时原样返回。 */
export function reparentPreview(groups, deptId, parentDingDeptId) {
  if (deptId === parentDingDeptId) return groups
  if (parentDingDeptId != null && previewDescendant(groups, deptId, parentDingDeptId)) return groups
  return (groups || []).map((g) => {
    if (g.dingDeptId !== deptId || g.importedOrgUnitId) return g
    if (parentDingDeptId == null) return { ...g, parentType: 'root', parentDingDeptId: null }
    return { ...g, parentType: 'import', parentDingDeptId, mode: g.local ? 'CREATE' : g.mode }
  })
}

/** 在预览里新加一个不对应钉钉部门的 IAM 部门。临时编号为负数，只用于这次请求里的上下级。 */
export function addPreviewDepartment(groups, parentDingDeptId, name = '新部门') {
  const list = groups || []
  const localId = list.reduce((min, g) => Math.min(min, Number(g.dingDeptId) || 0), 0) - 1
  const parentOk = parentDingDeptId != null && list.some((g) => g.dingDeptId === parentDingDeptId)
  const label = (name || '').trim() || '新部门'
  return orderGroups([...list, {
    dingDeptId: localId < 0 ? localId : -1,
    local: true,
    dingName: label,
    dingParentDeptId: null,
    name: label,
    importedOrgUnitId: null,
    importedOrgUnitName: null,
    mode: 'CREATE',
    targetOrgUnitId: null,
    parentType: parentOk ? 'import' : 'root',
    parentOrgUnitId: null,
    parentDingDeptId: parentOk ? parentDingDeptId : null,
    users: []
  }])
}

/** 预览 → POST /import 请求体。 */
export function toImportRequest(tenantId, groups, initialPassword) {
  return {
    tenantId,
    initialPassword: initialPassword || null,
    units: groups.map((g) => ({
      dingDeptId: g.dingDeptId,
      manual: !!g.local,
      mode: g.mode,
      name: g.mode === 'CREATE' ? (g.name || '').trim() || null : null,
      parentOrgUnitId: g.mode === 'CREATE' && g.parentType === 'org' ? g.parentOrgUnitId || null : null,
      parentDingDeptId: g.mode === 'CREATE' && g.parentType === 'import' ? g.parentDingDeptId : null,
      targetOrgUnitId: g.mode === 'LINK' ? g.targetOrgUnitId : null,
      dingUserids: g.users.map((u) => u.dingUserid)
    }))
  }
}

/** 本次会新建账号的人数（IAM 里没匹配到、也没有问题标记的）。 */
export function countNewAccounts(groups) {
  const ids = new Set()
  for (const g of groups || []) {
    for (const u of g.users) if (!u.iamUserId && !u.problem) ids.add(u.dingUserid)
  }
  return ids.size
}

/** 预览里能发现的问题（提交前提示）。 */
export function validatePreview(groups) {
  const errors = []
  for (const g of groups || []) {
    const name = g.dingName || g.name || ''
    if (g.mode === 'CREATE' && !(g.name || '').trim()) errors.push({ code: 'need-name', name })
    if (g.mode === 'LINK' && !g.targetOrgUnitId) errors.push({ code: 'need-target', name })
    if (g.mode === 'CREATE' && g.parentType === 'org' && !g.parentOrgUnitId) errors.push({ code: 'need-parent', name })
  }
  return errors
}

/** 钉钉树上的问题标记。后端文案是中文，英文界面在这里对上已知的两句。 */
export function formatDingProblem(problem, language) {
  if (!problem || language !== 'en') return problem || ''
  const multi = /^邮箱 (.+) 对应多个 IAM 用户$/.exec(problem)
  if (multi) return `Email ${multi[1]} matches more than one IAM user`
  if (problem === '钉钉里没有邮箱，无法新建 IAM 账号') return 'No DingTalk email, so no IAM account can be created'
  return problem
}
