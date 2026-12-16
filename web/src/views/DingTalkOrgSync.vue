<template>
  <div class="page-shell fit">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'DingTalk org' : '钉钉组织' }}</h2>
        <p class="page-subtitle">{{ lang === 'en' ? 'The DingTalk directory snapshot. Sync updates this mirror and does not change IAM departments by itself.' : '钉钉通讯录的部门与人员。同步只更新这份快照，不会直接改 IAM 的组织。' }}</p>
      </div>
      <el-button type="primary" :loading="triggering" :disabled="!canTrigger" data-test="dt-trigger" @click="triggerSync">{{ lang === 'en' ? 'Sync now' : '手动触发同步' }}</el-button>
    </div>

    <div class="board">
    <div v-loading="treeLoading" class="panel">
      <div class="panel-title">
        <span class="muted">{{ tree.depts.length }} {{ lang === 'en' ? 'departments' : '个部门' }} · {{ tree.users.length }} {{ lang === 'en' ? 'people' : '人' }}</span>
        <span class="muted snapshot">{{ lang === 'en' ? 'Snapshot' : '快照' }} {{ tree.snapshotAt ? formatDateTime(tree.snapshotAt) : (lang === 'en' ? 'none yet' : '还没有') }}</span>
      </div>
      <div class="panel-tools">
        <el-input v-model="treeKeyword" :placeholder="lang === 'en' ? 'Search department or name' : '搜索部门或姓名'" clearable />
        <el-button @click="loadTree">{{ lang === 'en' ? 'Reload' : '重新加载' }}</el-button>
      </div>
      <el-tree
        v-if="treeData.length"
        ref="dingTreeRef"
        :data="treeData"
        node-key="key"
        :default-expanded-keys="defaultExpanded"
        :filter-node-method="filterTreeNode"
        :props="{ children: 'children', label: 'label' }"
        class="ding-tree"
        data-test="dt-org-tree"
      >
        <template #default="{ data }">
          <span v-if="data.type === 'dept'" class="tnode">
            <span class="node-icon" aria-hidden="true"><svg viewBox="0 0 24 24"><path d="M3 7.5A2.5 2.5 0 0 1 5.5 5H9l2 2h7.5A2.5 2.5 0 0 1 21 9.5v8A2.5 2.5 0 0 1 18.5 20h-13A2.5 2.5 0 0 1 3 17.5z" /></svg></span>
            <span class="tlabel">{{ data.label }}</span>
            <span class="muted">{{ data.totalUsers }} {{ lang === 'en' ? 'people' : '人' }}</span>
            <span v-if="data.dept.importedOrgUnitId" class="mark ok">{{ lang === 'en' ? 'Imported' : '已导入' }} {{ data.dept.importedOrgUnitName }}</span>
          </span>
          <span v-else class="tnode">
            <span class="node-icon person" aria-hidden="true"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="3.2" /><path d="M6.5 19c.8-2.8 2.8-4.2 5.5-4.2s4.7 1.4 5.5 4.2" /></svg></span>
            <span class="tlabel">{{ data.label }}</span>
            <span v-if="data.leader" class="mark warn">{{ lang === 'en' ? 'Lead' : '负责人' }}</span>
            <span v-if="data.user.title" class="muted">{{ data.user.title }}</span>
            <span v-if="data.user.iamUserId" class="mark">{{ lang === 'en' ? 'Has account' : '已有账号' }}</span>
            <span v-else-if="data.user.problem" class="mark bad">{{ data.user.problem }}</span>
          </span>
        </template>
      </el-tree>
      <el-empty v-else-if="!treeLoading" :description="lang === 'en' ? 'No snapshot yet. Use Sync now to pull the DingTalk directory.' : '还没有钉钉快照。点右上角「手动触发同步」拉取部门和人员。'" />
    </div>

    <aside class="sync-side">
      <div v-loading="statusLoading" class="side-card">
        <div class="side-head">
          <h3>{{ lang === 'en' ? 'Schedule' : '定时同步' }}</h3>
          <el-button link type="primary" @click="refreshOps">{{ lang === 'en' ? 'Refresh' : '刷新' }}</el-button>
        </div>
        <div class="facts">
          <div><span class="k">{{ lang === 'en' ? 'Sync' : '组织同步' }}</span><span :class="['status-pill', status.orgSyncEnabled ? 'is-active' : 'is-disabled']">{{ status.orgSyncEnabled ? (lang === 'en' ? 'On' : '已启用') : (lang === 'en' ? 'Off' : '未启用') }}</span></div>
          <div><span class="k">{{ lang === 'en' ? 'Schedule' : '定时任务' }}</span><span :class="['status-pill', status.scheduleEnabled ? 'is-active' : 'is-disabled']">{{ status.scheduleEnabled ? (lang === 'en' ? 'On' : '生效中') : (lang === 'en' ? 'Off' : '未生效') }}</span><span v-if="status.running" class="status-pill is-warning">{{ lang === 'en' ? 'Running' : '同步中' }}</span></div>
          <div><span class="k">{{ lang === 'en' ? 'Plan' : '计划' }}</span><span>{{ cronText }}<template v-if="status.zone"> · {{ status.zone }}</template></span></div>
          <div><span class="k">{{ lang === 'en' ? 'Next' : '下次' }}</span><span>{{ status.scheduleEnabled && status.nextRunAt ? formatDateTime(status.nextRunAt) : '—' }}</span></div>
          <div><span class="k">{{ lang === 'en' ? 'Last success' : '上次成功' }}</span><span>{{ status.latestSuccessRun ? formatDateTime(status.latestSuccessRun.finishedAt) : (lang === 'en' ? 'Never' : '从未') }}</span></div>
        </div>
        <p class="muted hint">
          <template v-if="status.running">{{ lang === 'en' ? 'A sync is running. Only one can run at a time.' : '同步进行中，同一时间只能跑一个。' }}</template>
          <template v-else-if="status.inQuietWindow">{{ lang === 'en' ? `Manual sync waits until ${status.manualQuietMinutes} minutes after the hour or half-hour.` : `现在处于整点/半点前后 ${status.manualQuietMinutes} 分钟，请错开后再手动同步。` }}</template>
          <template v-else-if="!status.configured">{{ lang === 'en' ? 'Sync is off or clientId / clientSecret is missing.' : '同步未启用或未配置，不能手动触发。' }}</template>
          <template v-else>{{ lang === 'en' ? 'Manual sync pulls the full directory in the background.' : '手动同步会全量拉取钉钉通讯录，在后台执行。' }}</template>
        </p>
      </div>

      <div class="side-card runs-card">
        <div class="side-head">
          <h3>{{ lang === 'en' ? 'History' : '同步记录' }}</h3>
          <span class="muted">{{ runs.total }}</span>
        </div>
        <div class="run-filters">
          <el-select v-model="runFilter.triggerType" clearable :placeholder="lang === 'en' ? 'Trigger' : '触发'" size="small" @change="loadRuns(1)">
            <el-option :label="lang === 'en' ? 'Scheduled' : '定时'" value="SCHEDULED" />
            <el-option :label="lang === 'en' ? 'Manual' : '手动'" value="MANUAL" />
          </el-select>
          <el-select v-model="runFilter.status" clearable :placeholder="lang === 'en' ? 'Status' : '状态'" size="small" @change="loadRuns(1)">
            <el-option v-for="s in ['RUNNING', 'SUCCESS', 'FAILED', 'SKIPPED']" :key="s" :label="runStatusText(s)" :value="s" />
          </el-select>
        </div>
        <div v-loading="runsLoading" class="run-list" data-test="dt-runs">
          <template v-for="row in runs.items" :key="row.id">
            <button type="button" class="run-row" @click="openRun = openRun === row.id ? '' : row.id">
              <span class="run-time">{{ formatDateTime(row.startedAt) }}</span>
              <span class="run-who">{{ triggerText(row) }}</span>
              <span :class="['status-pill', runStatusClass(row.status)]">{{ runStatusText(row.status) }}</span>
            </button>
            <div v-if="openRun === row.id" class="run-detail">
              <div>{{ lang === 'en' ? 'Duration' : '耗时' }} {{ duration(row) || '—' }} · {{ lang === 'en' ? 'Calls' : '调用' }} {{ row.apiCalls }}</div>
              <div>{{ lang === 'en' ? `Departments ${row.deptUpserted}, people ${row.userUpserted}; disabled departments ${row.deptDisabled}, disabled people ${row.userDisabled}` : `部门 ${row.deptUpserted}，人员 ${row.userUpserted}；停用部门 ${row.deptDisabled}、停用人员 ${row.userDisabled}` }}</div>
              <div v-if="row.unitsCreated == null">{{ lang === 'en' ? 'IAM org was not written' : '正式组织未写入' }}</div>
              <div v-else>{{ lang === 'en' ? `IAM departments created ${row.unitsCreated} / updated ${row.unitsUpdated} / disabled ${row.unitsDisabled}` : `正式部门 新建 ${row.unitsCreated} / 更新 ${row.unitsUpdated} / 停用 ${row.unitsDisabled}` }}</div>
              <div v-if="row.errorMessage"><pre class="err">{{ row.errorMessage }}</pre></div>
            </div>
          </template>
          <el-empty v-if="!runsLoading && !runs.items.length" :image-size="64" :description="lang === 'en' ? 'No runs yet' : '还没有同步记录'" />
        </div>
        <el-pagination class="pager" layout="prev, next" :total="runs.total" :page-size="runs.size" :current-page="runs.page" @current-change="loadRuns" />
      </div>
    </aside>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { useTenantScope } from '../composables/useTenantScope'
