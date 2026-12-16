<template>
  <el-drawer
    :model-value="modelValue"
    :title="permission ? tx(`绑定接口 · ${permission.code}`, `Bind APIs · ${permission.code}`) : tx('绑定接口', 'Bind APIs')"
    size="480px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <p class="hint">
      {{ tx('持有该菜单或按钮的用户，鉴权时会自动带上这里绑定的 API。角色和权限套餐只需勾菜单和按钮。', 'Users who hold this menu or button also get the APIs bound here. Roles and permission sets only grant the UI items.') }}
    </p>
    <el-select
      v-model="selected"
      multiple
      filterable
      clearable
      collapse-tags
      collapse-tags-tooltip
      :max-collapse-tags="6"
      :placeholder="tx('选择 API 权限码', 'Choose API permissions')"
      style="width: 100%"
      data-test="perm-api-bindings"
    >
      <el-option
        v-for="p in apiOptions"
        :key="p.code"
        :label="`${p.code} · ${p.name}`"
        :value="p.code"
        :disabled="p.code === 'ai.workflow.invoke'"
      />
    </el-select>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">{{ tx('取消', 'Cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="perm-api-bindings-save" @click="submit">{{ tx('保存绑定', 'Save bindings') }}</el-button>
    </template>
  </el-drawer>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../../api'
import { tx } from '../../i18n'

const props = defineProps({
  modelValue: Boolean,
  permission: { type: Object, default: null },
  allPermissions: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'saved'])

const selected = ref([])
const saving = ref(false)
const apiOptions = computed(() => props.allPermissions.filter((p) => p.kind === 'API'))

watch(() => props.modelValue, (open) => {
  if (!open) return
  selected.value = [...(props.permission?.apiBindingCodes || [])]
})

async function submit() {
  if (!props.permission?.id) return
  saving.value = true
  try {
    const saved = await api(`/api/v1/permissions/${props.permission.id}/api-bindings`, {
      method: 'PUT',
      body: JSON.stringify({ apiPermissionCodes: selected.value })
    })
    ElMessage.success(tx('接口绑定已保存', 'API bindings saved'))
    emit('update:modelValue', false)
    emit('saved', saved)
  }
  catch {
    // api 已提示
  }
  finally {
    saving.value = false
  }
}
</script>

<style scoped>
.hint { font-size: 12.5px; color: var(--iam-text-muted); line-height: 1.5; margin: 0 0 14px; }
</style>
