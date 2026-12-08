import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import mappingCases from '../../../tests/fixtures/imports/mapping-cases.json' with { type: 'json' }
import baseline from '../../../tests/fixtures/imports/baseline.json' with { type: 'json' }
import type { ImportBatchView, ImportRowView, MappingView } from '../../src/api/types/imports'
import type { Page as ApiPage } from '../../src/api/types/page'
import type { PublicationView } from '../../src/api/types/publications'
import { root, fixturePath, scope, batchApi, publicationApi, analyst, otherScopeAnalyst, teacher,
  environment, loopbackOrigin, importDatabase, gatewayResponse, gatewayStatus, login, upload, batchCount,
  startBatch, target, saveMapping, preview } from './import-support'

const { mysql, resetBaseline, formalSnapshot } = importDatabase('M1')
test.use({ ignoreHTTPSErrors: true })

async function verifyRejection(page: Page, origin: string, format: string) {
  const before = formalSnapshot()
  const created = await startBatch(page, origin, `invalid-100.${format}`)
  await saveMapping(page, origin, created.id)
  const rejection = await preview(page, origin, created.id)
  await gatewayStatus(rejection, 422)
  const { batchId } = await rejection.json()
  // Open the persisted rejection again from recent tasks.
  await page.getByRole('heading', { name: '整批退回' }).waitFor()
  await page.getByRole('link', { name: '返回批次列表' }).click()
  const entry = page.getByRole('row').filter({ has: page.getByRole('link', { name: batchId, exact: true }) })
  await expect(entry).toContainText('整批退回')
  await entry.getByRole('link').click()
  expect(batchId).toMatch(/^\d+$/)
  await expect(page.getByRole('heading', { name: '整批退回' })).toBeVisible()
  await expect(batchCount(page, '生效新增')).toHaveText('0')
  await expect(batchCount(page, '生效更新')).toHaveText('0')
  await expect(batchCount(page, '错误行数')).toHaveText(String(baseline.fixtures['invalid-100'].errors.length))
  const pagination = page.getByRole('navigation', { name: '批次行分页' })
  await expect(pagination).toHaveText(/第 1 \/ 5 页/)
  let currentPage = 1
  for (const problem of baseline.fixtures['invalid-100'].errors) {
    const targetPage = Math.ceil((problem.rowNumber - 1) / 20)
    while (currentPage < targetPage) {
      await pagination.getByRole('button', { name: '下一页' }).click()
      currentPage++
      await expect(pagination.getByText(`第 ${currentPage} / 5 页`, { exact: true })).toBeVisible()
    }
    const row = page.getByRole('row').filter({ has: page.getByRole('rowheader', { name: `第 ${problem.rowNumber} 行`, exact: true }) })
    const issue = row.getByRole('list', { name: '行问题' }).getByRole('listitem')
    await expect(issue).toHaveCount(1)
    await expect(issue).toContainText(`字段 ${problem.fields[0]}`)
    for (const field of problem.fields) await expect(issue).toContainText(field)
    await expect(issue).toContainText(problem.reason)
  }
  expect(mysql('data_db', `SELECT COUNT(*) FROM import_row WHERE batch_id = ${batchId};`))
    .toBe(String(baseline.fixtures['invalid-100'].recordCount))
  expect(formalSnapshot()).toBe(before)
}

async function verifyAccessDenial(page: Page, origin: string, format: string, batchId: string, publicationId: string) {
  for (const account of [teacher, otherScopeAnalyst]) {
    const session = await login(page, origin, account)
    const headers = { Authorization: `Bearer ${session.accessToken}` }
    const file = `valid.${format}`
    const mimeType = format === 'xlsx' ? 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' : 'text/csv'
    const deniedUpload = account === teacher ? await upload(page, origin, file)
      : await page.request.post(`${origin}${batchApi}`, {
        headers, multipart: { file: { name: file, mimeType, buffer: readFileSync(fixturePath(file)) } },
      })
    expect(deniedUpload.status()).toBe(403)
    expect(await deniedUpload.json()).toEqual({
      code: 'FORBIDDEN', issues: [], message: expect.any(String), requestId: expect.any(String),
    })
    if (account === teacher) {
      await expect(page.getByText('权限不足，无法上传文件')).toBeVisible()
      const listed = gatewayResponse(page, origin, publicationApi, 'GET')
      await page.getByRole('link', { name: '查看招聘发布' }).click()
      await gatewayStatus(await listed, 403)
      const publications = page.getByRole('region', { name: '招聘发布', exact: true })
      await expect(publications.getByRole('alert')).toContainText('权限不足')
      await expect(publications.getByText('数据分析助理')).toHaveCount(0)
    }
    for (const path of [
      `${batchApi}?page=1&size=20`, `${batchApi}/${batchId}`, `${batchApi}/${batchId}/mapping`,
      `${publicationApi}?page=1&size=20`, `${publicationApi}/${publicationId}`,
    ]) {
      const denial = await page.request.get(`${origin}${path}`, { headers })
      expect(denial.status(), `${account.role} ${path}`).toBe(403)
      const body = await denial.json()
      expect(body).toEqual({ code: 'FORBIDDEN', issues: [], message: expect.any(String), requestId: expect.any(String) })
      expect(body.message).not.toMatch(/合成企业|合成招聘公告|数据分析助理/)
    }
  }
}

