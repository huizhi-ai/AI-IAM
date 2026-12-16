/**
 * 账号类型相关的纯函数（V21 起后端 UserResponse 带 userType：HUMAN / SYSTEM）。
 * 老后端没有 userType 时一律按真人账号（HUMAN）处理，界面保持原样。
 */

export const USER_TYPE_SYSTEM = 'SYSTEM'
export const USER_TYPE_HUMAN = 'HUMAN'
export const PLATFORM_ADMIN_ROLE = 'platform.admin'

export const SYSTEM_ACCOUNT_TIPS = {
  badge: '系统账号',
  badgeTitle: '非真人系统管理员账号：只能用用户名和密码登录，不能停用或降级',
  disable: '系统账号不能停用',
  removePlatformAdmin: '系统账号的 platform.admin 不能移除',
  dingtalk: '系统账号只能用用户名和密码登录，不能绑定钉钉',
  username: '系统账号的用户名由部署配置决定，不能修改'
}

const SYSTEM_ACCOUNT_TIPS_EN = {
  badge: 'System account',
  badgeTitle: 'Non-human system admin. Signs in with username and password. Cannot be disabled or downgraded.',
  disable: 'System accounts cannot be disabled',
  removePlatformAdmin: 'platform.admin cannot be removed from a system account',
  dingtalk: 'System accounts sign in with username and password and cannot link DingTalk',
  username: 'The username comes from deployment config and cannot be changed'
}

export function systemAccountTips(isEn) {
  return isEn ? SYSTEM_ACCOUNT_TIPS_EN : SYSTEM_ACCOUNT_TIPS
}

/** 缺失 / 空 / 未知值都按 HUMAN；只有明确的 SYSTEM 才是系统账号。 */
export function userTypeOf(user) {
  const raw = String(user?.userType || '').trim().toUpperCase()
  return raw === USER_TYPE_SYSTEM ? USER_TYPE_SYSTEM : USER_TYPE_HUMAN
}

export function isSystemAccount(user) {
  return userTypeOf(user) === USER_TYPE_SYSTEM
}

/** 展示名：displayName → username → email；系统账号可能没有邮箱。 */
export function userLabel(user) {
  const pick = [user?.displayName, user?.username, user?.email].find((v) => String(v || '').trim())
  return pick ? String(pick).trim() : '—'
}

/** 第二行：有邮箱显示邮箱，没有邮箱时退回 @用户名。 */
export function userSubline(user) {
  const email = String(user?.email || '').trim()
  if (email) return email
  const username = String(user?.username || '').trim()
  return username ? `@${username}` : ''
}

/** 系统账号在租户级（无应用）上下文里的 platform.admin 勾选框要锁住，防止误移除。 */
export function isLockedRole(user, roleCode, appCode) {
  return isSystemAccount(user) && !appCode && String(roleCode || '').trim().toLowerCase() === PLATFORM_ADMIN_ROLE
}
