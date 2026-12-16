import { isSystemAccount } from './userAccount.js'

/**
 * 测试用「删除用户」的纯函数。按钮只在后端开关打开且是平台超管时出现（见 consoleAccess.canHardDeleteUsers）；
 * 这里再判断单行：系统账号、自己、没有邮箱的账号不能删（后端同样拒绝）。
 */
export function hardDeleteBlockReason(row, me) {
  if (!row) return '用户不存在'
  if (isSystemAccount(row)) return '系统账号不能删除'
  if (me?.id && row.id === me.id) return '不能删除自己的账号'
  if (!String(row.email || '').trim()) return '该账号没有邮箱，无法二次确认'
  return ''
}

/** 二次确认：必须逐字输入目标邮箱（只去掉首尾空格）。 */
export function confirmEmailMatches(input, email) {
  const expected = String(email || '').trim()
  return !!expected && String(input ?? '').trim() === expected
}
