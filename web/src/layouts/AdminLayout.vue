<template>
  <div :class="['shell', { 'nav-off': navOff }]">
    <header class="topbar">
      <div class="brand-cluster">
        <router-link to="/" class="brand">
          <img class="logo" src="/brand-mark.png?v=solid" width="719" height="897" alt="" />
          <span>{{ productName }}</span>
        </router-link>
        <div class="proj-wrap">
          <button v-if="canSwitchTenant" type="button" class="project" :aria-expanded="tenantMenu ? 'true' : 'false'" @click.stop="tenantMenu = !tenantMenu; accountMenu = false; bellOpen = false">
            <svg class="i" viewBox="0 0 24 24" aria-hidden="true"><path d="M3 7h6l2 2h10v9H3z"/></svg>
            <b>{{ currentTenantName }}</b>
            <svg class="i caret" viewBox="0 0 24 24" aria-hidden="true"><path d="m7 10 5 5 5-5"/></svg>
          </button>
          <span v-else class="project project-static">
            <svg class="i" viewBox="0 0 24 24" aria-hidden="true"><path d="M3 7h6l2 2h10v9H3z"/></svg>
            <b>{{ currentTenantName }}</b>
          </span>
          <div v-show="canSwitchTenant && tenantMenu" class="menu" role="menu">
            <button
              v-for="item in tenants"
              :key="item.id"
              type="button"
              role="menuitem"
              :class="{ 'is-current': item.id === tenantId }"
              @click="pickTenant(item.id)"
            >{{ item.name || item.code }}</button>
          </div>
        </div>
      </div>

      <div class="search-slot">
        <label class="omnibox">
          <input
            v-model="pageQuery"
            type="text"
            autocomplete="off"
            :placeholder="lang === 'en' ? 'Search menus, pages, and records' : '搜索菜单、页面和记录'"
            :aria-label="lang === 'en' ? 'Search menus, pages, and records' : '搜索菜单、页面和记录'"
            role="combobox"
            :aria-expanded="showSearch ? 'true' : 'false'"
            aria-autocomplete="list"
            @focus="openSearch"
            @input="openSearch"
            @keydown="onSearchKey"
          />
          <span class="search-go">
            <svg class="i" viewBox="0 0 24 24" aria-hidden="true"><circle cx="10.5" cy="10.5" r="5.5"/><path d="m15 15 4 4"/></svg>
            <span>{{ lang === 'en' ? 'Search' : '搜索' }}</span>
          </span>
        </label>
        <div v-show="showSearch" class="menu search-menu" role="listbox">
          <p class="search-head">{{ lang === 'en' ? 'Menus' : '菜单' }}</p>
          <button
            v-for="hit in menuHits"
            :key="hit.key"
            type="button"
            role="option"
            :class="{ on: paletteHits[searchIndex]?.key === hit.key }"
            :aria-selected="paletteHits[searchIndex]?.key === hit.key ? 'true' : 'false'"
            @mouseenter="searchIndex = paletteHits.findIndex((item) => item.key === hit.key)"
            @click="openHit(hit)"
          >
            <svg class="i" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true" v-html="hit.icon" />
            <span class="hit-label" v-html="highlight(hit.label)" />
            <span v-if="hit.group" class="hit-group">{{ hit.group }}</span>
          </button>
          <p v-if="!menuHits.length" class="menu-empty">{{ lang === 'en' ? 'No matching menu' : '没有匹配的菜单' }}</p>
          <p class="search-head">{{ lang === 'en' ? 'On pages' : '页面' }}</p>
          <button
            v-for="hit in pageHits"
            :key="hit.key"
            type="button"
            role="option"
            :class="{ on: paletteHits[searchIndex]?.key === hit.key }"
            :aria-selected="paletteHits[searchIndex]?.key === hit.key ? 'true' : 'false'"
            @mouseenter="searchIndex = paletteHits.findIndex((item) => item.key === hit.key)"
            @click="openHit(hit)"
          >
            <svg class="i" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true" v-html="hit.icon" />
            <span class="hit-label" v-html="highlight(hit.label)" />
            <span v-if="hit.group" class="hit-group">{{ hit.group }}</span>
          </button>
          <p v-if="!pageHits.length" class="menu-empty">{{ lang === 'en' ? 'No matching page text' : '没有匹配的页面内容' }}</p>
          <p class="search-head">{{ lang === 'en' ? 'Records' : '记录' }}</p>
          <p v-if="dataLoading && !dataHits.length" class="menu-empty">{{ lang === 'en' ? 'Searching…' : '正在搜索…' }}</p>
          <button
            v-for="hit in dataRows"
            :key="hit.key"
            type="button"
            role="option"
            :class="{ on: paletteHits[searchIndex]?.key === hit.key }"
            :aria-selected="paletteHits[searchIndex]?.key === hit.key ? 'true' : 'false'"
            @mouseenter="searchIndex = paletteHits.findIndex((item) => item.key === hit.key)"
            @click="openHit(hit)"
          >
            <svg class="i" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true" v-html="hit.icon" />
            <span class="hit-label" v-html="highlight(hit.label)" />
            <span class="hit-group">{{ hit.group }}</span>
          </button>
          <p v-if="!dataLoading && !dataRows.length" class="menu-empty">{{ lang === 'en' ? 'No matching records' : '没有匹配的记录' }}</p>
        </div>
      </div>

      <div class="top-icons">
        <div class="bell-wrap">
          <button type="button" class="icon bell" :aria-label="bellLabel" :aria-expanded="bellOpen ? 'true' : 'false'" @click.stop="toggleBell">
            <svg class="i" viewBox="0 0 24 24"><path d="M6 16V10a6 6 0 1 1 12 0v6l1.5 2h-15z"/><path d="M10 19a2 2 0 0 0 4 0"/></svg>
            <span v-if="bellUnread" class="bell-dot" aria-hidden="true" />
          </button>
          <div v-show="bellOpen" class="menu bell-menu">
            <p class="menu-title">{{ lang === 'en' ? 'Recent changes' : '最近权限变更' }}</p>
            <p v-if="bellLoading" class="menu-empty">{{ lang === 'en' ? 'Loading…' : '加载中…' }}</p>
            <p v-else-if="!bellItems.length" class="menu-empty">{{ lang === 'en' ? 'No recent changes' : '暂无新的权限变更' }}</p>
            <button v-for="row in bellItems" :key="row.id" type="button" class="bell-row" @click="openAudit">
              <span>{{ formatDateTime(row.createdAt) }}</span>
              <span>{{ row.username || '—' }}</span>
              <span>{{ row.action }}</span>
            </button>
            <button v-if="adminCaps.platformAdmin" type="button" class="bell-all" @click="openAudit">{{ lang === 'en' ? 'View all' : '查看全部' }}</button>
          </div>
        </div>
        <button type="button" class="lang-btn" @click="toggleLang">{{ lang === 'zh' ? 'English' : '中文' }}</button>
        <div class="who-wrap">
          <button type="button" class="who" :aria-label="lang === 'en' ? 'Account' : '账号'" :aria-expanded="accountMenu ? 'true' : 'false'" @click.stop="toggleAccount">
            <span class="avatar" aria-hidden="true">{{ avatarInitial }}</span>
          </button>
          <div v-show="accountMenu" class="account-card">
            <div class="account-id">
              <span class="account-avatar" aria-hidden="true">{{ avatarInitial }}</span>
              <div class="account-copy">
                <b>{{ accountName }}</b>
                <p>{{ me?.email || '—' }}</p>
                <span v-if="accountRole">{{ accountRole }}</span>
              </div>
            </div>
            <button type="button" class="account-row" @click="openAccount">
              <span>{{ lang === 'en' ? 'Manage account' : '管理账号' }}</span>
              <svg class="i" viewBox="0 0 24 24" aria-hidden="true"><path d="M9 6l6 6-6 6"/></svg>
            </button>
            <button type="button" class="account-row" @click="logout">{{ lang === 'en' ? 'Sign out' : '退出登录' }}</button>
          </div>
        </div>
      </div>
    </header>

    <div class="body">
      <aside class="sidenav">
        <div class="side-head">
          <b>{{ lang === 'en' ? 'Identity & access' : '身份与权限' }}</b>
          <button type="button" class="nav-toggle" :aria-pressed="navOff ? 'true' : 'false'" :aria-label="navOff ? (lang === 'en' ? 'Expand navigation' : '展开导航') : (lang === 'en' ? 'Collapse navigation' : '收起导航')" @click="navOff = !navOff">
            <svg class="i" viewBox="0 0 24 24" aria-hidden="true"><rect x="4" y="4" width="16" height="16" rx="2"/><path :d="navOff ? 'M15 4v16' : 'M9 4v16'"/></svg>
          </button>
        </div>
        <nav :aria-label="lang === 'en' ? 'Main' : '功能'">
          <button
            v-for="item in topItems"
            :key="item.to"
            type="button"
            :class="['nitem', { on: isActive(item) }]"
            @click="go(item.to)"
            @mouseenter="showNavTip($event, item)"
            @mouseleave="hideNavTip"
          >
            <svg class="i" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" v-html="item.icon" />
            <span>{{ labelOf(item) }}</span>
          </button>
          <div v-for="section in visibleSections" :key="section.zh">
            <button type="button" :class="['group', { shut: !isOpen(section) }]" @click="toggleSection(section)">
              <span>{{ lang === 'en' ? section.en : section.zh }}</span>
              <svg class="i chev" viewBox="0 0 24 24" aria-hidden="true"><path d="m6 14 6-6 6 6"/></svg>
            </button>
            <div v-show="isOpen(section)">
              <button
                v-for="item in section.items"
                :key="item.to"
                type="button"
                :class="['nitem', { on: isActive(item) }]"
                @click="go(item.to)"
                @mouseenter="showNavTip($event, item)"
                @mouseleave="hideNavTip"
              >
                <svg class="i" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" v-html="item.icon" />
                <span>{{ labelOf(item) }}</span>
              </button>
            </div>
          </div>
        </nav>
        <div class="nav-foot">
          <button
            v-for="item in footItems"
            :key="item.to"
            type="button"
            :class="['nitem', { on: isActive(item) }]"
            @click="go(item.to)"
            @mouseenter="showNavTip($event, item)"
            @mouseleave="hideNavTip"
          >
            <svg class="i" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" v-html="item.icon" />
            <span>{{ labelOf(item) }}</span>
            <i v-if="item.to === '/release-notes' && releaseUnread" class="nav-dot" aria-hidden="true" />
          </button>
        </div>
      </aside>
      <div v-if="navOff && navTip" class="nav-tip" :style="navTipStyle">{{ navTip }}</div>

      <main class="workspace">
        <div v-if="tenantScoped" class="banner">
          <svg class="i" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8"/><path d="M12 11v5M12 8h.01"/></svg>
          <p>{{ bannerText }}</p>
          <template v-if="bannerApps.length">
            <select v-model="bannerApp" :aria-label="lang === 'en' ? 'App' : '业务产品'">
              <option v-for="app in bannerApps" :key="app.code" :value="app.code">{{ app.name || app.code }}</option>
            </select>
            <button type="button" class="select-btn" @click="applyApp">{{ lang === 'en' ? 'Switch' : '切换' }}</button>
          </template>
        </div>
        <router-view v-if="scopeReady" :key="tenantId || 'none'" />
      </main>
    </div>
    <AccountDialog v-model="accountDialog" :start="accountPane" @saved="me = $event" />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api, apiPage, clearSession, setSession } from '../api'
