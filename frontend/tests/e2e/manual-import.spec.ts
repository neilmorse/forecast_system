import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { expect, test, type Page, type Response } from '@playwright/test'
import baseline from '../../../tests/fixtures/imports/baseline.json' with { type: 'json' }
import type { ImportBatchView, ImportRowView } from '../../src/api/types/imports'
import type { Page as ApiPage } from '../../src/api/types/page'
import type { PublicationView } from '../../src/api/types/publications'
import type { LoginResponse } from '../../src/api/types/session'

const root = fileURLToPath(new URL('../../../', import.meta.url))
const fixturePath = (name: string) => `${root}tests/fixtures/imports/${name}`
const scope = `/scopes/${baseline.fixtures.valid.scopeId}`
const batchApi = `/api${scope}/import-batches`
const publicationApi = `/api${scope}/recruitment-publications`
const [analyst, otherScopeAnalyst, teacher] = baseline.user_db.accounts

test.use({ ignoreHTTPSErrors: true }) // The isolated Nginx instance uses a synthetic certificate.

function environment(name: string): string {
  const value = process.env[name]
  if (!value) throw new Error(`M1 验收缺少环境变量 ${name}`)
  return value
}

function loopbackOrigin(value: string | undefined, protocol: 'https:' | 'http:'): string {
  const url = new URL(value ?? '')
  if (url.protocol !== protocol || !['localhost', '127.0.0.1'].includes(url.hostname) || url.href !== `${url.origin}/`) {
    throw new Error('M1 验收须使用本机独立联调入口')
  }
  return url.origin
}

function mysql(database: 'user_db' | 'data_db', sql: string): string {
  const project = environment('M1_COMPOSE_PROJECT')
  if (!/^forcast-m1-[a-z0-9]+$/.test(project)) throw new Error('M1 验收须使用独立的 forcast-m1-* Compose 项目')
  const [user, password] = database === 'user_db'
    ? ['user_service', 'USER_DB_PASSWORD'] : ['data_service', 'DATA_DB_PASSWORD']
  return execFileSync('docker', [
    'compose', '-p', project, '-f', `${root}deploy/compose.yaml`, 'exec', '-T', 'mysql', 'sh', '-ec',
    `export MYSQL_PWD="$${password}"; exec mysql -h 127.0.0.1 -u "$1" -D "$2" --default-character-set=utf8mb4 -NBr`,
    'mysql', user, database,
  ], { input: sql, encoding: 'utf8' }).trimEnd()
}

// Verifies: [AC-02] [AC-18] [AC-25]. Each format starts with independent synthetic grants and empty business tables.
function resetBaseline() {
  const hashes = baseline.user_db.accounts.map(({ passwordEnv }) => {
    const hash = environment(`${passwordEnv}_HASH`)
    if (!/^\{bcrypt\}\$2[aby]\$\d{2}\$[A-Za-z0-9./]{53}$/.test(hash)) throw new Error('M1 合成账号需要 BCrypt 哈希')
    return hash
  })
  const accounts = readFileSync(`${root}backend/user-service/src/test/resources/fixtures/accounts.sql`, 'utf8')
  const sources = readFileSync(`${root}backend/data-service/src/test/resources/fixtures/scopes.sql`, 'utf8')
  mysql('user_db', `START TRANSACTION;
    DELETE FROM revoked_token; DELETE FROM scope_grant; DELETE FROM user_role;
    DELETE FROM user_account; DELETE FROM auth_scope;
    SET @analyst_a_password_hash = '${hashes[0]}', @analyst_b_password_hash = '${hashes[1]}',
      @teacher_a_password_hash = '${hashes[2]}';
    ${accounts}
    COMMIT;`)
  mysql('data_db', `START TRANSACTION;
    DELETE FROM publication_source; DELETE FROM import_row; DELETE FROM import_batch;
    DELETE FROM recruitment_publication; DELETE FROM scope_source_policy;
    DELETE FROM source_channel; DELETE FROM scope_control;
    ${sources.replace('START TRANSACTION;', '')}`)
  expect(mysql('user_db', 'SELECT COUNT(*) FROM scope_grant; SELECT COUNT(*) FROM revoked_token;')).toBe('3\n0')
  expect(mysql('data_db', 'SELECT COUNT(*) FROM import_batch;')).toBe('0')
}

