<template>
  <div class="page-shell" :class="{ 'roles-fit': !!selected }">
    <div class="page-header">
      <div class="page-header-copy">
        <button v-if="selected" type="button" class="back" :aria-label="tx('返回角色列表', 'Back to roles')" @click="backToList">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M19 12H5M11 6 5 12l6 6" /></svg>
        </button>
        <div class="page-heading">
          <h2>{{ selected ? selected.name : (lang === 'en' ? 'Roles' : '角色') }}</h2>
          <p class="page-subtitle">{{ selected
            ? (selected.description || tx('设置数据范围和功能权限。', 'Set data scope and permissions.'))
            : tx('这个租户的角色。点开后再设置数据范围和功能权限。', 'Roles in this tenant. Open one to set its data scope and permissions.') }}</p>
        </div>
      </div>
      <div class="header-actions">
        <template v-if="selected">
          <el-button :disabled="readOnly" @click="openForm(selected)">{{ tx('编辑资料', 'Edit details') }}</el-button>
          <el-tooltip :disabled="!selected.builtin" :content="tx('系统内置角色，不能删除', 'Built-in roles cannot be deleted')" placement="top">
            <span>
              <el-button :disabled="selected.builtin" data-test="role-delete" @click="removeRole">{{ tx('删除', 'Delete') }}</el-button>
            </span>
          </el-tooltip>
        </template>
        <el-button v-else type="primary" @click="openForm(null)">{{ lang === 'en' ? 'Create Role' : '新建角色' }}</el-button>
      </div>
    </div>

    <div v-if="!selected" v-loading="loading" class="list-panel">
      <div class="toolbar-card">
        <div class="toolbar-filters">
          <el-select v-model="appFilter" :placeholder="tx('全部业务产品', 'All apps')" style="width: 180px" data-test="role-app-filter">
            <el-option :label="tx('全部业务产品', 'All apps')" value="" />
            <el-option :label="tx('租户全局', 'Tenant-wide')" :value="GLOBAL" />
            <el-option v-for="a in apps" :key="a.id" :label="a.name || a.code" :value="a.id" />
          </el-select>
          <el-input
            v-model="nameQuery"
            clearable
            :placeholder="tx('搜索角色名称', 'Search role name')"
            style="width: 220px"
            data-test="role-name-search"
          />
        </div>
        <span class="result-count">{{ lang === 'en' ? `${listedRoles.length} roles` : `共 ${listedRoles.length} 个角色` }}</span>
      </div>
      <el-table :data="listedRoles" class="roles-table" :empty-text="tx('没有匹配的角色', 'No matching roles')">
        <el-table-column :label="tx('角色', 'Role')" min-width="240">
          <template #default="{ row }">
            <div class="role-cell">
              <div class="role-title">
                <button type="button" class="role-link" @click="select(row.id)">{{ row.name }}</button>
                <span v-if="row.builtin || row.source === 'SYSTEM'" class="builtin">{{ tx('内置', 'Built-in') }}</span>
              </div>
              <div v-if="row.description" class="role-sub">{{ row.description }}</div>
            </div>
          </template>
        </el-table-column>
        <el-table-column :label="tx('编码', 'Code')" min-width="160">
          <template #default="{ row }"><span class="mono-code">{{ row.code }}</span></template>
        </el-table-column>
        <el-table-column :label="tx('业务产品', 'App')" min-width="140">
          <template #default="{ row }">{{ row.appCode ? appName(row.appCode) : tx('租户全局', 'Tenant-wide') }}</template>
        </el-table-column>
        <el-table-column :label="tx('数据范围', 'Data scope')" width="140">
          <template #default="{ row }">{{ scopeFoot(row.dataScope) }}</template>
        </el-table-column>
        <el-table-column :label="tx('成员', 'Members')" width="110">
          <template #default="{ row }">{{ memberText(row) || '—' }}</template>
        </el-table-column>
        <el-table-column :label="tx('操作', 'Actions')" width="88" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="select(row.id)">{{ tx('设置', 'Set up') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <section v-else v-loading="loading" class="role-detail">
        <div v-if="readOnly" class="lock-note">{{ tx('内置角色，权限不可修改。', 'Built-in role. Permissions cannot be changed.') }}</div>

        <div class="section">
          <div class="section-label">{{ tx('数据范围', 'Data scope') }}</div>
          <p class="section-hint">{{ tx('查询时按这个范围过滤。仅本人只看自己的数据，全部是这个租户里的数据。', 'Queries are filtered to this scope. Only me is your own data. All is the whole tenant.') }}</p>
          <div class="scope-picks">
            <label v-for="s in DATA_SCOPES" :key="s.value" :class="['scope-pick', { active: draft.dataScope === s.value, disabled: readOnly }]">
              <input v-model="draft.dataScope" type="radio" :value="s.value" :disabled="readOnly">
              <span class="radio" aria-hidden="true" />
              <span class="scope-copy">
                <b>{{ scopeCopy(s.value).title }}</b>
                <small>{{ scopeCopy(s.value).hint }}</small>
              </span>
            </label>
          </div>

          <div class="section-label spaced">{{ tx('功能权限', 'Permissions') }}</div>
          <p class="section-hint">
            {{ tx('勾选即直接授予。来自权限套餐或继承的项保持勾选，不能在这里改。', 'Checked items are granted directly. Items from a set or an included role stay checked and cannot be changed here.') }}
          </p>
          <el-select
            v-model="draft.groupCodes"
            multiple
            filterable
            :disabled="readOnly"
            :placeholder="tx('权限套餐', 'Permission sets')"
            style="width: 100%; margin-bottom: 12px"
          >
            <el-option v-for="g in scopedGroups" :key="g.code" :label="g.name" :value="g.code" />
          </el-select>
          <div v-if="grantModules.length" class="grant-board">
            <section v-for="m in grantModules" :key="m.key">
              <div class="grant-head">
                <span>{{ m.label }}</span>
                <span class="muted">{{ grantChecked(m) }}/{{ m.items.length }}</span>
              </div>
              <label v-for="p in m.items" :key="p.code" :class="['grant-row', { locked: inheritedByCode.has(p.code) }]">
                <input
                  type="checkbox"
                  :checked="grantOn(p.code)"
                  :disabled="readOnly || inheritedByCode.has(p.code)"
                  @change="toggleGrant(p.code, $event.target.checked)"
                >
                <span class="grant-name" :title="p.code">{{ p.name || p.code }}</span>
                <span class="grant-code">{{ p.code }}</span>
                <span class="grant-kind">{{ p.kind === 'MENU' ? tx('菜单', 'Menu') : (p.kind === 'BUTTON' ? tx('按钮', 'Button') : tx('范围', 'Scope')) }}</span>
              </label>
            </section>
          </div>
          <p v-else class="empty-line">{{ tx('没有可授予的菜单或按钮', 'No menus or buttons to grant') }}</p>
          <details v-if="inherited.length" class="inherit">
            <summary>{{ tx('来自权限套餐或继承', 'From sets or included roles') }} <span class="muted">{{ inherited.length }}</span></summary>
            <el-table :data="inherited" size="small" max-height="280" :empty-text="tx('没有', 'None')">
              <el-table-column :label="tx('权限码', 'Permission')" min-width="240">
                <template #default="{ row }"><span class="mono-code">{{ row.code }}</span></template>
              </el-table-column>
              <el-table-column prop="source" :label="tx('来源', 'Source')" min-width="200" />
            </el-table>
          </details>
          <div v-if="legacyDirectCodes.length" class="legacy-box">
            <div class="muted">{{ tx('遗留的接口权限只展示，保存时不会再写回', 'Legacy API grants are shown only and are not saved back') }}</div>
            <div class="code-chips">
              <span v-for="c in legacyDirectCodes" :key="c" class="code-chip readonly">{{ c }}</span>
            </div>
          </div>
        </div>

        <div class="detail-foot">
          <span v-if="dirty" class="dirty-note">{{ tx('有未保存的修改', 'Unsaved changes') }}</span>
          <el-button :disabled="!dirty" @click="resetDraft">{{ tx('取消', 'Cancel') }}</el-button>
          <el-button type="primary" :disabled="!dirty || readOnly" :loading="saving" @click="save">{{ tx('保存', 'Save') }}</el-button>
        </div>
    </section>

    <RoleFormDialog
      v-model="formVisible"
      :tenant-id="tenantId"
      :role="formRole"
      :apps="apps"
      :roles="roles"
      :groups="groups"
      :permissions="permissions"
      :default-app-id="appFilter && appFilter !== GLOBAL ? appFilter : ''"
      @saved="onSaved"
    />
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import RoleFormDialog from '../components/roles/RoleFormDialog.vue'
import { confirmThenRun } from '../utils/guardedAction'
import { useTenantScope } from '../composables/useTenantScope'
import { pageQuery as keyword } from '../pageQuery'
import { adminCaps } from '../authCaps'
import { DATA_SCOPES, dataScopeLabel } from '../constants/dataScopes'
import { lang } from '../i18n'
import { filterGroupsForApp, groupPermissionsByModule, inheritedSources, sameCodes } from '../utils/permissionMatrix'

const GLOBAL = '__global__'
const DIRECT_KINDS = new Set(['MENU', 'BUTTON', 'SCOPE'])
const EDITABLE_MODULE_KINDS = ['MENU', 'BUTTON', 'SCOPE']

const { tenants, tenantId, initTenants, rememberTenant } = useTenantScope()
const apps = ref([])
const roles = ref([])
const permissions = ref([])
const groups = ref([])
const loading = ref(false)
const saving = ref(false)
const appFilter = ref('')
const nameQuery = ref('')
const selectedId = ref('')
const formVisible = ref(false)
const formRole = ref(null)
const draft = reactive({ dataScope: 'SELF', groupCodes: [], directCodes: [] })

const selected = computed(() => roles.value.find((r) => r.id === selectedId.value) || null)
const readOnly = computed(() => {
  const role = selected.value
  if (!role || adminCaps.value.platformAdmin) return false
  return !!(role.builtin || role.source === 'SYSTEM')
})
const permissionByCode = computed(() => new Map(permissions.value.map((p) => [p.code, p])))

const filteredRoles = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  const nameKw = nameQuery.value.trim().toLowerCase()
  return roles.value.filter((r) => {
    if (appFilter.value === GLOBAL && r.appId) return false
    if (appFilter.value && appFilter.value !== GLOBAL && r.appId !== appFilter.value) return false
    const name = (r.name || '').toLowerCase()
    const code = r.code.toLowerCase()
    if (nameKw && !name.includes(nameKw) && !code.includes(nameKw)) return false
    return !kw || code.includes(kw) || name.includes(kw)
  })
})

