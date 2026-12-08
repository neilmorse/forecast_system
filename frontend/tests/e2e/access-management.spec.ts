import { expect, test } from '@playwright/test'
import { environment, importDatabase, loopbackOrigin, scope, teacher } from './import-support'

test.use({ ignoreHTTPSErrors: true })
test('AC-35 管理员修改全局角色及范围，审计员只读，旧修订与其余三种角色均不能写授权', async ({ page, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  db.mysql('user_db', 'DELETE FROM access_audit')
  db.mysql('user_db', `INSERT INTO user_account(id,username,password_hash,status)
    SELECT 20101,'accept-admin',password_hash,'ACTIVE' FROM user_account WHERE id=10102 UNION ALL
    SELECT 20102,'accept-auditor',password_hash,'ACTIVE' FROM user_account WHERE id=10102 UNION ALL
    SELECT 20103,'accept-lead',password_hash,'ACTIVE' FROM user_account WHERE id=10102;
    INSERT INTO user_role VALUES (20101,'SYSTEM_ADMIN'),(20102,'AUDITOR'),(20103,'PROGRAM_LEAD');
    INSERT INTO scope_grant VALUES (20101,101),(20102,101),(20103,101);`)
  const origin = loopbackOrigin(baseURL, 'https:')
  const url = origin + '/api' + scope + '/access'
  async function headers(username: string, passwordEnv = teacher.passwordEnv) {
    const response = await page.request.post(origin + '/api/session', { data: { username, password: environment(passwordEnv) } })
    expect(response.status()).toBe(200)
    return { Authorization: 'Bearer ' + (await response.json()).accessToken }
  }
  const admin = await headers('accept-admin')
  const auditor = await headers('accept-auditor')
  const accounts = await page.request.get(url + '/accounts', { headers: admin })
  expect(accounts.status()).toBe(200)
  const subject = (await accounts.json()).find((row: { username: string }) => row.username === teacher.username)
  const data = { version: subject.version, roles: ['TEACHER', 'PROGRAM_LEAD'], scopeIds: ['101'] }
  const path = url + '/accounts/' + subject.id
  for (const actor of [auditor, await headers(teacher.username), await headers('accept-lead'), await headers('synthetic-analyst-a', 'SYNTHETIC_ANALYST_A_PASSWORD')]) {
    expect((await page.request.put(path, { headers: actor, data })).status()).toBe(403)
  }
  expect((await page.request.put(path, { headers: admin, data: { ...data, scopeIds: ['101','102'] } })).status()).toBe(403)
  expect((await page.request.put(path, { headers: admin, data })).status()).toBe(200)
  expect((await page.request.put(path, { headers: admin, data })).status()).toBe(409)
  const audit = await page.request.get(url + '/audit', { headers: auditor })
  expect(audit.status()).toBe(200)
  expect((await audit.json())[0]).toMatchObject({ actorId: '20101', targetId: subject.id })
  await page.goto(origin + '/login')
  await page.getByLabel('用户名').fill('accept-auditor')
  await page.getByLabel('密码').fill(environment(teacher.passwordEnv))
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await page.getByRole('link', { name: '系统管理' }).click()
  await expect(page.getByRole('heading', { name: '授权审计' })).toBeVisible()
  await expect(page.getByRole('row').filter({hasText:'20101'})).toContainText(subject.id)
  await expect(page.getByRole('button', { name: '保存授权' })).toHaveCount(0)
  expect(db.mysql('user_db', 'SELECT role_code FROM user_role WHERE user_id=10102 ORDER BY role_code')).toBe('PROGRAM_LEAD\nTEACHER')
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
