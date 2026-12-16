import { createRouter, createWebHistory } from 'vue-router'
import { api, clearSession, getToken } from './api'
import { refreshSession } from './authSession'
import { withBase } from './utils/baseUrl'
// ApiError.status === 401 时才清登录态（见 ensureAdminCaps）
import { adminCaps, canAccessNav, clearAdminCaps, setAdminCaps } from './authCaps'
import { findNavItem } from './config/nav'
import { CONSOLE_DENIED_QUERY } from './utils/consoleAccess.js'
import AdminLayout from './layouts/AdminLayout.vue'

const Login = () => import('./views/Login.vue')
const Home = () => import('./views/Home.vue')
const Tenants = () => import('./views/Tenants.vue')
const Orgs = () => import('./views/Orgs.vue')
const DingTalkOrgSync = () => import('./views/DingTalkOrgSync.vue')
const Apps = () => import('./views/Apps.vue')
const Permissions = () => import('./views/Permissions.vue')
const PermissionGroups = () => import('./views/PermissionGroups.vue')
const Roles = () => import('./views/Roles.vue')
const Users = () => import('./views/Users.vue')
const Clients = () => import('./views/Clients.vue')
const Agents = () => import('./views/Agents.vue')
const AgentKeys = () => import('./views/AgentKeys.vue')
const Diagnostics = () => import('./views/Diagnostics.vue')
const AuditLogs = () => import('./views/AuditLogs.vue')
const ReleaseNotes = () => import('./views/ReleaseNotes.vue')

const router = createRouter({
  // 部署在网关前缀（如 /iam/）下时，路由也挂在同一前缀下；本地开发 BASE_URL 为 '/'
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/login', component: Login },
    {
      path: '/',
      component: AdminLayout,
      children: [
        { path: '', component: Home },
        { path: 'tenants', component: Tenants },
        { path: 'orgs', component: Orgs },
        { path: 'dingtalk-org-sync', component: DingTalkOrgSync },
        { path: 'apps', component: Apps },
        { path: 'permissions', component: Permissions },
        { path: 'permission-groups', component: PermissionGroups },
        { path: 'roles', component: Roles },
        { path: 'permission-matrix', redirect: '/roles' },
        { path: 'users', component: Users },
        { path: 'clients', component: Clients },
        { path: 'agents', component: Agents },
        { path: 'agent-keys', component: AgentKeys },
        { path: 'diagnostics', component: Diagnostics },
        { path: 'audit-logs', component: AuditLogs },
        { path: 'account', redirect: '/' },
        { path: 'release-notes', component: ReleaseNotes }
      ]
    }
  ]
})

import { syncDocumentTitle } from './i18n'

async function ensureAdminCaps() {
  if (adminCaps.value.loaded) return true
  try {
    const me = await api('/api/v1/auth/me')
    setAdminCaps(me)
    return true
  }
  catch (err) {
    clearAdminCaps()
    // 仅 401 清登录态；网络抖动等不强制登出（api 在 401 时也会清 session）
    if (err?.status === 401 || !getToken()) {
      clearSession()
    }
    return false
  }
}

/** 非管理员：清掉本地登录态（不调 logout，避免连带吊销业务系统的会话），回登录页并提示。 */
function denyConsole() {
  clearAdminCaps()
  clearSession()
  return { path: '/login', query: { [CONSOLE_DENIED_QUERY]: '1' } }
}

router.beforeEach(async (to) => {
  const isAuthBlock = !!(to.query.retry || to.query[CONSOLE_DENIED_QUERY])
  if (!getToken() && (to.path !== '/login' || !isAuthBlock)) {
    try {
      await refreshSession({ withBaseFn: withBase })
    }
    catch {
      if (to.path !== '/login') {
        return '/login'
      }
    }
  }
  if (to.path === '/login' && getToken() && !to.query.client_id && !to.query.retry && !to.query[CONSOLE_DENIED_QUERY]) {
    return '/'
  }
  if (to.path === '/login' || !getToken()) {
    return true
  }
  // B 方案：管理台所有页面都要求平台超管或租户管理员（含会话恢复：刷新页面、旧 token）
  // 拉 /auth/me 失败（如网络抖动）且 token 仍在：带 retry 回登录页，避免 / 与 /login 之间来回跳
  if (!(await ensureAdminCaps())) return getToken() ? { path: '/login', query: { retry: '1' } } : '/login'
  if (!adminCaps.value.consoleAccess) return denyConsole()
  const hit = findNavItem(to.path)
  const access = hit?.item?.access || 'tenant'
  if (!canAccessNav(access)) return to.path === '/' ? denyConsole() : '/'
  return true
})

router.afterEach((to) => {
  syncDocumentTitle(to.path === '/login')
})

export default router
