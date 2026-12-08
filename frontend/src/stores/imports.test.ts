import { createPinia, disposePinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import { createAppRouter } from '../router'
import mappingRequired from '../../../tests/fixtures/contracts/mapping-required.json'
import duplicateTarget from '../../../tests/fixtures/contracts/duplicate-target.json'
import missingMapping from '../../../tests/fixtures/contracts/missing-mapping.json'
import batch from '../../../tests/fixtures/contracts/batch.json'
import issue from '../../../tests/fixtures/contracts/issue.json'
import rows from '../../../tests/fixtures/contracts/rows.json'
import sessionFixture from '../../../tests/fixtures/contracts/session.json'
import { mockFetch } from '../../tests/mocks/http'
import { useImportsStore } from './imports'
import { useSessionStore } from './session'

const scopeA = sessionFixture.loginResponse.session.scopes[0]
const scopeB = { id: '102', label: '合成授权范围乙' }
const loginResponse = {
  ...sessionFixture.loginResponse,
  session: { ...sessionFixture.loginResponse.session, scopes: [scopeA, scopeB] },
}
const pagination = { page: 1, size: 20 }
const ready = { ...batch.ready, id: '9007199254740993', revision: '9007199254740995' }
const batches = { items: [ready], ...pagination, total: 1 }
const emptyPage = { items: [], ...pagination, total: 0 }
const unavailable = { ...issue.staleRevision, code: 'SERVICE_UNAVAILABLE', message: '服务暂不可用' }
const unauthorized = { ...unavailable, code: 'UNAUTHORIZED', message: '请重新登录' }
const path = (scopeId: string) => `/api/scopes/${scopeId}/import-batches`

// Verifies: [REQ-02] [AC-02] [AC-18] [INV-01] [INV-07]
describe('M1 导入 Store', () => {
  let pinia: ReturnType<typeof createPinia>
  let session: ReturnType<typeof useSessionStore>
  let store: ReturnType<typeof useImportsStore>
  let fetchMock: ReturnType<typeof mockFetch>

  beforeEach(async () => {
    vi.useFakeTimers()
    vi.setSystemTime(Date.parse(loginResponse.expiresAt) - 60_000)
    fetchMock = mockFetch()
    pinia = createPinia()
    setActivePinia(pinia)
    session = useSessionStore()
    store = useImportsStore()
    fetchMock.mockResolvedValueOnce(Response.json(loginResponse))
    await session.login(sessionFixture.loginRequest)
    session.selectScope(scopeA.id)
    fetchMock.mockClear()
  })

  afterEach(() => {
    disposePinia(pinia)
    vi.useRealTimers()
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  function pendingResponse() {
    let complete!: (response: Response) => void
    fetchMock.mockReturnValueOnce(new Promise((resolve) => { complete = resolve }))
    return complete
  }

  async function loadPreview() {
    fetchMock.mockResolvedValueOnce(Response.json(ready))
    await expect(store.loadBatch(ready.id)).resolves.toBeUndefined()
    fetchMock.mockResolvedValueOnce(Response.json(rows))
    await expect(store.loadRows(ready.id, pagination)).resolves.toBeUndefined()
  }

  const pending = { ...mappingRequired, status: 'PENDING_VALIDATION', revision: '9007199254740994' }
  const previewed = { ...ready, id: mappingRequired.id }
  const targets = ['companyName', 'jobTitle', 'sourceChannel', 'obtainedAt', 'provenance'] as const
  const columns = targets.map((targetField, index) => ({ sourceIndex: index + 1, targetField }))

  const headers = ['企业名称', '岗位名称', '来源渠道', '取得时间', '出处']
  const savedMapping = {
    batchId: pending.id, revision: pending.revision,
    columns: columns.map((column, i) => ({ ...column, sourceName: headers[i],
      confirmed: true, matchMethod: 'SAME_NAME', sampleValues: [] })),
  }

  async function uploadForMapping() {
    const file = new File([headers.join(',') + '\n合成设备公司,工程师,合成招聘公告甲,2026-11-26T09:02:00+08:00,合成授权交付'],
      mappingRequired.fileName)
    fetchMock.mockResolvedValueOnce(Response.json(mappingRequired, { status: 201 }))
    await store.upload(file)
    return file
  }

  // Verifies: [AC-25] [AC-27] [AC-28] [AC-30]
  it('[AC-27][AC-30] 上传进入待映射，保存后用原文件和服务端修订号重传，提交后释放文件', async () => {
    const write = vi.spyOn(Storage.prototype, 'setItem')
    const file = await uploadForMapping()
    expect(store.batch).toEqual(mappingRequired)
    expect(store.hasFile).toBe(true)
    fetchMock.mockResolvedValueOnce(Response.json(savedMapping))
    fetchMock.mockResolvedValueOnce(Response.json(pending))
    await store.saveMapping(columns)
    expect(JSON.parse(String(fetchMock.mock.calls[1]?.[1]?.body))).toEqual({ revision: mappingRequired.revision, columns })
    expect(store.batch).toEqual(pending)
    fetchMock.mockResolvedValueOnce(Response.json(previewed))
    await store.preview()
    const [url, request] = fetchMock.mock.lastCall!
    expect(url).toBe(`${path(scopeA.id)}/${mappingRequired.id}/preview`)
    const form = request!.body as FormData
    expect(form.get('file')).toBe(file)
    expect(form.get('revision')).toBe(pending.revision)
    expect(store.batch).toEqual(previewed)
    fetchMock.mockResolvedValueOnce(Response.json({ ...batch.committed, id: mappingRequired.id }))
    await store.submit()
    expect(store.hasFile).toBe(false)
    expect(write).not.toHaveBeenCalled()
  })

  it('[AC-27][AC-28] 刷新后重查本批，选错同名文件后可重选原文件并重试', async () => {
    const original = await uploadForMapping()
    disposePinia(pinia)
    pinia = createPinia()
    setActivePinia(pinia)
    session = useSessionStore()
    store = useImportsStore()
    fetchMock.mockResolvedValueOnce(Response.json(loginResponse))
    await session.login(sessionFixture.loginRequest)
    session.selectScope(scopeA.id)
    fetchMock.mockResolvedValueOnce(Response.json(pending))
    await store.loadBatch(pending.id)
    fetchMock.mockClear()
    await expect(store.preview()).rejects.toThrow('重新选择原文件')
    expect(fetchMock).not.toHaveBeenCalled()
    const wrong = new File(['different'], original.name)
    const mismatch = { ...issue.staleRevision, code: 'FILE_MISMATCH', batchId: pending.id }
    fetchMock.mockResolvedValueOnce(Response.json(mismatch, { status: 409 }))
    await expect(store.preview(wrong)).rejects.toMatchObject({ code: 'FILE_MISMATCH' })
    expect((fetchMock.mock.lastCall![1]!.body as FormData).get('file')).toBe(wrong)
    expect(store.batch).toEqual(pending)
    expect(store.hasFile).toBe(false)
    const reselected = new File([original], original.name)
    fetchMock.mockResolvedValueOnce(Response.json(previewed))
    await store.preview(reselected)
    const form = fetchMock.mock.lastCall![1]!.body as FormData
    expect(form.get('file')).toBe(reselected)
    expect(form.get('revision')).toBe(pending.revision)
    expect(store.batch).toEqual(previewed)
  })

  it('[AC-27][AC-28] 缺必要映射或保存重复目标均保留文件和原修订', async () => {
    await uploadForMapping()
    fetchMock.mockResolvedValueOnce(Response.json(duplicateTarget, { status: 422 }))
    const repeatedTargets = ['region', 'workCity', 'region', 'workCity', 'provenance'] as const
    await expect(store.saveMapping(repeatedTargets.map((targetField, i) => ({ sourceIndex: i + 1, targetField }))))
      .rejects.toMatchObject({ code: duplicateTarget.code })
    fetchMock.mockResolvedValueOnce(Response.json(missingMapping, { status: 422 }))
    await expect(store.preview()).rejects.toMatchObject({ code: missingMapping.code })
    expect(store.batch).toEqual(mappingRequired)
    expect(store.hasFile).toBe(true)
  })

  it.each(['切换范围', '登出', '切换批次'] as const)(
    '[AC-25][AC-30] %s释放文件，迟到的预览不能恢复旧批次', async (event) => {
      await uploadForMapping()
      const complete = pendingResponse()
      const result = store.preview().catch((error: unknown) => error)
      if (event === '切换范围') session.selectScope(scopeB.id)
      if (event === '登出') {
        fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }))
        await session.logout()
      } else {
        fetchMock.mockResolvedValueOnce(Response.json({ ...pending, id: '77', scopeId: session.selectedScopeId }))
        await store.loadBatch('77')
      }
      expect(store.hasFile).toBe(false)
      complete(Response.json(previewed))
      await expect(result).resolves.toMatchObject({ message: '导入请求已失效' })
      expect(store.batchId).toBe(event === '登出' ? undefined : '77')
      expect(store.hasFile).toBe(false)
    },
  )

  it.each(['import-batches', 'recruitment-publications'])(
    '[AC-25][AC-27] 列表进入本批沿用文件，离开本批到 %s 后释放并忽略迟到的保存响应', async (name) => {
      const router = createAppRouter(pinia, createMemoryHistory())
      await router.push({ name: 'import-batches', params: { scopeId: scopeA.id } })
      await uploadForMapping()
      await router.push({ name: 'import-batch', params: { scopeId: scopeA.id, batchId: mappingRequired.id } })
      expect(store.hasFile).toBe(true)
      const complete = pendingResponse()
      const result = store.saveMapping(columns).catch((error: unknown) => error)
      await router.push({ name, params: { scopeId: scopeA.id } })
      expect(store.hasFile).toBe(false)
      const count = fetchMock.mock.calls.length
      complete(Response.json(savedMapping))
      await expect(result).resolves.toMatchObject({ message: '导入请求已失效' })
      expect(fetchMock).toHaveBeenCalledTimes(count)
      expect(store.batch).toBeUndefined()
    },
  )

  it.each([403, 404])('[AC-25] 重传时授权拒绝 %i 清除原文件和批次', async (status) => {
    await uploadForMapping()
    fetchMock.mockResolvedValueOnce(Response.json({ ...unavailable, code: status === 403 ? 'FORBIDDEN' : 'NOT_FOUND' }, { status }))
    await expect(store.preview()).rejects.toMatchObject({ status })
    expect(store.hasFile).toBe(false)
    expect(store.batchId).toBeUndefined()
  })

  it('[AC-30] 修订号冲突后须重查本批，再以当前修订号和原文件重传', async () => {
    const original = await uploadForMapping()
    fetchMock.mockResolvedValueOnce(Response.json(issue.staleRevision, { status: 409 }))
    await expect(store.preview()).rejects.toMatchObject({ code: 'BATCH_REVISION_CONFLICT' })
    expect(store.revision).toBeUndefined()
    expect(store.hasFile).toBe(true)
    fetchMock.mockResolvedValueOnce(Response.json(pending))
    await store.loadBatch(pending.id)
    fetchMock.mockResolvedValueOnce(Response.json(previewed))
    await store.preview()
    const form = fetchMock.mock.lastCall![1]!.body as FormData
    expect(form.get('file')).toBe(original)
    expect(form.get('revision')).toBe(pending.revision)
  })

  it('[AC-28] 重传行错误并退回后释放原文件，保留可查询批次与行问题', async () => {
    await uploadForMapping()
    const rejected = { ...issue.rejectedTemplate, issues: [
      { code: 'INVALID_FIELD', rowNumber: 2, field: 'jobTitle', message: '岗位名称必填' },
    ] }
    fetchMock.mockResolvedValueOnce(Response.json(rejected, { status: 422 }))
    await expect(store.preview()).rejects.toMatchObject(rejected)
    expect(store.hasFile).toBe(false)
    expect(store.batchId).toBe(rejected.batchId)
    expect(store.revision).toBeUndefined()
  })

  it.each(['valid.xlsx', 'valid.csv'])('[AC-02] %s 上传后使用服务端批次 ID 与修订号', async (name) => {
    const complete = pendingResponse()
    const file = new File(['synthetic'], name)
    const upload = store.upload(file)
    const settled = upload.catch((error: unknown) => error)
    try {
      expect(store.requests.upload.status).toBe('loading')
      expect(store.batchId).toBeUndefined()
    } finally {
      complete(Response.json(ready, { status: 201 }))
    }

    expect(await settled).toBeUndefined()
    expect(store.requests.upload).toEqual({ status: 'succeeded' })
    expect(store.batchId).toBe(ready.id)
    expect(store.revision).toBe(ready.revision)
    expect(store.batch).toEqual(ready)
    expect(fetchMock.mock.calls[0]?.[0]).toBe(path(scopeA.id))
    expect((fetchMock.mock.calls[0]?.[1]?.body as FormData).get('file')).toBe(file)
  })

  it('[AC-02] 查询授权批次列表、详情与行分页并保留出处和未知值', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(batches))
    await expect(store.loadBatches(pagination)).resolves.toBeUndefined()
    await loadPreview()

    expect(store.batches).toEqual(batches)
    expect(store.batch).toEqual(ready)
    expect(store.rows).toEqual(rows)
    expect(store.requests).toMatchObject({
      list: { status: 'succeeded' }, detail: { status: 'succeeded' }, rows: { status: 'succeeded' },
    })
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([
      `${path(scopeA.id)}?page=1&size=20`,
      `${path(scopeA.id)}/${ready.id}`,
      `${path(scopeA.id)}/${ready.id}/rows?page=1&size=20`,
    ])
  })

  it('[AC-02][INV-07] 提交采用当前服务端修订号，完成后展示服务端终态与生效数', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(batches))
    await expect(store.loadBatches(pagination)).resolves.toBeUndefined()
    await loadPreview()
    const complete = pendingResponse()
    const submitted = { ...batch.committed, id: ready.id, revision: '9007199254740996' }
    const submit = store.submit()
    const settled = submit.catch((error: unknown) => error)
    try {
      expect(store.requests.submit.status).toBe('loading')
      expect(store.batch?.status).toBe('READY')
      await expect(store.submit()).rejects.toThrow('请求正在进行')
      expect(fetchMock).toHaveBeenCalledTimes(4)
    } finally {
      complete(Response.json(submitted))
    }

    expect(await settled).toBeUndefined()
    const [url, request] = fetchMock.mock.calls[3] ?? []
    expect(url).toBe(`${path(scopeA.id)}/${ready.id}/submit`)
    expect(request?.body).toBe(JSON.stringify({ revision: ready.revision }))
    expect(store.requests.submit).toEqual({ status: 'succeeded' })
    expect(store.batch).toEqual(submitted)
    expect(store.revision).toBe(submitted.revision)
    expect(store.rows).toBeUndefined()
    expect(store.batches).toBeUndefined()
  })

  it.each([
    ['可查询批次', issue.rejectedTemplate],
    ['无可查询批次', { ...issue.rejectedTemplate, batchId: undefined }],
  ] as const)('[AC-18] 上传退回仅保留服务端提供的%s及行问题', async (_, failure) => {
    await loadPreview()
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 422 }))

    await expect(store.upload(new File(['invalid'], 'invalid.csv')))
      .rejects.toMatchObject({ status: 422, ...failure })

    expect(store.requests.upload).toMatchObject({ status: 'failed', error: { status: 422, ...failure } })
    expect(store.batchId).toBe(failure.batchId)
    expect(store.batch).toBeUndefined()
    expect(store.rows).toBeUndefined()
    expect(store.revision).toBeUndefined()
  })

  it('[AC-18][INV-07] 提交退回后以批次 ID 查询 REJECTED 结果和三行问题', async () => {
    await loadPreview()
    const problems = [
      { rowNumber: 3, field: 'companyName', code: 'INVALID_FIELD', message: '企业名称必填' },
      { rowNumber: 17, field: 'headcount', code: 'INVALID_FIELD', message: '招聘人数须为正整数' },
      { rowNumber: 101, field: 'provenance', code: 'MISSING_PROVENANCE', message: '请填写原始链接或出处' },
    ]
    const failure = { ...issue.rejectedTemplate, batchId: ready.id, issues: problems }
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 422 }))

    await expect(store.submit()).rejects.toMatchObject({ status: 422, ...failure })
    expect(store.requests.submit).toMatchObject({ status: 'failed', error: { status: 422, ...failure } })
    expect(store.batchId).toBe(failure.batchId)
    expect(store.batch).toBeUndefined()
    expect(store.revision).toBeUndefined()
    expect(store.rows).toBeUndefined()
    await expect(store.submit()).rejects.toThrow('请先查询导入批次')
    expect(fetchMock).toHaveBeenCalledTimes(3)

    const rejected = {
      ...ready, status: 'REJECTED', counts: { insert: 0, update: 0, skip: 0, warningRows: 0, errorRows: 3 },
    }
    const rejectedRows = {
      ...pagination,
      total: 3,
      items: problems.map((problem) => ({
        rowNumber: problem.rowNumber, action: null, publicationId: null, fields: {},
        sources: [], changes: [], missingAnalysisFields: [], warnings: [], issues: [problem],
      })),
    }
    fetchMock.mockResolvedValueOnce(Response.json(rejected))
    fetchMock.mockResolvedValueOnce(Response.json(rejectedRows))
    await store.loadBatch(failure.batchId)
    await store.loadRows(failure.batchId, pagination)
    expect(store.batch).toEqual(rejected)
    expect(store.rows).toEqual(rejectedRows)
  })

  it.each([
    [409, issue.staleRevision, undefined],
    [503, unavailable, ready.revision],
  ] as const)('[AC-02] 提交 HTTP %i 保留错误并正确处理当前修订号', async (status, failure, revision) => {
    await loadPreview()
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status }))

    await expect(store.submit()).rejects.toMatchObject({ status, ...failure })

    expect(store.requests.submit).toMatchObject({ status: 'failed', error: { status, ...failure } })
    expect(store.batchId).toBe(ready.id)
    expect(store.revision).toBe(revision)
  })

  it('[AC-02] 查询 503 可重试，成功空页有独立状态', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(unavailable, { status: 503 }))
    await expect(store.loadBatches(pagination)).rejects.toMatchObject({ status: 503, ...unavailable })
    expect(store.requests.list).toMatchObject({ status: 'failed', error: { status: 503, ...unavailable } })
    expect(store.batches).toBeUndefined()

    fetchMock.mockResolvedValueOnce(Response.json(emptyPage))
    await store.loadBatches(pagination)
    expect(store.requests.list).toEqual({ status: 'succeeded' })
    expect(store.batches).toEqual(emptyPage)
  })

  it('[AC-02][INV-01] 切换授权范围立即清除前一范围的数据和错误', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(batches))
    await expect(store.loadBatches(pagination)).resolves.toBeUndefined()
    await loadPreview()
    fetchMock.mockResolvedValueOnce(Response.json(unavailable, { status: 503 }))
    await expect(store.submit()).rejects.toMatchObject({ status: 503 })

    session.selectScope(scopeB.id)
    expect(store.scopeId).toBe(scopeB.id)
    expect(store.batches).toBeUndefined()
    expect(store.batchId).toBeUndefined()
    expect(store.batch).toBeUndefined()
    expect(store.revision).toBeUndefined()
    expect(store.rows).toBeUndefined()
    expect(Object.values(store.requests).every(({ status }) => status === 'idle')).toBe(true)

    const otherPage = { ...batches, items: [{ ...ready, scopeId: scopeB.id, id: '77' }] }
    fetchMock.mockResolvedValueOnce(Response.json(otherPage))
    await store.loadBatches(pagination)
    expect(fetchMock.mock.lastCall?.[0]).toBe(`${path(scopeB.id)}?page=1&size=20`)
    expect(store.batches).toEqual(otherPage)
  })

  it.each([
    ['旧预览', () => Response.json(ready, { status: 201 }), false],
    ['旧退回错误', () => Response.json(issue.rejectedTemplate, { status: 422 }), true],
  ] as const)('[AC-18][INV-01] 切换授权范围后迟到的%s无法恢复批次或披露行问题', async (_, reply, switchBack) => {
    const complete = pendingResponse()
    const result = store.upload(new File(['synthetic'], 'delayed.csv')).catch((error: unknown) => error)
    session.selectScope(scopeB.id)
    if (switchBack) session.selectScope(scopeA.id)
    complete(reply())

    const error = await result
    expect(error).toMatchObject({ message: '导入请求已失效' })
    expect(error).not.toHaveProperty('issues')
    expect(error).not.toHaveProperty('batchId')
    expect(store.batchId).toBeUndefined()
    expect(store.batch).toBeUndefined()
    expect(store.requests.upload).toEqual({ status: 'idle' })
  })

  it('[AC-02][INV-01] 切换批次后迟到的行分页无法覆盖当前批次', async () => {
    await loadPreview()
    const complete = pendingResponse()
    const earlier = store.loadRows(ready.id, pagination).catch((error: unknown) => error)
    const other = { ...ready, id: '77' }
    fetchMock.mockResolvedValueOnce(Response.json(other))
    try {
      await store.loadBatch(other.id)
    } finally {
      complete(Response.json(rows))
    }

    expect(await earlier).toMatchObject({ message: '导入请求已失效' })
    expect(store.batch).toEqual(other)
    expect(store.rows).toBeUndefined()
  })

  it('[AC-02][INV-01] 服务端返回其他范围的批次时显式失败', async () => {
    fetchMock.mockResolvedValueOnce(Response.json({ ...batches, items: [{ ...ready, scopeId: scopeB.id }] }))

    await expect(store.loadBatches(pagination)).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
    expect(store.requests.list.status).toBe('failed')
    expect(store.batches).toBeUndefined()
  })

  it.each([
    ['list', 403, 'FORBIDDEN'],
    ['detail', 404, 'NOT_FOUND'],
    ['rows', 404, 'NOT_FOUND'],
    ['submit', 404, 'NOT_FOUND'],
  ] as const)('[AC-25][INV-01] %s 返回 %i 后清除已不可见的批次和行', async (operation, status, code) => {
    fetchMock.mockResolvedValueOnce(Response.json(batches))
    await store.loadBatches(pagination)
    await loadPreview()
    const failure = { ...unavailable, code }
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status }))
    const request = {
      list: () => store.loadBatches(pagination),
      detail: () => store.loadBatch(ready.id),
      rows: () => store.loadRows(ready.id, pagination),
      submit: () => store.submit(),
    }

    await expect(request[operation]()).rejects.toMatchObject({ status, code, requestId: failure.requestId })
    expect(store.requests[operation].status).toBe('failed')
    expect(store.batches).toBeUndefined()
    expect(store.batchId).toBeUndefined()
    expect(store.batch).toBeUndefined()
    expect(store.rows).toBeUndefined()
  })

  it('[AC-25][INV-01] 导入请求返回 401 后清除会话及批次数据', async () => {
    await loadPreview()
    fetchMock.mockResolvedValueOnce(Response.json(unauthorized, { status: 401 }))

    await expect(store.submit()).rejects.toMatchObject({ status: 401, ...unauthorized })

    expect(session.accessToken).toBeUndefined()
    expect(store.scopeId).toBeUndefined()
    expect(store.batchId).toBeUndefined()
    expect(store.batch).toBeUndefined()
    expect(store.rows).toBeUndefined()
  })

  it('[AC-25][INV-01] 旧 JWT 的迟到 401 无法清除新会话及新范围结果', async () => {
    const complete = pendingResponse()
    const oldRequest = store.loadBatches(pagination).catch((error: unknown) => error)
    const newToken = 'new-session-token'
    fetchMock.mockResolvedValueOnce(Response.json({ ...loginResponse, accessToken: newToken }))
    await session.login(sessionFixture.loginRequest)
    session.selectScope(scopeB.id)
    fetchMock.mockResolvedValueOnce(Response.json(emptyPage))
    await store.loadBatches(pagination)
    complete(Response.json(unauthorized, { status: 401 }))

    expect(await oldRequest).toMatchObject({ message: '导入请求已失效' })
    expect(session.accessToken).toBe(newToken)
    expect(store.scopeId).toBe(scopeB.id)
    expect(store.batches).toEqual(emptyPage)
  })

  it('[AC-02][INV-01] 文件和预览仅在内存中使用，重载后需重新查询', async () => {
    const write = vi.spyOn(Storage.prototype, 'setItem')
    const cookies = document.cookie
    fetchMock.mockResolvedValueOnce(Response.json(ready, { status: 201 }))
    await expect(store.upload(new File(['synthetic-file-content'], 'valid.csv'))).resolves.toBeUndefined()
    fetchMock.mockResolvedValueOnce(Response.json(rows))
    await store.loadRows(ready.id, pagination)

    expect(write).not.toHaveBeenCalled()
    expect(document.cookie).toBe(cookies)
    expect(pinia.state.value.imports).not.toHaveProperty('file')
    expect(store.rows).toEqual(rows)
    const reloadedPinia = createPinia()
    try {
      const reloaded = useImportsStore(reloadedPinia)
      expect(reloaded.scopeId).toBeUndefined()
      expect(reloaded.batchId).toBeUndefined()
      expect(reloaded.batch).toBeUndefined()
      expect(reloaded.rows).toBeUndefined()
    } finally {
      disposePinia(reloadedPinia)
    }
  })
})
