import { execFileSync } from 'node:child_process'
import { expect, test, type Page } from '@playwright/test'
import cases from '../../../tests/fixtures/imports/review-cases.json' with { type: 'json' }
import type { ImportRowView } from '../../src/api/types/imports'
import { root, fixturePath, batchApi, importDatabase, loopbackOrigin, gatewayResponse, gatewayStatus,
  login, upload, batchRow, startBatch, target, saveMapping, preview } from './import-support'

const { mysql, resetBaseline, formalSnapshot } = importDatabase('M2')
test.use({ ignoreHTTPSErrors: true })
type Format = 'csv' | 'xlsx'
type RowName = keyof typeof cases.rows
const columns = { 企业名称: 'companyName', 岗位名称: 'jobTitle', 来源渠道: 'sourceChannel', 取得时间: 'obtainedAt',
  原始链接: 'originalUrl', 出处: 'provenance', 发布编号: 'sourcePublicationNumber', 学历: 'education',
  招聘人数: 'headcount', 地点: 'alternate' } as const

function fileFor(format: Format, names: string[], alternate: string[] = []) {
  const rows = names.map((name, i) => {
    const fields: Record<string, string> = { ...cases.defaults, ...cases.rows[name as RowName], alternate: alternate[i] ?? '' }
    return Object.values(columns).map(field => fields[field] ?? '')
  })
  return { name: 'standard.' + format, mimeType: format === 'csv' ? 'text/csv' : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    buffer: execFileSync('python3', [root + 'frontend/tests/e2e/review-file.py', format, fixturePath('review-cases.xlsx')],
      { input: JSON.stringify([Object.keys(columns), ...rows]) }) }
}

function reset() {
  resetBaseline()
  mysql('data_db', "UPDATE scope_source_policy SET retain_fields=JSON_ARRAY_APPEND(retain_fields,'$','confirmationBasis'), " +
    "display_fields=JSON_ARRAY_APPEND(display_fields,'$','confirmationBasis') WHERE scope_id=101 AND source_id=201")
}

function identities() {
  return mysql('data_db', 'SELECT JSON_ARRAY(kind,HEX(identifier_digest),publication_id) FROM publication_identifier ORDER BY kind,identifier_digest')
}
function snapshot() {
  return [formalSnapshot(), identities(),
    mysql('data_db', 'SELECT JSON_ARRAY(publication_id,field_code,evidence_id) FROM publication_field_source ORDER BY publication_id,field_code'),
    mysql('data_db', 'SELECT JSON_ARRAY(batch_id,HEX(file_digest)) FROM successful_import ORDER BY batch_id')]
}

async function submit(page: Page, origin: string, id: string, status = 200) {
  const pending = gatewayResponse(page, origin, batchApi + '/' + id + '/submit', 'POST')
  await page.getByRole('button', { name: '提交整批' }).click()
  const response = await pending
  await gatewayStatus(response, status)
  return response.json()
}

async function generate(page: Page, origin: string, input: ReturnType<typeof fileFor>, status = 200) {
  const batch = await startBatch(page, origin, input)
  await saveMapping(page, origin, batch.id)
  const response = await preview(page, origin, batch.id)
  await gatewayStatus(response, status)
  return { batch, result: await response.json() }
}

async function seed(page: Page, origin: string, format: Format, names: string[]) {
  const { batch } = await generate(page, origin, fileFor(format, names))
  await submit(page, origin, batch.id)
  await expect(page.getByRole('heading', { name: '导入成功' })).toBeVisible()
  await page.getByRole('link', { name: '返回批次列表' }).click()
}

async function saveReview(page: Page, origin: string, id: string) {
  const response = gatewayResponse(page, origin, batchApi + '/' + id + '/confirmations', 'PUT')
  await page.getByRole('button', { name: '保存本页核验' }).click()
  const saved = await response
  await gatewayStatus(saved, 200)
  return saved.json()
}

