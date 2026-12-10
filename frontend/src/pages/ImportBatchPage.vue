<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { HttpError } from '../api/http'
import type { FieldConfirmation, ImportRowView, SaveMappingRequest } from '../api/types/imports'
import FieldConfirmations from '../components/FieldConfirmations.vue'
import ImportWorkspace from '../components/ImportWorkspace.vue'
import { useSessionStore } from '../stores/session'
import { listImportBatches, listImportRows } from '../services/imports'
import BatchAnalysis from '../components/BatchAnalysis.vue'
import ImportColumnMapping from '../components/ImportColumnMapping.vue'
import ImportIssues from '../components/ImportIssues.vue'
import { importBatchStatusLabel, importFieldLabel } from '../components/import-labels'
import { useImportsStore } from '../stores/imports'

const session = useSessionStore()
const finished = ref(false)
const showReceipt = ref(false)
const exporting = ref(false)
const exportError = ref('')
const analysisComplete = ref(false)
const elapsed = ref<number>()
const recent = ref<Awaited<ReturnType<typeof listImportBatches>>>()
const recentError = ref('')
const editingMapping = ref(false)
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
watch([scopeId, batchId], () => {
  analysisComplete.value = false
  finished.value = false
  editingMapping.value = false
  showReceipt.value = false
  elapsed.value = undefined
  recent.value = undefined
  recentError.value = ''
  exporting.value = false
  exportError.value = ''
})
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

const mappingStep = computed(() => (needsMapping.value || (editingMapping.value && !terminal.value)))
const step = computed(() => finished.value ? 5 : batch.value?.status === 'COMMITTED' ? 4 : mappingStep.value ? 2 : 3)
const showValidation = computed(() => batch.value && !mappingStep.value && !finished.value && (!analysisComplete.value || showReceipt.value))
async function exportIssues() {
  const current = batch.value
  const token = session.accessToken
  if (!current || !token || exporting.value) return
  const active = () => isCurrentBatch(current.scopeId,current.id) && batch.value?.revision === current.revision && session.accessToken === token
  exporting.value = true
  exportError.value = ''
  try {
    const records = []
    for (let page = 1; active(); page++) {
      const rows = await listImportRows(current.scopeId, current.id, {page,size:100}, token)
      if (!active()) return
      for (const {rowNumber, issues, warnings} of rows.items) {
        if (issues.length || warnings.length) records.push({rowNumber, issues, warnings})
      }
      if (page * rows.size >= rows.total || !rows.items.length) break
    }
    if (!active()) return
    const url = URL.createObjectURL(new Blob([JSON.stringify(records,null,2)], {type:'application/json'}))
    const link = document.createElement('a')
    link.href = url
    link.download = `批次-${current.id}-异常记录.json`
    try { link.click() } finally { setTimeout(() => URL.revokeObjectURL(url),0) }
  } catch (error) {
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    if (active()) exportError.value = failureMessage(error,'导出失败')
  } finally {
    if (isCurrentBatch(current.scopeId,current.id)) exporting.value = false
  }
}
const recentItems = computed(() => recent.value?.items.map(item => batch.value?.id === item.id ? batch.value : item))
async function fetchRecent(scope: string, id: string) {
  const token = session.accessToken
  if (!token) return
  try {
    const result = await listImportBatches(scope, { page: 1, size: 4 }, token)
    if (result.items.some(item => item.scopeId !== scope)) throw new Error('返回的批次与当前范围不符')
    if (isCurrentBatch(scope, id) && session.accessToken === token) { recent.value = result; recentError.value = '' }
  } catch (error) {
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    if (isCurrentBatch(scope, id) && session.accessToken === token) recentError.value = failureMessage(error, '最近任务加载失败')
  }
}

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
    if (scope && isCurrentBatch(scope,id) && batch.value) void fetchRecent(scope,id)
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

