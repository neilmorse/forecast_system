import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, disposePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import batch from '../../../tests/fixtures/contracts/batch.json'
import conflicts from '../../../tests/fixtures/contracts/preview-stale.json'
import rows from '../../../tests/fixtures/contracts/rows.json'
import session from '../../../tests/fixtures/contracts/session.json'
import { mockFetch } from '../../tests/mocks/http'
import App from '../App.vue'
import { createAppRouter } from '../router'
import { useSessionStore } from '../stores/session'

const { id, scopeId } = batch.ready
const listPath = `/scopes/${scopeId}/imports`
const apiList = `/api/scopes/${scopeId}/import-batches`
const apiBatch = `${apiList}/${id}`
const pageQuery = '?page=1&size=20'
const emptyPage = { items: [], page: 1, size: 20, total: 0 }

// Verifies: [REQ-02] [AC-23] [INV-07].
describe('预览过期与批次修订冲突', () => {
  let pinia: ReturnType<typeof createPinia>
  let router: ReturnType<typeof createAppRouter>
  let fetchMock: ReturnType<typeof mockFetch>
  let view: VueWrapper

  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] })
    vi.setSystemTime(Date.parse(session.loginResponse.expiresAt) - 60_000)
    pinia = createPinia()
    router = createAppRouter(pinia, createMemoryHistory())
    fetchMock = mockFetch()
    fetchMock.mockResolvedValueOnce(Response.json(session.loginResponse))
    await useSessionStore(pinia).login(session.loginRequest)
    await router.push(`${listPath}/${id}`)
    fetchMock.mockResolvedValueOnce(Response.json(batch.ready))
    fetchMock.mockResolvedValueOnce(Response.json(rows))
    view = mount(App, { global: { plugins: [pinia, router] } })
    await flushPromises()
    fetchMock.mockClear()
  })

  afterEach(() => {
    view?.unmount()
    disposePinia(pinia)
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  function action(label: string) {
    return view.findAll('button, a').find((element) => element.text() === label)
  }

  async function click(label: string) {
    const element = action(label)
    expect(element, label).toBeDefined()
    await element!.trigger('click')
    await flushPromises()
  }

  function requested() {
    return fetchMock.mock.calls.map(([url, options]) => [options?.method, url])
  }

  it('[AC-23] 预览过期后查看整批退回结果，重新上传进入新批次', async () => {
    const rejected = {
      ...batch.ready,
      status: 'REJECTED',
      completedAt: batch.committed.completedAt,
      counts: { ...batch.ready.counts, insert: 0 },
    }
    fetchMock.mockResolvedValueOnce(Response.json(conflicts.stalePreview, { status: 409 }))
    fetchMock.mockResolvedValueOnce(Response.json(rejected))
    fetchMock.mockResolvedValueOnce(Response.json(emptyPage))

    await click('提交整批')

    expect(view.get('[role="alert"]').text()).toContain(conflicts.stalePreview.message)
    expect(view.get('[role="alert"]').text()).toContain(conflicts.stalePreview.requestId)
    expect(action('重新上传并预览')?.attributes('href')).toBe(listPath)
    expect(action('刷新批次')).toBeUndefined()
    expect(action('提交整批')).toBeUndefined()
    expect(view.text()).toContain('整批退回')
    expect(view.text()).toMatch(/生效新增\s*0/)
    expect(view.text()).not.toContain('合成企业甲')
    expect(requested()).toEqual([
      ['POST', `${apiBatch}/submit`], ['GET', apiBatch], ['GET', `${apiBatch}/rows${pageQuery}`], ['GET', `${apiList}?page=1&size=4`],
    ])

    fetchMock.mockResolvedValueOnce(Response.json(emptyPage))
    await click('重新上传并预览')
    await vi.dynamicImportSettled()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(listPath)
    const form = view.get('form')
    expect(form.get('button[type="submit"]').attributes('disabled')).toBeDefined()
    expect(requested().slice(4)).toEqual([['GET', `${apiList}${pageQuery}`]])

    const next = { ...batch.ready, id: '43' }
    fetchMock.mockResolvedValueOnce(Response.json(next, { status: 201 }))
    fetchMock.mockResolvedValueOnce(Response.json(next))
    fetchMock.mockResolvedValueOnce(Response.json(rows))
    const file = new File(['synthetic'], 'revised.csv')
    const input = form.get('input[type="file"]')
    Object.defineProperty(input.element, 'files', { configurable: true, value: [file] })
    await input.trigger('change')
    await form.trigger('submit')
    await flushPromises()

    expect(router.currentRoute.value.path).toBe(`${listPath}/${next.id}`)
    expect(view.find('[role="alert"]').exists()).toBe(false)
    expect(view.text()).toContain(`批次 ID ${next.id}`)
    expect(requested().slice(5)).toEqual([
      ['POST', apiList], ['GET', `${apiList}/${next.id}`], ['GET', `${apiList}/${next.id}/rows${pageQuery}`], ['GET', `${apiList}?page=1&size=4`],
    ])
    expect((fetchMock.mock.calls[5]?.[1]?.body as FormData).get('file')).toBe(file)
  })

  it('[AC-23] 旧修订号刷新同一批次，重新核对后以当前修订号显式提交', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(conflicts.staleRevision, { status: 409 }))
    await click('提交整批')

    expect(view.get('[role="alert"]').text()).toContain(conflicts.staleRevision.message)
    expect(view.get('[role="alert"]').text()).toContain(conflicts.staleRevision.requestId)
    expect(action('重新上传并预览')).toBeUndefined()
    expect(action('提交整批')).toBeUndefined()
    expect(view.text()).not.toContain('合成企业甲')
    expect(requested()).toEqual([['POST', `${apiBatch}/submit`]])

    const refreshed = { ...batch.ready, revision: '2' }
    const latestRows = {
      ...rows,
      items: [{ ...rows.items[0], fields: { companyName: '刷新后的合成企业' } }],
    }
    fetchMock.mockResolvedValueOnce(Response.json(refreshed))
    fetchMock.mockResolvedValueOnce(Response.json(latestRows))
    await click('刷新批次')

    expect(router.currentRoute.value.path).toBe(`${listPath}/${id}`)
    expect(view.find('[role="alert"]').exists()).toBe(false)
    expect(view.text()).toContain('刷新后的合成企业')
    expect(view.text()).not.toContain('合成企业甲')
    expect(action('提交整批')?.attributes('disabled')).toBeUndefined()
    expect(requested()).toEqual([
      ['POST', `${apiBatch}/submit`], ['GET', apiBatch], ['GET', `${apiBatch}/rows${pageQuery}`], ['GET', `${apiList}?page=1&size=4`],
    ])

    fetchMock.mockResolvedValueOnce(Response.json({ ...batch.committed, revision: refreshed.revision }))
    fetchMock.mockResolvedValueOnce(Response.json(latestRows))
    await click('提交整批')

    expect(fetchMock.mock.calls[4]?.[1]?.body).toBe(JSON.stringify({ revision: refreshed.revision }))
    expect(view.text()).toContain('导入成功')
  })

  it('[AC-23] 其他 409 保留请求标识和错误提示', async () => {
    const failure = { ...conflicts.staleRevision, code: 'CONFLICT', message: '提交发生冲突' }
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 409 }))
    await click('提交整批')

    expect(view.get('[role="alert"]').text()).toContain(failure.message)
    expect(view.get('[role="alert"]').text()).toContain(failure.requestId)
    expect(action('重新上传并预览')).toBeUndefined()
    expect(action('刷新批次')).toBeUndefined()
    expect(action('提交整批')).toBeUndefined()
    expect(requested()).toEqual([['POST', `${apiBatch}/submit`]])
  })
})
