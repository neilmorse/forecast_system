import { defineStore } from 'pinia'
import { computed, onScopeDispose, ref, shallowReactive, shallowRef, watch } from 'vue'
import { HttpError } from '../api/http'
import type { FieldConfirmation, ImportBatchView, ImportRowView, MappingView, SaveMappingRequest } from '../api/types/imports'
import type { Page, PageRequest } from '../api/types/page'
import * as importService from '../services/imports'
import { useSessionStore } from './session'

const writes = ['upload', 'saveMapping', 'preview', 'confirm', 'submit'] as const
type Operation = typeof writes[number] | 'list' | 'detail' | 'rows' | 'mapping' | 'headers' | 'tags'
type RequestState =
  | { status: 'idle' | 'loading' | 'succeeded'; error?: never }
  | { status: 'failed'; error: unknown }

function requireBatchMatch(batch: ImportBatchView, scopeId: string, batchId?: string) {
  if (batch.scopeId !== scopeId || (batchId !== undefined && batch.id !== batchId)) {
    throw new HttpError('INVALID_RESPONSE', '响应中的批次与请求不符', { kind: 'parse' })
  }
}

function isTerminal(batch: ImportBatchView) {
  return batch.status === 'COMMITTED' || batch.status === 'REJECTED'
}

// Implements: [REQ-02] [AC-02] [AC-18] [AC-25] [AC-27] [AC-28] [AC-30] [INV-01] [INV-07]
export const useImportsStore = defineStore('imports', () => {
  const session = useSessionStore()
  const scopeId = computed(() => session.selectedScopeId)
  const batchId = ref<string>()
  const batch = shallowRef<ImportBatchView>()
  const batches = shallowRef<Page<ImportBatchView>>()
  const mapping = shallowRef<MappingView>()
  const rows = shallowRef<Page<ImportRowView>>()
  const sourceHeaders = shallowRef<(string | null)[]>()
  const originalFile = shallowRef<File>()
  const hasFile = computed(() => originalFile.value !== undefined)
  const revision = computed(() => batch.value?.revision)
  const requests = shallowReactive<Record<Operation, RequestState>>({
    upload: { status: 'idle' },
    saveMapping: { status: 'idle' },
    preview: { status: 'idle' },
    confirm: { status: 'idle' },
    list: { status: 'idle' },
    mapping: { status: 'idle' },
    headers: { status: 'idle' },
    tags: { status: 'idle' },
    detail: { status: 'idle' },
    rows: { status: 'idle' },
    submit: { status: 'idle' },
  })
  const tagSuggestions = shallowRef<importService.SkillTagSuggestion[]>([])
  const hasTagEvidence = ref(false)
  const tagMappingReady = computed(() => {
    const targets = mapping.value?.columns.map(column => {
      if (column.confirmed || column.targetField) return column.targetField
      const header = sourceHeaders.value?.[column.sourceIndex - 1]?.trim()
      if (header === '职位描述' || header === '岗位职责') return 'descriptionExcerpt'
      if (header === '任职要求') return 'skillRequirements'
      return null
    }) ?? []
    const unique = (name: string) => targets.filter(target => target === name).length === 1
    return unique('descriptionExcerpt') || (unique('sourceChannel') && unique('skillRequirements'))
  })

  async function matchTags() {
    const file = originalFile.value
    const view = mapping.value
    if (!file || !view || !tagMappingReady.value || requests.tags.status === 'loading') return
    try {
      await run('tags', async (scope, token) => {
        const pending = requests.tags
        const suggestions = new Map<string, importService.SkillTagSuggestion>()
        let offset: number | null = 0
        let snapshot: string | undefined
        let hasEvidence = false
        do {
          const page = await importService.matchImportTags(scope, view.batchId, view.revision, file, token, offset, snapshot)
          if (requests.tags !== pending) throw new Error('标签匹配请求已失效')
          for (const tag of page.tags) suggestions.set(JSON.stringify([tag.term, tag.label]), tag)
          offset = page.next
          snapshot = page.snapshot
          hasEvidence = page.hasEvidence
        } while (offset !== null)
        return { tags: Array.from(suggestions.values()), hasEvidence }
      }, result => {
        tagSuggestions.value = result.tags
        hasTagEvidence.value = result.hasEvidence
      })
    } catch {
      // run exposes the current failure and invalidates obsolete requests.
    }
  }
  watch([originalFile, () => mapping.value?.batchId, () => mapping.value?.revision, tagMappingReady, sourceHeaders],
    ([file, id, rev, ready, headers]) => {
      requests.tags = { status: 'idle' }
      tagSuggestions.value = []
      hasTagEvidence.value = false
      if (file && id && rev && ready && headers) void matchTags()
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
    mapping.value = undefined
    requests.mapping = { status: 'idle' }
    batchId.value = id
    batch.value = undefined
    rows.value = undefined
    requests.detail = { status: 'idle' }
    requests.rows = { status: 'idle' }
  }

  function leaveBatch(id?: string) {
    originalFile.value = undefined
    sourceHeaders.value = undefined
    requests.headers = { status: 'idle' }
    clearBatch(id)
    for (const operation of writes) requests[operation] = { status: 'idle' }
  }

  function leaveImport() {
    clearList()
    leaveBatch()
  }

  // Implements: [INV-01]. Replace pending states even if the user switches back to the same scope.
  watch([() => session.accessToken, scopeId], leaveImport, { flush: 'sync' })
  onScopeDispose(leaveImport)

  function selectBatch(id: string) {
    if (scopeId.value === undefined || id === batchId.value) return
    leaveBatch(id)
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
    if (writes.some((write) => write === operation) && writes.some((write) => requests[write].status === 'loading')) {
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

  function receiveWrittenBatch(result: ImportBatchView, scopeId: string, expectedId?: string, file = originalFile.value) {
    requireBatchMatch(result, scopeId, expectedId)
    if (result.id !== batchId.value) leaveBatch(result.id)
    else clearBatch(result.id)
    batch.value = result
    originalFile.value = isTerminal(result) ? undefined : file
    clearList()
  }

  function clearBatchResult(id?: string) {
    clearBatch(id)
    clearList()
  }

  // Implements: [AC-25] [INV-01]
  function receiveQueryFailure(error: unknown) {
    if (!(error instanceof HttpError) || (error.status !== 403 && error.status !== 404)) return
    leaveImport()
  }

  // Implements: [AC-02] [AC-18]
  async function upload(file: File, sheetIndex?: number): Promise<string[] | undefined> {
    let worksheets: string[] | undefined
    await run('upload', (scope, token) => importService.uploadImportBatch(scope, file, token, sheetIndex),
      (result, scope) => {
        if ('worksheets' in result) {
          worksheets = result.worksheets
          return
        }
        receiveWrittenBatch(result, scope, undefined, file)
        requests.submit = { status: 'idle' }
      }, (error) => {
        if (error instanceof HttpError && (error.status === 403 || error.status === 404)) leaveBatch()
        if (error instanceof HttpError && error.status === 422) {
          originalFile.value = undefined
          clearBatchResult(error.batchId)
          requests.submit = { status: 'idle' }
        }
      })
    return worksheets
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
        if (isTerminal(result)) originalFile.value = undefined
        if (requests.confirm.status === 'failed') requests.confirm = { status: 'idle' }
        // A fresh receipt replaces conflicts from an older revision.
        for (const operation of ['mapping', 'saveMapping', 'preview'] as const) {
          const { error } = requests[operation]
          if (error instanceof HttpError && error.code === 'BATCH_REVISION_CONFLICT') requests[operation] = { status: 'idle' }
        }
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

  // Implements: [AC-25] [AC-27] [AC-28] [AC-30]
  function receiveRevisionFailure(error: unknown, id: string) {
    receiveQueryFailure(error)
    if (error instanceof HttpError && error.code === 'BATCH_REVISION_CONFLICT') {
      clearBatchResult(id)
    }
  }

  // Implements: [AC-24] [AC-25] [AC-27] [AC-30]
  function loadMapping(id: string) {
    mapping.value = undefined
    return run('mapping', (scope, token) => importService.getImportMapping(scope, id, token), (result) => {
      if (result.revision !== batch.value?.revision) {
        throw new HttpError('BATCH_REVISION_CONFLICT', '批次修订号已变化，请刷新后重试', { kind: 'parse' })
      }
      mapping.value = result
    }, (error) => receiveRevisionFailure(error, id))
  }

  async function loadHeaders(file = originalFile.value) {
    const current = batch.value
    if (!file || !current) return
    sourceHeaders.value = undefined
    originalFile.value = undefined
    await run('headers', (scope, token) => importService.readSourceHeaders(scope, current.id, current.revision, file, token),
      headers => {
        sourceHeaders.value = headers
        originalFile.value = file
      }, receiveQueryFailure)
  }

  async function saveMapping(columns: SaveMappingRequest['columns']): Promise<void> {
    const current = batch.value
    if (!current) throw new Error('请先查询导入批次')
    return run('saveMapping', async (scope, token) => {
      const pending = requests.saveMapping
      const saved = await importService.saveImportMapping(scope, current.id, { revision: current.revision, columns }, token)
      if (requests.saveMapping !== pending) throw new Error('导入请求已失效')
      requests.preview = { status: 'idle' }
      if (saved.revision === current.revision) {
        mapping.value = saved
        return
      }

      // PUT returns the mapping. Fetch the batch for its new status, counts and processing time.
      clearBatchResult(current.id)
      const receipt = await importService.getImportBatch(scope, current.id, token)
      return { receipt, saved }
    }, (result, scope) => {
      if (!result) return
      receiveWrittenBatch(result.receipt, scope, current.id)
      if (result.receipt.revision === result.saved.revision) mapping.value = result.saved
    }, (error) => receiveRevisionFailure(error, current.id))
  }

  // Implements: [AC-25] [AC-27] [AC-28] [AC-30]
  async function preview(file = originalFile.value): Promise<void> {
    const current = batch.value
    if (!current) throw new Error('请先查询导入批次')
    if (!file) throw new Error('请重新选择原文件')
    return run('preview', (scope, token) => {
      originalFile.value = file
      return importService.previewImportBatch(scope, current.id, file, current.revision, token)
    }, (result, scope) => {
      receiveWrittenBatch(result, scope, current.id)
    }, (error) => {
      receiveRevisionFailure(error, current.id)
      if (!(error instanceof HttpError)) return
      if (error.code === 'FILE_MISMATCH') {
        originalFile.value = undefined
        sourceHeaders.value = undefined
      }
      if (error.status === 422 && error.code !== 'MISSING_REQUIRED_MAPPING') {
        originalFile.value = undefined
        clearBatchResult(error.batchId)
      }
    })
  }

  // Implements: [AC-21] [AC-22] [AC-25] [AC-30]. PUT replaces the entire collection, including other pages.
  async function saveConfirmations(selected: FieldConfirmation[]): Promise<void> {
    const current = batch.value
    const visible = rows.value
    if (!current || !visible || (current.status !== 'READY' && current.status !== 'REVIEW_REQUIRED')) {
      throw new Error('请先查询当前预览')
    }
    return run('confirm', async (scope, token) => {
      const pending = requests.confirm
      const confirmations = [...selected]
      for (let page = 1; page <= Math.ceil(visible.total / visible.size); page++) {
        if (page === visible.page) continue
        const other = await importService.listImportRows(scope, current.id, { page, size: visible.size }, token)
        if (pending !== requests.confirm) throw new Error('导入请求已失效')
        if (other.page !== page || other.size !== visible.size || other.total !== visible.total) {
          throw new HttpError('BATCH_REVISION_CONFLICT', '批次行已变化，请刷新批次', { kind: 'parse' })
        }
        for (const row of other.items) {
          for (const { field, confirmation } of row.changes) {
            if (confirmation) confirmations.push({ rowNumber: row.rowNumber, field, basis: confirmation.basis })
          }
        }
      }
      return importService.saveConfirmations(scope, current.id, { revision: current.revision, confirmations }, token)
    }, (result, scope) => receiveWrittenBatch(result, scope, current.id),
      (error) => receiveRevisionFailure(error, current.id))
  }

  // Implements: [AC-02] [AC-18] [AC-23] [INV-07]
  async function submit(): Promise<void> {
    const current = batch.value
    if (current === undefined) throw new Error('请先查询导入批次')
    if (current.status !== 'READY' && current.status !== 'REVIEW_REQUIRED') throw new Error('当前批次不可提交')
    return run('submit', (scope, token) => importService.submitImportBatch(scope, current.id, current.revision, token),
      (result, scope) => receiveWrittenBatch(result, scope, result.status === 'COMMITTED' ? undefined : current.id),
      (error) => {
        if (!(error instanceof HttpError)) return
        receiveQueryFailure(error)
        if (error.code === 'PREVIEW_STALE' || error.status === 422) originalFile.value = undefined
        if (error.status === 409) clearBatchResult(current.id)
        if (error.status === 422) clearBatchResult(error.batchId)
      })
  }

  return { tagSuggestions, tagMappingReady, hasTagEvidence, matchTags, sourceHeaders, loadHeaders, scopeId, batchId, batch, batches, rows, mapping, loadMapping, revision, requests, submitConflictCode, hasFile,
    upload, loadBatches, loadBatch, loadRows, saveMapping, preview, saveConfirmations, submit, leaveImport }
})
