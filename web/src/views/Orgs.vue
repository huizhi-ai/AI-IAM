<template>
  <div class="page-shell fit">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'IAM org' : 'IAM组织' }}</h2>
        <p class="page-subtitle">{{ lang === 'en' ? 'Drag a person onto a department to add them there. They stay in their other departments until removed from a member chip.' : '把左侧的人拖到部门上即可加入。原来的部门还在，移出请点成员旁的 ×。' }}</p>
      </div>
      <div class="header-actions">
        <el-button v-if="adminCaps.platformAdmin" data-test="org-ding-import" @click="openImport('import')">{{ lang === 'en' ? 'Import from DingTalk' : '从钉钉导入' }}</el-button>
        <el-button type="primary" @click="openForm(null, null)">{{ lang === 'en' ? 'Add department' : '添加部门' }}</el-button>
      </div>
    </div>
    <div v-if="adminCaps.platformAdmin && pendingTotal" class="pending-banner">
      <span>{{ lang === 'en' ? `${pendingTotal} DingTalk changes waiting` : `${pendingTotal} 条钉钉变更待确认` }}</span>
      <button type="button" class="text-link" @click="openImport('changes')">{{ lang === 'en' ? 'Review' : '去处理' }}</button>
    </div>

    <div class="org-board">
      <aside class="people-panel">
        <div class="panel-head">
          <h3>{{ lang === 'en' ? 'People' : '人员' }}</h3>
          <span class="result-count">{{ visiblePeople.length }}</span>
        </div>
        <div class="panel-tools">
          <el-input v-model="peopleKeyword" :placeholder="lang === 'en' ? 'Search name or email' : '搜索姓名或邮箱'" clearable data-test="org-people-search" @input="onPeopleInput" @clear="clearPeopleSearch" />
        </div>
        <div v-loading="peopleSearching" class="people-list" data-test="org-people-list">
          <div
            v-for="u in visiblePeople"
            :key="u.id"
            :class="['person-row', { disabled: u.status !== 'ACTIVE', dragging: dragUserId === u.id }]"
            draggable="true"
            data-test="org-person"
            :title="lang === 'en' ? `Drag onto a department to add ${personName(u)}` : `拖到部门上，把${personName(u)}加入该部门`"
            @dragstart="onPersonDragStart($event, u)"
            @dragend="onPersonDragEnd"
          >
            <span class="person-icon" aria-hidden="true"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="3.2" /><path d="M6.5 19c.8-2.8 2.8-4.2 5.5-4.2s4.7 1.4 5.5 4.2" /></svg></span>
            <span class="person-copy">
              <span class="person-name">{{ personName(u) }}</span>
              <span class="person-meta">{{ deptSummary(u) }}</span>
            </span>
          </div>
          <el-empty v-if="!peopleSearching && !visiblePeople.length" :description="lang === 'en' ? 'No matching people' : '没有匹配的用户'" :image-size="64" />
        </div>
        <p v-if="!peopleKeyword.trim() && peopleTotal > users.length" class="hint foot">{{ lang === 'en' ? `Showing ${users.length} of ${peopleTotal}. Search to find more.` : `已加载 ${users.length} / ${peopleTotal} 人，输入关键字可继续搜索。` }}</p>
      </aside>

      <section v-loading="loading" class="tree-card">
        <div class="panel-head">
          <h3>{{ currentTenant?.name || (lang === 'en' ? 'IAM org' : 'IAM组织') }}</h3>
          <div class="panel-tools-inline">
            <el-checkbox v-model="showDisabled">{{ lang === 'en' ? 'Show disabled' : '显示已停用' }}</el-checkbox>
            <span class="result-count">
              <b>{{ activeCount }}</b> {{ lang === 'en' ? 'departments' : '个部门' }}<template v-if="disabledCount">{{ lang === 'en' ? `, ${disabledCount} disabled` : `，另有 ${disabledCount} 个已停用` }}</template>
            </span>
          </div>
        </div>
        <div class="panel-tools">
          <el-input v-model="deptKeyword" :placeholder="lang === 'en' ? 'Search department name or code' : '搜索部门名称或编码'" clearable data-test="org-dept-search" />
        </div>
        <div class="tree-scroll">
          <el-empty v-if="deptMiss" :description="lang === 'en' ? 'No matching departments' : '没有匹配的部门'" :image-size="64" />
          <el-tree
            v-else-if="treeData.length"
            ref="treeRef"
            :data="treeData"
            node-key="id"
            default-expand-all
            :expand-on-click-node="false"
            :filter-node-method="filterNode"
            :props="{ children: 'children', label: 'name' }"
          >
            <template #default="{ data }">
              <div
                v-if="data.nodeType === 'member'"
                class="member-row"
                draggable="true"
                data-test="org-member-chip"
                :title="lang === 'en' ? `Drag onto another department to also add ${personName(data.user)} there` : `拖到其他部门，把${personName(data.user)}也加入那里`"
                @dragstart.stop="onPersonDragStart($event, data.user)"
                @dragend="onPersonDragEnd"
              >
                <span class="person-icon" aria-hidden="true"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="3.2" /><path d="M6.5 19c.8-2.8 2.8-4.2 5.5-4.2s4.7 1.4 5.5 4.2" /></svg></span>
                <span class="member-name">{{ personName(data.user) }}</span>
                <el-popconfirm
                  :title="lang === 'en' ? `Remove ${personName(data.user)} from “${data.orgUnitName}”? The account stays.` : `把 ${personName(data.user)} 移出「${data.orgUnitName}」？账号仍保留。`"
                  :confirm-button-text="lang === 'en' ? 'Remove' : '移出'"
                  :cancel-button-text="lang === 'en' ? 'Cancel' : '取消'"
                  width="220"
                  @confirm="removeFromOrg({ id: data.orgUnitId, name: data.orgUnitName }, data.user)"
                >
                  <template #reference>
                    <button
                      type="button"
                      class="chip-remove"
                      draggable="false"
                      data-test="org-member-chip-remove"
                      :title="lang === 'en' ? 'Remove from this department' : '从该部门移出'"
                      @mousedown.stop
                      @click.stop
                    >×</button>
                  </template>
                </el-popconfirm>
              </div>
              <div
                v-else
                :class="['org-node', { disabled: data.status !== 'ACTIVE', 'drop-over': dropTargetId === data.id, 'drop-bad': dropDeniedId === data.id }]"
                data-test="org-drop"
                @dragover="onOrgDragOver($event, data)"
                @dragleave="onOrgDragLeave($event, data)"
                @drop="onOrgDrop($event, data)"
              >
                <div class="org-node-row">
                  <span class="folder" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <path v-if="data.depth === 0" d="M4 20V8l8-4 8 4v12M9 20v-6h6v6" />
                      <path v-else d="M3 7.5A2.5 2.5 0 0 1 5.5 5H9l2 2h7.5A2.5 2.5 0 0 1 21 9.5v8A2.5 2.5 0 0 1 18.5 20h-13A2.5 2.5 0 0 1 3 17.5z" /></svg>
                  </span>
                  <span class="org-name" :title="`${data.path} · ${data.code}`">{{ data.name }}</span>
                  <span class="quiet">{{ data.memberCount ?? 0 }} {{ lang === 'en' ? 'people' : '人' }}<template v-if="(data.totalMemberCount ?? 0) !== (data.memberCount ?? 0)"> · {{ lang === 'en' ? 'with children' : '含下级' }} {{ data.totalMemberCount }}</template></span>
                  <span v-if="data.dingDeptId" class="mark ok" :title="lang === 'en' ? 'Imported from DingTalk. Scheduled sync does not change this department.' : '从钉钉导入。定时同步不会改这个部门。'">{{ lang === 'en' ? 'DingTalk' : '钉钉导入' }}</span>
                  <span v-if="data.leaderUserId" class="mark warn">{{ lang === 'en' ? 'Lead' : '负责人' }} {{ leaderName(data.leaderUserId) }}</span>
                  <span v-if="data.status !== 'ACTIVE'" class="mark">{{ lang === 'en' ? 'Disabled' : '已停用' }}</span>
                  <button v-if="pendingCount(data.id)" type="button" class="ding-pending" @click.stop="openImport('changes')">{{ lang === 'en' ? 'DingTalk change' : '钉钉有变更' }}</button>
                  <span v-if="dropTargetId === data.id" class="drop-label">{{ lang === 'en' ? 'Drop to add' : '松手加入' }}</span>
                  <span v-else-if="dropDeniedId === data.id" class="drop-label bad">{{ dropDeniedText(data) }}</span>
                  <div v-if="data.status === 'ACTIVE'" class="org-actions">
                    <button type="button" class="text-link" @click.stop="openForm(null, data)">{{ lang === 'en' ? 'Add child' : '添加子部门' }}</button>
                    <button type="button" class="text-link" data-test="org-edit" @click.stop="openForm(data, null)">{{ lang === 'en' ? 'Edit' : '编辑' }}</button>
                    <button type="button" class="text-link danger" data-test="org-disable" @click.stop="disable(data)">{{ lang === 'en' ? 'Disable' : '停用' }}</button>
                  </div>
                  <div v-else class="org-actions always">
                    <button type="button" class="text-link ok" data-test="org-enable" @click.stop="enable(data)">{{ lang === 'en' ? 'Enable' : '启用' }}</button>
                  </div>
                </div>
              </div>
            </template>
          </el-tree>
          <el-empty v-else-if="!loading" :description="lang === 'en' ? 'No departments in this tenant yet' : '该租户还没有部门'" />
        </div>
      </section>
    </div>

    <DingTalkOrgImportDialog v-model="importVisible" :tenant-id="tenantId" :start="importStart" @changed="onTenantChange" />

    <el-dialog v-model="formVisible" :title="editing ? (lang === 'en' ? `Edit department · ${editing.name}` : `编辑部门 · ${editing.name}`) : (lang === 'en' ? 'Add department' : '添加部门')" width="480px">
      <el-form label-position="top">
        <el-form-item :label="lang === 'en' ? 'Department code' : '部门编码'" required>
          <el-input v-model="form.code" :placeholder="lang === 'en' ? 'e.g. sales-east' : '如 sales-east'" data-test="org-form-code" />
        </el-form-item>
        <el-form-item :label="lang === 'en' ? 'Department name' : '部门名称'" required>
          <el-input v-model="form.name" :placeholder="lang === 'en' ? 'e.g. Sales' : '如 销售部'" data-test="org-form-name" />
        </el-form-item>
        <el-form-item :label="lang === 'en' ? 'Parent department' : '上级部门'">
          <OrgUnitTreeSelect
            v-model="form.parentId"
            :tree="tree"
            active-only
            :exclude-path="editing?.path || ''"
            :placeholder="lang === 'en' ? 'None = top-level department' : '不选 = 顶级部门'"
            style="width: 100%"
            data-test="org-form-parent"
          />
        </el-form-item>
        <el-form-item :label="lang === 'en' ? 'Lead' : '负责人'">
          <el-select
            v-model="form.leaderUserId"
            filterable
            remote
            clearable
            :remote-method="searchUsers"
            :loading="userSearching"
            :placeholder="lang === 'en' ? 'Search by name or email' : '输入姓名或邮箱搜索'"
            style="width: 100%"
          >
            <el-option v-for="u in userOptions" :key="u.id" :label="`${u.displayName || u.username} (${u.email})`" :value="u.id" />
          </el-select>
        </el-form-item>
        <p v-if="editing" class="form-hint">
          {{ lang === 'en' ? 'Clearing the parent makes this a top-level department. Clearing the lead removes the lead. Child paths update when the code or parent changes. A disabled department cannot be a parent.' : '清空「上级部门」会移成顶级部门，清空「负责人」会取消负责人。改编码或上级时，子部门路径会一起更新。停用的部门不能作为上级。' }}
        </p>
        <el-form-item :label="lang === 'en' ? 'Sort order' : '排序'">
          <el-input-number v-model="form.sortOrder" :min="0" :step="1" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">{{ lang === 'en' ? 'Cancel' : '取消' }}</el-button>
        <el-button type="primary" :loading="saving" @click="submit">{{ lang === 'en' ? 'Save' : '保存' }}</el-button>
      </template>
    </el-dialog>

  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { adminCaps } from '../authCaps'
