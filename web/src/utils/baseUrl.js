/**
 * 部署前缀（base）工具：管理台走网关时挂在 /iam/ 之类的前缀下。
 *
 * base 在打包时由 VITE_BASE 决定（见 vite.config.js），运行时从 import.meta.env.BASE_URL 读取；
 * 本地开发不设置时为 '/'，所有函数都原样返回，行为和以前一致。
 */

/** 规范成 '/' 或 '/xxx/' 形式：补开头和结尾的斜杠，去掉多余斜杠。 */
export function normalizeBase(base) {
  const raw = String(base ?? '').trim()
  if (!raw || raw === '/' || raw === '.' || raw === './') return '/'
  const trimmed = raw.replace(/^\/+|\/+$/g, '')
  return trimmed ? `/${trimmed}/` : '/'
}

function isAbsoluteUrl(path) {
  // http://、https://、//host、data:、blob: 等不是站内路径，不加前缀
  return /^([a-z][a-z\d+\-.]*:|\/\/)/i.test(path)
}

/**
 * 给站内绝对路径加上 base：'/api/v1/x' -> '/iam/api/v1/x'。
 * 幂等：已经带 base 的路径不会再加一遍；完整 URL 和相对路径原样返回。
 */
export function joinBase(base, path) {
  const b = normalizeBase(base)
  const p = String(path ?? '')
  if (b === '/' || !p.startsWith('/') || isAbsoluteUrl(p)) return p
  const prefix = b.slice(0, -1) // '/iam'
  if (p === prefix || p.startsWith(b) || p.startsWith(`${prefix}?`) || p.startsWith(`${prefix}#`)) {
    return p
  }
  return prefix + p
}

/** 去掉 base，得到应用内路径：'/iam/login' -> '/login'，'/iam' -> '/'。不带 base 的原样返回。 */
export function stripBase(base, pathname) {
  const b = normalizeBase(base)
  const p = String(pathname ?? '')
  if (b === '/') return p || '/'
  const prefix = b.slice(0, -1)
  if (p === prefix) return '/'
  if (p.startsWith(b)) return p.slice(prefix.length)
  return p
}

const env = import.meta.env || {}

/** 当前构建的 base，'/' 或 '/iam/' 这种形式。 */
export const APP_BASE = normalizeBase(env.BASE_URL)

/** 按当前构建的 base 给路径加前缀。 */
export function withBase(path) {
  return joinBase(APP_BASE, path)
}

/** 按当前构建的 base 去掉前缀。 */
export function withoutBase(pathname) {
  return stripBase(APP_BASE, pathname)
}
