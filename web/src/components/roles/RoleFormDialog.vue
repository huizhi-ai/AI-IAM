<template>
  <el-dialog
    :model-value="modelValue"
    :title="role ? (lang === 'en' ? `Edit details · ${role.code}` : `编辑资料 · ${role.code}`) : (lang === 'en' ? 'Create role' : '新建角色')"
    :width="role ? '520px' : '640px'"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <el-form label-width="110px">
      <el-form-item :label="tx('角色编码', 'Code')" required>
        <el-input v-model="form.code" :disabled="!!role" :placeholder="tx('如 desk_viewer，创建后不改', 'e.g. desk_viewer. Cannot be changed later.')" />
      </el-form-item>
      <el-form-item :label="tx('角色名称', 'Name')" required>
        <el-input v-model="form.name" :placeholder="tx('如 只读成员', 'e.g. Viewer')" />
      </el-form-item>
      <el-form-item :label="tx('说明', 'Description')">
        <el-input v-model="form.description" type="textarea" :rows="2" />
      </el-form-item>
      <el-form-item :label="tx('作用域应用', 'App')">
        <el-select v-model="form.appId" :disabled="!!role" clearable :placeholder="tx('不选 = 租户全局角色', 'Empty = tenant-wide role')" style="width: 100%">
          <el-option v-for="a in apps" :key="a.id" :label="`${a.name} (${a.code})`" :value="a.id" />
        </el-select>
      </el-form-item>
      <el-form-item :label="tx('数据范围', 'Data scope')">
        <el-select v-model="form.dataScope" style="width: 100%">
          <el-option v-for="s in DATA_SCOPES" :key="s.value" :label="`${s.value} · ${dataScopeLabel(s.value)}`" :value="s.value" />
        </el-select>
      </el-form-item>
      <el-form-item :label="tx('继承角色', 'Includes role')">
        <el-select v-model="form.includesRoleId" clearable :placeholder="tx('不继承', 'None')" style="width: 100%">
          <el-option v-for="r in parentOptions" :key="r.id" :label="`${r.name} (${r.code})`" :value="r.id" />
        </el-select>
      </el-form-item>

      <template v-if="!role">
        <el-form-item :label="tx('权限套餐', 'Permission sets')">
          <el-select
            v-model="form.permissionGroupCodes"
            multiple
            filterable
            clearable
            :placeholder="appCode ? tx(`仅 ${appCode} 套餐`, `${appCode} sets only`) : tx('可选；选了应用后只显示该应用套餐', 'Optional. An app limits this to that app’s sets.')"
            style="width: 100%"
          >
            <el-option v-for="g in scopedGroups" :key="g.code" :label="`${g.name} (${g.code})`" :value="g.code" />
          </el-select>
        </el-form-item>
        <el-form-item :label="tx('菜单 / 按钮', 'Menus / buttons')">
          <el-select
            v-model="form.permissionCodes"
            multiple
            filterable
            clearable
            collapse-tags
            :max-collapse-tags="3"
            :placeholder="appCode ? tx(`仅 ${appCode} 菜单/按钮`, `${appCode} menus and buttons only`) : tx('可选；选了应用后只显示该应用权限', 'Optional. An app limits this to that app’s permissions.')"
            style="width: 100%"
          >
            <el-option-group v-for="k in permissionOptions" :key="k.kind" :label="k.label">
              <el-option v-for="p in k.items" :key="p.code" :label="`${p.code} · ${p.name}`" :value="p.code" />
            </el-option-group>
          </el-select>
          <div class="hint">
            {{ appCode
              ? tx(`已按作用域应用过滤为 ${appCode}；接口由菜单绑定在鉴权时自动展开。`, `Filtered to ${appCode}. Bound APIs are included at check time.`)
              : tx('租户全局角色可挂任意应用权限；选定作用域应用后只显示该应用的套餐与菜单/按钮。', 'A tenant-wide role can grant any app. Choosing an app limits sets and menus to that app.') }}
          </div>
        </el-form-item>
      </template>
    </el-form>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">{{ tx('取消', 'Cancel') }}</el-button>
      <el-button type="primary" :loading="saving" @click="submit">{{ tx('保存', 'Save') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../../api'
import { DATA_SCOPES, dataScopeLabel } from '../../constants/dataScopes'
import { lang, tx } from '../../i18n'
import { filterGroupsForApp, filterPermissionsForApp, matchesAppCode } from '../../utils/permissionMatrix'

const DIRECT_KINDS = new Set(['MENU', 'BUTTON', 'SCOPE'])
function kindLabel(kind) {
  if (kind === 'MENU') return tx('菜单', 'Menu')
  if (kind === 'BUTTON') return tx('按钮', 'Button')
  if (kind === 'SCOPE') return tx('范围 (Scope)', 'Scope')
  return kind
}

const props = defineProps({
  modelValue: Boolean,
  tenantId: { type: String, default: '' },
  role: { type: Object, default: null },
  apps: { type: Array, default: () => [] },
  roles: { type: Array, default: () => [] },
  groups: { type: Array, default: () => [] },
  permissions: { type: Array, default: () => [] },
  defaultAppId: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue', 'saved'])

const form = ref({})
const saving = ref(false)

const appCode = computed(() => props.apps.find((a) => a.id === form.value.appId)?.code || '')
const permissionByCode = computed(() => new Map((props.permissions || []).map((p) => [p.code, p])))

// 只能继承同一应用（或租户全局）的角色，且不能继承自己
const parentOptions = computed(() => props.roles.filter((r) => r.id !== props.role?.id && (!r.appId || r.appId === form.value.appId)))

const scopedGroups = computed(() => filterGroupsForApp(props.groups, appCode.value || null, permissionByCode.value))

const permissionOptions = computed(() => {
  const sorted = filterPermissionsForApp(props.permissions, appCode.value || null, DIRECT_KINDS)
    .sort((a, b) => a.code.localeCompare(b.code))
  const byKind = new Map()
  for (const p of sorted) {
    if (!byKind.has(p.kind)) byKind.set(p.kind, { kind: p.kind, label: kindLabel(p.kind), items: [] })
    byKind.get(p.kind).items.push(p)
  }
  return [...byKind.values()]
})

watch(() => props.modelValue, (open) => {
  if (!open) return
  const r = props.role
  form.value = r
    ? { code: r.code, name: r.name, description: r.description || '', appId: r.appId || '', dataScope: r.dataScope || 'SELF', includesRoleId: r.includesRoleId || '' }
    : {
        code: '',
        name: '',
        description: '',
        appId: props.defaultAppId || '',
        dataScope: 'SELF',
        includesRoleId: '',
        permissionGroupCodes: [],
        permissionCodes: []
      }
})

// 切换作用域应用时丢掉不属于新前缀的勾选
watch(() => form.value.appId, () => {
  if (props.role) return
  form.value.permissionGroupCodes = (form.value.permissionGroupCodes || [])
    .filter((c) => scopedGroups.value.some((g) => g.code === c))
  form.value.permissionCodes = (form.value.permissionCodes || [])
    .filter((c) => matchesAppCode(c, appCode.value || null, permissionByCode.value))
  if (form.value.includesRoleId && !parentOptions.value.some((r) => r.id === form.value.includesRoleId)) {
    form.value.includesRoleId = ''
  }
})

async function submit() {
  if (!form.value.code?.trim() || !form.value.name?.trim()) {
    ElMessage.warning(tx('角色编码和名称必填', 'Role code and name are required'))
    return
  }
  const body = {
    code: form.value.code.trim(),
    name: form.value.name.trim(),
    description: form.value.description,
    dataScope: form.value.dataScope,
    appId: form.value.appId || null,
    includesRoleId: form.value.includesRoleId || null
  }
  if (!props.role) {
    body.permissionGroupCodes = form.value.permissionGroupCodes || []
    body.permissionCodes = form.value.permissionCodes || []
  }
  saving.value = true
  try {
    const saved = props.role
      ? await api(`/api/v1/tenants/${props.tenantId}/roles/${props.role.id}`, { method: 'PUT', body: JSON.stringify(body) })
      : await api(`/api/v1/tenants/${props.tenantId}/roles`, { method: 'POST', body: JSON.stringify(body) })
    ElMessage.success(props.role ? tx('已保存', 'Saved') : tx('角色已创建', 'Role created'))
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
.hint { margin-top: 6px; font-size: 12px; color: var(--iam-text-muted, #5f6368); line-height: 1.4; }
</style>