import DingTalkOrgImportDialog from '../components/orgs/DingTalkOrgImportDialog.vue'
import OrgUnitTreeSelect from '../components/orgs/OrgUnitTreeSelect.vue'
import { useTenantScope } from '../composables/useTenantScope'
import { pageQuery as keyword } from '../pageQuery'
import { lang } from '../i18n'
import { confirmThenRun } from '../utils/guardedAction'
import { fetchAllPages } from '../utils/fetchAllPages'
import { flattenTree as flatten, isActive, pruneTree as prune } from '../utils/orgTree'

const USER_PAGE_SIZE = 200

const { tenants, tenantId, initTenants, rememberTenant } = useTenantScope()
const tree = ref([])
const users = ref([])
const peopleTotal = ref(0)
const peopleKeyword = ref('')
const deptKeyword = ref(keyword.value || '')
const peopleHits = ref(null)
const peopleSearching = ref(false)
const dragUserId = ref(null)
const dragUser = ref(null)
const dropTargetId = ref(null)
const dropDeniedId = ref(null)
const assigning = ref(false)
let peopleTimer = null
const loading = ref(false)
const showDisabled = ref(false)
const treeRef = ref()
const formVisible = ref(false)
const importVisible = ref(false)
const importStart = ref('import')
const pendingByOrg = ref(new Map())
const pendingTotal = computed(() => [...pendingByOrg.value.values()].reduce((sum, n) => sum + n, 0))
const editing = ref(null)
const form = ref({})
const saving = ref(false)
const userOptions = ref([])
const userSearching = ref(false)
const currentTenant = computed(() => tenants.value.find((t) => t.id === tenantId.value))
const usersById = computed(() => new Map(users.value.map((u) => [u.id, u])))

