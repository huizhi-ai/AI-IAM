<template>
  <el-dialog
    class="account-dialog"
    :model-value="modelValue"
    width="420px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template #header>
      <div class="dlg-title">
        <button v-if="pane" type="button" class="back" :aria-label="zh ? '返回' : 'Back'" @click="pane = ''">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>
        </button>
        <span>{{ title }}</span>
      </div>
    </template>

    <div v-if="!pane" class="home">
      <div class="who">
        <span class="avatar" aria-hidden="true">{{ initial }}</span>
        <div>
          <b>{{ accountName }}</b>
          <p>{{ profile?.email || '—' }}</p>
          <em v-if="roleLabel">{{ roleLabel }}</em>
        </div>
      </div>
      <button type="button" class="row" @click="pane = 'profile'">
        <span>
          <b>{{ zh ? '个人资料' : 'Personal info' }}</b>
          <small>{{ zh ? '姓名和手机' : 'Name and phone' }}</small>
        </span>
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 6l6 6-6 6"/></svg>
      </button>
      <button type="button" class="row" @click="pane = 'password'">
        <span>
          <b>{{ zh ? '密码' : 'Password' }}</b>
          <small>{{ zh ? '修改登录密码' : 'Change your sign-in password' }}</small>
        </span>
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 6l6 6-6 6"/></svg>
      </button>
    </div>

    <div v-else-if="pane === 'profile'" class="sheet">
      <div class="facts">
        <div class="fact">
          <span>{{ zh ? '邮箱' : 'Email' }}</span>
          <b>{{ profile?.email || '—' }}</b>
        </div>
        <div class="fact">
          <span>{{ zh ? '用户名' : 'Username' }}</span>
          <b>{{ profile?.username || '—' }}</b>
        </div>
        <div class="fact">
          <span>{{ zh ? '用户 ID' : 'User ID' }}</span>
          <b class="mono">{{ profile?.id || '—' }}</b>
        </div>
      </div>
      <el-form label-position="top">
        <el-form-item :label="zh ? '显示姓名' : 'Display name'">
          <el-input v-model="form.displayName" :placeholder="zh ? '用于界面与令牌展示' : 'Shown in the console and tokens'" />
        </el-form-item>
        <el-form-item :label="zh ? '手机号码' : 'Phone'">
          <el-input v-model="form.phone" :placeholder="zh ? '可选' : 'Optional'" />
        </el-form-item>
      </el-form>
      <div class="actions">
        <button type="button" class="primary" :disabled="savingProfile" @click="saveProfile">
          {{ savingProfile ? (zh ? '保存中…' : 'Saving…') : (zh ? '保存' : 'Save') }}
        </button>
      </div>
    </div>

    <div v-else class="sheet">
      <p class="hint">{{ zh ? '6–20 位。更新后，下次登录使用新密码。' : '6–20 characters. Use the new password next time you sign in.' }}</p>
      <el-form label-position="top">
        <el-form-item :label="zh ? '当前密码' : 'Current password'">
          <el-input v-model="pwd.currentPassword" type="password" show-password />
        </el-form-item>
        <el-form-item :label="zh ? '新密码' : 'New password'">
          <el-input v-model="pwd.newPassword" type="password" show-password />
        </el-form-item>
        <el-form-item :label="zh ? '确认新密码' : 'Confirm new password'">
          <el-input v-model="pwd.confirmPassword" type="password" show-password />
        </el-form-item>
      </el-form>
      <div class="actions">
        <button type="button" class="primary" :disabled="savingPwd" @click="changePassword">
          {{ savingPwd ? (zh ? '更新中…' : 'Updating…') : (zh ? '更新密码' : 'Update password') }}
        </button>
      </div>
    </div>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import { adminCaps } from '../authCaps'
import { lang } from '../i18n'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  start: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue', 'saved'])

const pane = ref('')
const profile = ref(null)
const form = ref({ displayName: '', phone: '' })
const savingProfile = ref(false)
const pwd = ref({ currentPassword: '', newPassword: '', confirmPassword: '' })
const savingPwd = ref(false)

const zh = computed(() => lang.value !== 'en')
const accountName = computed(() => profile.value?.displayName || profile.value?.username || profile.value?.email || '—')
const initial = computed(() => String(accountName.value).trim().charAt(0).toUpperCase() || 'A')
const roleLabel = computed(() => {
  if (adminCaps.value.platformAdmin) return zh.value ? '平台管理员' : 'Platform admin'
  if (adminCaps.value.tenantAdmin) return zh.value ? '租户管理员' : 'Tenant admin'
  return ''
})
const title = computed(() => {
  if (pane.value === 'profile') return zh.value ? '个人资料' : 'Personal info'
  if (pane.value === 'password') return zh.value ? '密码' : 'Password'
  return zh.value ? '管理账号' : 'Manage account'
})

async function load() {
  profile.value = await api('/api/v1/auth/me')
  form.value = { displayName: profile.value?.displayName || '', phone: profile.value?.phone || '' }
}

watch(() => props.modelValue, (open) => {
  if (!open) return
  pane.value = props.start === 'profile' || props.start === 'password' ? props.start : ''
  load()
})

