import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { analyst, batchApi, batchRow, fixturePath, gatewayResponse, gatewayStatus, importDatabase, login,
  loopbackOrigin, preview, saveMapping, startBatch, target } from './import-support'

const { compose, mysql, resetBaseline, formalSnapshot } = importDatabase('M3')
test.use({ ignoreHTTPSErrors: true })
test.beforeEach(() => resetBaseline())

type FileInput = Parameters<typeof startBatch>[2]
async function ready(page: Page, origin: string, input: FileInput) {
  const batch = await startBatch(page, origin, input)
  await saveMapping(page, origin, batch.id)
  const response = await preview(page, origin, batch.id)
  await gatewayStatus(response, 200)
  expect((await response.json()).status).toBe('READY')
  await expect(page.getByRole('button', { name: '提交整批' })).toBeEnabled()
  return batch.id
}

async function submit(page: Page, origin: string, id: string, expected: number) {
  const result = gatewayResponse(page, origin, batchApi + '/' + id + '/submit', 'POST')
  await page.getByRole('button', { name: '提交整批' }).click()
  const response = await result
  await gatewayStatus(response, expected)
  const body = await response.json()
  if (expected >= 400) {
    expect(body.requestId).toBe(await response.headerValue('x-request-id'))
    await expect.poll(() => compose('logs', '--no-color', 'gateway-service').includes(
      'requestId=' + body.requestId + ' result=' + expected)).toBe(true)
    await expect(page.getByText('请求标识 ' + body.requestId)).toBeVisible()
  }
  return body
}

function snapshot() {
  return [formalSnapshot(), mysql('data_db', 'SELECT JSON_ARRAY(kind,HEX(identifier_digest),publication_id) FROM publication_identifier ORDER BY kind,identifier_digest'),
    mysql('data_db', 'SELECT JSON_ARRAY(publication_id,field_code,evidence_id) FROM publication_field_source ORDER BY publication_id,field_code'),
    mysql('data_db', 'SELECT JSON_ARRAY(batch_id,HEX(file_digest)) FROM successful_import ORDER BY batch_id')]
}

// The second file describes the same publications with a distinct file digest.
function secondFile(format: 'xlsx' | 'csv') {
  const name = 'standard.' + format
  const source = fixturePath(name)
  const buffer = format === 'csv' ? Buffer.concat([readFileSync(source), Buffer.from('\r\n')]) : execFileSync('python3', ['-c',
    "import io, sys, zipfile\nb = io.BytesIO(open(sys.argv[1], 'rb').read())\nwith zipfile.ZipFile(b, 'a') as z: z.comment = b'M3'\nsys.stdout.buffer.write(b.getvalue())", source])
  return { name, buffer, mimeType: format === 'csv' ? 'text/csv' : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }
}

