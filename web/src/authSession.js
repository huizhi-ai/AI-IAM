const TOKEN_KEY = 'iam_access_token'
const REFRESH_TOKEN_KEY = 'iam_refresh_token'
const AUTH_CHANNEL_NAME = 'iam_auth_session_v1'
const REFRESH_LOCK_NAME = 'iam_auth_refresh_lock'

let memoryAccessToken = null
let refreshCookieMode = false
let refreshInFlight = null
let sessionVersion = 0
let authChannel = null

function ensureAuthChannel() {
  if (authChannel || typeof window === 'undefined' || typeof BroadcastChannel === 'undefined') {
    return authChannel
  }
  authChannel = new BroadcastChannel(AUTH_CHANNEL_NAME)
  if (typeof authChannel.unref === 'function') {
    authChannel.unref()
  }
  authChannel.onmessage = (event) => {
    const msg = event?.data
    if (!msg || typeof msg !== 'object') return
    if (msg.type === 'session-updated' && msg.accessToken) {
      applySessionLocal(msg)
    }
    else if (msg.type === 'session-cleared') {
      applyClearLocal()
    }
  }
  return authChannel
}

if (typeof window !== 'undefined') {
  ensureAuthChannel()
}

export function getToken() {
  return memoryAccessToken || sessionStorage.getItem(TOKEN_KEY) || localStorage.getItem(TOKEN_KEY)
}

export function getRefreshToken() {
  if (refreshCookieMode) {
    return null
  }
  return sessionStorage.getItem(REFRESH_TOKEN_KEY) || localStorage.getItem(REFRESH_TOKEN_KEY)
}

function writeBoth(key, value) {
  localStorage.setItem(key, value)
  sessionStorage.setItem(key, value)
}

function removeBoth(key) {
  localStorage.removeItem(key)
  sessionStorage.removeItem(key)
}

function applySessionLocal(loginData) {
  const access = loginData?.accessToken
  const cookieIssued = !!loginData?.refreshCookieIssued
  if (cookieIssued) {
    refreshCookieMode = true
    removeBoth(REFRESH_TOKEN_KEY)
  }
  if (access) {
    memoryAccessToken = access
    sessionVersion += 1
    if (cookieIssued) {
      sessionStorage.setItem(TOKEN_KEY, access)
      localStorage.removeItem(TOKEN_KEY)
    }
    else {
      writeBoth(TOKEN_KEY, access)
    }
  }
  if (!cookieIssued && loginData && Object.prototype.hasOwnProperty.call(loginData, 'refreshToken')) {
    const refresh = loginData.refreshToken
    if (refresh) {
      writeBoth(REFRESH_TOKEN_KEY, refresh)
    }
    else {
      removeBoth(REFRESH_TOKEN_KEY)
    }
  }
}

function applyClearLocal() {
  memoryAccessToken = null
  refreshCookieMode = false
  sessionVersion += 1
  removeBoth(TOKEN_KEY)
  removeBoth(REFRESH_TOKEN_KEY)
}

/**
 * 写入登录/续期/切换上下文会话：
 * - 当服务端返回 refreshCookieIssued=true（HttpOnly Cookie 模式）：
 *   1) refreshToken 绝不写入 localStorage / sessionStorage（并清除残留），彻底消除同域 XSS 窃取 14 天续期凭证；
 *   2) accessToken 仅保留在内存与 sessionStorage（不写入跨标签持久化 localStorage），并通过 BroadcastChannel 同步打开中的同源标签。
 * - 兼容未开启 Cookie 的旧服务端：仍按双存储回落。
 */
export function setSession(loginData) {
  applySessionLocal(loginData)
  const ch = ensureAuthChannel()
  if (ch && loginData?.accessToken && loginData?.refreshCookieIssued) {
    try {
      ch.postMessage({
        type: 'session-updated',
        accessToken: loginData.accessToken,
        refreshCookieIssued: true
      })
    }
    catch {
      // ignore broadcast errors
    }
  }
}

export function clearSession() {
  applyClearLocal()
  const ch = ensureAuthChannel()
  if (ch) {
    try {
      ch.postMessage({ type: 'session-cleared' })
    }
    catch {
      // ignore broadcast errors
    }
  }
}