function tx(zh, en) {
  return lang.value === 'en' ? en : zh
}

const SCOPE_COPY = {
  SELF: ['仅本人', 'Only me', '只看自己的数据', 'Only your own data'],
  SUBORDINATES: ['本人及下属', 'Me and reports', '自己和直接、间接下属的数据', 'Yours and your reports’ data'],
  DEPT: ['本部门', 'My department', '所在部门成员的数据', 'Data from your department'],
  DEPT_AND_CHILDREN: ['本部门及下级', 'Department tree', '所在部门及其下级部门的数据', 'Your department and its child departments'],
  TENANT: ['全部', 'All', '这个租户里的全部数据', 'All data in this tenant']
}

function scopeCopy(value) {
  const row = SCOPE_COPY[value]
  if (!row) return { title: dataScopeLabel(value), hint: '' }
  const en = lang.value === 'en'
  return { title: en ? row[1] : row[0], hint: en ? row[3] : row[2] }
}

function scopeFoot(value) {
  return scopeCopy(value).title
}

function memberText(role) {
  const n = role?.assignedUserCount
  if (n == null) return ''
  if (lang.value === 'en') return n === 1 ? '1 member' : `${n} members`
  return `${n} 名成员`
}

function appName(code) {
  return apps.value.find((a) => a.code === code)?.name || code
}

