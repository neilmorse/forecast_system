<script setup lang="ts">
import { computed, onScopeDispose, shallowRef, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { HttpError } from '../api/http'
import { downloadImportTemplate } from '../services/imports'
import { useSessionStore } from '../stores/session'
import ImportIssues from '../components/ImportIssues.vue'
import { importBatchStatusLabel } from '../components/import-labels'
import { useImportsStore } from '../stores/imports'

const pageSize = 20
const route = useRoute()
const router = useRouter()
const imports = useImportsStore()
const session = useSessionStore()
const file = shallowRef<File>()
const templateRequest = shallowRef<{ status: 'loading' } | { status: 'failed'; error: unknown }>()
const templateError = computed(() => templateRequest.value?.status === 'failed' ? templateRequest.value.error : undefined)
const templateForbidden = computed(() => templateError.value instanceof HttpError && templateError.value.status === 403)
const scopeId = computed(() => typeof route.params.scopeId === 'string' ? route.params.scopeId : undefined)
const page = computed(() => {
  const value = route.query.page
  const number = typeof value === 'string' && /^\d+$/.test(value) ? Number(value) : 1
  return Number.isSafeInteger(number) && number > 0 ? number : 1
})
const pageCount = computed(() => imports.batches === undefined
  ? 1
  : Math.max(1, Math.ceil(imports.batches.total / imports.batches.size)))
const listError = computed(() => imports.requests.list.error)
const uploadError = computed(() => imports.requests.upload.error)
const listForbidden = computed(() => listError.value instanceof HttpError && listError.value.status === 403)
const uploadForbidden = computed(() => uploadError.value instanceof HttpError && uploadError.value.status === 403)
const uploadRejection = computed(() => uploadError.value instanceof HttpError && uploadError.value.status === 422
  ? uploadError.value
  : undefined)
const uploading = computed(() => imports.requests.upload.status === 'loading')

function isCurrentList(scope: string | undefined) {
  return scope !== undefined && route.name === 'import-batches' && scopeId.value === scope && imports.scopeId === scope
}

function requestId(error: unknown) {
  return error instanceof HttpError ? error.requestId : undefined
}

function errorMessage(error: unknown) {
  return error instanceof Error ? error.message : undefined
}

// Implements: [AC-02] [AC-25]
async function loadList() {
  if (!isCurrentList(scopeId.value)) return
  try {
    await imports.loadBatches({ page: page.value, size: pageSize })
  } catch {
    // Active failures render from requests.list. Superseded requests and expired sessions clear it.
  }
}

watch([scopeId, page], loadList, { immediate: true })
watch(scopeId, () => { file.value = undefined })

// Implements: [REQ-02] [AC-02] [AC-25]
function clearTemplateRequest() {
  templateRequest.value = undefined
}
watch([scopeId, () => session.accessToken], clearTemplateRequest, { flush: 'sync' })
onScopeDispose(clearTemplateRequest)

async function downloadTemplate(format?: 'csv') {
  const scope = scopeId.value
  const token = session.accessToken
  if (!scope || !token || !isCurrentList(scope) || templateRequest.value?.status === 'loading') return
  const pending = { status: 'loading' } as const
  templateRequest.value = pending
  try {
    const template = await downloadImportTemplate(scope, token, format)
    if (templateRequest.value !== pending) return
    const link = document.createElement('a')
    link.download = `import-template.${format ?? 'xlsx'}`
    link.href = URL.createObjectURL(template)
    try {
      link.click()
    } finally {
      window.setTimeout(() => URL.revokeObjectURL(link.href), 0)
    }
    clearTemplateRequest()
  } catch (error) {
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    if (templateRequest.value === pending) templateRequest.value = { status: 'failed', error }
  }
}

async function changePage(next: number) {
  await router.push({
    name: 'import-batches',
    params: { scopeId: scopeId.value },
    query: { ...route.query, page: next === 1 ? undefined : String(next) },
  })
}

function selectFile(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0]
}

