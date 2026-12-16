import { ElMessage } from 'element-plus'
import { localizeError } from './i18n'
import { withBase } from './utils/baseUrl'
import { getToken, recoverFromUnauthorized } from './authSession'

export { clearSession, getRefreshToken, getToken, setSession } from './authSession'

export function getTenantId() {
  return localStorage.getItem('iam_tenant_id')
}

export function setTenantId(id) {
  if (id) {
    localStorage.setItem('iam_tenant_id', id)
  }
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

export class ApiError extends Error {
  constructor(message, status) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

/**
 * 发请求并返回完整响应体 {code, message, data, ...}；失败时抛出已本地化的 ApiError。
 * path 写后端原始路径（如 /api/v1/users）；走网关打包时会自动加上部署前缀（如 /iam）。
 * 非登录/续期/退出接口遇到 401 时，先用刷新令牌续一次期并重试原请求；续期失败再清登录态并回登录页。
 */
async function request(path, options = {}, { retried = false } = {}) {
  const headers = { ...(options.headers || {}) }
  if (options.body && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json'
  }
  const token = getToken()
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  const res = await fetch(withBase(path), {
    ...options,
    credentials: options.credentials || 'include',
    headers
  })
  const body = await parseBody(res)
  const method = String(options.method || 'GET').toUpperCase()
  if (res.status === 401) {
    if (await recoverFromUnauthorized(path, { retried, withBaseFn: withBase, parseBodyFn: parseBody })) {
      return request(path, options, { retried: true })
    }
    if (!String(path).includes('/api/v1/auth/login')) {
      window.location.assign(withBase('/login'))
      throw new ApiError(localizeError(body.message || 'Not authenticated or token expired'), 401)
    }
    throw new ApiError(localizeError(body.message || '用户名或密码错误'), 401)
  }
  if (!res.ok || (body.code && body.code !== 0)) {
    const message = localizeError(body.message || `HTTP ${res.status}`)
    if (method !== 'GET' && !options.silentError) {
      ElMessage.error(message)
    }
    throw new ApiError(message, res.status)
  }
  return body
}

export async function api(path, options = {}) {
  return (await request(path, options)).data
}

/**
 * 分页列表：后端在 data（当前页数组）旁边返回 total。
 * 老后端没有 total 时为 null，调用方自行退回「有下一页就能翻」的旧逻辑。
 */
export async function apiPage(path, options = {}) {
  const body = await request(path, options)
  return { items: body.data || [], total: typeof body.total === 'number' ? body.total : null }
}
