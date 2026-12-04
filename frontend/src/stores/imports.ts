import { defineStore } from 'pinia'
import { computed, onScopeDispose, ref, shallowReactive, shallowRef, watch } from 'vue'
import { HttpError } from '../api/http'
import type { ImportBatchView, ImportRowView } from '../api/types/imports'
import type { Page, PageRequest } from '../api/types/page'
import * as importService from '../services/imports'
import { useSessionStore } from './session'

type Operation = 'upload' | 'list' | 'detail' | 'rows' | 'submit'
type RequestState =
  | { status: 'idle' | 'loading' | 'succeeded'; error?: never }
  | { status: 'failed'; error: unknown }

function requireBatchMatch(batch: ImportBatchView, scopeId: string, batchId?: string) {
  if (batch.scopeId !== scopeId || (batchId !== undefined && batch.id !== batchId)) {
    throw new HttpError('INVALID_RESPONSE', '响应中的批次与请求不符', { kind: 'parse' })
  }
}

// Implements: [REQ-02] [AC-02] [AC-18] [INV-01] [INV-07]
export const useImportsStore = defineStore('imports', () => {
  const session = useSessionStore()
  const scopeId = computed(() => session.selectedScopeId)
  const batchId = ref<string>()
  const batch = shallowRef<ImportBatchView>()
  const batches = shallowRef<Page<ImportBatchView>>()
  const rows = shallowRef<Page<ImportRowView>>()
  const revision = computed(() => batch.value?.revision)
  const requests = shallowReactive<Record<Operation, RequestState>>({
    upload: { status: 'idle' },
    list: { status: 'idle' },
    detail: { status: 'idle' },
    rows: { status: 'idle' },
    submit: { status: 'idle' },
  })
  const submitConflictCode = computed(() => {
    const { error } = requests.submit
    if (error instanceof HttpError && error.status === 409) return error.code
  })

  function clearList() {
    batches.value = undefined
    requests.list = { status: 'idle' }
  }

  function clearBatch(id?: string) {
    batchId.value = id
    batch.value = undefined
    rows.value = undefined
    requests.detail = { status: 'idle' }
    requests.rows = { status: 'idle' }
  }

  function reset() {
    clearList()
    clearBatch()
    requests.upload = { status: 'idle' }
    requests.submit = { status: 'idle' }
  }

  // Implements: [INV-01]. Replace pending states even if the user switches back to the same scope.
  watch([() => session.accessToken, scopeId], reset, { flush: 'sync' })
  onScopeDispose(reset)

  function selectBatch(id: string) {
    if (scopeId.value === undefined || id === batchId.value) return
    clearBatch(id)
    requests.submit = { status: 'idle' }
  }

  async function run<T>(
    operation: Operation,
    send: (scopeId: string, accessToken: string) => Promise<T>,
    receive: (result: T, scopeId: string) => void,
    onFailure?: (error: unknown) => void,
  ): Promise<void> {
    const { selectedScopeId, accessToken } = session
    if (accessToken === undefined) throw new Error('请重新登录')
    if (selectedScopeId === undefined) throw new Error('请先选择授权范围')
    if ((operation === 'upload' || operation === 'submit')
      && (requests.upload.status === 'loading' || requests.submit.status === 'loading')) {
      throw new Error('导入请求正在进行')
    }

    const pending = { status: 'loading' } as const
    requests[operation] = pending
    try {
      const result = await send(selectedScopeId, accessToken)
      if (requests[operation] === pending) {
        receive(result, selectedScopeId)
        requests[operation] = { status: 'succeeded' }
        return
      }
    } catch (error) {
      const current = requests[operation] === pending
      if (error instanceof HttpError && error.status === 401) {
        session.invalidateSession(accessToken)
        if (current) throw error
      }
      if (current) {
        onFailure?.(error)
        requests[operation] = { status: 'failed', error }
        throw error
      }
    }
    throw new Error('导入请求已失效')
  }

  function receiveWrittenBatch(result: ImportBatchView, scopeId: string, expectedId?: string) {
    requireBatchMatch(result, scopeId, expectedId)
    clearBatch(result.id)
    batch.value = result
    clearList()
  }

  function clearBatchResult(id?: string) {
    clearBatch(id)
    clearList()
  }

  // Implements: [AC-25] [INV-01]
  function receiveQueryFailure(error: unknown) {
    if (!(error instanceof HttpError) || (error.status !== 403 && error.status !== 404)) return
    clearBatchResult()
    requests.submit = { status: 'idle' }
  }

  // Implements: [AC-02] [AC-18]
  function upload(file: File): Promise<void> {
    return run('upload', (scope, token) => importService.uploadImportBatch(scope, file, token),
      (result, scope) => {
        receiveWrittenBatch(result, scope)
        requests.submit = { status: 'idle' }
      }, (error) => {
        if (error instanceof HttpError && error.status === 422) {
          clearBatchResult(error.batchId)
          requests.submit = { status: 'idle' }
        }
      })
  }

  function loadBatches(page: PageRequest): Promise<void> {
    batches.value = undefined
    return run('list', (scope, token) => importService.listImportBatches(scope, page, token),
      (result, scope) => {
        for (const item of result.items) requireBatchMatch(item, scope)
        batches.value = result
      }, receiveQueryFailure)
  }

  function loadBatch(id: string): Promise<void> {
    selectBatch(id)
    batch.value = undefined
    return run('detail', (scope, token) => importService.getImportBatch(scope, id, token),
      (result, scope) => {
        requireBatchMatch(result, scope, id)
        batchId.value = result.id
        batch.value = result
        // Implements: [AC-23]. Keep the re-upload guidance on the persisted rejection.
        const conflict = submitConflictCode.value
        if (conflict !== undefined && conflict !== 'PREVIEW_STALE') requests.submit = { status: 'idle' }
      }, receiveQueryFailure)
  }

  function loadRows(id: string, page: PageRequest): Promise<void> {
    selectBatch(id)
    rows.value = undefined
    return run('rows', (scope, token) => importService.listImportRows(scope, id, page, token),
      (result) => { rows.value = result }, receiveQueryFailure)
  }

  // Implements: [AC-02] [AC-18] [AC-23] [INV-07]
  async function submit(): Promise<void> {
    const current = batch.value
    if (current === undefined) throw new Error('请先查询导入批次')
    return run('submit', (scope, token) => importService.submitImportBatch(scope, current.id, current.revision, token),
      (result, scope) => receiveWrittenBatch(result, scope, current.id),
      (error) => {
        if (!(error instanceof HttpError)) return
        if (error.status === 404) clearBatchResult()
        if (error.status === 409) clearBatchResult(current.id)
        if (error.status === 422) clearBatchResult(error.batchId)
      })
  }

  return { scopeId, batchId, batch, batches, rows, revision, requests, submitConflictCode,
    upload, loadBatches, loadBatch, loadRows, submit }
})