// Verifies: [AC-18] [INV-07]. Compare all persisted values in both formal tables around rejection.
function formalSnapshot(): string {
  return mysql('data_db', `
    SELECT JSON_ARRAY(id, scope_id, company_name, job_title, published_on, headcount, region, education,
      experience, salary, description_excerpt, skill_requirements, tool_requirements, engineering_capabilities,
      effective_at, record_version, HEX(name_digest)) FROM recruitment_publication ORDER BY id;
    SELECT JSON_ARRAY(id, scope_id, publication_id, source_id, batch_id, \`row_number\`, obtained_at,
      source_publication_number, original_url, provenance) FROM publication_source ORDER BY id;`)
}

function gatewayResponse(page: Page, origin: string, path: string, method: string) {
  return page.waitForResponse((response) => {
    const url = new URL(response.url())
    return url.origin === origin && url.pathname === path && response.request().method() === method
  })
}

async function gatewayStatus(response: Response, status: number) {
  expect(response.status()).toBe(status)
  expect(await response.headerValue('x-request-id')).toBeTruthy()
}

async function login(page: Page, origin: string, account = analyst): Promise<LoginResponse> {
  await page.goto(`${origin}/login`)
  await page.getByLabel('用户名').fill(account.username)
  await page.getByLabel('密码').fill(environment(account.passwordEnv))
  const loggedIn = gatewayResponse(page, origin, '/api/session', 'POST')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  const response = await loggedIn
  await gatewayStatus(response, 200)
  const session: LoginResponse = await response.json()
  expect(session.session.userId).toBe(String(account.id))
  expect(session.session.scopes.map(({ id }) => Number(id))).toEqual(account.scopeIds)
  await page.getByLabel('授权范围', { exact: true }).selectOption(String(account.scopeIds[0]))
  await page.getByRole('button', { name: '进入范围' }).click()
  await expect(page.getByRole('heading', { name: '导入批次' })).toBeVisible()
  return session
}

async function upload(page: Page, origin: string, file: string) {
  await page.locator('input[type=file]').setInputFiles(fixturePath(file))
  const uploaded = gatewayResponse(page, origin, batchApi, 'POST')
  await page.getByRole('button', { name: '上传并预览' }).click()
  return uploaded
}

function batchCount(page: Page, label: string) {
  return page.locator('dl[aria-label="批次计数"] > div').filter({ hasText: label }).locator('dd')
}

