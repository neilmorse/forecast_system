import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mockFetch } from '../../tests/mocks/http'
import issues from '../../../tests/fixtures/contracts/issue.json'
import { request } from './http'

// Verifies: [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25]
describe('同源 HTTP Client', () => {
  let fetchMock: ReturnType<typeof mockFetch>

  beforeEach(() => {
    fetchMock = mockFetch()
  })

  afterEach(() => vi.unstubAllGlobals())

  it.each([
    ['valid.xlsx', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'],
    ['valid.csv', 'text/csv'],
  ])('[AC-02] 同源上传 %s 时携带 Bearer 并由 Fetch 生成 multipart 边界', async (name, type) => {
    const file = new File(['synthetic'], name, { type })
    const body = new FormData()
    body.append('file', file)
    const response = { id: '42', status: 'READY' }
    fetchMock.mockResolvedValueOnce(Response.json(response, { status: 201 }))

    await expect(request('/scopes/101/import-batches', {
      method: 'POST', accessToken: 'synthetic-token', body,
    })).resolves.toEqual(response)

    const call = fetchMock.mock.calls[0]
    expect(call?.[0]).toBe('/api/scopes/101/import-batches')
    expect(call?.[1]?.body).toBe(body)
    expect(body.get('file')).toMatchObject({ name, type })
    const headers = new Headers(call?.[1]?.headers)
    expect(headers.get('Authorization')).toBe('Bearer synthetic-token')
    expect(headers.has('Content-Type')).toBe(false)
  })

  it('[AC-25] 登出 204 携带 Bearer 并跳过 JSON 解析', async () => {
    const response = new Response(null, { status: 204 })
    const json = vi.spyOn(response, 'json')
    fetchMock.mockResolvedValueOnce(response)

    await expect(request('/session', { method: 'DELETE', accessToken: 'synthetic-token' }))
      .resolves.toBeUndefined()

    const call = fetchMock.mock.calls[0]
    expect(call?.[0]).toBe('/api/session')
    expect(call?.[1]?.method).toBe('DELETE')
    expect(new Headers(call?.[1]?.headers).get('Authorization')).toBe('Bearer synthetic-token')
    expect(json).not.toHaveBeenCalled()
  })

  it.each([
    [400, 'INVALID_REQUEST'],
    [401, 'UNAUTHORIZED'],
    [403, 'FORBIDDEN'],
    [404, 'NOT_FOUND'],
    [409, 'PREVIEW_STALE'],
    [413, 'PAYLOAD_TOO_LARGE'],
    [415, 'UNSUPPORTED_MEDIA_TYPE'],
    [429, 'TOO_MANY_REQUESTS'],
    [500, 'INTERNAL_SERVER_ERROR'],
    [503, 'SERVICE_UNAVAILABLE'],
  ])('[AC-02][AC-18][AC-25] HTTP %i 保留错误码 %s 与请求标识', async (status, code) => {
    const error = { code, message: '请求失败', requestId: 'synthetic-request-id', issues: [] }
    fetchMock.mockResolvedValueOnce(Response.json(error, { status }))

    await expect(request('/scopes/101/import-batches/42')).rejects.toMatchObject({
      kind: 'http', status, ...error, batchId: undefined,
    })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it.each([
    [409, issues.staleRevision],
    [422, {
      ...issues.rejectedTemplate,
      issues: [
        ...issues.rejectedTemplate.issues,
        { code: 'INVALID_FIELD', rowNumber: 4, field: 'headcount', message: '招聘人数须为正整数' },
      ],
    }],
  ] as const)('[AC-18] HTTP %i 保留获准的批次 ID 及逐行问题', async (status, error) => {
    fetchMock.mockResolvedValueOnce(Response.json(error, { status }))

    await expect(request('/scopes/101/import-batches', { method: 'POST' }))
      .rejects.toMatchObject({ kind: 'http', status, ...error })
  })

  it('[AC-25] 拒绝响应只暴露契约错误字段', async () => {
    fetchMock.mockResolvedValueOnce(Response.json({
      code: 'FORBIDDEN',
      message: '权限不足',
      requestId: 'synthetic-request-id',
      issues: [],
      items: [{ id: 'restricted' }],
    }, { status: 403 }))

    const failure = await request('/scopes/102/import-batches').catch((error: unknown) => error)

    expect(failure).toMatchObject({ kind: 'http', status: 403, batchId: undefined, issues: [] })
    expect(failure).not.toHaveProperty('items')
  })

  it('[AC-02] 断网显式拒绝且不会重发提交', async () => {
    const cause = new TypeError('Failed to fetch')
    fetchMock.mockRejectedValueOnce(cause)

    await expect(request('/scopes/101/import-batches/42/submit', { method: 'POST' }))
      .rejects.toMatchObject({ kind: 'network', code: 'NETWORK_ERROR', cause })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it.each([
    [200, 'parse', 'INVALID_RESPONSE'],
    [401, 'http', 'HTTP_ERROR'],
    [503, 'http', 'HTTP_ERROR'],
  ])('[AC-25] 非 JSON HTTP %i 显式失败并保留状态及响应头请求标识', async (status, kind, code) => {
    fetchMock.mockResolvedValueOnce(new Response('<html>Unavailable</html>', {
      status,
      headers: { 'Content-Type': 'text/html', 'X-Request-Id': 'header-request-id' },
    }))

    await expect(request('/session')).rejects.toMatchObject({
      kind, code, status, requestId: 'header-request-id', cause: expect.any(SyntaxError),
    })
  })

  it('[AC-18] 非契约 JSON 错误体显式失败且不会传递无效的批次或行问题', async () => {
    fetchMock.mockResolvedValueOnce(Response.json({
      ...issues.rejectedTemplate, issues: [{ rowNumber: '4' }],
    }, { status: 422, headers: { 'X-Request-Id': 'header-request-id' } }))

    await expect(request('/scopes/101/import-batches')).rejects.toMatchObject({
      kind: 'http', code: 'HTTP_ERROR', status: 422, requestId: 'header-request-id',
      batchId: undefined, issues: [], cause: expect.any(Error),
    })
  })
})