const allNodes = computed(() => flatten(tree.value))
const activeCount = computed(() => allNodes.value.filter(isActive).length)
const disabledCount = computed(() => allNodes.value.length - activeCount.value)
const treeData = computed(() => attachMembers(showDisabled.value ? tree.value : prune(tree.value, isActive)))
const deptNodes = computed(() => flatten(treeData.value).filter((node) => node.nodeType !== 'member'))
const deptById = computed(() => new Map(deptNodes.value.map((node) => [node.id, node])))
const deptMiss = computed(() => {
  const kw = deptKeyword.value.trim().toLowerCase()
  return !!kw && !deptNodes.value.some((node) => deptHit(node, kw))
})
const membersByOrg = computed(() => {
  const map = new Map()
  for (const user of users.value) {
    for (const org of orgsOf(user)) {
      if (!map.has(org.orgUnitId)) map.set(org.orgUnitId, [])
      map.get(org.orgUnitId).push(user)
    }
  }
  return map
})
const visiblePeople = computed(() => {
  if (peopleHits.value) return peopleHits.value
  const kw = peopleKeyword.value.trim().toLowerCase()
  if (!kw) return users.value
  return users.value.filter((user) => personHaystack(user).includes(kw))
})

watch(keyword, (value) => { deptKeyword.value = value || '' })
watch([deptKeyword, treeData], () => applyDeptFilter())

