/**
 * 后台左侧导航。概览单独放在分组上面；分组可以收起。
 * access: any=登录即可（保留取值，当前没有页面使用）| tenant=平台超管或租户管理员 | platform=仅平台超管
 * B 方案：管理台只给平台超管和租户管理员，概览、发布说明也改为 tenant。
 * tenantScoped: 页面数据跟着头部所选租户走，才显示「当前租户」横幅
 * icon 是 24x24 viewBox 下的 SVG path 片段。
 */
export const NAV_TOP = [
  { to: '/', exact: true, access: 'tenant', tenantScoped: true, zh: '概览', en: 'Overview', icon: '<rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/>' }
]

export const NAV_SECTIONS = [
  {
    zh: '资源', en: 'Resources', open: true,
    items: [
      { to: '/dingtalk-org-sync', access: 'platform', tenantScoped: true, zh: '钉钉组织', en: 'DingTalk org', icon: '<path d="M21 12a9 9 0 0 1-15.5 6.2M3 12a9 9 0 0 1 15.5-6.2"/><path d="M3 20v-5h5M21 4v5h-5"/>' },
      { to: '/orgs', access: 'tenant', tenantScoped: true, zh: 'IAM组织', en: 'IAM org', icon: '<rect x="9" y="2" width="6" height="5" rx="1"/><rect x="2" y="17" width="6" height="5" rx="1"/><rect x="16" y="17" width="6" height="5" rx="1"/><path d="M12 7v5M5 17v-2.5h14V17"/>' },
      { to: '/apps', access: 'tenant', tenantScoped: true, zh: '业务产品', en: 'Apps', icon: '<path d="M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16z"/>' },
      { to: '/clients', access: 'tenant', tenantScoped: true, zh: 'OAuth 客户端', en: 'OAuth clients', icon: '<rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8M12 17v4"/>' },
      { to: '/agents', access: 'tenant', tenantScoped: true, zh: 'AI 智能体', en: 'AI agents', icon: '<rect x="4" y="6" width="16" height="12" rx="3"/><circle cx="9" cy="12" r="1.5"/><circle cx="15" cy="12" r="1.5"/><path d="M12 2v4M8 20h8"/>' },
      { to: '/agent-keys', access: 'tenant', tenantScoped: true, zh: 'API 密钥', en: 'API keys', icon: '<circle cx="7.5" cy="15.5" r="5.5"/><path d="M21 2l-9.6 9.6M15.5 7.5l3 3"/>' },
      { to: '/diagnostics', access: 'tenant', tenantScoped: true, zh: '链路诊断', en: 'Diagnostics', icon: '<path d="M12 22c5.523 0 10-4.477 10-10S17.523 2 12 2 2 6.477 2 12s4.477 10 10 10z"/><path d="m9 12 2 2 4-4"/>' }
    ]
  },
  {
    zh: '授权', en: 'Authorization', open: true,
    items: [
      { to: '/users', access: 'tenant', tenantScoped: true, zh: '用户与访问', en: 'Users', icon: '<path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/>' },
      { to: '/roles', access: 'tenant', tenantScoped: true, zh: '角色', en: 'Roles', icon: '<path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/>' }
    ]
  },
  {
    zh: '定义', en: 'Definitions', open: true,
    items: [
      { to: '/tenants', access: 'platform', zh: '租户', en: 'Tenants', icon: '<path d="M3 21h18M5 21V7l8-4v18M19 21V11l-6-4"/>' },
      { to: '/permissions', access: 'platform', zh: '权限码', en: 'Permissions', icon: '<path d="M21 2l-2 2m-7.61 7.61a5.5 5.5 0 1 1-7.78 7.78 5.5 5.5 0 0 1 7.78-7.78zm0 0L15.5 7.5m0 0l3 3L22 7l-3-3m-3.5 3.5L19 4"/>' },
      { to: '/permission-groups', access: 'platform', zh: '权限套餐', en: 'Permission sets', icon: '<path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/>' }
    ]
  },
  {
    zh: '记录', en: 'Activity', open: true,
    items: [
      { to: '/audit-logs', access: 'platform', zh: '审计日志', en: 'Audit logs', icon: '<path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><path d="M14 2v6h6M16 13H8M16 17H8M10 9H8"/>' }
    ]
  }
]

export const NAV_FOOT = [
  { to: '/release-notes', access: 'tenant', zh: '发布说明', en: 'Release notes', icon: '<path d="M7 3h7l5 5v13H7z"/><path d="M14 3v5h5M9 13h6M9 17h6"/>' }
]

const NAV_ALL = [...NAV_TOP, ...NAV_SECTIONS.flatMap((s) => s.items), ...NAV_FOOT]

export function findNavItem(path) {
  for (const s of NAV_SECTIONS) {
    const hit = s.items.find((i) => (i.exact ? i.to === path : path === i.to || path.startsWith(`${i.to}/`)))
    if (hit) return { section: s, item: hit }
  }
  const loose = NAV_ALL.find((i) => (i.exact ? i.to === path : path === i.to || path.startsWith(`${i.to}/`)))
  if (loose) return { section: null, item: loose }
  return null
}

/** 当前页的数据是否只属于头部所选租户。 */
export function isTenantScopedPath(path) {
  return !!findNavItem(path)?.item?.tenantScoped
}

function canAccess(access, { platformAdmin, tenantAdmin }) {
  if (!access || access === 'any') return true
  if (access === 'platform') return !!platformAdmin
  if (access === 'tenant') return !!platformAdmin || !!tenantAdmin
  return true
}

/** 按登录能力过滤侧栏；空分组不展示。 */
export function filterNavSections(sections, caps) {
  return (sections || [])
    .map((s) => ({ ...s, items: (s.items || []).filter((i) => canAccess(i.access, caps)) }))
    .filter((s) => s.items.length > 0)
}

export function filterNavItems(items, caps) {
  return (items || []).filter((i) => canAccess(i.access, caps))
}
