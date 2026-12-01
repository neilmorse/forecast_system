import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, disposePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import batch from '../../../tests/fixtures/contracts/batch.json'
import issue from '../../../tests/fixtures/contracts/issue.json'
import rows from '../../../tests/fixtures/contracts/rows.json'
import fixture from '../../../tests/fixtures/contracts/session.json'
import baseline from '../../../tests/fixtures/imports/baseline.json'
import { mockFetch } from '../../tests/mocks/http'
import App from '../App.vue'
import { createAppRouter } from '../router'
import { useSessionStore } from '../stores/session'

const { id, scopeId } = batch.ready
const path = `/scopes/${scopeId}/imports/${id}`
const apiPath = `/api/scopes/${scopeId}/import-batches/${id}`
const rowsPath = (page: number) => `${apiPath}/rows?page=${page}&size=20`
const rejected = {
  ...batch.ready,
  status: 'REJECTED',
  counts: { insert: 0, update: 0, skip: 0, warningRows: 0, errorRows: 3 },
}
const problems = baseline.fixtures['invalid-100'].errors
const failure = { ...issue.staleRevision, code: 'SERVICE_UNAVAILABLE', message: '服务暂不可用' }

function rejectedRows(index: number) {
  const { rowNumber, reason } = problems[index]
  return {
    page: Math.ceil((rowNumber - 1) / 20), size: 20, total: 100,
    items: [{
      rowNumber, action: null, publicationId: null, fields: {}, sources: [], changes: [], warnings: [],
      issues: [{
        code: index === 2 ? 'MISSING_PROVENANCE' : 'INVALID_FIELD',
        rowNumber, field: ['companyName', 'headcount', 'originalUrl'][index], message: reason,
      }],
    }],
  }
}

