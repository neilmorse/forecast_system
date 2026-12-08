import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, disposePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import batch from '../../../tests/fixtures/contracts/batch.json'
import fixture from '../../../tests/fixtures/contracts/session.json'
import { mockFetch } from '../../tests/mocks/http'
import App from '../App.vue'
import { createAppRouter } from '../router'
import { useSessionStore } from '../stores/session'

const { loginRequest, loginResponse } = fixture
const scopeA = loginResponse.session.scopes[0]
const scopeB = { id: '102', label: '合成授权范围乙' }
const originalBatch = `/scopes/${scopeA.id}/imports/42?page=2#rows`
const expiry = Date.parse(loginResponse.expiresAt)

// Verifies: [REQ-01] [AC-25] [INV-01]
describe('登录页与会话导航', () => {
  let pinia: ReturnType<typeof createPinia>
  let router: ReturnType<typeof createAppRouter>
  let session: ReturnType<typeof useSessionStore>
  let fetchMock: ReturnType<typeof mockFetch>
  let view: VueWrapper | undefined

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] })
    vi.setSystemTime(expiry - 60_000)
    pinia = createPinia()
    router = createAppRouter(pinia, createMemoryHistory())
    session = useSessionStore(pinia)
    fetchMock = mockFetch()
  })

  afterEach(() => {
    view?.unmount()
    view = undefined
    disposePinia(pinia)
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  async function open(path: Parameters<typeof router.push>[0]) {
    await router.push(path)
    view = mount(App, { global: { plugins: [pinia, router] } })
    return view
  }

  async function submitCredentials(page: VueWrapper) {
    expect(page.find('input[name="username"]').exists()).toBe(true)
    await page.get('input[name="username"]').setValue(loginRequest.username)
    await page.get('input[name="password"]').setValue(loginRequest.password)
    await page.get('form').trigger('submit')
    await flushPromises()
  }

  async function chooseScope(page: VueWrapper, scopeId: string) {
    expect(page.find('select[name="scopeId"]').exists()).toBe(true)
    fetchMock.mockImplementation(async () => Response.json({ items: [], page: 1, size: 5, total: 0 }))
    await page.get('select[name="scopeId"]').setValue(scopeId)
    await page.get('form').trigger('submit')
    await vi.dynamicImportSettled()
    await flushPromises()
  }

  function respondToLogin(scopes = [scopeA, scopeB], expiresAt = loginResponse.expiresAt) {
    fetchMock.mockResolvedValueOnce(Response.json({
      ...loginResponse, expiresAt, session: { ...loginResponse.session, scopes },
    }))
  }

  function respondToBatch() {
    fetchMock.mockResolvedValueOnce(Response.json(batch.ready))
    fetchMock.mockResolvedValueOnce(Response.json({ items: [], page: 2, size: 20, total: 0 }))
  }

  it('[AC-33] 正式登录展示产业人才智库品牌并由用户输入凭据', async () => {
    const page = await open('/login')
    expect(page.find('img[alt="产业人才智库"]').exists()).toBe(true)
    expect(page.get('#session-heading').text()).toBe('欢迎登录')
    expect(page.find('.site-header').exists()).toBe(false)
    expect(page.find('a[href^="/prototype"]').exists()).toBe(false)
    expect(router.hasRoute('talent-workspace')).toBe(false)
    expect(page.findAll('.login-stats > div')).toHaveLength(3)
    expect(page.get<HTMLInputElement>('#username').element.value).toBe('')
    expect(page.get<HTMLInputElement>('#password').element.value).toBe('')
  })

  it('[AC-33] 无数据分析员角色的会话不请求导入概况', async () => {
    const page = await open('/login')
    fetchMock.mockResolvedValueOnce(Response.json({
      ...loginResponse, session: { ...loginResponse.session, roles: ['TEACHER'], scopes: [scopeA] },
    }))
    fetchMock.mockResolvedValueOnce(Response.json({ publicationCount: 0, knownHeadcount: '0', missingHeadcountCount: 0, skills: {}, trend: {}, items: [] }))
    await submitCredentials(page)
    await vi.dynamicImportSettled()
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual(['/api/session', `/api/scopes/${scopeA.id}/teaching-analysis?page=1&size=20`])
    expect(page.find('a[href$="/imports"]').exists()).toBe(false)
    await router.push(originalBatch)
    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual(['/api/session', `/api/scopes/${scopeA.id}/teaching-analysis?page=1&size=20`])
  })

  it('[AC-25] [AC-32] 多范围选定后进入产业数据看板', async () => {
    const page = await open('/')
    expect(router.currentRoute.value.path).toBe('/login')
    respondToLogin()

    await submitCredentials(page)
    expect(fetchMock.mock.calls[0]?.[0]).toBe('/api/session')
    expect(fetchMock.mock.calls[0]?.[1]?.body).toBe(JSON.stringify(loginRequest))
    expect(page.find('input[name="password"]').exists()).toBe(false)
    expect(page.findAll('select option').map((option) => option.attributes('value'))).toEqual(['', scopeA.id, scopeB.id])

    await chooseScope(page, scopeB.id)
    expect(session.selectedScopeId).toBe(scopeB.id)
    expect(router.currentRoute.value.path).toBe(`/scopes/${scopeB.id}/dashboard`)
    expect(page.text()).toContain(scopeB.label)
    const switcher = page.get('.topbar a[href="/login"]')
    expect(switcher.text()).toBe('切换授权范围')
    await switcher.trigger('click')
    await flushPromises()
    expect(page.findAll('select option').map(option => option.attributes('value'))).toEqual(['', scopeA.id, scopeB.id])
  })

  it('[AC-32] 单范围直接进入产业数据看板，展示授权业务总数与暂未开放的模块', async () => {
    const page = await open('/login')
    respondToLogin([scopeA])
    fetchMock.mockResolvedValueOnce(Response.json({ publicationCount: 0, knownHeadcount: '0', missingHeadcountCount: 0, skills: {}, trend: {}, items: [] }))
    fetchMock.mockResolvedValueOnce(Response.json({ items: [], page: 1, size: 5, total: 14 }))
    fetchMock.mockResolvedValueOnce(Response.json({ items: [], page: 1, size: 5, total: 37 }))
    await submitCredentials(page)
    await vi.dynamicImportSettled()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/scopes/${scopeA.id}/dashboard`)
    expect(page.get('.topbar').text()).not.toContain('切换授权范围')
    expect(page.findAll('.kpis .kpi')).toHaveLength(4)
    expect(page.get('.kpis').text()).toContain('数据覆盖企业')
    expect(page.get('main').text()).toContain('人数缺失发布')
    expect(page.get('.dash-major').text()).toContain('暂无带发布日期的发布')
    expect(page.get('main').text()).toContain('14')
    expect(page.get('main').text()).toContain('37')
    expect(page.get('nav').text()).toContain('暂未开放')
  })

  it.each([
    [401, 'UNAUTHORIZED', '用户名或密码错误'],
    [503, 'SERVICE_UNAVAILABLE', '服务暂不可用'],
  ])('[AC-25] 登录返回 HTTP %i 时保留登录表单并显示失败原因', async (status, code, message) => {
    const page = await open('/login')
    fetchMock.mockResolvedValueOnce(Response.json({
      code, message: '服务暂不可用', requestId: 'synthetic-request-id', issues: [],
    }, { status }))

    await submitCredentials(page)

    expect(router.currentRoute.value.path).toBe('/login')
    expect(page.get('[role="alert"]').text()).toContain(message)
    expect(session.isAuthenticated).toBe(false)
    expect(session.selectedScopeId).toBeUndefined()
  })

  it.each([
    ['/scopes/101/imports'],
    [originalBatch],
    ['/scopes/101/recruitment-publications'],
  ])('[AC-25] 未登录访问 %s 时仅保留站内返回路径', async (target) => {
    const page = await open(target)

    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.redirect).toBe(target)
    expect(page.find('input[name="username"]').exists()).toBe(true)
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it.each([204, 503])('[AC-25][AC-32] 工作区主动退出（HTTP %i）后可以换账号', async status => {
    respondToLogin([scopeA])
    await session.login(loginRequest)
    respondToBatch()
    const page = await open(originalBatch)
    await flushPromises()

    fetchMock.mockResolvedValueOnce(status === 204 ? new Response(null, { status }) : Response.json({
      code:'SERVICE_UNAVAILABLE', message:'服务暂不可用', requestId:'logout-test', issues:[],
    }, { status }))
    const logout = page.get('.topbar').findAll('button').find(button => button.text() === '退出登录')
    expect(logout).toBeDefined()
    await logout!.trigger('click')
    await vi.dynamicImportSettled()
    await flushPromises()

    expect(fetchMock.mock.lastCall?.[1]?.method).toBe('DELETE')
    expect(session.isAuthenticated).toBe(false)
    expect(session.selectedScopeId).toBeUndefined()
    expect(page.find('.topbar').exists()).toBe(false)
    expect(page.get('input[name="password"]').element).toBeTruthy()
    expect(router.currentRoute.value.query.redirect).toBeUndefined()
    expect(page.text()).not.toContain('会话已过期')
    if (status === 503) expect(page.text()).toContain('未能确认服务端已撤销会话')
    else expect(router.currentRoute.value.fullPath).toBe('/login')
  })

  it('[AC-25] JWT 到期后提示重新登录并返回原批次、查询参数和锚点', async () => {
    respondToLogin()
    await session.login(loginRequest)
    respondToBatch()
    const page = await open(originalBatch)
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(originalBatch)
    expect(session.selectedScopeId).toBe(scopeA.id)

    await vi.advanceTimersByTimeAsync(60_000)
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.redirect).toBe(originalBatch)
    expect(page.get('[role="status"]').text()).toContain('会话已过期或失效')
    expect(session.accessToken).toBeUndefined()
    expect(session.selectedScopeId).toBeUndefined()

    respondToLogin([scopeA, scopeB], new Date(expiry + 60_000).toISOString())
    respondToBatch()
    await submitCredentials(page)
    expect(router.currentRoute.value.fullPath).toBe(originalBatch)
    expect(session.selectedScopeId).toBe(scopeA.id)
  })

  it('[AC-25] 请求返回 401 使会话失效时返回登录并保留当前批次', async () => {
    respondToLogin()
    await session.login(loginRequest)
    respondToBatch()
    const page = await open(originalBatch)
    await flushPromises()
    fetchMock.mockResolvedValueOnce(Response.json({
      code: 'UNAUTHORIZED', message: '身份已失效', requestId: 'synthetic-request-id', issues: [],
    }, { status: 401 }))

    await expect(session.refreshSession()).rejects.toMatchObject({ status: 401 })
    await flushPromises()

    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.redirect).toBe(originalBatch)
    expect(page.get('[role="status"]').text()).toContain('会话已过期或失效')
  })

  it('[AC-25] 重新登录后原批次范围被撤回时留在范围选择', async () => {
    const page = await open(originalBatch)
    expect(router.currentRoute.value.path).toBe('/login')
    respondToLogin([scopeB])

    await submitCredentials(page)
    expect(router.currentRoute.value.path).toBe('/login')
    expect(page.get('[role="status"]').text()).toContain('无权访问该范围')
    expect(page.findAll('select option').map((option) => option.attributes('value'))).toEqual(['', scopeB.id])

    await chooseScope(page, scopeB.id)
    expect(router.currentRoute.value.path).toBe(`/scopes/${scopeB.id}/dashboard`)
    expect(session.selectedScopeId).toBe(scopeB.id)
  })

  it('[AC-25] 已登录用户直接访问无授权的范围时显示拒绝', async () => {
    respondToLogin([scopeA])
    await session.login(loginRequest)
    const page = await open(`/scopes/${scopeB.id}/imports/42`)

    expect(router.currentRoute.value.path).toBe('/login')
    expect(page.get('[role="status"]').text()).toContain('无权访问该范围')
    expect(session.selectedScopeId).toBeUndefined()
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('[AC-25] 无授权范围的账号可以登录并看见无可用范围提示', async () => {
    const page = await open('/login')
    respondToLogin([])

    await submitCredentials(page)
    expect(session.isAuthenticated).toBe(true)
    expect(router.currentRoute.value.path).toBe('/login')
    expect(page.get('[role="status"]').text()).toContain('当前账号没有可用的授权范围')
    expect(page.find('select').exists()).toBe(false)
  })

  it.each([
    ['外站绝对地址', 'https://outside.example/landing'],
    ['协议相对地址', '//outside.example/landing'],
    ['反斜线路径', '/\\outside.example/landing'],
    ['编码分隔符', '/%2f%2foutside.example/landing'],
    ['非导航站内路径', '/api/session'],
    ['登录页循环', '/login'],
    ['多个返回参数', [originalBatch, '//outside.example/landing']],
  ])('[AC-25][INV-01] 拒绝%s，仍可进入选定授权范围', async (_, redirect) => {
    const page = await open({ path: '/login', query: { redirect } })
    respondToLogin([scopeA])

    await submitCredentials(page)
    expect(router.currentRoute.value.path).toBe('/login')
    expect(page.get('[role="status"]').text()).toContain('返回地址无效')

    await chooseScope(page, scopeA.id)
    expect(router.currentRoute.value.path).toBe(`/scopes/${scopeA.id}/dashboard`)
    expect(session.selectedScopeId).toBe(scopeA.id)
  })
})
