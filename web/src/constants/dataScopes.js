import { lang } from '../i18n'

/** 5 级行级数据范围，后台各页共用（角色页、用户列表）。 */
export const DATA_SCOPES = [
  { value: 'SELF', short: 'SELF', label: '仅本人数据', en: 'Only my data' },
  { value: 'SUBORDINATES', short: 'SUBORDINATES', label: '本人及下属', en: 'Me and reports' },
  { value: 'DEPT', short: 'DEPT', label: '本部门全部', en: 'My department' },
  { value: 'DEPT_AND_CHILDREN', short: 'DEPT_TREE', label: '部门及子部门', en: 'Department tree' },
  { value: 'TENANT', short: 'TENANT', label: '全租户数据', en: 'Whole tenant' }
]

export function dataScopeLabel(value) {
  const hit = DATA_SCOPES.find((s) => s.value === value)
  if (!hit) return value || '—'
  return lang.value === 'en' ? hit.en : hit.label
}
