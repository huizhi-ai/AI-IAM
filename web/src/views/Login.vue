<template>
  <div class="signin">
    <header class="top">
      <div class="brand">
        <img class="logo" src="/brand-mark.png?v=solid" width="719" height="897" alt="" />
        <span>{{ productName }}</span>
      </div>
      <button type="button" class="lang-btn" @click="onSwitchLang">{{ lang === 'zh' ? 'English' : '中文' }}</button>
    </header>
    <main class="stage">
      <div class="card">
        <h1 class="signin-title">{{ leftTitle }}</h1>
        <p class="signin-subtitle">{{ leftSubtitle }}</p>
        <button
          v-if="stage !== 'login'"
          type="button"
          class="account-chip"
          :title="t('switchAccount')"
          @click="backToLogin"
        >
          <span class="chip-avatar" aria-hidden="true">{{ accountInitial }}</span>
          <span class="chip-text">{{ account }}</span>
        </button>
        <div class="card-form">
        <!-- ==================== 登录：账号 + 密码同页 ==================== -->
        <el-form
          v-if="stage === 'login'"
          key="stage-login"
          label-position="top"
          @submit.prevent="submitLogin"
        >
          <div v-if="deniedBanner" class="g-field-error console-denied" role="alert" data-test="console-denied">
            <svg class="err-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z"/></svg>
            <span>{{ deniedBanner }}</span>
          </div>
          <div v-if="statusBanner" class="g-field-success" role="status">
            <svg class="ok-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z"/></svg>
            <span>{{ statusBanner }}</span>
          </div>

          <el-form-item :label="t('fieldAccount')" :class="{ 'has-field-err': !!fieldErrors.account }">
            <el-input
              v-model="account"
              size="large"
              autocomplete="username"
              :placeholder="t('phAccount')"
              @input="fieldErrors.account = ''"
            />
            <div v-if="fieldErrors.account" class="g-field-error" role="alert">
              <svg class="err-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z"/></svg>
              <span>{{ fieldErrors.account }}</span>
            </div>
          </el-form-item>

          <el-form-item
            :label="t('fieldPassword')"
            :class="['pwd-form-item', { 'has-field-err': !!fieldErrors.password }]"
          >
            <el-input
              ref="passwordInputRef"
              v-model="password"
              size="large"
              type="password"
              show-password
              autocomplete="current-password"
              :placeholder="t('phPassword')"
              @input="fieldErrors.password = ''"
            />
            <div v-if="fieldErrors.password" class="g-field-error" role="alert">
              <svg class="err-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z"/></svg>
              <span>{{ fieldErrors.password }}</span>
            </div>
          </el-form-item>

          <div class="under-input-link">
            <button type="button" class="g-inline-link" @click="enterResetStage">
              {{ t('tabReset') }}
            </button>
          </div>

          <div class="g-form-actions right-only">
            <el-button
              type="primary"
              size="large"
              native-type="submit"
              :loading="loading"
              class="g-pill-submit"
            >
              {{ t('btnLogin') }}
            </el-button>
          </div>
        </el-form>

        <!-- ==================== 首次激活 / 找回密码：验证码 + 新密码 ==================== -->
        <el-form
          v-else
          :key="'stage-' + stage"
          label-position="top"
          @submit.prevent="submitConfirm"
        >
          <div v-if="stageHint" class="g-field-info" role="status">
            <svg class="ok-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-6h2v6zm0-8h-2V7h2v2z"/></svg>
            <span>{{ stageHint }}</span>
          </div>

          <el-form-item :label="t('fieldCode')" :class="{ 'has-field-err': !!fieldErrors.code }">
            <div class="code-row">
              <el-input
                v-model="code"
                size="large"
                maxlength="6"
                :placeholder="t('phCode')"
                @input="fieldErrors.code = ''; codeSentNotice = ''"
              />
              <el-button
                size="large"
                class="send-code-btn"
                :disabled="sendingCode || countdown > 0"
                :loading="sendingCode"
                @click="sendCode"
              >
                {{ countdown > 0 ? t('btnResendAfter', { s: countdown }) : t('btnSendCode') }}
              </el-button>
            </div>
            <div v-if="fieldErrors.code" class="g-field-error" role="alert">
              <svg class="err-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z"/></svg>
              <span>{{ fieldErrors.code }}</span>
            </div>
            <div v-else-if="codeSentNotice" class="g-field-success" role="status">
              <svg class="ok-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z"/></svg>
              <span>{{ codeSentNotice }}</span>
            </div>
          </el-form-item>

          <el-form-item :label="t('fieldNewPwd')" :class="{ 'has-field-err': !!fieldErrors.newPassword }">
            <el-input
              v-model="newPassword"
              size="large"
              type="password"
              show-password
              autocomplete="new-password"
              :placeholder="t('phNewPwd')"
              @input="fieldErrors.newPassword = ''; fieldErrors.confirmPassword = ''"
            />
            <div v-if="fieldErrors.newPassword" class="g-field-error" role="alert">
              <svg class="err-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z"/></svg>
              <span>{{ fieldErrors.newPassword }}</span>
            </div>
          </el-form-item>

          <el-form-item :label="t('fieldConfirmPwd')" :class="{ 'has-field-err': !!fieldErrors.confirmPassword }">
            <el-input
              v-model="confirmPassword"
              size="large"
              type="password"
              show-password
              autocomplete="new-password"
              :placeholder="t('phConfirmPwd')"
              @input="fieldErrors.confirmPassword = ''"
            />
            <div v-if="fieldErrors.confirmPassword" class="g-field-error" role="alert">
              <svg class="err-icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z"/></svg>
              <span>{{ fieldErrors.confirmPassword }}</span>
            </div>
          </el-form-item>

          <div class="g-form-actions">
            <button
              type="button"
              class="g-secondary-btn"
              @click="backToLogin"
            >
              {{ t('btnBack') }}
            </button>
            <el-button
              type="primary"
              size="large"
              native-type="submit"
              :loading="loading"
              class="g-pill-submit"
            >
              {{ stage === 'activate' ? t('btnConfirmActivate') : t('btnConfirmReset') }}
            </el-button>
          </div>
        </el-form>
        </div>
      </div>
    </main>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, clearSession, getToken, setSession } from '../api'
