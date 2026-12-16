<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'Users' : '用户与访问' }}</h2>
        <p class="page-subtitle">{{ lang === 'en' ? 'Manage user identities and their apps, roles and data scope per tenant' : '按租户管理用户身份，配置其业务产品、角色与数据可见范围' }}</p>
        <p class="fed-support">{{ lang === 'en' ? 'Linked accounts: DingTalk, Fxiaoke' : '外部账号：钉钉、纷享销客' }}</p>
      </div>
      <div class="header-actions">
        <el-button type="primary" :disabled="!tenantId" @click="openCreate">{{ lang === 'en' ? 'Create User' : '开通用户' }}</el-button>
      </div>
    </div>

    <div class="list-panel">
        <div class="toolbar-card">
          <el-select v-model="statusFilter" :placeholder="tx('全部状态', 'Any status')" style="width: 130px">
            <el-option :label="tx('全部状态', 'Any status')" value="" />
            <el-option :label="tx('正常', 'Active')" value="ACTIVE" />
            <el-option :label="tx('停用', 'Disabled')" value="DISABLED" />
          </el-select>
          <OrgUnitTreeSelect
            v-model="orgUnitFilter"
            :tree="orgTree"
            :placeholder="tx('全部部门', 'Any department')"
            style="width: 200px"
            data-test="user-dept-filter"
            @change="search"
          />
          <el-checkbox v-model="includeSubOrgUnits" :disabled="!orgUnitFilter" data-test="user-dept-include-sub" @change="search">{{ tx('含下级部门', 'Include child departments') }}</el-checkbox>
          <el-select v-model="appFilter" :placeholder="tx('全部业务产品', 'All apps')" style="width: 180px" data-test="user-app-filter">
            <el-option :label="tx('全部业务产品', 'All apps')" value="" />
            <el-option v-for="a in apps" :key="a.code" :label="a.name || a.code" :value="a.code" />
            <el-option :label="tx('未开通业务产品', 'No app')" :value="NO_APP" />
          </el-select>
          <el-button @click="search">{{ lang === 'en' ? 'Search' : '搜索' }}</el-button>
          <span class="result-count">{{ lang === 'en' ? `${total} users` : `共 ${total} 个用户` }}<template v-if="visibleRows.length !== rows.length">{{ lang === 'en' ? `, ${visibleRows.length} on this page` : `，本页 ${visibleRows.length} 个` }}</template></span>
        </div>

        <el-table v-loading="loading" :data="visibleRows" class="users-table">
          <el-table-column :label="tx('用户', 'User')" min-width="220">
            <template #default="{ row }">
              <div class="principal">
                <span class="person-icon" aria-hidden="true"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="3.2" /><path d="M6.5 19c.8-2.8 2.8-4.2 5.5-4.2s4.7 1.4 5.5 4.2" /></svg></span>
                <div class="principal-copy">
                  <div class="principal-name">
                    {{ userLabel(row) }}<span v-if="row.username && row.displayName" class="muted"> @{{ row.username }}</span>
                    <span v-if="isSystemAccount(row)" class="system-badge" :title="tips.badgeTitle" data-test="user-system-badge">{{ tips.badge }}</span>
                  </div>
                  <div class="mono-code principal-sub">{{ row.email || (row.displayName ? '' : userSubline(row)) }}<template v-if="row.phone"> · {{ row.phone }}</template></div>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('外部账号', 'Linked accounts')" width="148">
            <template #default="{ row }">
              <div class="chips">
                <span v-for="mark in linkMarks(row)" :key="mark.key" :class="['link-badge', { off: mark.off }]" :title="mark.title" :data-test="`user-link-${mark.key}`">{{ mark.label }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('部门', 'Department')" min-width="150">
            <template #default="{ row }">
              <div class="chips">
                <span v-for="o in orgUnitsOf(row)" :key="o.orgUnitId" :class="['dept-chip', { primary: o.primary, disabled: o.status !== 'ACTIVE' }]" :title="o.path">
                  {{ o.name }}<template v-if="o.status !== 'ACTIVE'">{{ tx('（已停用）', ' (disabled)') }}</template>
                </span>
                <span v-if="!orgUnitsOf(row).length" class="muted">{{ tx('未分配', 'None') }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('业务产品', 'Apps')" min-width="140">
            <template #default="{ row }">
              <div class="chips">
                <span v-for="a in appsOf(row)" :key="a.appCode" class="app-chip">{{ a.appName || a.appCode }}</span>
                <span v-if="!appsOf(row).length" class="muted">{{ tx('未开通', 'None') }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('角色', 'Roles')" min-width="220">
            <template #default="{ row }">
              <div class="chips">
                <span v-for="b in bindingsOf(row)" :key="`${b.appCode || ''}:${b.roleCode}`" class="role-chip">
                  {{ b.roleName || b.roleCode }}<span v-if="b.appCode" class="muted">@{{ b.appCode }}</span>
                  <span v-if="scopeOf(b)" class="scope">{{ scopeShort(scopeOf(b)) }}</span>
                </span>
                <span v-if="!bindingsOf(row).length" class="muted">{{ tx('无角色', 'None') }}</span>
                <span v-if="otherTenantBindings(row)" class="muted">{{ lang === 'en' ? `+${otherTenantBindings(row)} in other tenants` : `+${otherTenantBindings(row)} 个其他租户角色` }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('状态', 'Status')" width="90">
            <template #default="{ row }">
              <span :class="['status-pill', row.status === 'ACTIVE' ? 'is-active' : 'is-disabled']">{{ row.status === 'ACTIVE' ? tx('正常', 'Active') : tx('停用', 'Disabled') }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="tx('操作', 'Actions')" :width="canHardDelete ? 292 : 240" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openEdit(row, 'access')">{{ tx('授权', 'Access') }}</el-button>
              <el-button link type="primary" @click="openEdit(row, 'details')">{{ tx('编辑资料', 'Edit details') }}</el-button>
              <el-tooltip :disabled="!isSystemAccount(row)" :content="tips.disable" placement="top">
                <span>
                  <el-button
                    link
                    :type="row.status === 'ACTIVE' ? 'danger' : 'success'"
                    :disabled="isSystemAccount(row) && row.status === 'ACTIVE'"
                    data-test="user-toggle-status"
                    @click="toggleStatus(row)"
                  >
                    {{ row.status === 'ACTIVE' ? tx('停用', 'Disable') : tx('启用', 'Enable') }}
                  </el-button>
                </span>
              </el-tooltip>
              <el-tooltip v-if="canHardDelete" :disabled="!hardDeleteBlockReason(row, me)" :content="hardDeleteBlockReason(row, me)" placement="top">
                <span>
                  <el-button
                    link
                    type="danger"
                    :disabled="!!hardDeleteBlockReason(row, me)"
                    data-test="user-hard-delete"
                    @click="hardDelete(row)"
                  >
                    {{ tx('删除', 'Delete') }}
                  </el-button>
                </span>
              </el-tooltip>
            </template>
          </el-table-column>
        </el-table>

        <el-pagination
          class="pager"
          background
          layout="total, prev, pager, next, sizes"
          :total="total"
          :page-size="pageSize"
          :current-page="page"
          :page-sizes="[10, 20, 50, 100]"
          @current-change="onPage"
          @size-change="onSize"
        />
    </div>

    <UserCreateDialog
      v-model="createVisible"
      :tenant-id="tenantId"
      :tenant-label="tenantLabel(tenantId)"
      :is-platform-admin="isPlatformAdmin"
      @created="load"
    />
    <UserEditDialog
      v-model="editVisible"
      :mode="editMode"
      :user-id="editUserId"
      :tenant-id="tenantId"
      :tenants="tenants"
      :is-platform-admin="isPlatformAdmin"
      @changed="load"
    />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import OrgUnitTreeSelect from '../components/orgs/OrgUnitTreeSelect.vue'
import UserCreateDialog from '../components/users/UserCreateDialog.vue'
import UserEditDialog from '../components/users/UserEditDialog.vue'
import { useTenantScope } from '../composables/useTenantScope'
import { pageQuery as keyword } from '../pageQuery'
import { DATA_SCOPES } from '../constants/dataScopes'
import { lang } from '../i18n'
import { isSystemAccount, systemAccountTips, userLabel, userSubline } from '../utils/userAccount'
import { canHardDeleteUsers } from '../utils/consoleAccess.js'
import { confirmEmailMatches, hardDeleteBlockReason } from '../utils/userHardDelete.js'

const NO_APP = '__none__'

const { tenants, tenantId, initTenants, rememberTenant, tenantLabel } = useTenantScope()
const isPlatformAdmin = ref(false)
const me = ref(null)
// 测试用「删除」：后端 IAM_USER_HARD_DELETE_ENABLED=true 且当前是平台超管才显示
const canHardDelete = ref(false)
const apps = ref([])
const roles = ref([])
const rows = ref([])
const loading = ref(false)
const statusFilter = ref('')
const appFilter = ref('')
const orgTree = ref([])
const orgUnitFilter = ref(null)
const includeSubOrgUnits = ref(true)
const page = ref(1)
const pageSize = ref(20)
const total = ref(0)
const createVisible = ref(false)
const editVisible = ref(false)
const editMode = ref('access')
const editUserId = ref('')

function tx(zh, en) {
  return lang.value === 'en' ? en : zh
}
const tips = computed(() => systemAccountTips(lang.value === 'en'))
const roleScope = computed(() => new Map(roles.value.map((r) => [`${r.appCode || ''}:${r.code}`, r.dataScope])))

function appsOf(row) {
  return (row.assignedAppDetails || []).filter((a) => a.tenantId === tenantId.value)
}
function orgUnitsOf(row) {
  return (row.orgUnits || []).filter((o) => o.tenantId === tenantId.value)
}
function linkMarks(row) {
  const providers = row.linkedProviders || []
  const en = lang.value === 'en'
  return [
    { key: 'DINGTALK', label: en ? 'DingTalk' : '钉钉', linkedTitle: en ? 'DingTalk linked' : '钉钉已绑定', offTitle: en ? 'DingTalk not linked' : '钉钉未绑定' },
    { key: 'FXIAOKE', label: en ? 'Fxiaoke' : '纷享销客', linkedTitle: en ? 'Fxiaoke linked' : '纷享销客已绑定', offTitle: en ? 'Fxiaoke not linked' : '纷享销客未绑定' }
  ].map((item) => {
    const linked = providers.includes(item.key)
    return { key: item.key, label: item.label, off: !linked, title: linked ? item.linkedTitle : item.offTitle }
  })
}
function bindingsOf(row) {
  return (row.roleBindings || []).filter((b) => b.tenantId === tenantId.value)
}
function otherTenantBindings(row) {
  return (row.roleBindings || []).length - bindingsOf(row).length
}
function scopeOf(binding) {
  return roleScope.value.get(`${binding.appCode || ''}:${binding.roleCode}`)
}
function scopeShort(value) {
  return DATA_SCOPES.find((s) => s.value === value)?.short || value
}

const visibleRows = computed(() => rows.value.filter((row) => {
  if (statusFilter.value && row.status !== statusFilter.value) return false
  if (!appFilter.value) return true
  const codes = appsOf(row).map((a) => a.appCode)
  return appFilter.value === NO_APP ? !codes.length : codes.includes(appFilter.value)
}))

async function loadTenantMeta() {
  const [a, r, o] = await Promise.all([
    api(`/api/v1/tenants/${tenantId.value}/apps`).catch(() => []),
    api(`/api/v1/tenants/${tenantId.value}/roles`).catch(() => []),
    api(`/api/v1/tenants/${tenantId.value}/org-units`).catch(() => [])
  ])
  apps.value = a || []
  roles.value = r || []
  orgTree.value = o || []
}

async function load() {
  if (!tenantId.value) return
  loading.value = true
  try {
    const qs = new URLSearchParams({ tenantId: tenantId.value, keyword: keyword.value, page: page.value, size: pageSize.value })
    if (orgUnitFilter.value) {
      qs.set('orgUnitId', orgUnitFilter.value)
      qs.set('includeSubOrgUnits', String(includeSubOrgUnits.value))
    }
    const data = await api(`/api/v1/users?${qs}`)
    rows.value = data.items || []
    total.value = data.total || 0
  }
  catch (e) {
    ElMessage.error(e.message)
  }
  finally {
    loading.value = false
  }
}

async function onTenantChange() {
  rememberTenant()
  appFilter.value = ''
  orgUnitFilter.value = null
  page.value = 1
  await Promise.all([loadTenantMeta(), load()])
}

function search() {
  page.value = 1
  load()
}
watch(keyword, () => search())
function onPage(p) {
  page.value = p
  load()
}
function onSize(s) {
  pageSize.value = s
  page.value = 1
  load()
}

function openCreate() {
  if (!tenantId.value) {
    ElMessage.warning(lang.value === 'en' ? 'Select a tenant in the filter above first' : '请先在上方筛选区选择租户')
    return
  }
  createVisible.value = true
}

function openEdit(row, mode) {
  editUserId.value = row.id
  editMode.value = mode
  editVisible.value = true
}

async function toggleStatus(row) {
  const next = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  if (next === 'DISABLED') {
    try {
      await ElMessageBox.confirm(
        tx(`停用后 ${userLabel(row)} 将无法登录任何业务产品，确定停用？`, `Disable ${userLabel(row)}? They will not be able to sign in to any app.`),
        tx('确认停用', 'Disable user'),
        { type: 'warning', confirmButtonText: tx('停用', 'Disable'), cancelButtonText: tx('取消', 'Cancel') }
      )
    }
    catch {
      return
    }
  }
  try {
    await api(`/api/v1/users/${row.id}/status`, { method: 'PATCH', body: JSON.stringify({ status: next }) })
    ElMessage.success(next === 'ACTIVE' ? tx('已启用', 'Enabled') : tx('已停用', 'Disabled'))
    load()
  }
  catch {
    // 错误（含「不能停用最后一个平台超级管理员」「不能停用自己」等后端原因）已由 api 弹出
  }
}

/** 测试用物理删除：二次确认必须逐字输入对方邮箱；审计记录保留。 */
async function hardDelete(row) {
  const blocked = hardDeleteBlockReason(row, me.value)
  if (blocked) {
    ElMessage.warning(blocked)
    return
  }
  try {
    await ElMessageBox.prompt(
      tx(
        `将删除 ${userLabel(row)} 在 IAM 的全部记录（所有租户成员身份、所有业务产品的角色与开通、部门、钉钉 / 纷享绑定、密码、登录会话），不可恢复；审计记录保留。请输入对方邮箱 ${row.email} 确认：`,
        `This deletes every IAM record for ${userLabel(row)} (memberships, app roles, departments, DingTalk and Fxiaoke links, password, sessions). Audit rows are kept. Type their email ${row.email} to confirm:`
      ),
      tx('确认删除用户', 'Delete user'),
      {
        type: 'warning',
        confirmButtonText: tx('删除', 'Delete'),
        confirmButtonClass: 'el-button--danger',
        cancelButtonText: tx('取消', 'Cancel'),
        inputPlaceholder: row.email,
        inputValidator: (value) => confirmEmailMatches(value, row.email) || tx('邮箱不一致', 'Email does not match'),
        inputErrorMessage: tx('邮箱不一致', 'Email does not match')
      }
    )
  }
  catch {
    return
  }
  try {
    const qs = new URLSearchParams({ confirmEmail: row.email })
    await api(`/api/v1/users/${row.id}?${qs}`, { method: 'DELETE' })
    ElMessage.success(tx(`已删除 ${userLabel(row)}`, `Deleted ${userLabel(row)}`))
    load()
  }
  catch {
    // 后端原因（不能删自己 / 系统账号 / 最后一个平台超管 / 开关未打开）已由 api 弹出
  }
}

onMounted(async () => {
  const [, meData] = await Promise.all([initTenants(), api('/api/v1/auth/me').catch(() => null)])
  me.value = meData
  isPlatformAdmin.value = !!meData?.platformAdmin
  canHardDelete.value = canHardDeleteUsers(meData)
  if (tenantId.value) await onTenantChange()
})
</script>

<style scoped>
.header-actions { display: flex; gap: 8px; }
.list-panel { display: flex; flex-direction: column; gap: 12px; min-width: 0; }
.toolbar-card { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.result-count { margin-left: auto; font-size: 12.5px; color: var(--iam-text-muted); }
.principal { display: flex; align-items: flex-start; gap: 8px; }
.person-icon { flex: none; width: 16px; height: 16px; margin-top: 2px; color: #5f6368; }
.person-icon svg { width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.6; stroke-linejoin: round; stroke-linecap: round; }
.principal-copy { min-width: 0; }
.principal-name { font-size: 13px; font-weight: 500; color: #202124; display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.system-badge { font-size: 11px; font-weight: 500; color: #6d28d9; background: #ede9fe; border: 1px solid #ddd6fe; border-radius: 4px; padding: 0 6px; line-height: 18px; }
.fed-support { margin: 4px 0 0; color: #5f6368; font-size: 12px; }
.link-badge { font-size: 11px; font-weight: 500; color: #174ea6; background: #e8f0fe; border-radius: 4px; padding: 0 6px; line-height: 18px; }
.link-badge.off { color: #80868b; background: #f1f3f4; }
.principal-sub { font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.chips { display: flex; flex-wrap: wrap; gap: 6px; }
.dept-chip { font-size: 12px; background: #fef7e0; color: #8a5a00; border-radius: 4px; padding: 1px 8px; }
.dept-chip.primary { font-weight: 600; }
.dept-chip.disabled { opacity: .6; }
.app-chip { font-size: 12px; background: #e6f4ea; color: #137333; border-radius: 4px; padding: 1px 8px; }
.role-chip { font-size: 12px; background: var(--iam-bg-subtle); border: 1px solid var(--iam-border-light); border-radius: 4px; padding: 1px 6px; display: inline-flex; align-items: center; gap: 4px; }
.scope { font-family: var(--iam-font-mono); font-size: 10.5px; color: var(--iam-primary); background: var(--iam-primary-soft); border-radius: 3px; padding: 0 4px; }
.muted { color: var(--iam-text-muted); font-size: 12px; }
.pager { justify-content: flex-end; display: flex; }
</style>
