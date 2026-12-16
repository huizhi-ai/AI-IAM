import { computed, ref } from 'vue'
import { withoutBase } from './utils/baseUrl'

const LANG_KEY = 'iam_ui_lang'
export const lang = ref(localStorage.getItem(LANG_KEY) || 'zh')

export function setLang(next) {
  lang.value = next === 'en' ? 'en' : 'zh'
  localStorage.setItem(LANG_KEY, lang.value)
  syncDocumentTitle()
}

export const productName = computed(() => (lang.value === 'en' ? 'IAM' : 'IAM'))

export function syncDocumentTitle(isLoginPage = false) {
  if (typeof document !== 'undefined') {
    const name = productName.value
    if (isLoginPage || withoutBase(window.location?.pathname) === '/login') {
      document.title = lang.value === 'en' ? `Sign in · ${name}` : `登录 · ${name}`
      return
    }
    document.title = name
  }
}

syncDocumentTitle()

export function toggleLang() {
  setLang(lang.value === 'zh' ? 'en' : 'zh')
}

export const isEn = computed(() => lang.value === 'en')

export function tx(zh, en) {
  return lang.value === 'en' ? en : zh
}

/**
 * 统一将后端返回的常见中/英文业务错误消息翻译为当前界面所选语言，
 * 确保中文模式下全中文提示、英文模式下全英文提示。
 */