for (const format of ['xlsx', 'csv'] as const) {
  const filename = 'standard.' + format

  // Implements: [AC-19] [AC-23] [AC-30].
  test('AC-30 两个会话改映射和提交，旧修订刷新后重选原文件 · ' + format, async ({ page, context, baseURL }) => {
    const origin = loopbackOrigin(baseURL, 'https:')
    await login(page, origin)
    const id = await ready(page, origin, filename)
    const old = await context.newPage()
    await login(old, origin)
    await old.getByRole('link', { name: id, exact: true }).click()
    await expect(old.getByRole('button', { name: '提交整批' })).toBeEnabled()
    await page.getByRole('button', { name: '查看或修改映射' }).click()
    await target(page, 16).selectOption({ label: '跳过' })
    await saveMapping(page, origin, id)
    const before = snapshot()
    expect((await submit(old, origin, id, 409)).code).toBe('BATCH_REVISION_CONFLICT')
    expect(snapshot()).toEqual(before)
    await old.getByRole('button', { name: '刷新批次' }).click()
    await old.getByLabel('重新选择原文件').setInputFiles(fixturePath('privacy.' + format))
    await gatewayStatus(await preview(old, origin, id), 409)
    await old.getByLabel('重新选择原文件').setInputFiles(fixturePath(filename))
    await gatewayStatus(await preview(old, origin, id), 200)
    const committed = await submit(old, origin, id, 200)
    expect(committed).toMatchObject({ id, status: 'COMMITTED' })
    expect(mysql('data_db', 'SELECT COUNT(*) FROM successful_import')).toBe('1')
  })

  // Implements: [AC-19] [AC-23]. Two authenticated sessions submit the same successful-file key.
  test('AC-19 双会话并行提交同一文件，两份回执指向同一成功批次 · ' + format, async ({ page, context, baseURL }) => {
    const origin = loopbackOrigin(baseURL, 'https:')
    await login(page, origin)
    const first = await ready(page, origin, filename)
    const other = await context.newPage()
    await login(other, origin)
    const second = await ready(other, origin, filename)
    expect(second).not.toBe(first)
    const [a, b] = await Promise.all([submit(page, origin, first, 200), submit(other, origin, second, 200)])
    expect([first, second]).toContain(a.id)
    expect(b).toEqual(a)
    expect(mysql('data_db', 'SELECT batch_id FROM successful_import')).toBe(a.id)
    expect(mysql('data_db', 'SELECT COUNT(*) FROM recruitment_publication')).toBe(String(a.counts.insert))
    expect(mysql('data_db', 'SELECT DISTINCT batch_id FROM publication_source')).toBe(a.id)
  })

  // Implements: [AC-19] [AC-23]. Change the formal database through a competing authorized batch.
  test('AC-23 正式标识新增命中，旧预览整批退回后新建批次 · ' + format, async ({ page, context, baseURL }) => {
    const origin = loopbackOrigin(baseURL, 'https:')
    await login(page, origin)
    const id = await ready(page, origin, filename)
    const other = await context.newPage()
    await login(other, origin)
    const winner = await ready(other, origin, secondFile(format))
    await submit(other, origin, winner, 200)
    const before = snapshot()
    expect((await submit(page, origin, id, 409)).code).toBe('PREVIEW_STALE')
    await expect(page.getByRole('link', { name: '重新上传并预览' })).toBeVisible()
    expect(snapshot()).toEqual(before)
    await page.getByRole('link', { name: '重新上传并预览' }).click()
    const retry = await ready(page, origin, filename)
    expect(retry).not.toBe(id)
    expect((await submit(page, origin, retry, 200)).counts.skip).toBeGreaterThan(0)
  })

  // Implements: [AC-24] [AC-25]. Check the current role before writing and release restricted page content.
  test('AC-24/AC-25 撤角色后拒绝提交，隐私样本仅展示获准技能与出处 · ' + format, async ({ page, baseURL }) => {
    const origin = loopbackOrigin(baseURL, 'https:')
    await login(page, origin)
    const id = await ready(page, origin, 'privacy.' + format)
    const marker = 'privacy-contact-ac24@example.test'
    await expect(page.getByText('合成隐私核验技能', { exact: true }).first()).toBeVisible()
    await expect(page.getByText('合成隐私岗位出处', { exact: true }).first()).toBeVisible()
    expect(await page.locator('main').innerText()).not.toContain(marker)
    const before = snapshot()
    mysql('user_db', "DELETE FROM user_role WHERE user_id=10101 AND role_code='DATA_ANALYST'")
    const denial = await submit(page, origin, id, 403)
    expect(denial.batchId).toBeUndefined()
    await expect(page.getByText('合成隐私岗位出处', { exact: true })).toHaveCount(0)
    expect(snapshot()).toEqual(before)
    mysql('user_db', "INSERT INTO user_role VALUES (10101,'DATA_ANALYST')")
    await page.getByRole('link', { name: '返回批次列表' }).click()
    await page.getByRole('link', { name: id, exact: true }).click()
    await submit(page, origin, id, 200)
    await expect(page.getByRole('heading', { name: '导入成功' })).toBeVisible()
    const resultRow = batchRow(page, 3)
    await expect(resultRow).toContainText('合成隐私岗位出处')
    await expect(resultRow).toContainText('合成隐私核验技能')
    await expect(page.getByRole('table', { name: '批次行' })).not.toContainText(marker)
    await page.getByRole('link', { name: '查看招聘发布' }).click()
    await page.getByRole('button', { name: '查看详情：证据核验助理', exact: true }).click()
    const detail = page.getByRole('region', { name: '招聘发布详情', exact: true })
    await expect(detail).toContainText('合成隐私岗位出处')
    await expect(detail).toContainText('合成隐私核验技能')
    await expect(detail).toContainText('PRIVACY-AC24')
    await expect(detail).not.toContainText(marker)
    expect(snapshot().join('\n')).not.toContain(marker)
    expect(mysql('data_db', 'SELECT COUNT(*) FROM successful_import')).toBe('1')
  })

  // Implements: [AC-19] [AC-23] [AC-25]. Only pause dependencies in this disposable Compose project.
  test('AC-19/AC-25 权限服务、Redis 和限流恢复后重试，丢失成功回执只生效一次 · ' + format, async ({ page, baseURL }) => {
    test.setTimeout(90000)
    const origin = loopbackOrigin(baseURL, 'https:')
    await login(page, origin)
    const id = await ready(page, origin, filename)
    const before = snapshot()
    for (const service of ['user-service', 'redis']) {
      compose('pause', service)
      try {
        expect((await submit(page, origin, id, 503)).code).toBe('SERVICE_UNAVAILABLE')
        expect(snapshot()).toEqual(before)
      } finally {
        compose('unpause', service)
      }
    }
    const bucket = 'gateway_rate_limit.{protected:' + Buffer.from(String(analyst.id)).toString('base64url') + '}'
    const redis = (...args: string[]) => compose('exec', '-T', 'redis', 'redis-cli', ...args)
    redis('MSET', bucket + '.tokens', '0', bucket + '.timestamp', String(Math.floor(Date.now() / 1000) + 60))
    try {
      expect((await submit(page, origin, id, 429)).code).toBe('TOO_MANY_REQUESTS')
      expect(snapshot()).toEqual(before)
    } finally {
      redis('DEL', bucket + '.tokens', bucket + '.timestamp')
    }
    const path = origin + batchApi + '/' + id + '/submit'
    await page.route(path, async route => {
      const response = await route.fetch()
      expect(response.status()).toBe(200)
      await route.abort('connectionreset')
    }, { times: 1 })
    await page.getByRole('button', { name: '提交整批' }).click()
    await expect(page.getByText('提交失败', { exact: true })).toBeVisible()
    await expect.poll(() => mysql('data_db', 'SELECT COUNT(*) FROM successful_import')).toBe('1')
    const applied = snapshot()
    expect(await submit(page, origin, id, 200)).toMatchObject({ id, status: 'COMMITTED' })
    expect(snapshot()).toEqual(applied)
  })
}

test('AC-25 来源取得许可在预览后撤销时，整批提交被拒且正式记录保持原样', async ({ page, baseURL }) => {
  const origin = loopbackOrigin(baseURL, 'https:')
  await login(page, origin)
  const id = await ready(page, origin, 'standard.csv')
  const before = snapshot()
  mysql('data_db', 'UPDATE scope_source_policy SET can_acquire=0 WHERE scope_id=101 AND source_id=201')
  try {
    const refusal = await submit(page, origin, id, 403)
    expect(refusal).toMatchObject({ code: 'FORBIDDEN', issues: [] })
    expect(refusal.batchId).toBeUndefined()
    expect(snapshot()).toEqual(before)
    expect(mysql('data_db', 'SELECT status FROM import_batch WHERE id=' + id)).toBe('READY')
  } finally {
    mysql('data_db', 'UPDATE scope_source_policy SET can_acquire=1 WHERE scope_id=101 AND source_id=201')
  }
})
