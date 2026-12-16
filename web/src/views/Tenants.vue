<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'Tenants' : '租户' }}</h2>
        <p class="scope-note">{{ lang === 'en' ? 'Platform-wide. This page does not follow the selected tenant.' : '全平台，不随当前租户变化' }}</p>
        <p class="page-subtitle">{{ lang === 'en' ? 'Manage top-level multi-tenant isolation boundaries (Realms)' : '管理平台顶层多租户隔离边界（Realm）；停用租户将立即阻断其下所有令牌与密钥鉴权' }}</p>
      </div>
      <el-button type="primary" @click="openCreate">{{ lang === 'en' ? 'Create Tenant' : '新建租户' }}</el-button>
    </div>

    <el-table :data="visibleRows" v-loading="loading">
      <el-table-column :label="tx('租户编码', 'Code')" width="180">
        <template #default="{ row }">
          <span class="mono-code">{{ row.code }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" :label="tx('租户名称', 'Name')" min-width="200" />
      <el-table-column :label="tx('状态', 'Status')" width="140">
        <template #default="{ row }">
          <span :class="['status-pill', row.status === 'ACTIVE' ? 'is-active' : 'is-disabled']">
            {{ row.status === 'ACTIVE' ? tx('正常启用', 'Active') : tx('已停用', 'Disabled') }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('租户 UUID', 'Tenant UUID')" min-width="310">
        <template #default="{ row }">
          <span class="mono-code">{{ row.id }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('操作', 'Actions')" width="180" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">{{ tx('编辑', 'Edit') }}</el-button>
          <el-button
            v-if="row.code !== 'platform'"
            link
            :type="row.status === 'ACTIVE' ? 'danger' : 'success'"
            @click="toggleStatus(row)"
          >
            {{ row.status === 'ACTIVE' ? tx('停用', 'Disable') : tx('启用', 'Enable') }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? tx('编辑租户', 'Edit tenant') : tx('新建租户', 'Create tenant')" width="440px">
      <el-form label-position="top">
        <el-form-item :label="tx('租户编码', 'Code')">
          <el-input v-model="form.code" :disabled="editing" :placeholder="tx('如 demo（创建后不可修改）', 'e.g. demo (cannot be changed later)')" />
        </el-form-item>
        <el-form-item :label="tx('租户显示名称', 'Display name')">
          <el-input v-model="form.name" :placeholder="tx('如 Demo Company', 'e.g. Demo')" />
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
import { api, setTenantId } from '../api'
import { ElMessage, ElMessageBox } from 'element-plus'
import { lang, tx } from '../i18n'
import { filterByQuery } from '../omnisearch'
import { pageQuery } from '../pageQuery'

const rows = ref([])
const loading = ref(false)
const dialogVisible = ref(false)
const editing = ref(false)
const saving = ref(false)
const editId = ref(null)
const form = ref({ code: '', name: '' })
const visibleRows = computed(() => filterByQuery(rows.value, pageQuery.value, (row) => [row.code, row.name]))

async function load() {
  loading.value = true
  try {
    rows.value = await api('/api/v1/tenants')
    const demo = rows.value.find((t) => t.code === 'demo')
    if (demo) {
      setTenantId(demo.id)
    }
  }
  catch (e) {
    ElMessage.error(e.message)
  }
  finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = false
  editId.value = null
  form.value = { code: '', name: '' }
  dialogVisible.value = true
}

function openEdit(row) {
  editing.value = true
  editId.value = row.id
  form.value = { code: row.code, name: row.name }
  dialogVisible.value = true
}

async function save() {
  if (!form.value.code.trim() || !form.value.name.trim()) {
    ElMessage.warning(tx('请填写完整的租户编码和名称', 'Tenant code and name are required'))
    return
  }
  saving.value = true
  try {
    if (editing.value) {
      await api(`/api/v1/tenants/${editId.value}`, {
        method: 'PUT',
        body: JSON.stringify({ name: form.value.name.trim() })
      })
      ElMessage.success(tx('租户已更新', 'Tenant updated'))
    } else {
      await api('/api/v1/tenants', {
        method: 'POST',
        body: JSON.stringify({ code: form.value.code.trim(), name: form.value.name.trim() })
      })
      ElMessage.success(tx('租户已创建', 'Tenant created'))
    }
    dialogVisible.value = false
    await load()
  } catch {
    /* api 弹出 */
  } finally {
    saving.value = false
  }
}

async function toggleStatus(row) {
  const next = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  const disabling = next === 'DISABLED'
  try {
    await ElMessageBox.confirm(
      tx(`确认${disabling ? '停用' : '启用'}租户「${row.name} (${row.code})」？`, `${disabling ? 'Disable' : 'Enable'} tenant “${row.name} (${row.code})”?`),
      tx('状态变更确认', 'Change status'),
      { type: 'warning', confirmButtonText: disabling ? tx('停用', 'Disable') : tx('启用', 'Enable'), cancelButtonText: tx('取消', 'Cancel') }
    )
  } catch {
    return
  }
  try {
    await api(`/api/v1/tenants/${row.id}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status: next })
    })
    ElMessage.success(disabling ? tx('已停用', 'Disabled') : tx('已启用', 'Enabled'))
    await load()
  } catch {
    /* api 弹出 */
  }
}

onMounted(load)
</script>
