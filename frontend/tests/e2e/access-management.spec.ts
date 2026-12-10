import { expect, test, type BrowserContext } from '@playwright/test'
import { addRoleAccount, analyst, gatewayResponse, gatewayStatus, login, environment, importDatabase, loopbackOrigin, scope, teacher } from './import-support'

test.use({ ignoreHTTPSErrors: true })
test('AC-10/AC-35 管理员修改全局授权，审计员只读，旧修订和其余角色不能写入', async ({ browser, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  db.mysql('user_db', 'DELETE FROM access_audit')
  const origin = loopbackOrigin(baseURL, 'https:')
  const api = '/api' + scope + '/access'
  const contexts: BrowserContext[] = []
  async function actor(account: typeof teacher) {
    const context = await browser.newContext({ ignoreHTTPSErrors: true })
    contexts.push(context)
    const page = await context.newPage()
    const session = await login(page, origin, account)
    const headers = { Authorization: 'Bearer ' + session.accessToken }
    return { page, get: (path: string) => context.request.get(origin + api + path, { headers }),
      put: (path: string, data: object) => context.request.put(origin + api + path, { headers, data }) }
  }
  try {
    const admin = await actor(addRoleAccount(db, 'SYSTEM_ADMIN'))
    const auditor = await actor(addRoleAccount(db, 'AUDITOR'))
    const accounts = await admin.get('/accounts')
    expect(accounts.status()).toBe(200)
    const subject = (await accounts.json()).find((row: { id: string }) => row.id === String(teacher.id))
    const data = { version: subject.version, roles: ['TEACHER', 'PROGRAM_LEAD'], scopeIds: ['101'] }
    const path = '/accounts/' + subject.id
    for (const reader of [auditor, await actor(teacher), await actor(addRoleAccount(db, 'PROGRAM_LEAD')), await actor(analyst)]) {
      expect((await reader.put(path, data)).status()).toBe(403)
    }
    expect((await admin.put(path, { ...data, scopeIds: ['101', '102'] })).status()).toBe(403)
    await admin.page.getByRole('link', { name: '系统管理' }).click()
    const row = admin.page.getByRole('row').filter({ has: admin.page.getByText('编号 ' + subject.id, { exact: true }) })
    await row.getByRole('button', { name: '编辑授权' }).click()
    await admin.page.getByRole('group', { name: '全局角色' }).getByLabel('专业负责人').check()
    const saved = gatewayResponse(admin.page, origin, api + path, 'PUT')
    await admin.page.getByRole('button', { name: '保存授权' }).click()
    await gatewayStatus(await saved, 200)
    await expect(row).toContainText('专业负责人')
    expect((await admin.put(path, data)).status()).toBe(409)
    const audit = await auditor.get('/audit')
    expect(audit.status()).toBe(200)
    expect((await audit.json())[0]).toMatchObject({ actorId: '20101', targetId: subject.id })
    await auditor.page.getByRole('link', { name: '系统管理' }).click()
    await expect(auditor.page.getByRole('heading', { name: '授权审计' })).toBeVisible()
    const authorizationLog = auditor.page.getByRole('table').filter({
      has: auditor.page.getByRole('columnheader', { name: '目标账号', exact: true }),
    })
    const actorCell = auditor.page.getByRole('cell', { name: '20101', exact: true })
    await expect(authorizationLog.getByRole('row').filter({ has: actorCell })).toContainText(subject.id)
    await expect(auditor.page.getByRole('button', { name: '保存授权' })).toHaveCount(0)
    expect(db.mysql('user_db', 'SELECT role_code FROM user_role WHERE user_id=10102 ORDER BY role_code')).toBe('PROGRAM_LEAD\nTEACHER')
  } finally {
    for (const context of contexts) await context.close()
  }
})

test('AC-35 管理员显式授权教学与模型字段，旧版本不能覆盖用途', async ({ page, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  db.mysql('user_db', "INSERT INTO user_role VALUES (10102,'SYSTEM_ADMIN')")
  const origin = loopbackOrigin(baseURL, 'https:')
  const logged = await page.request.post(origin + '/api/session', {data:{ username:teacher.username,password:environment(teacher.passwordEnv) }})
  const headers = { Authorization: 'Bearer ' + (await logged.json()).accessToken }
  const url = origin + '/api' + scope + '/source-policies'
  const list = await page.request.get(url, { headers })
  expect(list.status()).toBe(200)
  const item = (await list.json()).find((v:{id:string}) => v.id === '201')
  expect(item.modelFields).toEqual([])
  const data = { version:item.version, teachingFields:['jobTitle'], modelFields:['skillRequirements'] }
  expect((await page.request.put(url + '/201', {headers,data})).status()).toBe(204)
  expect((await page.request.put(url + '/201', {headers,data})).status()).toBe(409)
  expect(db.mysql('data_db',"SELECT JSON_UNQUOTE(JSON_EXTRACT(model_fields,'$[0]')) FROM scope_source_policy WHERE scope_id=101 AND source_id=201")).toBe('skillRequirements')
})
