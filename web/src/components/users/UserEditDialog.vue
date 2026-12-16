<template>
  <el-dialog
    class="grant-dialog"
    :model-value="modelValue"
    width="640px"
    align-center
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #header>
      <div v-if="user" class="who">
        <span class="person-icon" aria-hidden="true"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="3.2" /><path d="M6.5 19c.8-2.8 2.8-4.2 5.5-4.2s4.7 1.4 5.5 4.2" /></svg></span>
        <div class="who-copy">
          <div class="who-name">
            {{ userLabel(user) }}
            <span :class="['status-pill', user.status === 'ACTIVE' ? 'is-active' : 'is-disabled']">{{ user.status === 'ACTIVE' ? tx('正常', 'Active') : tx('停用', 'Disabled') }}</span>
            <span v-if="systemAccount" class="system-badge" :title="tips.badgeTitle" data-test="user-edit-system-badge">{{ tips.badge }}</span>
          </div>
          <div class="who-sub">{{ userSubline(user) }}<template v-if="user.phone"> · {{ user.phone }}</template></div>
        </div>
        <div class="fed-line">
          <span :class="['link-badge', { off: !linked('DINGTALK') }]" :title="linked('DINGTALK') ? tx('已绑定', 'Linked') : tx('未绑定', 'Not linked')">{{ tx('钉钉', 'DingTalk') }}</span>
          <span :class="['link-badge', { off: !linked('FXIAOKE') }]" :title="linked('FXIAOKE') ? tx('已绑定', 'Linked') : tx('未绑定', 'Not linked')">{{ tx('纷享销客', 'Fxiaoke') }}</span>
        </div>
      </div>
      <span v-else>{{ mode === 'details' ? tx('编辑资料', 'Edit details') : tx('授权', 'Access') }}</span>
    </template>

    <div v-if="mode !== 'details'" v-loading="appsLoading" class="grant">
          <div class="pick-row">
            <el-select v-if="tenantOptions.length > 1" v-model="ctxTenantId" class="pick" @change="onCtxTenantChange">
              <el-option v-for="t in tenantOptions" :key="t.id" :label="t.name || t.code" :value="t.id" />
            </el-select>
            <el-select v-model="ctxAppCode" class="pick" :placeholder="tx('选择业务产品', 'Choose an app')" @change="refreshCheckedRoles">
              <el-option :label="tx('租户级角色', 'Tenant roles')" value="" />
              <el-option v-for="a in ctxApps" :key="a.code" :label="a.name || a.code" :value="a.code" />
            </el-select>
          </div>

          <div v-if="ctxAppCode" class="assign-row">
            <el-switch :model-value="isAppAssigned(ctxTenantId, ctxAppCode)" @change="(v) => toggleApp(ctxTenantId, ctxAppCode, v)" />
            <div>
              <b>{{ isAppAssigned(ctxTenantId, ctxAppCode) ? tx('已开通', 'Assigned') : tx('未开通', 'Not assigned') }}</b>
              <span>{{ ctxAppName }}</span>
            </div>
          </div>

          <div class="section-label">
            {{ tx('角色', 'Roles') }}
            <span class="muted">{{ tx('勾选后立即生效', 'Applies immediately') }}</span>
          </div>
          <el-checkbox-group v-if="roleOptions.length" :model-value="checkedRoleCodes" class="role-list" @change="onRolesChange">
            <el-checkbox
              v-for="r in roleOptions"
              :key="r.code"
              :value="r.code"
              :disabled="isLockedRole(user, r.code, ctxAppCode) && checkedRoleCodes.includes(r.code)"
              :title="isLockedRole(user, r.code, ctxAppCode) ? tips.removePlatformAdmin : ''"
            >
              <span class="role-name">{{ r.name || r.code }}</span>
              <span class="role-scope">{{ dataScopeLabel(r.dataScope) }}</span>
            </el-checkbox>
          </el-checkbox-group>
          <p v-else class="empty-line">{{ tx('这里没有可选角色', 'No roles here') }}</p>

          <details class="perm-fold">
            <summary>{{ tx('直接权限', 'Direct permissions') }} <span class="muted">{{ aggregatedPermissions.length }}</span></summary>
            <p class="muted">{{ tx('由已选角色汇总，只读。到「角色」里修改。', 'Read-only summary of the selected roles. Edit them on the role.') }}</p>
            <div v-if="permGroups.length" class="code-groups">
              <div v-for="g in permGroups" :key="g.label" class="code-group">
                <div class="code-group-label">{{ g.label }}</div>
                <div class="code-chips">
                  <span v-for="c in g.codes" :key="c" class="code-chip" :title="c">{{ chipText(g.label, c) }}</span>
                </div>
              </div>
            </div>
          </details>
    </div>

    <el-tabs v-else v-model="activeTab">
      <el-tab-pane :label="tx('资料', 'Profile')" name="profile">
        <div v-loading="loading" class="sheet">
          <div class="facts">
            <div class="fact"><span>{{ tx('用户 ID', 'User ID') }}</span><b class="mono">{{ user?.id || '—' }}</b></div>
            <div class="fact"><span>{{ tx('创建', 'Created') }}</span><b>{{ formatDateTime(user?.createdAt) || '—' }}</b></div>
            <div class="fact"><span>{{ tx('更新', 'Updated') }}</span><b>{{ formatDateTime(user?.updatedAt) || '—' }}</b></div>
          </div>
          <el-form label-position="top">
            <el-form-item :label="tx('姓名', 'Name')"><el-input v-model="profile.displayName" /></el-form-item>
            <el-form-item :label="tx('用户名', 'Username')">
              <el-input
                v-model="profile.username"
                :disabled="!isPlatformAdmin || systemAccount"
                :title="systemAccount ? tips.username : ''"
                :placeholder="isPlatformAdmin ? tx('可选', 'Optional') : tx('仅平台管理员可改', 'Platform admins only')"
              />
            </el-form-item>
            <el-form-item :label="tx('邮箱', 'Email')">
              <el-input v-model="profile.email" :disabled="!isPlatformAdmin" :placeholder="isPlatformAdmin ? '' : tx('仅平台管理员可改', 'Platform admins only')" />
            </el-form-item>
            <el-form-item :label="tx('手机号', 'Phone')"><el-input v-model="profile.phone" /></el-form-item>
          </el-form>
          <div class="sheet-actions">
            <el-button type="primary" :loading="savingProfile" @click="saveProfile">{{ tx('保存资料', 'Save profile') }}</el-button>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="!systemAccount" :label="tx('外部 ID', 'External IDs')" name="ext">
        <el-table :data="extRows" size="small" class="ext-table">
          <el-table-column prop="system" label="system" width="140" />
          <el-table-column prop="externalId" label="externalId" />
          <el-table-column :label="tx('操作', 'Actions')" width="80">
            <template #default="{ row }">
              <el-button link type="danger" @click="deleteExt(row)">{{ tx('删除', 'Delete') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="inline-row">
          <el-input v-model="extForm.system" :placeholder="tx('system，如 desk', 'system, e.g. desk')" style="width: 160px" />
          <el-input v-model="extForm.externalId" placeholder="externalId" style="width: 240px" />
          <el-button type="primary" @click="saveExt">{{ tx('保存', 'Save') }}</el-button>
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="isPlatformAdmin" :label="tx('钉钉', 'DingTalk')" name="dingtalk">
        <el-form label-position="top" class="sheet">
          <el-form-item :label="tx('已绑 unionId', 'Linked unionId')">
            <el-input :model-value="dingtalkBinding?.subject || ''" disabled :placeholder="tx('未绑定', 'Not linked')" />
          </el-form-item>
          <el-form-item :label="tx('手机号', 'Phone')">
            <div class="inline-row">
              <el-input v-model="dingtalkPhone" :placeholder="tx('用手机号查 unionId', 'Look up unionId by phone')" />
              <el-button :loading="dingtalkLoading" @click="lookupDingTalk">{{ tx('查询', 'Look up') }}</el-button>
            </div>
          </el-form-item>
          <el-form-item label="unionId">
            <div class="inline-row">
              <el-input v-model="dingtalkUnionId" :placeholder="tx('查询或手填 unionId', 'Look up or type a unionId')" :disabled="systemAccount" />
              <el-tooltip :disabled="!systemAccount" :content="tips.dingtalk" placement="top">
                <span>
                  <el-button type="primary" :disabled="systemAccount" data-test="user-dingtalk-bind" @click="bindDingTalk">{{ tx('绑定', 'Link') }}</el-button>
                </span>
              </el-tooltip>
              <el-button v-if="dingtalkBinding?.subject" type="danger" @click="unbindDingTalk">{{ tx('解绑', 'Unlink') }}</el-button>
            </div>
          </el-form-item>
        </el-form>
      </el-tab-pane>

      <el-tab-pane :label="tx('安全', 'Security')" name="security">
        <el-form label-position="top" class="sheet">
          <el-form-item v-if="isPlatformAdmin" :label="tx('新密码', 'New password')">
            <div class="inline-row">
              <el-input v-model="newPassword" type="password" show-password :placeholder="tx('设置新密码（6–20 位，不回显旧密码）', 'Set a new password (6–20 characters)')" />
              <el-button type="primary" @click="setPassword">{{ tx('设置密码', 'Set password') }}</el-button>
            </div>
          </el-form-item>
          <el-form-item :label="tx('状态', 'Status')">
            <el-tooltip :disabled="!systemAccount" :content="tips.disable" placement="top">
              <span>
                <el-button
                  :type="user?.status === 'ACTIVE' ? 'danger' : 'success'"
                  :disabled="systemAccount && user?.status === 'ACTIVE'"
                  data-test="user-edit-toggle-status"
                  @click="toggleStatus"
                >
                  {{ user?.status === 'ACTIVE' ? tx('停用账号', 'Disable account') : tx('启用账号', 'Enable account') }}
                </el-button>
              </span>
            </el-tooltip>
          </el-form-item>
        </el-form>
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../../api'
import { lang } from '../../i18n'
import { dataScopeLabel } from '../../constants/dataScopes'
import { formatDateTime } from '../../utils/format'
import { isLockedRole, isSystemAccount, systemAccountTips, userLabel, userSubline } from '../../utils/userAccount'

const props = defineProps({
  modelValue: Boolean,
  mode: { type: String, default: 'access' },
  userId: { type: String, default: '' },
  tenantId: { type: String, default: '' },
  tenants: { type: Array, default: () => [] },
  isPlatformAdmin: Boolean
})
const emit = defineEmits(['update:modelValue', 'changed'])

function tx(zh, en) {
  return lang.value === 'en' ? en : zh
}
const tips = computed(() => systemAccountTips(lang.value === 'en'))
function linked(provider) {
  if (provider === 'DINGTALK' && dingtalkBinding.value?.subject) return true
  return (user.value?.linkedProviders || []).includes(provider)
}
function setLinked(provider, on) {
  const next = new Set(user.value?.linkedProviders || [])
  if (on) next.add(provider)
  else next.delete(provider)
  user.value.linkedProviders = [...next]
}

const user = ref(null)
const loading = ref(false)
const activeTab = ref('apps')
const profile = ref({ displayName: '', username: '', email: '', phone: '' })
const savingProfile = ref(false)
const extRows = ref([])
const extForm = ref({ system: '', externalId: '' })
const dingtalkBinding = ref(null)
const dingtalkPhone = ref('')
const dingtalkUnionId = ref('')
const dingtalkLoading = ref(false)
const newPassword = ref('')

// 应用与角色：先选租户（平台管理员可跨租户），再选应用，角色按 (租户, 应用) 过滤
const ctxTenantId = ref('')
const ctxAppCode = ref('')
const ctxApps = ref([])
const ctxRoles = ref([])
const checkedRoleCodes = ref([])
const appsLoading = ref(false)

const systemAccount = computed(() => isSystemAccount(user.value))
const tenantOptions = computed(() => (props.isPlatformAdmin ? props.tenants : props.tenants.filter((t) => t.id === props.tenantId)))
const roleOptions = computed(() => ctxRoles.value.filter((r) => (ctxAppCode.value ? r.appCode === ctxAppCode.value : !r.appCode)))
const ctxAppName = computed(() => ctxApps.value.find((a) => a.code === ctxAppCode.value)?.name || ctxAppCode.value)
const aggregatedPermissions = computed(() => {
  const set = new Set()
  for (const code of checkedRoleCodes.value) {
    roleOptions.value.find((r) => r.code === code)?.permissionCodes?.forEach((p) => set.add(p))
  }
  return [...set].sort()
})
const permGroups = computed(() => {
  const map = new Map()
  for (const code of aggregatedPermissions.value) {
    const parts = code.split('.')
    const key = parts.length >= 3 ? parts.slice(0, 2).join('.') : (parts[0] || code)
    if (!map.has(key)) map.set(key, [])
    map.get(key).push(code)
  }
  return [...map.entries()].map(([label, codes]) => ({ label, codes }))
})
function chipText(group, code) {
  const prefix = `${group}.`
  return code.startsWith(prefix) ? code.slice(prefix.length) : code
}

watch(() => [props.modelValue, props.userId, props.mode], async ([open]) => {
  if (!open || !props.userId) return
  activeTab.value = props.mode === 'details' ? 'profile' : 'apps'
  newPassword.value = ''
  dingtalkPhone.value = ''
  dingtalkUnionId.value = ''
  extForm.value = { system: '', externalId: '' }
  ctxTenantId.value = props.tenantId
  ctxAppCode.value = ''
  user.value = null
  await reload()
  if (props.mode === 'details') return
  // 默认定位到用户在当前租户已开通的第一个应用，方便直接改角色
  ctxAppCode.value = (user.value?.assignedAppDetails || []).find((a) => a.tenantId === ctxTenantId.value)?.appCode || ''
  refreshCheckedRoles()
}, { immediate: true })

async function reload() {
  loading.value = true
  try {
    const u = await api(`/api/v1/users/${props.userId}`)
    user.value = u
    profile.value = { displayName: u.displayName || '', username: u.username || '', email: u.email || '', phone: u.phone || '' }
    if (props.isPlatformAdmin) {
      const [exts, dt] = await Promise.all([
        api(`/api/v1/users/${u.id}/external-ids`).catch(() => []),
        api(`/api/v1/users/${u.id}/federated-identities/dingtalk`).catch(() => null)
      ])
      extRows.value = exts || []
      dingtalkBinding.value = dt || null
    }
    else if (props.tenantId) {
      extRows.value = await api(`/api/v1/users/${u.id}/external-ids?tenantId=${props.tenantId}`).catch(() => [])
    }
    else {
      extRows.value = []
      dingtalkBinding.value = null
    }
    if (props.mode !== 'details') await loadCtx()
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    loading.value = false
  }
}

async function loadCtx() {
  if (!ctxTenantId.value) return
  appsLoading.value = true
  try {
    const [apps, roles] = await Promise.all([
      api(`/api/v1/tenants/${ctxTenantId.value}/apps`).catch(() => []),
      api(`/api/v1/tenants/${ctxTenantId.value}/roles`).catch(() => [])
    ])
    ctxApps.value = apps || []
    ctxRoles.value = roles || []
    refreshCheckedRoles()
  }
  finally {
    appsLoading.value = false
  }
}

function roleCodesFor(tenantId, appCode) {
  return (user.value?.roleBindings || [])
    .filter((rb) => rb.tenantId === tenantId && (rb.appCode || '') === (appCode || ''))
    .map((rb) => rb.roleCode)
}

function refreshCheckedRoles() {
  checkedRoleCodes.value = roleCodesFor(ctxTenantId.value, ctxAppCode.value)
}

function onCtxTenantChange() {
  ctxAppCode.value = ''
  loadCtx()
}

function isAppAssigned(tId, appCode) {
  return (user.value?.assignedAppDetails || []).some((a) => a.tenantId === tId && a.appCode === appCode)
}

async function afterChange() {
  await reload()
  emit('changed')
}

async function toggleApp(tId, appCode, checked) {
  appsLoading.value = true
  try {
    if (checked) {
      const hadUser = roleCodesFor(tId, appCode).includes('user')
      await api(`/api/v1/users/${user.value.id}/apps`, { method: 'POST', body: JSON.stringify({ tenantId: tId, appCode }) })
      await reload()
      // 开通接口会带上 code 为 user 的角色。授权页不默认勾它，已有的不动。
      if (!hadUser && roleCodesFor(tId, appCode).includes('user')) {
        const qs = `tenantId=${tId}&roleCode=user&appCode=${encodeURIComponent(appCode)}`
        try {
          await api(`/api/v1/users/${user.value.id}/roles?${qs}`, { method: 'DELETE', silentError: true })
          await reload()
        }
        catch {
          // 服务端拒绝去掉时保留勾选。
        }
      }
      ElMessage.success(tx(`已开通 ${appCode}`, `Assigned ${appCode}`))
      emit('changed')
    }
    else {
      await api(`/api/v1/users/${user.value.id}/apps?tenantId=${tId}&appCode=${encodeURIComponent(appCode)}`, { method: 'DELETE' })
      ElMessage.success(tx(`已取消 ${appCode}`, `Unassigned ${appCode}`))
      await afterChange()
    }
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    appsLoading.value = false
  }
}

async function onRolesChange(next) {
  const old = checkedRoleCodes.value
  const added = next.filter((c) => !old.includes(c))
  const removed = old.filter((c) => !next.includes(c))
  if (!added.length && !removed.length) return
  const tId = ctxTenantId.value
  const appCode = ctxAppCode.value
  appsLoading.value = true
  try {
    for (const c of added) {
      await api(`/api/v1/users/${user.value.id}/roles`, {
        method: 'POST',
        body: JSON.stringify({ tenantId: tId, roleCode: c, appCode: appCode || undefined })
      })
    }
    for (const c of removed) {
      const qs = `tenantId=${tId}&roleCode=${encodeURIComponent(c)}${appCode ? `&appCode=${encodeURIComponent(appCode)}` : ''}`
      await api(`/api/v1/users/${user.value.id}/roles?${qs}`, { method: 'DELETE' })
    }
    ElMessage.success(tx('角色已更新', 'Roles updated'))
    await afterChange()
  }
  catch {
    await reload()
  }
  finally {
    appsLoading.value = false
  }
}

async function saveProfile() {
  savingProfile.value = true
  try {
    await api(`/api/v1/users/${user.value.id}`, { method: 'PUT', body: JSON.stringify(profile.value) })
    ElMessage.success(tx('资料已保存', 'Profile saved'))
    await afterChange()
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    savingProfile.value = false
  }
}

async function reloadExt() {
  const query = props.isPlatformAdmin || !props.tenantId ? '' : `?tenantId=${props.tenantId}`
  extRows.value = await api(`/api/v1/users/${user.value.id}/external-ids${query}`)
}

async function saveExt() {
  if (!extForm.value.system || !extForm.value.externalId) {
    ElMessage.warning(tx('system 与 externalId 都必填', 'system and externalId are required'))
    return
  }
  try {
    await api(`/api/v1/users/${user.value.id}/external-ids`, {
      method: 'PUT',
      body: JSON.stringify({ tenantId: props.tenantId, ...extForm.value })
    })
    ElMessage.success(tx('外部 ID 已保存', 'External ID saved'))
    extForm.value = { system: '', externalId: '' }
    await reloadExt()
  }
  catch {
    // 错误已由 api 弹出
  }
}

async function deleteExt(row) {
  try {
    await ElMessageBox.confirm(tx(`删除外部 ID ${row.system}?`, `Delete external ID ${row.system}?`), tx('确认', 'Confirm'), { type: 'warning', confirmButtonText: tx('删除', 'Delete'), cancelButtonText: tx('取消', 'Cancel') })
  }
  catch {
    return
  }
  try {
    await api(`/api/v1/users/${user.value.id}/external-ids?tenantId=${row.tenantId || props.tenantId}&system=${encodeURIComponent(row.system)}`, { method: 'DELETE' })
    ElMessage.success(tx('已删除', 'Deleted'))
    await reloadExt()
  }
  catch {
    // 错误已由 api 弹出
  }
}

async function lookupDingTalk() {
  if (!dingtalkPhone.value) {
    ElMessage.warning(tx('请输入手机号搜索', 'Enter a phone number'))
    return
  }
  dingtalkLoading.value = true
  try {
    const data = await api(`/api/v1/dingtalk/lookup-by-mobile?mobile=${encodeURIComponent(dingtalkPhone.value)}`)
    if (!data?.unionId) {
      ElMessage.warning(tx('未查到该手机号对应的钉钉 unionId', 'No DingTalk unionId for this phone'))
      return
    }
    dingtalkUnionId.value = data.unionId
    ElMessage.success(tx('已查到钉钉 unionId', 'DingTalk unionId found'))
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    dingtalkLoading.value = false
  }
}

async function bindDingTalk() {
  if (!dingtalkUnionId.value) {
    ElMessage.warning(tx('请先查询或填写 unionId', 'Look up or enter a unionId first'))
    return
  }
  try {
    await api(`/api/v1/users/${user.value.id}/federated-identities/dingtalk`, {
      method: 'PUT',
      body: JSON.stringify({ subject: dingtalkUnionId.value, email: user.value.email })
    })
    ElMessage.success(tx('钉钉已绑定', 'DingTalk linked'))
    dingtalkBinding.value = await api(`/api/v1/users/${user.value.id}/federated-identities/dingtalk`)
    setLinked('DINGTALK', true)
    emit('changed')
  }
  catch {
    // 错误已由 api 弹出
  }
}

async function unbindDingTalk() {
  try {
    await ElMessageBox.confirm(tx('解绑该用户的钉钉账号?', 'Unlink this user’s DingTalk account?'), tx('确认', 'Confirm'), { type: 'warning', confirmButtonText: tx('解绑', 'Unlink'), cancelButtonText: tx('取消', 'Cancel') })
  }
  catch {
    return
  }
  try {
    await api(`/api/v1/users/${user.value.id}/federated-identities/dingtalk`, { method: 'DELETE' })
    ElMessage.success(tx('已解绑', 'Unlinked'))
    dingtalkBinding.value = null
    dingtalkUnionId.value = ''
    setLinked('DINGTALK', false)
    emit('changed')
  }
  catch {
    // 错误已由 api 弹出
  }
}

async function setPassword() {
  if (!newPassword.value || !newPassword.value.trim()) {
    ElMessage.warning(tx('请输入新密码', 'Enter a new password'))
    return
  }
  if (newPassword.value.length < 6 || newPassword.value.length > 20) {
    ElMessage.warning(tx('新密码长度需为 6–20 位', 'New password must be 6–20 characters'))
    return
  }
  try {
    await api(`/api/v1/users/${user.value.id}/password`, { method: 'POST', body: JSON.stringify({ password: newPassword.value }) })
    ElMessage.success(tx('密码已设置', 'Password set'))
    newPassword.value = ''
  }
  catch {
    // 错误已由 api 弹出
  }
}

async function toggleStatus() {
  const next = user.value.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  try {
    await api(`/api/v1/users/${user.value.id}/status`, { method: 'PATCH', body: JSON.stringify({ status: next }) })
    ElMessage.success(next === 'ACTIVE' ? tx('已启用', 'Enabled') : tx('已停用', 'Disabled'))
    await afterChange()
  }
  catch {
    // 错误已由 api 弹出
  }
}
</script>

<style scoped>
.who { display: flex; align-items: center; gap: 10px; min-width: 0; padding-right: 28px; }
.person-icon { flex: none; width: 28px; height: 28px; color: #5f6368; }
.person-icon svg { width: 100%; height: 100%; fill: none; stroke: currentColor; stroke-width: 1.6; stroke-linecap: round; }
.who-copy { min-width: 0; flex: 1; }
.who-name { display: flex; align-items: center; gap: 8px; font-size: 15px; font-weight: 500; color: #202124; }
.who-sub { margin-top: 2px; color: #5f6368; font-size: 12px; }
.system-badge { font-size: 11px; font-weight: 500; color: #6d28d9; background: #ede9fe; border-radius: 4px; padding: 0 6px; line-height: 18px; }
.fed-line { display: flex; gap: 6px; flex: none; }
.link-badge { font-size: 11px; font-weight: 500; color: #174ea6; background: #e8f0fe; border-radius: 4px; padding: 0 6px; line-height: 18px; }
.link-badge.off { color: #80868b; background: #f1f3f4; }
.grant { display: flex; flex-direction: column; gap: 12px; }
.pick-row { display: flex; gap: 8px; }
.pick { flex: 1; }
.assign-row { display: flex; align-items: center; gap: 12px; padding: 10px 12px; border: 1px solid var(--iam-border); border-radius: 8px; }
.assign-row b { display: block; font-size: 13px; font-weight: 500; color: #202124; }
.assign-row span { color: #5f6368; font-size: 12px; }
.section-label { display: flex; align-items: baseline; gap: 8px; font-size: 13px; font-weight: 500; color: #202124; }
.role-list { display: flex; flex-direction: column; max-height: 280px; overflow: auto; border: 1px solid var(--iam-border); border-radius: 8px; }
.role-list :deep(.el-checkbox) { display: flex; align-items: center; height: auto; margin: 0; padding: 9px 12px; border-bottom: 1px solid var(--iam-border-light); }
.role-list :deep(.el-checkbox:last-child) { border-bottom: 0; }
.role-list :deep(.el-checkbox:hover) { background: #f8f9fa; }
.role-list :deep(.el-checkbox__label) { display: flex; flex: 1; align-items: baseline; justify-content: space-between; gap: 12px; min-width: 0; }
.role-name { color: #202124; font-size: 13px; }
.role-scope { flex: none; color: #80868b; font-size: 12px; font-weight: 400; }
.empty-line, .muted { margin: 0; color: #80868b; font-size: 12px; font-weight: 400; }
.perm-fold { border-top: 1px solid var(--iam-border-light); padding-top: 10px; }
.perm-fold summary { cursor: pointer; font-size: 13px; font-weight: 500; color: #202124; }
.perm-fold .muted { display: block; margin-top: 6px; }
.code-groups { margin-top: 8px; }
.code-group { display: grid; grid-template-columns: 88px minmax(0, 1fr); gap: 6px 10px; padding: 6px 0; }
.code-group-label { padding-top: 2px; font-family: var(--iam-font-mono); font-size: 12px; color: #5f6368; }
.code-chips { display: flex; flex-wrap: wrap; gap: 6px; }
.code-chip { height: 22px; padding: 0 8px; border-radius: 11px; background: #f1f3f4; color: #3c4043; font-family: var(--iam-font-mono); font-size: 12px; line-height: 22px; }
.sheet :deep(.el-form-item) { margin-bottom: 12px; }
.facts { display: flex; flex-direction: column; gap: 6px; margin-bottom: 14px; }
.fact { display: grid; grid-template-columns: 72px minmax(0, 1fr); gap: 8px; font-size: 12.5px; }
.fact span { color: #80868b; }
.fact b { font-weight: 400; color: #202124; overflow-wrap: anywhere; }
.mono { font-family: var(--iam-font-mono); font-size: 12px; }
.sheet-actions { display: flex; justify-content: flex-end; }
.inline-row { display: flex; gap: 8px; width: 100%; }
.ext-table { margin-bottom: 12px; }
</style>

<style>
.grant-dialog.el-dialog { border-radius: 12px; }
.grant-dialog .el-dialog__header { padding: 16px 20px 4px; margin-right: 0; }
.grant-dialog .el-dialog__body { padding: 8px 20px 20px; }
.grant-dialog .el-dialog__headerbtn { top: 16px; right: 16px; }
</style>