import { lang } from '../i18n'
import { formatDateTime } from '../utils/format'
import { buildDingTree } from '../utils/dingtalkImport'

const BASE = '/api/v1/dingtalk/org-sync-admin'
const { tenantId, initTenants } = useTenantScope()

const status = ref({})
const statusLoading = ref(false)
const triggering = ref(false)
let pollTimer = null

const canTrigger = computed(() => status.value.configured && !status.value.running && !status.value.inQuietWindow)
const cronText = computed(() => describeCron(status.value.cron))

function describeCron(cron) {
  if (!cron || cron.trim() === '-') return lang.value === 'en' ? 'Off' : '已关闭'
  const p = cron.trim().split(/\s+/)
  if (p.length !== 6) return cron
  const [sec, min, hour, dom, mon, dow] = p
  const en = lang.value === 'en'
  const days = en
    ? { MON: 'Monday', TUE: 'Tuesday', WED: 'Wednesday', THU: 'Thursday', FRI: 'Friday', SAT: 'Saturday', SUN: 'Sunday' }
    : { MON: '周一', TUE: '周二', WED: '周三', THU: '周四', FRI: '周五', SAT: '周六', SUN: '周日' }
  const time = /^\d+$/.test(hour) && /^\d+$/.test(min) ? `${hour.padStart(2, '0')}:${min.padStart(2, '0')}${sec !== '0' ? `:${sec}` : ''}` : (en ? `${hour}:${min}` : `${hour}时${min}分`)
  if (dom === '*' && mon === '*' && days[dow]) return en ? `Every ${days[dow]} ${time}` : `每${days[dow]} ${time}`
  if (dom === '*' && mon === '*' && (dow === '*' || dow === '?')) return en ? `Every day ${time}` : `每天 ${time}`
  return cron
}

