<template>
  <el-drawer :model-value="modelValue" size="720px" :title="tx('变更明细', 'Change detail')" @update:model-value="$emit('update:modelValue', $event)">
    <template v-if="log">
      <div class="meta">
        <div><span class="k">{{ tx('时间', 'Time') }}</span>{{ formatDateTime(log.createdAt) }}</div>
        <div><span class="k">{{ tx('操作人', 'Actor') }}</span>{{ log.username || tx('系统', 'System') }}<span v-if="log.userId" class="mono-code"> {{ log.userId }}</span></div>
        <div><span class="k">{{ tx('动作', 'Action') }}</span><el-tag size="small" :type="actionMeta(log.action).type">{{ actionMeta(log.action).label }}</el-tag></div>
        <div><span class="k">{{ tx('对象', 'Object') }}</span>{{ tableLabel(log.targetTable) }} <span class="mono-code">{{ log.targetTable }} / {{ log.targetTableId || '—' }}</span></div>
        <div><span class="k">IP</span><span class="mono-code">{{ log.ip || '—' }}</span></div>
      </div>

      <h4>{{ tx('字段变化', 'Field changes') }} <span class="muted">{{ tx(`${rows.length} 项`, `${rows.length}`) }}</span></h4>
      <table class="diff-table">
        <thead>
          <tr><th>{{ tx('字段', 'Field') }}</th><th>{{ tx('变更前', 'Before') }}</th><th>{{ tx('变更后', 'After') }}</th></tr>
        </thead>
        <tbody>
          <tr v-for="r in rows" :key="r.field">
            <td class="field"><span class="mono-code">{{ r.field }}</span></td>
            <template v-if="r.delta">
              <td colspan="2">
                <div v-if="r.delta.added.length" class="delta added">
                  <span class="sign">{{ tx('新增', 'Added') }}</span>
                  <span v-for="x in r.delta.added" :key="x" class="token">{{ x }}</span>
                </div>
                <div v-if="r.delta.removed.length" class="delta removed">
                  <span class="sign">{{ tx('移除', 'Removed') }}</span>
                  <span v-for="x in r.delta.removed" :key="x" class="token">{{ x }}</span>
                </div>
                <div v-if="!r.delta.added.length && !r.delta.removed.length" class="muted">{{ tx('只有顺序变化', 'Order only') }}</div>
              </td>
            </template>
            <template v-else>
              <td class="before">{{ formatValue(r.before) }}</td>
              <td class="after">{{ formatValue(r.after) }}</td>
            </template>
          </tr>
          <tr v-if="!rows.length">
            <td colspan="3" class="muted">{{ tx('没有字段变化', 'No field changes') }}</td>
          </tr>
        </tbody>
      </table>

      <el-collapse class="raw">
        <el-collapse-item :title="tx('原始快照（before / after JSON）', 'Raw snapshots (before / after JSON)')" name="raw">
          <div class="raw-grid">
            <div>
              <div class="raw-title">before</div>
              <pre>{{ pretty(log.beforeSnapshot) }}</pre>
            </div>
            <div>
              <div class="raw-title">after</div>
              <pre>{{ pretty(log.afterSnapshot) }}</pre>
            </div>
          </div>
        </el-collapse-item>
      </el-collapse>
    </template>
  </el-drawer>
</template>

<script setup>
import { computed } from 'vue'
import { tx } from '../../i18n'
import { actionMeta, diffEntries, formatValue, listDelta, tableLabel } from '../../utils/auditDiff'
import { formatDateTime } from '../../utils/format'

const props = defineProps({
  modelValue: Boolean,
  log: { type: Object, default: null }
})
defineEmits(['update:modelValue'])

const rows = computed(() => diffEntries(props.log).map((r) => ({ ...r, delta: listDelta(r.before, r.after) })))

function pretty(v) {
  return v === null || v === undefined ? '—' : JSON.stringify(v, null, 2)
}
</script>

<style scoped>
.meta { display: grid; grid-template-columns: 1fr 1fr; gap: 8px 16px; background: var(--iam-bg-subtle); border-radius: 8px; padding: 12px 14px; font-size: 13px; }
.k { display: inline-block; width: 52px; color: var(--iam-text-muted); }
h4 { margin: 18px 0 8px; font-size: 13.5px; }
.muted { color: var(--iam-text-muted); font-size: 12px; font-weight: 400; }
.diff-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.diff-table th, .diff-table td { border: 1px solid var(--iam-border-light); padding: 6px 10px; text-align: left; vertical-align: top; word-break: break-all; }
.diff-table th { background: #f8f9fa; font-weight: 500; }
.field { white-space: nowrap; width: 160px; }
.before { background: #fef1f0; color: #a50e0e; font-family: var(--iam-font-mono); }
.after { background: #e6f4ea; color: #0d652d; font-family: var(--iam-font-mono); }
.delta { display: flex; flex-wrap: wrap; gap: 4px; align-items: center; margin: 2px 0; }
.sign { font-size: 11px; font-weight: 600; margin-right: 4px; }
.token { font-family: var(--iam-font-mono); font-size: 11.5px; border-radius: 3px; padding: 0 5px; }
.added .sign { color: #0d652d; }
.added .token { background: #e6f4ea; color: #0d652d; }
.removed .sign { color: #a50e0e; }
.removed .token { background: #fef1f0; color: #a50e0e; text-decoration: line-through; }
.raw { margin-top: 16px; }
.raw-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.raw-title { font-size: 12px; color: var(--iam-text-muted); margin-bottom: 4px; }
pre { background: #f6f8fa; padding: 10px; border-radius: 6px; overflow: auto; max-height: 320px; margin: 0; font-size: 11.5px; }
</style>
