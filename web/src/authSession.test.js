import test, { afterEach, beforeEach } from 'node:test'
import assert from 'node:assert/strict'
import {
  clearSession,
  getRefreshToken,
  getToken,
  isAuthSessionEndpoint,
  recoverFromUnauthorized,
  resetAuthSessionForTests,
  setSession
} from './authSession.js'

function memoryStorage() {
  const map = new Map()
  return {
    getItem(key) {
      return map.has(key) ? map.get(key) : null
    },
    setItem(key, value) {
      map.set(String(key), String(value))
    },
    removeItem(key) {
      map.delete(String(key))
    },
    clear() {
      map.clear()
    }
  }
}

function jsonResponse(status, body) {
  return {
    ok: status >= 200 && status < 300,
    status,
    statusText: String(status),
    text: async () => JSON.stringify(body)
  }
}

function seedSession(access = 'access-old', refresh = 'refresh-old') {
  setSession({ accessToken: access, refreshToken: refresh })
}

let originalFetch

beforeEach(() => {
  globalThis.localStorage = memoryStorage()
  globalThis.sessionStorage = memoryStorage()
  resetAuthSessionForTests()
  originalFetch = globalThis.fetch
})

afterEach(() => {
  resetAuthSessionForTests()
  globalThis.fetch = originalFetch
})

test('setSession stores access and refresh in both storages in legacy mode; clearSession removes both', () => {
  setSession({ accessToken: 'access-1', refreshToken: 'refresh-1' })
  assert.equal(localStorage.getItem('iam_access_token'), 'access-1')
  assert.equal(sessionStorage.getItem('iam_access_token'), 'access-1')
  assert.equal(localStorage.getItem('iam_refresh_token'), 'refresh-1')
  assert.equal(sessionStorage.getItem('iam_refresh_token'), 'refresh-1')
  assert.equal(getToken(), 'access-1')
  assert.equal(getRefreshToken(), 'refresh-1')

  clearSession()
  assert.equal(localStorage.getItem('iam_access_token'), null)
  assert.equal(sessionStorage.getItem('iam_refresh_token'), null)
  assert.equal(getToken(), null)
  assert.equal(getRefreshToken(), null)
})

test('setSession with refreshCookieIssued keeps refresh out of web storage and avoids localStorage for access', () => {
  localStorage.setItem('iam_refresh_token', 'stale-refresh')
  localStorage.setItem('iam_access_token', 'stale-access')
  setSession({ accessToken: 'access-cookie', refreshToken: 'should-not-store', refreshCookieIssued: true })
  assert.equal(localStorage.getItem('iam_access_token'), null)
  assert.equal(localStorage.getItem('iam_refresh_token'), null)
  assert.equal(sessionStorage.getItem('iam_refresh_token'), null)
  assert.equal(sessionStorage.getItem('iam_access_token'), 'access-cookie')
  assert.equal(getToken(), 'access-cookie')
  assert.equal(getRefreshToken(), null)
})

test('setSession without refreshToken field keeps the existing refresh token', () => {
  setSession({ accessToken: 'access-1', refreshToken: 'refresh-1' })
  setSession({ accessToken: 'access-2' })
  assert.equal(getToken(), 'access-2')
  assert.equal(getRefreshToken(), 'refresh-1')
})

test('setSession with empty refreshToken clears the stored refresh token', () => {
  setSession({ accessToken: 'access-1', refreshToken: 'refresh-1' })
  setSession({ accessToken: 'access-2', refreshToken: null })
  assert.equal(getToken(), 'access-2')
  assert.equal(getRefreshToken(), null)
})

test('isAuthSessionEndpoint covers login, refresh and logout only', () => {
  assert.equal(isAuthSessionEndpoint('/api/v1/auth/login'), true)
  assert.equal(isAuthSessionEndpoint('/api/v1/auth/refresh'), true)
  assert.equal(isAuthSessionEndpoint('/api/v1/auth/logout?foo=1'), true)
  assert.equal(isAuthSessionEndpoint('/api/v1/auth/me'), false)
  assert.equal(isAuthSessionEndpoint('/api/v1/users'), false)
})

