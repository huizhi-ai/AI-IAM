<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'OAuth clients' : 'OAuth 客户端' }}</h2>
        <p class="page-subtitle">{{ lang === 'en' ? 'Manage OAuth2/OIDC clients, PKCE policy, redirect URI allowlist, and client scope caps' : '配置租户下的 OAuth2 / OIDC 接入客户端、PKCE 策略、回调地址白名单及允许申请的 Scope 上限' }}</p>
      </div>
      <el-button type="primary" @click="openCreate">{{ lang === 'en' ? 'Create Client' : '新建客户端' }}</el-button>
    </div>

    <el-table :data="visibleRows" v-loading="loading">
      <el-table-column label="Client ID" min-width="170">
        <template #default="{ row }">
          <span class="mono-code">{{ row.clientId }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" :label="tx('客户端名称', 'Name')" width="160" />
      <el-table-column :label="tx('归属应用', 'App')" width="120">
        <template #default="{ row }">
          <span v-if="row.appCode" class="mono-code">{{ row.appCode }}</span>
          <span v-else style="color: #94a3b8">—</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('客户端类型', 'Client type')" width="140">
        <template #default="{ row }">
          <span class="mono-code">{{ row.clientType }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('授权模式', 'Grant types')" min-width="210">
        <template #default="{ row }">
          <span class="mono-code">{{ row.grantTypes }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('强制 PKCE', 'PKCE')" width="95">
        <template #default="{ row }">
          <el-tag size="small" :type="row.requirePkce ? 'primary' : 'info'">{{ row.requirePkce ? tx('开启', 'On') : tx('否', 'Off') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="tx('状态', 'Status')" width="110">
        <template #default="{ row }">
          <span :class="['status-pill', row.enabled ? 'is-active' : 'is-disabled']">
            {{ row.enabled ? tx('已启用', 'Enabled') : tx('已停用', 'Disabled') }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('回调白名单', 'Redirect URIs')" min-width="220">
        <template #default="{ row }">
          <span v-if="(row.redirectUris || []).length" class="mono-code">{{ (row.redirectUris || []).join(', ') }}</span>
          <span v-else style="color: #94a3b8">—</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('操作', 'Actions')" width="100" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">{{ tx('编辑', 'Edit') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? tx('编辑 OAuth 客户端', 'Edit OAuth client') : tx('新建 OAuth 客户端', 'New OAuth client')" width="560px">
      <el-form label-position="top">
        <el-form-item :label="tx('归属应用', 'App')">
          <el-select v-model="form.appId" style="width:100%" :disabled="editing" clearable :placeholder="tx('可选归属业务产品', 'Optional app')">
            <el-option v-for="a in tenantApps" :key="a.id" :label="`${a.name || a.code} (${a.code})`" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="Client ID"><el-input v-model="form.clientId" :disabled="editing" :placeholder="tx('如 portal-web', 'e.g. portal-web')" /></el-form-item>
        <el-form-item label="Client Secret"><el-input v-model="form.clientSecret" type="password" show-password :placeholder="tx('编辑时留空则不修改原密钥', 'Leave blank when editing to keep the current secret')" /></el-form-item>
        <el-form-item :label="tx('显示名称', 'Display name')"><el-input v-model="form.name" :placeholder="tx('如 示例应用 Web 端', 'e.g. Closure web')" /></el-form-item>
        <el-form-item :label="tx('客户端类型', 'Client type')">
          <el-select v-model="form.clientType" style="width:100%">
            <el-option :label="tx('PUBLIC（纯前端 SPA / 移动端）', 'PUBLIC (browser or mobile app)')" value="PUBLIC" />
            <el-option :label="tx('CONFIDENTIAL（服务端机密客户端）', 'CONFIDENTIAL (server client)')" value="CONFIDENTIAL" />
          </el-select>
        </el-form-item>
        <el-form-item label="Grant Types"><el-input v-model="form.grantTypes" placeholder="authorization_code,refresh_token" /></el-form-item>
        <el-form-item :label="tx('强制 PKCE', 'Require PKCE')"><el-switch v-model="form.requirePkce" /></el-form-item>
        <el-form-item :label="tx('启用状态', 'Enabled')"><el-switch v-model="form.enabled" /></el-form-item>
        <el-form-item :label="tx('回调地址白名单', 'Redirect URIs')">
          <el-input v-model="redirectUrisText" type="textarea" :rows="2" :placeholder="tx('每行填写一个允许跳转的完整 URL', 'One full URL per line')" />
        </el-form-item>
        <el-form-item :label="tx('允许的 Scope', 'Allowed scopes')">
          <el-input v-model="scopeCodesText" :placeholder="tx('多个权限码以英文逗号分隔', 'Comma-separated permission codes')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ tx('取消', 'Cancel') }}</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ tx('保存配置', 'Save') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, getTenantId, setTenantId } from '../api'
import { lang, tx } from '../i18n'
import { filterByQuery } from '../omnisearch'
import { pageQuery } from '../pageQuery'

const tenants = ref([])
const tenantId = ref('')
const rows = ref([])
const loading = ref(false)
const tenantApps = ref([])

const dialogVisible = ref(false)
const editing = ref(false)
const saving = ref(false)
const editId = ref(null)
const form = ref({ appId: '', clientId: '', clientSecret: '', name: '', clientType: 'PUBLIC', grantTypes: 'authorization_code,refresh_token', requirePkce: true, enabled: true })
const redirectUrisText = ref('')
const scopeCodesText = ref('')
const visibleRows = computed(() => filterByQuery(rows.value, pageQuery.value, (row) => [row.clientId, row.name, row.appCode]))

async function load() {
  if (!tenantId.value) return
  setTenantId(tenantId.value)
  loading.value = true
  try {
    rows.value = await api(`/api/v1/tenants/${tenantId.value}/clients`)
    tenantApps.value = await api(`/api/v1/tenants/${tenantId.value}/apps`).catch(() => [])
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = false
  editId.value = null
  form.value = { appId: '', clientId: '', clientSecret: '', name: '', clientType: 'PUBLIC', grantTypes: 'authorization_code,refresh_token', requirePkce: true, enabled: true }
  redirectUrisText.value = ''
  scopeCodesText.value = ''
  dialogVisible.value = true
}

function openEdit(row) {
  editing.value = true
  editId.value = row.id
  form.value = {
    appId: row.appId, clientId: row.clientId, clientSecret: '',
    name: row.name, clientType: row.clientType, grantTypes: row.grantTypes,
    requirePkce: row.requirePkce, enabled: row.enabled
  }
  redirectUrisText.value = (row.redirectUris || []).join('\n')
  scopeCodesText.value = (row.scopeCodes || []).join(',')
  dialogVisible.value = true
}

async function save() {
  saving.value = true
  try {
    const body = {
      ...form.value,
      redirectUris: redirectUrisText.value.split('\n').map((s) => s.trim()).filter(Boolean),
      scopeCodes: scopeCodesText.value.split(',').map((s) => s.trim()).filter(Boolean)
    }
    if (!body.clientSecret) delete body.clientSecret
    if (editing.value) {
      await api(`/api/v1/tenants/${tenantId.value}/clients/${editId.value}`, { method: 'PUT', body: JSON.stringify(body) })
      ElMessage.success(tx('客户端配置已更新', 'Client updated'))
    } else {
      await api(`/api/v1/tenants/${tenantId.value}/clients`, { method: 'POST', body: JSON.stringify(body) })
      ElMessage.success(tx('客户端已创建', 'Client created'))
    }
    dialogVisible.value = false
    load()
  } catch {
    /* api 弹出 */
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  tenants.value = await api('/api/v1/tenants')
  tenantId.value = getTenantId() || tenants.value.find((t) => t.code === 'demo')?.id || tenants.value[0]?.id || ''
  await load()
})
</script>
