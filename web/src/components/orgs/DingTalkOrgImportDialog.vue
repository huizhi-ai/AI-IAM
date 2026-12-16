<template>
  <el-dialog
    :model-value="modelValue"
    :title="screen === 'done' ? tx('导入完成', 'Import finished') : tx('从钉钉导入', 'Import from DingTalk')"
    :width="screen === 'done' ? '720px' : '1100px'"
    :align-center="screen === 'done'"
    :top="screen === 'done' ? '0' : '4vh'"
    :class="['ding-import-dialog', { 'is-done': screen === 'done' }]"
    :close-on-click-modal="false"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    :before-close="onDialogClose"
    @update:model-value="(v) => emit('update:modelValue', v)"
  >
    <div v-if="screen === 'import'" :class="['import-grid', { 'is-locked': busy }]">
      <div v-loading="treeLoading" class="panel">
        <div class="panel-title">
          <span>{{ tx('钉钉组织', 'DingTalk org') }}</span>
          <span class="muted">{{ lang === 'en' ? `${tree.depts.length} departments · ${tree.users.length} people` : `${tree.depts.length} 个部门 · ${tree.users.length} 人` }}</span>
          <span class="muted snapshot">{{ lang === 'en' ? `Snapshot ${tree.snapshotAt ? formatDateTime(tree.snapshotAt) : 'none yet'}` : `快照 ${tree.snapshotAt ? formatDateTime(tree.snapshotAt) : '还没有'}` }}</span>
          <el-button link type="primary" class="right" :disabled="busy" @click="loadImportData">{{ tx('重新加载', 'Reload') }}</el-button>
        </div>
        <div class="panel-tools">
          <el-input v-model="treeKeyword" :disabled="busy" :placeholder="tx('搜索部门或姓名', 'Search department or name')" clearable />
        </div>
        <el-tree
          v-if="treeData.length"
          ref="dingTreeRef"
          :data="treeData"
          node-key="key"
          show-checkbox
          :default-expanded-keys="defaultExpanded"
          :filter-node-method="filterTreeNode"
          :props="{ children: 'children', label: 'label' }"
          :class="['ding-tree', { 'is-locked': busy }]"
          data-test="dt-tree"
          @check="onCheck"
        >
          <template #default="{ data }">
            <span v-if="data.type === 'dept'" class="tnode">
              <span class="node-icon" aria-hidden="true"><svg viewBox="0 0 24 24"><path d="M3 7.5A2.5 2.5 0 0 1 5.5 5H9l2 2h7.5A2.5 2.5 0 0 1 21 9.5v8A2.5 2.5 0 0 1 18.5 20h-13A2.5 2.5 0 0 1 3 17.5z" /></svg></span>
              <span class="tlabel">{{ data.label }}</span>
              <span class="muted">{{ lang === 'en' ? `${data.totalUsers} people` : `${data.totalUsers} 人` }}</span>
              <span v-if="data.dept.importedOrgUnitId" class="mark ok">{{ lang === 'en' ? `Imported ${data.dept.importedOrgUnitName}` : `已导入 ${data.dept.importedOrgUnitName}` }}</span>
            </span>
            <span v-else class="tnode">
              <span class="node-icon person" aria-hidden="true"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="3.2" /><path d="M6.5 19c.8-2.8 2.8-4.2 5.5-4.2s4.7 1.4 5.5 4.2" /></svg></span>
              <span class="tlabel">{{ data.label }}</span>
              <span v-if="data.leader" class="mark warn">{{ tx('负责人', 'Lead') }}</span>
              <span v-if="data.user.problem" class="mark bad">{{ formatDingProblem(data.user.problem, lang) }}</span>
            </span>
          </template>
        </el-tree>
        <div v-else-if="!treeLoading" class="preview-empty">{{ tx('还没有钉钉快照。先到「钉钉组织」手动同步一次。', 'No DingTalk snapshot yet. Sync once from DingTalk org.') }}</div>
        <div class="panel-foot">
          <span class="muted">{{ lang === 'en' ? `${checkedUserCount} selected` : `已选 ${checkedUserCount} 人` }}</span>
          <el-button link type="primary" :disabled="busy" @click="selectAll">{{ tx('全选', 'Select all') }}</el-button>
          <el-button link :disabled="busy" @click="clearSelection">{{ tx('清空', 'Clear') }}</el-button>
          <el-button type="primary" size="small" class="right" :disabled="busy || (!checkedUserCount && !checkedDeptCount)" data-test="dt-move" @click="moveRight">{{ tx('加入预览', 'Add to preview') }}</el-button>
        </div>
      </div>

      <div class="panel">
        <div class="panel-title">
          <span>{{ tx('导入预览', 'Import preview') }}</span>
          <span class="muted">{{ lang === 'en' ? `${preview.length} departments · ${previewUserCount} people` : `${preview.length} 个部门 · ${previewUserCount} 人` }}<span v-if="newAccounts">{{ lang === 'en' ? ` · ${newAccounts} new accounts` : ` · 将新建 ${newAccounts} 个账号` }}</span></span>
          <el-button link type="primary" class="right" :disabled="busy" @click="addDepartment(null)">{{ tx('添加部门', 'Add department') }}</el-button>
          <el-button v-if="preview.length" link type="danger" :disabled="busy" @click="preview = []">{{ tx('清空', 'Clear') }}</el-button>
        </div>
        <div v-if="!preview.length" class="preview-empty">{{ tx('在左侧勾选后点「加入预览」，或先添加部门。部门上可以改名，人员可以拖到别的部门。', 'Select people on the left and click Add to preview, or add a department first. Rename a department in place, and drag people between departments.') }}</div>
        <div v-else class="panel-body">
          <ImportPreviewTree
            :nodes="previewTree"
            @move-user="moveUser"
            @reparent="reparent"
            @rename="renameDepartment"
            @remove-dept="removeDepartment"
            @remove-user="removeUser"
            @add-child="addDepartment"
          />
        </div>
        <div class="panel-foot">
          <template v-if="newAccounts">
            <span class="foot-label"><span class="req" aria-hidden="true">*</span>{{ tx('初始密码', 'Initial password') }}</span>
            <el-input v-model="initialPassword" class="password" size="small" type="password" show-password autocomplete="new-password" :disabled="busy" :placeholder="tx('6–20 位，不发邮件', '6–20 characters, no email')" />
          </template>
          <el-button type="primary" size="small" class="right" :disabled="!preview.length" :loading="importing" data-test="dt-import" @click="confirmImport">{{ tx('确认导入', 'Confirm import') }}</el-button>
        </div>
      </div>
    </div>

    <div v-if="screen === 'import' && (changes.total || importedUnits.length || batches.total)" class="dialog-links">
      <button v-if="changes.total" type="button" class="text-link warn" :disabled="busy" data-test="dt-changes-title" @click="openRecords('changes')">{{ lang === 'en' ? `${changes.total} pending changes` : `${changes.total} 条待确认变更` }}</button>
      <button type="button" class="text-link" :disabled="busy" @click="openRecords(importedUnits.length ? 'units' : 'batches')">{{ tx('查看导入记录', 'Import history') }}</button>
    </div>

    <div v-else-if="screen === 'done'" class="import-result">
      <div class="result-stats">
        <div v-for="item in resultStats" :key="item.key" :class="['stat', { skip: item.key === 'skipped' && item.value }]">
          <b>{{ item.value }}</b>
          <span>{{ item.label }}</span>
        </div>
      </div>
      <div v-if="skippedGroups.length" class="skip-block">
        <div class="skip-head">{{ tx('没有导入的人', 'People not imported') }}</div>
        <div v-for="group in skippedGroups" :key="group.reason" class="skip-group">
          <div class="skip-reason">{{ group.reason }}</div>
          <div class="skip-names">
            <span v-for="(name, index) in group.names" :key="`${group.reason}-${index}`" class="skip-name">{{ name }}</span>
          </div>
        </div>
      </div>
      <div class="result-foot">
        <el-button type="primary" @click="emit('update:modelValue', false)">{{ tx('完成', 'Done') }}</el-button>
      </div>
    </div>

    <div v-else-if="screen === 'records'" class="records">
      <div class="record-head">
        <el-button link type="primary" @click="screen = 'import'">{{ tx('返回导入', 'Back to import') }}</el-button>
        <el-radio-group v-model="recordTab" size="small">
          <el-radio-button value="changes">{{ tx('待确认变更', 'Pending changes') }} {{ changes.total }}</el-radio-button>
          <el-radio-button value="units">{{ tx('已导入', 'Imported') }} {{ importedUnits.length }}</el-radio-button>
          <el-radio-button value="batches">{{ tx('导入记录', 'Import history') }} {{ batches.total }}</el-radio-button>
        </el-radio-group>
      </div>
      <template v-if="recordTab === 'changes'">
        <div class="fold-tools">
          <span class="muted">{{ tx('导入部门在钉钉侧的变化。只记录，不自动应用。', 'Changes to imported departments in DingTalk. Recorded only; nothing is applied automatically.') }}</span>
          <el-select v-model="changeStatus" size="small" style="width: 120px" @change="loadChanges">
            <el-option :label="tx('待处理', 'Pending')" value="PENDING" /><el-option :label="tx('已应用', 'Applied')" value="APPLIED" /><el-option :label="tx('已忽略', 'Dismissed')" value="DISMISSED" /><el-option :label="tx('已失效', 'Obsolete')" value="OBSOLETE" /><el-option :label="tx('全部', 'All')" value="ALL" />
          </el-select>
          <el-button size="small" :loading="detecting" @click="redetect">{{ tx('重新检测', 'Detect again') }}</el-button>
        </div>
        <el-table :data="changes.items" size="small" :empty-text="tx('没有待确认的变更', 'No pending changes')" data-test="dt-changes">
          <el-table-column :label="tx('发现时间', 'Detected')" width="160"><template #default="{ row }">{{ formatDateTime(row.detectedAt) }}</template></el-table-column>
          <el-table-column :label="tx('IAM 部门', 'IAM department')" min-width="140"><template #default="{ row }">{{ row.orgUnitName }}<div class="muted mono-code">{{ row.orgUnitPath }}</div></template></el-table-column>
          <el-table-column :label="tx('类型', 'Type')" width="110"><template #default="{ row }">{{ changeTypeText(row.changeType) }}</template></el-table-column>
          <el-table-column :label="tx('内容', 'Details')" min-width="220" prop="summary" />
          <el-table-column :label="tx('状态', 'Status')" width="90"><template #default="{ row }">{{ changeStatusText(row.status) }}</template></el-table-column>
          <el-table-column :label="tx('操作', 'Actions')" width="130">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING'">
                <el-button v-if="row.changeType !== 'DEPT_MOVED'" link type="primary" @click="applyChange(row)">{{ tx('应用', 'Apply') }}</el-button>
                <el-button link @click="dismissChange(row)">{{ tx('忽略', 'Dismiss') }}</el-button>
              </template>
              <span v-else class="muted">{{ row.resolutionNote }}</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
      <el-table v-else-if="recordTab === 'units'" :data="importedUnits" size="small">
          <el-table-column :label="tx('IAM 部门', 'IAM department')" min-width="160"><template #default="{ row }">{{ row.orgUnitName }} <span class="muted mono-code">{{ row.orgUnitPath }}</span></template></el-table-column>
          <el-table-column :label="tx('来源钉钉部门', 'DingTalk department')" min-width="160"><template #default="{ row }">{{ row.dingName }}（{{ row.dingDeptId }}）</template></el-table-column>
          <el-table-column :label="tx('方式', 'How')" width="90"><template #default="{ row }">{{ row.importMode === 'CREATED' ? tx('新建', 'Created') : tx('并入', 'Linked') }}</template></el-table-column>
          <el-table-column :label="tx('导入时间', 'Imported')" width="160"><template #default="{ row }">{{ formatDateTime(row.importedAt) }}</template></el-table-column>
      </el-table>
      <el-table v-else :data="batches.items" size="small">
          <el-table-column :label="tx('时间', 'Time')" width="160"><template #default="{ row }">{{ formatDateTime(row.startedAt) }}</template></el-table-column>
          <el-table-column :label="tx('操作人', 'Operator')" width="120" prop="operatorName" />
          <el-table-column :label="tx('状态', 'Status')" width="90"><template #default="{ row }"><span :class="['status-pill', runStatusClass(row.status)]">{{ runStatusText(row.status) }}</span></template></el-table-column>
          <el-table-column :label="tx('部门 新建/并入', 'Created / linked')" min-width="140"><template #default="{ row }">{{ row.unitsCreated }} / {{ row.unitsLinked }}</template></el-table-column>
          <el-table-column :label="tx('账号 新建/关联/跳过', 'New / linked / skipped')" min-width="160"><template #default="{ row }">{{ row.usersCreated }} / {{ row.usersLinked }} / {{ row.usersSkipped }}</template></el-table-column>
          <el-table-column :label="tx('错误', 'Error')" min-width="200" show-overflow-tooltip prop="errorMessage" />
      </el-table>
    </div>
  </el-dialog>
