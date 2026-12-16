/**
 * B 方案：IAM 管理台只给平台超管和租户管理员（tenant.admin）。
 * 新后端在 /auth/me 返回 consoleAccess；老后端没有该字段时按 platformAdmin || tenantAdmin 判断。
 * 业务系统的 OAuth 登录（/login?client_id=...）不走这里，任何人都能登录业务系统。
 */
export const CONSOLE_DENIED_MESSAGE = '无权限登录 IAM 管理端'
export const CONSOLE_DENIED_MESSAGE_EN = 'You do not have permission to sign in to the IAM console'
/** 被拒后跳回登录页时带的 query 标记。 */
export const CONSOLE_DENIED_QUERY = 'denied'

export function hasConsoleAccess(me) {
  if (!me) return false
  if (typeof me.consoleAccess === 'boolean') return me.consoleAccess
  return !!me.platformAdmin || !!me.tenantAdmin
}

/** 测试用「删除用户」按钮：后端开关打开且当前是平台超管（后端已合并在 userHardDeleteEnabled 里）。 */
export function canHardDeleteUsers(me) {
  return !!me?.userHardDeleteEnabled && !!me?.platformAdmin
}