async function rows(page: Page, origin: string, id: string, token: string): Promise<ImportRowView[]> {
  const response = await page.request.get(origin + batchApi + '/' + id + '/rows?page=1&size=100',
    { headers: { Authorization: 'Bearer ' + token } })
  expect(response.status()).toBe(200)
  return (await response.json()).items
}

async function expectReviewedPublication(page: Page, headcount: string) {
  await page.getByRole('link', { name: '查看招聘发布' }).click()
  await page.getByRole('button', { name: '查看详情：数据分析助理', exact: true }).click()
  const detail = page.getByRole('region', { name: '招聘发布详情', exact: true })
  await expect(detail).toContainText(cases.rows.first.sourcePublicationNumber)
  await expect(detail.getByText('招聘人数', { exact: true }).locator('+ dd')).toHaveText(headcount)
  await expect(detail.getByText('学历', { exact: true }).locator('+ dd')).toHaveText(cases.rows.first.education)
}

interface Scenario {
  specIds: string[]
  files: Record<string, string[]>
  uploads: { file: string; previewStatus?: string; rowActions: (string | null)[]; resultStatus: string; originalBatch?: boolean;
    changes?: { rowNumber: number; field: string; previousValue: string | null; proposedValue: string; basis?: string }[]
    warnings?: { code: string; rowNumber: number }[]
    issues?: { code?: string; rowNumber: number; field?: string; fields?: string[]; message?: string }[] }[]
  formalBefore: { row: string }[]
  formalAfter: { row: string; fields?: Record<string, string | null> }[]
}

