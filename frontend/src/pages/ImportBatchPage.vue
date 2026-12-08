<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { HttpError } from '../api/http'
import type { FieldConfirmation, ImportRowView, SaveMappingRequest } from '../api/types/imports'
import FieldConfirmations from '../components/FieldConfirmations.vue'
import ImportColumnMapping from '../components/ImportColumnMapping.vue'
import ImportIssues from '../components/ImportIssues.vue'
import { importBatchStatusLabel, importFieldLabel } from '../components/import-labels'
import { useImportsStore } from '../stores/imports'

const pageSize = 20
const actionLabel: Record<NonNullable<ImportRowView['action']>, string> = {
  INSERT: '新增',
  UPDATE: '更新',
  SKIP: '跳过',
}
const route = useRoute()
const router = useRouter()
const imports = useImportsStore()
const scopeId = computed(() => typeof route.params.scopeId === 'string' ? route.params.scopeId : undefined)
const batchId = computed(() => typeof route.params.batchId === 'string' ? route.params.batchId : undefined)
const page = computed(() => {
  const value = route.query.page
  const number = typeof value === 'string' && /^\d+$/.test(value) ? Number(value) : 1
  return Number.isSafeInteger(number) && number > 0 ? number : 1
})
const batch = computed(() => {
  const current = imports.batch
  if (current?.id === batchId.value && current?.scopeId === scopeId.value) return current
})
const rowPage = computed(() => batch.value === undefined ? undefined : imports.rows)
const pageCount = computed(() => rowPage.value === undefined
  ? 1
  : Math.max(1, Math.ceil(rowPage.value.total / rowPage.value.size)))
const submitting = computed(() => imports.requests.submit.status === 'loading')
const unsavedConfirmations = ref(false)
watch(rowPage, () => { unsavedConfirmations.value = false }, { flush: 'sync' })
const confirmationFailure = computed(() => imports.requests.confirm.error)
const busy = computed(() => submitting.value || imports.requests.confirm.status === 'loading' || imports.requests.saveMapping.status === 'loading'
  || imports.requests.preview.status === 'loading' || imports.requests.mapping.status === 'loading')
const needsMapping = computed(() => batch.value?.status === 'MAPPING_REQUIRED' || batch.value?.status === 'PENDING_VALIDATION')
const mappingFailure = computed(() => imports.requests.mapping.error ?? imports.requests.saveMapping.error ?? imports.requests.preview.error)
const mappingIssues = computed(() => mappingFailure.value instanceof HttpError ? mappingFailure.value.issues : [])
const reviewable = computed(() => batch.value?.status === 'READY' || batch.value?.status === 'REVIEW_REQUIRED')
const canSubmit = computed(() => reviewable.value && !unsavedConfirmations.value
  && imports.requests.rows.status === 'succeeded' && !busy.value
  && imports.submitConflictCode !== 'PREVIEW_STALE')
const terminal = computed(() => batch.value?.status === 'COMMITTED' || batch.value?.status === 'REJECTED')

// Implements: [AC-18] [AC-25]. Show the rejection receipt only on its authorized batch route.
const rejection = computed(() => {
  const error = imports.requests.preview.error ?? imports.requests.upload.error
  if (batch.value?.status !== 'REJECTED') return
  if (error instanceof HttpError && error.status === 422 && error.batchId === batchId.value) return error
})

const loadFailure = computed(() => {
  if (imports.requests.detail.status === 'failed') return { target: 'detail', error: imports.requests.detail.error }
  if (imports.requests.rows.status === 'failed') return { target: 'rows', error: imports.requests.rows.error }
})
const submitFailure = computed(() => imports.requests.submit.error)

function isCurrentBatch(scope: string | undefined, id: string | undefined) {
  return scope !== undefined && id !== undefined && route.name === 'import-batch'
    && scope === scopeId.value && id === batchId.value && scope === imports.scopeId
}

function requestId(error: unknown) {
  return error instanceof HttpError ? error.requestId : undefined
}

function failureMessage(error: unknown, fallback: string) {
  if (error instanceof HttpError && error.status === 404) return '批次不存在或不可查看。'
  if (error instanceof HttpError && error.status === 403) return '权限不足，无法完成操作。'
  return error instanceof Error ? error.message : fallback
}

function canRetryLoad(error: unknown) {
  return !(error instanceof HttpError && (error.status === 403 || error.status === 404))
}

// Implements: [AC-02] [AC-18] [INV-01]
async function loadRows() {
  const id = batchId.value
  if (id === undefined || !isCurrentBatch(scopeId.value, id) || batch.value === undefined) return
  try {
    await imports.loadRows(id, { page: page.value, size: pageSize })
  } catch {
    // Active failures render from requests.rows. An invalidated request has no current rows to display.
  }
}

