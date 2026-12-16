<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'Permissions' : '权限码' }}</h2>
        <p class="scope-note">{{ lang === 'en' ? 'Platform-wide. This page does not follow the selected tenant.' : '全平台，不随当前租户变化' }}</p>
        <p class="page-subtitle">{{ lang === 'en' ? 'Register permissions and bind APIs to menus and buttons. Roles and permission sets only grant the UI items.' : '登记权限码；在菜单和按钮上绑定接口。角色和权限套餐只勾菜单和按钮，鉴权时自动带上绑定的 API。' }}</p>
      </div>
      <div class="header-actions">
        <el-button type="primary" @click="openCreate">{{ lang === 'en' ? 'New permission' : '新增权限码' }}</el-button>
      </div>
    </div>

    <div class="kind-cards">
      <button v-for="k in KINDS" :key="k.value" :class="['kind-card', { active: kindFilter === k.value }]" @click="kindFilter = kindFilter === k.value ? '' : k.value">
        <span :class="['kind', k.value.toLowerCase()]">{{ k.value }}</span>
        <b>{{ kindCounts[k.value] || 0 }}</b>
        <span class="muted">{{ k.label }}</span>
      </button>
    </div>

    <div class="toolbar-card">
      <el-select v-model="kindFilter" :placeholder="tx('全部类型', 'All kinds')" style="width: 170px">
        <el-option :label="tx('全部类型', 'All kinds')" value="" />
        <el-option v-for="k in KINDS" :key="k.value" :label="`${k.value} · ${k.label}`" :value="k.value" />
      </el-select>
      <el-select v-model="appFilter" filterable clearable :placeholder="tx('全部所属应用', 'All apps')" style="width: 180px">
        <el-option :label="tx('平台/全局', 'Platform-wide')" value="__global__" />
        <el-option v-for="a in appCodes" :key="a" :label="a" :value="a" />
      </el-select>
      <span class="result-count">
        {{ tx(`共登记 ${rows.length} 个权限码`, `${rows.length} permissions`) }}
        <template v-if="visibleRows.length !== rows.length">{{ tx(`，筛出 ${visibleRows.length} 个`, `, ${visibleRows.length} shown`) }}</template>
      </span>
    </div>

    <el-table v-loading="loading" :data="pagedRows" @sort-change="onSort">
      <el-table-column :label="tx('权限唯一编码', 'Code')" min-width="240" prop="code" sortable="custom">
        <template #default="{ row }"><span class="mono-code">{{ row.code }}</span></template>
      </el-table-column>
      <el-table-column :label="tx('名称与说明', 'Name')" min-width="240">
        <template #default="{ row }">
          <div class="perm-name">{{ row.name }}</div>
          <div v-if="row.description" class="muted">{{ row.description }}</div>
        </template>
      </el-table-column>
      <el-table-column :label="tx('类型', 'Kind')" width="110">
        <template #default="{ row }"><span :class="['kind', row.kind?.toLowerCase()]">{{ row.kind }}</span></template>
      </el-table-column>
      <el-table-column :label="tx('所属应用', 'App')" width="140">
        <template #default="{ row }">
          <span v-if="row.appCode" class="mono-code">{{ row.appCode }}</span>
          <span v-else class="muted">{{ tx('平台/全局', 'Platform-wide') }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('绑定接口 / 网关策略', 'Bound APIs / Gateway')" min-width="220">
        <template #default="{ row }">
          <template v-if="row.kind === 'MENU' || row.kind === 'BUTTON'">
            <span v-if="(row.apiBindingCodes || []).length" class="usage">
              {{ tx(`${row.apiBindingCodes.length} 个：`, `${row.apiBindingCodes.length}: `) }}{{ row.apiBindingCodes.slice(0, 2).join(', ') }}<template v-if="row.apiBindingCodes.length > 2">…</template>
            </span>
            <span v-else class="muted">{{ tx('未绑定', 'None') }}</span>
          </template>
          <template v-else-if="row.kind === 'SCOPE' && row.gatewayAudience">
            <span class="mono-code">{{ row.gatewayAudience }}</span>
            <span class="usage">
              · {{ row.privilegedMachineOnly
                ? tx('仅机器', 'Machine only')
                : (row.autoGrantOnAppAccess ? tx('自动派生', 'Auto-grant') : tx('显式授予', 'Explicit')) }}
              <template v-if="row.riskLevel"> · {{ row.riskLevel }}</template>
            </span>
          </template>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('引用', 'Used by')" width="220">
        <template #default="{ row }">
          <span class="usage">{{ tx(`组 ${usage(row.code).groups} · 角色 ${usage(row.code).roles} · 用户 ${usage(row.code).users}`, `Sets ${usage(row.code).groups} · Roles ${usage(row.code).roles} · Users ${usage(row.code).users}`) }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('操作', 'Actions')" width="280" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="row.kind === 'MENU' || row.kind === 'BUTTON'"
            link
            type="primary"
            data-test="perm-bind-api"
            @click="openBindings(row)"
          >{{ tx('绑定接口', 'Bind APIs') }}</el-button>
          <el-button link type="primary" @click="openDetail(row)">{{ tx('查看引用', 'Usage') }}</el-button>
          <el-button link type="primary" data-test="perm-edit" @click="openEdit(row)">{{ tx('编辑', 'Edit') }}</el-button>
          <el-button link type="danger" data-test="perm-delete" @click="remove(row)">{{ tx('删除', 'Delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      class="pager"
      background
      layout="total, prev, pager, next, sizes"
      :total="visibleRows.length"
      :page-size="pageSize"
      :current-page="page"
      :page-sizes="[20, 50, 100, 200]"
      @current-change="(p) => (page = p)"
      @size-change="(s) => { pageSize = s; page = 1 }"
    />

    <PermissionFormDialog
      v-model="formVisible"
      :permission="editing"
      :kinds="KINDS"
      :defaults="formDefaults"
      :all-permissions="rows"
      :apps="apps"
      @saved="onSaved"
    />

    <PermissionApiBindingDrawer
      v-model="bindingVisible"
      :permission="bindingTarget"
      :all-permissions="rows"
      @saved="onBindingSaved"
    />

    <PermissionUsageDrawer v-model="detailVisible" :permission-id="detailId" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import PermissionApiBindingDrawer from '../components/permissions/PermissionApiBindingDrawer.vue'
import PermissionFormDialog from '../components/permissions/PermissionFormDialog.vue'
import PermissionUsageDrawer from '../components/permissions/PermissionUsageDrawer.vue'
import { lang, tx } from '../i18n'
import { pageQuery as keyword } from '../pageQuery'
import { confirmThenRun } from '../utils/guardedAction'

const KINDS = computed(() => [
  { value: 'MENU', label: tx('前端菜单', 'Menu') },
  { value: 'BUTTON', label: tx('按钮组件', 'Button') },
  { value: 'API', label: tx('后端接口', 'API') },
  { value: 'SCOPE', label: tx('OIDC 范围', 'OIDC scope') }
])

const rows = ref([])
const apps = ref([])
const catalog = ref([])
const loading = ref(false)
const kindFilter = ref('')
const appFilter = ref('')
const sortOrder = ref('ascending')
const page = ref(1)
const pageSize = ref(50)
const formVisible = ref(false)
const editing = ref(null)
const formDefaults = ref({})
const detailVisible = ref(false)
const detailId = ref('')
const bindingVisible = ref(false)
const bindingTarget = ref(null)

const appCodes = computed(() => [...new Set([
  ...apps.value.map((a) => a.code).filter(Boolean),
  ...rows.value.map((r) => r.appCode).filter(Boolean)
])].sort())
const kindCounts = computed(() => rows.value.reduce((acc, r) => ({ ...acc, [r.kind]: (acc[r.kind] || 0) + 1 }), {}))

// 目录接口按租户返回每个码的引用，这里跨租户汇总成计数
const usageByCode = computed(() => {
  const map = new Map()
  for (const t of catalog.value) {
    for (const p of t.permissions || []) {
      const u = map.get(p.code) || { groups: new Set(), roles: 0, users: 0 }
      ;(p.groupCodes || []).forEach((g) => u.groups.add(g))
      u.roles += (p.roleCodes || []).length
      u.users += (p.userNames || []).length
      map.set(p.code, u)
    }
  }
  return map
})
function usage(code) {
  const u = usageByCode.value.get(code)
  return { groups: u ? u.groups.size : 0, roles: u?.roles || 0, users: u?.users || 0 }
}

const visibleRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  const list = rows.value.filter((r) => (!kindFilter.value || r.kind === kindFilter.value)
    && (!appFilter.value
      || (appFilter.value === '__global__' ? !r.appCode : r.appCode === appFilter.value))
    && (!kw || r.code.toLowerCase().includes(kw) || (r.name || '').toLowerCase().includes(kw)))
  const dir = sortOrder.value === 'descending' ? -1 : 1
  return list.sort((a, b) => dir * a.code.localeCompare(b.code))
})
const pagedRows = computed(() => visibleRows.value.slice((page.value - 1) * pageSize.value, page.value * pageSize.value))

watch([keyword, kindFilter, appFilter], () => { page.value = 1 })

function onSort({ order }) {
  sortOrder.value = order || 'ascending'
}

async function load() {
  loading.value = true
  try {
    const [list, cat, allApps] = await Promise.all([
      api('/api/v1/permissions'),
      api('/api/v1/permissions/catalog').catch(() => []),
      api('/api/v1/apps').catch(() => [])
    ])
    rows.value = list || []
    catalog.value = cat || []
    apps.value = allApps || []
  }
  catch (e) {
    ElMessage.error(e.message)
  }
  finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = null
  formDefaults.value = {
    code: appFilter.value && appFilter.value !== '__global__' ? `${appFilter.value}.` : '',
    appCode: appFilter.value && appFilter.value !== '__global__' ? appFilter.value : '',
    kind: kindFilter.value || 'API'
  }
  formVisible.value = true
}

function openEdit(row) {
  editing.value = row
  formVisible.value = true
}

function openBindings(row) {
  bindingTarget.value = row
  bindingVisible.value = true
}

function onBindingSaved(saved) {
  if (!saved?.id) {
    load()
    return
  }
  const idx = rows.value.findIndex((r) => r.id === saved.id)
  if (idx >= 0) rows.value[idx] = { ...rows.value[idx], ...saved }
  else load()
}

async function onSaved(saved) {
  if (!editing.value && saved?.code) keyword.value = saved.code
  await load()
}

// 先用详情接口做预检：还被权限组 / 角色直接绑定时提前提示；最终以后端判断为准
async function remove(row) {
  const detail = await api(`/api/v1/permissions/${row.id}`).catch(() => null)
  const groups = detail?.groups || []
  const directRoles = (detail?.roles || []).filter((r) => r.source === 'DIRECT')
  const en = lang.value === 'en'
  const refs = []
  if (groups.length) refs.push(en ? `${groups.length} sets (${sampleNames(groups.map((g) => g.code))})` : `${groups.length} 个权限组（${sampleNames(groups.map((g) => g.code))}）`)
  if (directRoles.length) refs.push(en
    ? `${directRoles.length} roles bound directly (${sampleNames(directRoles.map((r) => `${r.tenantCode}/${r.appCode ? `${r.appCode}:` : ''}${r.code}`))})`
    : `${directRoles.length} 个角色直接绑定（${sampleNames(directRoles.map((r) => `${r.tenantCode}/${r.appCode ? `${r.appCode}:` : ''}${r.code}`))}）`)
  const warning = refs.length
    ? (en
      ? `This permission is still used by ${refs.join(', ')}. Delete will be rejected until those references are removed. Try anyway?`
      : `该权限码仍被 ${refs.join('、')} 引用，删除会被拒绝，请先解除这些引用。仍要尝试吗？`)
    : tx('删除后不能恢复。', 'This cannot be undone.')
  const deleted = await confirmThenRun({
    title: tx('删除权限码', 'Delete permission'),
    message: en
      ? `Delete “${row.name}” (${row.code})? ${warning}`
      : `确定删除权限码「${row.name}」(${row.code})？${warning}`,
    confirmText: refs.length ? tx('仍要删除', 'Delete anyway') : tx('删除', 'Delete'),
    failTitle: tx('无法删除权限码', 'Could not delete permission'),
    run: () => api(`/api/v1/permissions/${row.id}`, { method: 'DELETE', silentError: true })
  })
  if (deleted) {
    ElMessage.success(tx('权限码已删除', 'Permission deleted'))
    await load()
  }
}

function sampleNames(names, limit = 3) {
  const sep = lang.value === 'en' ? ', ' : '、'
  const more = lang.value === 'en' ? ' more' : ' 等'
  return names.length > limit ? `${names.slice(0, limit).join(sep)}${more}` : names.join(sep)
}

function openDetail(row) {
  detailId.value = row.id
  detailVisible.value = true
}

onMounted(load)
</script>

<style scoped>
.header-actions { display: flex; gap: 8px; }
.kind-cards { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.kind-card { display: flex; align-items: center; gap: 10px; background: #fff; border: 1px solid var(--iam-border); border-radius: 8px; padding: 12px 16px; cursor: pointer; text-align: left; }
.kind-card b { font-size: 20px; font-weight: 600; color: var(--iam-text-primary); }
.kind-card.active { border-color: var(--iam-primary); background: var(--iam-primary-soft); }
.toolbar-card { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.result-count { margin-left: auto; font-size: 12.5px; color: var(--iam-text-muted); }
.perm-name { color: var(--iam-text-primary); font-weight: 500; }
.muted { color: var(--iam-text-muted); font-size: 12px; }
.usage { font-size: 12px; color: var(--iam-text-secondary); }
.kind { display: inline-block; font-size: 11px; font-family: var(--iam-font-mono); border-radius: 4px; padding: 0 6px; background: var(--iam-bg-subtle); }
.kind.menu { background: #e8f0fe; color: #1a73e8; }
.kind.button { background: #fce8e6; color: #c5221f; }
.kind.api { background: #f1f3f4; color: #3c4043; }
.kind.scope { background: #e6f4ea; color: #137333; }
.pager { justify-content: flex-end; display: flex; }
@media (max-width: 900px) { .kind-cards { grid-template-columns: repeat(2, 1fr); } }
</style>
