import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, disposePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import batch from '../../../tests/fixtures/contracts/batch.json'
import issue from '../../../tests/fixtures/contracts/issue.json'
import fixture from '../../../tests/fixtures/contracts/session.json'
import { mockFetch } from '../../tests/mocks/http'
import App from '../App.vue'
import { createAppRouter } from '../router'
import { useSessionStore } from '../stores/session'

const scopeId = batch.ready.scopeId
const listPath = `/scopes/${scopeId}/imports`
const apiPath = `/api/scopes/${scopeId}/import-batches`
const empty = { items: [], page: 1, size: 20, total: 0 }
const unavailable = { ...issue.staleRevision, code: 'SERVICE_UNAVAILABLE', message: '服务暂不可用' }
const forbidden = { ...unavailable, code: 'FORBIDDEN', message: 'Forbidden' }
const rejection = {
  ...issue.rejectedTemplate,
  issues: [{ code: 'INVALID_FIELD', rowNumber: 17, field: 'headcount', message: '招聘人数须为正整数' }],
}

// Verifies: [REQ-02] [AC-02] [AC-18] [AC-25] [INV-01]
describe('批次列表与上传', () => {
  let pinia: ReturnType<typeof createPinia>
  let router: ReturnType<typeof createAppRouter>
  let fetchMock: ReturnType<typeof mockFetch>
  let view: VueWrapper | undefined

  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] })
    vi.setSystemTime(Date.parse(fixture.loginResponse.expiresAt) - 60_000)
    pinia = createPinia()
    router = createAppRouter(pinia, createMemoryHistory())
    fetchMock = mockFetch()
    const loginResponse = {
      ...fixture.loginResponse,
      session: {
        ...fixture.loginResponse.session,
        scopes: [...fixture.loginResponse.session.scopes, { id: '102', label: '合成授权范围乙' }],
      },
    }
    fetchMock.mockResolvedValueOnce(Response.json(loginResponse))
    await useSessionStore(pinia).login(fixture.loginRequest)
    fetchMock.mockClear()
  })

  afterEach(() => {
    view?.unmount()
    view = undefined
    disposePinia(pinia)
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  async function open(path = listPath) {
    await router.push(path)
    view = mount(App, { global: { plugins: [pinia, router] } })
    await flushPromises()
    return view
  }

  function pendingResponse() {
    let complete!: (response: Response) => void
    fetchMock.mockReturnValueOnce(new Promise((resolve) => { complete = resolve }))
    return complete
  }

  async function chooseFile(page: VueWrapper, file: File) {
    const input = page.find('input[type="file"][name="file"]')
    expect(input.exists()).toBe(true)
    Object.defineProperty(input.element, 'files', { configurable: true, value: [file] })
    await input.trigger('change')
  }

  async function click(page: VueWrapper, label: string) {
    const button = page.findAll('button').find((candidate) => candidate.text() === label)
    expect(button).toBeDefined()
    await button?.trigger('click')
    await flushPromises()
  }

  async function submitUpload(page: VueWrapper) {
    const form = page.get('form')
    expect(form.get('button[type="submit"]').attributes('disabled')).toBeUndefined()
    await form.trigger('submit')
    await flushPromises()
    await vi.dynamicImportSettled()
    await flushPromises()
  }

  it('[AC-02] 列表加载结束前只显示加载状态，成功空页显示空态', async () => {
    const complete = pendingResponse()
    const page = await open()
    try {
      expect(page.text()).toContain('正在加载批次')
      expect(page.text()).not.toContain('暂无导入批次')
      expect(page.find('[role="alert"]').exists()).toBe(false)
    } finally {
      complete(Response.json(empty))
    }
    await flushPromises()

    expect(page.text()).toContain('暂无导入批次')
    expect(page.text()).not.toContain('正在加载批次')
    expect(fetchMock.mock.lastCall?.[0]).toBe(`${apiPath}?page=1&size=20`)
  })

  it('[AC-02] 列表 503 保留请求标识，重试同一页后展示批次', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(unavailable, { status: 503 }))
    const page = await open(`${listPath}?page=2`)
    const failure = page.find('[role="alert"]')
    expect(failure.exists()).toBe(true)
    expect(failure.text()).toContain('加载批次列表失败')
    expect(failure.text()).toContain(unavailable.requestId)
    expect(page.text()).not.toContain('暂无导入批次')

    fetchMock.mockResolvedValueOnce(Response.json({ items: [batch.ready], page: 2, size: 20, total: 21 }))
    await click(page, '重试')

    expect(page.find('[role="alert"]').exists()).toBe(false)
    expect(page.text()).toContain('可提交')
    expect(page.find(`a[href="${listPath}/${batch.ready.id}"]`).exists()).toBe(true)
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual(Array(2).fill(`${apiPath}?page=2&size=20`))
  })

  it('[AC-02] 分页以服务端总数为边界并保留页码', async () => {
    fetchMock.mockResolvedValueOnce(Response.json({ items: [batch.ready], page: 1, size: 20, total: 21 }))
    const page = await open()
    expect(page.text()).toContain('第 1 / 2 页')

    const latest = { ...batch.committed, id: '43' }
    fetchMock.mockResolvedValueOnce(Response.json({ items: [latest], page: 2, size: 20, total: 21 }))
    await click(page, '下一页')

    expect(router.currentRoute.value.query.page).toBe('2')
    expect(page.text()).toContain('第 2 / 2 页')
    expect(page.text()).toContain('已生效')
    expect(page.find(`a[href="${listPath}/${latest.id}"]`).exists()).toBe(true)
    expect(page.find(`a[href="${listPath}/${batch.ready.id}"]`).exists()).toBe(false)
    expect(page.findAll('button').find((button) => button.text() === '下一页')?.attributes('disabled')).toBeDefined()

    fetchMock.mockResolvedValueOnce(Response.json({ items: [batch.ready], page: 1, size: 20, total: 21 }))
    await click(page, '上一页')
    expect(page.text()).toContain('第 1 / 2 页')
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([
      `${apiPath}?page=1&size=20`, `${apiPath}?page=2&size=20`, `${apiPath}?page=1&size=20`,
    ])
  })

  it('[AC-25] 列表请求被拒绝时显示权限不足且不展示空态或批次', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(forbidden, { status: 403 }))
    const page = await open()

    const failure = page.find('[role="alert"]')
    expect(failure.exists()).toBe(true)
    expect(failure.text()).toContain('权限不足，无法查看批次列表')
    expect(page.text()).not.toContain('暂无导入批次')
    expect(page.find('tbody tr').exists()).toBe(false)
  })

  it.each([
    ['valid.xlsx', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'],
    ['valid.csv', 'text/csv'],
  ])('[AC-02] 上传 %s 时只发送一次，并打开服务端返回的批次 ID', async (name, type) => {
    fetchMock.mockResolvedValueOnce(Response.json(empty))
    const page = await open()
    const file = new File(['synthetic'], name, { type })
    await chooseFile(page, file)
    const complete = pendingResponse()
    const preview = { ...batch.ready, id: '9007199254740993' }
    fetchMock.mockResolvedValueOnce(Response.json(preview))
    fetchMock.mockResolvedValueOnce(Response.json(empty))
    try {
      await submitUpload(page)
      expect(page.text()).toContain('正在上传')
      expect(page.get('input[type="file"]').attributes('disabled')).toBeDefined()
      await page.get('form').trigger('submit')
      expect(fetchMock).toHaveBeenCalledTimes(2)
    } finally {
      complete(Response.json(preview, { status: 201 }))
    }
    await flushPromises()
    await vi.dynamicImportSettled()
    await flushPromises()

    expect(router.currentRoute.value.path).toBe(`${listPath}/${preview.id}`)
    const writes = fetchMock.mock.calls.filter(([, request]) => request?.method === 'POST')
    expect(writes).toHaveLength(1)
    const [url, request] = writes[0]
    expect(url).toBe(apiPath)
    expect(request?.method).toBe('POST')
    expect((request?.body as FormData).get('file')).toBe(file)
  })

  it('[AC-18] 422 的获准批次 ID 跳转到退回回执并展示行问题', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(empty))
    const page = await open()
    await chooseFile(page, new File(['invalid'], 'rows.csv'))
    fetchMock.mockResolvedValueOnce(Response.json(rejection, { status: 422 }))
    fetchMock.mockResolvedValueOnce(Response.json({
      ...batch.ready, status: 'REJECTED', counts: { ...batch.ready.counts, insert: 0, errorRows: 1 },
    }))
    fetchMock.mockResolvedValueOnce(Response.json({
      ...empty, total: 1, items: [{
        rowNumber: 17, action: null, publicationId: null, fields: {}, sources: [], changes: [], warnings: [],
        issues: rejection.issues,
      }],
    }))

    await submitUpload(page)

    expect(router.currentRoute.value.path).toBe(`${listPath}/${rejection.batchId}`)
    expect(page.text()).toContain('整批退回')
    expect(page.text()).toContain('第 17 行')
    expect(page.text()).toContain('招聘人数须为正整数')
    expect(page.text()).toContain(rejection.requestId)
  })

  it('[AC-18] 422 缺少可查询批次时留在列表并展示行问题', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(empty))
    const page = await open()
    await chooseFile(page, new File(['invalid'], 'rows.csv'))
    fetchMock.mockResolvedValueOnce(Response.json({ ...rejection, batchId: undefined }, { status: 422 }))
    fetchMock.mockResolvedValueOnce(Response.json(empty))

    await submitUpload(page)

    expect(router.currentRoute.value.path).toBe(listPath)
    expect(page.get('[role="alert"]').text()).toContain('第 17 行')
    expect(page.get('[role="alert"]').text()).toContain('招聘人数须为正整数')
    expect(page.text()).toContain('暂无导入批次')
  })

  it('[AC-25] 上传 403 时留在当前授权范围并提示权限不足', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(empty))
    const page = await open()
    await chooseFile(page, new File(['synthetic'], 'valid.csv'))
    fetchMock.mockResolvedValueOnce(Response.json(forbidden, { status: 403 }))

    await submitUpload(page)

    expect(router.currentRoute.value.path).toBe(listPath)
    expect(page.get('[role="alert"]').text()).toContain('权限不足，无法上传文件')
    expect(page.text()).toContain('暂无导入批次')
  })

  it('[AC-25][INV-01] 切换授权范围后忽略旧范围迟到的 422', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(empty))
    const page = await open()
    await chooseFile(page, new File(['invalid'], 'old-scope.csv'))
    const complete = pendingResponse()
    try {
      await submitUpload(page)
      fetchMock.mockResolvedValueOnce(Response.json(empty))
      await router.push('/scopes/102/imports')
      await flushPromises()
    } finally {
      complete(Response.json(rejection, { status: 422 }))
    }
    await flushPromises()

    expect(router.currentRoute.value.path).toBe('/scopes/102/imports')
    expect(page.find('[role="alert"]').exists()).toBe(false)
    expect(page.text()).toContain('暂无导入批次')
    expect(page.findAll('button').find((button) => button.text() === '上传并预览')?.attributes('disabled')).toBeDefined()
    expect(fetchMock.mock.lastCall?.[0]).toBe('/api/scopes/102/import-batches?page=1&size=20')
  })
})