function deptHit(node, kw) {
  if (node.nodeType === 'member') return false
  return node.name.toLowerCase().includes(kw) || String(node.code || '').toLowerCase().includes(kw)
}

function attachMembers(nodes) {
  return (nodes || []).map((node) => {
    const departments = attachMembers(node.children)
    const people = (membersByOrg.value.get(node.id) || []).map((user) => ({
      nodeType: 'member',
      id: `member:${node.id}:${user.id}`,
      parentId: node.id,
      user,
      orgUnitId: node.id,
      orgUnitName: node.name
    }))
    return { ...node, nodeType: 'dept', children: [...departments, ...people] }
  })
}

function applyDeptFilter() {
  nextTick(() => treeRef.value?.filter(deptKeyword.value.trim()))
}

function filterNode(value, data) {
  const kw = String(value || '').trim().toLowerCase()
  if (!kw) return true
  let current = data
  while (current) {
    if (deptHit(current, kw)) return true
    current = current.parentId ? deptById.value.get(current.parentId) : null
  }
  return false
}

function orgsOf(user) {
  return (user?.orgUnits || []).filter((org) => org.tenantId === tenantId.value)
}

function personName(user) {
  return user?.displayName || user?.username || user?.email || (lang.value === 'en' ? 'Unnamed' : '未命名')
}

function personHaystack(user) {
  return [user.displayName, user.username, user.email, user.phone].filter(Boolean).join(' ').toLowerCase()
}

function deptSummary(user) {
  const names = orgsOf(user).map((org) => org.name)
  return names.length ? names.join(lang.value === 'en' ? ', ' : '、') : (lang.value === 'en' ? 'No department' : '未分配部门')
}

function alreadyIn(user, node) {
  return orgsOf(user).some((org) => org.orgUnitId === node.id)
}

function dropDeniedText(node) {
  if (node.status !== 'ACTIVE') return lang.value === 'en' ? 'Disabled' : '已停用，不能加入'
  return lang.value === 'en' ? 'Already here' : '已在此部门'
}

function openImport(start) {
  importStart.value = start
  importVisible.value = true
}

function pendingCount(id) {
  return pendingByOrg.value.get(id) || 0
}