const ERROR_MAP = [
  {
    match: /Too many requests; please try again later/i,
    zh: '发送验证码过于频繁，请稍后再试（默认间隔 60 秒）',
    en: 'Too many requests; please try again later'
  },
  {
    match: /Mail service is not configured/i,
    zh: '邮件服务尚未配置（请在环境变量中配置 MAIL_USERNAME 与 MAIL_PASSWORD）',
    en: 'Mail service is not configured (set MAIL_USERNAME and MAIL_PASSWORD)'
  },
  {
    match: /Account already activated; please sign in or reset password/i,
    zh: '该账号已激活并设置过密码，请直接登录或使用「重置密码」',
    en: 'Account already activated; please sign in or reset password'
  },
  {
    match: /Account already activated/i,
    zh: '该账号已激活，请直接登录',
    en: 'Account already activated'
  },
  {
    match: /Account is not activated; please complete activation first/i,
    zh: '该账号尚未激活，请先在「首次激活」中设置初始密码',
    en: 'Account is not activated; please complete activation first'
  },
  {
    match: /Invalid or expired verification code/i,
    zh: '邮箱验证码无效或已过期，请重新获取',
    en: 'Invalid or expired verification code'
  },
  {
    match: /User not found/i,
    zh: '未找到该账号（请确认邮箱或用户名已在系统中登记）',
    en: 'User not found'
  },
  {
    match: /User is disabled/i,
    zh: '该账号已被停用，请联系管理员',
    en: 'User is disabled'
  },
  {
    match: /用户名或密码错误|Unauthorized/i,
    zh: '密码不正确，请重试或点击下方「忘记密码？」重置',
    en: 'Wrong password. Try again or click "Forgot password?" to reset it.'
  },
  {
    match: /当前密码不正确|Current password is incorrect/i,
    zh: '当前密码不正确',
    en: 'Current password is incorrect'
  },
  {
    match: /不能停用最后一个有效的平台超级管理员|不能移除最后一个有效平台超级管理员/,
    zh: (m) => m.input,
    en: 'This is the last active platform super admin; grant platform.admin to another account first'
  },
  {
    match: /^不能停用自己的账号$/,
    zh: '不能停用自己的账号',
    en: 'You cannot disable your own account'
  },
  {
    match: /^不能移除自己的 (platform\.admin|tenant\.admin)/,
    zh: (m) => m.input,
    en: (m) => `You cannot remove your own ${m[1]}; ask another admin`
  },
  {
    match: /是系统账号/,
    zh: (m) => m.input,
    en: 'This is a system account: it cannot be disabled, demoted, renamed or bound to DingTalk'
  },
  {
    match: /系统账号只能用用户名和密码登录/,
    zh: '系统账号只能用用户名和密码登录',
    en: 'System accounts can only sign in with username and password'
  },
  {
    match: /Platform admin required/i,
    zh: '此操作需要平台超级管理员权限（platform.admin）',
    en: 'Platform admin required'
  },
  {
    match: /Access to this tenant is denied/i,
    zh: '无权访问或管理该租户',
    en: 'Access to this tenant is denied'
  },
  {
    match: /Not authenticated or token expired/i,
    zh: '登录状态已失效或未认证，请重新登录',
    en: 'Not authenticated or token expired'
  },
  {
    match: /Token has been revoked/i,
    zh: '登录凭证已注销，请重新登录',
    en: 'Token has been revoked'
  },
  {
    match: /Email already exists/i,
    zh: '该邮箱已被占用',
    en: 'Email already exists'
  },
  {
    match: /Username already exists/i,
    zh: '该用户名已被占用',
    en: 'Username already exists'
  },
  {
    match: /Tenant code already exists/i,
    zh: '租户编码已存在',
    en: 'Tenant code already exists'
  },
  {
    match: /^Org unit code already exists$/i,
    zh: '部门编码已存在',
    en: 'Department code already exists'
  },
  {
    match: /^Cannot create an org unit under a disabled parent$/i,
    zh: '上级部门已停用，不能在下面新建部门',
    en: 'Cannot add a department under a disabled parent'
  },
  {
    match: /^Cannot enable an org unit while its parent is disabled; enable the parent first$/i,
    zh: '上级部门仍是停用状态，请先启用上级',
    en: 'Cannot enable this department while its parent is disabled. Enable the parent first.'
  },
  {
    match: /^Cannot move an org unit under a disabled parent$/i,
    zh: '不能移到已停用的部门下面',
    en: 'Cannot move a department under a disabled parent'
  },
  {
    match: /^Cannot add members to a disabled org unit$/i,
    zh: '部门已停用，不能加人',
    en: 'This department is disabled and cannot take new members'
  },
  {
    match: /^An org unit cannot be its own parent$/i,
    zh: '部门不能把自己设为上级',
    en: 'A department cannot be its own parent'
  },
  {
    match: /^An org unit cannot be moved under its own descendant$/i,
    zh: '不能把部门移到自己的下级下面',
    en: 'A department cannot be moved under its own child'
  },
  {
    match: /^Org unit not found$/i,
    zh: '部门不存在',
    en: 'Department not found'
  },
  {
    match: /^User is not a member of this org unit$/i,
    zh: '该用户不在这个部门里',
    en: 'This user is not in this department'
  },
  {
    match: /^App code already exists$/i,
    zh: '产品编码已存在',
    en: 'App code already exists'
  },
  {
    match: /^Role code already exists$/i,
    zh: '角色编码已存在',
    en: 'Role code already exists'
  },
  {
    match: /^Permission code already exists$/i,
    zh: '权限码已存在',
    en: 'Permission code already exists'
  },
  {
    match: /^Permission group code already exists$/i,
    zh: '套餐编码已存在',
    en: 'Permission set code already exists'
  },
  {
    match: /^clientId already exists$/i,
    zh: '客户端 ID 已存在',
    en: 'Client ID already exists'
  },
  {
    match: /^Resource already exists or unique constraint violated$/i,
    zh: '与已有记录重复',
    en: 'That value is already in use'
  },
  {
    match: /^external id already bound to another user$/i,
    zh: '该外部 ID 已绑定其他用户',
    en: 'This external ID is already bound to another user'
  },
  {
    match: /^external id already bound$/i,
    zh: '该外部 ID 已绑定',
    en: 'This external ID is already bound'
  },
  {
    match: /^external id not bound$/i,
    zh: '外部 ID 尚未绑定',
    en: 'External ID is not bound'
  },
  {
    match: /^App not found$/i,
    zh: '业务产品不存在',
    en: 'App not found'
  },
  {
    match: /^Role not found: (.+)$/i,
    zh: (m) => `角色不存在：${m[1]}`,
    en: (m) => `Role not found: ${m[1]}`
  },
  {
    match: /^Role not found$/i,
    zh: '角色不存在',
    en: 'Role not found'
  },
  {
    match: /^Permission not found: (.+)$/i,
    zh: (m) => `找不到权限码：${m[1]}`,
    en: (m) => `Permission not found: ${m[1]}`
  },
  {
    match: /^Permission not found$/i,
    zh: '权限码不存在',
    en: 'Permission not found'
  },
  {
    match: /^Permission group not found: (.+)$/i,
    zh: (m) => `权限套餐不存在：${m[1]}`,
    en: (m) => `Permission set not found: ${m[1]}`
  },
  {
    match: /^Permission group not found$/i,
    zh: '权限套餐不存在',
    en: 'Permission set not found'
  },
  {
    match: /^Permission\/scope not found: (.+)$/i,
    zh: (m) => `找不到权限码：${m[1]}`,
    en: (m) => `Permission not found: ${m[1]}`
  },
  {
    match: /^Tenant not found$/i,
    zh: '租户不存在',
    en: 'Tenant not found'
  },
  {
    match: /^Client not found$/i,
    zh: 'OAuth 客户端不存在',
    en: 'OAuth client not found'
  },
  {
    match: /^Agent API key not found$/i,
    zh: 'API 密钥不存在',
    en: 'API key not found'
  },
  {
    match: /^User is not a member of this tenant$/i,
    zh: '该用户不是这个租户的成员',
    en: 'This user is not a member of this tenant'
  },
  {
    match: /^user is not an active member of this tenant$/i,
    zh: '该用户不是这个租户的有效成员',
    en: 'This user is not an active member of this tenant'
  },
  {
    match: /^Not allowed to operate on this user$/i,
    zh: '不能操作这个用户',
    en: 'Not allowed to operate on this user'
  },
  {
    match: /^Cannot remove base user role while other app roles remain$/i,
    zh: '还有其他应用角色时，不能去掉基础用户角色',
    en: 'Cannot remove the base user role while other app roles remain'
  },
  {
    match: /^Permission cannot be bound to a tenant role: (.+)$/i,
    zh: (m) => `这个权限码不能授给租户角色：${m[1]}`,
    en: (m) => `This permission cannot be granted to a tenant role: ${m[1]}`
  },
  {
    match: /^Permission cannot be added to a permission group: (.+)$/i,
    zh: (m) => `这个权限码不能放进权限套餐：${m[1]}`,
    en: (m) => `This permission cannot be added to a permission set: ${m[1]}`
  },
  {
    match: /^Role cannot include itself$/i,
    zh: '角色不能包含自己',
    en: 'A role cannot include itself'
  },
  {
    match: /^Role include cycle$/i,
    zh: '角色包含关系形成了循环',
    en: 'Role includes would form a cycle'
  },
  {
    match: /^kind must be SCOPE, API, MENU, or BUTTON$/i,
    zh: '类型只能是 SCOPE、API、MENU 或 BUTTON',
    en: 'Kind must be SCOPE, API, MENU, or BUTTON'
  },
  {
    match: /^status must be ACTIVE or DISABLED$/i,
    zh: '状态只能是启用或停用',
    en: 'Status must be active or disabled'
  },
  {
    match: /^password is required$/i,
    zh: '请填写密码',
    en: 'Password is required'
  },
  {
    match: /^Passwords do not match$/i,
    zh: '两次输入的密码不一致',
    en: 'Passwords do not match'
  },
  {
    match: /^code is required$/i,
    zh: '请填写编码',
    en: 'Code is required'
  },
  {
    match: /^name is required$/i,
    zh: '请填写名称',
    en: 'Name is required'
  },
  {
    match: /^email or username is required$/i,
    zh: '请填写邮箱或用户名',
    en: 'Email or username is required'
  },
  {
    match: /^email is required$/i,
    zh: '请填写邮箱',
    en: 'Email is required'
  },
  {
    match: /^tenantId is required$/i,
    zh: '请先选择租户',
    en: 'A tenant is required'
  },
  {
    match: /^Too many agent API keys for this tenant$/i,
    zh: '这个租户的 API 密钥数量已达上限',
    en: 'This tenant has too many API keys'
  },
  {
    match: /^audience must be ai or mcp$/i,
    zh: '使用方只能是 ai 或 mcp',
    en: 'Audience must be ai or mcp'
  },
  {
    match: /^No entitled gateway scope for this tenant or user$/i,
    zh: '这个租户或用户没有可签发的网关权限',
    en: 'No gateway scope is available for this tenant or user'
  },
  {
    match: /^expiresAt is in the past$/i,
    zh: '过期时间不能早于现在',
    en: 'Expiration is in the past'
  },
  {
    match: /^userId is not an active user$/i,
    zh: '该用户不存在或已停用',
    en: 'That user is missing or disabled'
  },
  {
    match: /^scope not entitled for this tenant or user: (.+)$/i,
    zh: (m) => `这个租户或用户没有权限：${m[1]}`,
    en: (m) => `This scope is not available for this tenant or user: ${m[1]}`
  },
  {
    match: /^No access to app: (.+)$/i,
    zh: (m) => `没有开通产品：${m[1]}`,
    en: (m) => `No access to app: ${m[1]}`
  },
  {
    match: /^User has no access to app: (.+)$/i,
    zh: (m) => `该用户没有开通产品：${m[1]}`,
    en: (m) => `This user has no access to app: ${m[1]}`
  },
  {
    match: /^User has no active tenant membership$/i,
    zh: '该用户没有有效的租户成员身份',
    en: 'This user has no active tenant membership'
  },
  {
    match: /^User is missing or disabled$/i,
    zh: '用户不存在或已停用',
    en: 'User is missing or disabled'
  },
  {
    match: /^Tenant is disabled$/i,
    zh: '租户已停用',
    en: 'Tenant is disabled'
  },
  {
    match: /^platform\.admin is limited to the platform tenant$/i,
    zh: 'platform.admin 只能属于 Platform 租户',
    en: 'platform.admin is limited to the platform tenant'
  },
  {
    match: /^platform\.admin can only be assigned in the platform tenant$/i,
    zh: '只能在 Platform 租户里授予 platform.admin',
    en: 'platform.admin can only be assigned in the platform tenant'
  },
  {
    match: /^Reserved role codes cannot be app-scoped$/i,
    zh: '保留角色不能挂到某个产品上',
    en: 'Reserved role codes cannot be scoped to an app'
  },
  {
    match: /^system must be one of: /i,
    zh: '外部系统不在允许列表中',
    en: 'System is not in the allowed list'
  },
  {
    match: /^tenantId and externalId are required$/i,
    zh: '请填写租户和外部 ID',
    en: 'Tenant and external ID are required'
  },
  {
    match: /^Internal server error$/i,
    zh: '服务暂时不可用，请稍后再试',
    en: 'Something went wrong. Try again.'
  },
  {
    match: /^当前租户未开通该应用$/,
    zh: '当前租户未开通该产品',
    en: 'This app is not enabled for the current tenant'
  },
  {
    match: /^没有开通该应用权限$/,
    zh: '没有开通该产品',
    en: 'This app is not enabled for you'
  },
  {
    match: /^钉钉组织同步未启用或未配置/,
    zh: '钉钉组织同步未启用，或还没配置 clientId / clientSecret',
    en: 'DingTalk sync is off, or clientId / clientSecret is not set'
  },
  {
    match: /^同步记录不存在$/,
    zh: '同步记录不存在',
    en: 'Sync record not found'
  },
  {
    match: /^导入记录不存在$/,
    zh: '导入记录不存在',
    en: 'Import record not found'
  },
  {
    match: /^钉钉组织同步正在进行中，请稍后再检测$/,
    zh: '钉钉组织同步正在进行中，请稍后再检测',
    en: 'A DingTalk sync is already running. Try again shortly.'
  },
  {
    match: /^待确认变更不存在$/,
    zh: '待确认变更不存在',
    en: 'That pending change was not found'
  },
  {
    match: /^请输入手机号$/,
    zh: '请输入手机号',
    en: 'Enter a phone number'
  },
  {
    match: /^钉钉未找到该手机号对应的用户$/,
    zh: '钉钉未找到该手机号对应的用户',
    en: 'DingTalk has no user for that phone number'
  },
  {
    match: /^用户不存在$/,
    zh: '用户不存在',
    en: 'User not found'
  },
  {
    match: /^该钉钉身份已绑定其他用户$/,
    zh: '该钉钉身份已绑定其他用户',
    en: 'This DingTalk identity is already bound to another user'
  },
  {
    match: /^钉钉扫码登录未启用或未配置$/,
    zh: '钉钉扫码登录未启用或未配置',
    en: 'DingTalk sign-in is off or not configured'
  },
  {
    match: /^钉钉账号未绑定，请联系管理员$/,
    zh: '钉钉账号未绑定，请联系管理员',
    en: 'This DingTalk account is not linked. Contact an admin.'
  },
  {
    match: /^账号已停用，请联系管理员$/,
    zh: '账号已停用，请联系管理员',
    en: 'This account is disabled. Contact an admin.'
  },
  {
    match: /^角色不存在: (.+)$/,
    zh: (m) => `角色不存在：${m[1]}`,
    en: (m) => `Role not found: ${m[1]}`
  },
  {
    match: /^角色直接授予新增只支持 MENU\/BUTTON；存量 API 可保留，不能新加: (.+)$/,
    zh: (m) => `直接授予只能新加菜单或按钮权限，不能新加：${m[1]}`,
    en: (m) => `Only menu or button permissions can be newly granted. Cannot add: ${m[1]}`
  },
  {
    match: /^权限未绑定应用，不能挂到应用角色: (.+)$/,
    zh: (m) => `这个权限码没有归属产品，不能授给产品角色：${m[1]}`,
    en: (m) => `This permission is not tied to an app and cannot be granted to an app role: ${m[1]}`
  },
  {
    match: /^应用角色只能授予本应用权限（app=(.+)），不能挂: (.+)$/,
    zh: (m) => `产品角色只能授予本产品（${m[1]}）的权限，不能授予：${m[2]}`,
    en: (m) => `An app role can only grant permissions for ${m[1]}. Cannot grant: ${m[2]}`
  },
  {
    match: /^权限套餐组新增只收录 MENU\/BUTTON；存量 API 可保留，不能新加: (.+)$/,
    zh: (m) => `权限套餐只能新加菜单或按钮权限，不能新加：${m[1]}`,
    en: (m) => `A permission set can only add menu or button permissions. Cannot add: ${m[1]}`
  },
  {
    match: /^权限套餐组只收录 MENU\/BUTTON；API 请绑定到菜单或按钮: (.+)$/,
    zh: (m) => `权限套餐只收录菜单或按钮权限。请把接口绑到菜单或按钮：${m[1]}`,
    en: (m) => `Permission sets only include menu or button permissions. Bind the API to a menu or button: ${m[1]}`
  },
  {
    match: /^应用编码已有 (\d+) 个权限码归属（app_code=(.+)，跨租户共享目录也会计入），不能直接改 code；请先调整权限归属或新建应用$/,
    zh: (m) => `产品编码 ${m[2]} 下已有 ${m[1]} 个权限码，不能直接改编码。请先调整权限归属，或新建产品。`,
    en: (m) => `App code ${m[2]} already owns ${m[1]} permissions, so it cannot be renamed. Move those permissions or create a new app.`
  },
  {
    match: /^未知的变更类型 (.+)$/,
    zh: (m) => `未知的变更类型：${m[1]}`,
    en: (m) => `Unknown change type: ${m[1]}`
  },
  {
    match: /^提交同步任务失败: (.+)$/,
    zh: (m) => `提交同步任务失败：${m[1]}`,
    en: (m) => `Could not start the sync: ${m[1]}`
  },
  {
    match: /^未找到钉钉部门: (.+)$/,
    zh: (m) => `未找到钉钉部门：${m[1]}`,
    en: (m) => `DingTalk department not found: ${m[1]}`
  }
]

