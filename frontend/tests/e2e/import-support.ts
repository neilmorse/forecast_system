import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { expect, type Page, type Response } from '@playwright/test'
import baseline from '../../../tests/fixtures/imports/baseline.json' with { type: 'json' }
import type { ImportBatchView, MappingView } from '../../src/api/types/imports'
import type { LoginResponse } from '../../src/api/types/session'

export const root = fileURLToPath(new URL('../../../', import.meta.url))
export const fixturePath = (name: string) => `${root}tests/fixtures/imports/${name}`
export const scope = `/scopes/${baseline.fixtures.valid.scopeId}`
export const batchApi = `/api${scope}/import-batches`
export const publicationApi = `/api${scope}/recruitment-publications`
export const [analyst, otherScopeAnalyst, teacher] = baseline.user_db.accounts

export function environment(name: string): string {
  const value = process.env[name]
  if (!value) throw new Error(`导入验收缺少环境变量 ${name}`)
  return value
}

export function loopbackOrigin(value: string | undefined, protocol: 'https:' | 'http:'): string {
  const url = new URL(value ?? '')
  if (url.protocol !== protocol || !['localhost', '127.0.0.1'].includes(url.hostname) || url.href !== `${url.origin}/`) {
    throw new Error('导入验收须使用本机独立联调入口')
  }
  return url.origin
}

