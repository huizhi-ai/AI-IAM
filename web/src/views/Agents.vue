<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ tx('AI 智能体', 'AI agents') }}</h2>
        <p class="page-subtitle">{{ tx('将智能体作为租户内一等公民管理：绑定人类责任人、委托执行模式、代办员工与权限上限', 'Manage AI agents as first-class identities with owner, delegation mode, acting user, and scope caps') }}</p>
      </div>
      <div class="header-actions">
        <el-select v-model="tenantId" style="width: 200px" @change="onTenantChange">
          <el-option v-for="t in tenants" :key="t.id" :label="`${t.name || t.code} (${t.code})`" :value="t.id" />
        </el-select>
        <el-button type="primary" @click="openCreate">{{ tx('新建智能体', 'New agent') }}</el-button>
      </div>
    </div>

    <el-table :data="visibleRows" v-loading="loading">
      <el-table-column :label="tx('智能体', 'Agent')" min-width="190">
        <template #default="{ row }">
          <div><strong>{{ row.name }}</strong></div>
          <div class="mono-code muted">{{ row.code }}</div>
        </template>
      </el-table-column>
      <el-table-column :label="tx('委托模式', 'Delegation')" width="150">
        <template #default="{ row }">
          <el-tag size="small" :type="row.delegationMode === 'ON_BEHALF_OF' ? 'primary' : 'warning'">
            {{ row.delegationMode === 'ON_BEHALF_OF' ? tx('代人执行 (OBO)', 'On behalf of') : tx('自主运行', 'Autonomous') }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="tx('责任人 / 代办人', 'Owner / Acting user')" min-width="220">
        <template #default="{ row }">
          <div>{{ tx('责', 'Owner') }}: {{ row.ownerDisplayName || '—' }}</div>
          <div class="muted">
            {{ tx('代', 'Act') }}: {{ row.actingUserDisplayName || tx('未绑定', 'None') }}
            <span v-for="sys in (row.actingUserExternalSystems || [])" :key="sys" class="ext-badge">{{ sys }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column :label="tx('允许网关', 'Audiences')" width="130">
        <template #default="{ row }">
          <div class="tag-wrap">
            <span v-for="a in (row.allowedAudiences || [])" :key="a" class="mono-code">{{ a }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column :label="tx('Scope 上限', 'Max scopes')" min-width="220">
        <template #default="{ row }">
          <div v-if="(row.maxScopes || []).length" class="tag-wrap">
            <span v-for="s in row.maxScopes" :key="s" class="mono-code">{{ s }}</span>
          </div>
          <span v-else class="muted">{{ tx('不额外裁剪', 'Uncapped') }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('有效密钥', 'Keys')" width="90" prop="activeKeyCount" />
      <el-table-column :label="tx('状态', 'Status')" width="100">
        <template #default="{ row }">
          <span :class="['status-pill', row.status === 'ACTIVE' ? 'is-active' : 'is-disabled']">
            {{ row.status === 'ACTIVE' ? tx('启用', 'Active') : tx('已停用', 'Disabled') }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('操作', 'Actions')" width="260" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">{{ tx('编辑', 'Edit') }}</el-button>
          <el-button link type="primary" @click="goIssueKey(row)">{{ tx('发密钥', 'Issue key') }}</el-button>
          <el-button link type="primary" @click="goDiagnose(row)">{{ tx('诊断', 'Diagnose') }}</el-button>
          <el-button link :type="row.status === 'ACTIVE' ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 'ACTIVE' ? tx('停用', 'Disable') : tx('启用', 'Enable') }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editingId ? tx('编辑智能体', 'Edit agent') : tx('新建 AI 智能体', 'Create AI agent')" width="580px">
      <el-form label-position="top">
        <div class="two-col">
          <el-form-item :label="tx('编码 (Code)', 'Code')">
            <el-input v-model="form.code" :disabled="!!editingId" placeholder="e.g. demo-agent" />
          </el-form-item>
          <el-form-item :label="tx('名称', 'Name')">
            <el-input v-model="form.name" :placeholder="tx('如：示例智能体', 'e.g. Demo agent')" />
          </el-form-item>
        </div>
        <el-form-item :label="tx('描述', 'Description')">
          <el-input v-model="form.description" :placeholder="tx('用途与责任边界说明', 'Purpose and responsibility notes')" />
        </el-form-item>
        <div class="two-col">
          <el-form-item :label="tx('人类责任人 (Owner)', 'Human owner')">
            <el-select
              v-model="form.ownerUserId"
              filterable
              remote
              clearable
              :remote-method="searchUsers"
              :loading="userSearchLoading"
              style="width: 100%"
              :placeholder="tx('默认当前操作人', 'Defaults to current user')"
            >
              <el-option v-for="u in users" :key="u.id" :label="userLabel(u)" :value="u.id" />
            </el-select>
          </el-form-item>
          <el-form-item :label="tx('委托模式', 'Delegation mode')">
            <el-select v-model="form.delegationMode" style="width: 100%" @change="onModeChange">
              <el-option :label="tx('ON_BEHALF_OF（代员工执行，MCP 推荐）', 'ON_BEHALF_OF (act as employee)')" value="ON_BEHALF_OF" />
              <el-option :label="tx('AUTONOMOUS（独立租户工作负载）', 'AUTONOMOUS (tenant workload)')" value="AUTONOMOUS" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item :label="tx('默认代办员工', 'Default acting user')" :required="form.delegationMode === 'ON_BEHALF_OF'">
          <el-select
            v-model="form.actingUserId"
            filterable
            remote
            :remote-method="searchUsers"
            :loading="userSearchLoading"
            :clearable="form.delegationMode !== 'ON_BEHALF_OF'"
            :disabled="form.delegationMode === 'AUTONOMOUS'"
            style="width: 100%"
            :placeholder="form.delegationMode === 'AUTONOMOUS' ? tx('AUTONOMOUS 模式不绑定代办员工', 'Not used in AUTONOMOUS mode') : tx('必选：代员工执行模式需要指定默认代办人', 'Required for ON_BEHALF_OF mode')"
          >
            <el-option v-for="u in users" :key="u.id" :label="userLabel(u)" :value="u.id" />
          </el-select>
          <div v-if="editingId" class="muted">{{ tx('提示：变更默认代办人不会改动已签发的旧 Key；maxScopes 与允许网关约会在 10 秒内实时生效。', 'Note: changing acting user does not mutate already-issued keys; maxScopes/audiences enforce dynamically (~10s cache).') }}</div>
        </el-form-item>
        <el-form-item :label="tx('允许网关 (Audiences)', 'Allowed audiences')">
          <el-checkbox-group v-model="form.allowedAudiences">
            <el-checkbox value="ai">ai（模型对话 / 工作流）</el-checkbox>
            <el-checkbox value="mcp">mcp（业务工具网关）</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item :label="tx('允许 Scope 上限（留空不额外裁剪）', 'Max scopes (empty = uncapped)')">
          <el-checkbox-group v-model="form.maxScopes" class="scope-grid">
            <el-checkbox v-for="item in scopeCatalog" :key="item.code" :value="item.code">
              <span class="mono-code">{{ item.code }}</span>
              <span class="muted"> ({{ item.audience }} · {{ item.riskLevel }})</span>
            </el-checkbox>
          </el-checkbox-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ tx('取消', 'Cancel') }}</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ tx('保存', 'Save') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { useTenantScope } from '../composables/useTenantScope'
import { useTenantUserSearch } from '../composables/useTenantUserSearch'
import { tx } from '../i18n'
import { filterByQuery } from '../omnisearch'
import { pageQuery } from '../pageQuery'

const router = useRouter()
const { tenants, tenantId, initTenants, rememberTenant } = useTenantScope()
const rows = ref([])
const { users, userSearchLoading, searchUsers, ensureUsers } = useTenantUserSearch(tenantId)
const scopeCatalog = ref([])
const loading = ref(false)
const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref(null)

const form = ref({
  code: '',
  name: '',
  description: '',
  ownerUserId: '',
  delegationMode: 'ON_BEHALF_OF',
  actingUserId: '',
  allowedAudiences: ['ai', 'mcp'],
  maxScopes: []
})

const visibleRows = computed(() =>
  filterByQuery(rows.value, pageQuery.value, (r) => [r.code, r.name, r.ownerDisplayName, r.actingUserDisplayName, ...(r.maxScopes || [])])
)

function userLabel(u) {
  const main = u.displayName || u.username || u.email || u.id
  return u.email && main !== u.email ? `${main} (${u.email})` : main
}

async function load() {
  if (!tenantId.value) return
  rememberTenant()
  loading.value = true
  try {
    const [agentList, catalog] = await Promise.all([
      api(`/api/v1/tenants/${tenantId.value}/agents`),
      api(`/api/v1/tenants/${tenantId.value}/agent-keys/scope-catalog`).catch(() => []),
      searchUsers('')
    ])
    rows.value = agentList || []
    scopeCatalog.value = catalog || []
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

function onTenantChange() {
  load()
}

function onModeChange(mode) {
  if (mode === 'AUTONOMOUS') {
    form.value.actingUserId = ''
  }
}

async function openCreate() {
  editingId.value = null
  await searchUsers('')
  form.value = {
    code: '',
    name: '',
    description: '',
    ownerUserId: '',
    delegationMode: 'ON_BEHALF_OF',
    actingUserId: '',
    allowedAudiences: ['ai', 'mcp'],
    maxScopes: []
  }
  dialogVisible.value = true
}

async function openEdit(row) {
  editingId.value = row.id
  await ensureUsers([row.ownerUserId, row.actingUserId])
  form.value = {
    code: row.code,
    name: row.name,
    description: row.description || '',
    ownerUserId: row.ownerUserId || '',
    delegationMode: row.delegationMode || 'ON_BEHALF_OF',
    actingUserId: row.actingUserId || '',
    allowedAudiences: [...(row.allowedAudiences || ['ai', 'mcp'])],
    maxScopes: [...(row.maxScopes || [])]
  }
  dialogVisible.value = true
}

async function save() {
  if (!form.value.code || !form.value.name) {
    ElMessage.warning(tx('编码与名称必填', 'Code and name are required'))
    return
  }
  if (form.value.delegationMode === 'ON_BEHALF_OF' && !form.value.actingUserId) {
    ElMessage.warning(tx('ON_BEHALF_OF 模式必须选择默认代办员工', 'Default acting user is required for ON_BEHALF_OF'))
    return
  }
  saving.value = true
  try {
    const body = {
      code: form.value.code.trim(),
      name: form.value.name.trim(),
      description: form.value.description || null,
      ownerUserId: form.value.ownerUserId || null,
      delegationMode: form.value.delegationMode,
      actingUserId: form.value.actingUserId || null,
      allowedAudiences: form.value.allowedAudiences,
      maxScopes: form.value.maxScopes
    }
    if (editingId.value) {
      await api(`/api/v1/tenants/${tenantId.value}/agents/${editingId.value}`, { method: 'PUT', body: JSON.stringify(body) })
    } else {
      await api(`/api/v1/tenants/${tenantId.value}/agents`, { method: 'POST', body: JSON.stringify(body) })
    }
    ElMessage.success(tx('已保存', 'Saved'))
    dialogVisible.value = false
    await load()
  } catch {
    /* handled */
  } finally {
    saving.value = false
  }
}

async function toggleStatus(row) {
  const next = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  if (next === 'DISABLED') {
    try {
      await ElMessageBox.confirm(
        tx(`停用智能体「${row.name}」会同时吊销其名下所有有效 API Key，确认继续？`, `Disabling "${row.name}" will revoke all its active API keys. Continue?`),
        tx('停用确认', 'Confirm disable'),
        { type: 'warning' }
      )
    } catch { return }
  }
  try {
    await api(`/api/v1/tenants/${tenantId.value}/agents/${row.id}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status: next })
    })
    ElMessage.success(tx('状态已更新', 'Status updated'))
    await load()
  } catch { /* handled */ }
}

function goIssueKey(row) {
  router.push({ path: '/agent-keys', query: { agentId: row.id } })
}

function goDiagnose(row) {
  router.push({ path: '/diagnostics', query: { agentId: row.id } })
}

onMounted(async () => {
  await initTenants()
  await load()
})
</script>

<style scoped>
.header-actions { display: flex; gap: 8px; align-items: center; }
.two-col { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.tag-wrap { display: flex; flex-wrap: wrap; gap: 6px; }
.muted { color: var(--iam-text-muted); font-size: 12px; }
.ext-badge {
  display: inline-block; margin-left: 4px; padding: 1px 6px; border-radius: 4px;
  background: #e8f0fe; color: #174ea6; font-size: 11px; font-family: var(--iam-font-mono);
}
.scope-grid { display: flex; flex-direction: column; gap: 4px; }
</style>
