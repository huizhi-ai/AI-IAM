import { ref } from 'vue'
import { canHardDeleteUsers, hasConsoleAccess } from './utils/consoleAccess.js'

/** 与后端 /auth/me 的 platformAdmin / tenantAdmin 对齐，供侧栏与路由守卫共用。 */
export const adminCaps = ref({
  platformAdmin: false,
  tenantAdmin: false,
  consoleAccess: false,
  userHardDelete: false,
  loaded: false
})

export function setAdminCaps(me) {
  const consoleAccess = hasConsoleAccess(me)
  adminCaps.value = {
    platformAdmin: !!me?.platformAdmin,
    // 在任一租户是 tenant.admin 就能看租户级页面（具体租户由头部下拉 / 后端按租户校验）
    tenantAdmin: !!me?.tenantAdmin || !!me?.platformAdmin || consoleAccess,
    consoleAccess,
    userHardDelete: canHardDeleteUsers(me),
    loaded: true
  }
}

export function clearAdminCaps() {
  adminCaps.value = { platformAdmin: false, tenantAdmin: false, consoleAccess: false, userHardDelete: false, loaded: false }
}

export function canAccessNav(access) {
  if (!access || access === 'any') return true
  if (access === 'platform') return adminCaps.value.platformAdmin
  if (access === 'tenant') return adminCaps.value.platformAdmin || adminCaps.value.tenantAdmin
  return true
}