async function loadPending() {
  if (!adminCaps.value.platformAdmin || !tenantId.value) {
    pendingByOrg.value = new Map()
    return
  }
  try {
    const page = await api(`/api/v1/dingtalk/org-sync-admin/pending-changes?tenantId=${tenantId.value}&status=PENDING&size=200`)
    const map = new Map()
    for (const row of page?.items || []) {
      if (!row.orgUnitId) continue
      map.set(row.orgUnitId, (map.get(row.orgUnitId) || 0) + 1)
    }
    pendingByOrg.value = map
  }
  catch {
    pendingByOrg.value = new Map()
  }
}

function leaderName(id) {
  if (!id) return lang.value === 'en' ? 'Not set' : '未设置'
  const u = usersById.value.get(id)
  return u ? u.displayName || u.username || u.email : (lang.value === 'en' ? '(outside this tenant)' : '（非本租户用户）')
}

async function load({ silent = false } = {}) {
  if (!silent) loading.value = true
  try {
    tree.value = await api(`/api/v1/tenants/${tenantId.value}/org-units`)
    await nextTick()
    applyDeptFilter()
  }
  catch (e) {
    if (!silent) ElMessage.error(e.message)
  }
  finally {
    if (!silent) loading.value = false
  }
}

async function onTenantChange() {
  rememberTenant()
  peopleKeyword.value = ''
  peopleHits.value = null
  // 部门成员（树上的人名 chip）和人员列表都来自这份数据，必须拉全；只取第一页会让底层部门展开后看不到人。
  const [, all] = await Promise.all([
    load(),
    fetchAllPages((page) => api(`/api/v1/users?tenantId=${tenantId.value}&page=${page}&size=${USER_PAGE_SIZE}`))
      .catch(() => ({ items: [], total: 0 })),
    loadPending()
  ])
  users.value = all.items
  peopleTotal.value = all.total
}

function onPeopleInput() {
  clearTimeout(peopleTimer)
  const kw = peopleKeyword.value.trim()
  if (!kw) {
    peopleHits.value = null
    return
  }
  peopleTimer = setTimeout(() => searchPeople(kw), 250)
}

function clearPeopleSearch() {
  clearTimeout(peopleTimer)
  peopleHits.value = null
}

async function searchPeople(kw) {
  peopleSearching.value = true
  try {
    const page = await api(`/api/v1/users?tenantId=${tenantId.value}&keyword=${encodeURIComponent(kw)}&page=1&size=50`)
    if (peopleKeyword.value.trim() !== kw) return
    peopleHits.value = page?.items || []
  }
  catch {
    if (peopleKeyword.value.trim() === kw) peopleHits.value = []
  }
  finally {
    peopleSearching.value = false
  }
}

function onPersonDragStart(event, user) {
  dragUser.value = user
  dragUserId.value = user.id
  event.dataTransfer.effectAllowed = 'copy'
  event.dataTransfer.setData('text/plain', user.id)
}

function onPersonDragEnd() {
  dragUser.value = null
  dragUserId.value = null
  dropTargetId.value = null
  dropDeniedId.value = null
}

function onOrgDragOver(event, node) {
  if (!dragUser.value) return
  event.preventDefault()
  const denied = node.status !== 'ACTIVE' || alreadyIn(dragUser.value, node)
  event.dataTransfer.dropEffect = denied ? 'none' : 'copy'
  dropTargetId.value = denied ? null : node.id
  dropDeniedId.value = denied ? node.id : null
}

function onOrgDragLeave(event, node) {
  const next = event.relatedTarget
  if (next && event.currentTarget.contains(next)) return
  if (dropTargetId.value === node.id) dropTargetId.value = null
  if (dropDeniedId.value === node.id) dropDeniedId.value = null
}

async function onOrgDrop(event, node) {
  event.preventDefault()
  const user = dragUser.value
  dropTargetId.value = null
  dropDeniedId.value = null
  if (!user || assigning.value) return
  if (node.status !== 'ACTIVE') {
    ElMessage.warning(lang.value === 'en' ? `“${node.name}” is disabled` : `「${node.name}」已停用，不能加人`)
    return
  }
  if (alreadyIn(user, node)) {
    ElMessage.info(lang.value === 'en' ? `${personName(user)} is already in “${node.name}”` : `${personName(user)} 已在「${node.name}」`)
    return
  }
  assigning.value = true
  try {
    await api(`/api/v1/tenants/${tenantId.value}/org-units/${node.id}/members/${user.id}`, { method: 'PUT' })
    rememberMembership(user, node)
    ElMessage.success(lang.value === 'en' ? `Added ${personName(user)} to “${node.name}”` : `已把 ${personName(user)} 加入「${node.name}」`)
    await load({ silent: true })
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    assigning.value = false
  }
}

