<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'API keys' : 'API 密钥' }}</h2>
        <p class="page-subtitle">{{ lang === 'en' ? 'Issue keys (sk_live_...) bound to an Agent and/or acting employee; scopes are validated dynamically' : '为智能体（Agent）或后台脚本签发凭证（sk_live_...）；权限 Scope 依据租户与应用开通动态校验' }}</p>
      </div>
      <div class="header-actions">
        <el-select v-model="tenantId" style="width: 200px" @change="load">
          <el-option v-for="t in tenants" :key="t.id" :label="`${t.name || t.code} (${t.code})`" :value="t.id" />
        </el-select>
        <el-button type="primary" @click="openCreate">{{ lang === 'en' ? 'Issue New Key' : '签发新密钥' }}</el-button>
      </div>
    </div>

    <el-table :data="visibleRows" v-loading="loading">
      <el-table-column prop="name" :label="tx('密钥用途名称', 'Name')" min-width="150" />
      <el-table-column :label="tx('关联智能体', 'Agent')" min-width="150">
        <template #default="{ row }">
          <template v-if="row.agentName">
            <div>{{ row.agentName }}</div>
            <div class="mono-code muted">{{ row.agentCode }} · {{ row.delegationMode }}</div>
          </template>
          <span v-else class="muted">{{ tx('独立脚本密钥', 'Standalone key') }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('代办员工', 'Acting user')" min-width="130">
        <template #default="{ row }">
          <span>{{ row.userDisplayName || (row.userId ? row.userId.slice(0, 8) + '…' : tx('未绑定', 'None')) }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('密钥前缀', 'Prefix')" width="160">
        <template #default="{ row }">
          <span class="mono-code">{{ row.keyPrefix }}...</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('目标网关', 'Audience')" width="95">
        <template #default="{ row }">
          <span class="mono-code">{{ row.audience }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('授权 Scopes', 'Scopes')" min-width="220">
        <template #default="{ row }">
          <div style="display: flex; flex-wrap: wrap; gap: 6px;">
            <span v-for="s in (row.scopes || [])" :key="s" class="mono-code">{{ s }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column :label="tx('状态', 'Status')" width="95">
        <template #default="{ row }">
          <span :class="['status-pill', row.enabled ? 'is-active' : 'is-disabled']">
            {{ row.enabled ? tx('有效', 'Active') : tx('已吊销', 'Revoked') }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('到期时间', 'Expires')" width="155">
        <template #default="{ row }">{{ fmt(row.expiresAt) || tx('永久有效', 'Never') }}</template>
      </el-table-column>
      <el-table-column :label="tx('最近调用', 'Last used')" width="155">
        <template #default="{ row }">{{ fmt(row.lastUsedAt) || tx('尚未使用', 'Never') }}</template>
      </el-table-column>
      <el-table-column :label="tx('操作', 'Actions')" width="150" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.audience === 'mcp'" link type="primary" @click="viewMcpAudit(row)">{{ tx('审计', 'Audit') }}</el-button>
          <el-button v-if="row.enabled" link type="danger" @click="revoke(row)">{{ tx('吊销', 'Revoke') }}</el-button>
          <span v-else-if="row.audience !== 'mcp'" class="muted">—</span>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="tx('签发 API 密钥', 'Issue API key')" width="580px">
      <el-form label-position="top">
        <el-form-item :label="tx('关联 AI 智能体（推荐）', 'Agent (recommended)')">
          <el-select v-model="form.agentId" filterable clearable style="width:100%" :placeholder="tx('可选；关联后自动继承代办人并受权限上限约束', 'Optional; inherits acting user and scope caps')" @change="onAgentChange">
            <el-option v-for="a in activeAgents" :key="a.id" :label="`${a.name} (${a.code})`" :value="a.id" />
          </el-select>
        </el-form-item>
        <div class="two-col">
          <el-form-item :label="tx('密钥名称', 'Name')">
            <el-input v-model="form.name" :placeholder="tx('如 demo-agent', 'e.g. demo-agent')" />
          </el-form-item>
          <el-form-item :label="tx('目标网关', 'Audience')">
            <el-select v-model="form.audience" style="width:100%" @change="refreshScopeCatalog">
              <el-option :label="tx('ai（模型对话 / 工作流网关）', 'ai (model & workflow)')" value="ai" />
              <el-option :label="tx('mcp（MCP 业务工具网关）', 'mcp (MCP tool gateway)')" value="mcp" />
            </el-select>
          </el-form-item>
        </div>

        <el-form-item :label="tx('代办员工', 'Acting employee')">
          <el-select
            v-model="form.userId"
            filterable
            remote
            clearable
            :remote-method="searchUsers"
            :loading="userSearchLoading"
            style="width:100%"
            :placeholder="tx('选择当前租户的活跃员工', 'Select an active tenant member')"
            @change="refreshScopeCatalog"
          >
            <el-option v-for="u in users" :key="u.id" :label="userLabel(u)" :value="u.id" />
          </el-select>
        </el-form-item>

        <el-alert
          v-if="form.audience === 'mcp' && !effectiveActingUserId"
          type="warning"
          :closable="false"
          show-icon
          style="margin-bottom: 14px"
        >
          {{ tx('当前未绑定代办员工。需要员工外部 ID 的工具在不绑人时会返回 403。', 'No acting employee bound: mcp-gateway business tools require an externalId mapping and will return 403.') }}
        </el-alert>

        <el-form-item :label="tx('授权 Scopes（留空表示授予全部可用项）', 'Scopes (empty = all entitled)')">
          <div v-loading="catalogLoading" class="scope-box">
            <el-checkbox-group v-model="selectedScopes" class="scope-list">
              <el-checkbox
                v-for="item in scopeCatalog"
                :key="item.code"
                :value="item.code"
                :disabled="!item.entitled"
              >
                <span class="mono-code">{{ item.code }}</span>
                <el-tag size="small" :type="riskTagType(item.riskLevel)" style="margin-left: 6px">{{ item.riskLevel }}</el-tag>
                <span class="muted" style="margin-left: 6px">{{ item.description || item.name }}</span>
                <span v-if="!item.entitled && item.reason" class="reason-text"> — {{ item.reason }}</span>
              </el-checkbox>
            </el-checkbox-group>
          </div>
        </el-form-item>

        <el-form-item :label="tx('有效期', 'Expiration')">
          <div class="expiry-row">
            <el-radio-group v-model="expiryPreset" size="small">
              <el-radio-button value="90d">{{ tx('90 天 (推荐)', '90 days') }}</el-radio-button>
              <el-radio-button value="30d">{{ tx('30 天', '30 days') }}</el-radio-button>
              <el-radio-button value="180d">{{ tx('180 天', '180 days') }}</el-radio-button>
              <el-radio-button value="never">{{ tx('永久', 'Never') }}</el-radio-button>
              <el-radio-button value="custom">{{ tx('自定义', 'Custom') }}</el-radio-button>
            </el-radio-group>
            <el-date-picker
              v-if="expiryPreset === 'custom'"
              v-model="form.expiresAt"
              type="datetime"
              style="width: 100%; margin-top: 8px"
              :placeholder="tx('选择到期时间', 'Pick expiration time')"
            />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ tx('取消', 'Cancel') }}</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ tx('立即签发', 'Issue key') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="plainVisible" :title="tx('请妥善保存 API Key 明文', 'Save this API key now')" width="560px">
      <el-alert type="warning" :closable="false" show-icon>
        {{ tx('服务端仅存储 SHA-256 哈希，此明文密钥仅展示这一次，关闭窗口后将无法再次查看。', 'Only a SHA-256 hash is stored. This secret is shown once and cannot be viewed again.') }}
      </el-alert>
      <el-input :model-value="plainKey" readonly style="margin-top:14px">
        <template #append><el-button @click="copyPlain">{{ tx('复制密钥', 'Copy') }}</el-button></template>
      </el-input>
      <template #footer><el-button type="primary" @click="plainVisible = false">{{ tx('我已复制并妥善保存', 'I have saved it') }}</el-button></template>
    </el-dialog>

    <el-drawer v-model="auditVisible" :title="tx(`MCP 调用审计 · ${auditKeyName}`, `MCP audit · ${auditKeyName}`)" size="680px">
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px;">
        <span class="mono-code muted">jti: {{ auditKeyId }}</span>
        <div style="display:flex;gap:8px;">
          <el-button size="small" :loading="auditLoading" @click="reloadDrawerAudit">{{ tx('刷新', 'Refresh') }}</el-button>
          <el-button v-if="adminCaps.platformAdmin" size="small" type="primary" @click="openFullAuditCenter">{{ tx('审计中心查看更多', 'Open audit center') }}</el-button>
        </div>
      </div>
      <el-alert v-if="auditConfigured === false" type="info" :closable="false" show-icon style="margin-bottom:12px">
        {{ tx('未配置 IAM_MCP_GATEWAY_BASE_URL，暂无法拉取 MCP 工具调用明细。', 'IAM_MCP_GATEWAY_BASE_URL is not configured.') }}
      </el-alert>
      <el-alert v-else-if="auditError" type="warning" :title="auditError" :closable="false" show-icon style="margin-bottom:12px" />
      <el-table v-loading="auditLoading" :data="auditRows" size="small">
        <el-table-column :label="tx('时间', 'Time')" width="155">
          <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="toolName" :label="tx('工具', 'Tool')" min-width="160">
          <template #default="{ row }"><span class="mono-code">{{ row.toolName }}</span></template>
        </el-table-column>
        <el-table-column :label="tx('结果', 'Status')" width="80">
          <template #default="{ row }">
            <el-tag size="small" :type="row.success ? 'success' : 'danger'">{{ row.success ? 'OK' : 'FAIL' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="tx('参数与错误', 'Args / Error')" min-width="200">
          <template #default="{ row }">
            <div class="mono-code" style="word-break:break-all;font-size:11px;">{{ row.argumentsJson || '{}' }}</div>
            <div v-if="row.errorMessage" class="reason-text">{{ row.errorMessage }}</div>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { adminCaps } from '../authCaps'
import { useTenantScope } from '../composables/useTenantScope'
import { useTenantUserSearch } from '../composables/useTenantUserSearch'
import { lang, tx } from '../i18n'
import { filterByQuery } from '../omnisearch'
import { pageQuery } from '../pageQuery'

const route = useRoute()
const router = useRouter()
const { tenants, tenantId, initTenants, rememberTenant } = useTenantScope()

const rows = ref([])
const agents = ref([])
const { users, userSearchLoading, searchUsers } = useTenantUserSearch(tenantId)
const scopeCatalog = ref([])
const loading = ref(false)
const catalogLoading = ref(false)

const dialogVisible = ref(false)
const saving = ref(false)
const form = ref({ name: '', audience: 'mcp', agentId: '', userId: '', expiresAt: null })
const selectedScopes = ref([])
const expiryPreset = ref('90d')

const plainVisible = ref(false)
const plainKey = ref('')
const auditVisible = ref(false)
const auditLoading = ref(false)
const auditKeyId = ref('')
const auditKeyName = ref('')
const auditRows = ref([])
const auditConfigured = ref(null)
const auditError = ref('')

const activeAgents = computed(() => agents.value.filter((a) => a.status === 'ACTIVE'))
const effectiveActingUserId = computed(() => {
  if (form.value.userId) return form.value.userId
  const ag = activeAgents.value.find((a) => a.id === form.value.agentId)
  return ag?.actingUserId || ''
})
const visibleRows = computed(() => filterByQuery(rows.value, pageQuery.value, (row) => [
  row.name, row.agentName, row.agentCode, row.userDisplayName, row.keyPrefix, row.audience, ...(row.scopes || [])
]))

function fmt(v) { if (!v) return ''; return String(v).replace('T', ' ').replace(/\..*$/, '') }

function userLabel(u) {
  const main = u.displayName || u.username || u.email || u.id
  return u.email && main !== u.email ? `${main} (${u.email})` : main
}

function riskTagType(level) {
  if (level === 'PRIVILEGED') return 'danger'
  if (level === 'PROPOSE' || level === 'WRITE') return 'warning'
  return 'success'
}

async function load() {
  if (!tenantId.value) return
  rememberTenant()
  loading.value = true
  try {
    const [keyList, agentList] = await Promise.all([
      api(`/api/v1/tenants/${tenantId.value}/agent-keys`),
      api(`/api/v1/tenants/${tenantId.value}/agents`).catch(() => []),
      searchUsers('')
    ])
    rows.value = keyList || []
    agents.value = agentList || []
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function refreshScopeCatalog() {
  if (!tenantId.value) return
  catalogLoading.value = true
  try {
    const params = new URLSearchParams({ audience: form.value.audience })
    if (form.value.userId) params.set('userId', form.value.userId)
    if (form.value.agentId) params.set('agentId', form.value.agentId)
    scopeCatalog.value = await api(`/api/v1/tenants/${tenantId.value}/agent-keys/scope-catalog?${params}`)
    const entitledSet = new Set(scopeCatalog.value.filter((s) => s.entitled).map((s) => s.code))
    selectedScopes.value = selectedScopes.value.filter((s) => entitledSet.has(s))
  } catch {
    scopeCatalog.value = []
  } finally {
    catalogLoading.value = false
  }
}

function onAgentChange(agentId) {
  const ag = activeAgents.value.find((a) => a.id === agentId)
  if (ag) {
    if (!form.value.name) form.value.name = `${ag.code}-key`
    if (ag.actingUserId && !form.value.userId) form.value.userId = ag.actingUserId
    if ((ag.allowedAudiences || []).length && !ag.allowedAudiences.includes(form.value.audience)) {
      form.value.audience = ag.allowedAudiences[0]
    }
  }
  refreshScopeCatalog()
}

async function openCreate(presetAgentId = '') {
  const preset = typeof presetAgentId === 'string' ? presetAgentId : ''
  await searchUsers('')
  form.value = { name: '', audience: 'mcp', agentId: preset, userId: '', expiresAt: null }
  selectedScopes.value = []
  expiryPreset.value = '90d'
  if (preset) onAgentChange(preset)
  else refreshScopeCatalog()
  dialogVisible.value = true
}

function computeExpiresAt() {
  if (expiryPreset.value === 'never') return null
  if (expiryPreset.value === 'custom') return form.value.expiresAt || null
  const days = expiryPreset.value === '30d' ? 30 : expiryPreset.value === '180d' ? 180 : 90
  return new Date(Date.now() + days * 24 * 3600 * 1000).toISOString()
}

async function save() {
  if (!form.value.name) { ElMessage.warning(tx('请填写密钥名称', 'Name is required')); return }
  saving.value = true
  try {
    const body = {
      name: form.value.name,
      audience: form.value.audience,
      agentId: form.value.agentId || null,
      scopes: selectedScopes.value,
      userId: form.value.userId || null,
      expiresAt: computeExpiresAt()
    }
    const created = await api(`/api/v1/tenants/${tenantId.value}/agent-keys`, { method: 'POST', body: JSON.stringify(body) })
    dialogVisible.value = false
    if (created?.apiKey) {
      plainKey.value = created.apiKey
      plainVisible.value = true
    } else {
      ElMessage.success(tx('已创建', 'Created'))
    }
    load()
  } catch {
    /* api 弹出 */
  } finally {
    saving.value = false
  }
}

async function revoke(row) {
  try {
    await ElMessageBox.confirm(
      tx(`确认立即吊销密钥「${row.name}」？吊销后将拒绝认证（网关/MCP 本地验活缓存最多有约 10 秒延迟）。`, `Revoke “${row.name}” now? Callers will be rejected (gateway/MCP caches may take up to ~10s to expire).`),
      tx('吊销确认', 'Revoke key'),
      { type: 'warning', confirmButtonText: tx('吊销', 'Revoke'), cancelButtonText: tx('取消', 'Cancel') }
    )
  } catch { return }
  try {
    await api(`/api/v1/tenants/${tenantId.value}/agent-keys/${row.id}`, { method: 'DELETE' })
    ElMessage.success(tx('密钥已吊销', 'Key revoked'))
    load()
  } catch { /* api 弹出 */ }
}

async function reloadDrawerAudit() {
  if (!auditKeyId.value || !tenantId.value) return
  auditLoading.value = true
  auditError.value = ''
  try {
    const params = new URLSearchParams({
      tenantId: tenantId.value,
      jti: auditKeyId.value,
      limit: '50',
      offset: '0'
    })
    const res = await api(`/api/v1/mcp-audit/tool-calls?${params}`)
    auditConfigured.value = res?.configured !== false
    auditError.value = res?.error || ''
    auditRows.value = res?.items || []
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    auditLoading.value = false
  }
}

function viewMcpAudit(row) {
  auditKeyId.value = row.id
  auditKeyName.value = row.name
  auditRows.value = []
  auditConfigured.value = null
  auditError.value = ''
  auditVisible.value = true
  reloadDrawerAudit()
}

function openFullAuditCenter() {
  auditVisible.value = false
  router.push({ path: '/audit-logs', query: { tab: 'mcp', jti: auditKeyId.value, tenantId: tenantId.value } })
}

async function copyPlain() {
  try { await navigator.clipboard.writeText(plainKey.value); ElMessage.success(tx('已复制到剪贴板', 'Copied')) }
  catch { ElMessage.warning(tx('请手动选中复制', 'Select the key and copy it')) }
}

onMounted(async () => {
  await initTenants()
  await load()
  if (route.query.agentId) {
    openCreate(String(route.query.agentId))
  }
})
</script>

<style scoped>
.header-actions { display: flex; gap: 8px; align-items: center; }
.two-col { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.muted { color: var(--iam-text-muted); font-size: 12px; }
.scope-box { border: 1px solid #e2e8f0; border-radius: 8px; padding: 10px 12px; background: #f8fafc; width: 100%; }
.scope-list { display: flex; flex-direction: column; gap: 6px; }
.reason-text { color: #dc2626; font-size: 12px; }
.expiry-row { width: 100%; }
</style>