async function verifyRejection(page: Page, origin: string, format: string) {
  const before = formalSnapshot()
  const rejection = await upload(page, origin, `invalid-100.${format}`)
  await gatewayStatus(rejection, 422)
  const { batchId } = await rejection.json()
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
    const issue = row.getByRole('listitem')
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
      `${batchApi}?page=1&size=20`, `${batchApi}/${batchId}`,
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

// Verifies: [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [INV-01] [INV-07]
test('[AC-02][AC-18][AC-25] M1 Excel 与 CSV 同源验收及 Vite 网关复验', async ({ page, baseURL }) => {
  test.setTimeout(120_000)
  const origin = loopbackOrigin(baseURL, 'https:')
  const viteOrigin = loopbackOrigin(environment('M1_VITE_URL'), 'http:')
  const results = []
  for (const format of ['xlsx', 'csv']) {
    results.push(await test.step(`${format} 独立重置双库、校验、整批生效和权限拒绝`, async () => {
      resetBaseline()
      expect(formalSnapshot()).toBe('')
      await login(page, origin)
      const previewResponse = await upload(page, origin, `valid.${format}`)
      await gatewayStatus(previewResponse, 201)
      const preview: ImportBatchView = await previewResponse.json()
      expect(preview.status).toBe('READY')
      expect(preview.counts).toEqual({ insert: baseline.fixtures.valid.recordCount, update: 0, skip: 0, warningRows: 0, errorRows: 0 })
      await expect(page.getByRole('heading', { name: '可提交' })).toBeVisible()
      await expect(batchCount(page, '拟新增')).toHaveText(String(baseline.fixtures.valid.recordCount))
      const unknownRow = page.getByRole('row').filter({ hasText: `第 ${baseline.fixtures.valid.unknownRowNumber} 行` })
      for (const field of baseline.fixtures.valid.unknownFields) await expect(unknownRow).toContainText(`${field}未知`)
      expect(formalSnapshot()).toBe('')

      const submitted = gatewayResponse(page, origin, `${batchApi}/${preview.id}/submit`, 'POST')
      await page.getByRole('button', { name: '提交整批' }).click()
      const submitResponse = await submitted
      await gatewayStatus(submitResponse, 200)
      const committed: ImportBatchView = await submitResponse.json()
      expect(committed.status).toBe('COMMITTED')
      expect(committed.counts).toEqual(preview.counts)
      await expect(page.getByRole('heading', { name: '已生效', exact: true })).toBeVisible()
      await expect(batchCount(page, '生效新增')).toHaveText('2')
      await page.getByRole('link', { name: '返回批次列表' }).click()
      const batch = page.getByRole('link', { name: committed.id, exact: true })
      await expect(batch).toBeVisible()
      const queried = gatewayResponse(page, origin, `${batchApi}/${committed.id}`, 'GET')
      const rows = gatewayResponse(page, origin, `${batchApi}/${committed.id}/rows`, 'GET')
      await batch.click()
      await gatewayStatus(await queried, 200)
      expect(await (await queried).json()).toEqual(committed)
      const batchRows: ApiPage<ImportRowView> = await (await rows).json()
      expect(batchRows.total).toBe(2)

      await page.getByRole('link', { name: '返回批次列表' }).click()
      const listed = gatewayResponse(page, origin, publicationApi, 'GET')
      await page.getByRole('link', { name: '查看招聘发布' }).click()
      await gatewayStatus(await listed, 200)
      const list: ApiPage<PublicationView> = await (await listed).json()
      expect(list.total).toBe(2)
      const publications = []
      for (const [index, title] of ['数据分析助理', '数据整理助理'].entries()) {
        const record = list.items.find(({ fields }) => fields.jobTitle === title)
        expect(record).toBeDefined()
        const loaded = gatewayResponse(page, origin, `${publicationApi}/${record!.id}`, 'GET')
        await page.getByRole('button', { name: `查看详情：${title}` }).click()
        await gatewayStatus(await loaded, 200)
        const { fields, sources }: PublicationView = await (await loaded).json()
        expect(fields).toMatchObject({ jobTitle: title, headcount: index === 0 ? '3' : null, publishedOn: index === 0 ? '2026-11-25' : null })
        expect(sources).toMatchObject([{
          sourceChannel: '合成招聘公告甲', obtainedAt: '2026-11-26T01:30:00Z',
          provenance: `合成招聘公告甲第 ${index + 1} 条`,
        }])
        const details = page.getByRole('region', { name: '招聘发布详情' })
        await expect(details).toContainText(`合成招聘公告甲第 ${index + 1} 条`)
        await expect(details.locator('time')).toHaveText('2026-11-26T01:30:00Z')
        await expect(details).toContainText(`招聘人数${fields.headcount ?? '未知'}`)
        await expect(details).toContainText(`原始发布日期${fields.publishedOn ?? '未知'}`)
        publications.push({ fields, sources })
      }
      const committedSnapshot = formalSnapshot()
      expect(committedSnapshot.split('\n')).toHaveLength(4)
      await page.getByRole('link', { name: '返回批次列表' }).click()
      await verifyRejection(page, origin, format)
      await verifyAccessDenial(page, origin, format, committed.id, list.items[0].id)
      expect(formalSnapshot()).toBe(committedSnapshot)
      expect(mysql('data_db', 'SELECT COUNT(*) FROM import_batch;')).toBe('2')

      return {
        id: committed.id,
        outcome: {
          preview: preview.counts, committed: committed.counts, publications,
          rows: batchRows.items.map(({ rowNumber, action, fields, sources, warnings, issues }) =>
            ({ rowNumber, action, fields, sources, warnings, issues })),
        },
      }
    }))
  }

  const [xlsx, csv] = results
  expect(xlsx.outcome).toEqual(csv.outcome)

  await test.step('Vite 同源登录并经网关查询已生效批次', async () => {
    await login(page, viteOrigin)
    const queried = gatewayResponse(page, viteOrigin, `${batchApi}/${csv.id}`, 'GET')
    await page.getByRole('link', { name: csv.id, exact: true }).click()
    const response = await queried
    await gatewayStatus(response, 200)
    expect(await response.request().headerValue('authorization')).toMatch(/^Bearer \S+$/)
    await expect(page.getByRole('heading', { name: '已生效', exact: true })).toBeVisible()
    const internal = await page.request.post(`${origin}/internal/authorizations/check`)
    expect(internal.status()).toBe(404)
  })
})