/** 登录、续期、退出本身失败时不要再走续期，避免循环。 */
export function isAuthSessionEndpoint(path) {
  const p = String(path || '').split('?')[0]
  return p.endsWith('/api/v1/auth/login')
    || p.endsWith('/api/v1/auth/refresh')
    || p.endsWith('/api/v1/auth/logout')
    || p.endsWith('/auth/login')
    || p.endsWith('/auth/refresh')
    || p.endsWith('/auth/logout')
}

async function parseBody(res) {
  const text = await res.text()
  if (!text) {
    return { code: res.status, message: res.statusText, data: null }
  }
  try {
    return JSON.parse(text)
  }
  catch {
    return { code: res.status, message: text, data: null }
  }
}

function refreshFailed(reason) {
  const err = new Error(reason)
  err.name = 'RefreshError'
  return err
}

async function runWithCrossTabRefreshLock(fn) {
  const locks = typeof navigator !== 'undefined' ? navigator.locks : null
  if (locks && typeof locks.request === 'function') {
    return locks.request(REFRESH_LOCK_NAME, () => fn())
  }
  return fn()
}

/**
 * 调一次 POST /api/v1/auth/refresh（携带 credentials: 'include' 以便发送 HttpOnly Cookie）。
 * 并发调用共用同一个 in-flight Promise，并在浏览器中通过 Web Locks + BroadcastChannel 做跨标签单飞：
 * 若前一个标签刚完成续期并同步了新的 accessToken，则直接复用新会话，不再重放旧 Cookie。
 */
export async function refreshSession({ fetchImpl, withBaseFn, parseBodyFn, allowCookieRefresh = true } = {}) {
  if (refreshInFlight) {
    return refreshInFlight
  }
  const doFetch = fetchImpl || fetch
  const toUrl = withBaseFn || ((p) => p)
  const readBody = parseBodyFn || parseBody
  const startVersion = sessionVersion
  const startToken = getToken()
  refreshInFlight = runWithCrossTabRefreshLock(async () => {
    const currentToken = getToken()
    if (sessionVersion !== startVersion && currentToken && currentToken !== startToken) {
      return { accessToken: currentToken, refreshCookieIssued: refreshCookieMode }
    }
    const refreshToken = getRefreshToken()
    if (!refreshToken && !allowCookieRefresh) {
      throw refreshFailed('no refresh token')
    }
    const payload = refreshToken ? { refreshToken } : {}
    const res = await doFetch(toUrl('/api/v1/auth/refresh'), {
      method: 'POST',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
    const body = await readBody(res)
    if (!res.ok || (body.code && body.code !== 0) || !body.data?.accessToken) {
      // 并发标签如果落在服务端 40103 宽限期，再等待一次广播新 token，避免无谓清登。
      if (body?.code === 40103) {
        await new Promise((resolve) => setTimeout(resolve, 120))
        const syncedToken = getToken()
        if (sessionVersion !== startVersion && syncedToken && syncedToken !== startToken) {
          return { accessToken: syncedToken, refreshCookieIssued: refreshCookieMode }
        }
      }
      throw refreshFailed('refresh failed')
    }
    setSession(body.data)
    return body.data
  })
  try {
    return await refreshInFlight
  }
  finally {
    refreshInFlight = null
  }
}

/**
 * 非登录/续期/退出接口收到 401 时尝试续期。
 * 成功返回 true（调用方应重试原请求一次）；失败或不应续期时清掉登录态并返回 false。
 */
export async function recoverFromUnauthorized(path, { retried = false, fetchImpl, withBaseFn, parseBodyFn } = {}) {
  if (!retried && !isAuthSessionEndpoint(path)) {
    const hasLocalRefresh = !!getRefreshToken()
    const canTryCookie = refreshCookieMode || (typeof document !== 'undefined')
    if (hasLocalRefresh || canTryCookie) {
      try {
        await refreshSession({ fetchImpl, withBaseFn, parseBodyFn, allowCookieRefresh: canTryCookie })
        return true
      }
      catch {
        // 续期失败则清登录态
      }
    }
  }
  clearSession()
  return false
}

export function resetAuthSessionForTests() {
  memoryAccessToken = null
  refreshCookieMode = false
  refreshInFlight = null
  sessionVersion = 0
  if (authChannel) {
    try {
      authChannel.close()
    }
    catch {
      // ignore
    }
    authChannel = null
  }
}