</template>

<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../../api'
import { lang } from '../../i18n'
import ImportPreviewTree from './ImportPreviewTree.vue'
import { formatDateTime } from '../../utils/format'
import {
  addPreviewDepartment, buildDingTree, buildPreviewTree, collectKeys, countNewAccounts, formatDingProblem, mergePreview, movePreviewUser,
  removeGroup, reparentPreview, toImportRequest, validatePreview
} from '../../utils/dingtalkImport'

function tx(zh, en) {
  return lang.value === 'en' ? en : zh
}

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  tenantId: { type: String, default: '' },
  start: { type: String, default: 'import' }
})
const emit = defineEmits(['update:modelValue', 'changed'])

const BASE = '/api/v1/dingtalk/org-sync-admin'
const tree = ref({ depts: [], users: [], snapshotAt: null })
const treeLoading = ref(false)
const treeKeyword = ref('')
const dingTreeRef = ref()
const checkedKeys = ref([])
const preview = ref([])
const initialPassword = ref('')
const importing = ref(false)
const confirming = ref(false)
const busy = computed(() => importing.value || confirming.value)
function onDialogClose(done) {
  if (!busy.value) done()
}
const importedUnits = ref([])
const batches = ref({ items: [], total: 0 })
const changes = ref({ items: [], total: 0 })
const changeStatus = ref('PENDING')
const detecting = ref(false)
const screen = ref('import')
const recordTab = ref('changes')
const finished = ref(null)

