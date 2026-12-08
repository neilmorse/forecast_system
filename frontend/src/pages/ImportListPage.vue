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
    <h1>导入批次</h1>
    <div><RouterLink :to="{ name: 'recruitment-publications', params: { scopeId } }">查看招聘发布</RouterLink></div>

    <section class="panel" aria-labelledby="template-heading">
      <h2 id="template-heading">标准模板</h2>
      <div class="templates">
        <button type="button" :disabled="templateRequest?.status === 'loading'" @click="downloadTemplate()">下载 XLSX 模板</button>
        <button type="button" :disabled="templateRequest?.status === 'loading'" @click="downloadTemplate('csv')">下载 CSV 模板</button>
      </div>
      <p v-if="templateRequest?.status === 'loading'" role="status">正在下载模板…</p>
      <div v-if="templateRequest?.status === 'failed'" class="failure" role="alert">
        <strong>{{ templateForbidden ? '权限不足，无法下载模板' : '模板下载失败' }}</strong>
        <p v-if="!templateForbidden">{{ errorMessage(templateError) }}</p>
        <p v-if="requestId(templateError)">请求标识 {{ requestId(templateError) }}</p>
      </div>
    </section>

    <section class="panel" aria-labelledby="upload-heading">
      <h2 id="upload-heading">上传招聘数据</h2>
      <form :key="scopeId" @submit.prevent="upload">
        <div class="file-picker">
          <label for="import-file">Excel（.xlsx）或 CSV 文件</label>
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

    <section class="panel" aria-labelledby="list-heading">
      <h2 id="list-heading">最近任务</h2>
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
                <td>{{ importBatchStatusLabel[batch.status] }}</td>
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

<style scoped>
.imports {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 1rem;
  max-width: 68rem;
  margin: 2rem auto;
}

h1, h2, p { margin: 0; }
h1 { font-size: 1.75rem; }
h2 { margin-bottom: .85rem; font-size: 1.15rem; }

.panel {
  padding: clamp(1rem, 4vw, 1.5rem);
  border: 1px solid #dbe3ea;
  border-radius: .75rem;
  background: #fff;
}

form, .templates, .pagination {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: .75rem;
}

.file-picker { display: grid; gap: .4rem; min-width: 0; }
label { font-weight: 600; }
input { max-width: 100%; font: inherit; }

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
:is(button, input, a):focus-visible { outline: 2px solid #155562; outline-offset: 2px; }

.failure {
  display: grid;
  justify-items: start;
  gap: .6rem;
  margin-top: 1rem;
  padding: .75rem 1rem;
  border-left: 3px solid #a43b31;
  background: #fff5f4;
  color: #78251e;
  overflow-wrap: anywhere;
}

.table-scroll { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; text-align: left; }
th, td { padding: .65rem .75rem; border-bottom: 1px solid #dbe3ea; white-space: nowrap; }
th { background: #f5f7fa; }
td a { color: #155562; font-variant-numeric: tabular-nums; }
.pagination { align-items: center; justify-content: end; margin-top: 1rem; }
</style>