// Implements: [AC-19] [AC-20] [AC-21] [AC-22] [AC-26]. Each format and case starts with independent grants and databases.
for (const format of ['xlsx', 'csv'] as const) {
  for (const [name, scenario] of Object.entries<Scenario>(cases.cases)) {
    test(scenario.specIds.join('/') + ' ' + name + ' · ' + format, async ({ page, baseURL }) => {
      test.setTimeout(90000)
      reset()
      const origin = loopbackOrigin(baseURL, 'https:')
      const session = await login(page, origin)
      if (scenario.formalBefore.length) await seed(page, origin, format, scenario.formalBefore.map(item => item.row))
      const input = Object.fromEntries(Object.entries(scenario.files).map(([key, names]) => [key, fileFor(format, names)]))
      let firstId = ''
      for (const step of scenario.uploads) {
        const before = snapshot()
        if (step.originalBatch) {
          const replay = await upload(page, origin, input[step.file])
          await gatewayStatus(replay, 200)
          expect((await replay.json()).id).toBe(firstId)
          await expect(page.getByRole('heading', { name: '导入成功' })).toBeVisible()
          expect(snapshot()).toEqual(before)
          break
        }
        const rejectedPreview = step.previewStatus === 'REJECTED'
        const { batch, result } = await generate(page, origin, input[step.file], rejectedPreview ? 422 : 200)
        if (!firstId) firstId = batch.id
        else expect(batch.id).not.toBe(firstId)
        expect(rejectedPreview ? result.batchId : result.id).toBe(batch.id)
        if (!rejectedPreview) expect(result.status).toBe(step.previewStatus)
        const previewRows = await rows(page, origin, batch.id, session.accessToken)
        expect(previewRows.map(row => row.action)).toEqual(step.rowActions)
        for (const warning of step.warnings ?? []) {
          const actual = previewRows.flatMap(r => r.warnings).find(w => w.code === warning.code && w.rowNumber === warning.rowNumber)
          expect(actual).toBeDefined()
          await expect(batchRow(page, warning.rowNumber)).toContainText(actual!.message)
        }
        for (const change of step.changes ?? []) {
          const diff = previewRows.find(r => r.rowNumber === change.rowNumber)?.changes.find(c => c.field === change.field)
          expect(diff).toMatchObject({ previousValue: change.previousValue, proposedValue: change.proposedValue, confirmation: null })
          if (change.basis) {
            const label = change.field === 'headcount' ? '招聘人数' : '学历'
            await page.getByLabel('第 ' + change.rowNumber + ' 行' + label + '核验依据').fill(change.basis)
            expect((await saveReview(page, origin, batch.id)).status).toBe('READY')
          }
        }
        if (!rejectedPreview) {
          const receipt = await submit(page, origin, batch.id, step.resultStatus === 'REJECTED' ? 422 : 200)
          expect(receipt.id ?? receipt.batchId).toBe(batch.id)
        }
        if (step.resultStatus === 'REJECTED') {
          await expect(page.getByRole('heading', { name: '整批退回' })).toBeVisible()
          expect(snapshot()).toEqual(before)
          const issues = (await rows(page, origin, batch.id, session.accessToken)).flatMap(r => r.issues)
          for (const expected of step.issues ?? []) {
            for (const field of expected.fields ?? [expected.field]) {
              const actual = issues.find(i => i.rowNumber === expected.rowNumber && i.field === field)
              expect(actual).toBeDefined()
              if (expected.code) expect(actual!.code).toBe(expected.code)
              await expect(batchRow(page, expected.rowNumber).getByRole('list', { name: '行问题' })).toContainText(actual!.message)
            }
          }
        } else {
          await expect(page.getByRole('heading', { name: '导入成功' })).toBeVisible()
          for (const change of step.changes ?? []) {
            await expect(page.getByText('核验依据 ' + change.basis, { exact: true })).toBeVisible()
          }
          if (step.rowActions.every(action => action === 'SKIP')) {
            expect(identities()).toBe(before[1])
            for (const row of previewRows) {
              await expect(batchRow(page, row.rowNumber).getByRole('cell', { name: '跳过', exact: true })).toBeVisible()
            }
          }
          if (name === 'missing-and-distinct-identifiers') {
            for (const [i, key] of scenario.files[step.file].entries()) {
              const row = batchRow(page, i + 2)
              const fields = cases.rows[key as RowName]
              await expect(row.getByRole('cell', { name: '新增', exact: true })).toBeVisible()
              await expect(row).toContainText(fields.provenance)
              if ('sourcePublicationNumber' in fields) await expect(row).toContainText(fields.sourcePublicationNumber)
            }
            await page.getByRole('link', { name: '查看招聘发布' }).click()
            await expect(page.getByRole('button', { name: '查看详情：数据分析助理', exact: true })).toHaveCount(2)
            await expect(page.getByRole('button', { name: '查看详情：数据整理助理', exact: true })).toHaveCount(1)
          }
          if (name === 'confirmed-headcount') await expectReviewedPublication(page, cases.rows.headcountChange.headcount)
        }
        await page.getByRole('link', { name: '返回批次列表' }).click()
      }
      const formal = mysql('data_db', 'SELECT JSON_ARRAY(company_name,headcount,education) FROM recruitment_publication ORDER BY id')
      const expected = scenario.formalAfter.map(({ row, fields }) => {
        const value: Record<string, string | null> = { ...cases.rows[row as RowName], ...fields }
        return JSON.stringify([value.companyName, value.headcount ?? null, value.education ?? null])
      })
      expect(formal.split('\n').filter(Boolean).map(line => JSON.stringify(JSON.parse(line))).sort()).toEqual(expected.sort())
    })
  }

  test('AC-23 已有发布被另一会话修改，旧预览整批退回并保留生效人数 · ' + format, async ({ page, browser, baseURL }) => {
    reset()
    const origin = loopbackOrigin(baseURL, 'https:')
    await login(page, origin)
    await seed(page, origin, format, ['first'])
    const stale = await generate(page, origin, fileFor(format, ['headcountChange']))
    const evidence = '第 2 行招聘人数核验依据'
    await page.getByLabel(evidence, { exact: true }).fill('核对第一次人数勘误')
    await saveReview(page, origin, stale.batch.id)
    await expect(page.getByRole('heading', { name: '可提交' })).toBeVisible()

    const other = await browser.newContext({ ignoreHTTPSErrors: true })
    try {
      const winner = await other.newPage()
      await login(winner, origin)
      const update = await generate(winner, origin, fileFor(format, ['competingHeadcount']))
      await winner.getByLabel(evidence, { exact: true }).fill('核对第二次人数勘误')
      await saveReview(winner, origin, update.batch.id)
      await submit(winner, origin, update.batch.id)
      await expect(winner.getByRole('heading', { name: '导入成功' })).toBeVisible()

      const before = snapshot()
      expect(await submit(page, origin, stale.batch.id, 409)).toMatchObject({ code: 'PREVIEW_STALE' })
      await expect(page.getByRole('heading', { name: '整批退回' })).toBeVisible()
      await expect(page.getByRole('alert')).toContainText('预览已过期，请重新预览并核对')
      await expect(page.getByRole('link', { name: '重新上传并预览' })).toBeVisible()
      expect(snapshot()).toEqual(before)

      await expectReviewedPublication(winner, cases.rows.competingHeadcount.headcount)
    } finally {
      await other.close()
    }
  })

  // Implements: [AC-21] [AC-22] [AC-30]. Change only one row's provenance and compare the other confirmation exactly.
  test('AC-30 同批修改映射，旧修订禁提，按出处逐项沿用或重核 · ' + format, async ({ page, context, baseURL }) => {
    test.setTimeout(90000)
    reset()
    const origin = loopbackOrigin(baseURL, 'https:')
    const session = await login(page, origin)
    await seed(page, origin, format, ['first', 'educationMissing'])
    const before = snapshot()
    const unchanged = cases.rows.educationSupplemented.provenance
    const { batch } = await generate(page, origin, fileFor(format, ['headcountChange', 'educationSupplemented'], ['另一处人数勘误', unchanged]))
    const id = batch.id
    const count = page.getByLabel('第 2 行招聘人数核验依据')
    const education = page.getByLabel('第 3 行学历核验依据')
    await count.fill('初次核对人数')
    await education.fill('核对学历补录')
    await saveReview(page, origin, id)
    const prior = await rows(page, origin, id, session.accessToken)
    const old = await context.newPage()
    await login(old, origin)
    await old.getByRole('link', { name: id, exact: true }).click()
    await expect(old.getByRole('button', { name: '提交整批' })).toBeEnabled()

    await page.getByRole('button', { name: '查看或修改映射' }).click()
    await target(page, 6).selectOption({ label: '跳过' })
    await target(page, 10).selectOption('provenance')
    await saveMapping(page, origin, id)
    expect((await submit(old, origin, id, 409)).code).toBe('BATCH_REVISION_CONFLICT')
    await old.getByRole('button', { name: '刷新批次' }).click()
    await expect(old.getByRole('heading', { name: '待校验' })).toBeVisible()
    await old.close()
    const rebuilt = await preview(page, origin, id)
    await gatewayStatus(rebuilt, 200)
    expect(await rebuilt.json()).toMatchObject({ id, status: 'REVIEW_REQUIRED' })
    const current = await rows(page, origin, id, session.accessToken)
    expect(current[0].sources[0].provenance).toBe('另一处人数勘误')
    expect(current[0].changes[0].confirmation).toBeNull()
    expect(current[1].changes).toEqual(prior[1].changes)
    await expect(education).toHaveValue('核对学历补录')
    await expect(count).toHaveValue('')
    expect(snapshot()).toEqual(before)
    await count.fill('按新出处复核人数')
    await saveReview(page, origin, id)
    expect((await submit(page, origin, id)).status).toBe('COMMITTED')
    const final = await rows(page, origin, id, session.accessToken)
    expect(final[1].changes).toEqual(prior[1].changes)
    expect(final[0].changes[0].confirmation?.basis).toBe('按新出处复核人数')
    expect(identities()).toBe(before[1])
    expect(mysql('data_db', 'SELECT CONCAT(headcount,education) FROM recruitment_publication ORDER BY id')).toBe('5本科\n3本科')
  })
}