const listedRoles = computed(() => [...filteredRoles.value].sort((a, b) => {
  const ak = a.appCode || ''
  const bk = b.appCode || ''
  if (ak !== bk) {
    if (!ak) return 1
    if (!bk) return -1
    return ak.localeCompare(bk)
  }
  return (a.name || a.code).localeCompare(b.name || b.code, 'zh')
}))

const selectedAppCode = computed(() => apps.value.find((a) => a.id === selected.value?.appId)?.code || selected.value?.appCode || '')

// 应用角色只展示本应用 appCode 下的 MENU/BUTTON / 套餐；全局角色不限
const scopedGroups = computed(() => filterGroupsForApp(
  groups.value,
  selected.value?.appId ? selectedAppCode.value : null,
  permissionByCode.value
))

const grantModules = computed(() => {
  const appCode = selected.value?.appId ? selectedAppCode.value : null
  return groupPermissionsByModule(permissions.value, appCode, EDITABLE_MODULE_KINDS)
})

const editableDirectCodes = computed({
  get: () => draft.directCodes.filter((c) => DIRECT_KINDS.has(permissionKind(c))),
  set: (codes) => {
    const legacy = draft.directCodes.filter((c) => !DIRECT_KINDS.has(permissionKind(c)))
    draft.directCodes = [...new Set([...(codes || []), ...legacy])].sort()
  }
})
const legacyDirectCodes = computed(() =>
  draft.directCodes.filter((c) => {
    const kind = permissionKind(c)
    return kind && !DIRECT_KINDS.has(kind)
  }))