import { adminCaps, clearAdminCaps, setAdminCaps } from '../authCaps'
import { NAV_FOOT, NAV_SECTIONS, NAV_TOP, filterNavItems, filterNavSections, isTenantScopedPath } from '../config/nav'
import { useTenantScope } from '../composables/useTenantScope'
import { lang, productName, toggleLang } from '../i18n'
import { createDataSearch, presentHit } from '../omnisearch'
import { pageQuery } from '../pageQuery'
import { matchPageKeywords } from '../pageKeywords'
import AccountDialog from '../views/Account.vue'
import { releaseUnread, refreshReleaseUnread, markReleaseSeen } from '../releaseNotes'
import { formatDateTime } from '../utils/format'

const route = useRoute()
const router = useRouter()
const me = ref(null)
const myAccess = ref([])
const navOff = ref(false)
const navTip = ref('')
const navTipStyle = ref({})
const tenantMenu = ref(false)
const searchOpen = ref(false)
const searchIndex = ref(0)
const dataHits = ref([])
const dataLoading = ref(false)
const searchData = createDataSearch(api)
let searchTimer = 0
let retainQuery = false
const bellOpen = ref(false)
const bellLoading = ref(false)
const bellItems = ref([])
const bellUnread = ref(false)
const accountMenu = ref(false)
const accountDialog = ref(false)
const accountPane = ref('')
const BELL_SEEN_KEY = 'iam_bell_seen_id'
const scopeReady = ref(false)
const openGroups = ref({})
const bannerApp = ref('')

