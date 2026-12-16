<template>
  <div class="page-shell fit" v-loading="loading">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'Overview' : '概览' }}</h2>
        <p class="page-subtitle">{{ lang === 'en' ? 'Users, apps, and roles in this tenant.' : '这个租户下的用户、业务产品和角色。' }}</p>
      </div>
      <el-button type="primary" @click="go('/users')">{{ lang === 'en' ? 'Grant access' : '用户开通与授权' }}</el-button>
    </div>

    <section class="card setup">
      <button type="button" class="setup-bar" :aria-expanded="setupOpen ? 'true' : 'false'" @click="setupOpen = !setupOpen">
        <span>{{ lang === 'en' ? 'Set up this tenant' : '配置这个租户' }}</span>
        <span class="setup-meter" aria-hidden="true"><i :style="{ width: setupPct + '%' }" /></span>
        <span class="setup-pct">{{ setupPct }}% {{ lang === 'en' ? 'complete' : '完成' }}</span>
        <svg :class="['chev', { open: setupOpen }]" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 9l6 6 6-6"/></svg>
      </button>
      <ul v-show="setupOpen" class="setup-list">
        <li v-for="step in setupSteps" :key="step.to">
          <i :class="{ done: step.done }" aria-hidden="true" />
          <button type="button" class="text-link" @click="go(step.to)">{{ step.label }}</button>
        </li>
      </ul>
    </section>

    <section class="metrics">
      <div class="metric">
        <div class="metric-label">{{ lang === 'en' ? 'Users' : '用户' }}</div>
        <div class="metric-value">{{ userTotal }}</div>
        <button type="button" class="text-link" @click="go('/users')">{{ lang === 'en' ? 'View users' : '查看用户' }}</button>
      </div>
      <div class="metric">
        <div class="metric-label">{{ lang === 'en' ? 'Apps' : '业务产品' }}</div>
        <div class="metric-value">{{ apps.length }}</div>
        <button type="button" class="text-link" @click="go('/apps')">{{ lang === 'en' ? 'View apps' : '查看产品' }}</button>
      </div>
      <div class="metric">
        <div class="metric-label">{{ lang === 'en' ? 'Roles' : '角色' }}</div>
        <div class="metric-value">{{ roles.length }}</div>
        <button type="button" class="text-link" @click="go('/roles')">{{ lang === 'en' ? 'View roles' : '查看角色' }}</button>
      </div>
      <div class="metric">
        <div class="metric-label">{{ lang === 'en' ? 'Active users' : '正常用户' }}</div>
        <div class="metric-value">{{ activeCount }}<span class="of"> / {{ userTotal }}</span></div>
        <p class="metric-sub">{{ lang === 'en' ? `${disabledCount} disabled` : `停用 ${disabledCount}` }}</p>
      </div>
    </section>

    <section v-if="introOpen" class="card intro">
      <div>
        <h3>{{ lang === 'en' ? 'How access works here' : '这个租户怎么授权' }}</h3>
        <p>
          {{ lang === 'en'
            ? 'Add users, register the apps they can open, then set data scope and permissions on each role.'
            : '先开通用户、注册他们能进入的业务产品，再在每个角色上设置数据范围和功能权限。' }}
        </p>
      </div>
      <button type="button" class="intro-close" :aria-label="lang === 'en' ? 'Dismiss' : '关闭'" @click="hideIntro">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18"/></svg>
      </button>
    </section>

    <div class="panels">
      <section class="panel">
        <div class="panel-head">
          <h3>{{ lang === 'en' ? 'Users' : '用户' }}</h3>
        </div>
        <p class="lead">
          {{ lang === 'en' ? 'Some accounts in this tenant.' : '这个租户里的部分账号。' }}
          <button type="button" class="text-link" @click="go('/users')">{{ lang === 'en' ? 'See more' : '查看更多' }}</button>
        </p>
        <div class="panel-body">
          <el-table :data="previewUsers" size="small" style="width: 100%">
            <el-table-column :label="lang === 'en' ? 'User' : '用户'" min-width="180">
              <template #default="{ row }">
                <div class="user-cell">
                  <span class="mini-avatar">{{ (row.displayName || row.email || '?').charAt(0).toUpperCase() }}</span>
                  <div class="user-meta">
                    <div class="user-name">{{ row.displayName || row.username }}</div>
                    <div class="user-email">{{ row.email }}</div>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column :label="lang === 'en' ? 'Roles' : '角色'" min-width="140">
              <template #default="{ row }">
                <span v-for="r in (row.roles || []).slice(0, 4)" :key="r" class="chip">{{ r }}</span>
                <span v-if="!(row.roles || []).length" class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column :label="lang === 'en' ? 'Apps' : '已开通应用'" min-width="120">
              <template #default="{ row }">
                <span v-for="a in row.assignedApps || []" :key="a" class="mono-code app-chip">{{ a }}</span>
                <span v-if="!(row.assignedApps || []).length" class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column :label="lang === 'en' ? 'Status' : '状态'" width="110">
              <template #default="{ row }">
                <span :class="['status-pill', row.status === 'ACTIVE' ? 'is-active' : 'is-disabled']">
                  {{ row.status === 'ACTIVE' ? (lang === 'en' ? 'Active' : '正常') : (lang === 'en' ? 'Disabled' : '停用') }}
                </span>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </section>

      <section class="panel apps">
        <div class="panel-head">
          <h3>{{ lang === 'en' ? 'Apps' : '业务产品' }}</h3>
        </div>
        <p class="lead">
          {{ lang === 'en' ? 'Products registered for this tenant.' : '注册在这个租户下的产品。' }}
          <button type="button" class="text-link" @click="go('/apps')">{{ lang === 'en' ? 'See more' : '查看更多' }}</button>
        </p>
        <div class="panel-body">
          <ul class="link-list">
            <li v-for="app in apps" :key="app.id || app.code">
              <button type="button" class="text-link" @click="go('/apps')">{{ app.name || app.code }}</button>
              <span class="mono-code">{{ app.code }}</span>
            </li>
            <li v-if="!loading && !apps.length" class="empty">{{ lang === 'en' ? 'No apps yet.' : '还没有业务产品。' }}</li>
          </ul>
        </div>
        <div class="panel-foot">
          <p class="lead gap">{{ lang === 'en' ? 'Next' : '接着可以' }}</p>
          <ul class="link-list">
            <li><button type="button" class="text-link" @click="go('/roles')">{{ lang === 'en' ? 'Set data scope and permissions on roles' : '在角色上设置数据范围和功能权限' }}</button></li>
          </ul>
        </div>
        <div class="panel-spacer" aria-hidden="true" />
      </section>
    </div>

  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, getTenantId } from '../api'