import { clearAdminCaps, setAdminCaps } from '../authCaps'
import { lang, productName, t, toggleLang } from '../i18n'
import { CONSOLE_DENIED_MESSAGE, CONSOLE_DENIED_MESSAGE_EN, CONSOLE_DENIED_QUERY, hasConsoleAccess } from '../utils/consoleAccess.js'

const route = useRoute()
const router = useRouter()
// 'login' | 'activate' | 'reset'
const stage = ref('login')
const account = ref('')
const password = ref('')
const code = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const loading = ref(false)
const sendingCode = ref(false)
const countdown = ref(0)
const codeSentNotice = ref('')
const statusBanner = ref('')
const deniedBanner = ref('')
const stageHint = ref('')
const passwordInputRef = ref(null)
let timer = null

const fieldErrors = reactive({
  account: '',
  password: '',
  code: '',
  newPassword: '',
  confirmPassword: ''
})

function clearAllErrors() {
  fieldErrors.account = ''
  fieldErrors.password = ''
  fieldErrors.code = ''
  fieldErrors.newPassword = ''
  fieldErrors.confirmPassword = ''
  codeSentNotice.value = ''
}

function consoleDeniedText() {
  return lang.value === 'en' ? CONSOLE_DENIED_MESSAGE_EN : CONSOLE_DENIED_MESSAGE
}

function onSwitchLang() {
  toggleLang()
  clearAllErrors()
  statusBanner.value = ''
  if (deniedBanner.value) deniedBanner.value = consoleDeniedText()
  stageHint.value = ''
}

const accountInitial = computed(() => {
  const s = (account.value || 'U').trim()
  return s.charAt(0).toUpperCase()
})

const leftTitle = computed(() => {
  if (stage.value === 'activate') return t('activateTitle')
  if (stage.value === 'reset') return t('resetTitle')
  return t('welcomeTitle')
})

