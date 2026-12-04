<script setup lang="ts">
import { computed, inject, onMounted, ref, shallowRef, useTemplateRef } from 'vue'
import { RouterLink } from 'vue-router'
import { HttpError } from '../../api/http'
import ImportIssues from '../../components/ImportIssues.vue'
import { importBatchStatusLabel, importFieldLabel } from '../../components/import-labels'
import { getImportBatch, listImportRows, submitImportBatch } from '../../services/imports'
import WorkspacePagination from './WorkspacePagination.vue'
import { canRetry, checkBatch, pages, pageSize, requestMessage, uploadRejectionKey, useWorkspace,
  useWorkspacePagination, useWorkspaceQuery } from './workspace'

const { route, session, scopeId, current, requestError } = useWorkspace()
const { page, changePage } = useWorkspacePagination()
const rejection = inject(uploadRejectionKey)!
const batchId = computed(() => String(route.params.batchId))
const title = useTemplateRef<HTMLHeadingElement>('title')
onMounted(() => title.value?.focus())

const { data: batch, error: detailError, pending: loadingDetail, reload: reloadDetail } = useWorkspaceQuery(async (token) => {
  const scope = scopeId.value
  const id = batchId.value
  return checkBatch(await getImportBatch(scope, id, token), scope, id)
})
const { data: rows, error: rowsError, pending: loadingRows, reload: reloadRows } = useWorkspaceQuery((token) => {
  const loaded = batch.value
  if (loaded) return listImportRows(loaded.scopeId, loaded.id, { page: page.value, size: pageSize }, token)
})
const submitting = ref(false)
const submitError = shallowRef<Error>()
const conflict = computed(() => submitError.value instanceof HttpError && submitError.value.status === 409
  ? submitError.value.code : undefined)
const canSubmit = computed(() => batch.value?.status === 'READY' && rows.value && !submitting.value && !conflict.value)
const uploadError = computed(() => rejection.value?.batchId === batchId.value && batch.value?.status === 'REJECTED'
  ? rejection.value : undefined)
const actionLabels = { INSERT: '新增', UPDATE: '更新', SKIP: '跳过' }
const countPrefix = computed(() => batch.value?.status === 'COMMITTED' || batch.value?.status === 'REJECTED'
  ? '生效' : '拟')
const progress = computed(() => {
  if (submitting.value) return '正在提交整批…'
  switch (batch.value?.status) {
    case 'READY': return '核对批次行后可提交整批。'
    case 'REVIEW_REQUIRED': return '该批次有待核验字段。'
    case 'REJECTED': return '核对退回原因，调整文件后重新预览。'
    case 'COMMITTED': return '批次已生效，可以核对结果和出处。'
  }
})

function refresh() {
  if (conflict.value !== 'PREVIEW_STALE') submitError.value = undefined
  reloadDetail()
}

