import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import fixture from '../../../tests/fixtures/contracts/publication.json'
import { mockFetch } from '../../tests/mocks/http'
import { getPublication, listPublications } from './publications'

const scopeId = '101'
const accessToken = 'synthetic-session-token'
const collection = `/api/scopes/${scopeId}/recruitment-publications`
const pagination = { page: 2, size: 10 }

// Verifies: [REQ-02] [AC-02] [AC-24] [INV-01]
describe('招聘发布 Service', () => {
  let fetchMock: ReturnType<typeof mockFetch>

  beforeEach(() => {
    fetchMock = mockFetch()
  })

  afterEach(() => vi.unstubAllGlobals())

  function expectRequest(path: string) {
    const call = fetchMock.mock.calls[0]
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(call?.[0]).toBe(path)
    expect(call?.[1]?.method).toBe('GET')
    expect(new Headers(call?.[1]?.headers).get('Authorization')).toBe(`Bearer ${accessToken}`)
  }

  it('[AC-02][AC-24] 按授权范围分页，保留顺序、获准出处、精确人数及 null', async () => {
    const page = { items: [fixture.unknown, fixture.detail], ...pagination, total: 12 }
    fetchMock.mockResolvedValueOnce(Response.json(page))

    await expect(listPublications(scopeId, pagination, accessToken)).resolves.toEqual(page)

    expectRequest(`${collection}?page=2&size=10`)
  })

  it('[AC-02][AC-24] 查询详情保留原始发布日期、取得时间偏移及完整十进制人数', async () => {
    const detail = {
      ...fixture.detail,
      sources: [{ ...fixture.detail.sources[0], obtainedAt: '2026-11-26T09:30:00+08:00' }],
    }
    fetchMock.mockResolvedValueOnce(Response.json(detail))

    await expect(getPublication(scopeId, detail.id, accessToken)).resolves.toEqual(detail)

    expectRequest(`${collection}/${detail.id}`)
  })

  it('[AC-24] 页面模型只呈现契约字段，已裁剪的出处保持省略', async () => {
    const source = { sourceChannel: fixture.detail.sources[0].sourceChannel }
    const response = {
      ...fixture.detail,
      internalSourceId: '998',
      fields: { ...fixture.detail.fields, contact: 'analyst@example.test' },
      sources: [{ ...source, internalSourceId: '998' }],
    }
    fetchMock.mockResolvedValueOnce(Response.json(response))

    await expect(getPublication(scopeId, response.id, accessToken)).resolves.toEqual({
      id: fixture.detail.id, fields: fixture.detail.fields, sources: [source],
    })
  })

  it.each([
    [404, 'NOT_FOUND'],
    [503, 'SERVICE_UNAVAILABLE'],
  ])('[AC-02][AC-24] HTTP %i 保留 %s 和请求标识', async (status, code) => {
    const error = { code, message: '请求失败', requestId: 'synthetic-request-id', issues: [] }
    fetchMock.mockResolvedValueOnce(Response.json(error, { status }))

    await expect(getPublication(scopeId, fixture.detail.id, accessToken))
      .rejects.toMatchObject({ status, ...error })
  })

  it.each([
    ['错误的数值人数', { ...fixture.detail.fields, headcount: Number(fixture.detail.fields.headcount) }],
    ['缺少发布字段对象', null],
  ])('[AC-02] 详情返回%s时显式拒绝', async (_, fields) => {
    fetchMock.mockResolvedValueOnce(Response.json({ ...fixture.detail, fields }))

    await expect(getPublication(scopeId, fixture.detail.id, accessToken))
      .rejects.toMatchObject({ kind: 'parse', code: 'INVALID_RESPONSE' })
  })

  it('[AC-02] 分页结构无效时显式拒绝', async () => {
    fetchMock.mockResolvedValueOnce(Response.json({ items: null, ...pagination, total: 0 }))

    await expect(listPublications(scopeId, pagination, accessToken))
      .rejects.toMatchObject({ kind: 'parse', code: 'INVALID_RESPONSE' })
  })
})