// Implements: [AC-02] [AC-18] [AC-25] [INV-01]
async function upload() {
  const scope = scopeId.value
  if (!file.value || uploading.value || !isCurrentList(scope)) return
  let batchId: string | undefined
  try {
    await imports.upload(file.value)
    batchId = imports.batchId
  } catch (error) {
    if (!isCurrentList(scope) || imports.requests.upload.error !== error) return
    // Other upload errors render on this page.
    if (!(error instanceof HttpError) || error.status !== 422) return
    batchId = error.batchId
    if (batchId === undefined) await loadList()
  }
  if (batchId !== undefined && isCurrentList(scope)) {
    await router.push({ name: 'import-batch', params: { scopeId: scope, batchId } })
  }
}
</script>

<template>
  <div class="imports">
    <header class="page-head"><div><div class="kicker"><span class="tag deep">数据接入</span></div><h1 aria-label="导入批次">数据导入与分析</h1><p>上传招聘文件，完成字段映射与核验后，整批提交到当前授权范围。</p></div>
      <RouterLink class="btn" :to="{ name:'recruitment-publications', params:{scopeId} }"><i class="ico" data-i="database" />查看招聘发布</RouterLink></header>
    <ol class="steps" aria-label="导入流程"><li v-for="(step,i) in ['上传招聘文件','字段映射','预览与核验','整批提交']" :key="step"><b>{{ i+1 }}</b>{{ step }}</li></ol>
    <div class="import-tools">
    <section class="panel" aria-labelledby="template-heading">
      <header class="panel-h"><div><h2 id="template-heading">标准模板</h2><p>选择与源文件一致的格式。</p></div></header>
      <div class="templates pad">
        <button type="button" :disabled="templateRequest?.status === 'loading'" @click="downloadTemplate()"><i class="ico" data-i="file-text" />下载 XLSX 模板</button>
        <button type="button" :disabled="templateRequest?.status === 'loading'" @click="downloadTemplate('csv')"><i class="ico" data-i="file-text" />下载 CSV 模板</button>
      </div>
      <p v-if="templateRequest?.status === 'loading'" role="status">正在下载模板…</p>
      <div v-if="templateRequest?.status === 'failed'" class="failure" role="alert">
        <strong>{{ templateForbidden ? '权限不足，无法下载模板' : '模板下载失败' }}</strong>
        <p v-if="!templateForbidden">{{ errorMessage(templateError) }}</p>
        <p v-if="requestId(templateError)">请求标识 {{ requestId(templateError) }}</p>
      </div>
    </section>

    <section class="panel" aria-labelledby="upload-heading">
      <header class="panel-h"><div><h2 id="upload-heading">上传招聘数据</h2><p>选择文件后即可新建导入批次。</p></div></header>
      <form :key="scopeId" @submit.prevent="upload">
        <div class="drop-area">
          <i class="ico upload-icon" data-i="upload-cloud" /><strong>{{ file?.name || "点击选择或拖入招聘文件" }}</strong><label for="import-file">Excel（.xlsx）或 CSV 文件</label>
          <input
            id="import-file" name="file" type="file" accept=".xlsx,.csv" required
            :disabled="uploading" @change="selectFile"
          >
        </div>
        <button type="submit" class="primary" :disabled="!file || uploading">
          {{ uploading ? '正在上传…' : '新建导入' }}
        </button>
      </form>

      <div v-if="imports.requests.upload.status === 'failed'" class="failure" role="alert">
        <strong>{{ uploadForbidden ? '权限不足，无法上传文件' : '上传失败' }}</strong>
        <p v-if="!uploadForbidden && errorMessage(uploadError)">{{ errorMessage(uploadError) }}</p>
        <ImportIssues v-if="uploadRejection" :issues="uploadRejection.issues" />
        <p v-if="requestId(uploadError)">请求标识 {{ requestId(uploadError) }}</p>
      </div>
    </section>

    </div>
    <section class="panel tasks" aria-labelledby="list-heading">
      <header class="panel-h"><div><h2 id="list-heading">最近任务</h2><p>打开批次编号可继续核验或回查结果。</p></div><span v-if="imports.batches" class="tag">共 {{ imports.batches.total }} 个批次</span></header>
      <p v-if="imports.requests.list.status === 'loading'" role="status">正在加载批次…</p>
      <div v-else-if="imports.requests.list.status === 'failed'" class="failure">
        <div role="alert">
          <strong>{{ listForbidden ? '权限不足，无法查看批次列表' : '加载批次列表失败' }}</strong>
          <p v-if="!listForbidden && errorMessage(listError)">{{ errorMessage(listError) }}</p>
          <p v-if="requestId(listError)">请求标识 {{ requestId(listError) }}</p>
        </div>
        <button v-if="!listForbidden" type="button" @click="loadList">重试</button>
      </div>

      <template v-else-if="imports.batches">
        <p v-if="!imports.batches.items.length" role="status">
          {{ imports.batches.total === 0 ? '暂无导入批次。' : '当前页没有批次。' }}
        </p>
        <div v-else class="table-scroll">
          <table aria-labelledby="list-heading">
            <thead>
              <tr><th scope="col">文件名</th><th scope="col">批次 ID</th><th scope="col">状态</th><th scope="col">处理时间</th><th scope="col">错误行数</th></tr>
            </thead>
            <tbody>
              <tr v-for="batch in imports.batches.items" :key="batch.id">
                <td>{{ batch.fileName ?? '未记录' }}</td>
                <td>
                  <RouterLink :to="{ name: 'import-batch', params: { scopeId, batchId: batch.id } }">{{ batch.id }}</RouterLink>
                </td>
                <td><span :class="['tag', batch.counts.errorRows ? 'amber' : 'deep']">{{ importBatchStatusLabel[batch.status] }}</span></td>
                <td><time :datetime="batch.processedAt">{{ batch.processedAt }}</time></td>
                <td>{{ batch.counts.errorRows }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <nav v-if="pageCount > 1 || page > 1" class="pagination" aria-label="批次列表分页">
          <button type="button" :disabled="page <= 1" @click="changePage(Math.min(page - 1, pageCount))">上一页</button>
          <span>第 {{ page }} / {{ pageCount }} 页</span>
          <button type="button" :disabled="page >= pageCount" @click="changePage(page + 1)">下一页</button>
        </nav>
      </template>
    </section>
  </div>
</template>

<style scoped src="../workspace/workspace.css"></style>
<style scoped src="../workspace/assets/icons.css"></style>
<style scoped>
.steps {display:flex;list-style:none;gap:8px;margin:0 0 16px;padding:14px 18px;border:1px solid var(--line);border-radius:6px;background:white;flex-wrap:wrap}
.steps li {display:flex;align-items:center;gap:8px;flex:1;color:var(--muted);white-space:nowrap}.steps li:not(:last-child):after {content:'';height:1px;background:var(--line);flex:1}
.steps b {display:grid;place-items:center;border-radius:50%;width:24px;height:24px;background:#eaf2f9;color:var(--blue)}.steps li:first-child b{background:var(--nav-on);color:white}
.import-tools {display:grid;grid-template-columns:minmax(0,2fr) minmax(240px,1fr);gap:16px;margin-bottom:16px}.import-tools>[aria-labelledby=upload-heading]{grid-column:1;grid-row:1}.import-tools>[aria-labelledby=template-heading]{grid-column:2;grid-row:1}
.templates {display:grid;gap:10px}.templates button {display:flex;align-items:center;gap:12px;text-align:left;color:var(--blue);background:#f6f9fc}
.templates button, form button,.pagination button,.failure button {border:1px solid var(--line);border-radius:5px;padding:9px 14px}
form {display:grid;justify-items:end;gap:10px;padding:16px}.drop-area{position:relative;display:grid;justify-items:center;align-content:center;gap:5px;min-height:138px;width:100%;text-align:center;background:#f4f9fd;border:1px dashed #88adc9;border-radius:6px}
.drop-area:focus-within,.drop-area:hover{outline:2px solid #6698bd}.drop-area input{position:absolute;inset:0;width:100%;height:100%;opacity:0;cursor:pointer;margin:0}.drop-area strong{overflow-wrap:anywhere;max-width:100%}.upload-icon{width:28px;height:28px;color:var(--blue)}.drop-area label{color:var(--muted);font-size:12px}
.primary{background:var(--nav-on);color:white}.table-scroll{overflow:auto}.tasks{overflow:hidden}.pagination,.failure,[role=status]{padding:12px}.failure{color:#963b35}.pagination{display:flex;align-items:center;gap:10px}
@media(max-width:760px){.import-tools{grid-template-columns:minmax(0,1fr)}.import-tools>[aria-labelledby=template-heading]{grid-column:1;grid-row:2}.steps li{flex:1 1 40%}}
</style>