// Implements: [AC-02] [AC-18]. Submit once with the revision of the displayed preview.
async function submit() {
  const token = session.accessToken
  const path = route.path
  const preview = batch.value
  if (!token || !preview || !canSubmit.value) return
  submitting.value = true
  submitError.value = undefined
  try {
    const { scopeId: scope, id, revision } = preview
    const result = checkBatch(await submitImportBatch(scope, id, revision, token), scope, id)
    if (current(path, token)) batch.value = result
  } catch (error) {
    if (!current(path, token)) return
    submitError.value = requestError(error, token)
    if (error instanceof HttpError && error.batchId === preview.id
      && (error.status === 422 || error.code === 'PREVIEW_STALE')) reloadDetail()
    if (error instanceof HttpError && (error.status === 403 || error.status === 404)) batch.value = undefined
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="workspace-page">
    <header>
      <h1 ref="title" tabindex="-1">批次预览与结果</h1>
      <RouterLink :to="{ name: 'manual-import-batches', params: { scopeId } }">返回批次列表</RouterLink>
    </header>
    <p v-if="loadingDetail" role="status">正在加载批次…</p>
    <div v-if="detailError" class="workspace-alert">
      <p role="alert">{{ requestMessage(detailError) }}</p>
      <button v-if="canRetry(detailError)" type="button" @click="refresh">重试加载批次</button>
    </div>
    <div v-if="submitError" class="workspace-alert">
      <p role="alert">{{ requestMessage(submitError) }}</p>
      <button v-if="conflict && conflict !== 'PREVIEW_STALE'" type="button" @click="refresh">刷新批次</button>
    </div>
    <section v-if="batch && (!rowsError || canRetry(rowsError))" class="workspace-panel" aria-labelledby="manual-batch-summary">
      <h2 id="manual-batch-summary">{{ importBatchStatusLabel[batch.status] }}</h2>
      <p class="batch-number">批次 {{ batch.id }}</p>
      <dl class="batch-counts" aria-label="批次计数">
        <div><dt>{{ countPrefix }}新增</dt><dd>{{ batch.counts.insert }}</dd></div>
        <div><dt>{{ countPrefix }}更新</dt><dd>{{ batch.counts.update }}</dd></div>
        <div><dt>跳过</dt><dd>{{ batch.counts.skip }}</dd></div>
        <div><dt>提示行</dt><dd>{{ batch.counts.warningRows }}</dd></div>
        <div><dt>错误行</dt><dd>{{ batch.counts.errorRows }}</dd></div>
      </dl>
      <p role="status">{{ progress }}</p>
      <div class="workspace-actions">
        <button v-if="batch.status === 'READY'" type="button" class="primary" :disabled="!canSubmit" @click="submit">
          提交整批
        </button>
        <RouterLink v-if="batch.status === 'REJECTED' || conflict === 'PREVIEW_STALE'"
          :to="{ name: 'manual-import-batches', params: { scopeId } }">重新上传并预览</RouterLink>
        <RouterLink v-if="batch.status === 'COMMITTED'"
          :to="{ name: 'manual-import-publications', params: { scopeId } }">查看招聘发布</RouterLink>
      </div>
      <div v-if="uploadError" class="workspace-alert">
        <p>{{ requestMessage(uploadError) }}</p>
        <ImportIssues :issues="uploadError.issues.filter(({ rowNumber }) => rowNumber === undefined)" />
      </div>
    </section>

    <section v-if="batch" class="workspace-panel" aria-labelledby="manual-batch-rows">
      <h2 id="manual-batch-rows">批次行与问题</h2>
      <p v-if="loadingRows" role="status">正在加载批次行…</p>
      <div v-else-if="rowsError" class="workspace-alert">
        <p role="alert">{{ requestMessage(rowsError) }}</p>
        <button v-if="canRetry(rowsError)" type="button" @click="reloadRows">重试加载批次行</button>
      </div>
      <template v-else-if="rows">
        <ol v-if="rows.items.length" class="workspace-records">
          <li v-for="row in rows.items" :key="row.rowNumber">
            <h3>第 {{ row.rowNumber }} 行<span v-if="row.action"> · {{ actionLabels[row.action] }}</span></h3>
            <dl v-if="Object.keys(row.fields).length" class="workspace-fields">
              <template v-for="(value, field) in row.fields" :key="field">
                <dt>{{ importFieldLabel(field) }}</dt><dd>{{ value ?? '未知' }}</dd>
              </template>
            </dl>
            <p v-if="row.warnings.length">可继续提示</p>
            <ImportIssues :issues="row.warnings" />
            <p v-if="row.issues.length">行问题</p>
            <ImportIssues :issues="row.issues" />
            <dl v-if="row.changes.length" class="workspace-fields">
              <template v-for="change in row.changes" :key="change.field">
                <dt>{{ importFieldLabel(change.field) }}</dt>
                <dd>{{ change.previousValue ?? '未知' }} → {{ change.proposedValue ?? '未知' }}</dd>
              </template>
            </dl>
            <details v-if="row.sources.length">
              <summary>查看原始出处</summary>
              <dl v-for="(source, index) in row.sources" :key="index" class="workspace-fields">
                <template v-for="(value, field) in source" :key="field">
                  <dt>{{ importFieldLabel(field) }}</dt>
                  <dd><time v-if="field === 'obtainedAt' && value" :datetime="value">{{ value }}</time><span v-else>{{ value }}</span></dd>
                </template>
              </dl>
            </details>
            <RouterLink v-if="batch.status === 'COMMITTED' && row.publicationId"
              :to="{ name: 'manual-import-publications', params: { scopeId }, query: { publicationId: row.publicationId } }">
              查看对应招聘发布
            </RouterLink>
          </li>
        </ol>
        <p v-else role="status">{{ rows.total ? '当前页没有批次行。' : '暂无可查看的批次行。' }}</p>
        <WorkspacePagination :page="page" :total-pages="pages(rows)" :busy="submitting"
          label="批次行分页" @change="changePage" />
      </template>
    </section>
  </div>
</template>

<style scoped>
.batch-number { color: #445b65; overflow-wrap: anywhere; }
.batch-counts { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 7rem), 1fr)); gap: .5rem; }
.batch-counts div { padding: .4rem .65rem; background: #f5f7fa; border: 1px solid #dbe3ea; border-radius: .35rem; }
.batch-counts dd { margin: 0; font-size: 1.2rem; font-weight: 700; }
summary { width: fit-content; cursor: pointer; }
.workspace-records a { display: inline-block; margin-top: .5rem; }
</style>