const inheritedByCode = computed(() => new Map(inherited.value.map((row) => [row.code, row.source])))

function grantOn(code) {
  return editableDirectCodes.value.includes(code) || inheritedByCode.value.has(code)
}

function grantChecked(module) {
  return module.items.filter((item) => grantOn(item.code)).length
}

function toggleGrant(code, checked) {
  if (readOnly.value || inheritedByCode.value.has(code)) return
  if (checked) {
    if (!editableDirectCodes.value.includes(code)) editableDirectCodes.value = [...editableDirectCodes.value, code]
    return
  }
  removeCode(code)
}

const inherited = computed(() => {
  if (!selected.value) return []
  const rolesById = new Map(roles.value.map((r) => [r.id, r]))
  // 用草稿里的权限组计算，保存前就能看到效果
  const draftRole = { ...selected.value, permissionGroupCodes: draft.groupCodes }
  rolesById.set(draftRole.id, draftRole)
  const groupsByCode = new Map(groups.value.map((g) => [g.code, g]))
  const sources = inheritedSources(draftRole, rolesById, groupsByCode)
  return [...sources.entries()].map(([code, source]) => ({ code, source })).sort((a, b) => a.code.localeCompare(b.code))
})

function menuButtonCodes(list) {
  return (list || []).filter((c) => DIRECT_KINDS.has(permissionByCode.value.get(c)?.kind))
}

const dirty = computed(() => !!selected.value && (
  draft.dataScope !== selected.value.dataScope
  || !sameCodes(draft.groupCodes, selected.value.permissionGroupCodes || [])
  || !sameCodes(menuButtonCodes(draft.directCodes), menuButtonCodes(selected.value.permissionCodes || []))
))

function permissionKind(code) {
  return permissionByCode.value.get(code)?.kind
}
function removeCode(code) {
  draft.directCodes = draft.directCodes.filter((c) => c !== code)
}

function resetDraft() {
  const r = selected.value
  draft.dataScope = r?.dataScope || 'SELF'
  draft.groupCodes = [...(r?.permissionGroupCodes || [])]
  draft.directCodes = [...(r?.permissionCodes || [])].sort()
}

async function confirmDiscard() {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm(
      tx(`角色 ${selected.value.code} 有未保存的修改，确定放弃？`, `Role ${selected.value.code} has unsaved changes. Discard them?`),
      tx('放弃修改', 'Discard changes'),
      { type: 'warning', confirmButtonText: tx('放弃', 'Discard'), cancelButtonText: tx('取消', 'Cancel') }
    )
    return true
  }
  catch {
    return false
  }
}

async function select(id) {
  if (id === selectedId.value || !(await confirmDiscard())) return
  selectedId.value = id
  resetDraft()
}

async function backToList() {
  if (!(await confirmDiscard())) return
  selectedId.value = ''
}

async function loadRoles(keepId) {
  roles.value = await api(`/api/v1/tenants/${tenantId.value}/roles`)
  selectedId.value = keepId && roles.value.some((r) => r.id === keepId) ? keepId : ''
  if (selectedId.value) resetDraft()
}

async function onTenantChange() {
  rememberTenant()
  loading.value = true
  try {
    const [a, p, g] = await Promise.all([
      api(`/api/v1/tenants/${tenantId.value}/apps`),
      api('/api/v1/permissions').catch(() => []),
      api('/api/v1/permission-groups').catch(() => [])
    ])
    apps.value = a || []
    permissions.value = p || []
    groups.value = g || []
    appFilter.value = ''
    nameQuery.value = ''
    await loadRoles('')
  }
  catch (e) {
    ElMessage.error(e.message)
  }
  finally {
    loading.value = false
  }
}

