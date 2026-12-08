import { expect, test } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { batchApi, environment, gatewayResponse, gatewayStatus, importDatabase, login, loopbackOrigin, preview, saveMapping, scope, startBatch, teacher } from './import-support'

test.use({ ignoreHTTPSErrors: true })
test('AC-35 模型输入必须具有独立授权，真实任务与模型版本可跨登录回查', async ({ page, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  db.mysql('user_db', "INSERT INTO user_role VALUES (10102,'SYSTEM_ADMIN')")
  const origin = loopbackOrigin(baseURL,'https:')
  const path = origin + '/api' + scope
  const admin = await page.request.post(origin + '/api/session', {data:{ username:teacher.username,password:environment(teacher.passwordEnv) }})
  const adminHeaders = {Authorization:'Bearer '+(await admin.json()).accessToken}
  const config = await page.request.get(path + '/model-config', {headers:adminHeaders})
  expect(config.status()).toBe(200)
  const saved = await page.request.put(path + '/model-config', {headers:adminHeaders,data:{
    version:(await config.json()).version, model:'deepseek-v4.1-flash', endpoint:'https://tokeasy.ai/v1',
  }})
  expect(saved.status()).toBe(200)
  const { accessToken } = await login(page,origin)
  const headers = {Authorization:'Bearer '+accessToken}
  const batch = await startBatch(page,origin,'standard.csv')
  await saveMapping(page,origin,batch.id)
  await gatewayStatus(await preview(page,origin,batch.id),200)
  const done = gatewayResponse(page,origin,batchApi + '/' + batch.id + '/submit','POST')
  await page.getByRole('button',{name:'提交整批'}).click()
  await gatewayStatus(await done,200)
  const result = await (await page.request.get(path + '/industry-analysis?page=1&size=20',{headers})).json()
  const publicationId = result.items.find((p:{fields:{jobTitle:string}}) => p.fields.jobTitle==='测试员').id
  const data = {publicationId,requestId:randomUUID()}
  expect((await page.request.post(path + '/analysis-tasks',{headers,data})).status()).toBe(403)
  db.mysql('data_db',"UPDATE scope_source_policy SET model_fields=JSON_ARRAY('skillRequirements') WHERE scope_id=101 AND source_id=201")
  const response = await page.request.post(path + '/analysis-tasks',{headers,data,timeout:90000})
  expect(response.status()).toBe(200)
  const task = await response.json()
  expect(task.model).toBe('deepseek-v4.1-flash')
  expect(task.fields).toEqual({skillRequirements:'软件测试'})
  if (process.env.ACCEPT_REAL_MODEL === '1') {
    expect(task.status).toBe('SUCCEEDED')
    expect(task.providerModel).toBeTruthy()
    expect(task.result.length).toBeGreaterThan(0)
  } else {
    expect(task.status).toBe('FAILED')
    expect(task.failure).toBeTruthy()
  }
  const again = await login(page,origin)
  const history = await page.request.get(path + '/analysis-tasks',{headers:{Authorization:'Bearer '+again.accessToken}})
  await page.getByRole('link',{name:'岗位与技能分析',exact:true}).click()
  await page.getByRole('link',{name:'测试员',exact:true}).click()
  await expect(page.getByText(task.result || task.failure,{exact:true})).toBeVisible()
  for (const width of [1440,768,390]) {
    await page.setViewportSize({width,height:900})
    expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  }
  expect((await history.json()).some((row:{id:string}) => row.id===task.id)).toBe(true)
})
