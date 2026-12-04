import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import batch from '../../../tests/fixtures/contracts/batch.json'
import issue from '../../../tests/fixtures/contracts/issue.json'
import previewConflict from '../../../tests/fixtures/contracts/preview-stale.json'
import rows from '../../../tests/fixtures/contracts/rows.json'
import { mockFetch } from '../../tests/mocks/http'
import { getImportBatch, listImportBatches, listImportRows, submitImportBatch, uploadImportBatch } from './imports'

const scopeId = batch.ready.scopeId
const batchId = batch.ready.id
const accessToken = 'synthetic-session-token'
const collection = `/api/scopes/${scopeId}/import-batches`
const pagination = { page: 1, size: 20 }

// Verifies: [REQ-02] [AC-02] [AC-18] [INV-07]
describe('导入批次 Service', () => {
  let fetchMock: ReturnType<typeof mockFetch>

  beforeEach(() => {
    fetchMock = mockFetch()
  })

  afterEach(() => vi.unstubAllGlobals())

  function expectRequest(path: string, method: string) {
    const call = fetchMock.mock.calls[0]
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(call?.[0]).toBe(path)
    expect(call?.[1]?.method).toBe(method)
    expect(new Headers(call?.[1]?.headers).get('Authorization')).toBe(`Bearer ${accessToken}`)
    return call?.[1]
  }

  it.each([
    ['valid.xlsx', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'],
    ['valid.csv', 'text/csv'],
  ])('[AC-02] 上传 %s 的 file 字段并保留同一预览结果', async (name, type) => {
    const file = new File(['synthetic'], name, { type })
    fetchMock.mockResolvedValueOnce(Response.json(batch.ready, { status: 201 }))

    await expect(uploadImportBatch(scopeId, file, accessToken)).resolves.toEqual(batch.ready)

    const request = expectRequest(collection, 'POST')
    expect(request?.body).toBeInstanceOf(FormData)
    const body = request?.body as FormData
    expect([...body.keys()]).toEqual(['file'])
    expect(body.get('file')).toBe(file)
    expect(new Headers(request?.headers).has('Content-Type')).toBe(false)
  })

  it('[AC-02] 分页查询授权批次，保留服务端顺序、修订号与计数', async () => {
    const page = { items: [{ ...batch.committed, id: '43' }, batch.ready], page: 2, size: 5, total: 12 }
    fetchMock.mockResolvedValueOnce(Response.json(page))

    await expect(listImportBatches(scopeId, { page: 2, size: 5 }, accessToken)).resolves.toEqual(page)

    expectRequest(`${collection}?page=2&size=5`, 'GET')
  })

  it.each([batch.ready, batch.committed])('[AC-02] 按范围和批次 ID 查询 $status 详情', async (detail) => {
    fetchMock.mockResolvedValueOnce(Response.json(detail))

    await expect(getImportBatch(scopeId, batchId, accessToken)).resolves.toEqual(detail)

    expectRequest(`${collection}/${batchId}`, 'GET')
  })

  it('[AC-02] 分页核对批次行的出处、精确人数和未知值', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(rows))

    await expect(listImportRows(scopeId, batchId, pagination, accessToken)).resolves.toEqual(rows)

    expectRequest(`${collection}/${batchId}/rows?page=1&size=20`, 'GET')
  })

  it('[AC-18] 退回批次保留三行的行号、字段和原因', async () => {
    const issues = [
      { rowNumber: 3, field: 'companyName', code: 'INVALID_FIELD', message: '企业名称必填' },
      { rowNumber: 17, field: 'headcount', code: 'INVALID_FIELD', message: '招聘人数须为正整数' },
      { rowNumber: 101, field: 'provenance', code: 'MISSING_PROVENANCE', message: '请填写原始链接或出处' },
    ]
    const page = {
      ...rows,
      items: issues.map((problem) => ({
        rowNumber: problem.rowNumber, action: null, publicationId: null, fields: {},
        sources: [], changes: [], warnings: [], issues: [problem],
      })),
      total: 3,
    }
    fetchMock.mockResolvedValueOnce(Response.json(page))

    await expect(listImportRows(scopeId, batchId, pagination, accessToken)).resolves.toEqual(page)
  })

  it.each([batch.submitRequest.revision, '9007199254740993'])(
    '[AC-02] 整批提交只发送字符串修订号 %s 并采用服务端结果', async (revision) => {
      const committed = { ...batch.committed, revision }
      fetchMock.mockResolvedValueOnce(Response.json(committed))

      await expect(submitImportBatch(scopeId, batchId, revision, accessToken)).resolves.toEqual(committed)

      const request = expectRequest(`${collection}/${batchId}/submit`, 'POST')
      expect(new Headers(request?.headers).get('Content-Type')).toBe('application/json')
      expect(JSON.parse(String(request?.body))).toEqual({ revision })
    },
  )

  it.each([
    ['上传', () => uploadImportBatch(scopeId, new File(['invalid'], 'invalid.csv'), accessToken)],
    ['提交', () => submitImportBatch(scopeId, batchId, batch.submitRequest.revision, accessToken)],
  ] as const)('[AC-18] %s 被整批退回时保留可查询批次及逐行问题', async (_, request) => {
    fetchMock.mockResolvedValueOnce(Response.json(issue.rejectedTemplate, { status: 422 }))

    await expect(request()).rejects.toMatchObject({ status: 422, ...issue.rejectedTemplate })
  })

  // Verifies: [AC-23] [AC-25].
  it.each([previewConflict.staleRevision, previewConflict.stalePreview])(
    '[AC-23][AC-25] 提交冲突保留 409、$code、请求 ID 和可见批次 ID', async (failure) => {
      fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 409 }))

      await expect(submitImportBatch(scopeId, batchId, batch.submitRequest.revision, accessToken))
        .rejects.toMatchObject({ status: 409, ...failure })
    },
  )

  it('[AC-02] 合法空分页成功返回，而 503 显式拒绝', async () => {
    const page = { items: [], ...pagination, total: 0 }
    const failure = { ...issue.staleRevision, code: 'SERVICE_UNAVAILABLE', message: '服务暂不可用' }
    fetchMock.mockResolvedValueOnce(Response.json(page))
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 503 }))

    await expect(listImportBatches(scopeId, pagination, accessToken)).resolves.toEqual(page)
    await expect(listImportBatches(scopeId, pagination, accessToken))
      .rejects.toMatchObject({ status: 503, ...failure })
  })

  it.each([
    ['空响应', () => new Response(null, { status: 204 })],
    ['数值修订号', () => Response.json({ ...batch.ready, revision: 1 })],
  ] as const)('[AC-02] 批次详情收到%s时报告无效响应', async (_, response) => {
    fetchMock.mockResolvedValueOnce(response())

    await expect(getImportBatch(scopeId, batchId, accessToken))
      .rejects.toMatchObject({ kind: 'parse', code: 'INVALID_RESPONSE' })
  })
})