async function removeFromOrg(node, user) {
  try {
    await api(`/api/v1/tenants/${tenantId.value}/org-units/${node.id}/members/${user.id}`, { method: 'DELETE' })
    forgetMembership(user, node.id)
    ElMessage.success(lang.value === 'en' ? `Removed ${personName(user)} from “${node.name}”` : `已把 ${personName(user)} 移出「${node.name}」`)
    await load({ silent: true })
  }
  catch {
    // 错误已由 api 弹出
  }
}

function forgetMembership(user, orgUnitId) {
  const lists = [users.value]
  if (peopleHits.value) lists.push(peopleHits.value)
  const seen = new Set()
  for (const list of lists) {
    for (const item of list) {
      if (item.id !== user.id || seen.has(item)) continue
      seen.add(item)
      dropOrg(item, orgUnitId)
    }
  }
  if (!seen.has(user)) dropOrg(user, orgUnitId)
}

function dropOrg(user, orgUnitId) {
  if (!user.orgUnits) return
  user.orgUnits = user.orgUnits.filter((org) => !(org.orgUnitId === orgUnitId && org.tenantId === tenantId.value))
}

function rememberMembership(user, node) {
  const unit = {
    tenantId: tenantId.value,
    orgUnitId: node.id,
    code: node.code,
    name: node.name,
    path: node.path,
    status: node.status,
    primary: false
  }
  const targets = [user]
  const roster = users.value.find((item) => item.id === user.id)
  if (roster && roster !== user) targets.push(roster)
  else if (!roster) users.value.push(user)
  const hit = peopleHits.value?.find((item) => item.id === user.id)
  if (hit && hit !== user && hit !== roster) targets.push(hit)
  for (const target of targets) {
    if (!target.orgUnits) target.orgUnits = []
    if (target.orgUnits.some((org) => org.orgUnitId === node.id && org.tenantId === tenantId.value)) continue
    target.orgUnits.push({ ...unit })
  }
}

async function searchUsers(q) {
  userSearching.value = true
  try {
    const page = await api(`/api/v1/users?tenantId=${tenantId.value}&keyword=${encodeURIComponent(q || '')}&page=1&size=20`)
    userOptions.value = page?.items || []
  }
  catch {
    userOptions.value = []
  }
  finally {
    userSearching.value = false
  }
}

function openForm(node, parent) {
  editing.value = node
  form.value = node
    ? { code: node.code, name: node.name, parentId: node.parentId || null, leaderUserId: node.leaderUserId || null, sortOrder: node.sortOrder ?? 0 }
    : { code: '', name: '', parentId: parent?.id || null, leaderUserId: null, sortOrder: 0 }
  const leader = node?.leaderUserId && usersById.value.get(node.leaderUserId)
  userOptions.value = leader ? [leader] : users.value.slice(0, 20)
  formVisible.value = true
}

async function submit() {
  if (!form.value.code?.trim() || !form.value.name?.trim()) {
    ElMessage.warning(lang.value === 'en' ? 'Department code and name are required' : '部门编码和名称必填')
    return
  }
  const body = editing.value ? updateBody(editing.value, form.value) : { ...form.value, code: form.value.code.trim(), name: form.value.name.trim() }
  saving.value = true
  try {
    const base = `/api/v1/tenants/${tenantId.value}/org-units`
    if (editing.value) {
      await api(`${base}/${editing.value.id}`, { method: 'PUT', body: JSON.stringify(body) })
    }
    else {
      await api(base, { method: 'POST', body: JSON.stringify(body) })
    }
    formVisible.value = false
    ElMessage.success(editing.value ? (lang.value === 'en' ? 'Department saved' : '部门已保存') : (lang.value === 'en' ? 'Department created' : '部门已创建'))
    await load()
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    saving.value = false
  }
}

/**
 * 编辑提交体：后端 parentId / leaderUserId 为空表示「不改」，
 * 所以清空上级要显式 moveToRoot，清空负责人要显式 clearLeader。
 */