// Verifies: [AC-27] [AC-28]. A rejected save preserves the server mapping and all selected positions.
async function correctAliasMapping(page: Page, origin: string, batch: ImportBatchView, token: string) {
  const headers = { Authorization: `Bearer ${token}` }
  const path = `${batchApi}/${batch.id}/mapping`
  const original = await (await page.request.get(origin + path, { headers })).json()
  await target(page, 9).selectOption('region')
  await target(page, 10).selectOption('region')
  const duplicate = gatewayResponse(page, origin, path, 'PUT')
  await page.getByRole('button', { name: '保存映射' }).click()
  const response = await duplicate
  await gatewayStatus(response, 422)
  expect((await response.json()).issues.map((issue: { sourceIndex: number }) => issue.sourceIndex)).toEqual([9, 10])
  expect(await (await page.request.get(origin + path, { headers })).json()).toEqual(original)
  await expect(page.getByRole('combobox').and(page.locator('[aria-invalid=true]'))).toHaveCount(2)
  for (const index of [9, 10]) await expect(target(page, index)).toHaveValue('region')
  for (const col of mappingCases.columns.aliases) {
    await target(page, col.sourceIndex).selectOption(col.sourceIndex === 3 || col.targetField === null
      ? { label: '跳过' } : col.targetField)
  }
  const incomplete = await saveMapping(page, origin, batch.id)
  const missing = await preview(page, origin, batch.id)
  await gatewayStatus(missing, 422)
  expect(await missing.json()).toMatchObject({ code: 'MISSING_REQUIRED_MAPPING', issues: [{ field: 'sourceChannel' }] })
  await expect(page.getByRole('alert')).toContainText('缺少来源渠道映射')
  const blocked = await page.request.post(`${origin}${batchApi}/${batch.id}/submit`, { headers, data: { revision: incomplete.revision } })
  expect(blocked.status()).toBe(409)
  expect(await blocked.json()).toMatchObject({ code: 'PREVIEW_REQUIRED' })
  expect(formalSnapshot()).toBe('')
  await target(page, 3).selectOption('sourceChannel')
}