// Verifies: [REQ-02] [AC-02] [AC-18] [INV-01] [INV-07]
describe('批次预览与整批提交', () => {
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

  function respondDetail(summary: unknown = batch.ready, rowPage: unknown = rows) {
    fetchMock.mockResolvedValueOnce(Response.json(summary))
    fetchMock.mockResolvedValueOnce(Response.json(rowPage))
  }

  function findButton(page: VueWrapper, label: string) {
    const button = page.findAll('button').find((candidate) => candidate.text() === label)
    expect(button).toBeDefined()
    return button!
  }

  async function click(page: VueWrapper, label: string) {
    await findButton(page, label).trigger('click')
    await flushPromises()
  }

  function requested() {
    return fetchMock.mock.calls.map(([url, options]) => [options?.method, url])
  }

  it('[AC-02] READY 预览展示授权字段、来源、精确人数和未知值，打开页面只查询', async () => {
    respondDetail(batch.ready, {
      ...rows,
      items: rows.items.map((row) => ({ ...row, fields: { ...row.fields, contact: 'analyst@example.test' } })),
    })
    const page = await open()

    expect(page.text()).toContain('可提交')
    expect(page.text()).toContain('合成企业甲')
    expect(page.text()).toContain('合成招聘公告甲')
    expect(page.text()).toContain('2026-11-26T01:30:00Z')
    expect(page.text()).toContain('获准出处')
    expect(page.text()).toContain('900719925474099312345')
    expect(page.text()).toMatch(/招聘人数\s*未知/)
    expect(page.text()).toMatch(/原始发布日期\s*未知/)
    expect(page.text()).not.toContain('analyst@example.test')
    expect(findButton(page, '提交整批').attributes('disabled')).toBeUndefined()
    expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(1)]])
  })

  it('[AC-02] 行明细分页采用服务端总数，换页只查询行', async () => {
    respondDetail(batch.ready, { ...rows, total: 21 })
    const page = await open()
    expect(page.text()).toContain('第 1 / 2 页')
    expect(findButton(page, '上一页').attributes('disabled')).toBeDefined()

    const last = { ...rows.items[0], rowNumber: 22, fields: { companyName: '第 2 页企业' } }
    fetchMock.mockResolvedValueOnce(Response.json({ ...rows, items: [last], page: 2, total: 21 }))
    await click(page, '下一页')

    expect(router.currentRoute.value.query.page).toBe('2')
    expect(page.text()).toContain('第 2 / 2 页')
    expect(page.text()).toContain('第 2 页企业')
    expect(page.text()).not.toContain('合成企业甲')
    expect(findButton(page, '下一页').attributes('disabled')).toBeDefined()
    expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(1)], ['GET', rowsPath(2)]])
  })

  it('[AC-02][INV-07] 显式提交只发送一次，完成后使用服务端 COMMITTED 和生效计数', async () => {
    const revision = '9007199254740993'
    respondDetail({ ...batch.ready, revision })
    const page = await open()
    const submit = findButton(page, '提交整批')
    let complete!: (response: Response) => void
    fetchMock.mockReturnValueOnce(new Promise((resolve) => { complete = resolve }))
    const committed = {
      ...batch.committed, revision,
      counts: { ...batch.committed.counts, insert: 7, update: 0, skip: 1 },
    }
    fetchMock.mockResolvedValueOnce(Response.json(rows))
    try {
      await submit.trigger('click')
      const pending = findButton(page, '正在提交…')
      expect(pending.attributes('disabled')).toBeDefined()
      await pending.trigger('click')
      expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(1)], ['POST', `${apiPath}/submit`]])
      expect(fetchMock.mock.calls[2]?.[1]?.body).toBe(JSON.stringify({ revision }))
      expect(page.text()).not.toContain('已生效')
    } finally {
      complete(Response.json(committed))
    }
    await flushPromises()

    expect(page.text()).toContain('已生效')
    const counts = page.get('dl[aria-label="批次计数"]').text()
    expect(counts).toMatch(/生效新增\s*7/)
    expect(counts).toMatch(/生效更新\s*0/)
    expect(counts).toMatch(/跳过\s*1/)
    expect(page.findAll('button').some((button) => button.text() === '提交整批')).toBe(false)
    expect(requested().slice(2)).toEqual([['POST', `${apiPath}/submit`], ['GET', rowsPath(1)]])
  })

  it.each(problems.map((problem, index) => ({ ...problem, index })))(
    '[AC-18] REJECTED 批次第 $rowNumber 行显示字段、原因和零生效数', async ({ rowNumber, fields, reason, index }) => {
      const rowPage = rejectedRows(index)
      respondDetail(rejected, rowPage)
      const page = await open(`${path}?page=${rowPage.page}`)

      expect(page.text()).toContain('整批退回')
      const entry = page.findAll('tbody tr').find((row) => row.text().includes(`第 ${rowNumber} 行`))
      expect(entry).toBeDefined()
      expect(entry?.text()).toContain(`字段 ${fields[0]}`)
      expect(entry?.text()).toContain(reason)
      const counts = page.get('dl[aria-label="批次计数"]').text()
      expect(counts).toMatch(/生效新增\s*0/)
      expect(counts).toMatch(/生效更新\s*0/)
      expect(counts).toMatch(/错误行数\s*3/)
      expect(page.findAll('button').some((button) => button.text() === '提交整批')).toBe(false)
      expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(rowPage.page)]])
    },
  )

  it('[AC-18][INV-07] 提交返回 422 后重新查询获准批次与逐行问题', async () => {
    respondDetail()
    const page = await open()
    const receipt = { ...issue.rejectedTemplate, issues: [] }
    fetchMock.mockResolvedValueOnce(Response.json(receipt, { status: 422 }))
    respondDetail(rejected, rejectedRows(0))

    await click(page, '提交整批')

    expect(page.text()).toContain('整批退回')
    expect(page.text()).toContain(receipt.requestId)
    expect(page.text()).toContain(problems[0].reason)
    expect(page.text()).not.toContain('合成企业甲')
    expect(requested().slice(2)).toEqual([['POST', `${apiPath}/submit`], ['GET', apiPath], ['GET', rowsPath(1)]])
  })

  it('[AC-02] 旧修订号失败可刷新预览，刷新只发起查询', async () => {
    respondDetail()
    const page = await open()
    fetchMock.mockResolvedValueOnce(Response.json(issue.staleRevision, { status: 409 }))

    await click(page, '提交整批')

    expect(page.get('[role="alert"]').text()).toContain(issue.staleRevision.message)
    expect(page.findAll('button').some((button) => button.text() === '提交整批')).toBe(false)
    respondDetail({ ...batch.ready, revision: '2' })
    await click(page, '刷新批次')
    expect(findButton(page, '提交整批').attributes('disabled')).toBeUndefined()
    expect(requested().slice(2)).toEqual([['POST', `${apiPath}/submit`], ['GET', apiPath], ['GET', rowsPath(1)]])
  })

  it('[AC-02] 行分页加载失败可以重试，失败状态不冒充空行', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(batch.ready))
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 503 }))
    const page = await open()

    expect(page.get('[role="alert"]').text()).toContain(failure.requestId)
    expect(page.text()).not.toContain('暂无批次行')
    fetchMock.mockResolvedValueOnce(Response.json(rows))
    await click(page, '重试加载行')
    expect(page.find('[role="alert"]').exists()).toBe(false)
    expect(page.text()).toContain('合成企业甲')
    expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(1)], ['GET', rowsPath(1)]])
  })

  it('[AC-25][INV-01] 批次详情 404 时不请求或显示批次行', async () => {
    fetchMock.mockResolvedValueOnce(Response.json({ ...failure, code: 'NOT_FOUND' }, { status: 404 }))
    const page = await open()

    expect(page.get('[role="alert"]').text()).toContain('批次不存在或不可查看')
    expect(page.find('tbody').exists()).toBe(false)
    expect(page.text()).not.toContain('提交整批')
    expect(requested()).toEqual([['GET', apiPath]])
  })
})
