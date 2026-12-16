<template>
  <el-dialog
    :model-value="modelValue"
    :title="isEdit ? tx(`编辑权限码 · ${permission.code}`, `Edit permission · ${permission.code}`) : tx('新增权限码', 'New permission')"
    width="560px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <el-form label-width="96px">
      <el-form-item :label="tx('所属应用', 'App')">
        <el-select
          v-model="form.appCode"
          filterable
          clearable
          :placeholder="tx('不选 = 平台/全局（如 openid）', 'Empty = platform-wide (e.g. openid)')"
          style="width: 100%"
          data-test="perm-app"
        >
          <el-option
            v-for="a in appOptions"
            :key="a.code"
            :label="`${a.name}（${a.code}）`"
            :value="a.code"
          />
        </el-select>
        <div class="hint">{{ tx('业务菜单、按钮、接口请选择应用。归属按应用编码绑定。', 'Pick an app for menus, buttons, and APIs. Ownership follows the app code.') }}</div>
      </el-form-item>
      <el-form-item :label="tx('编码', 'Code')" :required="!isEdit">
        <el-input v-model="form.code" :disabled="isEdit" :placeholder="codePlaceholder" data-test="perm-code" />
        <div v-if="isEdit" class="hint">{{ tx('编码创建后不可修改。需要换编码请新建一个，再把角色和权限套餐改绑过去。', 'The code cannot be changed. Create a new permission and move roles and sets onto it.') }}</div>
      </el-form-item>
      <el-form-item :label="tx('名称', 'Name')" required><el-input v-model="form.name" maxlength="256" :placeholder="tx('如 导出任务', 'e.g. Export tasks')" data-test="perm-name" /></el-form-item>
      <el-form-item :label="tx('类型', 'Kind')" required>
        <el-radio-group v-model="form.kind">
          <el-radio-button v-for="k in kinds" :key="k.value" :value="k.value">{{ k.value }}</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <template v-if="form.kind === 'SCOPE'">
        <el-form-item :label="tx('所属网关', 'Gateway')">
          <el-select v-model="form.gatewayAudience" clearable :placeholder="tx('非网关 Scope', 'Non-gateway scope')" style="width: 100%" data-test="perm-gateway-aud">
            <el-option :label="tx('ai（AI 模型对话 / 工作流网关）', 'ai (AI gateway)')" value="ai" />
            <el-option :label="tx('mcp（MCP 工具网关）', 'mcp (MCP tool gateway)')" value="mcp" />
          </el-select>
        </el-form-item>
        <el-form-item :label="tx('风险等级', 'Risk level')">
          <el-select v-model="form.riskLevel" clearable :placeholder="tx('未指定', 'Unspecified')" style="width: 100%" data-test="perm-risk-level">
            <el-option label="READ" value="READ" />
            <el-option label="PROPOSE" value="PROPOSE" />
            <el-option label="WRITE" value="WRITE" />
            <el-option label="PRIVILEGED" value="PRIVILEGED" />
          </el-select>
        </el-form-item>
        <el-form-item :label="tx('授权方式', 'Auto grant')">
          <el-switch
            v-model="form.autoGrantOnAppAccess"
            :disabled="form.privilegedMachineOnly"
            :active-text="tx('开通应用时自动派生', 'Auto-grant on app access')"
            :inactive-text="tx('仅套餐/角色或密钥显式授予', 'Explicit grant only')"
            data-test="perm-auto-grant"
          />
          <div class="hint">{{ tx('开启后：若绑定所属应用则开通该应用自动授予；若为平台/全局则开通任意应用即可用。关闭则必须通过权限套餐/角色显式授予。', 'When on: granted automatically on app access (or any app if platform-wide). When off: grant via permission sets/roles.') }}</div>
        </el-form-item>
        <el-form-item :label="tx('仅机器凭证', 'Machine only')">
          <el-switch
            v-model="form.privilegedMachineOnly"
            :active-text="tx('禁止人票换票与租户角色绑定', 'Machine/Agent keys only')"
            :inactive-text="tx('允许人票换票与角色授予', 'Human + Agent allowed')"
            data-test="perm-machine-only"
          />
        </el-form-item>
      </template>
      <el-form-item :label="tx('说明', 'Description')"><el-input v-model="form.description" type="textarea" :rows="2" maxlength="512" data-test="perm-desc" /></el-form-item>
      <el-form-item v-if="isUiKind" :label="tx('绑定接口', 'Bound APIs')">
        <el-select
          v-model="form.apiBindingCodes"
          multiple
          filterable
          clearable
          collapse-tags
          collapse-tags-tooltip
          :max-collapse-tags="4"
          :placeholder="tx('可选：同时绑定 API（鉴权时自动展开）', 'Optional. Bound APIs are included at check time.')"
          style="width: 100%"
          data-test="perm-create-api-bindings"
        >
          <el-option
            v-for="p in apiOptions"
            :key="p.code"
            :label="`${p.code} · ${p.name}`"
            :value="p.code"
            :disabled="p.code === 'ai.workflow.invoke'"
          />
        </el-select>
        <div class="hint">{{ tx('仅菜单和按钮可绑。优先展示同应用接口；持有该菜单或按钮的用户会自动获得这些接口。', 'Only menus and buttons can bind APIs. Same-app APIs are listed first. Holders of this item get those APIs automatically.') }}</div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">{{ tx('取消', 'Cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="perm-save" @click="submit">{{ tx('保存', 'Save') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../../api'
