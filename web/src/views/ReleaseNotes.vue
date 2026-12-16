<template>
  <div class="page-shell">
    <div class="page-header">
      <div class="page-header-copy">
        <h2>{{ lang === 'en' ? 'Release notes' : '发布说明' }}</h2>
        <p class="scope-note">{{ lang === 'en' ? 'Platform-wide. This page does not follow the selected tenant.' : '全平台，不随当前租户变化' }}</p>
        <p class="page-subtitle">
          {{ lang === 'en'
            ? 'Product changes. Permission changes stay in Audit.'
            : '产品功能更新记在这里。谁改了授权，请看审计。' }}
        </p>
      </div>
    </div>
    <ul v-if="notes.length" class="notes">
      <li v-for="note in notes" :key="note.id">
        <b>{{ lang === 'en' ? note.enTitle : note.zhTitle }}</b>
        <p>{{ lang === 'en' ? note.en : note.zh }}</p>
      </li>
    </ul>
    <p v-else class="empty">{{ lang === 'en' ? 'No release notes yet.' : '还没有发布说明。' }}</p>
  </div>
</template>

<script setup>
import { lang } from '../i18n'
import { RELEASE_NOTES } from '../releaseNotes'

const notes = RELEASE_NOTES
</script>

<style scoped>
.empty { margin: 8px 0 0; color: var(--iam-text-muted); }
.notes { margin: 8px 0 0; padding: 0; list-style: none; }
.notes li { padding: 12px 0; border-bottom: 1px solid #e0e0e0; }
.notes b { font-weight: 500; }
.notes p { margin: 4px 0 0; color: #5f6368; }
</style>
