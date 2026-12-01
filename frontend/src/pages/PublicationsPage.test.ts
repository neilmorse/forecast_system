import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, disposePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import publication from '../../../tests/fixtures/contracts/publication.json'
import fixture from '../../../tests/fixtures/contracts/session.json'
import { mockFetch } from '../../tests/mocks/http'
import App from '../App.vue'
import type { PublicationView } from '../api/types/publications'
import { createAppRouter } from '../router'
import { useSessionStore } from '../stores/session'

const scopeId = fixture.loginResponse.session.scopes[0].id
const path = `/scopes/${scopeId}/recruitment-publications`
const apiPath = `/api${path}`
const listUrl = (page: number) => `${apiPath}?page=${page}&size=20`
const pageResult = (items: PublicationView[] = [publication.detail], page = 1, total = items.length) =>
  Response.json({ items, page, size: 20, total })
const failed = (status: number, code: string, message: string) =>
  Response.json({ code, message, requestId: `request-${status}`, issues: [] }, { status })

// Verifies: [REQ-01] [REQ-02] [AC-02] [AC-24] [AC-25] [INV-01]
describe('授权范围内的招聘发布', () => {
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
    fetchMock.mockResolvedValueOnce(Response.json(fixture.loginResponse))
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

  async function open(target = path) {
    await router.push(target)
    view = mount(App, { global: { plugins: [pinia, router] } })
    await flushPromises()
    return view
  }

  async function click(page: VueWrapper, label: string) {
    const button = page.findAll('button').find((candidate) => candidate.text() === label)
    expect(button, label).toBeDefined()
    await button?.trigger('click')
    await flushPromises()
  }

  function pendingResponse() {
    let complete!: (response: Response) => void
    fetchMock.mockReturnValueOnce(new Promise((resolve) => { complete = resolve }))
    return complete
  }

  it('[AC-02] 按授权范围分页查询已导入招聘发布', async () => {
    fetchMock.mockResolvedValueOnce(pageResult([publication.detail], 1, 21))
    fetchMock.mockResolvedValueOnce(pageResult([{ ...publication.detail, id: '43', fields: { jobTitle: '第二页岗位' } }], 2, 21))
    const page = await open()

    expect(page.text()).toContain('第 1 / 2 页')
    expect(new Headers(fetchMock.mock.calls[0]?.[1]?.headers).get('Authorization'))
      .toBe(`Bearer ${fixture.loginResponse.accessToken}`)
    await click(page, '下一页')

    expect(router.currentRoute.value.query.page).toBe('2')
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([listUrl(1), listUrl(2)])
    expect(page.text()).toContain('第二页岗位')
    expect(page.text()).not.toContain('数据分析助理')
    expect(page.findAll('button').find((button) => button.text() === '下一页')?.attributes('disabled')).toBeDefined()
  })

  it.each([
    ['已知人数与日期保留精确值', publication.detail, '900719925474099312345', '2026-11-25'],
    ['空白人数及日期显示为未知', publication.unknown, '未知', '未知'],
  ] as const)('[AC-02] 选中招聘发布核对来源渠道、取得时间和出处，%s', async (_, record, headcount, publishedOn) => {
    fetchMock.mockResolvedValueOnce(pageResult([{ ...publication.detail, id: record.id, sources: [] }]))
    fetchMock.mockResolvedValueOnce(Response.json(record))
    const page = await open()
    expect(page.text()).not.toContain('获准出处')
    await click(page, '查看详情')

    expect(fetchMock.mock.lastCall?.[0]).toBe(`${apiPath}/${record.id}`)
    const detail = page.get('[aria-labelledby="publication-detail-heading"]')
    expect(detail.text()).toContain(`招聘人数${headcount}`)
    expect(detail.text()).toContain(`原始发布日期${publishedOn}`)
    expect(detail.text()).toContain('来源渠道合成招聘公告甲')
    expect(detail.get('time').attributes('datetime')).toBe('2026-11-26T01:30:00Z')
    expect(detail.text()).toContain('出处获准出处')
  })

  it('[AC-24][INV-01] 仅展示获准字段、脱敏片段及出处，省略裁剪字段', async () => {
    fetchMock.mockResolvedValueOnce(pageResult())
    fetchMock.mockResolvedValueOnce(Response.json({
      ...publication.detail,
      fields: { jobTitle: '数据分析助理', descriptionExcerpt: '统计分析', contact: 'analyst@example.test' },
      sources: [{ provenance: '获准出处', contact: 'analyst@example.test' }],
    }))
    const page = await open()
    await click(page, '查看详情')

    const detail = page.get('[aria-labelledby="publication-detail-heading"]')
    expect(detail.text()).toContain('岗位证据片段统计分析')
    expect(detail.text()).toContain('出处获准出处')
    expect(detail.text()).not.toMatch(/analyst@example\.test|招聘人数|原始发布日期|来源渠道/)
  })

  it('[AC-02] 查询完成前显示加载，成功空页显示空态', async () => {
    const complete = pendingResponse()
    const page = await open()
    try {
      expect(page.get('[role="status"]').text()).toContain('正在加载招聘发布')
      expect(page.text()).not.toContain('暂无招聘发布')
    } finally {
      complete(pageResult([]))
    }
    await flushPromises()
    expect(page.get('[role="status"]').text()).toContain('暂无招聘发布')
    expect(page.find('[role="alert"]').exists()).toBe(false)
  })

  it('[AC-02] 查询故障保留请求标识并重试同一页', async () => {
    fetchMock.mockResolvedValueOnce(failed(503, 'SERVICE_UNAVAILABLE', '服务暂不可用'))
    fetchMock.mockResolvedValueOnce(pageResult([publication.detail], 2, 21))
    const page = await open(`${path}?page=2`)

    expect(page.get('[role="alert"]').text()).toContain('请求标识 request-503')
    expect(page.text()).not.toMatch(/暂无招聘发布|未知/)
    await click(page, '重试加载招聘发布')
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([listUrl(2), listUrl(2)])
    expect(page.find('[role="alert"]').exists()).toBe(false)
    expect(page.text()).toContain('数据分析助理')
  })

  it('[AC-25] 权限不足时列表显示拒绝反馈，隐藏受限招聘发布', async () => {
    fetchMock.mockResolvedValueOnce(failed(403, 'FORBIDDEN', '受限招聘发布'))
    const page = await open()

    expect(page.get('[role="alert"]').text()).toContain('权限不足')
    expect(page.text()).not.toMatch(/受限招聘发布|暂无招聘发布|重试加载招聘发布/)
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([listUrl(1)])
  })

  it.each([
    [403, 'FORBIDDEN', '权限不足'],
    [404, 'NOT_FOUND', '招聘发布不存在或不可查看'],
  ] as const)('[AC-25] 详情 %i 时显示%s对应反馈并隐藏获准校验失败的记录', async (status, code, message) => {
    fetchMock.mockResolvedValueOnce(pageResult())
    fetchMock.mockResolvedValueOnce(failed(status, code, '受限出处'))
    const page = await open()
    await click(page, '查看详情')

    expect(page.get('[role="alert"]').text()).toContain(message)
    expect(page.text()).not.toMatch(/受限出处|数据分析助理|重试加载详情/)
  })

  it('[AC-02] 详情请求失败可重试同一招聘发布', async () => {
    fetchMock.mockResolvedValueOnce(pageResult())
    fetchMock.mockRejectedValueOnce(new TypeError('offline'))
    fetchMock.mockResolvedValueOnce(Response.json(publication.detail))
    const page = await open()
    await click(page, '查看详情')

    expect(page.get('[role="alert"]').text()).toContain('无法连接到服务')
    expect(page.text()).not.toContain('获准出处')
    await click(page, '重试加载详情')
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([listUrl(1), `${apiPath}/42`, `${apiPath}/42`])
    expect(page.text()).toContain('获准出处')
  })

  it('[AC-25][INV-01] 翻页后忽略旧详情回执', async () => {
    fetchMock.mockResolvedValueOnce(pageResult([publication.detail], 1, 21))
    const complete = pendingResponse()
    fetchMock.mockResolvedValueOnce(pageResult([{ ...publication.detail, id: '43', fields: { jobTitle: '第二页岗位' } }], 2, 21))
    const page = await open()
    try {
      await click(page, '查看详情')
      expect(page.get('[role="status"]').text()).toContain('正在加载招聘发布详情')
      await click(page, '下一页')
    } finally {
      complete(Response.json(publication.detail))
    }
    await flushPromises()

    expect(page.text()).toContain('第二页岗位')
    expect(page.text()).not.toContain('获准出处')
  })
})
