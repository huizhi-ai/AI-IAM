import { NAV_FOOT, NAV_SECTIONS, NAV_TOP } from './config/nav.js'

const ICONS = new Map(
  [...NAV_TOP, ...NAV_SECTIONS.flatMap((section) => section.items), ...NAV_FOOT].map((item) => [item.to, item.icon])
)

const ACCOUNT_ICON = '<path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/>'

/** 页面上能点到的说法。菜单名已经能搜，这里补按钮和标题里的词。 */
export const PAGE_KEYWORDS = [
  { id: 'profile', zh: '个人资料', en: 'Profile', text: '基本资料 显示姓名 手机号码 保存个人资料', action: 'account', pane: 'profile', access: 'any', groupZh: '账号', groupEn: 'Account' },
  { id: 'password', zh: '修改登录密码', en: 'Change password', text: '修改密码 更新登录密码 当前密码 新密码', action: 'account', pane: 'password', access: 'any', groupZh: '账号', groupEn: 'Account' },
  { id: 'create-user', zh: '开通用户', en: 'Create user', text: '用户开通与授权 用户与访问', to: '/users', access: 'tenant', groupZh: '用户与访问', groupEn: 'Users' },
  { id: 'edit-user', zh: '编辑资料', en: 'Edit details', text: '用户与访问 用户资料 外部 ID 钉钉 安全', to: '/users', access: 'tenant', groupZh: '用户与访问', groupEn: 'Users' },
  { id: 'add-dept', zh: '添加部门', en: 'Add department', text: 'IAM组织 组织', to: '/orgs', access: 'tenant', groupZh: 'IAM组织', groupEn: 'IAM org' },
  { id: 'import-ding', zh: '从钉钉导入', en: 'Import from DingTalk', text: 'IAM组织 组织 钉钉导入 待确认变更', to: '/orgs', access: 'platform', groupZh: 'IAM组织', groupEn: 'IAM org' },
  { id: 'create-role', zh: '新建角色', en: 'Create role', text: '角色 删除角色 数据范围', to: '/roles', access: 'tenant', groupZh: '角色', groupEn: 'Roles' },
  { id: 'edit-role', zh: '编辑资料', en: 'Edit details', text: '修改基础信息 修改角色', to: '/roles', access: 'tenant', groupZh: '角色', groupEn: 'Roles' },
  { id: 'register-app', zh: '新建产品', en: 'New app', text: '业务产品 注册新应用', to: '/apps', access: 'platform', groupZh: '业务产品', groupEn: 'Apps' },
  { id: 'create-client', zh: '新建客户端', en: 'Create client', text: 'OAuth 客户端', to: '/clients', access: 'tenant', groupZh: 'OAuth 客户端', groupEn: 'OAuth clients' },
  { id: 'create-agent', zh: 'AI 智能体', en: 'AI agents', text: '新建智能体 委托模式 MCP Agent', to: '/agents', access: 'tenant', groupZh: 'AI 智能体', groupEn: 'AI agents' },
  { id: 'issue-key', zh: '签发新密钥', en: 'Issue API key', text: '吊销密钥 API 密钥 Agent', to: '/agent-keys', access: 'tenant', groupZh: 'API 密钥', groupEn: 'API keys' },
  { id: 'diag-access', zh: '权限链路诊断', en: 'Access diagnostics', text: '链路诊断 MCP 排查 外部 ID', to: '/diagnostics', access: 'tenant', groupZh: '链路诊断', groupEn: 'Diagnostics' },
  { id: 'new-perm', zh: '新增权限码', en: 'New permission', text: '权限码 绑定接口', to: '/permissions', access: 'platform', groupZh: '权限码', groupEn: 'Permissions' },
  { id: 'new-package', zh: '新建套餐', en: 'New permission set', text: '权限套餐', to: '/permission-groups', access: 'platform', groupZh: '权限套餐', groupEn: 'Permission sets' },
  { id: 'create-tenant', zh: '新建租户', en: 'Create tenant', text: '租户', to: '/tenants', access: 'platform', groupZh: '租户', groupEn: 'Tenants' },
  { id: 'ding-sync', zh: '手动触发同步', en: 'Trigger sync', text: '钉钉组织 钉钉组织同步 定时同步', to: '/dingtalk-org-sync', access: 'platform', groupZh: '钉钉组织', groupEn: 'DingTalk org' },
  { id: 'audit-log', zh: '审计日志', en: 'Audit logs', text: '刷新日志', to: '/audit-logs', access: 'platform', groupZh: '审计日志', groupEn: 'Audit logs' }
]

function allowed(access, caps) {
  if (!access || access === 'any') return true
  if (access === 'platform') return !!caps?.platformAdmin
  if (access === 'tenant') return !!caps?.platformAdmin || !!caps?.tenantAdmin
  return true
}

function iconFor(item) {
  if (item.action === 'account') return ACCOUNT_ICON
  return ICONS.get(item.to) || ''
}

/** 按页面上的标题和按钮搜。一条结果也返回，不在这里跳转。 */
export function matchPageKeywords(query, lang, caps) {
  const q = String(query || '').trim().toLowerCase()
  if (!q) return []
  return PAGE_KEYWORDS.filter((item) => {
    if (!allowed(item.access, caps)) return false
    const hay = `${item.zh} ${item.en} ${item.text || ''}`.toLowerCase()
    return hay.includes(q)
  }).map((item) => ({
    key: `page:${item.id}`,
    kind: 'page',
    action: item.action || '',
    pane: item.pane || '',
    to: item.to || '',
    label: lang === 'en' ? item.en : item.zh,
    group: lang === 'en' ? item.groupEn : item.groupZh,
    icon: iconFor(item),
    keepQuery: false
  }))
}
