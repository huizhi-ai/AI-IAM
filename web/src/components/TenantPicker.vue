<template>
  <el-form-item :label="lang === 'en' ? 'Tenant' : '租户'">
    <el-select
      :model-value="modelValue"
      :placeholder="lang === 'en' ? 'Select tenant' : '选择租户'"
      style="width: 280px"
      @change="$emit('update:modelValue', $event); $emit('change', $event)"
    >
      <el-option v-for="t in tenants" :key="t.id" :label="`${t.name} (${t.code})`" :value="t.id" />
    </el-select>
  </el-form-item>
</template>

<script setup>
import { lang } from '../i18n'

defineProps({
  modelValue: String,
  tenants: { type: Array, default: () => [] }
})
defineEmits(['update:modelValue', 'change'])
</script>