// Verifies: [AC-02] [AC-18] [AC-25] [AC-27] [AC-28] [AC-29] [AC-31]
test('新版 M1 四次独立校验、提交、最近任务和发布查询', async ({ page, baseURL }) => {
  test.setTimeout(240_000)
  const origin = loopbackOrigin(baseURL, 'https:')
  const results = []
  let lastId = ''
  for (const format of ['xlsx', 'csv']) {
    for (const kind of ['standard', 'aliases'] as const) {
      const filename = `${kind}.${format}`
      results.push(await test.step(filename, async () => {
        resetBaseline()
        expect(formalSnapshot()).toBe('')
        const session = await login(page, origin)
        const download = page.waitForEvent('download')
        await page.getByRole('button', { name: `下载 ${format.toUpperCase()} 模板` }).click()
        expect((await download).suggestedFilename()).toBe(`import-template.${format}`)
        const created = await startBatch(page, origin, filename)
        if (kind === 'aliases') await correctAliasMapping(page, origin, created, session.accessToken)
        const saved = await saveMapping(page, origin, created.id)
        expect(saved.columns.map(({sourceIndex, sourceName, targetField}) => ({sourceIndex, sourceName, targetField})))
          .toEqual(mappingCases.columns[kind])
        const queriedRows = gatewayResponse(page, origin, `${batchApi}/${created.id}/rows`, 'GET')
        const generated = await preview(page, origin, created.id)
        await gatewayStatus(generated, 200)
        const summary: ImportBatchView = await generated.json()
        expect(summary).toMatchObject({ id: created.id, status: 'READY', counts: { insert: 4, update: 0, skip: 0, errorRows: 0 } })
        const rows: ApiPage<ImportRowView> = await (await queriedRows).json()
        expect(rows.total).toBe(4)
        for (const [i, row] of rows.items.entries()) {
          const expected = mappingCases.rows[i]
          expect(row).toMatchObject({ rowNumber: expected.rowNumber, action: expected.action,
            missingAnalysisFields: expected.missingAnalysisFields, issues: [] })
          expect(row.warnings.map(issue => issue.code)).toEqual(expected.warnings)
          const fields = { ...expected.fields, obtainedAt: new Date(expected.fields.obtainedAt).toISOString().replace('.000Z','Z') }
          expect({ ...row.fields, ...row.sources[0] }).toMatchObject(fields)
        }
        const first = page.getByRole('row').filter({ has: page.getByRole('rowheader', { name: '第 2 行', exact: true }) })
        await expect(first).toContainText('原始发布日期未知')
        await expect(first.getByRole('list', { name: '分析缺项' }).getByRole('listitem')).toHaveCount(4)
        // Reopen the mapping after validation to read the samples selected under the saved targets.
        const read = gatewayResponse(page, origin, `${batchApi}/${created.id}/mapping`, 'GET')
        await page.getByRole('button', { name: '查看或修改映射' }).click()
        const view: MappingView = await (await read).json()
        for (const col of view.columns) {
          const field = col.targetField
          const approved = mappingCases.rows.flatMap(({ fields }) => Object.entries(fields)
            .filter(([key]) => key === field).map(([, value]) => value))
          for (const sample of col.sampleValues) {
            if (field === 'obtainedAt') expect(approved.map(value => Date.parse(value))).toContain(Date.parse(sample))
            else expect(approved).toContain(sample)
          }
          const sourceRow = page.getByRole('row').filter({ has: target(page, col.sourceIndex) })
          await expect(sourceRow.getByRole('cell').first()).toHaveText(col.sampleValues.join('、'))
        }
        for (const [field, sample] of [['jobTitle', '设备工程师'], ['workCity', '宁波市'], ['region', '华东']]) {
          const column = view.columns.find(col => col.targetField === field)!
          expect(column.sampleValues).toContain(sample)
        }
        expect(formalSnapshot()).toBe('')
        const submitted = gatewayResponse(page, origin, `${batchApi}/${created.id}/submit`, 'POST')
        await page.getByRole('button', { name: '提交整批' }).click()
        const done = await submitted
        await gatewayStatus(done, 200)
        const committed: ImportBatchView = await done.json()
        expect(committed).toMatchObject({ id: created.id, status: 'COMMITTED', counts: summary.counts })
        lastId = committed.id
        await page.getByRole('link', { name: '返回批次列表' }).click()
        const entry = page.getByRole('row').filter({ has: page.getByRole('link', { name: committed.id, exact: true }) })
        await expect(entry).toContainText(filename)
        await expect(entry).toContainText('导入成功')
        await expect(entry.locator('time')).toHaveAttribute('datetime', committed.processedAt)
        const resultRows = gatewayResponse(page, origin, `${batchApi}/${created.id}/rows`, 'GET')
        await entry.getByRole('link').click()
        const result: ApiPage<ImportRowView> = await (await resultRows).json()
        const businessRows = (items: ImportRowView[]) => items.map(({publicationId, ...row}) => row)
        expect(businessRows(result.items)).toEqual(businessRows(rows.items))
        const listed = gatewayResponse(page, origin, publicationApi, 'GET')
        await page.getByRole('link', { name: '查看招聘发布' }).click()
        const list: ApiPage<PublicationView> = await (await listed).json()
        expect(list.total).toBe(4)
        const publications = []
        for (const row of result.items) {
          const record = list.items.find(item => item.id === row.publicationId)!
          const loaded = gatewayResponse(page, origin, `${publicationApi}/${record.id}`, 'GET')
          await page.getByRole('button', { name: `查看详情：${record.fields.jobTitle}` }).click()
          const { fields, sources }: PublicationView = await (await loaded).json()
          expect(fields).toMatchObject(row.fields)
          expect(sources).toEqual(row.sources)
          publications.push({ fields, sources })
        }
        const persisted = mysql('data_db', `SELECT JSON_ARRAY(p.company_name,p.job_title,p.work_city,p.industry_category,
          p.published_on,p.headcount,p.region,p.salary,p.skill_requirements,s.obtained_at,s.provenance,s.source_publication_number)
          FROM recruitment_publication p JOIN publication_source s ON s.publication_id=p.id ORDER BY s.\`row_number\`;`)
        expect(persisted.split('\n')).toHaveLength(4)
        if (kind === 'standard') {
          await page.getByRole('link', { name: '返回批次列表' }).click()
          await verifyRejection(page, origin, format)
          const before = formalSnapshot()
          await verifyAccessDenial(page, origin, format, created.id, list.items[0].id)
          expect(formalSnapshot()).toBe(before)
        }
        return { counts: summary.counts, rows: businessRows(rows.items), publications, persisted }
      }))
    }
  }
  for (const result of results.slice(1)) expect(result).toEqual(results[0])

  const vite = loopbackOrigin(environment('M1_VITE_URL'), 'http:')
  await login(page, vite)
  const queried = gatewayResponse(page, vite, `${batchApi}/${lastId}`, 'GET')
  await page.getByRole('link', { name: lastId, exact: true }).click()
  const response = await queried
  await gatewayStatus(response, 200)
  expect(await response.request().headerValue('authorization')).toMatch(/^Bearer \S+$/)
  await expect(page.getByRole('heading', { name: '导入成功', exact: true })).toBeVisible()
  expect((await page.request.post(`${origin}/internal/authorizations/check`)).status()).toBe(404)
})