import { lang } from '../i18n'

const INTRO_KEY = 'iam_overview_intro_hidden'

const router = useRouter()
const loading = ref(false)
const tenant = ref(null)
const apps = ref([])
const roles = ref([])
const users = ref([])
const userTotal = ref(0)
const setupOpen = ref(false)
const introOpen = ref(typeof localStorage === 'undefined' || localStorage.getItem(INTRO_KEY) !== '1')

const previewUsers = computed(() => users.value.slice(0, 5))
const statusCount = computed(() => users.value.reduce((acc, u) => ({ ...acc, [u.status]: (acc[u.status] || 0) + 1 }), {}))
const activeCount = computed(() => statusCount.value.ACTIVE || 0)
const disabledCount = computed(() => statusCount.value.DISABLED || 0)
const setupSteps = computed(() => [
  { to: '/users', done: userTotal.value > 0, label: lang.value === 'en' ? 'Grant access to users' : '开通用户' },
  { to: '/apps', done: apps.value.length > 0, label: lang.value === 'en' ? 'Add apps' : '新建产品' },
  { to: '/roles', done: roles.value.length > 0, label: lang.value === 'en' ? 'Create roles' : '创建角色' }
])
const setupPct = computed(() => Math.round(setupSteps.value.filter((step) => step.done).length / setupSteps.value.length * 100))

function hideIntro() {
  introOpen.value = false
  localStorage.setItem(INTRO_KEY, '1')
}

function go(path) {
  router.push(path)
}

async function safe(promise, fallback) {
  try {
    return (await promise) ?? fallback
  }
  catch {
    return fallback
  }
}

onMounted(async () => {
  loading.value = true
  const tenants = await safe(api('/api/v1/tenants'), [])
  tenant.value = tenants.find((x) => x.id === getTenantId()) || tenants.find((x) => x.code === 'demo') || tenants[0] || null
  if (!tenant.value) {
    loading.value = false
    return
  }
  const tid = tenant.value.id
  const [a, r, u] = await Promise.all([
    safe(api(`/api/v1/tenants/${tid}/apps`), []),
    safe(api(`/api/v1/tenants/${tid}/roles`), []),
    safe(api(`/api/v1/users?tenantId=${tid}&page=1&size=200`), { items: [], total: 0 })
  ])
  apps.value = Array.isArray(a) ? a : []
  roles.value = Array.isArray(r) ? r : []
  users.value = u.items || u.records || u.list || []
  userTotal.value = u.total ?? users.value.length
  loading.value = false
})
</script>

