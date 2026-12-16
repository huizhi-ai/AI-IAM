import test from 'node:test'
import assert from 'node:assert/strict'
import {
  buildDingTree, collectKeys, invertUserKeys, mergePreview, removeGroup, toImportRequest, countNewAccounts,
  validatePreview, userKey, buildPreviewTree, movePreviewUser, reparentPreview, addPreviewDepartment, formatDingProblem
} from './dingtalkImport.js'

const depts = [
  { dingDeptId: 1, parentDingDeptId: null, name: 'Demo', order: 0 },
  { dingDeptId: 30, parentDingDeptId: 1, name: 'AI创新部', order: 2 },
  { dingDeptId: 31, parentDingDeptId: 30, name: 'AI产品组', order: 1 },
  { dingDeptId: 20, parentDingDeptId: 1, name: '销售部', order: 1, importedOrgUnitId: 'ou-20', importedOrgUnitName: '测试-销售' }
]
const users = [
  { dingUserid: 'a', name: '张三', deptIds: [30], leaderDeptIds: [30], iamUserId: 'iam-a' },
  { dingUserid: 'b', name: '李四', deptIds: [30, 31] },
  { dingUserid: 'c', name: '王五', deptIds: [31], problem: '钉钉里没有邮箱' },
  { dingUserid: 'd', name: '赵六', deptIds: [20] }
]
const deptsById = new Map(depts.map((d) => [d.dingDeptId, d]))

test('tree nests departments and lists people (multi-dept people appear in each dept)', () => {
  const tree = buildDingTree(depts, users)
  assert.equal(tree.length, 1)
  const root = tree[0]
  assert.deepEqual(root.children.map((n) => n.label), ['销售部', 'AI创新部'])
  const ai = root.children[1]
  assert.deepEqual(ai.children.map((n) => n.label), ['AI产品组', '张三', '李四'])
  assert.equal(ai.totalUsers, 4)
  assert.equal(collectKeys(tree, 'user').length, 5)
})

test('invert toggles only people', () => {
  const tree = buildDingTree(depts, users)
  const all = collectKeys(tree, 'user')
  const inverted = invertUserKeys(all, [userKey(30, 'a'), 'd:30'])
  assert.equal(inverted.length, 4)
  assert.ok(!inverted.includes(userKey(30, 'a')))
})

test('preview groups by dept, keeps DingTalk hierarchy, defaults LINK for already imported depts', () => {
  const tree = buildDingTree(depts, users)
  const ai = tree[0].children[1]
  const sales = tree[0].children[0]
  const checked = [ai, ...ai.children, ...ai.children[0].children, sales.children[0]]
  const groups = mergePreview([], checked, deptsById)
  assert.deepEqual(groups.map((g) => g.dingDeptId), [20, 30, 31])
  const g31 = groups.find((g) => g.dingDeptId === 31)
  assert.equal(g31.parentType, 'import')
  assert.equal(g31.parentDingDeptId, 30)
  const g20 = groups.find((g) => g.dingDeptId === 20)
  assert.equal(g20.mode, 'LINK')
  assert.equal(g20.targetOrgUnitId, 'ou-20')
  assert.equal(countNewAccounts(groups), 2) // b, d（c 有问题，a 已有账号）

  groups.find((g) => g.dingDeptId === 30).name = '测试环境-AI创新部'
  const again = mergePreview(groups, [ai.children[1]], deptsById)
  assert.equal(again.find((g) => g.dingDeptId === 30).name, '测试环境-AI创新部')
  assert.equal(again.find((g) => g.dingDeptId === 30).users.length, 2)

  const removed = removeGroup(again, 30)
  assert.equal(removed.find((g) => g.dingDeptId === 31).parentType, 'root')
})

test('import request carries renamed names, parents and selected people only', () => {
  const groups = [
    { dingDeptId: 30, dingName: 'AI创新部', name: ' 测试环境-AI ', mode: 'CREATE', parentType: 'org', parentOrgUnitId: 'ou-test', users: [{ dingUserid: 'a' }] },
    { dingDeptId: 31, dingName: 'AI产品组', name: 'AI产品组', mode: 'CREATE', parentType: 'import', parentDingDeptId: 30, users: [] },
    { dingDeptId: 20, dingName: '销售部', mode: 'LINK', targetOrgUnitId: 'ou-20', parentType: 'root', users: [{ dingUserid: 'd' }] }
  ]
  const req = toImportRequest('t1', groups, 'pw')
  assert.equal(req.units[0].name, '测试环境-AI')
  assert.equal(req.units[0].parentOrgUnitId, 'ou-test')
  assert.equal(req.units[1].parentDingDeptId, 30)
  assert.equal(req.units[1].parentOrgUnitId, null)
  assert.equal(req.units[2].targetOrgUnitId, 'ou-20')
  assert.equal(req.units[2].name, null)
  assert.deepEqual(validatePreview(groups), [])
  assert.equal(validatePreview([{ dingName: 'X', mode: 'LINK', users: [] }]).length, 1)
})

test('preview tree nests imported parents and keeps people under their department', () => {
  const groups = [
    { dingDeptId: 30, name: 'AI', parentType: 'root', users: [{ dingUserid: 'a', name: '张三' }] },
    { dingDeptId: 31, name: '产品组', parentType: 'import', parentDingDeptId: 30, users: [] }
  ]
  const tree = buildPreviewTree(groups)
  assert.equal(tree.length, 1)
  assert.equal(tree[0].children[0].dingDeptId, 31)
  assert.equal(tree[0].children[1].label, '张三')
})

test('dragging a person moves them, and a new department can parent another', () => {
  let groups = [
    { dingDeptId: 30, name: 'AI', parentType: 'root', mode: 'CREATE', users: [{ dingUserid: 'a', name: '张三' }] }
  ]
  groups = addPreviewDepartment(groups, 30)
  const created = groups.find((g) => g.local)
  assert.ok(created.dingDeptId < 0)
  assert.equal(created.parentDingDeptId, 30)
  groups = movePreviewUser(groups, 30, 'a', created.dingDeptId)
  assert.equal(groups.find((g) => g.dingDeptId === 30).users.length, 0)
  assert.equal(groups.find((g) => g.local).users[0].dingUserid, 'a')
  const stuck = reparentPreview(groups, 30, created.dingDeptId)
  assert.equal(stuck.find((g) => g.dingDeptId === 30).parentType, 'root')
  const req = toImportRequest('t1', groups, null)
  assert.equal(req.units.find((u) => u.manual).name, '新部门')
  assert.deepEqual(req.units.find((u) => u.manual).dingUserids, ['a'])
  const named = addPreviewDepartment([], null, 'New department')
  assert.equal(named[0].name, 'New department')
  assert.equal(formatDingProblem('钉钉里没有邮箱，无法新建 IAM 账号', 'en'), 'No DingTalk email, so no IAM account can be created')
  assert.equal(formatDingProblem('邮箱 a@b.c 对应多个 IAM 用户', 'zh'), '邮箱 a@b.c 对应多个 IAM 用户')
})
