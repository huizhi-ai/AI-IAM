<template>
  <el-drawer :model-value="modelValue" size="640px" :title="title" @update:model-value="$emit('update:modelValue', $event)">
    <div v-loading="loading">
      <template v-if="detail">
        <div class="summary">
          <span :class="['kind', detail.kind?.toLowerCase()]">{{ detail.kind }}</span>
          <span class="mono-code">{{ detail.code }}</span>
          <p>{{ detail.description || tx('暂无说明', 'No description') }}</p>
        </div>

        <h4>{{ tx('所在权限套餐', 'Permission sets') }} <span class="muted">{{ detail.groups.length }}</span></h4>
        <div class="chips">
          <span v-for="g in detail.groups" :key="g.id" class="chip">{{ g.name }} <span class="mono-code">{{ g.code }}</span></span>
          <span v-if="!detail.groups.length" class="muted">{{ tx('未被任何权限套餐包含', 'Not in any permission set') }}</span>
        </div>

        <h4>{{ tx('授予该权限的角色', 'Roles that grant this') }} <span class="muted">{{ detail.roles.length }}</span></h4>
        <el-table :data="detail.roles" size="small" :empty-text="tx('没有角色持有', 'No roles')">
          <el-table-column :label="tx('角色', 'Role')" min-width="180">
            <template #default="{ row }">{{ row.name }} <span class="mono-code">{{ row.code }}</span></template>
          </el-table-column>
          <el-table-column prop="tenantCode" :label="tx('租户', 'Tenant')" width="110" />
          <el-table-column prop="appCode" :label="tx('应用', 'App')" width="100" />
          <el-table-column :label="tx('来源', 'Source')" width="120">
            <template #default="{ row }">{{ sourceLabel(row.source) }}</template>
          </el-table-column>
        </el-table>

        <h4>{{ tx('实际拥有的用户', 'Users who have it') }} <span class="muted">{{ detail.users.length }}</span></h4>
        <el-table :data="detail.users" size="small" :empty-text="tx('没有用户拥有', 'No users')">
          <el-table-column :label="tx('用户', 'User')" min-width="160">
            <template #default="{ row }">{{ row.displayName || row.username }}<div class="mono-code">{{ row.email }}</div></template>
          </el-table-column>
          <el-table-column prop="tenantCode" :label="tx('租户', 'Tenant')" width="100" />
          <el-table-column :label="tx('通过角色', 'Via roles')" min-width="140">
            <template #default="{ row }">{{ (row.viaRoleCodes || []).join(tx('、', ', ')) || '—' }}</template>
          </el-table-column>
          <el-table-column :label="tx('直接授权', 'Direct')" width="90">
            <template #default="{ row }">{{ row.directGrant ? tx('是', 'Yes') : tx('否', 'No') }}</template>
          </el-table-column>
        </el-table>
      </template>
    </div>
  </el-drawer>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { api } from '../../api'
import { tx } from '../../i18n'

function sourceLabel(source) {
  const map = {
    DIRECT: tx('直接绑定', 'Direct'),
    GROUP: tx('权限套餐', 'Permission set'),
    INHERITED: tx('角色继承', 'Inherited')
  }
  return map[source] || source || '—'
}

const props = defineProps({
  modelValue: Boolean,
  permissionId: { type: String, default: '' }
})
defineEmits(['update:modelValue'])

const detail = ref(null)
const loading = ref(false)
const title = computed(() => (detail.value
  ? tx(`权限码引用 · ${detail.value.name}`, `Permission usage · ${detail.value.name}`)
  : tx('权限码引用', 'Permission usage')))

watch(() => [props.modelValue, props.permissionId], async ([open, id]) => {
  if (!open || !id) return
  loading.value = true
  detail.value = null
  try {
    detail.value = await api(`/api/v1/permissions/${id}`)
  }
  catch {
    // 只读请求失败时保持空白
  }
  finally {
    loading.value = false
  }
}, { immediate: true })
</script>

<style scoped>
.summary { background: var(--iam-bg-subtle); border-radius: 8px; padding: 12px 14px; display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.summary p { width: 100%; margin: 4px 0 0; color: var(--iam-text-secondary); font-size: 13px; }
h4 { margin: 18px 0 8px; font-size: 13.5px; }
.muted { color: var(--iam-text-muted); font-size: 12px; font-weight: 400; }
.chips { display: flex; flex-wrap: wrap; gap: 6px; }
.chip { font-size: 12px; background: #fff; border: 1px solid var(--iam-border-light); border-radius: 4px; padding: 2px 8px; }
.kind { font-size: 11px; border-radius: 4px; padding: 0 6px; background: var(--iam-bg-subtle); }
.kind.menu { background: #e8f0fe; color: #1a73e8; }
.kind.button { background: #fce8e6; color: #c5221f; }
.kind.api { background: #f1f3f4; color: #3c4043; }
.kind.scope { background: #e6f4ea; color: #137333; }
</style>