<style scoped>
.card { background: #fff; border: 1px solid var(--iam-border); border-radius: 8px; }
.setup-bar {
  display: flex; align-items: center; gap: 16px; width: 100%; padding: 14px 16px 14px 20px;
  border: 0; background: transparent; color: #202124; font: inherit; font-size: 14px; text-align: left; cursor: pointer;
}
.setup-meter { width: 140px; height: 4px; border-radius: 2px; background: #e8eaed; overflow: hidden; }
.setup-meter i { display: block; height: 100%; background: #1a73e8; }
.setup-pct { color: #5f6368; font-size: 13px; }
.chev { width: 18px; height: 18px; margin-left: auto; fill: none; stroke: #5f6368; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.chev.open { transform: rotate(180deg); }
.setup-list { list-style: none; margin: 0; padding: 0 20px 14px 20px; }
.setup-list li { display: flex; align-items: center; gap: 10px; padding: 6px 0; }
.setup-list i { width: 8px; height: 8px; border-radius: 50%; background: #dadce0; flex: none; }
.setup-list i.done { background: #1e8e3e; }

.metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); background: #fff; border: 1px solid var(--iam-border); border-radius: 8px; }
.metric { padding: 18px 20px 16px; border-left: 1px solid var(--iam-border-light); min-width: 0; }
.metric:first-child { border-left: 0; }
.metric-label { font-size: 14px; color: #202124; }
.metric-value { margin: 10px 0 8px; font-size: 24px; font-weight: 400; line-height: 1.2; color: #202124; }
.metric-value .of { font-size: 16px; color: #5f6368; }
.metric-sub { margin: 0; color: #5f6368; font-size: 12px; }
.text-link {
  padding: 0; border: 0; background: transparent; color: #1a73e8; font: inherit; font-size: 13px; cursor: pointer;
}
.text-link:hover { text-decoration: underline; }

.intro { display: flex; align-items: flex-start; gap: 16px; padding: 20px 16px 20px 24px; }
.intro h3 { margin: 0 0 8px; font-size: 20px; font-weight: 400; color: #202124; }
.intro p { margin: 0; max-width: 760px; color: #3c4043; font-size: 14px; line-height: 1.6; }
.intro-close {
  width: 36px; height: 36px; margin-left: auto; border: 0; border-radius: 50%; background: transparent;
  color: #5f6368; display: inline-flex; align-items: center; justify-content: center; cursor: pointer; flex: none;
}
.intro-close:hover { background: #f1f3f4; }
.intro-close svg { width: 18px; height: 18px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; }

.fit { flex: 1; min-height: 0; }
.panels {
  flex: 1; min-height: 0;
  display: grid; grid-template-columns: minmax(0, 1.4fr) minmax(280px, 1fr); gap: 16px; align-items: stretch;
}
.panel {
  display: flex; flex-direction: column;
  background: #fff; border: 1px solid var(--iam-border); border-radius: 8px; padding: 20px 24px 12px;
  min-width: 0; min-height: 0; max-width: 100%; overflow: hidden;
}
.panel :deep(.el-table) {
  border: 0; border-radius: 0; background: transparent;
}
.panel :deep(.el-table__inner-wrapper::before) { display: none; }
.panel :deep(th.el-table__cell) {
  background: transparent; border-bottom: 1px solid var(--iam-border-light) !important;
}
.panel :deep(.el-table__body tr:last-child td.el-table__cell) {
  border-bottom: 0 !important;
}
.panel-head h3 { margin: 0; font-size: 22px; font-weight: 400; color: #202124; }
.lead { margin: 6px 0 14px; color: #3c4043; font-size: 14px; line-height: 1.5; }
.lead.gap { margin: 0 0 4px; }
.panel-body { flex: 1; min-height: 0; overflow: auto; }
.panel-foot { flex: none; margin-top: 12px; padding-top: 12px; border-top: 1px solid var(--iam-border-light); }
.apps .panel-body { flex: none; overflow: visible; }
.apps .panel-foot { margin-top: 4px; }
.panel-spacer { flex: 1; }
.link-list { list-style: none; margin: 0; padding: 0; }
.link-list li { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 7px 0; }
.user-cell { display: flex; align-items: center; gap: 8px; min-width: 0; }
.user-meta { min-width: 0; }
.mini-avatar {
  width: 26px; height: 26px; border-radius: 50%; background: #e8eaed; color: #3c4043; font-size: 12px; font-weight: 500;
  display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0;
}
.user-name { font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.user-email { font-size: 12px; color: var(--iam-text-muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.chip {
  display: inline-block; margin: 0 4px 2px 0; font-size: 12px; color: #3c4043; background: #f1f3f4;
  border-radius: 4px; padding: 0 6px;
}
.app-chip { margin-right: 4px; }
.muted, .empty { color: var(--iam-text-muted); font-size: 13px; }

@media (max-width: 960px) {
  .fit { flex: none; }
  .metrics, .panels { grid-template-columns: 1fr; }
  .panels { grid-template-rows: minmax(320px, 1fr) minmax(320px, 1fr); }
  .metric { border-left: 0; border-top: 1px solid var(--iam-border-light); }
  .metric:first-child { border-top: 0; }
  .setup-meter { display: none; }
}
</style>
