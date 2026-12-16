<template>
  <div class="page-shell">
    <!-- 顶部指标卡 -->
    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-label">{{ lang === 'en' ? 'Active Tenants' : '活跃租户 (Tenants)' }}</div>
        <div class="kpi-value">{{ counts.tenants }}</div>
        <div class="kpi-foot">{{ lang === 'en' ? 'Multi-tenant isolation realms' : '多租户逻辑隔离边界' }}</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">{{ lang === 'en' ? 'Total Users' : '平台用户总数 (Users)' }}</div>
        <div class="kpi-value">{{ counts.users }}</div>
        <div class="kpi-foot">{{ lang === 'en' ? 'Global UUID principals' : '全局统一 UUID 主体' }}</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">{{ lang === 'en' ? 'Registered Apps' : '注册业务应用 (Apps)' }}</div>
        <div class="kpi-value">{{ counts.apps }}</div>
        <div class="kpi-foot">{{ lang === 'en' ? 'Explicit user assignment' : '显式开通准入控制' }}</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">{{ lang === 'en' ? 'Current Data Scope' : '当前数据范围 (DataScope)' }}</div>
        <div class="kpi-value mono">{{ me?.dataScope || 'TENANT' }}</div>
        <div class="kpi-foot">{{ lang === 'en' ? 'Row-level visibility claim' : '业务行级权限过滤声明' }}</div>
      </div>
    </div>

    <!-- 双栏主体：左侧当前会话身份凭证，右侧已开通应用启动台 -->
    <div class="overview-columns">
      <section class="panel-box" v-if="me">
        <div class="panel-head">
          <div>
            <h3>{{ lang === 'en' ? 'Current Session Principal' : '当前会话身份凭证' }}</h3>
            <p class="panel-sub">{{ lang === 'en' ? 'Active principal and claims issued by IAM' : '由 IAM 签发的当前登录主体与上下文声明' }}</p>
          </div>
          <span class="status-pill is-active">{{ lang === 'en' ? 'Authenticated' : '已认证' }}</span>
        </div>

        <div class="kv-list">
          <div class="kv-row">
            <span class="kv-key">{{ lang === 'en' ? 'Display Name' : '显示姓名' }}</span>
            <span class="kv-val">{{ me.displayName || '—' }}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">{{ lang === 'en' ? 'Email' : '登录邮箱' }}</span>
            <span class="kv-val mono-code">{{ me.email || '—' }}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">{{ lang === 'en' ? 'Username' : '用户名 (Username)' }}</span>
            <span class="kv-val mono-code">{{ me.username || '—' }}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">{{ lang === 'en' ? 'Tenant' : '所属租户' }}</span>
            <span class="kv-val">{{ tenantNameOf(me.tenantId) }}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">{{ lang === 'en' ? 'Assigned Roles' : '绑定角色 (Roles)' }}</span>
            <div class="kv-tags">
              <span v-for="r in (me.roles || [])" :key="r" class="role-badge">{{ r }}</span>
              <span v-if="!(me.roles || []).length" class="muted">—</span>
            </div>
          </div>
          <div class="kv-row">
            <span class="kv-key">{{ lang === 'en' ? 'Permissions' : '有效权限 (Permissions)' }}</span>
            <div class="kv-tags">
              <span v-for="p in (me.permissions || [])" :key="p" class="mono-code">{{ p }}</span>
              <span v-if="!(me.permissions || []).length" class="muted">{{ lang === 'en' ? 'Role-based access (no extra permission codes)' : '基于角色直接授权（无附加细粒度权限码）' }}</span>
            </div>
          </div>
        </div>
      </section>

      <section class="panel-box">
        <div class="panel-head">
          <div>
            <h3>{{ lang === 'en' ? 'Assigned Business Applications' : '我的可访问业务应用' }}</h3>
            <p class="panel-sub">{{ lang === 'en' ? 'Click an application tile to switch your active JWT context' : '点击应用卡片可立即切换当前 JWT 的业务上下文' }}</p>
          </div>
        </div>

        <div v-if="!myAccess.length" class="empty-state">
          {{ lang === 'en' ? 'No business applications assigned yet. Platform admins can assign apps in Users.' : '当前账号尚未开通任何业务应用。平台管理员可在「用户与访问」里开通。' }}
        </div>

        <div v-else class="tenant-access-stack">
          <div v-for="t in myAccess" :key="t.tenantId" class="tenant-group">
            <div class="tenant-group-header">
              <span class="tenant-group-name">{{ t.tenantName || t.tenantCode }}</span>
              <span class="mono-code">{{ t.tenantCode }}</span>
            </div>
            <div v-if="!t.apps.length" class="muted" style="padding: 8px 0;">{{ lang === 'en' ? 'No apps assigned in this tenant' : '该租户下暂无已开通应用' }}</div>
            <div v-else class="app-tile-grid">
              <button
                v-for="a in t.apps"
                :key="a.code"
                type="button"
                class="app-tile"
                @click="enter(t, a)"
              >
                <div class="app-tile-icon" aria-hidden="true">
                  {{ (a.name || a.code || 'A').charAt(0).toUpperCase() }}
                </div>
                <div class="app-tile-body">
                  <div class="app-tile-title">{{ a.name || a.code }}</div>
                  <div class="app-tile-code">{{ a.code }}</div>
                </div>
              </button>
            </div>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, setSession } from '../api'