const leftSubtitle = computed(() => {
  if (stage.value === 'activate') return t('activateStep2Hint')
  if (stage.value === 'reset') return t('resetStep2Hint')
  if (route.query.client_id) {
    return lang.value === 'en'
      ? `Sign in with your IAM account to continue to ${route.query.client_id}`
      : `使用您的IAM 账号登录并授权访问 ${route.query.client_id}`
  }
  return t('welcomeHint')
})

/**
 * 若 URL 携带 OAuth2 参数 (?client_id=...&redirect_uri=...)，
 * 则调用 /oauth/authorize 签发一次性 code 并跳回业务系统回调地址。
 */
async function completeOAuthRedirectIfNeeded() {
  const clientId = route.query.client_id
  const redirectUri = route.query.redirect_uri
  if (!clientId || !redirectUri) {
    return false
  }
  const params = new URLSearchParams()
  params.set('client_id', String(clientId))
  params.set('redirect_uri', String(redirectUri))
  if (route.query.scope) params.set('scope', String(route.query.scope))
  if (route.query.state) params.set('state', String(route.query.state))
  if (route.query.code_challenge) params.set('code_challenge', String(route.query.code_challenge))
  if (route.query.code_challenge_method) {
    params.set('code_challenge_method', String(route.query.code_challenge_method))
  }
  const data = await api(`/oauth/authorize?${params.toString()}`, { silentError: true })
  if (data?.redirectUri) {
    window.location.replace(data.redirectUri)
    return true
  }
  return false
}

onMounted(async () => {
  // 会话恢复时被路由守卫拦下（非平台超管 / 租户管理员）
  if (route.query[CONSOLE_DENIED_QUERY]) {
    deniedBanner.value = consoleDeniedText()
  }
  // 已登录用户带 ?client_id=...&redirect_uri=... 访问时，直接静默 SSO 签发 code 跳回业务应用
  if (getToken() && route.query.client_id && route.query.redirect_uri) {
    loading.value = true
    try {
      const redirected = await completeOAuthRedirectIfNeeded()
      if (redirected) return
    }
    catch {
      clearSession()
    }
    finally {
      loading.value = false
    }
  }
})

function requireAccountFilled() {
  const trimmed = (account.value || '').trim()
  if (!trimmed) {
    fieldErrors.account = t('errEmptyAccount')
    return null
  }
  account.value = trimmed
  return trimmed
}

function backToLogin() {
  clearAllErrors()
  statusBanner.value = ''
  stageHint.value = ''
  stage.value = 'login'
  password.value = ''
  code.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
}

function enterActivateStage(options = {}) {
  clearAllErrors()
  if (!requireAccountFilled()) return
  statusBanner.value = ''
  code.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
  stageHint.value = options.hint || ''
  stage.value = 'activate'
}

function enterResetStage() {
  clearAllErrors()
  if (!requireAccountFilled()) return
  statusBanner.value = ''
  stageHint.value = ''
  code.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
  stage.value = 'reset'
}

const COUNTDOWN_UNTIL_KEY = 'iam_otp_countdown_until'

function startCountdown(seconds = 60) {
  const until = Date.now() + seconds * 1000
  sessionStorage.setItem(COUNTDOWN_UNTIL_KEY, String(until))
  syncCountdown()
  if (timer) clearInterval(timer)
  timer = setInterval(syncCountdown, 1000)
}

function syncCountdown() {
  const raw = sessionStorage.getItem(COUNTDOWN_UNTIL_KEY)
  const until = raw ? Number(raw) : 0
  const remain = Math.ceil((until - Date.now()) / 1000)
  if (remain > 0) {
    countdown.value = remain
  } else {
    countdown.value = 0
    sessionStorage.removeItem(COUNTDOWN_UNTIL_KEY)
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }
}

syncCountdown()
if (countdown.value > 0) {
  timer = setInterval(syncCountdown, 1000)
}

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})

