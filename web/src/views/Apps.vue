<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'Apps' : '业务产品' }}</h2>
        <p class="page-subtitle">{{ lang === 'en' ? 'Tenant-scoped business products; users must be explicitly assigned to access an app' : '租户下注册的业务产品（如 Desk、Notes）；用户须显式开通应用后方可进入对应上下文。权限在「权限码」里绑定所属应用。' }}</p>
      </div>
      <el-button v-if="adminCaps.platformAdmin" type="primary" @click="openCreate">{{ lang === 'en' ? 'New app' : '新建产品' }}</el-button>
    </div>

    <el-table :data="visibleRows" v-loading="loading">
      <el-table-column :label="lang === 'en' ? 'Code' : '产品编码'" width="180">
        <template #default="{ row }">
          <span class="mono-code">{{ row.code }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" :label="lang === 'en' ? 'Name' : '产品名称'" min-width="180" />
      <el-table-column prop="description" :label="lang === 'en' ? 'Description' : '说明'" min-width="200" />
      <el-table-column :label="lang === 'en' ? 'Status' : '状态'" width="130">
        <template #default="{ row }">
          <span :class="['status-pill', row.enabled ? 'is-active' : 'is-disabled']">
            {{ row.enabled ? (lang === 'en' ? 'Enabled' : '已启用') : (lang === 'en' ? 'Disabled' : '已停用') }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="lang === 'en' ? 'Actions' : '操作'" width="160" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">{{ lang === 'en' ? 'Edit' : '编辑' }}</el-button>
          <el-button link :type="row.enabled ? 'danger' : 'success'" @click="toggleEnabled(row)">
            {{ row.enabled ? (lang === 'en' ? 'Disable' : '停用') : (lang === 'en' ? 'Enable' : '启用') }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? (lang === 'en' ? 'Edit app' : '编辑产品') : (lang === 'en' ? 'New app' : '新建产品')" width="460px">
      <el-form label-position="top">
        <el-form-item :label="lang === 'en' ? 'App code' : '产品编码'">
          <el-input v-model="form.code" :disabled="editing && !adminCaps.platformAdmin" :placeholder="lang === 'en' ? 'e.g. desk / notes' : '如 desk / notes'" />
        </el-form-item>
        <el-form-item :label="lang === 'en' ? 'App name' : '产品名称'">
          <el-input v-model="form.name" :placeholder="lang === 'en' ? 'e.g. AI Closure' : '如 示例应用'" />
        </el-form-item>
        <el-form-item :label="lang === 'en' ? 'Description' : '说明'">
          <el-input v-model="form.description" :placeholder="lang === 'en' ? 'Optional' : '可选说明'" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ lang === 'en' ? 'Cancel' : '取消' }}</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ editing ? (lang === 'en' ? 'Save' : '保存') : (lang === 'en' ? 'Create' : '创建') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, getTenantId, setTenantId } from '../api'
import { adminCaps } from '../authCaps'
import { lang } from '../i18n'
import { filterByQuery } from '../omnisearch'
import { pageQuery } from '../pageQuery'

const tenants = ref([])
const tenantId = ref('')
const rows = ref([])
const loading = ref(false)
const dialogVisible = ref(false)
const editing = ref(null)
const saving = ref(false)
const form = ref({ code: '', name: '', description: '' })
const visibleRows = computed(() => filterByQuery(rows.value, pageQuery.value, (row) => [row.code, row.name, row.description]))

async function load() {
  if (!tenantId.value) return
  setTenantId(tenantId.value)
  loading.value = true
  try {
    rows.value = await api(`/api/v1/tenants/${tenantId.value}/apps`)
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
  form.value = { code: '', name: '', description: '' }
  dialogVisible.value = true
}

function openEdit(row) {
  editing.value = row
  form.value = { code: row.code, name: row.name, description: row.description || '' }
  dialogVisible.value = true
}

async function save() {
  if (!form.value.code.trim() || !form.value.name.trim()) {
    ElMessage.warning(lang.value === 'en' ? 'App code and name are required' : '请填写产品编码和名称')
    return
  }
  const body = {
    code: form.value.code.trim(),
    name: form.value.name.trim(),
    description: form.value.description
  }
  saving.value = true
  try {
    if (editing.value) {
      await api(`/api/v1/tenants/${tenantId.value}/apps/${editing.value.id}`, {
        method: 'PUT',
        body: JSON.stringify(body)
      })
      ElMessage.success(lang.value === 'en' ? 'App saved' : '产品已保存')
    }
    else {
      await api(`/api/v1/tenants/${tenantId.value}/apps`, {
        method: 'POST',
        body: JSON.stringify(body)
      })
      ElMessage.success(lang.value === 'en' ? 'App created' : '产品已创建')
    }
    dialogVisible.value = false
    await load()
  } catch {
    /* api 弹出 */
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row) {
  const enabling = !row.enabled
  try {
    await ElMessageBox.confirm(
      enabling
        ? (lang.value === 'en' ? `Enable “${row.name}”?` : `重新启用产品「${row.name}」？`)
        : (lang.value === 'en'
          ? `Disable “${row.name}”? People lose access until it is enabled again. The app, its roles, and assignments stay.`
          : `停用产品「${row.name}」？停用后不能再进入，重新启用即可恢复。产品和已有的角色、开通记录都还在。`),
      enabling ? (lang.value === 'en' ? 'Enable app' : '启用产品') : (lang.value === 'en' ? 'Disable app' : '停用产品'),
      { type: 'warning', confirmButtonText: enabling ? (lang.value === 'en' ? 'Enable' : '启用') : (lang.value === 'en' ? 'Disable' : '停用'), cancelButtonText: lang.value === 'en' ? 'Cancel' : '取消' }
    )
  }
  catch {
    return
  }
  try {
    await api(`/api/v1/tenants/${tenantId.value}/apps/${row.id}`, {
      method: 'PUT',
      body: JSON.stringify({ enabled: enabling })
    })
    ElMessage.success(enabling ? (lang.value === 'en' ? 'Enabled' : '已启用') : (lang.value === 'en' ? 'Disabled' : '已停用'))
    await load()
  }
  catch {
    /* api 弹出 */
  }
}

onMounted(async () => {
  tenants.value = await api('/api/v1/tenants')
  tenantId.value = getTenantId() || tenants.value.find((t) => t.code === 'demo')?.id || tenants.value[0]?.id || ''
  await load()
})
</script>
