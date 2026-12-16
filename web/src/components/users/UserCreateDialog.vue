<template>
  <el-dialog :model-value="modelValue" :title="tx('开通用户', 'Create user')" width="480px" @update:model-value="$emit('update:modelValue', $event)">
    <el-form label-position="top">
      <el-form-item :label="tx('租户', 'Tenant')">
        <el-input :model-value="tenantLabel || ''" disabled :placeholder="tx('请先在页面上方选择租户', 'Choose a tenant on the page first')" />
      </el-form-item>
      <el-form-item :label="tx('邮箱', 'Email')"><el-input v-model="form.email" /></el-form-item>
      <el-form-item :label="tx('姓名', 'Name')"><el-input v-model="form.displayName" /></el-form-item>
      <el-form-item :label="tx('用户名', 'Username')"><el-input v-model="form.username" :placeholder="tx('可选', 'Optional')" /></el-form-item>
      <el-form-item :label="tx('手机号', 'Phone')"><el-input v-model="form.phone" :placeholder="tx('可选', 'Optional')" /></el-form-item>
      <template v-if="isPlatformAdmin">
        <el-form-item :label="tx('钉钉 unionId', 'DingTalk unionId')">
          <div class="inline-row">
            <el-input v-model="form.unionId" :placeholder="tx('可选，留空则不绑定钉钉', 'Optional. Leave empty to skip DingTalk.')" />
            <el-button :loading="lookingUp" @click="lookupDingTalk">{{ tx('查询', 'Look up') }}</el-button>
          </div>
          <div class="hint">{{ tx('查询需填手机号；钉钉查询和绑定仅平台管理员可用。', 'Lookup needs a phone number. DingTalk lookup and linking are for platform admins.') }}</div>
        </el-form-item>
      </template>
      <el-form-item :label="tx('初始密码', 'Initial password')"><el-input v-model="form.initialPassword" type="password" show-password :placeholder="tx('可选，6–20 位', 'Optional, 6–20 characters')" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">{{ tx('取消', 'Cancel') }}</el-button>
      <el-button type="primary" :loading="creating" @click="createUser">{{ tx('保存', 'Save') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../../api'
import { tx } from '../../i18n'

const props = defineProps({
  modelValue: Boolean,
  tenantId: { type: String, default: '' },
  tenantLabel: { type: String, default: '' },
  isPlatformAdmin: { type: Boolean, default: false }
})
const emit = defineEmits(['update:modelValue', 'created'])

const emptyForm = () => ({ email: '', displayName: '', username: '', phone: '', unionId: '', initialPassword: '' })
const form = ref(emptyForm())
const creating = ref(false)
const lookingUp = ref(false)

watch(() => props.modelValue, (open) => {
  if (open) form.value = emptyForm()
})

async function lookupDingTalk() {
  if (!props.isPlatformAdmin) return
  if (!form.value.phone) {
    ElMessage.warning(tx('请输入手机号搜索', 'Enter a phone number'))
    return
  }
  lookingUp.value = true
  try {
    const data = await api(`/api/v1/dingtalk/lookup-by-mobile?mobile=${encodeURIComponent(form.value.phone)}`)
    if (!data?.unionId) {
      ElMessage.warning(tx('未查到该手机号对应的钉钉 unionId', 'No DingTalk unionId for this phone'))
      return
    }
    form.value.unionId = data.unionId
    if (!form.value.displayName && data.name) form.value.displayName = data.name
    if (!form.value.email && data.email) form.value.email = data.email
    ElMessage.success(tx('已查到钉钉 unionId', 'DingTalk unionId found'))
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    lookingUp.value = false
  }
}

async function createUser() {
  if (!props.tenantId) {
    ElMessage.warning(tx('请先选择租户', 'Choose a tenant first'))
    return
  }
  if (form.value.initialPassword && form.value.initialPassword.trim()
      && (form.value.initialPassword.length < 6 || form.value.initialPassword.length > 20)) {
    ElMessage.warning(tx('初始密码长度需为 6–20 位', 'Initial password must be 6–20 characters'))
    return
  }
  creating.value = true
  try {
    const { unionId, ...body } = form.value
    const created = await api('/api/v1/users', {
      method: 'POST',
      body: JSON.stringify({ ...body, tenantId: props.tenantId })
    })
    if (props.isPlatformAdmin && created?.id && unionId) {
      await api(`/api/v1/users/${created.id}/federated-identities/dingtalk`, {
        method: 'PUT',
        body: JSON.stringify({ subject: unionId, email: form.value.email })
      })
      ElMessage.success(tx('用户已创建并绑定钉钉', 'User created and linked to DingTalk'))
    }
    else {
      ElMessage.success(tx('用户已创建', 'User created'))
    }
    emit('update:modelValue', false)
    emit('created', created)
  }
  catch {
    // 错误已由 api 弹出
  }
  finally {
    creating.value = false
  }
}
</script>

<style scoped>
.inline-row { display: flex; gap: 8px; width: 100%; }
.hint { margin-top: 4px; font-size: 12px; color: var(--iam-text-muted, #5f6368); line-height: 1.4; }
</style>