test('401 refresh is single-flight: concurrent calls share one refresh request and store rotated tokens', async () => {
  seedSession()
  let refreshCalls = 0
  const fetchImpl = async (url, init) => {
    refreshCalls += 1
    assert.equal(url, '/iam/api/v1/auth/refresh')
    assert.equal(init.credentials, 'include')
    assert.deepEqual(JSON.parse(init.body), { refreshToken: 'refresh-old' })
    await new Promise((resolve) => setTimeout(resolve, 10))
    return jsonResponse(200, {
      code: 0,
      data: { accessToken: 'access-new', refreshToken: 'refresh-new' }
    })
  }
  const withBaseFn = (p) => `/iam${p}`

  const [a, b] = await Promise.all([
    recoverFromUnauthorized('/api/v1/users', { fetchImpl, withBaseFn }),
    recoverFromUnauthorized('/api/v1/roles', { fetchImpl, withBaseFn })
  ])

  assert.equal(a, true)
  assert.equal(b, true)
  assert.equal(refreshCalls, 1)
  assert.equal(getToken(), 'access-new')
  assert.equal(getRefreshToken(), 'refresh-new')
})

test('cookie mode refreshes with empty body when refreshCookieIssued is true', async () => {
  setSession({ accessToken: 'access-old', refreshCookieIssued: true })
  let refreshCalls = 0
  const fetchImpl = async (url, init) => {
    refreshCalls += 1
    assert.equal(init.credentials, 'include')
    assert.deepEqual(JSON.parse(init.body), {})
    return jsonResponse(200, {
      code: 0,
      data: { accessToken: 'access-rotated', refreshCookieIssued: true }
    })
  }
  const ok = await recoverFromUnauthorized('/api/v1/users', { fetchImpl })
  assert.equal(ok, true)
  assert.equal(refreshCalls, 1)
  assert.equal(getToken(), 'access-rotated')
  assert.equal(localStorage.getItem('iam_access_token'), null)
})

test('retry once: already retried 401 clears session and does not call refresh', async () => {
  seedSession()
  let refreshCalls = 0
  const fetchImpl = async () => {
    refreshCalls += 1
    return jsonResponse(200, { code: 0, data: { accessToken: 'x' } })
  }

  const ok = await recoverFromUnauthorized('/api/v1/users', { retried: true, fetchImpl })

  assert.equal(ok, false)
  assert.equal(refreshCalls, 0)
  assert.equal(getToken(), null)
  assert.equal(getRefreshToken(), null)
})

test('refresh failure clears session and does not leave old tokens', async () => {
  seedSession()
  const fetchImpl = async () => jsonResponse(401, { code: 40100, message: 'Refresh token is invalid or expired' })

  const ok = await recoverFromUnauthorized('/api/v1/users', { fetchImpl })

  assert.equal(ok, false)
  assert.equal(getToken(), null)
  assert.equal(getRefreshToken(), null)
})

test('missing refresh token clears session and does not call refresh in non-cookie mode', async () => {
  setSession({ accessToken: 'access-only' })
  let refreshCalls = 0
  const fetchImpl = async () => {
    refreshCalls += 1
    return jsonResponse(200, {})
  }

  const ok = await recoverFromUnauthorized('/api/v1/users', { fetchImpl })

  assert.equal(ok, false)
  assert.equal(refreshCalls, 0)
  assert.equal(getToken(), null)
})

test('login, refresh and logout 401 do not attempt refresh and clear session', async () => {
  let refreshCalls = 0
  const fetchImpl = async () => {
    refreshCalls += 1
    return jsonResponse(200, {})
  }

  for (const path of ['/api/v1/auth/login', '/api/v1/auth/refresh', '/api/v1/auth/logout']) {
    seedSession()
    const ok = await recoverFromUnauthorized(path, { fetchImpl })
    assert.equal(ok, false, path)
    assert.equal(getToken(), null, path)
    assert.equal(getRefreshToken(), null, path)
  }
  assert.equal(refreshCalls, 0)
})

test('40103 rotated-grace recovers if another tab synced a new accessToken via setSession', async () => {
  setSession({ accessToken: 'access-old', refreshCookieIssued: true })
  const fetchImpl = async () => {
    // 模拟前一个标签页刚在并发竞争时完成了刷新并通过 BroadcastChannel 写入新 token
    setSession({ accessToken: 'access-from-sibling-tab', refreshCookieIssued: true })
    return jsonResponse(401, { code: 40103, message: 'Refresh token was just rotated' })
  }

  const ok = await recoverFromUnauthorized('/api/v1/users', { fetchImpl })
  assert.equal(ok, true)
  assert.equal(getToken(), 'access-from-sibling-tab')
})