const { tenants, tenantId, initTenants, rememberTenant } = useTenantScope()

const visibleSections = computed(() => filterNavSections(NAV_SECTIONS, adminCaps.value))
const topItems = computed(() => filterNavItems(NAV_TOP, adminCaps.value))
const footItems = computed(() => filterNavItems(NAV_FOOT, adminCaps.value))

const currentTenant = computed(() => tenants.value.find((item) => item.id === tenantId.value))
const currentTenantName = computed(() => currentTenant.value?.name || currentTenant.value?.code || '—')
const bannerApps = computed(() => {
  const hit = myAccess.value.find((item) => item.tenantId === tenantId.value)
  return hit?.apps || []
})
const tenantScoped = computed(() => isTenantScopedPath(route.path))
const canSwitchTenant = computed(() => tenants.value.length > 1)
const bannerText = computed(() => {
  const name = currentTenantName.value
  const app = bannerApps.value.find((item) => item.code === bannerApp.value)
  if (lang.value === 'en') {
    if (app) return `Tenant “${name}”, app “${app.name || app.code}”.`
    return `Tenant “${name}”.`
  }
  if (app) return `当前租户「${name}」，业务产品「${app.name || app.code}」。`
  return `当前租户「${name}」。`
})

const avatarInitial = computed(() => {
  const source = me.value?.displayName || me.value?.email || 'A'
  return String(source).trim().charAt(0).toUpperCase()
})
const accountName = computed(() => me.value?.displayName || me.value?.username || me.value?.email || '—')
const accountRole = computed(() => {
  if (adminCaps.value.platformAdmin) return lang.value === 'en' ? 'Platform admin' : '平台管理员'
  if (adminCaps.value.tenantAdmin) return lang.value === 'en' ? 'Tenant admin' : '租户管理员'
  return ''
})

