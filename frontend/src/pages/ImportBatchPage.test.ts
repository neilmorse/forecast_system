import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, disposePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { webcrypto } from 'node:crypto'
import { createMemoryHistory } from 'vue-router'
import batch from '../../../tests/fixtures/contracts/batch.json'
import mapping from '../../../tests/fixtures/contracts/mapping.json'
import working from '../../../tests/fixtures/contracts/mapping-required.json'
import missing from '../../../tests/fixtures/contracts/missing-mapping.json'
import analysisRow from '../../../tests/fixtures/contracts/analysis-row.json'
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
const recentRequest = ['GET', `/api/scopes/${scopeId}/import-batches?page=1&size=4`]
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
      rowNumber, action: null, publicationId: null, fields: {}, sources: [], changes: [], missingAnalysisFields: [], warnings: [],
      issues: [{
        code: 'INVALID_FIELD',
        rowNumber, field: ['companyName', 'headcount', 'jobTitle'][index], message: reason,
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

  // Verifies: [AC-18] [AC-24] [AC-27] [AC-28] [AC-29] [AC-30]
  it('[AC-27] 重名源列按位置选择，重复目标标记每个冲突列，保留选择后修正并保存', async () => {
    respondDetail(working, mapping)
    const page = await open()
    expect(requested()).toEqual([['GET', apiPath], ['GET', `${apiPath}/mapping`], recentRequest])
    const selects = () => page.findAll('select')
    expect(selects()).toHaveLength(mapping.columns.length)
    expect(page.text()).toContain('同名')
    expect(page.text()).toContain('未确认')
    expect(page.text()).toContain('合成岗位证据来源')
    expect(page.findAll('tr').filter(row => row.find('select').exists() && row.text().includes('地点'))).toHaveLength(2)
    for (const i of [3, 4]) await selects()[i].setValue('region')
    const issues = [4, 5].map(sourceIndex => ({ sourceIndex, code: 'DUPLICATE_TARGET_MAPPING', field: 'region', message: '目标重复' }))
    fetchMock.mockResolvedValueOnce(Response.json({ ...missing, code: 'DUPLICATE_TARGET_MAPPING', issues }, { status: 422 }))
    await click(page, '保存映射')
    expect(selects().filter(select => select.attributes('aria-invalid') === 'true')
      .map(select => select.element.value)).toEqual(['region', 'region'])
    await selects()[4].setValue('workCity')
    const saved = { ...mapping, revision: '2', columns: mapping.columns.map((col, i) => ({
      ...col, targetField: i === 3 ? 'region' : i === 4 ? 'workCity' : col.targetField, confirmed: true,
    })) }
    fetchMock.mockResolvedValueOnce(Response.json(saved))
    fetchMock.mockResolvedValueOnce(Response.json({ ...working, status: 'PENDING_VALIDATION', revision: '2' }))
    await click(page, '保存映射')
    const puts = fetchMock.mock.calls.filter(([, r]) => r?.method === 'PUT')
    expect(puts).toHaveLength(2)
    expect(JSON.parse(String(puts[1][1]?.body))).toEqual({ revision: '1', columns: saved.columns.map(({sourceIndex,targetField}) => ({sourceIndex,targetField})) })
    expect(page.text()).toContain('已确认')
    expect(page.findAll('[aria-invalid="true"]')).toHaveLength(0)
  })

  it('[AC-40] 映射阶段在五步任务内展示当前文件、导入规范与技能标签识别说明', async () => {
    respondDetail(working, mapping)
    fetchMock.mockResolvedValueOnce(Response.json({page:1,size:4,total:1,items:[working]}))
    const page = await open()
    expect(page.get('.recent-list').text()).toContain(working.fileName)
    const task = page.get('section[aria-label="招聘数据导入任务"]')
    expect(task.get('[aria-current="step"]').text()).toContain('字段映射')
    expect(task.text()).toContain(working.fileName)
    expect(task.text()).not.toContain('本表来源信息')
    expect(page.get('aside[aria-label="导入辅助信息"]').text()).toContain('AI 语义标签')
  })

  it('[AC-40] 入库后按明确操作发起模型分析，原词归入语义标签后可查看完成回执', async () => {
    vi.stubGlobal('crypto', webcrypto)
    const evidence = { ...rows, total: 1, items: [{ ...rows.items[0], publicationId: '60' }] }
    respondDetail(batch.committed, evidence)
    fetchMock.mockResolvedValueOnce(Response.json({page:1,size:4,total:1,items:[batch.committed]}))
    const page = await open()
    expect(requested().every(([method]) => method === 'GET')).toBe(true)

    fetchMock.mockResolvedValueOnce(Response.json({...evidence,size:100}))
    fetchMock.mockResolvedValueOnce(Response.json([]))
    fetchMock.mockResolvedValueOnce(Response.json({
      id:'81', status:'SUCCEEDED', model:'合成模型', configVersion:'2',
      result:JSON.stringify({jobFamily:'平台工程', skills:['K8s','Kubernetes'],
        skillTags:[{term:'K8s',label:'Kubernetes'},{term:'Kubernetes',label:'Kubernetes'}]}),
    }))
    await click(page, '开始自动分析')
    await vi.waitFor(() => expect(page.find('.heat-grid').text()).toContain('Kubernetes1 条'))
    const post = fetchMock.mock.calls.find(([url,options]) => String(url).endsWith('/analysis-tasks') && options?.method === 'POST')
    expect(JSON.parse(String(post?.[1]?.body))).toMatchObject({publicationId:'60',purpose:'batchImport'})
    expect(page.get('.tag-evidence').text()).toContain('K8s → Kubernetes')
    expect(page.get('[aria-current="step"]').text()).toContain('自动分析')
    await click(page,'确认并完成导入')
    expect(page.get('.completion').text()).toContain('数据导入与分析已完成')
    expect(page.get('[aria-current="step"]').text()).toContain('完成')
    expect(requested().filter(([method]) => method === 'POST')).toHaveLength(1)
  })

  it('[AC-40] 网关 503 后按原任务编号回查分析结果，运行中的任务只提交一次', async () => {
    vi.stubGlobal('crypto', webcrypto)
    const evidence = { ...rows, total: 1, items: [{ ...rows.items[0], publicationId: '60' }] }
    respondDetail(batch.committed, evidence)
    fetchMock.mockResolvedValueOnce(Response.json({page:1,size:4,total:1,items:[batch.committed]}))
    const page = await open()
    const task = {id:'81',status:'RUNNING',model:'合成模型',configVersion:'6'}
    fetchMock.mockResolvedValueOnce(Response.json({...evidence,size:100}))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json(failure,{status:503}))
      .mockResolvedValueOnce(Response.json([task]))
      .mockResolvedValueOnce(Response.json([{...task,status:'SUCCEEDED',
        result:JSON.stringify({jobFamily:'开发',skills:['Java'],skillTags:[{term:'Java',label:'Java'}]})}]))
    await click(page,'开始自动分析')
    await vi.waitFor(() => expect(page.get('.analysis-details').text()).toContain('分析中'))
    await vi.advanceTimersByTimeAsync(5000)
    await vi.waitFor(() => expect(page.get('.heat-grid').text()).toContain('Java1 条'))
    const posts = fetchMock.mock.calls.filter(([url,options]) => String(url).endsWith('/analysis-tasks') && options?.method === 'POST')
    expect(posts).toHaveLength(1)
    const {requestId} = JSON.parse(String(posts[0][1]?.body))
    expect(requested().filter(([method,url]) => method === 'GET' && String(url).endsWith('requestId=' + requestId))).toHaveLength(3)
  })

  it('[AC-40] 手动重试只提交已失败的岗位，保留成功标签与待分析岗位', async () => {
    vi.stubGlobal('crypto', webcrypto)
    const evidence = { ...rows, total: 3, size:100, items: ['60','61','62'].map(publicationId => ({...rows.items[0], publicationId})) }
    respondDetail(batch.committed, evidence)
    fetchMock.mockResolvedValueOnce(Response.json({page:1,size:4,total:1,items:[batch.committed]}))
    const page = await open()
    const matched = {id:'82',status:'SUCCEEDED',model:'合成模型',configVersion:'6',
      result:JSON.stringify({jobFamily:'开发',skills:['Java'],skillTags:[{term:'Java',label:'Java'}]})}
    const failed = {id:'81',status:'FAILED',model:'合成模型',configVersion:'6',failure:'模型回复正文为空'}
    const history = () => fetchMock.mockResolvedValueOnce(Response.json(evidence))
      .mockResolvedValueOnce(Response.json([matched])).mockResolvedValueOnce(Response.json([failed]))
      .mockResolvedValueOnce(Response.json([]))
    history().mockResolvedValueOnce(Response.json([]))
    await click(page,'查看分析结果')
    await vi.waitFor(() => expect(page.text()).toContain('重试未完成分析'))
    history().mockResolvedValueOnce(Response.json(matched)).mockResolvedValueOnce(Response.json([]))
    await click(page,'重试未完成分析')
    await vi.waitFor(() => expect(page.get('.heat-grid').text()).toContain('Java2 条'))
    await vi.waitFor(() => expect(page.get('.analysis-details').text()).toContain('待分析'))
    const posts = fetchMock.mock.calls.filter(([,options]) => options?.method === 'POST')
    expect(posts.map(([,options]) => JSON.parse(String(options?.body)).publicationId)).toEqual(['61'])
  })

  async function chooseOriginal(page: VueWrapper) {
    const input = page.get('input[type=file]')
    Object.defineProperty(input.element, 'files', { configurable: true, value: [new File(['synthetic'], 'standard.csv')] })
    fetchMock.mockResolvedValueOnce(Response.json(['渠道','岗位','薪酬','城市','地址','自定义部门']))
    await input.trigger('change')
    await flushPromises()
  }

  it('[AC-40] 上传后自动匹配技能语义标签，模型失败可在映射页重试', async () => {
    respondDetail(working, mapping)
    const page = await open()
    await chooseOriginal(page)
    expect(requested()).toContainEqual(['POST', apiPath + '/skill-tags'])
    fetchMock.mockResolvedValueOnce(Response.json({ tags: [{ term: 'K8s', label: 'Kubernetes' }], next: null, hasEvidence: true, snapshot: 'one' }))
    await click(page, '重试标签匹配')
    expect(page.text()).toContain('K8s → Kubernetes')
  })

  it('[AC-40] 无来源文件通过校验后可以提交正式发布', async () => {
    const columns = mapping.columns.map((c,i) => ({...c, confirmed:true, targetField:['companyName','jobTitle','descriptionExcerpt',null,null,null][i]}))
    respondDetail({...working,status:'PENDING_VALIDATION'}, {...mapping,columns})
    const page = await open()
    await chooseOriginal(page)
    expect(findButton(page,'校验预览').attributes('disabled')).toBeUndefined()
    respondDetail(batch.ready, rows)
    await click(page,'校验预览')
    expect(findButton(page,'提交整批').attributes('disabled')).toBeUndefined()
  })

  it('[AC-39] 重选原文件后按源列位置显示临时表头', async () => {
    respondDetail(working, mapping)
    const page = await open()
    await chooseOriginal(page)
    expect(page.text()).toContain('第 6 列 · 自定义部门')
  })

  it('[AC-28] 映射缺少必填目标时提示缺项并阻止预览请求', async () => {
    respondDetail({ ...working, status: 'PENDING_VALIDATION' }, mapping)
    const page = await open()
    await chooseOriginal(page)
    expect(page.text()).toContain('预览前请映射：企业名称、岗位名称')
    expect(findButton(page, '校验预览').attributes('disabled')).toBeDefined()
    expect(requested()).not.toContainEqual(['POST', `${apiPath}/preview`])
  })

  it.each(['FILE_MISMATCH', 'MISSING_REQUIRED_MAPPING', 'INVALID_FIELD'])(
    '[AC-18][AC-28] 重传遇到 %s 区分同批纠正和已退回的行问题', async code => {
      const pending = { ...working, status: 'PENDING_VALIDATION' }
      respondDetail(pending, { ...mapping, columns: mapping.columns.map((col, i) => ({
        ...col, targetField: ['companyName', 'jobTitle', 'sourceChannel', 'obtainedAt', 'provenance', null][i],
      })) })
      const page = await open()
      await chooseOriginal(page)
      const rowError = code === 'INVALID_FIELD'
      const response = rowError ? { ...missing, code: 'UNPROCESSABLE_ENTITY', issues: rejectedRows(0).items[0].issues }
        : code === 'FILE_MISMATCH' ? { ...missing, code, message: '重传文件摘要不符', issues: [] } : missing
      fetchMock.mockResolvedValueOnce(Response.json(response, { status: code === 'FILE_MISMATCH' ? 409 : 422 }))
      if (rowError) respondDetail(rejected, rejectedRows(0))
      await click(page, '校验预览')
      expect(router.currentRoute.value.path).toBe(path)
      expect(page.findAll('button').some(button => button.text() === '提交整批')).toBe(false)
      if (rowError) {
        expect(page.text()).toContain('整批退回')
        expect(page.text()).toContain(response.requestId)
        expect(page.text()).toContain(`第 ${problems[0].rowNumber} 行`)
        expect(page.text()).toContain(problems[0].reason)
      } else {
        expect(page.text()).toContain(code === 'FILE_MISMATCH' ? '重新选择原文件' : '缺少来源渠道映射')
        expect(page.findAll('select')).toHaveLength(mapping.columns.length)
        if (code === 'FILE_MISMATCH') {
          expect(findButton(page, '校验预览').attributes('disabled')).toBeDefined()
          await chooseOriginal(page)
          respondDetail(batch.ready, rows)
          await click(page, '校验预览')
          expect(findButton(page, '提交整批').attributes('disabled')).toBeUndefined()
        }
      }
    },
  )

  it('[AC-30] 旧修订被拒后重查本批，以当前映射继续并清除失效提示', async () => {
    respondDetail(working, mapping)
    const page = await open()
    fetchMock.mockResolvedValueOnce(Response.json(issue.staleRevision, { status: 409 }))
    await click(page, '保存映射')
    expect(page.text()).toContain(issue.staleRevision.message)
    respondDetail({ ...working, status: 'PENDING_VALIDATION', revision: '2' }, { ...mapping, revision: '2' })
    await click(page, '刷新批次')
    expect(page.text()).toContain('待校验')
    expect(page.find('[role=alert]').exists()).toBe(false)
    expect(findButton(page, '保存映射').attributes('disabled')).toBeUndefined()
  })

  it('[AC-29] 预览按原表行号提示缺少正文，有职责或要求的行可正常提交', async () => {
    const items = [
      { ...analysisRow, rowNumber: 2, fields: { ...analysisRow.fields, descriptionExcerpt: '维护设备' } },
      { ...analysisRow, rowNumber: 5 },
      { ...analysisRow, rowNumber: 8, fields: { ...analysisRow.fields, skillRequirements: '设备检修' } },
    ]
    respondDetail(batch.ready, { ...rows, total: items.length, items })
    const page = await open()
    const notices = page.findAll('[aria-label="岗位正文提示"]')
    expect(notices.map(notice => notice.text())).toEqual([expect.stringContaining('第 5 行')])
    expect(findButton(page, '提交整批').attributes('disabled')).toBeUndefined()
  })

  it('[AC-24][AC-29] 分析缺项仅列服务端获准项，日期未知仍可提交', async () => {
    respondDetail(batch.ready, { ...rows, items: [analysisRow, { ...analysisRow, rowNumber: 3, missingAnalysisFields: ['publishedOn'] }] })
    const page = await open()
    const results = page.findAll('tbody tr')
    expect(results.map(row => row.findAll('[aria-label="分析缺项"] li').map(li => li.text()))).toEqual([
      ['工作城市', '行业分类', '技能要求', '原始发布日期'], ['原始发布日期'],
    ])
    expect(results[0].text()).toMatch(/原始发布日期\s*未知/)
    expect(findButton(page, '提交整批').attributes('disabled')).toBeUndefined()
  })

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
    expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(1)], recentRequest])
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
    expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(1)], recentRequest, ['GET', rowsPath(2)]])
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
      expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(1)], recentRequest, ['POST', `${apiPath}/submit`]])
      expect(fetchMock.mock.calls[3]?.[1]?.body).toBe(JSON.stringify({ revision }))
      expect(page.text()).not.toContain('导入成功')
    } finally {
      complete(Response.json(committed))
    }
    await flushPromises()

    expect(page.text()).toContain('导入成功')
    const counts = page.get('dl[aria-label="批次计数"]').text()
    expect(counts).toMatch(/生效新增\s*7/)
    expect(counts).toMatch(/生效更新\s*0/)
    expect(counts).toMatch(/跳过\s*1/)
    expect(page.findAll('button').some((button) => button.text() === '提交整批')).toBe(false)
    expect(requested().slice(3)).toEqual([['POST', `${apiPath}/submit`], ['GET', rowsPath(1)]])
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
      expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(rowPage.page)], recentRequest])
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
    expect(requested().slice(3)).toEqual([['POST', `${apiPath}/submit`], ['GET', apiPath], ['GET', rowsPath(1)], recentRequest])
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
    expect(requested().slice(3)).toEqual([['POST', `${apiPath}/submit`], ['GET', apiPath], ['GET', rowsPath(1)], recentRequest])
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
    expect(requested()).toEqual([['GET', apiPath], ['GET', rowsPath(1)], recentRequest, ['GET', rowsPath(1)]])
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
