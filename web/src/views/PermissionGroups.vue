<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'Permission sets' : '权限套餐' }}</h2>
        <p class="scope-note">{{ lang === 'en' ? 'Platform-wide. This page does not follow the selected tenant.' : '全平台，不随当前租户变化' }}</p>
        <p class="page-subtitle">
          {{ lang === 'en'
            ? 'Bundle permissions into a set and attach the set to a role. Platform admins only.'
            : '把多个权限码打成套餐，挂到角色后一次性继承。仅平台管理员可维护。' }}
        </p>
      </div>
      <div class="header-actions">
        <el-button type="primary" data-test="perm-group-create" @click="openCreate">
          {{ lang === 'en' ? 'New permission set' : '新建权限套餐' }}
        </el-button>
      </div>
    </div>

    <div class="toolbar-card">
      <span class="result-count">{{ tx(`共 ${visibleRows.length} 个权限套餐`, `${visibleRows.length} permission sets`) }}</span>
    </div>

    <el-table v-loading="loading" :data="visibleRows">
      <el-table-column :label="tx('套餐编码', 'Code')" width="220">
        <template #default="{ row }">
          <span class="mono-code">{{ row.code }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" :label="tx('名称', 'Name')" min-width="160" />
      <el-table-column :label="tx('说明', 'Description')" min-width="180">
        <template #default="{ row }">
          <span class="muted">{{ row.description || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('包含权限', 'Permissions')" min-width="280">
        <template #default="{ row }">
          <template v-if="(row.permissionCodes || []).length">
            <span v-for="c in row.permissionCodes" :key="c" class="mono-code chip">{{ c }}</span>
          </template>
          <span v-else class="muted">{{ tx('未包含权限', 'None') }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tx('操作', 'Actions')" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" data-test="perm-group-edit" @click="openEdit(row)">{{ tx('编辑', 'Edit') }}</el-button>
          <el-button link type="danger" data-test="perm-group-delete" @click="remove(row)">{{ tx('删除', 'Delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <PermissionGroupFormDialog
      v-model="formVisible"
      :group="editing"
      :permission-options="permissionOptions"
      @saved="onSaved"
    />
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import PermissionGroupFormDialog from '../components/permissions/PermissionGroupFormDialog.vue'
import { lang, tx } from '../i18n'
import { pageQuery as keyword } from '../pageQuery'
import { confirmThenRun } from '../utils/guardedAction'

const rows = ref([])
const permissionOptions = ref([])
const loading = ref(false)
const formVisible = ref(false)
const editing = ref(null)

const visibleRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return rows.value
  return rows.value.filter((r) =>
    (r.code || '').toLowerCase().includes(kw)
    || (r.name || '').toLowerCase().includes(kw)
    || (r.description || '').toLowerCase().includes(kw)
    || (r.permissionCodes || []).some((c) => String(c).toLowerCase().includes(kw)))
})

async function load() {
  loading.value = true
  try {
    const [groups, permissions] = await Promise.all([
      api('/api/v1/permission-groups'),
      api('/api/v1/permissions').catch(() => [])
    ])
    rows.value = groups || []
    permissionOptions.value = permissions || []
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
  formVisible.value = true
}

function openEdit(row) {
  editing.value = row
  formVisible.value = true
}

async function remove(row) {
  const codes = row.permissionCodes || []
  const permHint = codes.length
    ? tx(`组内 ${codes.length} 个权限码不会被删除，只是不再属于该套餐。`, `The ${codes.length} permissions stay. They are only removed from this set.`)
    : ''
  const deleted = await confirmThenRun({
    title: tx('删除权限套餐', 'Delete permission set'),
    message: tx(
      `确定删除权限套餐「${row.name}」(${row.code})？若已挂到角色，会先解绑再删除。${permHint}`,
      `Delete “${row.name}” (${row.code})? Roles that use it are unbound first. ${permHint}`
    ),
    confirmText: tx('删除', 'Delete'),
    failTitle: tx('无法删除权限套餐', 'Could not delete permission set'),
    run: () => api(`/api/v1/permission-groups/${row.id}`, { method: 'DELETE', silentError: true })
  })
  if (deleted) {
    ElMessage.success(tx('权限套餐已删除', 'Permission set deleted'))
    await load()
  }
}

async function onSaved() {
  await load()
}

onMounted(load)
</script>

<style scoped>
.muted { color: var(--iam-text-muted); font-size: 12.5px; }
.chip {
  display: inline-block;
  margin: 0 6px 4px 0;
  padding: 1px 6px;
  border-radius: 4px;
  background: #f1f3f4;
  border: 1px solid var(--iam-border);
  font-size: 11.5px;
}
.result-count { font-size: 12.5px; color: var(--iam-text-muted); margin-left: auto; }
</style>
