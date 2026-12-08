import { createPinia, disposePinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import batch from '../../../tests/fixtures/contracts/batch.json'
import examples from '../../../tests/fixtures/contracts/confirmations.json'
import fixtures from '../../../tests/fixtures/contracts/session.json'
import issue from '../../../tests/fixtures/contracts/issue.json'
import { mockFetch } from '../../tests/mocks/http'
import { useImportsStore } from './imports'
import { useSessionStore } from './session'

const receipt = { ...batch.ready, status: 'REVIEW_REQUIRED' }
const rowPage = { items: [examples.rebuiltRow], page: 1, size: 1, total: 2 }
let pinia: ReturnType<typeof createPinia>
let fetch: ReturnType<typeof mockFetch>
let store: ReturnType<typeof useImportsStore>
beforeEach(async () => {
  vi.useFakeTimers()
  vi.setSystemTime(Date.parse(fixtures.loginResponse.expiresAt) - 60000)
  pinia = createPinia()
  setActivePinia(pinia)
  fetch = mockFetch()
  fetch.mockResolvedValueOnce(Response.json(fixtures.loginResponse))
  await useSessionStore().login(fixtures.loginRequest)
  useSessionStore().selectScope(receipt.scopeId)
  store = useImportsStore()
  fetch.mockResolvedValueOnce(Response.json(receipt))
  await store.loadBatch(receipt.id)
  fetch.mockResolvedValueOnce(Response.json(rowPage))
  await store.loadRows(receipt.id, rowPage)
  fetch.mockClear()
})
afterEach(() => { disposePinia(pinia); vi.useRealTimers(); vi.unstubAllGlobals() })

// Implements: [AC-21] [AC-22] [AC-30]
it.each([['部分保存', [ { rowNumber: 2, field: 'headcount', basis: '勘误' } ]], ['撤回本页', []]] as const)(
  'AC-21/30 %s 保留其他页核验，按当前修订替换整组并失效旧行', async (_name, selected) => {
    fetch.mockResolvedValueOnce(Response.json({ ...rowPage, page: 2, items: [{ ...examples.rebuiltRow, rowNumber: 3 }] }))
    fetch.mockResolvedValueOnce(Response.json({ ...receipt, revision: '2' }))
    expect(typeof store.saveConfirmations).toBe('function')
    await store.saveConfirmations([...selected])
    expect(JSON.parse(String(fetch.mock.lastCall?.[1]?.body))).toEqual({ revision: '1', confirmations: [
      ...selected, { rowNumber: 3, field: 'education', basis: '核对学历要求' },
    ] })
    expect(store.revision).toBe('2')
    expect(store.rows).toBeUndefined()
  })

// Implements: [AC-19] [AC-23] [AC-30]
it.each(['BATCH_REVISION_CONFLICT', 'PREVIEW_REQUIRED', 'PREVIEW_STALE'])('AC-23/30 %s 旧预览禁提并可重查当前回执', async code => {
  fetch.mockResolvedValueOnce(Response.json({ ...issue.staleRevision, code, batchId: receipt.id }, { status: 409 }))
  await expect(store.submit()).rejects.toMatchObject({ code })
  expect(store.batchId).toBe(receipt.id)
  expect(store.rows).toBeUndefined()
  const status = code === 'PREVIEW_STALE' ? 'REJECTED' : 'PENDING_VALIDATION'
  fetch.mockResolvedValueOnce(Response.json({ ...receipt, status, revision: '2' }))
  await store.loadBatch(receipt.id)
  expect(store.batch?.status).toBe(status)
  await expect(store.submit()).rejects.toThrow('当前批次不可提交')
  expect(fetch).toHaveBeenCalledTimes(2)
})
it('AC-19 提交响应丢失后重试，以原成功批次为准', async () => {
  fetch.mockRejectedValueOnce(new TypeError('响应丢失'))
  await expect(store.submit()).rejects.toMatchObject({ code: 'NETWORK_ERROR' })
  fetch.mockResolvedValueOnce(Response.json({ ...batch.committed, id: '41' }))
  await store.submit()
  expect(store.batchId).toBe('41')
  expect(store.batch?.status).toBe('COMMITTED')
})

// Implements: [AC-21] [AC-23] [AC-30]
it('AC-30 核验响应丢失后按旧修订重试，冲突后重查只保留服务端认可的依据', async () => {
  const current = { ...rowPage, total: 1 }
  fetch.mockResolvedValueOnce(Response.json(current))
  await store.loadRows(receipt.id, current)
  fetch.mockRejectedValueOnce(new TypeError('响应丢失'))
  await expect(store.saveConfirmations([])).rejects.toMatchObject({ code: 'NETWORK_ERROR' })
  fetch.mockResolvedValueOnce(Response.json(issue.staleRevision, { status: 409 }))
  await expect(store.saveConfirmations([])).rejects.toMatchObject({ code: 'BATCH_REVISION_CONFLICT' })
  expect(store.rows).toBeUndefined()
  fetch.mockResolvedValueOnce(Response.json({ ...receipt, revision: '2' }))
  await store.loadBatch(receipt.id)
  fetch.mockResolvedValueOnce(Response.json({ ...current, items: [{
    ...examples.rebuiltRow, changes: examples.rebuiltRow.changes.map(change => ({ ...change, confirmation: null })),
  }] }))
  await store.loadRows(receipt.id, current)
  expect(store.rows?.items[0].changes.map(c => c.confirmation)).toEqual([null, null])
  expect(store.requests.confirm.status).toBe('idle')
})