export function localizeError(rawMessage) {
  if (!rawMessage) {
    return lang.value === 'en' ? 'Request failed' : '请求失败'
  }
  const text = String(rawMessage).trim()
  for (const item of ERROR_MAP) {
    const found = text.match(item.match)
    if (!found) continue
    const value = lang.value === 'en' ? item.en : item.zh
    return typeof value === 'function' ? value(found) : value
  }
  return text
}

const MESSAGES = {
  zh: {
    brandTitle: 'IAM',
    heroTitle: '统一身份与访问控制中心',
    heroDesc: '为业务应用、AI 模型网关与企业 MCP 工具提供集中式租户隔离、细粒度角色授权与密钥治理。',
    feat1Title: '多租户与应用级 RBAC',
    feat1Sub: '租户边界隔离 · 应用显式开通 · 5 级数据范围',
    feat2Title: 'OAuth 2.0 / OIDC & Token Exchange',
    feat2Sub: 'RS256 JWKS 公钥验签 · RFC 8693 最小权限换票',
    feat3Title: 'Agent API Key 网关凭证',
    feat3Sub: 'SHA-256 散列存储 · 按 AI / MCP 网关隔离作用域',
    welcomeTitle: '登录',
    welcomeHint: '使用您的企业统一账号',
    activateTitle: '首次激活账号',
    activateHint: '我们将向该账号绑定的邮箱发送一次性验证码',
    activateStep2Hint: '请输入邮箱收到的 6 位验证码并设置初始密码',
    resetTitle: '找回密码',
    resetHint: '请输入您的邮箱或用户名以接收重置验证码',
    resetStep2Hint: '请输入邮箱收到的 6 位验证码并设置新密码',
    tabLogin: '返回登录',
    tabActivate: '首次激活账号',
    tabReset: '忘记密码？',
    linkActivate: '首次登录？激活账号',
    activateUnactivatedHint: '该账号尚未设置密码，请先完成激活',
    btnBack: '上一步',
    switchAccount: '切换账号',
    fieldAccount: '邮箱或用户名',
    phAccount: '请输入邮箱或用户名',
    fieldPassword: '登录密码',
    phPassword: '请输入密码',
    btnLogin: '登录',
    fieldCode: '邮箱验证码',
    phCode: '6 位数字验证码',
    btnSendCode: '获取验证码',
    btnResendAfter: '{s}s 后重发',
    fieldNewPwd: '设置新密码',
    phNewPwd: '6–20 位字符',
    fieldConfirmPwd: '确认新密码',
    phConfirmPwd: '再次输入新密码',
    btnConfirmActivate: '激活账号并设置密码',
    btnConfirmReset: '确认重置密码',
    errEmptyAccount: '请输入邮箱地址或用户名',
    errEmptyCode: '请输入 6 位邮箱验证码',
    errShortPwd: '新密码长度需为 6–20 位',
    errMismatchPwd: '两次输入的新密码不一致',
    msgCodeSent: '验证码已发送至该账号绑定的邮箱，请查收',
    msgActivated: '账号激活成功，请使用新密码登录',
    msgResetOk: '密码重置成功，请使用新密码登录',
    navWorkspace: '工作台',
    navOverview: '概览',
    navTenantGroup: '租户与组织架构',
    navTenants: '租户管理',
    navOrgs: '部门树',
    navUsers: '用户与授权',
    navAppGroup: '应用与访问控制',
    navApps: '业务应用',
    navRoles: '角色管理',
    navPermissionMatrix: '应用权限矩阵',
    navPermissions: '权限目录',
    navPermissionGroups: '权限套餐组',
    navGatewayGroup: '网关与协议凭证',
    navClients: 'OAuth 客户端',
    navAgentKeys: 'Agent API Key',
    navSysGroup: '安全与个人',
    navAuditLogs: '管理审计日志',
    navAccount: '个人资料与密码',
    switchContext: '切换应用上下文',
    currentApp: '当前应用:',
    noAppsInTenant: '（暂无已开通应用）',
    noAssignedApps: '当前账号暂未开通业务应用',
    rolePlatformAdmin: '平台超级管理员',
    roleTenantAdmin: '租户管理员',
    roleAuthenticated: '已认证用户',
    btnLogout: '退出'
  },
  en: {
    brandTitle: 'IAM',
    heroTitle: 'Unified Identity & Access Control',
    heroDesc: 'Centralized multi-tenant isolation, fine-grained RBAC, and credential governance for business apps, AI gateways, and MCP tools.',
    feat1Title: 'Multi-Tenant & App-Scoped RBAC',
    feat1Sub: 'Realm isolation · Explicit app assignment · 5-tier data scope',
    feat2Title: 'OAuth 2.0 / OIDC & Token Exchange',
    feat2Sub: 'RS256 JWKS verification · RFC 8693 least-privilege exchange',
    feat3Title: 'Agent API Key Credentials',
    feat3Sub: 'SHA-256 hashed keys · Scoped to AI & MCP gateways',
    welcomeTitle: 'Sign in',
    welcomeHint: 'Use your organization account',
    activateTitle: 'Activate account',
    activateHint: 'We will send a one-time verification code to your bound email',
    activateStep2Hint: 'Enter the 6-digit code and set your initial password',
    resetTitle: 'Account recovery',
    resetHint: 'Enter your email or username to receive a verification code',
    resetStep2Hint: 'Enter the 6-digit code and set a new password',
    tabLogin: 'Back to sign in',
    tabActivate: 'Activate account',
    tabReset: 'Forgot password?',
    linkActivate: 'First time here? Activate account',
    activateUnactivatedHint: 'This account has not been activated yet. Please set your initial password.',
    btnBack: 'Back',
    switchAccount: 'Switch account',
    fieldAccount: 'Email or Username',
    phAccount: 'Enter email or username',
    fieldPassword: 'Password',
    phPassword: 'Enter password',
    btnLogin: 'Sign in',
    fieldCode: 'Verification Code',
    phCode: '6-digit code',
    btnSendCode: 'Send Code',
    btnResendAfter: 'Resend in {s}s',
    fieldNewPwd: 'New Password',
    phNewPwd: '6–20 characters',
    fieldConfirmPwd: 'Confirm Password',
    phConfirmPwd: 'Re-enter new password',
    btnConfirmActivate: 'Activate & Set Password',
    btnConfirmReset: 'Confirm Password Reset',
    errEmptyAccount: 'Please enter your email or username',
    errEmptyCode: 'Please enter the 6-digit verification code',
    errShortPwd: 'New password must be 6–20 characters',
    errMismatchPwd: 'Passwords do not match',
    msgCodeSent: 'Verification code sent to the bound email address',
    msgActivated: 'Account activated. Please sign in with your new password.',
    msgResetOk: 'Password reset complete. Please sign in with your new password.',
    navWorkspace: 'Workspace',
    navOverview: 'Overview',
    navTenantGroup: 'Tenants & Organization',
    navTenants: 'Tenants',
    navOrgs: 'Departments',
    navUsers: 'Users & Access',
    navAppGroup: 'Applications & RBAC',
    navApps: 'Applications',
    navRoles: 'Roles',
    navPermissionMatrix: 'App Permission Matrix',
    navPermissions: 'Permissions',
    navPermissionGroups: 'Permission Groups',
    navGatewayGroup: 'Gateway & Credentials',
    navClients: 'OAuth Clients',
    navAgentKeys: 'Agent API Keys',
    navSysGroup: 'Security & Account',
    navAuditLogs: 'Audit Logs',
    navAccount: 'My Account',
    switchContext: 'Switch App Context',
    currentApp: 'Active App:',
    noAppsInTenant: '(No apps assigned)',
    noAssignedApps: 'No business applications assigned',
    rolePlatformAdmin: 'Platform Super Admin',
    roleTenantAdmin: 'Tenant Admin',
    roleAuthenticated: 'Authenticated User',
    btnLogout: 'Sign Out'
  }
}

export function t(key, params) {
  const dict = MESSAGES[lang.value] || MESSAGES.zh
  let val = dict[key] ?? MESSAGES.zh[key] ?? key
  if (params) {
    for (const [k, v] of Object.entries(params)) {
      val = val.replace(`{${k}}`, String(v))
    }
  }
  return val
}