watch(() => props.start, (value) => {
  if (!props.modelValue) return
  pane.value = value === 'profile' || value === 'password' ? value : ''
})

async function saveProfile() {
  savingProfile.value = true
  try {
    await api('/api/v1/auth/me', { method: 'PUT', body: JSON.stringify({ displayName: form.value.displayName, phone: form.value.phone }) })
    ElMessage.success(zh.value ? '个人资料已保存' : 'Profile saved')
    await load()
    emit('saved', profile.value)
  }
  catch {
    /* api 弹出 */
  }
  finally {
    savingProfile.value = false
  }
}

async function changePassword() {
  if (!pwd.value.currentPassword || !pwd.value.newPassword || !pwd.value.confirmPassword) {
    ElMessage.warning(zh.value ? '请完整填写密码项' : 'Fill in every password field')
    return
  }
  if (pwd.value.newPassword.length < 6 || pwd.value.newPassword.length > 20) {
    ElMessage.warning(zh.value ? '新密码长度需为 6–20 位' : 'New password must be 6–20 characters')
    return
  }
  if (pwd.value.newPassword !== pwd.value.confirmPassword) {
    ElMessage.warning(zh.value ? '两次输入的新密码不一致' : 'The new passwords do not match')
    return
  }
  savingPwd.value = true
  try {
    await api('/api/v1/auth/me/password', { method: 'POST', body: JSON.stringify(pwd.value) })
    ElMessage.success(zh.value ? '密码已更新，下次登录请使用新密码' : 'Password updated. Use it the next time you sign in.')
    pwd.value = { currentPassword: '', newPassword: '', confirmPassword: '' }
  }
  catch {
    /* api 弹出 */
  }
  finally {
    savingPwd.value = false
  }
}
</script>

<style scoped>
.dlg-title {
  display: flex; align-items: center; gap: 2px; min-height: 32px; padding-right: 28px;
  color: #202124; font-size: 16px; font-weight: 500;
}
.back {
  width: 32px; height: 32px; margin-left: -6px; border: 0; border-radius: 50%;
  background: transparent; color: #5f6368; display: inline-flex; align-items: center; justify-content: center; cursor: pointer;
}
.back:hover { background: #f1f3f4; color: #202124; }
.back svg, .row svg { width: 18px; height: 18px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.who { display: flex; align-items: center; gap: 12px; padding: 4px 8px 12px; }
.avatar {
  width: 48px; height: 48px; border-radius: 50%; background: #1a73e8; color: #fff;
  font-size: 20px; font-weight: 500; display: inline-flex; align-items: center; justify-content: center; flex: none;
}
.who b { display: block; color: #202124; font-size: 16px; font-weight: 500; line-height: 1.3; }
.who p { margin: 2px 0 0; color: #5f6368; font-size: 13px; line-height: 1.4; overflow-wrap: anywhere; }
.who em { display: block; margin-top: 2px; color: #174ea6; font-style: normal; font-size: 12px; }
.row {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  width: 100%; min-height: 56px; padding: 8px 12px; border: 0; border-radius: 8px;
  background: transparent; color: #5f6368; text-align: left; cursor: pointer; font: inherit;
}
.row:hover { background: #f1f3f4; }
.row b { display: block; color: #202124; font-size: 14px; font-weight: 500; }
.row small { display: block; margin-top: 2px; color: #5f6368; font-size: 12px; }
.sheet { padding: 4px 8px 0; }
.facts { margin-bottom: 16px; padding-bottom: 8px; border-bottom: 1px solid #e8eaed; }
.fact { display: grid; grid-template-columns: 64px minmax(0, 1fr); gap: 12px; padding: 6px 0; font-size: 13px; }
.fact span { color: #5f6368; }
.fact b { font-weight: 400; color: #202124; overflow-wrap: anywhere; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; color: #3c4043; }
.hint { margin: 0 0 12px; color: #5f6368; font-size: 13px; line-height: 1.5; }
.sheet :deep(.el-form-item) { margin-bottom: 14px; }
.sheet :deep(.el-form-item__label) { margin-bottom: 4px; color: #5f6368; font-size: 13px; line-height: 1.4; }
.actions { display: flex; justify-content: flex-end; padding-top: 2px; }
.primary {
  height: 36px; padding: 0 18px; border: 0; border-radius: 18px; background: #1a73e8; color: #fff;
  font: inherit; font-weight: 500; cursor: pointer;
}
.primary:hover { background: #1765cc; }
.primary:disabled { opacity: 0.65; cursor: default; }
</style>

<style>
.account-dialog.el-dialog {
  padding: 12px 12px 16px !important;
  border-radius: 16px !important;
}
.account-dialog .el-dialog__header {
  padding: 4px 4px 0 !important;
  border-bottom: 0 !important;
}
.account-dialog .el-dialog__body { padding: 4px 0 0 !important; }
.account-dialog .el-dialog__headerbtn {
  top: 14px; right: 14px; width: 32px; height: 32px; border-radius: 50%;
}
.account-dialog .el-dialog__headerbtn:hover { background: #f1f3f4; }
</style>