async function preview(columns?: SaveMappingRequest['columns']) {
  const scope = scopeId.value
  const id = batchId.value
  try {
    if (columns) await imports.saveMapping(columns)
    if (!isCurrentBatch(scope, id)) return
    await imports.preview()
  } catch (error) {
    if (isCurrentBatch(scope, id) && imports.requests.preview.error === error && error instanceof HttpError
      && error.status === 422 && error.code !== 'MISSING_REQUIRED_MAPPING' && error.batchId === id) await loadDetail()
    return
  }
  if (isCurrentBatch(scope, id)) {
    editingMapping.value = false
    await loadRows()
  }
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
  <ImportWorkspace class="batch-detail" :step="step" :batch="batch" :total="batch ? recent?.total : undefined" :records="rowPage?.total" :elapsed="elapsed"
    :recent="batch ? recentItems : undefined" :recent-error="recentError">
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

    <section v-if="finished && batch" class="completion">
      <span class="completion-icon"><i class="ico" data-i="shield-check" /></span>
      <h2>数据导入与分析已完成</h2><p>招聘数据已入库，本批次岗位的技能标签分析已完成。</p>
      <dl class="metrics"><div><dt>任务编号</dt><dd>{{batch.id}}</dd></div><div><dt>批次记录</dt><dd>{{rowPage?.total ?? '—'}} 条</dd></div>
        <div><dt>入库结果</dt><dd class="positive">导入成功</dd></div></dl>
      <div class="center-actions"><RouterLink class="ibtn primary" :to="{name:'dashboard',params:{scopeId}}">查看产业看板</RouterLink>
        <RouterLink v-if="session.canAnalyze" class="ibtn" :to="{name:'industry-analysis',params:{scopeId}}">进入岗位分析</RouterLink>
        <RouterLink class="ibtn" :to="{name:'import-batches',params:{scopeId}}">继续导入</RouterLink></div>
      <p v-if="batch.completedAt" class="aside-note">入库时间 {{batch.completedAt.replace('T',' ')}}</p>
      <button class="text-btn" @click="finished=false">返回分析结果</button>
    </section>
    <BatchAnalysis v-if="batch?.status === 'COMMITTED'" v-show="!finished" :key="batch.scopeId + '/' + batch.id"
      :batch="batch.id" :scope="batch.scopeId" :show-receipt="showReceipt" @toggle-receipt="showReceipt=!showReceipt" @complete="analysisComplete = $event" @elapsed="elapsed = $event"
      @finish="finished = analysisComplete" />

    <section v-if="batch && showValidation" class="validation" aria-labelledby="summary-heading">
      <div class="stage-title"><h2>{{batch.status==='COMMITTED' ? '入库回执' : '数据质量校验结果'}}</h2>
        <h3 id="summary-heading" class="badge" :class="{warn:batch.status==='REJECTED' || batch.status==='REVIEW_REQUIRED',good:batch.status==='READY' || batch.status==='COMMITTED'}">{{importBatchStatusLabel[batch.status]}}</h3></div>
      <p>{{batch.fileName}} · 批次 {{ batch.id }} <template v-if="rowPage"> · 本次可见记录 {{rowPage.total}} 条</template></p>
      <dl class="metrics counts" aria-label="批次计数">
        <div><dt>{{ terminal ? '生效新增' : '拟新增' }}</dt><dd>{{ batch.counts.insert }}</dd></div>
        <div><dt>{{ terminal ? '生效更新' : '拟更新' }}</dt><dd>{{ batch.counts.update }}</dd></div>
        <div><dt>跳过</dt><dd>{{ batch.counts.skip }}</dd></div>
        <div><dt>警告行数</dt><dd>{{ batch.counts.warningRows }}</dd></div>
        <div><dt>错误行数</dt><dd>{{ batch.counts.errorRows }}</dd></div>
      </dl>
      <p v-if="batch.status === 'REVIEW_REQUIRED'" class="warning">仍有待核验字段，直接提交将整批退回。</p>
      <p v-if="batch.completedAt">完成时间 <time :datetime="batch.completedAt">{{batch.completedAt}}</time></p>
      <RouterLink v-if="batch.status === 'COMMITTED'" :to="{name:'recruitment-publications',params:{scopeId}}">查看招聘发布</RouterLink>
      <RouterLink v-if="batch.status === 'REJECTED' && imports.submitConflictCode !== 'PREVIEW_STALE'" :to="{name:'import-batches',params:{scopeId}}">重新上传并预览</RouterLink>
    </section>

    <ImportColumnMapping v-if="batch && imports.mapping && mappingStep && !terminal" class="panel"
      :file-name="batch.fileName" :mapping="imports.mapping" :issues="mappingIssues" :busy="busy" :has-file="imports.hasFile"
      :can-preview="batch.status !== 'MAPPING_REQUIRED'" @save="saveMapping" @preview="preview" />
    <p v-if="imports.requests.mapping.status === 'loading'" role="status">正在加载列映射…</p>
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

    <FieldConfirmations v-if="showValidation && rowPage?.items.some(row => row.changes.length)" class="panel"
      :rows="rowPage.items" :editable="reviewable" :busy="busy" @save="saveConfirmations"
      @dirty="unsavedConfirmations = $event" />

    <section v-if="batch && showValidation" class="panel" aria-labelledby="rows-heading">
      <h2 id="rows-heading">批次行</h2>
      <p v-if="imports.requests.rows.status === 'loading'" role="status">正在加载批次行…</p>
      <template v-else-if="rowPage">
        <p v-if="!rowPage.items.length" role="status">
          {{ rowPage.total === 0 ? '暂无批次行。' : '当前页没有批次行。' }}
        </p>
        <div v-else class="quality-grid"><div class="table-scroll">
          <table aria-labelledby="rows-heading">
            <thead>
              <tr><th scope="col">行号</th><th scope="col">岗位名称</th><th scope="col">城市</th><th scope="col">技能要求</th><th scope="col">校验</th></tr>
            </thead>
            <tbody>
              <tr v-for="row in rowPage.items" :key="row.rowNumber">
                <th scope="row">第 {{row.rowNumber}} 行</th>
                <td><strong>{{row.fields.jobTitle || '未知'}}</strong>
                  <details><summary>字段与来源</summary><dl class="fields">
                    <template v-for="(value,field) in row.fields" :key="field"><dt>{{importFieldLabel(field)}}</dt><dd>{{value ?? '未知'}}</dd></template>
                  </dl>
                  <dl v-for="(source,index) in row.sources" :key="index" class="fields">
                    <template v-for="(value,field) in source" :key="field"><dt>{{importFieldLabel(field)}}</dt><dd>{{value ?? '未知'}}</dd></template>
                  </dl></details>
                  <RouterLink v-if="batch.status === 'COMMITTED' && row.publicationId"
                    :to="{name:'recruitment-publications',params:{scopeId},query:{publicationId:row.publicationId}}">查看对应招聘发布</RouterLink>
                  <p v-if="row.action && !row.fields.descriptionExcerpt?.trim() && !row.fields.skillRequirements?.trim()"
                    class="warning" aria-label="岗位正文提示">第 {{ row.rowNumber }} 行缺少可见的岗位正文。如需提取技能，请核对“岗位职责”或“任职要求”的映射与原文。</p>
                  <ImportIssues aria-label="行问题" :issues="row.issues" />
                  <ImportIssues aria-label="提示" :issues="row.warnings" />
                  <ul v-if="row.missingAnalysisFields.length" aria-label="分析缺项">
                    <li v-for="field in row.missingAnalysisFields" :key="field">{{ importFieldLabel(field) }}</li>
                  </ul>
                </td>
                <td>{{row.fields.workCity || '未知'}}</td><td>{{row.fields.skillRequirements || '未知'}}</td>
                <td>{{row.action ? actionLabel[row.action] : '无处理决定'}}</td>
              </tr>
            </tbody>
          </table>
        </div><div class="quality-notes">
          <div><b>来源与必填项核验</b><span>{{batch.status==='REJECTED' ? '整批退回' : '已生成校验结果'}}</span></div>
          <div><b>重复记录</b><span>{{batch.counts.skip}} 条跳过</span></div>
          <div><b>异常提示</b><span>{{batch.counts.errorRows}} 行错误 · {{batch.counts.warningRows}} 行警告</span></div>
          <div><b>字段变更</b><span>{{batch.counts.update}} 条更新</span></div>
        </div></div>
        <nav v-if="pageCount > 1 || page > 1" class="pagination" aria-label="批次行分页">
          <button type="button" :disabled="page <= 1 || busy || unsavedConfirmations" @click="changePage(Math.min(page - 1, pageCount))">
            上一页
          </button>
          <span>第 {{ page }} / {{ pageCount }} 页</span>
          <button type="button" :disabled="page >= pageCount || busy || unsavedConfirmations" @click="changePage(page + 1)">下一页</button>
        </nav>
      </template>
    </section>
    <p v-if="exportError" role="alert" class="notice">{{exportError}}</p>
    <footer v-if="showValidation && batch" class="task-actions">
      <RouterLink :to="{name:'import-batches',params:{scopeId}}">返回批次列表</RouterLink>
      <button v-if="reviewable" :disabled="busy || unsavedConfirmations" @click="editingMapping=true; loadMapping()">查看或修改映射</button>
      <button v-if="batch.counts.errorRows || batch.counts.warningRows" :disabled="exporting || busy" @click="exportIssues">{{exporting ? '正在导出…' : '导出异常记录'}}</button>
      <button v-if="reviewable" class="primary" :disabled="!canSubmit" @click="submit">{{ submitting ? '正在提交…' : '提交整批' }}</button>
    </footer>
    <button v-if="editingMapping && reviewable" class="text-btn" @click="editingMapping=false">返回数据校验</button>
  </ImportWorkspace>
</template>
<style scoped src="../workspace/assets/icons.css"></style>
