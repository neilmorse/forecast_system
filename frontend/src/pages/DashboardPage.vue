<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import IndustryAnalysis from '../components/IndustryAnalysis.vue'
import DashboardSection from '../components/DashboardSection.vue'
import { importBatchStatusLabel } from '../components/import-labels'
import { listImportBatches } from '../services/imports'
import { listPublications } from '../services/publications'

import { useSessionStore } from '../stores/session'

const session = useSessionStore()
const route = useRoute()
const scopeId = computed(() => String(route.params.scopeId))
const firstPage = { page: 1, size: 5 }

async function batches(scope: string, token: string) {
  const { items, total } = await listImportBatches(scope, firstPage, token)
  return { total, rows: items.map(batch => ({
    id: batch.id, label: batch.fileName ?? `批次 ${batch.id}`, detail: importBatchStatusLabel[batch.status],
    to: { name: 'import-batch', params: { scopeId: scope, batchId: batch.id } },
  })) }
}

async function publications(scope: string, token: string) {
  const { items, total } = await listPublications(scope, firstPage, token)
  return { total, rows: items.map(publication => ({
    id: publication.id, label: publication.fields.jobTitle ?? `招聘发布 ${publication.id}`,
    detail: publication.fields.companyName,
  })) }
}
</script>

<template>
  <section>
    <h1 v-if="!session.canAnalyze">产业数据看板</h1>
    <IndustryAnalysis v-if="session.canAnalyze" />
    <div v-if="session.canImport" class="overview">
      <DashboardSection title="导入批次" :scope-id="scopeId" :load="batches" destination="import-batches" />
      <DashboardSection title="招聘发布" :scope-id="scopeId" :load="publications" destination="recruitment-publications" />
    </div>
    <p v-if="!session.canAnalyze" role="status">当前角色没有已开放的看板指标。</p>
  </section>
</template>

<style scoped>
h1 { font-size: 26px; margin: 0 0 16px; }
.overview { display: grid; margin-top: 16px; grid-template-columns: minmax(0,2fr) minmax(270px,1fr); gap: 16px; }
@container (max-width: 680px) { .overview { grid-template-columns: 1fr; } }
</style>