const menuHits = computed(() => {
  const q = pageQuery.value.trim().toLowerCase()
  if (!q) return []
  const rows = []
  for (const item of topItems.value) rows.push({ item, group: '' })
  for (const section of visibleSections.value) {
    const group = lang.value === 'en' ? section.en : section.zh
    for (const item of section.items) rows.push({ item, group })
  }
  for (const item of footItems.value) rows.push({ item, group: '' })
  return rows.filter((row) => `${row.item.zh} ${row.item.en} ${row.group}`.toLowerCase().includes(q)).map((row) => ({
    key: `menu:${row.item.to}`,
    kind: 'menu',
    to: row.item.to,
    label: labelOf(row.item),
    icon: row.item.icon,
    group: row.group,
    keepQuery: false
  }))
})
const pageHits = computed(() => matchPageKeywords(pageQuery.value, lang.value, adminCaps.value))
const dataRows = computed(() => dataHits.value.map((hit) => presentHit(hit, lang.value)))
const paletteHits = computed(() => [...menuHits.value, ...pageHits.value, ...dataRows.value])
const showSearch = computed(() => searchOpen.value && !!pageQuery.value.trim())

function highlight(text) {
  const q = pageQuery.value.trim()
  const safe = text.replace(/[&<>"']/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]))
  if (!q) return safe
  const pattern = q.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  return safe.replace(new RegExp(pattern, 'ig'), (match) => `<mark>${match}</mark>`)
}

function openSearch() {
  searchOpen.value = true
  tenantMenu.value = false
  bellOpen.value = false
  accountMenu.value = false
}

function openHit(hit) {
  searchOpen.value = false
  if (hit.action === 'account') {
    pageQuery.value = ''
    accountPane.value = hit.pane || ''
    accountDialog.value = true
    return
  }
  if (hit.keepQuery) {
    retainQuery = route.path !== hit.to
    if (retainQuery) router.push(hit.to)
    return
  }
  pageQuery.value = ''
  if (route.path !== hit.to) router.push(hit.to)
}

function onSearchKey(event) {
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'Escape') {
    searchOpen.value = false
    event.target.blur()
    return
  }
  if (!paletteHits.value.length) return
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    searchIndex.value = (searchIndex.value + 1) % paletteHits.value.length
  }
  else if (event.key === 'ArrowUp') {
    event.preventDefault()
    searchIndex.value = (searchIndex.value - 1 + paletteHits.value.length) % paletteHits.value.length
  }
  else if (event.key === 'Enter' && showSearch.value) {
    event.preventDefault()
    openHit(paletteHits.value[searchIndex.value] || paletteHits.value[0])
  }
}