// T110 runs the three milestones serially against the same disposable M3 stack.
export function importDatabase(milestone: 'M1' | 'M2' | 'M3') {
  const active = process.env.M3_COMPOSE_PROJECT ? 'M3' : milestone
  function project() {
    const name = environment(`${active}_COMPOSE_PROJECT`)
    if (!new RegExp(`^forcast-${active.toLowerCase()}-[a-z0-9]+$`).test(name)) throw new Error('导入验收须使用对应里程碑的独立 Compose 项目')
    return name
  }
  function compose(...args: string[]) {
    return execFileSync('docker', ['compose', '-p', project(), '-f', root + 'deploy/compose.yaml', ...args], { encoding: 'utf8' })
  }
  function mysql(database: 'user_db' | 'data_db', sql: string): string {
    const [user, password] = database === 'user_db'
      ? ['user_service', 'USER_DB_PASSWORD'] : ['data_service', 'DATA_DB_PASSWORD']
    return execFileSync('docker', [
      'compose', '-p', project(), '-f', `${root}deploy/compose.yaml`, 'exec', '-T', 'mysql', 'sh', '-ec',
      `export MYSQL_PWD="$${password}"; exec mysql -h 127.0.0.1 -u "$1" -D "$2" --default-character-set=utf8mb4 -NBr`,
      'mysql', user, database,
    ], { input: sql, encoding: 'utf8' }).trimEnd()
  }

  // Verifies: [AC-02] [AC-18] [AC-25]. Each format starts with independent synthetic grants and empty business tables.
  function resetBaseline() {
    if (active === 'M3') compose('exec', '-T', 'redis', 'redis-cli', 'FLUSHDB')
    const hashes = baseline.user_db.accounts.map(({ passwordEnv }) => {
      const hash = environment(`${passwordEnv}_HASH`)
      if (!/^\{bcrypt\}\$2[aby]\$\d{2}\$[A-Za-z0-9./]{53}$/.test(hash)) throw new Error('合成账号需要 BCrypt 哈希')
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
      DELETE FROM import_field_change; DELETE FROM publication_field_source; DELETE FROM publication_identifier;
      DELETE FROM successful_import; DELETE FROM import_column_mapping; DELETE FROM publication_source; DELETE FROM import_row; DELETE FROM import_batch;
      DELETE FROM recruitment_publication; DELETE FROM scope_source_policy;
      DELETE FROM source_channel; DELETE FROM scope_control;
      ${sources.replace('START TRANSACTION;', '')}`)
    expect(mysql('user_db', 'SELECT COUNT(*) FROM scope_grant; SELECT COUNT(*) FROM revoked_token;')).toBe('3\n0')
    expect(mysql('data_db', 'SELECT COUNT(*) FROM import_batch;')).toBe('0')
  }

  // Verifies: [AC-18] [INV-07]. Compare all persisted values in both formal tables around rejection.
  function formalSnapshot(): string {
    return mysql('data_db', `
      SELECT JSON_ARRAY(id, scope_id, company_name, job_title, published_on, headcount, region, work_city, industry_category, education,
        experience, salary, description_excerpt, skill_requirements, tool_requirements, engineering_capabilities,
        effective_at, record_version, HEX(name_digest)) FROM recruitment_publication ORDER BY id;
      SELECT JSON_ARRAY(id, scope_id, publication_id, source_id, batch_id, \`row_number\`, obtained_at,
        source_publication_number, original_url, provenance) FROM publication_source ORDER BY id;`)
  }
  return { mysql, resetBaseline, formalSnapshot, compose }
}

// Inspect only whether the isolated runtime has a credential. Never read its value.
export function verifyModelMode(db: ReturnType<typeof importDatabase>, authorizedRealCall: boolean) {
  const mode = db.compose('exec', '-T', 'ai-service', 'sh', '-c',
    'if [ -n "$TOKEASY_API_KEY" ]; then echo configured; else echo empty; fi').trim()
  if (mode !== (authorizedRealCall ? 'configured' : 'empty')) {
    throw new Error('独立栈的模型凭据状态与本次授权不一致，请核对验收环境')
  }
}

// Additional single-role accounts inherit the synthetic teacher's credential and scope.
export function addRoleAccount(db: ReturnType<typeof importDatabase>, role: 'PROGRAM_LEAD' | 'AUDITOR' | 'SYSTEM_ADMIN') {
  const id = { SYSTEM_ADMIN: 20101, AUDITOR: 20102, PROGRAM_LEAD: 20103 }[role]
  const username = teacher.username + '-' + role.toLowerCase()
  db.mysql('user_db', `INSERT INTO user_account(id,username,password_hash,status)
    SELECT ${id},'${username}',password_hash,'ACTIVE' FROM user_account WHERE id=${teacher.id};
    INSERT INTO user_role VALUES (${id},'${role}'); INSERT INTO scope_grant VALUES (${id},101)`)
  return { ...teacher, id, username, role }
}

export function gatewayResponse(page: Page, origin: string, path: string, method: string) {
  return page.waitForResponse((response) => {
    const url = new URL(response.url())
    return url.origin === origin && url.pathname === path && response.request().method() === method
  })
}

export async function gatewayStatus(response: Response, status: number) {
  expect(response.status()).toBe(status)
  expect(await response.headerValue('x-request-id')).toBeTruthy()
}

export async function submitLogin(page: Page, origin: string, account = analyst): Promise<LoginResponse> {
  await page.getByLabel('用户名').fill(account.username)
  await page.getByLabel('密码').fill(environment(account.passwordEnv))
  const loggedIn = gatewayResponse(page, origin, '/api/session', 'POST')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  const response = await loggedIn
  await gatewayStatus(response, 200)
  const session: LoginResponse = await response.json()
  expect(session.session.userId).toBe(String(account.id))
  expect(session.session.scopes.map(({ id }) => Number(id))).toEqual(account.scopeIds)
  return session
}

export async function login(page: Page, origin: string, account = analyst): Promise<LoginResponse> {
  await page.goto(`${origin}/login`)
  const session = await submitLogin(page, origin, account)
  if (session.session.scopes.length > 1) {
    await page.getByLabel('授权范围', { exact: true }).selectOption(String(account.scopeIds[0]))
    await page.getByRole('button', { name: '进入范围' }).click()
  }
  await expect(page.getByRole('heading', { name: '产业数据看板' })).toBeVisible()
  if (!session.session.roles.includes('DATA_ANALYST')) {
    await expect(page.getByRole('link', { name: '数据导入与分析', exact: true })).toHaveCount(0)
    return session
  }
  await page.getByRole('link', { name: '数据导入与分析', exact: true }).click()
  await expect(page.getByRole('heading', { name: '导入批次' })).toBeVisible()
  return session
}

type UploadFile = string | { name: string; mimeType: string; buffer: Buffer }

export async function upload(page: Page, origin: string, file: UploadFile) {
  await page.getByLabel('Excel（.xlsx）或 CSV 文件', { exact: true }).setInputFiles(typeof file === 'string' ? fixturePath(file) : file)
  const uploaded = gatewayResponse(page, origin, batchApi, 'POST')
  await page.getByRole('button', { name: '新建导入' }).click()
  return uploaded
}

export function batchCount(page: Page, label: string) {
  return page.locator('dl[aria-label="批次计数"] > div').filter({ hasText: label }).locator('dd')
}

export async function startBatch(page: Page, origin: string, filename: UploadFile): Promise<ImportBatchView> {
  const response = await upload(page, origin, filename)
  await gatewayStatus(response, 201)
  const batch = await response.json()
  expect(batch.status).toBe('MAPPING_REQUIRED')
  await expect(page.getByRole('button', { name: '保存映射' })).toBeVisible()
  return batch
}

export function target(page: Page, index: number) {
  return page.getByRole('combobox', { name: `第 ${index} 列目标字段`, exact: true })
}

export async function saveMapping(page: Page, origin: string, id: string): Promise<MappingView> {
  const path = `${batchApi}/${id}/mapping`
  const saved = gatewayResponse(page, origin, path, 'PUT')
  await page.getByRole('button', { name: '保存映射' }).click()
  const response = await saved
  await gatewayStatus(response, 200)
  await expect(page.getByRole('button', { name: '校验预览' })).toBeEnabled()
  return response.json()
}

export async function preview(page: Page, origin: string, id: string) {
  const result = gatewayResponse(page, origin, `${batchApi}/${id}/preview`, 'POST')
  await page.getByRole('button', { name: '校验预览' }).click()
  return result
}

export async function importFile(page: Page, origin: string, file: UploadFile) {
  const batch = await startBatch(page, origin, file)
  await saveMapping(page, origin, batch.id)
  await gatewayStatus(await preview(page, origin, batch.id), 200)
  const done = gatewayResponse(page, origin, batchApi + '/' + batch.id + '/submit', 'POST')
  await page.getByRole('button', { name: '提交整批' }).click()
  await gatewayStatus(await done, 200)
  await expect(page.getByRole('heading', { name: '导入成功' })).toBeVisible()
  return batch.id
}

export function batchRow(page: Page, rowNumber: number) {
  const heading = page.getByRole('rowheader', { name: `第 ${rowNumber} 行`, exact: true })
  return page.getByRole('table', { name: '批次行' }).getByRole('row').filter({ has: heading })
}
