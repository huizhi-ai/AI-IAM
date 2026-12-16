<template>
  <div class="preview-nodes">
    <div
      v-for="node in nodes"
      :key="node.dingDeptId"
      class="preview-branch"
      @dragover="onDragOver($event, node)"
      @dragleave="onDragLeave($event, node)"
      @drop="onDrop($event, node)"
    >
      <div
        :class="['dept-row', { over: overId === node.dingDeptId && overOk, bad: overId === node.dingDeptId && !overOk }]"
        data-test="dt-group"
        :draggable="canDrag(node)"
        @dragstart="onDeptDragStart($event, node)"
      >
        <span class="folder" aria-hidden="true"><svg viewBox="0 0 24 24"><path d="M3 7.5A2.5 2.5 0 0 1 5.5 5H9l2 2h7.5A2.5 2.5 0 0 1 21 9.5v8A2.5 2.5 0 0 1 18.5 20h-13A2.5 2.5 0 0 1 3 17.5z" /></svg></span>
        <input
          v-if="editingId === node.dingDeptId"
          ref="nameInput"
          v-model="draft"
          class="name-input"
          maxlength="128"
          @click.stop
          @keydown.enter="commitRename(node)"
          @keydown.esc="editingId = null"
          @blur="commitRename(node)"
        />
        <span v-else class="dept-name">{{ node.group.name || node.group.dingName }}</span>
        <span v-if="node.group.local" class="mark">{{ tx('新建', 'New') }}</span>
        <span v-else-if="node.group.importedOrgUnitId" class="mark ok">{{ tx('已导入', 'Imported') }}</span>
        <span v-else-if="node.group.mode === 'LINK'" class="mark">{{ tx('并入', 'Link') }}</span>
        <span class="row-actions">
          <button v-if="!node.group.importedOrgUnitId && node.group.mode !== 'LINK'" type="button" class="text-link" @click.stop="startEdit(node)">{{ tx('编辑', 'Edit') }}</button>
          <button type="button" class="text-link" @click.stop="emit('add-child', node.dingDeptId)">{{ tx('添加子部门', 'Add child') }}</button>
          <button v-if="node.group.parentType === 'import'" type="button" class="text-link" @click.stop="emit('reparent', { deptId: node.dingDeptId, parentDingDeptId: null })">{{ tx('设为顶级', 'Make top-level') }}</button>
          <button type="button" class="text-link danger" @click.stop="emit('remove-dept', node.dingDeptId)">{{ tx('移出', 'Remove') }}</button>
        </span>
      </div>
      <div class="branch-children">
        <div
          v-for="person in peopleOf(node)"
          :key="person.dingUserid"
          class="person-row"
          draggable="true"
          @dragstart="onPersonDragStart($event, node, person)"
        >
          <span class="person-icon" aria-hidden="true"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="3.2" /><path d="M6.5 19c.8-2.8 2.8-4.2 5.5-4.2s4.7 1.4 5.5 4.2" /></svg></span>
          <span class="person-name">{{ person.label }}</span>
          <span v-if="person.user.problem" class="mark bad">{{ formatDingProblem(person.user.problem, lang) }}</span>
          <span v-else-if="!person.user.iamUserId" class="mark">{{ tx('将新建', 'New account') }}</span>
          <button type="button" class="text-link danger" @click.stop="emit('remove-user', { deptId: node.dingDeptId, userid: person.dingUserid })">{{ tx('去掉', 'Remove') }}</button>
        </div>
        <ImportPreviewTree
          v-if="childDepts(node).length"
          :nodes="childDepts(node)"
          @move-user="emit('move-user', $event)"
          @reparent="emit('reparent', $event)"
          @rename="emit('rename', $event)"
          @remove-dept="emit('remove-dept', $event)"
          @remove-user="emit('remove-user', $event)"
          @add-child="emit('add-child', $event)"
        />
      </div>
    </div>
  </div>
</template>

<script setup>
import { nextTick, ref } from 'vue'
import { lang } from '../../i18n'
import { formatDingProblem } from '../../utils/dingtalkImport'

function tx(zh, en) {
  return lang.value === 'en' ? en : zh
}

defineProps({
  nodes: { type: Array, default: () => [] }
})
const emit = defineEmits(['move-user', 'reparent', 'rename', 'remove-dept', 'remove-user', 'add-child'])

const overId = ref(null)
const overOk = ref(true)
const editingId = ref(null)
const draft = ref('')
const nameInput = ref()
let dragging = null

