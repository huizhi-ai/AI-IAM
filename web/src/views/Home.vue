<template>
  <AdminDashboard v-if="isAdmin" />
  <Overview v-else-if="me" />
</template>

<script setup>
// 首页分流：管理员看新版控制台概览；普通账号保持原来的“我的身份与应用入口”页面不变。
import { computed, onMounted, ref } from 'vue'
import { api } from '../api'
import AdminDashboard from './AdminDashboard.vue'
import Overview from './Overview.vue'

const me = ref(null)
const isAdmin = computed(() => !!(me.value?.platformAdmin || me.value?.tenantAdmin))

onMounted(async () => {
  try {
    me.value = await api('/api/v1/auth/me')
  }
  catch {
    me.value = {}
  }
})
</script>