async function loadStatus() {
  statusLoading.value = true
  try {
    status.value = await api(`${BASE}/status`)
  }
  catch (e) {
    ElMessage.error(e.message)
  }
  finally {
    statusLoading.value = false
  }
  schedulePoll()
}

function schedulePoll() {
  clearTimeout(pollTimer)
  if (status.value.running) {
    pollTimer = setTimeout(async () => {
      const wasRunning = status.value.running
      await loadStatus()
      if (wasRunning && !status.value.running) {
        ElMessage.success(lang.value === 'en' ? 'Sync finished' : '同步已结束')
        await Promise.all([loadTree(), loadRuns(1)])
      }
    }, 5000)
  }
}

async function triggerSync() {
  try {
    await ElMessageBox.confirm(
      lang.value === 'en'
        ? 'This pulls the full DingTalk directory. Only one sync can run at a time. Start now?'
        : '将全量拉取钉钉通讯录（部门 + 人员），一次只跑一个。确定现在同步？',
      lang.value === 'en' ? 'Sync now' : '手动触发同步',
      { type: 'warning', confirmButtonText: lang.value === 'en' ? 'Start' : '开始同步', cancelButtonText: lang.value === 'en' ? 'Cancel' : '取消' })
  }
  catch {
    return
  }
  triggering.value = true
  try {
    const r = await api(`${BASE}/trigger`, { method: 'POST' })
    ElMessage.success(r?.message || (lang.value === 'en' ? 'Sync started' : '已开始同步'))
    await loadStatus()
  }
  catch {
    // api 已弹出原因
  }
  finally {
    triggering.value = false
  }
}