function openForm(role) {
  formRole.value = role
  formVisible.value = true
}

async function onSaved(saved) {
  await loadRoles(saved?.id || selectedId.value)
}

async function save() {
  const r = selected.value
  try {
    await ElMessageBox.confirm(
      tx(`保存角色 ${r.code} 的配置？持有该角色的用户下次换票后生效。`, `Save role ${r.code}? Holders get the new grants the next time they exchange a token.`),
      tx('确认保存', 'Save role'),
      { type: 'warning', confirmButtonText: tx('保存', 'Save'), cancelButtonText: tx('取消', 'Cancel') }
    )
  }
  catch {
    return
  }
  saving.value = true
  const base = `/api/v1/tenants/${tenantId.value}/roles/${r.id}`
  try {
    if (draft.dataScope !== r.dataScope) {
      await api(base, {
        method: 'PUT',
        body: JSON.stringify({ appId: r.appId, code: r.code, name: r.name, description: r.description, dataScope: draft.dataScope, includesRoleId: r.includesRoleId })
      })
    }
    if (!sameCodes(draft.groupCodes, r.permissionGroupCodes || [])) {
      await api(`${base}/permission-groups`, { method: 'POST', body: JSON.stringify({ groupCodes: draft.groupCodes }) })
    }
    // 只提交 MENU/BUTTON；绑定的 API 在鉴权查询时展开
    const nextDirect = menuButtonCodes(draft.directCodes)
    if (!sameCodes(nextDirect, menuButtonCodes(r.permissionCodes || []))) {
      await api(`${base}/permissions`, { method: 'POST', body: JSON.stringify({ permissionCodes: nextDirect }) })
    }
    ElMessage.success(tx('已保存', 'Saved'))
  }
  catch {
    // 错误已由 api 弹出；下面重新加载，界面回到服务端真实状态
  }
  finally {
    saving.value = false
    await loadRoles(r.id)
  }
}

// 后端拒绝时（内置 / 仍分配给用户 / 被其他角色继承）原样展示中文原因
async function removeRole() {
  const r = selected.value
  if (!r || r.builtin) return
  const deleted = await confirmThenRun({
    title: tx('删除角色', 'Delete role'),
    message: tx(
      `确定删除角色「${r.name}」(${r.appCode ? `${r.appCode}:` : ''}${r.code})？角色上的权限码和权限组绑定会一起删除，不能恢复。`,
      `Delete “${r.name}” (${r.appCode ? `${r.appCode}:` : ''}${r.code})? Its permission and set bindings are removed too. This cannot be undone.`
    ),
    confirmText: tx('删除', 'Delete'),
    failTitle: tx('无法删除角色', 'Could not delete role'),
    run: () => api(`/api/v1/tenants/${tenantId.value}/roles/${r.id}`, { method: 'DELETE', silentError: true })
  })
  if (deleted) {
    ElMessage.success(tx('角色已删除', 'Role deleted'))
    await loadRoles('')
  }
}

onMounted(async () => {
  if (await initTenants()) await onTenantChange()
})
</script>