async function sendCode() {
  fieldErrors.code = ''
  codeSentNotice.value = ''
  const trimmed = (account.value || '').trim()
  if (!trimmed) {
    fieldErrors.code = t('errEmptyAccount')
    return
  }
  sendingCode.value = true
  try {
    const path = stage.value === 'activate'
      ? '/api/v1/auth/activation/send-code'
      : '/api/v1/auth/password-reset/send-code'
    const res = await api(path, {
      method: 'POST',
      silentError: true,
      body: JSON.stringify({ email: trimmed })
    })
    codeSentNotice.value = t('msgCodeSent')
    startCountdown(res?.resendAfterSeconds || 60)
  }
  catch (e) {
    fieldErrors.code = e.message
    if (/频繁|Too many requests/i.test(e.message) && countdown.value <= 0) {
      startCountdown(60)
    }
  }
  finally {
    sendingCode.value = false
  }
}

async function submitConfirm() {
  clearAllErrors()
  const trimmed = (account.value || '').trim()
  let hasError = false
  if (!code.value || !code.value.trim()) {
    fieldErrors.code = t('errEmptyCode')
    hasError = true
  }
  if (!newPassword.value || newPassword.value.length < 6 || newPassword.value.length > 20) {
    fieldErrors.newPassword = t('errShortPwd')
    hasError = true
  }
  if (newPassword.value !== confirmPassword.value) {
    fieldErrors.confirmPassword = t('errMismatchPwd')
    hasError = true
  }
  if (hasError) return

  loading.value = true
  try {
    const path = stage.value === 'activate'
      ? '/api/v1/auth/activation/confirm'
      : '/api/v1/auth/password-reset/confirm'
    await api(path, {
      method: 'POST',
      silentError: true,
      body: JSON.stringify({
        email: trimmed,
        code: code.value.trim(),
        newPassword: newPassword.value,
        confirmPassword: confirmPassword.value
      })
    })
    statusBanner.value = stage.value === 'activate' ? t('msgActivated') : t('msgResetOk')
    password.value = newPassword.value
    stageHint.value = ''
    code.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
    stage.value = 'login'
  }
  catch (e) {
    fieldErrors.code = e.message
  }
  finally {
    loading.value = false
  }
}

/** 登录接口对未激活账号也返回「用户名或密码错误」。失败后按账号查一次，未设置密码则进入激活。 */
async function isUnactivatedAccount(trimmed) {
  try {
    const status = await api('/api/v1/auth/account-status', {
      method: 'POST',
      silentError: true,
      body: JSON.stringify({ email: trimmed })
    })
    return status && status.activated === false
  }
  catch {
    return false
  }
}

async function submitLogin() {
  clearAllErrors()
  statusBanner.value = ''
  deniedBanner.value = ''
  const input = requireAccountFilled()
  if (!input) return
  if (!password.value) {
    fieldErrors.password = t('phPassword')
    return
  }
  loading.value = true
  try {
    const body = input.includes('@')
      ? { email: input, password: password.value }
      : { username: input, password: password.value }
    const data = await api('/api/v1/auth/login', {
      method: 'POST',
      silentError: true,
      body: JSON.stringify(body)
    })
    setSession(data)
    const redirected = await completeOAuthRedirectIfNeeded()
    if (redirected) return
    // B 方案：管理台只给平台超管和租户管理员；业务系统 OAuth 登录（上面已跳走）不受影响
    let me = null
    try {
      me = await api('/api/v1/auth/me', { silentError: true })
    }
    catch {
      me = null
    }
    if (!hasConsoleAccess(me)) {
      clearAdminCaps()
      clearSession()
      password.value = ''
      deniedBanner.value = consoleDeniedText()
      return
    }
    deniedBanner.value = ''
    setAdminCaps(me)
    router.push('/')
  }
  catch (e) {
    if (await isUnactivatedAccount(input)) {
      enterActivateStage({ hint: t('activateUnactivatedHint') })
    }
    else {
      fieldErrors.password = e.message
    }
  }
  finally {
    loading.value = false
  }
}
</script>