async function loadDetail() {
  const scope = scopeId.value
  const id = batchId.value
  if (id === undefined || !isCurrentBatch(scope, id)) return
  try {
    await imports.loadBatch(id)
  } catch {
    // Active failures render from requests.detail. Load rows only after the detail is authorized.
    return
  }
  if (isCurrentBatch(scope, id)) {
    if (needsMapping.value) await loadMapping()
    else await loadRows()
  }
}

// Implements: [AC-18] [AC-24] [AC-27] [AC-28] [AC-30]
async function loadMapping() {
  if (!batch.value) return
  try {
    await imports.loadMapping(batch.value.id)
  } catch {
    // The active request supplies the scoped error below.
  }
}

async function saveMapping(columns: SaveMappingRequest['columns']) {
  const scope = scopeId.value
  const id = batchId.value
  try {
    await imports.saveMapping(columns)
  } catch {
    // A rejected save keeps the current choices for correction.
    return
  }
  if (!isCurrentBatch(scope, id)) return
  if (terminal.value) await loadRows()
  else if (!imports.mapping) await loadMapping()
}

async function preview(file?: File) {
  const scope = scopeId.value
  const id = batchId.value
  try {
    await imports.preview(file)
  } catch (error) {
    if (isCurrentBatch(scope, id) && imports.requests.preview.error === error && error instanceof HttpError
      && error.status === 422 && error.code !== 'MISSING_REQUIRED_MAPPING' && error.batchId === id) await loadDetail()
    return
  }
  if (isCurrentBatch(scope, id)) await loadRows()
}

// Implements: [AC-21] [AC-22] [AC-30]
async function saveConfirmations(entries: FieldConfirmation[]) {
  const scope = scopeId.value
  const id = batchId.value
  try {
    await imports.saveConfirmations(entries)
  } catch {
    // requests.confirm retains the scoped error and refresh action.
    return
  }
  if (isCurrentBatch(scope, id)) await loadRows()
}

watch([scopeId, batchId], loadDetail, { immediate: true })
watch(page, loadRows)

async function changePage(next: number) {
  await router.push({
    name: 'import-batch',
    params: { scopeId: scopeId.value, batchId: batchId.value },
    query: { ...route.query, page: next === 1 ? undefined : String(next) },
    hash: route.hash,
  })
}

// Implements: [AC-02] [AC-18] [AC-23] [INV-07]
async function submit() {
  const scope = scopeId.value
  const id = batchId.value
  if (!canSubmit.value || !isCurrentBatch(scope, id)) return
  try {
    await imports.submit()
  } catch (error) {
    // Read the persisted rejection only for the current, visible batch.
    if (isCurrentBatch(scope, id) && imports.requests.submit.error === error
      && error instanceof HttpError && error.batchId === id
      && (error.status === 422 || imports.submitConflictCode === 'PREVIEW_STALE')) {
      await loadDetail()
    }
    return
  }
  if (!isCurrentBatch(scope, id)) return
  if (imports.batchId && imports.batchId !== id) {
    await router.replace({ name: 'import-batch', params: { scopeId: scope, batchId: imports.batchId } })
  } else await loadRows()
}
</script>

