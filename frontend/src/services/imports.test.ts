import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import batch from '../../../tests/fixtures/contracts/batch.json'
import issue from '../../../tests/fixtures/contracts/issue.json'
import previewConflict from '../../../tests/fixtures/contracts/preview-stale.json'
import rows from '../../../tests/fixtures/contracts/rows.json'
import analysisRow from '../../../tests/fixtures/contracts/analysis-row.json'
import mappingRequired from '../../../tests/fixtures/contracts/mapping-required.json'
import mapping from '../../../tests/fixtures/contracts/mapping.json'
import duplicateTarget from '../../../tests/fixtures/contracts/duplicate-target.json'
import missingMapping from '../../../tests/fixtures/contracts/missing-mapping.json'
import recentBatches from '../../../tests/fixtures/contracts/recent-batches.json'
import { getPublication } from './publications'
import { mockFetch } from '../../tests/mocks/http'
import {
  downloadImportTemplate, getImportBatch, getImportMapping, listImportBatches, listImportRows,
  previewImportBatch, saveImportMapping, submitImportBatch, uploadImportBatch,
} from './imports'

const scopeId = batch.ready.scopeId
const batchId = batch.ready.id
const accessToken = 'synthetic-session-token'
const collection = `/api/scopes/${scopeId}/import-batches`
const xlsxType = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
const pagination = { page: 1, size: 20 }

