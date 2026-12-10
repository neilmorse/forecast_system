<script setup lang="ts">
import ImportWorkspace from '../components/ImportWorkspace.vue'
import { computed, nextTick, ref, shallowRef, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { HttpError } from '../api/http'
import ImportIssues from '../components/ImportIssues.vue'
import { importBatchStatusLabel } from '../components/import-labels'
import { useImportsStore } from '../stores/imports'

const pageSize = 20
const route = useRoute()
const router = useRouter()
const imports = useImportsStore()
const file = shallowRef<File>()
const worksheets = ref<string[]>([])
const sheetIndex = ref<number>()
watch(file, () => { worksheets.value = []; sheetIndex.value = undefined }, { flush: 'sync' })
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

watch(() => route.hash, async hash => {
  if (hash !== '#recent-tasks' && hash !== '#upload-heading') return
  await nextTick()
  document.getElementById(hash.slice(1))?.scrollIntoView?.({block:'start'})
}, { immediate:true })
watch([scopeId, page], loadList, { immediate: true })
watch(scopeId, () => { file.value = undefined })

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
    const names = await imports.upload(file.value, sheetIndex.value)
    if (names) {
      worksheets.value = names
      return
    }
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
  <ImportWorkspace class="imports" :step="1" :total="imports.batches?.total">
    <section aria-labelledby="upload-heading">
      <h2 id="upload-heading">上传招聘数据</h2>
      <p>选择一份招聘文件，上传后可核对源列与系统字段。</p>
      <form :key="scopeId" @submit.prevent="upload">
        <div class="drop-area">
          <i class="ico upload-icon" data-i="upload-cloud" /><strong>{{ file?.name || "点击选择或拖入招聘文件" }}</strong><label for="import-file">Excel（.xlsx）或 CSV 文件</label>
          <input
            id="import-file" name="file" type="file" accept=".xlsx,.csv" required
            :disabled="uploading" @change="selectFile"
          >
        </div>
        <div v-if="worksheets.length">
          <label for="import-sheet">选择要导入的工作表</label>
          <select id="import-sheet" v-model="sheetIndex" :disabled="uploading" required>
            <option :value="undefined" disabled>请选择工作表</option>
            <option v-for="(name, index) in worksheets" :key="index" :value="index">{{ name }}</option>
          </select>
        </div>
        <button type="submit" class="primary" :disabled="!file || uploading || (worksheets.length > 0 && sheetIndex === undefined)">
          {{ uploading ? '正在上传…' : worksheets.length ? '导入所选工作表' : '新建导入' }}
        </button>
      </form>

      <div v-if="imports.requests.upload.status === 'failed'" class="failure" role="alert">
        <strong>{{ uploadForbidden ? '权限不足，无法上传文件' : '上传失败' }}</strong>
        <p v-if="!uploadForbidden && errorMessage(uploadError)">{{ errorMessage(uploadError) }}</p>
        <ImportIssues v-if="uploadRejection" :issues="uploadRejection.issues" />
        <p v-if="requestId(uploadError)">请求标识 {{ requestId(uploadError) }}</p>
      </div>
    </section>

    <footer class="task-actions"><RouterLink :to="{name:'recruitment-publications',params:{scopeId}}">查看招聘发布</RouterLink></footer>
    <template #recent>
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
          <table aria-label="最近任务" class="recent-table">
            <tbody><tr v-for="batch in imports.batches.items" :key="batch.id"><td>
              <RouterLink :aria-label="batch.id" :to="{ name:'import-batch',params:{ scopeId,batchId:batch.id } }">
                <strong>{{batch.fileName ?? '未记录'}}</strong><small>批次 {{batch.id}} · <time :datetime="batch.processedAt">{{batch.processedAt.replace('T',' ').slice(0,16)}}</time></small>
              </RouterLink></td><td><span class="badge" :class="{good:batch.status==='COMMITTED', warn:batch.status==='REJECTED'}">{{importBatchStatusLabel[batch.status]}}</span>
              <small v-if="batch.counts.errorRows">错误 {{batch.counts.errorRows}} 行</small></td></tr></tbody>
          </table>
        </div>
        <nav v-if="pageCount > 1 || page > 1" class="pagination" aria-label="批次列表分页">
          <button type="button" :disabled="page <= 1" @click="changePage(Math.min(page - 1, pageCount))">上一页</button>
          <span>第 {{ page }} / {{ pageCount }} 页</span>
          <button type="button" :disabled="page >= pageCount" @click="changePage(page + 1)">下一页</button>
        </nav>
      </template>
    </template>
  </ImportWorkspace>
</template>
<style scoped src="../workspace/assets/icons.css"></style>