<template>
  <section class="batch-detail" aria-labelledby="batch-heading">
    <RouterLink :to="{ name: 'import-batches', params: { scopeId } }">返回批次列表</RouterLink>
    <h1 id="batch-heading">批次详情</h1>

    <p v-if="imports.requests.detail.status === 'loading'" role="status">正在加载批次…</p>
    <div v-if="loadFailure" class="notice">
      <div role="alert">
        <strong>{{ loadFailure.target === 'detail' ? '加载批次失败' : '加载批次行失败' }}</strong>
        <p>{{ failureMessage(loadFailure.error, '请稍后重试。') }}</p>
        <p v-if="requestId(loadFailure.error)">请求标识 {{ requestId(loadFailure.error) }}</p>
      </div>
      <button
        v-if="canRetryLoad(loadFailure.error) && loadFailure.target === 'detail'"
        type="button" @click="loadDetail"
      >{{ imports.submitConflictCode === 'PREVIEW_STALE' ? '重试查询退回结果' : '刷新批次' }}</button>
      <button v-if="canRetryLoad(loadFailure.error) && batch && loadFailure.target === 'rows'" type="button" @click="loadRows">
        重试加载行
      </button>
    </div>
    <div v-if="submitFailure" class="notice">
      <div role="alert">
        <strong>提交失败</strong>
        <p>{{ failureMessage(submitFailure, '请稍后重试。') }}</p>
        <p v-if="requestId(submitFailure)">请求标识 {{ requestId(submitFailure) }}</p>
      </div>
      <RouterLink
        v-if="imports.submitConflictCode === 'PREVIEW_STALE'"
        :to="{ name: 'import-batches', params: { scopeId } }"
      >重新上传并预览</RouterLink>
      <button
        v-else-if="(imports.submitConflictCode === 'BATCH_REVISION_CONFLICT' || imports.submitConflictCode === 'PREVIEW_REQUIRED') && imports.requests.detail.status === 'idle'"
        type="button" @click="loadDetail"
      >刷新批次</button>
    </div>

    <div v-if="confirmationFailure" class="notice" role="alert">
      <strong>{{ failureMessage(confirmationFailure, '保存核验失败') }}</strong>
      <p v-if="requestId(confirmationFailure)">请求标识 {{ requestId(confirmationFailure) }}</p>
      <button v-if="canRetryLoad(confirmationFailure)" @click="loadDetail">刷新批次</button>
    </div>

    <section v-if="batch" class="panel" aria-labelledby="summary-heading">
      <h2 id="summary-heading">{{ importBatchStatusLabel[batch.status] }}</h2>
      <p>批次 ID {{ batch.id }}</p>
      <p v-if="batch.completedAt">完成时间 <time :datetime="batch.completedAt">{{ batch.completedAt }}</time></p>
      <RouterLink v-if="batch.status === 'COMMITTED'" :to="{ name: 'recruitment-publications', params: { scopeId } }">
        查看招聘发布
      </RouterLink>
      <RouterLink v-if="batch.status === 'REJECTED' && imports.submitConflictCode !== 'PREVIEW_STALE'"
        :to="{ name: 'import-batches', params: { scopeId } }">重新上传并预览</RouterLink>
      <dl class="counts" aria-label="批次计数">
        <div><dt>{{ terminal ? '生效新增' : '拟新增' }}</dt><dd>{{ batch.counts.insert }}</dd></div>
        <div><dt>{{ terminal ? '生效更新' : '拟更新' }}</dt><dd>{{ batch.counts.update }}</dd></div>
        <div><dt>跳过</dt><dd>{{ batch.counts.skip }}</dd></div>
        <div><dt>警告行数</dt><dd>{{ batch.counts.warningRows }}</dd></div>
        <div><dt>错误行数</dt><dd>{{ batch.counts.errorRows }}</dd></div>
      </dl>
      <p v-if="batch.status === 'REVIEW_REQUIRED'">仍有待核验字段，直接提交将整批退回。</p>
      <button v-if="reviewable" type="button" class="primary" :disabled="!canSubmit" @click="submit">
        {{ submitting ? '正在提交…' : '提交整批' }}
      </button>
    </section>

    <ImportColumnMapping v-if="batch && imports.mapping && !terminal" class="panel"
      :mapping="imports.mapping" :issues="mappingIssues" :busy="busy" :has-file="imports.hasFile"
      :can-preview="batch.status !== 'MAPPING_REQUIRED'" @save="saveMapping" @preview="preview" />
    <p v-if="imports.requests.mapping.status === 'loading'" role="status">正在加载列映射…</p>
    <button v-if="batch && !terminal && !needsMapping && !imports.mapping" :disabled="busy" @click="loadMapping">查看或修改映射</button>
    <div v-if="mappingFailure && !terminal" class="notice" role="alert">
      <strong>{{ failureMessage(mappingFailure, '批次操作失败') }}</strong>
      <ImportIssues :issues="mappingIssues" />
      <p v-if="requestId(mappingFailure)">请求标识 {{ requestId(mappingFailure) }}</p>
      <button v-if="canRetryLoad(mappingFailure) && !imports.mapping" @click="loadDetail">刷新批次</button>
    </div>

    <section v-if="rejection" class="notice" aria-label="批次退回回执">
      <p role="status">{{ rejection.message }}</p>
      <ImportIssues v-if="rowPage?.total === 0" :issues="rejection.issues" />
      <p v-if="rejection.requestId">请求标识 {{ rejection.requestId }}</p>
    </section>

    <FieldConfirmations v-if="rowPage?.items.some(row => row.changes.length)" class="panel"
      :rows="rowPage.items" :editable="reviewable" :busy="busy" @save="saveConfirmations"
      @dirty="unsavedConfirmations = $event" />

    <section v-if="batch && !needsMapping" class="panel" aria-labelledby="rows-heading">
      <h2 id="rows-heading">批次行</h2>
      <p v-if="imports.requests.rows.status === 'loading'" role="status">正在加载批次行…</p>
      <template v-else-if="rowPage">
        <p v-if="!rowPage.items.length" role="status">
          {{ rowPage.total === 0 ? '暂无批次行。' : '当前页没有批次行。' }}
        </p>
        <div v-else class="table-scroll">
          <table aria-labelledby="rows-heading">
            <thead>
              <tr><th scope="col">行号</th><th scope="col">处理决定</th><th scope="col">获准字段</th><th scope="col">来源</th><th scope="col">分析缺项</th><th scope="col">行问题</th></tr>
            </thead>
            <tbody>
              <tr v-for="row in rowPage.items" :key="row.rowNumber">
                <th scope="row">第 {{ row.rowNumber }} 行</th>
                <td>{{ row.action === null ? '无处理决定' : actionLabel[row.action] }}</td>
                <td>
                  <dl class="fields">
                    <template v-for="(value, field) in row.fields" :key="field">
                      <dt>{{ importFieldLabel(field) }}</dt><dd>{{ value ?? '未知' }}</dd>
                    </template>
                  </dl>
                </td>
                <td>
                  <RouterLink v-if="batch.status === 'COMMITTED' && row.publicationId"
                    :to="{ name: 'recruitment-publications', params: { scopeId }, query: { publicationId: row.publicationId } }">查看对应招聘发布</RouterLink>
                  <dl v-for="(source, index) in row.sources" :key="index" class="fields">
                    <template v-for="(value, field) in source" :key="field">
                      <dt>{{ importFieldLabel(field) }}</dt><dd>{{ value ?? '未知' }}</dd>
                    </template>
                  </dl>
                </td>
                <td>
                  <ul v-if="row.missingAnalysisFields.length" aria-label="分析缺项">
                    <li v-for="field in row.missingAnalysisFields" :key="field">{{ importFieldLabel(field) }}</li>
                  </ul>
                </td>
                <td>
                  <ImportIssues aria-label="行问题" :issues="row.issues" />
                  <template v-if="row.warnings.length">
                    <strong>提示</strong>
                    <ImportIssues :issues="row.warnings" />
                  </template>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <nav v-if="pageCount > 1 || page > 1" class="pagination" aria-label="批次行分页">
          <button type="button" :disabled="page <= 1 || busy || unsavedConfirmations" @click="changePage(Math.min(page - 1, pageCount))">
            上一页
          </button>
          <span>第 {{ page }} / {{ pageCount }} 页</span>
          <button type="button" :disabled="page >= pageCount || busy || unsavedConfirmations" @click="changePage(page + 1)">下一页</button>
        </nav>
      </template>
    </section>
  </section>