// Verifies: [REQ-02] [AC-02] [AC-18] [INV-07]
describe('导入批次 Service', () => {
  let fetchMock: ReturnType<typeof mockFetch>

  beforeEach(() => {
    fetchMock = mockFetch()
  })

  afterEach(() => vi.unstubAllGlobals())

  function expectRequest(path: string, method: string) {
    const call = fetchMock.mock.calls[0]
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(call?.[0]).toBe(path)
    expect(call?.[1]?.method).toBe(method)
    expect(new Headers(call?.[1]?.headers).get('Authorization')).toBe(`Bearer ${accessToken}`)
    return call?.[1]
  }

  it.each([
    ['standard.xlsx', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'],
    ['standard.csv', 'text/csv'],
  ])('[AC-02] 上传 %s 的 file 字段并获得待映射回执', async (name, type) => {
    const file = new File(['synthetic'], name, { type })
    const receipt = { ...mappingRequired, fileName: name }
    fetchMock.mockResolvedValueOnce(Response.json(receipt, { status: 201 }))

    await expect(uploadImportBatch(scopeId, file, accessToken)).resolves.toEqual(receipt)

    const request = expectRequest(collection, 'POST')
    expect(request?.body).toBeInstanceOf(FormData)
    const body = request?.body as FormData
    expect([...body.keys()]).toEqual(['file'])
    expect(body.get('file')).toBe(file)
    expect(new Headers(request?.headers).has('Content-Type')).toBe(false)
  })

  it('[AC-02] 分页查询授权批次，保留服务端顺序、修订号与计数', async () => {
    const page = { items: [{ ...batch.committed, id: '43' }, batch.ready], page: 2, size: 5, total: 12 }
    fetchMock.mockResolvedValueOnce(Response.json(page))

    await expect(listImportBatches(scopeId, { page: 2, size: 5 }, accessToken)).resolves.toEqual(page)

    expectRequest(`${collection}?page=2&size=5`, 'GET')
  })

  it.each([batch.ready, batch.committed])('[AC-02] 按范围和批次 ID 查询 $status 详情', async (detail) => {
    fetchMock.mockResolvedValueOnce(Response.json(detail))

    await expect(getImportBatch(scopeId, batchId, accessToken)).resolves.toEqual(detail)

    expectRequest(`${collection}/${batchId}`, 'GET')
  })

  it('[AC-02] 分页核对批次行的出处、精确人数和未知值', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(rows))

    await expect(listImportRows(scopeId, batchId, pagination, accessToken)).resolves.toEqual(rows)

    expectRequest(`${collection}/${batchId}/rows?page=1&size=20`, 'GET')
  })

  it('[AC-18] 退回批次保留三行的行号、字段和原因', async () => {
    const issues = [
      { rowNumber: 3, field: 'companyName', code: 'INVALID_FIELD', message: '企业名称必填' },
      { rowNumber: 17, field: 'headcount', code: 'INVALID_FIELD', message: '招聘人数须为正整数' },
      { rowNumber: 101, field: 'provenance', code: 'MISSING_PROVENANCE', message: '请填写原始链接或出处' },
    ]
    const page = {
      ...rows,
      items: issues.map((problem) => ({
        rowNumber: problem.rowNumber, action: null, publicationId: null, fields: {},
        sources: [], changes: [], missingAnalysisFields: [], warnings: [], issues: [problem],
      })),
      total: 3,
    }
    fetchMock.mockResolvedValueOnce(Response.json(page))

    await expect(listImportRows(scopeId, batchId, pagination, accessToken)).resolves.toEqual(page)
  })

  it.each([batch.submitRequest.revision, '9007199254740993'])(
    '[AC-02] 整批提交只发送字符串修订号 %s 并采用服务端结果', async (revision) => {
      const committed = { ...batch.committed, revision }
      fetchMock.mockResolvedValueOnce(Response.json(committed))

      await expect(submitImportBatch(scopeId, batchId, revision, accessToken)).resolves.toEqual(committed)

      const request = expectRequest(`${collection}/${batchId}/submit`, 'POST')
      expect(new Headers(request?.headers).get('Content-Type')).toBe('application/json')
      expect(JSON.parse(String(request?.body))).toEqual({ revision })
    },
  )

  it.each([
    ['上传', () => uploadImportBatch(scopeId, new File(['invalid'], 'invalid.csv'), accessToken)],
    ['提交', () => submitImportBatch(scopeId, batchId, batch.submitRequest.revision, accessToken)],
  ] as const)('[AC-18] %s 被整批退回时保留可查询批次及逐行问题', async (_, request) => {
    fetchMock.mockResolvedValueOnce(Response.json(issue.rejectedTemplate, { status: 422 }))

    await expect(request()).rejects.toMatchObject({ status: 422, ...issue.rejectedTemplate })
  })

  // Verifies: [AC-23] [AC-25].
  it.each([previewConflict.staleRevision, previewConflict.stalePreview])(
    '[AC-23][AC-25] 提交冲突保留 409、$code、请求 ID 和可见批次 ID', async (failure) => {
      fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 409 }))

      await expect(submitImportBatch(scopeId, batchId, batch.submitRequest.revision, accessToken))
        .rejects.toMatchObject({ status: 409, ...failure })
    },
  )

  it('[AC-02] 合法空分页成功返回，而 503 显式拒绝', async () => {
    const page = { items: [], ...pagination, total: 0 }
    const failure = { ...issue.staleRevision, code: 'SERVICE_UNAVAILABLE', message: '服务暂不可用' }
    fetchMock.mockResolvedValueOnce(Response.json(page))
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 503 }))

    await expect(listImportBatches(scopeId, pagination, accessToken)).resolves.toEqual(page)
    await expect(listImportBatches(scopeId, pagination, accessToken))
      .rejects.toMatchObject({ status: 503, ...failure })
  })

  it.each([
    ['空响应', () => new Response(null, { status: 204 })],
    ['数值修订号', () => Response.json({ ...batch.ready, revision: 1 })],
  ] as const)('[AC-02] 批次详情收到%s时报告无效响应', async (_, response) => {
    fetchMock.mockResolvedValueOnce(response())

    await expect(getImportBatch(scopeId, batchId, accessToken))
      .rejects.toMatchObject({ kind: 'parse', code: 'INVALID_RESPONSE' })
  })

  // Implements: [REQ-02] [AC-02] [AC-24] [AC-27]. Templates travel as bytes through the authenticated client.
  it.each([
    [undefined, xlsxType, new Uint8Array([0x50, 0x4b, 0, 0xff])],
    ['xlsx', xlsxType, new Uint8Array([0x50, 0x4b, 0xff])],
    ['csv', 'text/csv;charset=UTF-8', new TextEncoder().encode('企业名称,岗位名称\r\n')],
  ] as const)('[AC-02] 按 %s 下载模板并保留媒体类型与字节', async (format, type, bytes) => {
    fetchMock.mockResolvedValueOnce(new Response(bytes, { headers: { 'Content-Type': type } }))
    const file = await downloadImportTemplate(scopeId, accessToken, format)
    expect(file.type.toLowerCase()).toBe(type.toLowerCase())
    expect([...new Uint8Array(await file.arrayBuffer())]).toEqual([...bytes])
    expectRequest(`/api/scopes/${scopeId}/import-template${format ? '?format=' + format : ''}`, 'GET')
  })

  it('[AC-24] 模板下载被拒时保留 JSON 错误和请求标识', async () => {
    const failure = { code: 'FORBIDDEN', message: '权限不足', requestId: 'template-denied', issues: [] }
    fetchMock.mockResolvedValueOnce(Response.json(failure, { status: 403 }))
    await expect(downloadImportTemplate(scopeId, accessToken)).rejects.toMatchObject({ status: 403, ...failure })
  })

  it.each([() => Response.json({}), () => new Response(null, { status: 204 })])(
    '[AC-02] 成功响应缺少模板文件时显式失败', async response => {
      fetchMock.mockResolvedValueOnce(response())
      await expect(downloadImportTemplate(scopeId, accessToken)).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
    },
  )

  it('[AC-27] 读取本批列映射保留重名列的位置和获准示例', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(mapping))
    await expect(getImportMapping(scopeId, batchId, accessToken)).resolves.toEqual(mapping)
    expectRequest(`${collection}/${batchId}/mapping`, 'GET')
  })

  it('[AC-27] 保存整组列选择仅发送目标、位置及识别依据，采用服务端修订号', async () => {
    const revision = '9007199254740993'
    const columns = [
      { sourceIndex: 1, targetField: 'companyName', sampleValues: ['不应回传'] },
      { sourceIndex: 2, targetField: 'jobTitle' },
      { sourceIndex: 3, targetField: 'sourceChannel' },
      { sourceIndex: 4, targetField: 'region' },
      { sourceIndex: 5, targetField: null },
      { sourceIndex: 6, targetField: null },
      { sourceIndex: 7, targetField: 'sourcePublicationNumber', identityBasis: '合成授权交付表第 7 列的字段说明：每次招聘发布分配独立且不复用的编号' },
    ] as const
    const request = { revision, columns: [...columns] }
    const names = ['企业名称', '招聘职位', '来源渠道', '地点', '地点', '证券代码', '岗位编码']
    const result = { batchId, revision: '9007199254740994', columns: columns.map((col, i) => ({
      sourceIndex: col.sourceIndex, sourceName: names[i], targetField: col.targetField, confirmed: true,
      matchMethod: ['SAME_NAME', 'MANUAL', 'SAME_NAME', 'MANUAL', 'UNMATCHED', 'UNMATCHED', 'MANUAL'][i],
      sampleValues: [],
    })) }
    fetchMock.mockResolvedValueOnce(Response.json(result))
    await expect(saveImportMapping(scopeId, batchId, request, accessToken)).resolves.toEqual(result)
    const sent = expectRequest(`${collection}/${batchId}/mapping`, 'PUT')
    expect(new Headers(sent?.headers).get('Content-Type')).toBe('application/json')
    expect(JSON.parse(String(sent?.body))).toEqual({
      revision, columns: [{ sourceIndex: 1, targetField: 'companyName' }, ...columns.slice(1)],
    })
  })

  it('[AC-27] 重传预览使用原文件与字符串修订号，保留预览回执', async () => {
    const file = new File(['合成样本'], 'aliases.csv')
    const revision = '9007199254740993'
    const ready = { ...batch.ready, revision: '9007199254740994' }
    fetchMock.mockResolvedValueOnce(Response.json(ready))
    await expect(previewImportBatch(scopeId, batchId, file, revision, accessToken)).resolves.toEqual(ready)
    const sent = expectRequest(`${collection}/${batchId}/preview`, 'POST')
    const form = sent?.body as FormData
    expect([...form.keys()].sort()).toEqual(['file', 'revision'])
    expect(form.get('file')).toBe(file)
    expect(form.get('revision')).toBe(revision)
    expect(new Headers(sent?.headers).has('Content-Type')).toBe(false)
  })

  it('[AC-27] 重复目标保留各冲突源列的位置和目标', async () => {
    fetchMock.mockResolvedValueOnce(Response.json(duplicateTarget, { status: 422 }))
    await expect(saveImportMapping(scopeId, batchId, { revision: '1', columns: [
      { sourceIndex: 1, targetField: 'region' }, { sourceIndex: 2, targetField: 'workCity' },
      { sourceIndex: 3, targetField: 'region' }, { sourceIndex: 4, targetField: 'workCity' },
    ] }, accessToken)).rejects.toMatchObject({ status: 422, ...duplicateTarget })
  })

  it.each([
    [422, missingMapping],
    [422, issue.rejectedTemplate],
    [409, { ...issue.staleRevision, code: 'FILE_MISMATCH' }],
    [409, issue.staleRevision],
  ] as const)('[AC-28] 预览失败保留 $1.code 及服务端问题位置', async (status, error) => {
    fetchMock.mockResolvedValueOnce(Response.json(error, { status }))
    await expect(previewImportBatch(scopeId, batchId, new File([], 'standard.csv'), '2', accessToken))
      .rejects.toMatchObject({ status, ...error })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('[AC-28] 待校验时提交保留 PREVIEW_REQUIRED', async () => {
    const error = { ...issue.staleRevision, code: 'PREVIEW_REQUIRED' }
    fetchMock.mockResolvedValueOnce(Response.json(error, { status: 409 }))
    await expect(submitImportBatch(scopeId, batchId, '2', accessToken)).rejects.toMatchObject({ status: 409, ...error })
  })

  it('[AC-31] 读取最近任务和待校验批次保留授权文件名和处理时间', async () => {
    const pending = { ...mappingRequired, fileName: null, status: 'PENDING_VALIDATION', revision: '2' }
    fetchMock.mockResolvedValueOnce(Response.json(recentBatches)).mockResolvedValueOnce(Response.json(pending))
    await expect(listImportBatches(scopeId, pagination, accessToken)).resolves.toEqual(recentBatches)
    await expect(getImportBatch(scopeId, batchId, accessToken)).resolves.toEqual(pending)
  })

  it('[AC-19] 同范围上传已成功文件采用原批次回执', async () => {
    const committed = recentBatches.items[1]
    fetchMock.mockResolvedValueOnce(Response.json(committed))
    await expect(uploadImportBatch(scopeId, new File([], 'standard.csv'), accessToken)).resolves.toEqual(committed)
  })

  it('[AC-29] 行仅保留服务端列明的分析缺项，发布查询保留授权城市、行业和空日期', async () => {
    const fields = { ...analysisRow.fields, workCity: '宁波市', industryCategory: '制造业', headcount: '900719925474099312345' }
    const page = { ...pagination, total: 2, items: [analysisRow, {
      ...analysisRow, rowNumber: 3, fields, missingAnalysisFields: ['skillRequirements', 'publishedOn'],
    }] }
    const publication = { id: '9007199254740993', fields, sources: analysisRow.sources }
    fetchMock.mockResolvedValueOnce(Response.json(page)).mockResolvedValueOnce(Response.json(publication))
    await expect(listImportRows(scopeId, batchId, pagination, accessToken)).resolves.toEqual(page)
    await expect(getPublication(scopeId, publication.id, accessToken)).resolves.toEqual(publication)
  })

  it.each([
    { sourceIndex: 0 }, { sourceName: 1 }, { sampleValues: [null] },
    { targetField: 'unknown' }, { matchMethod: 'unknown' }, { confirmed: 1 },
  ])('[AC-27] 拒绝无效列映射 %j', async invalid => {
    fetchMock.mockResolvedValueOnce(Response.json({ ...mapping, columns: [{ ...mapping.columns[0], ...invalid }] }))
    await expect(getImportMapping(scopeId, batchId, accessToken)).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
  })

  it('[AC-29] 拒绝分析缺项中的非分析字段', async () => {
    fetchMock.mockResolvedValueOnce(Response.json({
      ...pagination, total: 1, items: [{ ...analysisRow, missingAnalysisFields: ['salary'] }],
    }))
    await expect(listImportRows(scopeId, batchId, pagination, accessToken)).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
  })

  it('[AC-02] 拒绝被转为数值的招聘人数差异', async () => {
    const change = { field: 'headcount', previousValue: null, proposedValue: 42, confirmation: null }
    fetchMock.mockResolvedValueOnce(Response.json({
      ...pagination, total: 1, items: [{ ...analysisRow, action: 'UPDATE', changes: [change] }],
    }))
    await expect(listImportRows(scopeId, batchId, pagination, accessToken)).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
  })

  it('[AC-27] 错误响应的源列位置须为从 1 开始的整数', async () => {
    const invalid = { ...duplicateTarget, issues: [{ ...duplicateTarget.issues[0], sourceIndex: 0 }] }
    fetchMock.mockResolvedValueOnce(Response.json(invalid, { status: 422 }))
    await expect(saveImportMapping(scopeId, batchId, { revision: '1', columns: [] }, accessToken))
      .rejects.toMatchObject({ status: 422, code: 'HTTP_ERROR', issues: [] })
  })
})