const treeData = computed(() => buildDingTree(tree.value.depts, tree.value.users))
const deptsById = computed(() => new Map(tree.value.depts.map((d) => [d.dingDeptId, d])))
const allUserKeys = computed(() => collectKeys(treeData.value, 'user'))
const defaultExpanded = computed(() => treeData.value.flatMap((r) => [r.key, ...r.childDepts.map((c) => c.key)]))
const checkedUserCount = computed(() => new Set(checkedKeys.value.filter((k) => k.startsWith('u:')).map((k) => k.split(':').slice(2).join(':'))).size)
const checkedDeptCount = computed(() => checkedKeys.value.filter((k) => k.startsWith('d:')).length)
const previewUserCount = computed(() => new Set(preview.value.flatMap((g) => g.users.map((u) => u.dingUserid))).size)
const newAccounts = computed(() => countNewAccounts(preview.value))
const previewTree = computed(() => buildPreviewTree(preview.value))
const resultStats = computed(() => {
  const batch = finished.value?.batch || {}
  return [
    { key: 'created', value: batch.unitsCreated ?? 0, label: tx('新建部门', 'Departments created') },
    { key: 'linked', value: batch.unitsLinked ?? 0, label: tx('并入或复用', 'Linked or reused') },
    { key: 'usersCreated', value: batch.usersCreated ?? 0, label: tx('新建账号', 'Accounts created') },
    { key: 'usersLinked', value: batch.usersLinked ?? 0, label: tx('关联已有', 'Accounts linked') },
    { key: 'skipped', value: batch.usersSkipped ?? 0, label: tx('跳过', 'Skipped') }
  ]
})
const skippedGroups = computed(() => {
  const groups = new Map()
  for (const user of finished.value?.users || []) {
    if (user.action !== 'SKIPPED') continue
    const reason = user.reason || tx('未说明原因', 'No reason given')
    const names = groups.get(reason) || []
    names.push(user.name || user.dingUserid)
    groups.set(reason, names)
  }
  return [...groups.entries()].map(([reason, names]) => ({ reason, names }))
})

