<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ tx('权限链路诊断', 'Access diagnostics') }}</h2>
        <p class="page-subtitle">{{ tx('一键排查租户、智能体、代办员工、应用开通、External ID 与可授 Scope，快速定位 401/403 原因', 'Verify tenant, agent, acting employee, product grants, external IDs, and entitled scopes in one click') }}</p>
      </div>
    </div>

    <div class="toolbar-card">
      <div class="diag-filters">
        <el-select v-model="tenantId" style="width: 200px" @change="onTenantChange">
          <el-option v-for="t in tenants" :key="t.id" :label="`${t.name || t.code} (${t.code})`" :value="t.id" />
        </el-select>
        <el-select v-model="audience" style="width: 140px" @change="runDiagnosis">
          <el-option label="mcp 网关" value="mcp" />
          <el-option label="ai 网关" value="ai" />
        </el-select>
        <el-select v-model="agentId" filterable clearable style="width: 220px" :placeholder="tx('选择智能体（可选）', 'Agent (optional)')" @change="runDiagnosis">
          <el-option v-for="a in agents" :key="a.id" :label="`${a.name} (${a.code})`" :value="a.id" />
        </el-select>
        <el-select
          v-model="userId"
          filterable
          remote
          clearable
          :remote-method="searchUsers"
          :loading="userSearchLoading"
          style="width: 240px"
          :placeholder="tx('选择代办员工（可选）', 'Acting user (optional)')"
          @change="runDiagnosis"
        >
          <el-option v-for="u in users" :key="u.id" :label="userLabel(u)" :value="u.id" />
        </el-select>
        <el-button type="primary" :loading="loading" @click="runDiagnosis">{{ tx('立即诊断', 'Run check') }}</el-button>
      </div>
    </div>

    <div v-if="report" v-loading="loading" class="diag-body">
      <el-alert
        :type="report.ready ? 'success' : 'error'"
        :title="report.ready ? tx('链路完整，具备正常调用条件', 'Ready: all required checks passed') : tx('存在阻塞项，当前条件下调用可能失败', 'Blocked: fix failed checks below')"
        show-icon
        :closable="false"
        style="margin-bottom: 16px"
      />

      <el-table :data="report.checks" style="margin-bottom: 16px">
        <el-table-column prop="label" :label="tx('检查项', 'Check')" width="220" />
        <el-table-column :label="tx('结论', 'Result')" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="row.severity === 'PASS' ? 'success' : row.severity === 'WARN' ? 'warning' : 'danger'">
              {{ row.severity }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="detail" :label="tx('诊断详情', 'Detail')" />
      </el-table>

      <div class="summary-grid">
        <div class="summary-card">
          <div class="muted">{{ tx('可授予 Scope', 'Entitled scopes') }}</div>
          <div class="tag-wrap" style="margin-top: 8px">
            <span v-for="s in (report.entitledScopes || [])" :key="s" class="mono-code">{{ s }}</span>
            <span v-if="!(report.entitledScopes || []).length" class="muted">—</span>
          </div>
        </div>
        <div class="summary-card">
          <div class="muted">{{ tx('代办人已绑外部系统', 'Bound external systems') }}</div>
          <div class="tag-wrap" style="margin-top: 8px">
            <span v-for="s in (report.externalSystemsBound || [])" :key="s" class="mono-code">{{ s }}</span>
            <span v-if="!(report.externalSystemsBound || []).length" class="muted">{{ tx('无', 'None') }}</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import { useTenantScope } from '../composables/useTenantScope'
import { useTenantUserSearch } from '../composables/useTenantUserSearch'
import { tx } from '../i18n'

const route = useRoute()
const { tenants, tenantId, initTenants, rememberTenant } = useTenantScope()
const audience = ref('mcp')
const agentId = ref('')
const userId = ref('')
const agents = ref([])
const { users, userSearchLoading, searchUsers, ensureUsers } = useTenantUserSearch(tenantId)
const loading = ref(false)
const report = ref(null)

function userLabel(u) {
  const main = u.displayName || u.username || u.email || u.id
  return u.email && main !== u.email ? `${main} (${u.email})` : main
}

async function loadOptions() {
  if (!tenantId.value) return
  rememberTenant()
  const [a] = await Promise.all([
    api(`/api/v1/tenants/${tenantId.value}/agents`).catch(() => []),
    searchUsers('')
  ])
  agents.value = a || []
  if (userId.value) await ensureUsers([userId.value])
}

async function runDiagnosis() {
  if (!tenantId.value) return
  loading.value = true
  try {
    const params = new URLSearchParams({ audience: audience.value })
    if (agentId.value) params.set('agentId', agentId.value)
    if (userId.value) params.set('userId', userId.value)
    report.value = await api(`/api/v1/tenants/${tenantId.value}/diagnostics/agent-access?${params}`)
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function onTenantChange() {
  agentId.value = ''
  userId.value = ''
  await loadOptions()
  await runDiagnosis()
}

onMounted(async () => {
  await initTenants()
  await loadOptions()
  if (route.query.agentId) agentId.value = String(route.query.agentId)
  await runDiagnosis()
})
</script>

<style scoped>
.diag-filters { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
.summary-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.summary-card { border: 1px solid #e2e8f0; border-radius: 8px; padding: 14px; background: #fff; }
.tag-wrap { display: flex; flex-wrap: wrap; gap: 6px; }
.muted { color: var(--iam-text-muted); font-size: 12px; }
</style>
