import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, disposePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import batch from '../../../tests/fixtures/contracts/batch.json'
import issue from '../../../tests/fixtures/contracts/issue.json'
import publication from '../../../tests/fixtures/contracts/publication.json'
import rows from '../../../tests/fixtures/contracts/rows.json'
import fixture from '../../../tests/fixtures/contracts/session.json'
import { mockFetch } from '../../tests/mocks/http'
import App from '../App.vue'
import { createAppRouter } from '../router'
import { useSessionStore } from '../stores/session'

const scope = `/scopes/${batch.ready.scopeId}`
const prefix = `/prototype/manual-import${scope}`
const api = `/api${scope}/import-batches`
const publications = `/api${scope}/recruitment-publications`
const pageOf = (items: unknown[]) => ({ items, page: 1, size: 20, total: items.length })

describe('人工导入旧链接进入正式工作区', () => {
  let pinia: ReturnType<typeof createPinia>
  let router: ReturnType<typeof createAppRouter>
  let fetchMock: ReturnType<typeof mockFetch>
  let view: VueWrapper | undefined

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] })
    vi.setSystemTime(Date.parse(fixture.loginResponse.expiresAt) - 60_000)
    pinia = createPinia()
    router = createAppRouter(pinia, createMemoryHistory())
    fetchMock = mockFetch()
  })

  afterEach(() => {
    view?.unmount()
    view = undefined
    disposePinia(pinia)
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  async function open(path: string, authenticated = true) {
    if (authenticated) {
      fetchMock.mockResolvedValueOnce(Response.json(fixture.loginResponse))
      await useSessionStore(pinia).login(fixture.loginRequest)
      fetchMock.mockClear()
    }
    await router.push(path)
    view = mount(App, { attachTo: document.body, global: { plugins: [pinia, router] } })
    await settle()
    return view
  }

  async function settle() {
    await flushPromises()
    await vi.dynamicImportSettled()
    await flushPromises()
  }

  function selectFile(input: HTMLInputElement, file: File) {
    Object.defineProperty(input, 'files', { configurable: true, value: [file] })
  }

  it('[AC-25] 未登录访问隔离入口走正式登录，保留受保护返回地址', async () => {
    await open(`${prefix}/imports`, false)

    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.redirect).toBe(`${scope}/imports`)
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it.each(['xlsx', 'csv'])('[AC-02] 上传 %s 原文件，返回服务端可提交批次', async (format) => {
    fetchMock.mockImplementation(async (url, options) => {
      if (url === '/api/session') return Response.json(fixture.loginResponse)
      if (url === `${api}?page=1&size=20`) return Response.json(pageOf([]))
      if (url === api && options?.method === 'POST') return Response.json(batch.ready, { status: 201 })
      if (url === `${api}/${batch.ready.id}`) return Response.json(batch.ready)
      if (url === `${api}/${batch.ready.id}/rows?page=1&size=20`) return Response.json(rows)
      throw new Error(`Unexpected request: ${url}`)
    })
    const page = await open(`${prefix}/imports`)
    const file = new File(['contents'], `sample.${format}`)
    const input = page.get<HTMLInputElement>('input[type="file"]')
    expect(page.get('button[type="submit"]').element).toHaveProperty('disabled', true)
    selectFile(input.element, file)
    await input.trigger('change')
    await page.get('form').trigger('submit')
    await settle()

    const upload = fetchMock.mock.calls.find(([url, options]) => url === api && options?.method === 'POST')
    expect((upload?.[1]?.body as FormData).get('file')).toBe(file)
    expect(router.currentRoute.value.path).toBe(`${scope}/imports/${batch.ready.id}`)
    expect(page.text()).toContain('可提交')
    expect(page.text()).toContain('未知')
  })

  it('[AC-18] 退回结果定位到服务端返回的行与字段，并提供重新上传入口', async () => {
    const rejection = {
      ...issue.rejectedTemplate,
      issues: [{ code: 'INVALID_FIELD', rowNumber: 8, field: 'headcount', message: '招聘人数须为正整数' }],
    }
    const rejected = { ...batch.ready, id: rejection.batchId, status: 'REJECTED' }
    fetchMock.mockImplementation(async (url, options) => {
      if (url === '/api/session') return Response.json(fixture.loginResponse)
      if (url === `${api}?page=1&size=20`) return Response.json(pageOf([]))
      if (url === api && options?.method === 'POST') return Response.json(rejection, { status: 422 })
      if (url === `${api}/${rejected.id}`) return Response.json(rejected)
      if (url === `${api}/${rejected.id}/rows?page=1&size=20`) {
        return Response.json(pageOf([{ ...rows.items[0], rowNumber: 8, warnings: [], issues: rejection.issues }]))
      }
      throw new Error(`Unexpected request: ${url}`)
    })
    const page = await open(`${prefix}/imports`)
    const input = page.get<HTMLInputElement>('input[type="file"]')
    selectFile(input.element, new File(['invalid'], 'invalid.csv'))
    await input.trigger('change')
    await page.get('form').trigger('submit')
    await settle()

    expect(router.currentRoute.value.path).toBe(`${scope}/imports/${rejected.id}`)
    expect(page.text()).toContain('整批退回')
    expect(page.text()).toContain('第 8 行')
    expect(page.text()).toContain('字段 招聘人数')
    expect(page.text()).toContain('重新上传并预览')
  })

  it('[AC-02][AC-25] 旧批次书签保留范围、批次、页码和锚点', async () => {
    const suffix = `/imports/${batch.ready.id}?page=2#rows`
    await open(prefix + suffix, false)
    expect(router.currentRoute.value.query.redirect).toBe(scope + suffix)
  })

  it('[AC-24] 旧发布书签打开正式页的获准出处', async () => {
    fetchMock.mockImplementation(async url => {
      if (url === `${publications}?page=1&size=20`) return Response.json(pageOf([publication.unknown]))
      if (url === `${publications}/${publication.unknown.id}`) return Response.json(publication.unknown)
      throw new Error(`Unexpected request: ${url}`)
    })
    const suffix = `/recruitment-publications?publicationId=${publication.unknown.id}`
    const page = await open(prefix + suffix)
    expect(router.currentRoute.value.fullPath).toBe(scope + suffix)
    expect(page.get('[aria-labelledby="publication-detail-heading"]').text()).toContain('未知')
  })

  it('[AC-02] 旧批次书签在正式批次行提供对应发布的出处链接', async () => {
    fetchMock.mockImplementation(async url => {
      if (url === `${api}/${batch.committed.id}`) return Response.json(batch.committed)
      if (url === `${api}/${batch.committed.id}/rows?page=1&size=20`) {
        return Response.json(pageOf([{ ...rows.items[0], publicationId: publication.unknown.id }]))
      }
      throw new Error(`Unexpected request: ${url}`)
    })
    const page = await open(`${prefix}/imports/${batch.committed.id}`)
    expect(page.get('tbody a').attributes('href')).toBe(`${scope}/recruitment-publications?publicationId=${publication.unknown.id}`)
  })

  it('[AC-02][AC-24] 真实发布详情加载后聚焦标题，收起回到原按钮', async () => {
    fetchMock.mockImplementation(async (url) => {
      if (url === '/api/session') return Response.json(fixture.loginResponse)
      if (url === `${publications}?page=1&size=20`) return Response.json(pageOf([publication.unknown]))
      if (url === `${publications}/${publication.unknown.id}`) return Response.json(publication.unknown)
      throw new Error(`Unexpected request: ${url}`)
    })
    const page = await open(`${prefix}/recruitment-publications`)
    expect(router.currentRoute.value.path).toBe(`${scope}/recruitment-publications`)
    const trigger = page.get('main button[aria-expanded="false"]')
    await trigger.trigger('click')
    await settle()

    const detail = page.get('section[aria-labelledby="publication-detail-heading"]')
    expect(detail.text()).toContain('未知')
    expect(document.activeElement).toBe(detail.get('h2').element)
    await detail.get('button').trigger('click')
    await settle()
    expect(document.activeElement).toBe(trigger.element)
  })
})