<style scoped>
.signin {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: #f8f9fa;
  color: #202124;
  font-family: "Avenir Next", Avenir, "PingFang SC", "Hiragino Sans GB", sans-serif;
}
.top {
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 12px 0 16px;
}
.brand { display: flex; align-items: center; gap: 8px; color: #5f6368; font-size: 18px; }
.logo { height: 24px; width: auto; aspect-ratio: 719 / 897; object-fit: contain; display: block; flex: none; align-self: center; }
.lang-btn {
  height: 32px; padding: 0 10px; border: 0; border-radius: 16px; background: transparent;
  color: #1a73e8; font: inherit; font-weight: 500; cursor: pointer;
}
.lang-btn:hover { background: #e8f0fe; }
.stage {
  min-height: calc(100vh - 48px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px 16px;
}
.card {
  width: min(440px, 100%);
  padding: 28px 28px 24px;
  background: #fff;
  border-radius: 8px;
  box-shadow: 0 1px 2px rgba(60,64,67,.3), 0 1px 3px 1px rgba(60,64,67,.15);
}
.signin-title { margin: 0 0 8px; font-size: 22px; font-weight: 400; }
.signin-subtitle { margin: 0 0 20px; color: #5f6368; }
.account-chip {
  display: flex; align-items: center; gap: 8px; width: 100%; height: 40px;
  margin: 0 0 12px; padding: 0 12px 0 4px; border: 1px solid #dadce0; border-radius: 18px;
  background: #fff; color: #202124; font: inherit; cursor: pointer; text-align: left;
}
.account-chip:hover { background: #f8f9fa; }
.chip-avatar {
  width: 28px; height: 28px; border-radius: 50%; background: #1a73e8; color: #fff;
  display: inline-flex; align-items: center; justify-content: center; flex: none; font-weight: 500;
}
.chip-text { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

/* Google 式字段级红框与下方感叹号错误提示 */
.has-field-err :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 2px #d93025 inset !important;
}

.has-field-err :deep(.el-form-item__label) {
  color: #d93025 !important;
}

.console-denied {
  margin: 0 0 12px;
  font-size: 13.5px;
}
.g-field-error {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 6px;
  color: #d93025;
  font-size: 12.5px;
  line-height: 1.4;
}

.err-icon {
  width: 15px;
  height: 15px;
  flex-shrink: 0;
  margin-top: 1px;
}

.g-field-success {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 6px;
  margin-bottom: 10px;
  color: #137333;
  font-size: 12.5px;
  line-height: 1.4;
}

.g-field-info {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 0;
  margin-bottom: 14px;
  color: #0b57d0;
  font-size: 12.5px;
  line-height: 1.4;
}

.ok-icon {
  width: 15px;
  height: 15px;
  flex-shrink: 0;
  margin-top: 1px;
}

.pwd-form-item {
  margin-bottom: 8px !important;
}

.under-input-link {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 12px;
  margin: 0 0 24px -8px;
}

.g-inline-link {
  appearance: none;
  border: none;
  background: transparent;
  color: #1a73e8;
  font-size: 13.5px;
  font-weight: 500;
  padding: 4px 8px;
  margin-left: 0;
  border-radius: 6px;
  cursor: pointer;
}

.g-inline-link:hover {
  background: #e8f0fe;
}

.code-row {
  display: flex;
  gap: 8px;
  width: 100%;
}

.send-code-btn {
  flex-shrink: 0;
}

.g-form-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 24px;
}

.g-form-actions.right-only {
  justify-content: flex-end;
}

.g-secondary-btn {
  appearance: none;
  border: none;
  background: transparent;
  color: #1a73e8;
  font: inherit;
  font-size: 14px;
  font-weight: 500;
  padding: 8px 12px;
  border-radius: 4px;
  cursor: pointer;
}

.g-secondary-btn:hover {
  background: #e8f0fe;
}

.g-pill-submit {
  border-radius: 4px !important;
  padding-left: 16px !important;
  padding-right: 16px !important;
  background-color: #1a73e8 !important;
  border-color: #1a73e8 !important;
  font-weight: 500 !important;
}

.g-pill-submit:hover {
  background-color: #174ea6 !important;
  border-color: #174ea6 !important;
}

@media (max-width: 420px) {
  .card { padding: 24px 16px 20px; }
}
</style>