import { tx } from '../../i18n'

/** 新增 / 编辑权限码共用。MENU/BUTTON 可同时配置绑定的 API。 */
const props = defineProps({
  modelValue: Boolean,
  permission: { type: Object, default: null },
  kinds: { type: Array, required: true },
  defaults: { type: Object, default: () => ({}) },
  allPermissions: { type: Array, default: () => [] },
  apps: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'saved'])

const form = ref({})
const saving = ref(false)
const isEdit = computed(() => !!props.permission)
const isUiKind = computed(() => form.value.kind === 'MENU' || form.value.kind === 'BUTTON')

// 同 code 多租户只展示一次
const appOptions = computed(() => {
  const map = new Map()
  for (const a of props.apps || []) {
    if (!a?.code || map.has(a.code)) continue
    map.set(a.code, { code: a.code, name: a.name || a.code })
  }
  return [...map.values()].sort((a, b) => a.code.localeCompare(b.code))
})

const codePlaceholder = computed(() => (form.value.appCode
  ? tx(`如 ${form.value.appCode}.task.export`, `e.g. ${form.value.appCode}.task.export`)
  : tx('如 openid / desk.task.export', 'e.g. openid / desk.task.export')))

const apiOptions = computed(() => {
  const apis = (props.allPermissions || []).filter((p) => p.kind === 'API')
  const app = form.value.appCode
  if (!app) return apis
  return [...apis].sort((a, b) => {
    const pa = a.appCode === app ? 0 : 1
    const pb = b.appCode === app ? 0 : 1
    return pa - pb || a.code.localeCompare(b.code)
  })
})

watch(() => props.modelValue, (open) => {
  if (!open) return
  const p = props.permission
  form.value = p
    ? {
        code: p.code,
        name: p.name,
        kind: p.kind,
        appCode: p.appCode || '',
        description: p.description || '',
        gatewayAudience: p.gatewayAudience || '',
        autoGrantOnAppAccess: !!p.autoGrantOnAppAccess,
        privilegedMachineOnly: !!p.privilegedMachineOnly,
        riskLevel: p.riskLevel || '',
        apiBindingCodes: [...(p.apiBindingCodes || [])]
      }
    : {
        code: '',
        name: '',
        kind: 'API',
        appCode: '',
        description: '',
        gatewayAudience: '',
        autoGrantOnAppAccess: false,
        privilegedMachineOnly: false,
        riskLevel: '',
        apiBindingCodes: [],
        ...props.defaults
      }
  if (!Array.isArray(form.value.apiBindingCodes)) form.value.apiBindingCodes = []
  if (form.value.appCode == null) form.value.appCode = ''
})

watch(() => form.value.kind, (kind) => {
  if (kind !== 'MENU' && kind !== 'BUTTON') form.value.apiBindingCodes = []
  if (kind !== 'SCOPE') {
    form.value.gatewayAudience = ''
    form.value.autoGrantOnAppAccess = false
    form.value.privilegedMachineOnly = false
    form.value.riskLevel = ''
  }
})

watch(() => form.value.privilegedMachineOnly, (machineOnly) => {
  if (machineOnly) {
    form.value.autoGrantOnAppAccess = false
  }
})

watch(() => form.value.appCode, (appCode, prev) => {
  if (isEdit.value || !appCode || props.permission) return
  // 新建且编码为空或仍是旧应用前缀时，带上应用编码提示
  const code = form.value.code || ''
  if (!code || (prev && code === `${prev}.`)) {
    form.value.code = `${appCode}.`
  }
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
    const appCode = form.value.appCode || ''
    const scopePayload = form.value.kind === 'SCOPE'
      ? {
          gatewayAudience: form.value.gatewayAudience || '',
          autoGrantOnAppAccess: !!form.value.autoGrantOnAppAccess,
          privilegedMachineOnly: !!form.value.privilegedMachineOnly,
          riskLevel: form.value.riskLevel || ''
        }
      : {}
    let saved = isEdit.value
      ? await api(`/api/v1/permissions/${props.permission.id}`, {
          method: 'PUT',
          body: JSON.stringify({
            name,
            kind: form.value.kind,
            appCode,
            description: form.value.description,
            ...scopePayload
          })
        })
      : await api('/api/v1/permissions', {
          method: 'POST',
          body: JSON.stringify({
            code,
            name,
            kind: form.value.kind,
            appCode: appCode || null,
            description: form.value.description,
            ...scopePayload
          })
        })

    const id = saved?.id || props.permission?.id
    const kind = form.value.kind
    if (id && (kind === 'MENU' || kind === 'BUTTON')) {
      saved = await api(`/api/v1/permissions/${id}/api-bindings`, {
        method: 'PUT',
        body: JSON.stringify({ apiPermissionCodes: form.value.apiBindingCodes || [] })
      })
    }

    ElMessage.success(isEdit.value ? tx('权限码已保存', 'Permission saved') : tx('权限码已登记', 'Permission created'))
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