let searchSeq = 0

function scheduleDataSearch() {
  clearTimeout(searchTimer)
  const q = pageQuery.value.trim()
  const seq = ++searchSeq
  if (!q) {
    dataHits.value = []
    dataLoading.value = false
    return
  }
  dataLoading.value = true
  searchTimer = setTimeout(async () => {
    let hits = []
    try {
      hits = await searchData({
        query: q,
        tenantId: tenantId.value,
        platformAdmin: adminCaps.value.platformAdmin,
        tenantAdmin: adminCaps.value.tenantAdmin
      })
    }
    catch {
      hits = []
    }
    if (seq !== searchSeq || hits == null) return
    dataHits.value = hits
    dataLoading.value = false
  }, 200)
}

function labelOf(item) {
  return lang.value === 'en' ? item.en : item.zh
}

function showNavTip(event, item) {
  if (!navOff.value) return
  const rect = event.currentTarget.getBoundingClientRect()
  navTip.value = labelOf(item)
  navTipStyle.value = { top: `${rect.top + rect.height / 2}px`, left: `${rect.right + 8}px` }
}

function hideNavTip() {
  navTip.value = ''
}

function isActive(item) {
  if (item.exact) return route.path === item.to
  return route.path === item.to || route.path.startsWith(`${item.to}/`)
}

function isOpen(section) {
  const stored = openGroups.value[section.zh]
  if (stored === undefined) return section.open !== false
  return stored
}

function toggleSection(section) {
  openGroups.value = { ...openGroups.value, [section.zh]: !isOpen(section) }
}

function go(path) {
  tenantMenu.value = false
  bellOpen.value = false
  accountMenu.value = false
  router.push(path)
}

function pickTenant(id) {
  tenantMenu.value = false
  if (!id || id === tenantId.value) return
  tenantId.value = id
  rememberTenant()
  syncBannerApp()
}

function syncBannerApp() {
  const apps = bannerApps.value
  if (!apps.length) {
    bannerApp.value = ''
    return
  }
  const current = me.value?.app
  bannerApp.value = apps.some((item) => item.code === current) ? current : apps[0].code
}

async function applyApp() {
  if (!tenantId.value || !bannerApp.value) return
  try {
    const data = await api('/api/v1/auth/switch-context', {
      method: 'POST',
      body: JSON.stringify({ tenantId: tenantId.value, app: bannerApp.value })
    })
    if (data?.accessToken) {
      setSession(data)
      me.value = await api('/api/v1/auth/me')
      setAdminCaps(me.value)
      ElMessage.success(lang.value === 'en' ? `Switched to ${bannerApp.value}` : `已切换到 ${bannerApp.value}`)
    }
  }
  catch {
    /* api 已弹出错误 */
  }
}

const bellLabel = computed(() => {
  if (lang.value === 'en') return bellUnread.value ? 'Notifications, unread' : 'Notifications'
  return bellUnread.value ? '通知，有未读' : '通知'
})

function seenBellId() {
  const value = Number(localStorage.getItem(BELL_SEEN_KEY))
  return Number.isFinite(value) ? value : 0
}

function markBellSeen(items) {
  const newest = Math.max(0, ...(items || []).map((row) => Number(row.id) || 0))
  if (newest > 0) localStorage.setItem(BELL_SEEN_KEY, String(newest))
  bellUnread.value = false
}

async function refreshBellUnread() {
  if (!adminCaps.value.platformAdmin) {
    bellUnread.value = false
    return
  }
  try {
    const page = await apiPage('/api/v1/admin-audit-logs?limit=1&offset=0')
    const newest = Number(page.items?.[0]?.id) || 0
    bellUnread.value = newest > seenBellId()
  }
  catch {
    bellUnread.value = false
  }
}

async function toggleBell() {
  bellOpen.value = !bellOpen.value
  tenantMenu.value = false
  accountMenu.value = false
  if (!bellOpen.value) return
  if (!adminCaps.value.platformAdmin) {
    bellItems.value = []
    bellUnread.value = false
    return
  }
  bellLoading.value = true
  try {
    const page = await apiPage('/api/v1/admin-audit-logs?limit=5&offset=0')
    bellItems.value = page.items || []
    markBellSeen(bellItems.value)
  }
  catch {
    bellItems.value = []
  }
  finally {
    bellLoading.value = false
  }
}

