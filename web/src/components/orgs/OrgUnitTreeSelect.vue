<template>
  <el-tree-select
    :model-value="modelValue"
    :data="options"
    node-key="id"
    :props="{ label: 'label', children: 'children', disabled: 'unselectable' }"
    check-strictly
    filterable
    default-expand-all
    :clearable="clearable"
    :disabled="disabled"
    :placeholder="placeholder"
    @update:model-value="$emit('update:modelValue', $event ?? null)"
    @change="$emit('change', $event ?? null)"
  />
</template>

<script setup>
import { computed } from 'vue'
import { toOptions } from '../../utils/orgTree'

/** 部门下拉（树形）。上级部门选择用 activeOnly，编辑时传 excludePath 排除自己和子孙。 */
const props = defineProps({
  modelValue: { type: String, default: null },
  tree: { type: Array, default: () => [] },
  activeOnly: Boolean,
  excludePath: { type: String, default: '' },
  clearable: { type: Boolean, default: true },
  disabled: Boolean,
  placeholder: { type: String, default: '选择部门' }
})
defineEmits(['update:modelValue', 'change'])

const options = computed(() => toOptions(props.tree, { activeOnly: props.activeOnly, excludePath: props.excludePath }))
</script>