const runs = ref({ items: [], total: 0, page: 1, size: 20 })
const runFilter = ref({ triggerType: '', status: '' })
const runsLoading = ref(false)
const openRun = ref('')

async function loadRuns(page = 1) {
  runsLoading.value = true
  try {
    const q = new URLSearchParams({ page: String(page), size: '20' })
    if (runFilter.value.triggerType) q.set('triggerType', runFilter.value.triggerType)
    if (runFilter.value.status) q.set('status', runFilter.value.status)
    runs.value = await api(`${BASE}/runs?${q}`)
    openRun.value = ''
  }
  catch (e) {
    ElMessage.error(e.message)
  }
  finally {
    runsLoading.value = false
  }
}

function refreshOps() {
  loadStatus()
  loadRuns(runs.value.page || 1)
}

function triggerText(row) {
  if (row.triggerType === 'SCHEDULED') return lang.value === 'en' ? 'Scheduled' : '定时'
  return `${lang.value === 'en' ? 'Manual' : '手动'}${row.triggeredByName ? ` · ${row.triggeredByName}` : ''}`
}
function runStatusText(s) {
  const zh = { RUNNING: '进行中', SUCCESS: '成功', FAILED: '失败', SKIPPED: '已跳过' }
  const en = { RUNNING: 'Running', SUCCESS: 'Success', FAILED: 'Failed', SKIPPED: 'Skipped' }
  return (lang.value === 'en' ? en : zh)[s] || s
}
function runStatusClass(s) {
  return { RUNNING: 'is-warning', SUCCESS: 'is-active', FAILED: 'is-danger', SKIPPED: 'is-disabled' }[s] || ''
}
function duration(row) {
  if (!row.startedAt || !row.finishedAt) return ''
  const sec = Math.round((new Date(row.finishedAt) - new Date(row.startedAt)) / 1000)
  return sec < 60 ? `${sec}s` : `${Math.floor(sec / 60)}m${sec % 60}s`
}

const tree = ref({ depts: [], users: [], snapshotAt: null })
const treeLoading = ref(false)
const treeKeyword = ref('')
const dingTreeRef = ref()
const treeData = computed(() => buildDingTree(tree.value.depts, tree.value.users))
const defaultExpanded = computed(() => treeData.value.flatMap((r) => [r.key, ...r.childDepts.map((c) => c.key)]))

watch(treeKeyword, (v) => dingTreeRef.value?.filter(v))
watch(tenantId, () => { if (tenantId.value) loadTree() })

function filterTreeNode(value, data) {
  if (!value) return true
  const kw = value.toLowerCase()
  return String(data.label || '').toLowerCase().includes(kw)
    || (data.type === 'user' && String(data.user.email || data.user.orgEmail || '').toLowerCase().includes(kw))
}

async function loadTree() {
  if (!tenantId.value) return
  treeLoading.value = true
  try {
    tree.value = await api(`${BASE}/tree?tenantId=${tenantId.value}`)
    await nextTick()
    if (treeKeyword.value) dingTreeRef.value?.filter(treeKeyword.value)
  }
  catch (e) {
    ElMessage.error(e.message)
  }
  finally {
    treeLoading.value = false
  }
}