watch(treeKeyword, (v) => dingTreeRef.value?.filter(v))
watch(() => props.modelValue, (open) => {
  if (!open) return
  screen.value = props.start === 'changes' ? 'records' : 'import'
  recordTab.value = props.start === 'changes' ? 'changes' : 'units'
  loadImportData()
})

function openRecords(tab) {
  recordTab.value = tab
  screen.value = 'records'
}

function filterTreeNode(value, data) {
  if (!value) return true
  const kw = value.toLowerCase()
  return String(data.label || '').toLowerCase().includes(kw)
    || (data.type === 'user' && String(data.user.email || data.user.orgEmail || '').toLowerCase().includes(kw))
}
function onCheck() {
  checkedKeys.value = dingTreeRef.value?.getCheckedKeys() || []
}
function selectAll() {
  if (busy.value) return
  dingTreeRef.value?.setCheckedKeys(allUserKeys.value)
  onCheck()
}
function clearSelection() {
  if (busy.value) return
  dingTreeRef.value?.setCheckedKeys([])
  onCheck()
}
function moveRight() {
  if (busy.value) return
  const nodes = dingTreeRef.value?.getCheckedNodes(false, false) || []
  preview.value = mergePreview(preview.value, nodes, deptsById.value)
  clearSelection()
}
function addDepartment(parentDingDeptId) {
  if (busy.value) return
  preview.value = addPreviewDepartment(preview.value, parentDingDeptId, tx('新部门', 'New department'))
}
function previewErrorText(error) {
  const name = error.name || ''
  if (error.code === 'need-name') return tx(`「${name}」需要填写 IAM 部门名称`, `“${name}” needs an IAM department name`)
  if (error.code === 'need-target') return tx(`「${name}」请选择要并入的 IAM 部门`, `“${name}” needs an IAM department to link into`)
  if (error.code === 'need-parent') return tx(`「${name}」请选择上级 IAM 部门，或改为顶级`, `“${name}” needs a parent IAM department, or make it top-level`)
  return error
}
function moveUser(payload) {
  if (busy.value) return
  preview.value = movePreviewUser(preview.value, payload.fromDeptId, payload.userid, payload.toDeptId)
}
function reparent(payload) {
  if (busy.value) return
  preview.value = reparentPreview(preview.value, payload.deptId, payload.parentDingDeptId)
}
function renameDepartment(payload) {
  if (busy.value) return
  const group = preview.value.find((item) => item.dingDeptId === payload.deptId)
  if (group) group.name = payload.name
}
function removeDepartment(id) {
  if (busy.value) return
  preview.value = removeGroup(preview.value, id)
}
function removeUser(payload) {
  if (busy.value) return
  const group = preview.value.find((item) => item.dingDeptId === payload.deptId)
  if (group) group.users = group.users.filter((user) => user.dingUserid !== payload.userid)
}