function openAudit() {
  bellOpen.value = false
  router.push('/audit-logs')
}

function toggleAccount() {
  accountMenu.value = !accountMenu.value
  tenantMenu.value = false
  bellOpen.value = false
  searchOpen.value = false
}

function openAccount() {
  accountMenu.value = false
  accountPane.value = ''
  accountDialog.value = true
}

async function logout() {
  accountMenu.value = false
  clearAdminCaps()
  try {
    await api('/api/v1/auth/logout', { method: 'POST' })
  }
  catch {
    /* 退出失败也清掉本地登录态 */
  }
  clearSession()
  router.push('/login')
}

function onDocumentClick(event) {
  if (!event.target.closest('.proj-wrap')) tenantMenu.value = false
  if (!event.target.closest('.bell-wrap')) bellOpen.value = false
  if (!event.target.closest('.search-slot')) searchOpen.value = false
  if (!event.target.closest('.who-wrap')) accountMenu.value = false
}

watch(paletteHits, (hits) => {
  if (searchIndex.value >= hits.length) searchIndex.value = 0
})

watch(pageQuery, scheduleDataSearch)
watch([tenantId, () => adminCaps.value.platformAdmin, () => adminCaps.value.tenantAdmin], scheduleDataSearch)

watch(() => route.path, (path) => {
  if (retainQuery) retainQuery = false
  else pageQuery.value = ''
  searchOpen.value = false
  tenantMenu.value = false
  bellOpen.value = false
  accountMenu.value = false
  if (path === '/release-notes') markReleaseSeen()
})

watch(bannerApps, () => syncBannerApp())

onMounted(async () => {
  document.addEventListener('click', onDocumentClick)
  try {
    me.value = await api('/api/v1/auth/me')
    setAdminCaps(me.value)
    myAccess.value = await api('/api/v1/auth/my-access').catch(() => [])
    await initTenants().catch(() => {})
    syncBannerApp()
    scopeReady.value = true
    refreshBellUnread()
    refreshReleaseUnread()
    if (route.path === '/release-notes') markReleaseSeen()
  }
  catch {
    clearAdminCaps()
    clearSession()
    router.push('/login')
  }
})

onBeforeUnmount(() => {
  clearTimeout(searchTimer)
  document.removeEventListener('click', onDocumentClick)
})
</script>

