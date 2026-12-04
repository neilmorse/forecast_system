<script setup lang="ts">
import { computed, inject, onMounted, ref, shallowRef, useTemplateRef } from 'vue'
import { RouterLink } from 'vue-router'
import { HttpError } from '../../api/http'
import ImportIssues from '../../components/ImportIssues.vue'
import { importBatchStatusLabel } from '../../components/import-labels'
import { listImportBatches, uploadImportBatch } from '../../services/imports'
import WorkspacePagination from './WorkspacePagination.vue'
import { canRetry, checkBatch, pages, pageSize, requestMessage, uploadRejectionKey, useWorkspace,
  useWorkspacePagination, useWorkspaceQuery } from './workspace'

const { route, router, session, scopeId, current, requestError } = useWorkspace()
const { page, changePage } = useWorkspacePagination()
const rejection = inject(uploadRejectionKey)!
const file = shallowRef<File>()
const uploading = ref(false)
const uploadError = shallowRef<Error>()
const title = useTemplateRef<HTMLHeadingElement>('title')
onMounted(() => title.value?.focus())

const { data: batches, error: listError, pending: loading, reload } = useWorkspaceQuery((token) =>
  listImportBatches(scopeId.value, { page: page.value, size: pageSize }, token))
const progress = computed(() => uploading.value ? '正在上传并校验文件…'
  : file.value ? '文件已选择，可以上传并预览。' : '选择文件后可预览批次。')

function selectFile(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0]
  uploadError.value = undefined
}

// Implements: [AC-02] [AC-18] [AC-25]. Open only a batch identified by the upload response.
async function upload() {
  const token = session.accessToken
  const scope = scopeId.value
  const path = route.path
  if (!file.value || !token || uploading.value) return
  uploading.value = true
  uploadError.value = undefined
  rejection.value = undefined
  let batchId: string | undefined
  try {
    batchId = checkBatch(await uploadImportBatch(scope, file.value, token), scope).id
  } catch (error) {
    if (!current(path, token)) return
    uploadError.value = requestError(error, token)
    if (error instanceof HttpError && error.status === 422) {
      rejection.value = error
      batchId = error.batchId
    }
  } finally {
    uploading.value = false
  }
  if (batchId && current(path, token)) {
    await router.push({ name: 'manual-import-batch', params: { scopeId: scope, batchId } })
  }
}
</script>

<template>
  <div class="workspace-page">
    <h1 ref="title" tabindex="-1">导入与批次</h1>
    <section class="workspace-panel" aria-labelledby="manual-upload-heading">
      <h2 id="manual-upload-heading">上传招聘数据</h2>
      <form @submit.prevent="upload">
        <label for="manual-import-file">Excel（.xlsx）或 CSV 文件</label>
        <div class="workspace-actions file-controls">
          <input id="manual-import-file" name="file" type="file" accept=".xlsx,.csv" required
            :disabled="uploading" @change="selectFile">
          <button type="submit" class="primary" :disabled="!file || uploading">上传并预览</button>
        </div>
        <p role="status">{{ progress }}</p>
      </form>
      <div v-if="uploadError" class="workspace-alert" role="alert">
        <p>{{ requestMessage(uploadError) }}</p>
        <ImportIssues v-if="rejection" :issues="rejection.issues" />
      </div>
    </section>

    <section class="workspace-panel" aria-labelledby="manual-batch-list">
      <h2 id="manual-batch-list">获准批次</h2>
      <p v-if="loading" role="status">正在加载批次…</p>
      <div v-else-if="listError" class="workspace-alert">
        <p role="alert">{{ requestMessage(listError) }}</p>
        <button v-if="canRetry(listError)" type="button" @click="reload">重试加载批次</button>
      </div>
      <template v-else-if="batches">
        <ul v-if="batches.items.length" class="workspace-records">
          <li v-for="batch in batches.items" :key="batch.id" class="workspace-actions">
            <RouterLink :to="{ name: 'manual-import-batch', params: { scopeId, batchId: batch.id } }">
              批次 {{ batch.id }}
            </RouterLink>
            <span>{{ importBatchStatusLabel[batch.status] }}</span>
            <time :datetime="batch.createdAt">{{ batch.createdAt }}</time>
          </li>
        </ul>
        <p v-else role="status">{{ batches.total ? '当前页没有批次。' : '暂无导入批次。' }}</p>
        <WorkspacePagination :page="page" :total-pages="pages(batches)" label="批次列表分页" @change="changePage" />
      </template>
    </section>
  </div>
</template>

<style scoped>
.file-controls { margin-top: .45rem; }
.file-controls input { max-width: 100%; min-width: 0; font: inherit; }
</style>