async function confirmImport() {
  const errors = validatePreview(preview.value).map(previewErrorText)
  const pwdLength = (initialPassword.value || '').length
  if (newAccounts.value && (pwdLength < 6 || pwdLength > 20)) {
    errors.push(tx('有人需要新建账号，请填写 6–20 位的初始密码', 'Someone needs a new account. Enter an initial password of 6–20 characters.'))
  }
  if (errors.length) {
    await ElMessageBox.alert(errors.join('\n'), tx('请先完善导入预览', 'Finish the preview first'), { type: 'warning' }).catch(() => {})
    return
  }
  confirming.value = true
  try {
    await ElMessageBox.confirm(
      tx(
        `将导入 ${preview.value.length} 个部门、${previewUserCount.value} 人（新建 ${newAccounts.value} 个账号，不发邮件，不分配应用和角色）。导入的部门以后不会被自动同步改名或改层级，钉钉侧变化会出现在下方「待确认变更」。确定导入？`,
        `Import ${preview.value.length} departments and ${previewUserCount.value} people (${newAccounts.value} new accounts, no email, no apps or roles). Imported departments are not renamed or moved by automatic sync. DingTalk changes show up under Pending changes. Import now?`
      ),
      tx('确认导入', 'Confirm import'),
      { type: 'warning', confirmButtonText: tx('导入', 'Import'), cancelButtonText: tx('取消', 'Cancel') })
  }
  catch {
    confirming.value = false
    return
  }
  importing.value = true
  try {
    const result = await api(`${BASE}/import`, { method: 'POST', body: JSON.stringify(toImportRequest(props.tenantId, preview.value, initialPassword.value)) })
    finished.value = result
    screen.value = 'done'
    preview.value = []
    initialPassword.value = ''
    await loadImportData()
    emit('changed')
  }
  catch {
    // api 已弹出原因
  }
  finally {
    importing.value = false
    confirming.value = false
  }
}