</template>

<style scoped>
.batch-detail {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 1rem;
  max-width: 68rem;
  margin: 2rem auto;
}

.batch-detail > a { justify-self: start; color: #155562; }
h1, h2, p { margin: 0; }
h1 { font-size: 1.75rem; }
h2 { margin-bottom: .85rem; font-size: 1.15rem; }

.panel, .notice {
  padding: clamp(1rem, 4vw, 1.5rem);
  border: 1px solid #dbe3ea;
  border-radius: .75rem;
  background: #fff;
}

.notice {
  border: 1px solid #eac3be;
  background: #fff5f4;
  color: #78251e;
  overflow-wrap: anywhere;
}

button {
  min-height: 2.5rem;
  padding: .45rem .85rem;
  border: 1px solid #899bab;
  border-radius: .375rem;
  background: #fff;
  color: inherit;
  font: inherit;
  font-weight: 600;
  cursor: pointer;
}

.primary { border-color: #155562; background: #155562; color: #fff; }
button:disabled { opacity: .6; cursor: default; }
:is(button, a):focus-visible { outline: 2px solid #155562; outline-offset: 2px; }
.notice button { margin-top: .75rem; }
.notice a { display: inline-block; margin-top: .75rem; color: #155562; }

.counts, .pagination { display: flex; flex-wrap: wrap; gap: .75rem 1.5rem; }
.counts dd { margin: 0; font-size: 1.25rem; font-weight: 700; }
.table-scroll { overflow-x: auto; }
table { width: 100%; min-width: 43rem; border-collapse: collapse; text-align: left; }
th, td { padding: .65rem .75rem; border-bottom: 1px solid #dbe3ea; vertical-align: top; }
thead { background: #f5f7fa; }
th { white-space: nowrap; }
.fields { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: .25rem .65rem; margin: 0; }
.fields dd { margin: 0; overflow-wrap: anywhere; }
.fields + .fields { margin-top: .65rem; }
.pagination { align-items: center; justify-content: end; margin-top: 1rem; }
</style>