onMounted(async () => {
  await initTenants().catch(() => {})
  await Promise.all([loadStatus(), loadTree(), loadRuns(1)])
})
onBeforeUnmount(() => clearTimeout(pollTimer))
</script>

<style scoped>
.fit { flex: 1; min-height: 0; }
.board { flex: 1; min-height: 0; display: grid; grid-template-columns: minmax(0, 1fr) 320px; gap: 16px; align-items: stretch; }
.panel, .sync-side { min-width: 0; min-height: 0; }
.panel { background: #fff; border: 1px solid var(--iam-border); border-radius: 8px; overflow: hidden; display: flex; flex-direction: column; }
.panel-title { flex: none; height: 48px; padding: 0 16px; border-bottom: 1px solid var(--iam-border-light); display: flex; align-items: center; gap: 8px; }
.snapshot { margin-left: auto; }
.panel-tools { flex: none; display: flex; align-items: center; gap: 8px; padding: 12px 12px 4px; }
.panel-tools .el-input { flex: 1; min-width: 0; }
.ding-tree, .panel > .el-empty { flex: 1; min-height: 0; overflow: auto; }
.tnode { display: inline-flex; align-items: center; gap: 6px; min-width: 0; padding: 3px 0; font-size: 13px; }
.tlabel { color: #202124; }
.node-icon { flex: none; width: 16px; height: 16px; color: #5f6368; }
.node-icon svg { width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linejoin: round; stroke-linecap: round; }
.node-icon.person svg { stroke-width: 1.6; }
.mark { flex: none; height: 20px; padding: 0 6px; border-radius: 10px; background: #f1f3f4; color: #5f6368; font-size: 11px; line-height: 20px; }
.mark.ok { background: #e6f4ea; color: #137333; }
.mark.warn { background: #fef7e0; color: #b06000; }
.mark.bad { background: #fce8e6; color: #c5221f; }
.ding-tree :deep(.el-tree-node__content) { height: auto; align-items: center; border-radius: 8px; }
.sync-side { display: flex; flex-direction: column; gap: 12px; }
.side-card { background: #fff; border: 1px solid var(--iam-border); border-radius: 8px; padding: 4px 14px 12px; }
.runs-card { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.side-head { display: flex; align-items: center; justify-content: space-between; height: 40px; flex: none; }
.side-head h3 { margin: 0; font-size: 14px; font-weight: 500; }
.facts { display: flex; flex-direction: column; gap: 8px; font-size: 13px; color: #202124; }
.facts > div { display: flex; align-items: center; gap: 8px; min-width: 0; }
.k { flex: none; width: 64px; color: #5f6368; font-size: 12px; }
.hint { margin: 10px 0 0; line-height: 1.5; }
.run-filters { display: flex; gap: 8px; flex: none; padding-bottom: 8px; }
.run-filters .el-select { flex: 1; }
.run-list { flex: 1; min-height: 0; overflow: auto; }
.run-row { width: 100%; display: grid; grid-template-columns: 1fr auto; gap: 2px 8px; padding: 8px 4px; border: 0; border-bottom: 1px solid var(--iam-border-light); background: transparent; text-align: left; cursor: pointer; }
.run-row:hover { background: #f8f9fa; }
.run-time { grid-column: 1; color: #202124; font-size: 13px; }
.run-who { grid-column: 1; color: #5f6368; font-size: 12px; }
.run-row .status-pill { grid-column: 2; grid-row: 1 / span 2; align-self: center; }
.muted { color: #5f6368; font-size: 12px; }
.pager { margin-top: 8px; justify-content: flex-end; display: flex; flex: none; }
.run-detail { padding: 8px 4px 10px; line-height: 1.6; font-size: 12px; color: #3c4043; background: #f8f9fa; border-radius: 6px; }
.err { white-space: pre-wrap; margin: 4px 0 0; font-family: var(--iam-font-mono); font-size: 12px; }
@media (max-width: 1100px) {
  .board { grid-template-columns: 1fr; }
  .sync-side { order: -1; }
  .runs-card { max-height: 280px; }
  .panel { min-height: 420px; }
}
</style>