<style scoped>
.roles-fit { flex: 1; min-height: 0; overflow: hidden; }
.header-actions { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; justify-content: flex-end; }
.page-header-copy { flex-wrap: nowrap; }
.page-heading { min-width: 0; }
.back {
  flex: none; width: 32px; height: 32px; margin: 0; padding: 0; border: 0; border-radius: 50%;
  background: transparent; color: #5f6368; display: inline-flex; align-items: center; justify-content: center; cursor: pointer;
}
.back:hover { background: #f1f3f4; }
.back svg { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.list-panel { display: flex; flex-direction: column; gap: 12px; min-width: 0; }
.toolbar-filters { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; min-width: 0; }
.result-count { color: #80868b; font-size: 13px; }
.role-title { display: flex; align-items: center; gap: 6px; }
.role-link {
  padding: 0; border: 0; background: transparent; color: #1a73e8;
  font: inherit; font-size: 13px; font-weight: 500; cursor: pointer; text-align: left;
}
.role-link:hover { text-decoration: underline; }
.role-sub { margin-top: 2px; color: #80868b; font-size: 12px; line-height: 1.45; }
.builtin {
  flex: none; height: 18px; padding: 0 6px; border: 1px solid #dadce0; border-radius: 4px;
  color: #80868b; font-size: 11px; line-height: 16px; font-weight: 400; background: #fff;
}
.role-detail { flex: 1; min-height: 0; display: flex; flex-direction: column; gap: 16px; overflow: hidden; padding: 4px 4px 0; }
.section { flex: 1; min-height: 0; overflow: auto; padding: 0 16px 12px 0; scrollbar-gutter: stable; }
.lock-note, .detail-foot { flex: none; }
.text-link { margin-left: 8px; padding: 0; border: 0; background: transparent; color: #1a73e8; font: inherit; font-size: 12px; cursor: pointer; }
.lock-note { padding: 10px 12px; border-radius: 8px; background: #fef7e0; color: #8a5a00; font-size: 13px; }
.section-label { display: flex; gap: 8px; align-items: baseline; font-size: 14px; font-weight: 500; color: #202124; }
.section-hint { margin: 4px 0 12px; color: #80868b; font-size: 12px; line-height: 1.5; }
.section-label.spaced { margin-top: 18px; }
.muted { color: #80868b; font-size: 12px; font-weight: 400; }
.scope-picks { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; }
.scope-pick {
  display: grid; grid-template-columns: 16px minmax(0, 1fr); column-gap: 8px;
  align-items: start; margin: 0; padding: 12px; border: 1px solid #dadce0; border-radius: 8px;
  background: #fff; cursor: pointer;
}
.scope-pick.disabled { cursor: default; }
.scope-pick.active { border-color: #1a73e8; box-shadow: inset 0 0 0 1px #1a73e8; }
.scope-pick input { position: absolute; opacity: 0; pointer-events: none; }
.scope-pick .radio {
  width: 16px; height: 16px; margin-top: 2px; box-sizing: border-box;
  border: 2px solid #80868b; border-radius: 50%; background: #fff;
}
.scope-pick.active .radio { border: 5px solid #1a73e8; }
.scope-copy b { display: block; font-size: 13px; font-weight: 500; color: #202124; }
.scope-pick.active .scope-copy b { color: #1a73e8; }
.scope-copy small { display: block; margin-top: 2px; color: #80868b; font-size: 12px; line-height: 1.4; font-weight: 400; }
.grant-board { border: 1px solid var(--iam-border); border-radius: 8px; overflow: hidden; }
.grant-head {
  display: flex; justify-content: space-between; align-items: center;
  padding: 8px 12px; background: #f8f9fa; border-top: 1px solid var(--iam-border-light);
  font-size: 13px; font-weight: 500; color: #202124;
}
.grant-board > section:first-child .grant-head { border-top: 0; }
.grant-row {
  display: flex; align-items: center; gap: 8px; margin: 0; padding: 8px 12px 8px 28px;
  border-top: 1px solid var(--iam-border-light); cursor: pointer; font-size: 13px; color: #202124;
}
.grant-row.locked { cursor: default; color: #5f6368; }
.grant-row input { margin: 0; }
.grant-name { min-width: 0; }
.grant-code { color: #80868b; font-family: var(--iam-font-mono); font-size: 12px; }
.grant-kind { margin-left: auto; color: #80868b; font-size: 12px; }
.code-chips { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.code-chip {
  display: inline-flex; align-items: center; height: 24px; padding: 0 8px;
  border-radius: 12px; background: #f1f3f4; color: #3c4043;
  font-family: var(--iam-font-mono); font-size: 12px; line-height: 24px;
}
.empty-line { margin: 10px 0 0; color: #80868b; font-size: 12.5px; }
.legacy-box { margin-top: 12px; padding: 10px 12px; background: #f8f9fa; border-radius: 8px; }
.inherit summary { cursor: pointer; font-size: 13px; font-weight: 500; color: #202124; }
.inherit .el-table { margin-top: 12px; }
.detail-foot {
  display: flex; justify-content: flex-end; align-items: center; gap: 8px;
  padding: 12px 0; background: #fff; border-top: 1px solid var(--iam-border-light);
}
.dirty-note { margin-right: auto; color: #e37400; font-size: 12px; }
@media (max-width: 1100px) {
  .scope-picks { grid-template-columns: 1fr 1fr; }
}
</style>

<style>
.workspace:has(.roles-fit) {
  height: calc(100vh - 56px);
  overflow: hidden;
}
</style>