<style scoped>
.shell {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: #fff;
  color: #202124;
  font-family: "Avenir Next", Avenir, "PingFang SC", "Hiragino Sans GB", sans-serif;
}
.topbar {
  height: 56px;
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 12px;
  padding: 0 12px 0 16px;
  background: #f8f9fa;
  position: sticky;
  top: 0;
  z-index: 30;
  overflow: visible;
}
.brand-cluster, .top-icons { display: flex; align-items: center; gap: 8px; min-width: 0; }
.brand-cluster { gap: 16px; }
.brand { display: flex; align-items: center; gap: 8px; text-decoration: none; color: #5f6368; font-size: 18px; font-weight: 400; flex: none; }
.logo { height: 24px; width: auto; aspect-ratio: 719 / 897; object-fit: contain; display: block; flex: none; align-self: center; }
.i { width: 18px; height: 18px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; flex: none; }
.proj-wrap, .bell-wrap { position: relative; flex: none; }
.project {
  display: inline-flex; align-items: center; gap: 6px; height: 36px; padding: 0 12px 0 8px;
  border: 1px solid #dadce0; border-radius: 18px; background: #fff; color: #202124; font: inherit; font-size: 14px; cursor: pointer;
}
.project b { font-weight: 500; }
.project-static { cursor: default; }
.caret { width: 16px; height: 16px; }
.menu {
  position: absolute; z-index: 5; top: 40px; left: 0; min-width: 180px; padding: 6px 0;
  background: #fff; border-radius: 8px; box-shadow: 0 1px 2px rgba(60,64,67,.3), 0 2px 6px 2px rgba(60,64,67,.15);
}
.menu button { display: block; width: 100%; text-align: left; border: 0; background: transparent; color: #202124; padding: 8px 14px; font: inherit; cursor: pointer; }
.menu button:hover { background: #f1f3f4; }
.menu button.is-current { background: #e8f0fe; color: #174ea6; font-weight: 500; }
.menu-empty, .menu-title { margin: 0; padding: 8px 14px; color: #5f6368; font-size: 12px; }
.bell { position: relative; }
.bell-dot {
  position: absolute; top: 6px; right: 6px; width: 8px; height: 8px; border-radius: 50%;
  background: #d93025; box-shadow: 0 0 0 2px #f8f9fa; pointer-events: none;
}
.bell-menu { right: 0; left: auto; width: min(320px, calc(100vw - 24px)); overflow: hidden; }
.bell-row { display: flex; gap: 8px; min-width: 0; }
.bell-row span { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.bell-all { color: #1a73e8 !important; font-weight: 500; }
.search-slot { position: relative; display: flex; justify-content: center; min-width: 0; }
.omnibox {
  width: min(420px, 100%); display: flex; align-items: center; height: 36px; padding: 0 4px 0 14px;
  border-radius: 18px; background: #fff; border: 1px solid #dadce0; color: #5f6368;
}
.omnibox:focus-within { border-color: #1a73e8; }
.omnibox input { flex: 1; min-width: 0; border: 0; background: transparent; color: #202124; font: inherit; font-size: 14px; outline: none; }
.omnibox input:focus,
.omnibox input:focus-visible { outline: none; }
.search-go { display: inline-flex; align-items: center; gap: 6px; padding: 0 12px; flex: none; }
.search-menu {
  left: 50%; top: 42px; z-index: 40; transform: translateX(-50%); width: min(520px, calc(100vw - 32px));
  max-height: 420px; overflow: auto; padding: 6px;
}
.search-head {
  margin: 4px 0 0; padding: 6px 10px 2px; color: #5f6368; font-size: 12px; font-weight: 500;
}
.search-menu button { display: flex; align-items: center; gap: 10px; border-radius: 8px; }
.search-menu button.on, .search-menu button:hover { background: #e8f0fe; }
.hit-label { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.hit-label :deep(mark) { background: transparent; color: #1a73e8; font-weight: 500; }
.hit-group { color: #5f6368; font-size: 12px; flex: none; max-width: 46%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.icon {
  width: 36px; height: 36px; border: 0; border-radius: 50%; background: transparent; color: #5f6368;
  display: inline-flex; align-items: center; justify-content: center; cursor: pointer;
}
.icon:hover { background: #f1f3f4; }
.lang-btn {
  height: 32px; padding: 0 10px; border: 0; border-radius: 16px; background: transparent;
  color: #1a73e8; font: inherit; font-weight: 500; cursor: pointer;
}
.lang-btn:hover { background: #e8f0fe; }
.who-wrap { position: relative; }
.who {
  width: 40px; height: 40px; border: 0; padding: 0; background: transparent;
  display: inline-flex; align-items: center; justify-content: center;
  border-radius: 50%; cursor: pointer;
}
.who:hover { background: #e8eaed; }
.avatar {
  width: 32px; height: 32px; border-radius: 50%; background: #1a73e8; color: #fff;
  font-weight: 500; display: inline-flex; align-items: center; justify-content: center;
}
.account-card {
  position: absolute; z-index: 40; top: 46px; right: 0; width: min(280px, calc(100vw - 24px));
  padding: 8px; background: #fff; border-radius: 12px;
  box-shadow: 0 1px 2px rgba(60,64,67,.3), 0 2px 6px 2px rgba(60,64,67,.15);
}
.account-id {
  display: flex; align-items: center; gap: 12px; padding: 8px 8px 12px; margin-bottom: 4px;
  border-bottom: 1px solid #e8eaed;
}
.account-avatar {
  width: 40px; height: 40px; border-radius: 50%; background: #1a73e8; color: #fff;
  font-size: 18px; font-weight: 500; display: inline-flex; align-items: center; justify-content: center; flex: none;
}
.account-copy { min-width: 0; text-align: left; }
.account-copy b {
  display: block; color: #202124; font-size: 14px; font-weight: 500; line-height: 1.3;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.account-copy p {
  margin: 2px 0 0; color: #5f6368; font-size: 12px; line-height: 1.4;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.account-copy span { display: block; margin-top: 4px; color: #174ea6; font-size: 12px; line-height: 1.3; }
.account-row {
  display: flex; align-items: center; justify-content: space-between; gap: 8px;
  width: 100%; height: 36px; padding: 0 10px; border: 0; border-radius: 8px;
  background: transparent; color: #202124; font: inherit; text-align: left; cursor: pointer;
}
.account-row:hover { background: #f1f3f4; }
.account-row .i { width: 16px; height: 16px; color: #5f6368; }
.body { flex: 1; display: grid; grid-template-columns: 220px minmax(0, 1fr); min-height: 0; background: #f8f9fa; }
.sidenav {
  background: #f8f9fa; min-height: calc(100vh - 56px); display: flex; flex-direction: column;
  position: sticky; top: 56px; height: calc(100vh - 56px); overflow: auto;
}
.sidenav nav { flex: 1; }
.side-head { display: flex; align-items: center; justify-content: space-between; height: 48px; padding: 0 8px 0 16px; }
.side-head b { font-size: 16px; font-weight: 500; }
.nav-toggle {
  width: 28px; height: 28px; border: 0; border-radius: 6px; background: transparent; color: #5f6368;
  display: inline-flex; align-items: center; justify-content: center; cursor: pointer; flex: none;
}
.nav-toggle:hover { background: #e8eaed; }
.nav-toggle .i { width: 18px; height: 18px; }
.group {
  display: flex; align-items: center; justify-content: space-between; width: 100%;
  padding: 10px 12px 10px 16px; border: 0; background: transparent; color: #202124;
  font: inherit; font-size: 14px; font-weight: 500; text-align: left; cursor: pointer;
}
.group:hover { background: #f1f3f4; }
.group.shut .chev { transform: rotate(180deg); }
.nitem {
  display: flex; align-items: center; gap: 12px; width: calc(100% - 16px); margin: 1px 8px;
  height: 32px; padding: 0 8px 0 12px; border: 0; border-radius: 16px; background: transparent;
  color: #202124; font: inherit; text-align: left; cursor: pointer; position: relative;
}
.nitem span { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.nitem .i { color: #5f6368; }
.nitem:hover { background: #f1f3f4; }
.nitem.on { background: #e8f0fe; color: #174ea6; }
.nitem.on .i { color: #174ea6; }
.nav-dot {
  width: 8px; height: 8px; margin-left: auto; border-radius: 50%; background: #d93025; flex: none;
}
.nav-off .nitem .nav-dot { position: absolute; top: 4px; right: 4px; margin: 0; }
.nav-foot { margin-top: auto; padding: 8px 0 12px; border-top: 1px solid #e0e0e0; }
.nav-off .body { grid-template-columns: 72px minmax(0, 1fr); }
.nav-off .side-head { justify-content: center; padding: 0; }
.nav-off .side-head b, .nav-off .group, .nav-off .nitem span { display: none; }
.nav-off .nitem { width: 40px; margin: 1px auto; justify-content: center; padding: 0; }
.nav-tip {
  position: fixed; z-index: 40; transform: translateY(-50%);
  padding: 6px 10px; border-radius: 4px; background: #3c4043; color: #fff;
  font-size: 12px; line-height: 1.4; white-space: nowrap; pointer-events: none;
}
.workspace {
  display: flex; flex-direction: column; min-height: calc(100vh - 56px);
  padding: 8px 24px 24px; min-width: 0; background: #fff; border-top-left-radius: 16px;
}
.banner {
  display: flex; align-items: center; gap: 12px; min-height: 48px; margin: 8px 0 16px; padding: 8px 12px;
  border-radius: 8px; background: #f1f3f4; color: #202124;
}
.banner p { margin: 0; flex: 1; min-width: 0; }
.banner select, .select-btn {
  height: 32px; border: 1px solid #dadce0; border-radius: 4px; background: #fff; font: inherit;
}
.banner select { padding: 0 8px; color: #202124; }
.select-btn { padding: 0 14px; color: #1a73e8; font-weight: 500; cursor: pointer; }
button:focus-visible, a:focus-visible, input:focus-visible, select:focus-visible { outline: 2px solid #1a73e8; outline-offset: 1px; }
@media (max-width: 860px) {
  .topbar { height: auto; grid-template-columns: 1fr auto; padding: 8px; }
  .search-slot { grid-column: 1 / -1; }
  .body, .nav-off .body { grid-template-columns: 1fr; }
  .sidenav { position: static; height: auto; min-height: 0; }
  .banner { flex-wrap: wrap; }
}
</style>