// Verifies: [AC-28]. A mapped but blank source channel is a row error on the original batch.
// Implements: [AC-28]. The same missing source value must reject both formats.
for (const format of ['xlsx', 'csv'] as const) {
  test(format + ' [AC-28] 来源渠道已映射但第 3 行为空，整批退回且零写入', async ({ page, baseURL }) => {
    const origin = loopbackOrigin(baseURL, 'https:')
    resetBaseline()
    const session = await login(page, origin)
    const csv = readFileSync(fixturePath('aliases.csv'), 'utf8')
    const missingValue = csv.replace('甲公司,采购员,合成招聘公告甲,', '甲公司,采购员,,')
    expect(missingValue).not.toBe(csv)
    const buffer = format === 'csv' ? Buffer.from(missingValue) : execFileSync('python3',
      [root + 'frontend/tests/e2e/review-file.py', format, fixturePath('aliases.xlsx'), '--from-csv'], { input: missingValue })
    const mimeType = format === 'csv' ? 'text/csv' : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
    const batch = await startBatch(page, origin, { name: 'aliases.' + format, mimeType, buffer })
    for (const col of mappingCases.columns.aliases) {
      await target(page, col.sourceIndex).selectOption(col.targetField ?? { label: '跳过' })
    }
    await saveMapping(page, origin, batch.id)
    const rejected = await preview(page, origin, batch.id)
    await gatewayStatus(rejected, 422)
    expect(await rejected.json()).toMatchObject({ batchId: batch.id, issues: expect.arrayContaining([
      expect.objectContaining({ rowNumber: 3, field: 'sourceChannel' }),
    ]) })
    await expect(page.getByRole('heading', { name: '整批退回' })).toBeVisible()
    const bad = page.getByRole('row').filter({ has: page.getByRole('rowheader', { name: '第 3 行', exact: true }) })
    await expect(bad.getByRole('list', { name: '行问题' })).toContainText('来源渠道')
    const headers = { Authorization: `Bearer ${session.accessToken}` }
    const receipt: ImportBatchView = await (await page.request.get(`${origin}${batchApi}/${batch.id}`, { headers })).json()
    const blocked = await page.request.post(`${origin}${batchApi}/${batch.id}/submit`, { headers, data: { revision: receipt.revision } })
    expect(blocked.status()).toBe(422)
    expect(formalSnapshot()).toBe('')
  })

  // Verifies: [AC-29] [AC-31]. Exercise V006 receipts with the data backfill from the actual V007 migration.
}

test('[AC-31] 最近任务可回查历史成功与退回批次', async ({ page, baseURL }) => {
  resetBaseline()
  mysql('data_db', readFileSync(`${root}backend/data-service/src/test/resources/fixtures/v006_batches.sql`, 'utf8'))
  const migration = readFileSync(`${root}backend/data-service/src/main/resources/db/migration/V007__batch_column_mapping.sql`, 'utf8')
  const backfill = migration.indexOf('START TRANSACTION;')
  expect(backfill).toBeGreaterThan(0)
  mysql('data_db', migration.slice(backfill))
  await login(page, loopbackOrigin(baseURL, 'https:'))
  for (const [id, status, time, result] of [
    ['10', '导入成功', '2026-11-26T08:10:00Z', '新增'],
    ['12', '整批退回', '2026-11-26T10:01:00Z', '招聘人数须为正整数或留空'],
  ]) {
    const entry = page.getByRole('row').filter({ has: page.getByRole('link', { name: id, exact: true }) })
    await expect(entry).toContainText('未记录')
    await expect(entry).toContainText(status)
    await expect(entry.locator('time')).toHaveAttribute('datetime', time)
    await entry.getByRole('link').click()
    const row = page.getByRole('row').filter({ has: page.getByRole('rowheader', { name: '第 2 行', exact: true }) })
    await expect(row).toContainText(result)
    await expect(row.getByRole('list', { name: '分析缺项' })).toHaveCount(0)
    await page.getByRole('link', { name: '返回批次列表' }).click()
  }
})