function peopleOf(node) {
  return (node.children || []).filter((child) => child.type === 'user')
}
function childDepts(node) {
  return (node.children || []).filter((child) => child.type === 'dept')
}
function canDrag(node) {
  return !node.group.importedOrgUnitId && node.group.mode !== 'LINK'
}
function readDrag(event) {
  try {
    return JSON.parse(event.dataTransfer.getData('text/plain') || '') || dragging
  }
  catch {
    return dragging
  }
}
function onPersonDragStart(event, node, person) {
  dragging = { kind: 'user', fromDeptId: node.dingDeptId, userid: person.dingUserid }
  event.dataTransfer.setData('text/plain', JSON.stringify(dragging))
  event.dataTransfer.effectAllowed = 'move'
  event.stopPropagation()
}
function onDeptDragStart(event, node) {
  if (!canDrag(node)) {
    event.preventDefault()
    return
  }
  dragging = { kind: 'dept', deptId: node.dingDeptId }
  event.dataTransfer.setData('text/plain', JSON.stringify(dragging))
  event.dataTransfer.effectAllowed = 'move'
  event.stopPropagation()
}
function dropAllowed(payload, node) {
  if (!payload) return false
  if (payload.kind === 'user') return payload.fromDeptId !== node.dingDeptId
  return payload.deptId !== node.dingDeptId
}
function onDragOver(event, node) {
  if (!dragging) return
  event.preventDefault()
  event.stopPropagation()
  overId.value = node.dingDeptId
  overOk.value = dropAllowed(dragging, node)
  event.dataTransfer.dropEffect = overOk.value ? 'move' : 'none'
}
function onDragLeave(event, node) {
  const next = event.relatedTarget
  if (next && event.currentTarget.contains(next)) return
  if (overId.value === node.dingDeptId) overId.value = null
}
function onDrop(event, node) {
  event.preventDefault()
  event.stopPropagation()
  const payload = readDrag(event)
  overId.value = null
  dragging = null
  if (!dropAllowed(payload, node)) return
  if (payload.kind === 'user') {
    emit('move-user', { fromDeptId: payload.fromDeptId, userid: payload.userid, toDeptId: node.dingDeptId })
  }
  else {
    emit('reparent', { deptId: payload.deptId, parentDingDeptId: node.dingDeptId })
  }
}
function startEdit(node) {
  editingId.value = node.dingDeptId
  draft.value = node.group.name || node.group.dingName || ''
  nextTick(() => {
    const input = Array.isArray(nameInput.value) ? nameInput.value[0] : nameInput.value
    input?.focus()
    input?.select()
  })
}
function commitRename(node) {
  if (editingId.value !== node.dingDeptId) return
  editingId.value = null
  const name = draft.value.trim()
  if (name && name !== (node.group.name || '')) emit('rename', { deptId: node.dingDeptId, name })
}
</script>

<script>
export default { name: 'ImportPreviewTree' }
</script>

<style scoped>
.preview-branch { min-width: 0; }
.dept-row, .person-row { display: flex; align-items: center; gap: 6px; min-height: 28px; padding: 0 6px; border-radius: 8px; }
.dept-row { position: relative; cursor: grab; }
.dept-row.over { background: #e8f0fe; }
.dept-row.bad { background: #fce8e6; }
.dept-row:hover, .person-row:hover { background: #f8f9fa; }
.dept-row.over:hover { background: #e8f0fe; }
.folder, .person-icon { flex: none; width: 16px; height: 16px; color: #5f6368; }
.folder svg, .person-icon svg { width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linejoin: round; stroke-linecap: round; }
.dept-name, .person-name { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #202124; font-size: 13px; }
.dept-name { font-weight: 500; }
.name-input { width: 160px; height: 24px; border: 1px solid #1a73e8; border-radius: 4px; padding: 0 6px; font: inherit; font-size: 13px; }
.mark { flex: none; height: 20px; padding: 0 6px; border-radius: 10px; background: #f1f3f4; color: #5f6368; font-size: 11px; line-height: 20px; }
.mark.ok { background: #e6f4ea; color: #137333; }
.mark.bad { background: #fce8e6; color: #c5221f; }
.row-actions { margin-left: auto; display: none; align-items: center; gap: 8px; flex: none; }
.dept-row:hover .row-actions, .dept-row:focus-within .row-actions { display: inline-flex; }
.person-row { cursor: grab; padding-left: 22px; }
.person-row .text-link { margin-left: auto; opacity: 0; }
.person-row:hover .text-link, .person-row:focus-within .text-link { opacity: 1; }
.text-link { padding: 0; border: 0; background: transparent; color: #1a73e8; font: inherit; font-size: 12px; font-weight: 500; cursor: pointer; }
.text-link.danger { color: #d93025; }
.branch-children { padding-left: 16px; }
</style>