function updateBody(node, f) {
  const body = { code: f.code.trim(), name: f.name.trim(), sortOrder: f.sortOrder }
  if (f.parentId && f.parentId !== node.parentId) body.parentId = f.parentId
  if (!f.parentId && node.parentId) body.moveToRoot = true
  if (f.leaderUserId && f.leaderUserId !== node.leaderUserId) body.leaderUserId = f.leaderUserId
  if (!f.leaderUserId && node.leaderUserId) body.clearLeader = true
  return body
}

async function enable(node) {
  const done = await confirmThenRun({
    title: lang.value === 'en' ? 'Enable department' : '启用部门',
    message: lang.value === 'en'
      ? `Enable “${node.name}” again? If its parent is still disabled, enable the parent first.`
      : `重新启用部门「${node.name}」？上级部门仍停用时需要先启用上级。`,
    confirmText: lang.value === 'en' ? 'Enable' : '启用',
    type: 'info',
    failTitle: lang.value === 'en' ? 'Could not enable' : '无法启用',
    run: () => api(`/api/v1/tenants/${tenantId.value}/org-units/${node.id}/enable`, { method: 'POST', silentError: true })
  })
  if (done) {
    ElMessage.success(lang.value === 'en' ? 'Enabled' : '已启用')
    await load()
  }
}

async function disable(node) {
  const children = flatten(node.children).filter(isActive).length
  try {
    await ElMessageBox.confirm(
      lang.value === 'en'
        ? `Disable “${node.name}”${children ? ` (${children} active child departments still need attention)` : ''}? You can show disabled departments and enable it again.`
        : `停用部门「${node.name}」${children ? `（它下面还有 ${children} 个启用中的子部门，需要另外处理）` : ''}？停用后可勾选「显示已停用」再启用。`,
      lang.value === 'en' ? 'Disable department' : '确认停用',
      { type: 'warning', confirmButtonText: lang.value === 'en' ? 'Disable' : '停用', cancelButtonText: lang.value === 'en' ? 'Cancel' : '取消' }
    )
  }
  catch {
    return
  }
  try {
    await api(`/api/v1/tenants/${tenantId.value}/org-units/${node.id}`, { method: 'DELETE' })
    ElMessage.success(lang.value === 'en' ? 'Disabled' : '已停用')
    await load()
  }
  catch {
    // 错误已由 api 弹出
  }
}

onMounted(async () => {
  if (await initTenants()) await onTenantChange()
})
</script>

