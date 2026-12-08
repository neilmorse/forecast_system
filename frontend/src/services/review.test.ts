import { afterEach, expect, it, vi } from 'vitest'
import confirmations from '../../../tests/fixtures/contracts/confirmations.json'
import results from '../../../tests/fixtures/contracts/review-result.json'
import batch from '../../../tests/fixtures/contracts/batch.json'
import { mockFetch } from '../../tests/mocks/http'
import * as imports from './imports'

afterEach(() => vi.unstubAllGlobals())

// Implements: [AC-21] [AC-22] [AC-30]
it.each([confirmations.partialRequest, confirmations.completeRequest, confirmations.withdrawRequest])(
  'AC-21/30 PUT 替换整组核验，仅发送行、字段、依据及修订 $revision', async input => {
    const fetch = mockFetch()
    fetch.mockResolvedValueOnce(Response.json(batch.ready))
    const entries = input.confirmations.map(entry => ({ ...entry, field: entry.field as 'headcount' | 'education',
      confirmedBy: 'client', proposedValue: 'client' }))
    expect(typeof imports.saveConfirmations).toBe('function')
    await expect(imports.saveConfirmations('101', '42', { revision: input.revision, confirmations: entries }, 'token'))
      .resolves.toEqual(batch.ready)
    const [url, options] = fetch.mock.calls[0]
    expect([url, options?.method, JSON.parse(String(options?.body))]).toEqual([
      '/api/scopes/101/import-batches/42/confirmations', 'PUT', input,
    ])
  })

// Implements: [AC-19] [AC-21] [AC-22] [AC-26] [AC-30]
it('AC-19/21/30 原成功批次重放，重建预览区分沿用依据和待核验字段，保留精确人数', async () => {
  const fetch = mockFetch()
  const receipt = { ...batch.committed, ...results.mixedCommitted, processedAt: results.mixedCommitted.completedAt }
  fetch.mockResolvedValueOnce(Response.json(receipt))
  expect(await imports.submitImportBatch('101', '43', '9007199254740999', 'token')).toEqual(receipt)
  expect(fetch.mock.calls[0][1]?.body).toBe('{"revision":"9007199254740999"}')
  const page = { items: [confirmations.rebuiltRow], page: 1, size: 20, total: 1 }
  fetch.mockResolvedValueOnce(Response.json(page))
  expect(await imports.listImportRows('101', '42', { page: 1, size: 20 }, 'token')).toEqual(page)
})
it.each([results.unconfirmed, results.conflict])('AC-22/26 退回保留受影响行和稳定问题码', async result => {
  mockFetch().mockResolvedValueOnce(Response.json(result, { status: 422 }))
  await expect(imports.submitImportBatch('101', result.batchId, '1', 'token')).rejects.toMatchObject(result)
})
