import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import fixture from '../../../tests/fixtures/contracts/session.json'
import { mockFetch } from '../../tests/mocks/http'
import { useSessionStore } from './session'

const { loginRequest, loginResponse } = fixture
const expiresAt = Date.parse(loginResponse.expiresAt)
const firstScope = loginResponse.session.scopes[0]
const secondScope = { id: '102', label: '合成授权范围乙' }

function sessionFailure(status: number, code: string) {
  return Response.json({
    code, message: '请求失败', requestId: 'synthetic-request-id', issues: [],
  }, { status })
}

// Verifies: [REQ-01] [AC-25] [INV-01]
describe('会话 Service 与 Store', () => {
  let fetchMock: ReturnType<typeof mockFetch>
  let store: ReturnType<typeof useSessionStore>

  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(expiresAt - 60_000)
    fetchMock = mockFetch()
    setActivePinia(createPinia())
    store = useSessionStore()
  })

  afterEach(() => {
    vi.clearAllTimers()
    vi.useRealTimers()
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  async function login() {
    fetchMock.mockResolvedValueOnce(Response.json(loginResponse))
    await expect(store.login(loginRequest)).resolves.toBeUndefined()
  }

  function pendingResponse() {
    let respond!: (response: Response) => void
    fetchMock.mockReturnValueOnce(new Promise((resolve) => { respond = resolve }))
    return respond
  }

  it('[AC-25] 登录 DTO 与内存会话一致，整页重载后须重新认证', async () => {
    const storageWrite = vi.spyOn(Storage.prototype, 'setItem')
    const cookies = document.cookie

    await login()
    store.selectScope(firstScope.id)

    expect(store.accessToken).toBe(loginResponse.accessToken)
    expect(store.tokenType).toBe(loginResponse.tokenType)
    expect(store.expiresAt).toBe(loginResponse.expiresAt)
    expect(store.session).toEqual(loginResponse.session)
    expect(store.isAuthenticated).toBe(true)
    expect(store.selectedScopeId).toBe(firstScope.id)
    const call = fetchMock.mock.calls[0]
    expect(call?.[0]).toBe('/api/session')
    expect(call?.[1]).toMatchObject({ method: 'POST', body: JSON.stringify(loginRequest) })
    const headers = new Headers(call?.[1]?.headers)
    expect(headers.get('Content-Type')).toBe('application/json')
    expect(headers.has('Authorization')).toBe(false)
    expect(storageWrite).not.toHaveBeenCalled()
    expect(JSON.stringify(localStorage)).not.toContain(loginResponse.accessToken)
    expect(JSON.stringify(sessionStorage)).not.toContain(loginResponse.accessToken)
    expect(document.cookie).toBe(cookies)

    const reloaded = useSessionStore(createPinia())
    expect(reloaded.isAuthenticated).toBe(false)
    expect(reloaded.accessToken).toBeUndefined()
    expect(reloaded.session).toBeUndefined()
    expect(reloaded.selectedScopeId).toBeUndefined()
  })

  it('[AC-25] 查询当前角色与授权范围，撤权后清理原选择并拒绝未授权范围', async () => {
    await login()
    store.selectScope(firstScope.id)
    const session = { ...loginResponse.session, roles: [], scopes: [secondScope] }
    fetchMock.mockResolvedValueOnce(Response.json(session))

    await store.refreshSession()

    expect(store.session).toEqual(session)
    expect(store.selectedScopeId).toBeUndefined()
    expect(() => store.selectScope(firstScope.id)).toThrow('未获授权的范围')
    expect(store.selectedScopeId).toBeUndefined()
    store.selectScope(secondScope.id)
    expect(store.selectedScopeId).toBe(secondScope.id)
    const call = fetchMock.mock.calls[1]
    expect(call?.[0]).toBe('/api/session')
    expect(call?.[1]?.method).toBe('GET')
    expect(new Headers(call?.[1]?.headers).get('Authorization')).toBe(`Bearer ${loginResponse.accessToken}`)
  })

  it('[AC-25] 凭据被拒绝时显式返回 401 且不建立会话', async () => {
    fetchMock.mockResolvedValueOnce(sessionFailure(401, 'UNAUTHORIZED'))

    await expect(store.login(loginRequest)).rejects.toMatchObject({
      status: 401, code: 'UNAUTHORIZED', requestId: 'synthetic-request-id',
    })
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBeUndefined()
    expect(store.session).toBeUndefined()
  })

  it.each([
    { ...loginResponse, expiresAt: 'invalid-date' },
    { ...loginResponse, session: { ...loginResponse.session, scopes: [{ id: 101 }] } },
  ])('[AC-25] 登录响应违反会话契约时显式失败且不保存令牌', async (response) => {
    fetchMock.mockResolvedValueOnce(Response.json(response))

    await expect(store.login(loginRequest)).rejects.toThrow('LoginResponse')
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBeUndefined()
    expect(store.selectedScopeId).toBeUndefined()
  })

  it('[AC-25] DELETE 204 后清理令牌、会话与范围', async () => {
    await login()
    store.selectScope(firstScope.id)
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }))

    await expect(store.logout()).resolves.toBeUndefined()

    const call = fetchMock.mock.calls[1]
    expect(call?.[0]).toBe('/api/session')
    expect(call?.[1]?.method).toBe('DELETE')
    expect(new Headers(call?.[1]?.headers).get('Authorization')).toBe(`Bearer ${loginResponse.accessToken}`)
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBeUndefined()
    expect(store.session).toBeUndefined()
    expect(store.selectedScopeId).toBeUndefined()
  })

  it('[AC-25] 登出撤销失败时保留 503 错误并清理本地会话', async () => {
    await login()
    store.selectScope(firstScope.id)
    fetchMock.mockResolvedValueOnce(sessionFailure(503, 'SERVICE_UNAVAILABLE'))

    await expect(store.logout()).rejects.toMatchObject({ status: 503, code: 'SERVICE_UNAVAILABLE' })
    expect(store.accessToken).toBeUndefined()
    expect(store.session).toBeUndefined()
    expect(store.selectedScopeId).toBeUndefined()
  })

  it('[AC-25] 登出返回非 204 的成功响应时显式报告契约错误', async () => {
    await login()
    store.selectScope(firstScope.id)
    fetchMock.mockResolvedValueOnce(Response.json({}))

    await expect(store.logout()).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
    expect(store.accessToken).toBeUndefined()
    expect(store.selectedScopeId).toBeUndefined()
  })

  it.each([
    ['JWT 被拒绝', () => sessionFailure(401, 'UNAUTHORIZED')],
    ['401 响应体不可解析', () => new Response('<html>Unauthorized</html>', { status: 401 })],
  ] as const)('[AC-25] %s 时保留 401 并清理令牌与范围', async (_, response) => {
    await login()
    store.selectScope(firstScope.id)
    fetchMock.mockResolvedValueOnce(response())

    await expect(store.refreshSession()).rejects.toMatchObject({ status: 401 })
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBeUndefined()
    expect(store.session).toBeUndefined()
    expect(store.selectedScopeId).toBeUndefined()
  })

  it('[AC-25] 授权查询不可用时保留 503，当前会话与范围仍可用于重试', async () => {
    await login()
    store.selectScope(firstScope.id)
    fetchMock.mockResolvedValueOnce(sessionFailure(503, 'SERVICE_UNAVAILABLE'))

    await expect(store.refreshSession()).rejects.toMatchObject({ status: 503, code: 'SERVICE_UNAVAILABLE' })
    expect(store.isAuthenticated).toBe(true)
    expect(store.selectedScopeId).toBe(firstScope.id)
  })

  it('[AC-25] JWT 在到期时清理，且需要重新认证才能查询范围', async () => {
    await login()
    store.selectScope(firstScope.id)

    vi.advanceTimersByTime(59_999)
    expect(store.isAuthenticated).toBe(true)
    vi.advanceTimersByTime(1)
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBeUndefined()
    expect(store.session).toBeUndefined()
    expect(store.selectedScopeId).toBeUndefined()
    await expect(store.refreshSession()).rejects.toThrow('请重新登录')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('[AC-25] 登录回执中的 JWT 已到期时拒绝建立会话', async () => {
    vi.setSystemTime(expiresAt)
    fetchMock.mockResolvedValueOnce(Response.json(loginResponse))

    await expect(store.login(loginRequest)).rejects.toThrow('请重新登录')
    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBeUndefined()
  })

  it('[AC-25] 先前发出的登录请求在登出后不能恢复会话', async () => {
    const respond = pendingResponse()
    const result = store.login(loginRequest).catch((error: unknown) => error)
    await store.logout()
    respond(Response.json(loginResponse))
    expect(await result).toMatchObject({ message: '登录请求已失效' })

    expect(store.isAuthenticated).toBe(false)
    expect(store.accessToken).toBeUndefined()
  })

  it('[AC-25] 旧会话的查询响应在登出后不能恢复授权范围', async () => {
    await login()
    store.selectScope(firstScope.id)
    const respond = pendingResponse()
    const result = store.refreshSession().catch((error: unknown) => error)
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }))

    await store.logout()
    respond(Response.json(loginResponse.session))
    expect(await result).toMatchObject({ message: '会话已变更，请重新查询' })

    expect(store.session).toBeUndefined()
    expect(store.selectedScopeId).toBeUndefined()
  })

  it('[AC-25] 较早的查询后返回时不能恢复已撤销的授权范围', async () => {
    await login()
    store.selectScope(firstScope.id)
    const respond = pendingResponse()
    const earlier = store.refreshSession().catch((error: unknown) => error)
    fetchMock.mockResolvedValueOnce(Response.json({ ...loginResponse.session, scopes: [secondScope] }))

    await store.refreshSession()
    respond(Response.json(loginResponse.session))

    expect(await earlier).toBeInstanceOf(Error)
    expect(store.session?.scopes).toEqual([secondScope])
    expect(store.selectedScopeId).toBeUndefined()
  })

  it('[AC-25] 旧 JWT 的延迟 401 不清理重新登录的会话', async () => {
    await login()
    const respond = pendingResponse()
    const result = store.refreshSession().catch((error: unknown) => error)
    fetchMock.mockResolvedValueOnce(Response.json({ ...loginResponse, accessToken: 'new-session-token' }))

    await store.login(loginRequest)
    store.selectScope(firstScope.id)
    respond(sessionFailure(401, 'UNAUTHORIZED'))
    expect(await result).toMatchObject({ status: 401 })

    expect(store.accessToken).toBe('new-session-token')
    expect(store.selectedScopeId).toBe(firstScope.id)
  })
})
