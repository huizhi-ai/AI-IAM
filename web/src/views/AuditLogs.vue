<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'Audit logs' : '审计日志' }}</h2>
        <p class="scope-note">{{ lang === 'en' ? 'Platform-wide. Covers admin changes, security/key events, and MCP tool calls.' : '全平台审计中心：统一覆盖管理变更快照、安全认证与凭证事件、以及 MCP 工具调用流水' }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="activeLoading" @click="reloadActive">{{ tx('刷新日志', 'Refresh') }}</el-button>
      </div>
    </div>

    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <el-tab-pane :label="tx('管理变更', 'Admin changes')" name="admin">
        <div class="toolbar-card">
          <div class="toolbar-filters">
            <el-select v-model="targetTable" clearable filterable :placeholder="tx('全部对象', 'All objects')" style="width: 200px" @change="reloadAdmin">
              <el-option v-for="(label, key) in TABLE_LABELS" :key="key" :label="`${label} (${key})`" :value="key" />
            </el-select>
            <div class="action-filter" role="tablist">
              <button type="button" :class="{ on: action === '' }" @click="setAction('')">{{ tx('全部', 'All') }}</button>
              <button v-for="(m, key) in ACTION_META" :key="key" type="button" :class="{ on: action === key }" @click="setAction(key)">{{ m.label }}</button>
            </div>
          </div>
        </div>

        <el-table v-loading="loading" :data="rows" row-key="id" @row-dblclick="openDetail">
          <el-table-column :label="tx('操作时间', 'Time')" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column :label="tx('操作人', 'Actor')" min-width="170">
            <template #default="{ row }">
              <div>{{ row.username || tx('系统', 'System') }}</div>
              <div v-if="row.ip" class="muted mono-code">{{ row.ip }}</div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('动作', 'Action')" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="actionMeta(row.action).type">{{ actionMeta(row.action).label }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="tx('目标资源', 'Target')" min-width="220">
            <template #default="{ row }">
              <div>{{ tableLabel(row.targetTable) }}</div>
              <div class="muted mono-code">{{ row.targetTable }} · {{ shortId(row.targetTableId) }}</div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('变更快照摘要', 'Summary')" min-width="320">
            <template #default="{ row }"><span class="summary">{{ summarize(row) }}</span></template>
          </el-table-column>
          <el-table-column :label="tx('详细快照', 'Detail')" width="90" fixed="right">
            <template #default="{ row }">
              <el-button type="primary" link @click="openDetail(row)">{{ tx('明细', 'Open') }}</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-pagination
          v-if="total !== null"
          class="pager"
          background
          layout="total, prev, pager, next, sizes"
          :total="total"
          :page-size="limit"
          :current-page="offset / limit + 1"
          :page-sizes="[50, 100, 200]"
          data-test="audit-pager"
          @current-change="(p) => { offset = (p - 1) * limit; loadAdmin() }"
          @size-change="(s) => { limit = s; reloadAdmin() }"
        />
      </el-tab-pane>

      <el-tab-pane :label="tx('安全与凭证事件', 'Security & key events')" name="security">
        <div class="toolbar-card">
          <div class="toolbar-filters">
            <el-select v-model="secEventType" clearable filterable :placeholder="tx('全部事件类型', 'All event types')" style="width: 240px" @change="reloadSecurity">
              <el-option v-for="t in SECURITY_EVENT_TYPES" :key="t" :label="t" :value="t" />
            </el-select>
            <el-select v-model="secSuccess" clearable :placeholder="tx('全部结果', 'All outcomes')" style="width: 140px" @change="reloadSecurity">
              <el-option :label="tx('成功', 'Success')" :value="true" />
              <el-option :label="tx('失败/拦截', 'Failure')" :value="false" />
            </el-select>
          </div>
        </div>

        <el-table v-loading="secLoading" :data="secRows">
          <el-table-column :label="tx('时间', 'Time')" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column prop="eventType" :label="tx('事件类型', 'Event')" width="210">
            <template #default="{ row }"><span class="mono-code">{{ row.eventType }}</span></template>
          </el-table-column>
          <el-table-column :label="tx('结果', 'Status')" width="95">
            <template #default="{ row }">
              <el-tag size="small" :type="row.success ? 'success' : 'danger'">{{ row.success ? tx('成功', 'OK') : tx('失败', 'FAIL') }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="tx('主体 / 租户', 'Actor / Tenant')" min-width="200">
            <template #default="{ row }">
              <div>{{ row.actorDisplayName || row.actorUsername || shortId(row.actorUserId) }}</div>
              <div class="muted mono-code">{{ row.tenantCode || shortId(row.tenantId) }} · {{ row.ipAddress || '—' }}</div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('明细', 'Detail')" min-width="280">
            <template #default="{ row }"><span class="summary">{{ row.detail || '—' }}</span></template>
          </el-table-column>
        </el-table>

        <el-pagination
          v-if="secTotal !== null"
          class="pager"
          background
          layout="total, prev, pager, next, sizes"
          :total="secTotal"
          :page-size="secLimit"
          :current-page="secOffset / secLimit + 1"
          :page-sizes="[50, 100, 200]"
          @current-change="(p) => { secOffset = (p - 1) * secLimit; loadSecurity() }"
          @size-change="(s) => { secLimit = s; reloadSecurity() }"
        />
      </el-tab-pane>

      <el-tab-pane :label="tx('MCP 工具调用', 'MCP tool calls')" name="mcp">
        <el-alert
          v-if="mcpConfigured === false"
          type="info"
          :closable="false"
          show-icon
          style="margin-bottom: 12px"
        >
          {{ tx('未配置 IAM_MCP_GATEWAY_BASE_URL，当前仅展示未接入提示；配置后即可在此实时查看 MCP 工具调用审计与关联 Key。', 'IAM_MCP_GATEWAY_BASE_URL is not configured yet.') }}
        </el-alert>
        <el-alert
          v-else-if="mcpError"
          type="warning"
          :title="mcpError"
          :closable="false"
          show-icon
          style="margin-bottom: 12px"
        />

        <div class="toolbar-card">
          <div class="toolbar-filters">
            <el-input v-model="mcpTenantId" clearable :placeholder="tx('租户 ID（可选）', 'Tenant ID (optional)')" style="width: 240px" @change="reloadMcp" />
            <el-input v-model="mcpToolName" clearable :placeholder="tx('工具名，如 demo.ping', 'Tool name')" style="width: 220px" @change="reloadMcp" />
            <el-input v-model="mcpJti" clearable :placeholder="tx('Key ID / jti', 'Key ID / jti')" style="width: 260px" @change="reloadMcp" />
            <el-select v-model="mcpSuccess" clearable :placeholder="tx('全部结果', 'All outcomes')" style="width: 140px" @change="reloadMcp">
              <el-option :label="tx('成功', 'Success')" :value="true" />
              <el-option :label="tx('失败', 'Failure')" :value="false" />
            </el-select>
          </div>
        </div>

        <el-table v-loading="mcpLoading" :data="mcpRows">
          <el-table-column :label="tx('调用时间', 'Time')" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column prop="toolName" :label="tx('MCP 工具', 'Tool')" min-width="190">
            <template #default="{ row }"><span class="mono-code">{{ row.toolName }}</span></template>
          </el-table-column>
          <el-table-column :label="tx('Agent / 凭证 jti', 'Agent / jti')" min-width="190">
            <template #default="{ row }">
              <div>{{ row.agentCode || row.delegationMode || '—' }}</div>
              <div class="muted mono-code">{{ shortId(row.jti) }}</div>
            </template>
          </el-table-column>
          <el-table-column :label="tx('结果', 'Status')" width="95">
            <template #default="{ row }">
              <el-tag size="small" :type="row.success ? 'success' : 'danger'">{{ row.success ? tx('成功', 'OK') : tx('失败', 'FAIL') }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="tx('参数与错误', 'Args / Error')" min-width="320">
            <template #default="{ row }">
              <div class="summary">{{ row.argumentsJson || '{}' }}</div>
              <div v-if="row.errorMessage" class="err-text">{{ row.errorMessage }}</div>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <AuditDiffDrawer v-model="detailVisible" :log="current" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api, apiPage } from '../api'
import AuditDiffDrawer from '../components/audit/AuditDiffDrawer.vue'
import { lang, tx } from '../i18n'
import { pageQuery } from '../pageQuery'
import { ACTION_META, TABLE_LABELS, actionMeta, summarize, tableLabel } from '../utils/auditDiff'
import { formatDateTime } from '../utils/format'

const SECURITY_EVENT_TYPES = [
  'LOGIN_SUCCESS', 'LOGIN_FAILURE', 'SSO_SUCCESS', 'SSO_FAILURE', 'SSO_IDENTITY_LINKED',
  'TOKEN_ISSUED', 'TOKEN_REVOKED', 'TOKEN_EXCHANGED', 'TOKEN_REUSE_DETECTED',
  'AGENT_CREATED', 'AGENT_UPDATED', 'AGENT_STATUS_CHANGED', 'AGENT_DELETED',
  'AGENT_KEY_CREATED', 'AGENT_KEY_REVOKED', 'PASSWORD_RESET', 'USER_HARD_DELETED'
]

const route = useRoute()
const activeTab = ref('admin')

// Tab 1: Admin audit logs
const rows = ref([])
const loading = ref(false)
const username = ref('')
const targetTable = ref('')
const action = ref('')
const limit = ref(50)
const offset = ref(0)
const total = ref(null)
const detailVisible = ref(false)
const current = ref(null)

// Tab 2: Security events
const secRows = ref([])
const secLoading = ref(false)
const secEventType = ref('')
const secSuccess = ref('')
const secLimit = ref(50)
const secOffset = ref(0)
const secTotal = ref(null)

// Tab 3: MCP tool calls
const mcpRows = ref([])
const mcpLoading = ref(false)
const mcpConfigured = ref(null)
const mcpError = ref('')
const mcpToolName = ref('')
const mcpJti = ref('')
const mcpTenantId = ref('')
const mcpSuccess = ref('')

const activeLoading = computed(() =>
  activeTab.value === 'admin' ? loading.value : activeTab.value === 'security' ? secLoading.value : mcpLoading.value
)

function shortId(id) {
  if (!id) return '—'
  const s = String(id)
  return s.length > 13 ? `${s.slice(0, 8)}…` : s
}

function openDetail(row) {
  current.value = row
  detailVisible.value = true
}

async function loadAdmin() {
  loading.value = true
  try {
    const params = new URLSearchParams({ limit: limit.value, offset: offset.value })
    if (username.value) params.set('username', username.value.trim())
    if (targetTable.value) params.set('targetTable', targetTable.value)
    if (action.value) params.set('action', action.value)
    const page = await apiPage(`/api/v1/admin-audit-logs?${params}`)
    rows.value = page.items
    total.value = page.total
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function loadSecurity() {
  secLoading.value = true
  try {
    const params = new URLSearchParams({ limit: secLimit.value, offset: secOffset.value })
    if (secEventType.value) params.set('eventType', secEventType.value)
    if (secSuccess.value !== '' && secSuccess.value !== null && secSuccess.value !== undefined) {
      params.set('success', String(secSuccess.value))
    }
    const page = await apiPage(`/api/v1/audit-events?${params}`)
    secRows.value = page.items
    secTotal.value = page.total
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    secLoading.value = false
  }
}

async function loadMcp() {
  mcpLoading.value = true
  mcpError.value = ''
  try {
    const params = new URLSearchParams({ limit: '50', offset: '0' })
    if (mcpTenantId.value) params.set('tenantId', mcpTenantId.value.trim())
    if (mcpToolName.value) params.set('toolName', mcpToolName.value.trim())
    if (mcpJti.value) params.set('jti', mcpJti.value.trim())
    if (mcpSuccess.value !== '' && mcpSuccess.value !== null && mcpSuccess.value !== undefined) {
      params.set('success', String(mcpSuccess.value))
    }
    const res = await api(`/api/v1/mcp-audit/tool-calls?${params}`)
    mcpConfigured.value = res?.configured !== false
    mcpError.value = res?.error || ''
    mcpRows.value = res?.items || []
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    mcpLoading.value = false
  }
}

function setAction(value) {
  if (action.value === value) return
  action.value = value
  reloadAdmin()
}

function reloadAdmin() { offset.value = 0; loadAdmin() }
function reloadSecurity() { secOffset.value = 0; loadSecurity() }
function reloadMcp() { loadMcp() }

function reloadActive() {
  if (activeTab.value === 'admin') loadAdmin()
  else if (activeTab.value === 'security') loadSecurity()
  else loadMcp()
}

function onTabChange(name) {
  if (name === 'security' && !secRows.value.length) loadSecurity()
  if (name === 'mcp' && mcpConfigured.value === null) loadMcp()
}

onMounted(() => {
  if (route.query.jti) mcpJti.value = String(route.query.jti)
  if (route.query.tenantId) mcpTenantId.value = String(route.query.tenantId)
  if (route.query.tab === 'security' || route.query.tab === 'mcp') {
    activeTab.value = String(route.query.tab)
    onTabChange(activeTab.value)
  }
  loadAdmin()
})

watch(pageQuery, (value) => {
  username.value = value
  if (activeTab.value === 'admin') reloadAdmin()
})
</script>

<style scoped>
.header-actions { display: flex; gap: 8px; }
.toolbar-filters { display: flex; align-items: center; justify-content: flex-start; gap: 12px; flex-wrap: wrap; min-width: 0; }
.action-filter {
  display: inline-flex; align-items: center; height: 32px; padding: 2px;
  border: 1px solid #dadce0; border-radius: 8px; background: #f8f9fa;
}
.action-filter button {
  height: 26px; margin: 0; padding: 0 12px; border: 0; border-radius: 6px; background: transparent;
  color: #5f6368; font: inherit; font-size: 13px; cursor: pointer;
}
.action-filter button.on { background: #e8f0fe; color: #174ea6; font-weight: 500; }
.muted { color: var(--iam-text-muted); font-size: 12px; }
.summary { font-family: var(--iam-font-mono); font-size: 12px; color: var(--iam-text-secondary); word-break: break-all; }
.err-text { color: #dc2626; font-size: 12px; margin-top: 2px; }
.pager { display: flex; justify-content: flex-end; align-items: center; gap: 8px; }
</style>
