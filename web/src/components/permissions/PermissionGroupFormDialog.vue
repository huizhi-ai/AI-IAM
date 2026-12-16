<template>
  <el-dialog
    :model-value="modelValue"
    :title="isEdit ? tx(`编辑权限套餐 · ${group.code}`, `Edit permission set · ${group.code}`) : tx('新建权限套餐', 'New permission set')"
    width="560px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <el-form label-width="96px">
      <el-form-item :label="tx('套餐编码', 'Code')" :required="!isEdit">
        <el-input
          v-model="form.code"
          :disabled="isEdit"
          :placeholder="tx('如 desk.sales.basic', 'e.g. desk.sales.basic')"
          data-test="perm-group-code"
        />
        <div v-if="isEdit" class="hint">{{ tx('编码创建后不可修改。', 'The code cannot be changed.') }}</div>
      </el-form-item>
      <el-form-item :label="tx('名称', 'Name')" required>
        <el-input v-model="form.name" maxlength="256" :placeholder="tx('如 基础权限包', 'e.g. Basic set')" data-test="perm-group-name" />
      </el-form-item>
      <el-form-item :label="tx('说明', 'Description')">
        <el-input v-model="form.description" type="textarea" :rows="2" maxlength="512" data-test="perm-group-desc" />
      </el-form-item>
      <el-form-item :label="tx('权限码', 'Permissions')">
        <el-select
          v-model="form.permissionCodes"
          multiple
          filterable
          clearable
          collapse-tags
          collapse-tags-tooltip
          :max-collapse-tags="4"
          :placeholder="tx('选择要打进套餐的权限码', 'Choose permissions for this set')"
          style="width: 100%"
          data-test="perm-group-codes"
        >
          <el-option
            v-for="p in menuButtonOptions"
            :key="p.code"
            :label="`${p.code} · ${p.name}`"
            :value="p.code"
          />
        </el-select>
        <div class="hint">{{ tx('套餐收录菜单、按钮与非特权 SCOPE。接口请到「权限码」绑定到对应菜单或按钮，鉴权时自动展开。', 'Sets include menus, buttons, and non-privileged SCOPEs. Bind APIs on the permission.') }}</div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">{{ tx('取消', 'Cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="perm-group-save" @click="submit">{{ tx('保存', 'Save') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../../api'
import { tx } from '../../i18n'

const props = defineProps({
  modelValue: Boolean,
  group: { type: Object, default: null },
  permissionOptions: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'saved'])

const form = ref({ code: '', name: '', description: '', permissionCodes: [] })
const saving = ref(false)
const isEdit = computed(() => !!props.group)
const menuButtonOptions = computed(() =>
  (props.permissionOptions || []).filter((p) =>
    p.kind === 'MENU' || p.kind === 'BUTTON' || (p.kind === 'SCOPE' && !p.privilegedMachineOnly)))

watch(() => props.modelValue, (open) => {
  if (!open) return
  const g = props.group
  const allowed = new Set(menuButtonOptions.value.map((p) => p.code))
  form.value = g
    ? {
        code: g.code,
        name: g.name || '',
        description: g.description || '',
        permissionCodes: (g.permissionCodes || []).filter((c) => allowed.has(c))
      }
    : { code: '', name: '', description: '', permissionCodes: [] }
})

async function submit() {
  const code = form.value.code?.trim()
  const name = form.value.name?.trim()
  if (!name || (!isEdit.value && !code)) {
    ElMessage.warning(isEdit.value ? tx('名称必填', 'Name is required') : tx('编码和名称必填', 'Code and name are required'))
    return
  }
  saving.value = true
  try {
    const body = {
      name,
      description: form.value.description || '',
      permissionCodes: form.value.permissionCodes || []
    }
    const saved = isEdit.value
      ? await api(`/api/v1/permission-groups/${props.group.id}`, {
          method: 'PUT',
          body: JSON.stringify(body)
        })
      : await api('/api/v1/permission-groups', {
          method: 'POST',
          body: JSON.stringify({ ...body, code })
        })
    ElMessage.success(isEdit.value ? tx('权限套餐已保存', 'Permission set saved') : tx('权限套餐已创建', 'Permission set created'))
    emit('update:modelValue', false)
    emit('saved', saved)
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    saving.value = false
  }
}
</script>

<style scoped>
.hint { font-size: 12px; color: var(--iam-text-muted); line-height: 1.5; margin-top: 4px; }
</style>