import { lang } from '../i18n'

const me = ref(null)
const myAccess = ref([])
const tenants = ref([])
const counts = ref({ tenants: 0, users: 0, apps: 0, roles: 0 })

function tenantNameOf(id) {
  const t = tenants.value.find((x) => x.id === id)
  return t ? `${t.name || t.code} (${t.code})` : id || '—'
}

async function enter(t, a) {
  try {
    const data = await api('/api/v1/auth/switch-context', {
      method: 'POST',
      body: JSON.stringify({ tenantId: t.tenantId, app: a.code })
    })
    if (data?.accessToken) {
      setSession(data)
      me.value = await api('/api/v1/auth/me')
      ElMessage.success(lang.value === 'en' ? `Switched to ${a.name || a.code}` : `已切换上下文至 ${a.name || a.code}`)
    }
  } catch {
    /* api 弹出 */
  }
}

onMounted(async () => {
  me.value = await api('/api/v1/auth/me')
  myAccess.value = (await api('/api/v1/auth/my-access').catch(() => [])) || []
  tenants.value = (await api('/api/v1/tenants').catch(() => [])) || []
  counts.value.tenants = tenants.value.length
  try {
    const allApps = (await api('/api/v1/apps').catch(() => null)) || []
    counts.value.apps = allApps.length
  } catch {
    counts.value.apps = 0
  }
  try {
    const u = await api('/api/v1/users?page=1&size=1')
    counts.value.users = u.total || 0
  } catch { /* ignore */ }
})
</script>

<style scoped>
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.kpi-card {
  background: #ffffff;
  border: 1px solid var(--iam-border);
  border-radius: 8px;
  padding: 18px 20px;
}

.kpi-label {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--iam-text-muted);
}

.kpi-value {
  margin-top: 8px;
  font-size: 28px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--iam-text-primary);
  line-height: 1.15;
}

.kpi-value.mono {
  font-family: var(--iam-font-mono);
  font-size: 22px;
  color: #1d4ed8;
}

.kpi-foot {
  margin-top: 6px;
  font-size: 12px;
  color: #94a3b8;
}

.overview-columns {
  display: grid;
  grid-template-columns: 1.1fr 1fr;
  gap: 16px;
  align-items: start;
}

.panel-box {
  background: #ffffff;
  border: 1px solid var(--iam-border);
  border-radius: 8px;
  padding: 20px 22px;
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--iam-border);
}

.panel-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--iam-text-primary);
}

.panel-sub {
  margin: 3px 0 0;
  font-size: 12.5px;
  color: var(--iam-text-muted);
}

.kv-list {
  display: flex;
  flex-direction: column;
}

.kv-row {
  display: grid;
  grid-template-columns: 150px 1fr;
  gap: 12px;
  align-items: center;
  padding: 11px 0;
  border-bottom: 1px solid #f1f5f9;
}

.kv-row:last-child {
  border-bottom: none;
  padding-bottom: 0;
}

.kv-key {
  font-size: 13px;
  color: var(--iam-text-muted);
}

.kv-val {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--iam-text-primary);
}

.kv-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.role-badge {
  font-family: var(--iam-font-mono);
  font-size: 12px;
  font-weight: 500;
  background: #eff6ff;
  color: #1d4ed8;
  border: 1px solid #bfdbfe;
  padding: 2px 8px;
  border-radius: 4px;
}

.empty-state {
  padding: 28px 16px;
  text-align: center;
  color: var(--iam-text-muted);
  font-size: 13px;
  background: var(--iam-bg-subtle);
  border-radius: 6px;
  margin-top: 16px;
}

.tenant-access-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
  margin-top: 16px;
}

.tenant-group-header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}

.tenant-group-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--iam-text-primary);
}

.app-tile-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(190px, 1fr));
  gap: 10px;
}

.app-tile {
  appearance: none;
  background: var(--iam-bg-subtle);
  border: 1px solid var(--iam-border);
  border-radius: 8px;
  padding: 12px 14px;
  display: flex;
  align-items: center;
  gap: 12px;
  cursor: pointer;
  text-align: left;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.app-tile:hover {
  background: #ffffff;
  border-color: #3b82f6;
}

.app-tile-icon {
  width: 36px;
  height: 36px;
  border-radius: 7px;
  background: #dbeafe;
  color: #1d4ed8;
  font-weight: 600;
  font-size: 15px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.app-tile-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--iam-text-primary);
}

.app-tile-code {
  font-family: var(--iam-font-mono);
  font-size: 11.5px;
  color: var(--iam-text-muted);
}

.muted {
  color: var(--iam-text-muted);
  font-size: 12.5px;
}

@media (max-width: 1024px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .overview-columns {
    grid-template-columns: 1fr;
  }
}
</style>
