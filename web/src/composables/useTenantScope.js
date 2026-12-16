import { ref } from 'vue'
import { api, getTenantId, setTenantId } from '../api'

/**
 * 后台页面共用的租户上下文：加载可选租户、按「上次选择 > demo > 第一个」选默认租户，
 * 切换时记住选择，保证各页之间来回切换租户一致。
 */
export function useTenantScope() {
  const tenants = ref([])
  const tenantId = ref('')

  async function initTenants() {
    const list = await api('/api/v1/tenants')
    tenants.value = Array.isArray(list) ? list : []
    const stored = getTenantId()
    const known = tenants.value.some((item) => item.id === stored)
    tenantId.value = (known ? stored : '')
      || tenants.value.find((item) => item.code === 'demo')?.id
      || tenants.value[0]?.id
      || ''
    rememberTenant()
    return tenantId.value
  }

  function rememberTenant() {
    if (tenantId.value) setTenantId(tenantId.value)
  }

  function tenantLabel(id) {
    const t = tenants.value.find((x) => x.id === id)
    return t ? `${t.name || t.code} (${t.code})` : id || ''
  }

  return { tenants, tenantId, initTenants, rememberTenant, tenantLabel }
}
