<script setup lang="ts">
import type { Issue } from '../api/types/error'
import { importFieldLabel } from './import-labels'

// Implements: [AC-18]
defineProps<{ issues: Issue[] }>()
</script>

<template>
  <ul v-if="issues.length">
    <li v-for="(issue, index) in issues" :key="index">
      <span v-if="issue.rowNumber !== undefined">第 {{ issue.rowNumber }} 行 · </span>
      <span v-if="issue.field">字段 {{ importFieldLabel(issue.field) }} · </span>
      {{ issue.message }}
    </li>
  </ul>
</template>