<style scoped>
.fit { flex: 1; min-height: 0; }
.header-actions { display: flex; gap: 8px; }
.org-board {
  flex: 1; min-height: 0;
  display: grid; grid-template-columns: 300px minmax(0, 1fr); gap: 16px; align-items: stretch;
}
.people-panel, .tree-card {
  display: flex; flex-direction: column; min-width: 0; min-height: 0; overflow: hidden;
  background: #fff; border: 1px solid var(--iam-border); border-radius: 8px;
}
.panel-head {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  height: 52px; padding: 0 16px; box-sizing: border-box;
  border-bottom: 1px solid var(--iam-border-light); flex: none;
}
.panel-head h3 { margin: 0; font-size: 16px; font-weight: 500; color: #202124; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.panel-tools { padding: 12px 12px 4px; flex: none; }
.panel-tools-inline { display: flex; align-items: center; gap: 16px; flex: none; }
.result-count { font-size: 12.5px; color: #5f6368; white-space: nowrap; }
.result-count b { color: #202124; font-weight: 500; }
.people-list, .tree-scroll { flex: 1; min-height: 0; overflow: auto; }
.people-list { display: flex; flex-direction: column; padding: 8px 8px 12px; }
.person-row { display: flex; align-items: flex-start; gap: 6px; min-height: 28px; padding: 4px 6px; border-radius: 8px; cursor: grab; }
.person-row:hover { background: #f8f9fa; }
.person-row.dragging { background: #e8f0fe; }
.person-row.disabled { opacity: .55; }
.person-row .person-icon { margin-top: 2px; }
.person-copy { min-width: 0; display: flex; flex-direction: column; }
.person-name { font-size: 13px; font-weight: 500; color: #202124; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.person-meta { font-size: 12px; color: #5f6368; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.hint { margin: 0; font-size: 12px; color: #5f6368; line-height: 1.45; }
.pending-banner { display: flex; align-items: center; gap: 12px; margin: -8px 0 12px; padding: 8px 14px; background: #fef7e0; color: #b06000; border-radius: 8px; font-size: 13px; }
.ding-pending { border: 0; background: #fef7e0; color: #b06000; border-radius: 10px; height: 20px; padding: 0 8px; font-size: 11px; cursor: pointer; }
.hint.foot { padding: 8px 16px 12px; border-top: 1px solid var(--iam-border-light); flex: none; }
.tree-scroll { padding: 8px 8px 12px; }
.tree-card :deep(.el-tree) { background: transparent; --el-tree-node-hover-bg-color: transparent; }
.tree-card :deep(.el-tree-node:focus > .el-tree-node__content) { background: transparent; }
.tree-card :deep(.el-tree-node__content) {
  height: auto; align-items: flex-start; padding: 0; background: transparent !important; border-radius: 8px;
}
.tree-card :deep(.el-tree-node__content > .el-tree-node__expand-icon) { color: #5f6368; padding: 7px 4px 0; }
.tree-card :deep(.el-tree-node__expand-icon.is-leaf) { color: transparent; }
.org-node { flex: 1; display: flex; flex-direction: column; min-width: 0; padding: 1px 4px 1px 0; border-radius: 8px; }
.org-node.disabled { opacity: .62; }
.org-node.drop-over { background: #e8f0fe; }
.org-node.drop-bad { background: #fce8e6; }
.org-node-row { position: relative; display: flex; align-items: center; gap: 6px; min-width: 0; min-height: 28px; padding: 0 6px; border-radius: 8px; }
.org-node-row:hover { background: #f8f9fa; }
.org-node.drop-over .org-node-row:hover, .org-node.drop-bad .org-node-row:hover { background: transparent; }
.folder, .person-icon { flex: none; width: 16px; height: 16px; color: #5f6368; }
.folder svg, .person-icon svg { width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linejoin: round; stroke-linecap: round; }
.person-icon svg { stroke-width: 1.6; }
.org-node.drop-over .folder { color: #1a73e8; }
.org-name, .member-name { color: #202124; font-size: 13px; }
.org-name { font-weight: 500; }
.quiet { color: #5f6368; font-size: 12px; }
.mark { flex: none; height: 20px; padding: 0 6px; border-radius: 10px; background: #f1f3f4; color: #5f6368; font-size: 11px; line-height: 20px; }
.mark.ok { background: #e6f4ea; color: #137333; }
.mark.warn { background: #fef7e0; color: #b06000; }
.org-actions {
  position: absolute; right: 4px; top: 0; height: 28px; display: inline-flex; align-items: center; gap: 10px;
  padding-left: 28px; background: linear-gradient(90deg, rgba(248, 249, 250, 0), #f8f9fa 16px);
  opacity: 0; pointer-events: none;
}
.org-node.drop-over .org-actions { background: linear-gradient(90deg, rgba(232, 240, 254, 0), #e8f0fe 16px); }
.org-node.drop-bad .org-actions { background: linear-gradient(90deg, rgba(252, 232, 230, 0), #fce8e6 16px); }
.org-node-row:hover .org-actions, .org-node-row:focus-within .org-actions, .org-actions.always { opacity: 1; pointer-events: auto; }
.text-link { padding: 0; border: 0; background: transparent; color: #1a73e8; font: inherit; font-size: 13px; font-weight: 500; cursor: pointer; }
.text-link:hover { text-decoration: underline; }
.text-link.danger { color: #d93025; }
.text-link.ok { color: #188038; }
.member-row { flex: 1; display: flex; align-items: center; gap: 6px; min-width: 0; min-height: 28px; padding: 0 6px; border-radius: 8px; cursor: grab; }
.member-row:hover { background: #f8f9fa; }
.chip-remove {
  margin-left: auto; opacity: 0; border: 0; background: transparent; color: #5f6368; cursor: pointer;
  width: 16px; height: 16px; border-radius: 50%; padding: 0; line-height: 14px; font-size: 13px;
}
.member-row:hover .chip-remove, .member-row:focus-within .chip-remove { opacity: 1; }
.chip-remove:hover { background: #fce8e6; color: #d93025; }
.drop-label { font-size: 12px; color: #1a73e8; font-weight: 500; }
.drop-label.bad { color: #d93025; }
.form-hint { margin: 0 0 12px; font-size: 12px; line-height: 1.5; color: #5f6368; }
@media (max-width: 960px) {
  .fit { flex: none; }
  .org-board { grid-template-columns: 1fr; }
  .people-panel, .tree-card { height: auto; overflow: visible; }
  .people-list { flex: none; max-height: 280px; }
  .tree-scroll { flex: none; overflow: visible; }
}
</style>
