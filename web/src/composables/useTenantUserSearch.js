import { ref } from 'vue'
import { api } from '../api'

/** 租户用户远程搜索。只取第一页，避免打开页面时把全部用户拉下来。 */
export function useTenantUserSearch(tenantId) {
  const users = ref([])
  const userSearchLoading = ref(false)

  async function searchUsers(keyword) {
    if (!tenantId.value) {
      users.value = []
      return
    }
    userSearchLoading.value = true
    try {
      const params = new URLSearchParams({
        tenantId: tenantId.value,
        page: '1',
        size: '20'
      })
      if (keyword && String(keyword).trim()) {
        params.set('keyword', String(keyword).trim())
      }
      const page = await api(`/api/v1/users?${params}`)
      users.value = (page?.items || []).filter((u) => u.status === 'ACTIVE')
    }
    catch {
      users.value = []
    }
    finally {
      userSearchLoading.value = false
    }
  }

  async function ensureUsers(ids) {
    const missing = [...new Set((ids || []).filter(Boolean))]
      .filter((id) => !users.value.some((u) => u.id === id))
    for (const id of missing) {
      try {
        const user = await api(`/api/v1/users/${id}`)
        if (user && !users.value.some((u) => u.id === user.id)) {
          users.value = [user, ...users.value]
        }
      }
      catch {
        // 已选用户读不到时保留 id，下拉仍可重新搜索
      }
    }
  }

  return { users, userSearchLoading, searchUsers, ensureUsers }
}