async function loadTree() {
  if (!props.tenantId) return
  treeLoading.value = true
  try {
    tree.value = await api(`${BASE}/tree?tenantId=${props.tenantId}`)
    checkedKeys.value = []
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
async function loadChanges() {
  if (!props.tenantId) return
  try {
    changes.value = await api(`${BASE}/pending-changes?tenantId=${props.tenantId}&status=${changeStatus.value}&size=200`)
  }
  catch (e) {
    ElMessage.error(e.message)
  }
}
async function loadImportData() {
  if (!props.tenantId) return
  await Promise.all([
    loadTree(),
    loadChanges(),
    api(`${BASE}/imported-units?tenantId=${props.tenantId}`).then((u) => { importedUnits.value = u || [] }).catch(() => {}),
    api(`${BASE}/imports?tenantId=${props.tenantId}`).then((b) => { batches.value = b || { items: [], total: 0 } }).catch(() => {})
  ])
}
async function redetect() {
  detecting.value = true
  try {
    const r = await api(`${BASE}/pending-changes/detect`, { method: 'POST' })
    ElMessage.success(lang.value === 'en'
      ? `Detection finished: ${r.unitsChecked} imported departments checked, ${r.newChanges} new, ${r.obsoleted} obsolete`
      : `检测完成：${r.unitsChecked} 个导入部门，新增 ${r.newChanges} 条，失效 ${r.obsoleted} 条`)
    await loadChanges()
    emit('changed')
  }
  catch {
    // api 已弹出原因
  }
  finally {
    detecting.value = false
  }
}
async function applyChange(row) {
  let body = {}
  const needPassword = row.changeType === 'MEMBER_JOINED'
  const tips = lang.value === 'en'
    ? {
        MEMBER_JOINED: 'Add this person to the IAM department. If they have no IAM account, the initial password below creates one. No email is sent and no role is granted.',
        MEMBER_LEFT: 'Remove this person from the IAM department. The account and roles stay.',
        DEPT_RENAMED: `Rename the IAM department to “${row.newValue}”.`,
        DEPT_REMOVED: 'Disable this IAM department.'
      }
    : {
        MEMBER_JOINED: '把此人加入该 IAM 部门（IAM 里没有账号会用下面的初始密码新建，不发邮件、不给角色）。',
        MEMBER_LEFT: '把此人从该 IAM 部门移除（账号、角色不变）。',
        DEPT_RENAMED: `把 IAM 部门改名为「${row.newValue}」。`,
        DEPT_REMOVED: '停用该 IAM 部门。'
      }
  try {
    if (needPassword) {
      const { value } = await ElMessageBox.prompt(
        `${tips[row.changeType]}\n${tx('如此人已有 IAM 账号可留空。', 'Leave this blank if they already have an IAM account.')}`,
        tx('应用变更', 'Apply change'),
        { inputType: 'password', inputPlaceholder: tx('初始密码（可留空）', 'Initial password (optional)'), confirmButtonText: tx('应用', 'Apply'), cancelButtonText: tx('取消', 'Cancel') })
      body = { initialPassword: value || null }
    }
    else {
      await ElMessageBox.confirm(tips[row.changeType] || tx('应用此变更？', 'Apply this change?'), tx('应用变更', 'Apply change'), { type: 'warning', confirmButtonText: tx('应用', 'Apply'), cancelButtonText: tx('取消', 'Cancel') })
    }
  }
  catch {
    return
  }
  try {
    await api(`${BASE}/pending-changes/${row.id}/apply`, { method: 'POST', body: JSON.stringify(body) })
    ElMessage.success(tx('已应用', 'Applied'))
    await Promise.all([loadChanges(), loadTree()])
    emit('changed')
  }
  catch {
    // api 已弹出原因
  }
}
async function dismissChange(row) {
  try {
    await ElMessageBox.confirm(
      tx('忽略后 IAM 保持现状，以后不再提示这条变化。', 'IAM stays as it is, and this change will not be shown again.'),
      tx('忽略变更', 'Dismiss change'),
      { type: 'info', confirmButtonText: tx('忽略', 'Dismiss'), cancelButtonText: tx('取消', 'Cancel') })
  }
  catch {
    return
  }
  try {
    await api(`${BASE}/pending-changes/${row.id}/dismiss`, { method: 'POST', body: '{}' })
    ElMessage.success(tx('已忽略', 'Dismissed'))
    await loadChanges()
    emit('changed')
  }
  catch {
    // api 已弹出原因
  }
}
function changeTypeText(t) {
  const zh = { DEPT_RENAMED: '部门改名', DEPT_MOVED: '上级变化', DEPT_REMOVED: '部门删除', MEMBER_JOINED: '新成员', MEMBER_LEFT: '成员离开' }
  const en = { DEPT_RENAMED: 'Renamed', DEPT_MOVED: 'Parent changed', DEPT_REMOVED: 'Department removed', MEMBER_JOINED: 'Member joined', MEMBER_LEFT: 'Member left' }
  return (lang.value === 'en' ? en : zh)[t] || t
}
function changeStatusText(s) {
  const zh = { PENDING: '待处理', APPLIED: '已应用', DISMISSED: '已忽略', OBSOLETE: '已失效' }
  const en = { PENDING: 'Pending', APPLIED: 'Applied', DISMISSED: 'Dismissed', OBSOLETE: 'Obsolete' }
  return (lang.value === 'en' ? en : zh)[s] || s
}
function runStatusText(s) {
  const zh = { RUNNING: '进行中', SUCCESS: '成功', FAILED: '失败', SKIPPED: '已跳过' }
  const en = { RUNNING: 'Running', SUCCESS: 'Succeeded', FAILED: 'Failed', SKIPPED: 'Skipped' }
  return (lang.value === 'en' ? en : zh)[s] || s
}
function runStatusClass(s) {
  return { RUNNING: 'is-warning', SUCCESS: 'is-active', FAILED: 'is-danger', SKIPPED: 'is-disabled' }[s] || ''
}
</script>

<style>
.ding-import-dialog .el-dialog__body { max-height: calc(100vh - 160px); overflow: auto; }
.el-overlay-dialog:has(.ding-import-dialog.is-done) {
  display: flex;
  align-items: safe center;
  justify-content: center;
}
.ding-import-dialog.is-done { margin: auto; }
</style>
<style scoped>
.lead { margin: 0 0 12px; color: #5f6368; font-size: 13px; line-height: 1.5; }
.muted { color: #5f6368; font-size: 12px; }
.mb8 { margin-bottom: 8px; }
.ml8 { margin-left: 8px; }
.import-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; height: min(620px, calc(100vh - 200px)); }
.panel { background: #fff; border: 1px solid var(--iam-border); border-radius: 8px; min-width: 0; min-height: 0; overflow: hidden; display: flex; flex-direction: column; }
.panel-title, .panel-foot { flex: none; height: 48px; padding: 0 12px 0 16px; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 500; color: #202124; }
.panel-title { border-bottom: 1px solid var(--iam-border-light); }
.panel-title .muted { font-weight: 400; }
.panel-foot { border-top: 1px solid var(--iam-border-light); flex-wrap: nowrap; }
.panel-foot .foot-label { font-size: 13px; font-weight: 400; white-space: nowrap; }
.panel-foot .req { margin-right: 4px; color: var(--el-color-danger); }
.panel-foot .password { width: 196px; font-weight: 400; }
.right { margin-left: auto; }
.panel-tools { flex: none; padding: 12px 12px 4px; }
.panel-body, .ding-tree, .preview-empty { flex: 1; min-height: 0; overflow: auto; }
.preview-empty { display: flex; align-items: center; justify-content: center; padding: 24px; text-align: center; color: #5f6368; font-size: 13px; line-height: 1.6; }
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
.ding-tree.is-locked,
.import-grid.is-locked .panel-body { pointer-events: none; }
.text-link:disabled { color: #9aa0a6; cursor: default; }
.group-card { border: 1px solid var(--iam-border-light); border-radius: 8px; padding: 12px; margin: 12px; background: #fff; }
.group-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.dialog-links { display: flex; align-items: center; gap: 16px; margin-top: 12px; }
.text-link { padding: 0; border: 0; background: transparent; color: #1a73e8; font: inherit; font-size: 13px; font-weight: 500; cursor: pointer; }
.text-link.warn { color: #b06000; }
.import-result { padding: 4px 4px 0; }
.result-stats { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; }
.stat { padding: 14px 12px; border: 1px solid var(--iam-border); border-radius: 8px; background: #f8f9fa; }
.stat b { display: block; font-size: 28px; font-weight: 500; line-height: 1.15; color: #202124; }
.stat span { display: block; margin-top: 4px; color: #5f6368; font-size: 12px; }
.stat.skip b { color: #c5221f; }
.skip-block { margin-top: 16px; border: 1px solid var(--iam-border); border-radius: 8px; overflow: hidden; }
.skip-head { padding: 12px 16px; border-bottom: 1px solid var(--iam-border-light); font-size: 13px; font-weight: 500; color: #202124; }
.skip-group { padding: 12px 16px; }
.skip-group + .skip-group { border-top: 1px solid var(--iam-border-light); }
.skip-reason { margin-bottom: 8px; color: #5f6368; font-size: 12px; line-height: 1.5; }
.skip-names { display: flex; flex-wrap: wrap; gap: 6px; max-height: 168px; overflow: auto; }
.skip-name { height: 24px; padding: 0 8px; border-radius: 12px; background: #f1f3f4; color: #202124; font-size: 12px; line-height: 24px; }
.result-foot { display: flex; justify-content: flex-end; margin-top: 16px; }
.records { min-height: 360px; }
.record-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 8px; }
.fold-tools { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin: 8px 0; }
@media (max-width: 1100px) {
  .import-grid { grid-template-columns: 1fr; height: auto; }
  .panel { height: 420px; }
}
</style>
