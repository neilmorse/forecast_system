import { expect, test } from '@playwright/test'
import { batchApi, gatewayResponse, gatewayStatus, importDatabase, login, loopbackOrigin, preview, saveMapping, scope, startBatch, teacher } from './import-support'

test.use({ ignoreHTTPSErrors: true })

test('AC-34 全量招聘发布与已知需求人数按原始月份对账，分页不改变汇总', async ({ page, baseURL }) => {
  const origin = loopbackOrigin(baseURL, 'https:')
  const db = importDatabase('M1')
  db.resetBaseline()
  const session = await login(page, origin)
  const batch = await startBatch(page, origin, 'standard.csv')
  await saveMapping(page, origin, batch.id)
  await gatewayStatus(await preview(page, origin, batch.id), 200)
  const submitted = gatewayResponse(page, origin, batchApi + '/' + batch.id + '/submit', 'POST')
  await page.getByRole('button', { name: '提交整批' }).click()
  await gatewayStatus(await submitted, 200)
  for (const [filter, total, missing] of [['', 4, 3], ['&month=2026-11', 2, 1]] as const) {
    const response = await page.request.get(origin + '/api' + scope + '/industry-analysis?page=1&size=1' + filter,
      { headers: { Authorization: 'Bearer ' + session.accessToken } })
    expect(response.status()).toBe(200)
    const summary = await response.json()
    expect(summary).toMatchObject({ publicationCount: total, knownHeadcount: '900719925474099312345', missingHeadcountCount: missing, skills: {} })
    expect(summary.items).toHaveLength(1)
    expect(summary.companyCount).toBeGreaterThan(0)
    expect(Object.values(summary.familyDays).reduce<number>((sum,days) =>
      sum + Object.values(days as Record<string, number>).reduce((a,b)=>a+b,0),0))
      .toBe(summary.publicationCount-(summary.trend['日期未知']??0))
  }
  db.mysql('data_db', `INSERT INTO publication_classification(scope_id,publication_id,record_version,kind,label,reviewed_by,reviewed_at)
    SELECT scope_id,id,record_version,'SKILL','软件测试',10101,UTC_TIMESTAMP(6) FROM recruitment_publication WHERE job_title='测试员'`)
  const restricted = await page.request.get(origin + '/api/scopes/102/industry-analysis?page=1&size=1',
    { headers: { Authorization: 'Bearer ' + session.accessToken } })
  expect(restricted.status()).toBe(403)
  await page.getByRole('link', { name: '岗位与技能分析', exact: true }).click()
  await expect(page.getByText('软件测试 · 1 条发布')).toBeVisible()
  await page.getByLabel('发布月份').fill('2026-11')
  await page.getByRole('button', { name: '筛选' }).click()
  await page.getByRole('table', { name: '岗位明细' }).getByRole('link', { name: '测试员', exact: true }).click()
  await expect(page.getByRole('region', { name: '岗位证据' })).toContainText('000000004')
  await expect(page).toHaveURL(/month=2026-11/)
  for (const width of [1440, 768, 390]) {
    await page.setViewportSize({ width, height: 900 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  }
  await page.getByLabel('发布月份').fill('')
  await page.getByLabel('区域', { exact: true }).fill('华东')
  await page.getByLabel('岗位族', { exact: true }).fill('未经审核')
  await page.getByRole('button', { name: '筛选' }).click()
  await expect(page.getByRole('link', { name: '设备工程师' })).toBeVisible()
  await expect(page.getByRole('link', { name: '测试员' })).toHaveCount(0)

})

test('AC-34 教师教学用途默认为空，仅可见获准的岗位字段，仍无法查询原始明细', async ({ browser, page, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  const origin = loopbackOrigin(baseURL, 'https:')
  await login(page, origin)
  const batch = await startBatch(page, origin, 'standard.csv')
  await saveMapping(page, origin, batch.id)
  await gatewayStatus(await preview(page, origin, batch.id), 200)
  const done = gatewayResponse(page, origin, batchApi + '/' + batch.id + '/submit', 'POST')
  await page.getByRole('button', { name: '提交整批' }).click()
  await gatewayStatus(await done, 200)
  const context = await browser.newContext({ ignoreHTTPSErrors: true })
  try {
    const reader = await context.newPage()
    const session = await login(reader, origin, teacher)
    const get = (path: string) => context.request.get(origin + '/api' + scope + path, { headers: { Authorization: 'Bearer ' + session.accessToken } })
    const url = '/teaching-analysis?page=1&size=20'
    const empty = await get(url)
    expect(empty.status()).toBe(200)
    expect((await empty.json()).publicationCount).toBe(0)
    db.mysql('data_db', "UPDATE scope_source_policy SET teaching_fields=JSON_ARRAY('jobTitle','headcount') WHERE scope_id=101 AND source_id=201")
    const visible = await (await get(url)).json()
    expect(visible.publicationCount).toBe(4)
    for (const item of visible.items) {
      expect(Object.keys(item.fields).sort()).toEqual(['headcount','jobTitle'])
      expect(item.sources).toEqual([])
    }
    expect((await get('/industry-analysis?page=1&size=20')).status()).toBe(403)
  } finally {
    await context.close()
  }
})

test('AC-05/AC-35 岗位标签审核写入当前发布修订，去重技能与岗位族进入看板', async ({ page, baseURL }) => {
  importDatabase('M1').resetBaseline()
  const origin = loopbackOrigin(baseURL,'https:')
  const session = await login(page,origin)
  const batch = await startBatch(page,origin,'standard.csv')
  await saveMapping(page,origin,batch.id)
  await gatewayStatus(await preview(page,origin,batch.id),200)
  const done = gatewayResponse(page,origin,batchApi + '/' + batch.id + '/submit','POST')
  await page.getByRole('button',{name:'提交整批'}).click()
  await gatewayStatus(await done,200)
  const headers = { Authorization:'Bearer ' + session.accessToken }
  const path = origin + '/api' + scope
  const all = await (await page.request.get(path + '/industry-analysis?page=1&size=20',{headers})).json()
  const id = all.items.find((v:{fields:{jobTitle:string}}) => v.fields.jobTitle === '测试员').id
  const url = path + '/recruitment-publications/' + id + '/classification'
  const current = await page.request.get(url,{headers})
  expect(current.status()).toBe(200)
  const data = { ...await current.json(),jobFamily:'质量保障',skills:['软件测试','软件测试'] }
  await page.getByRole('link', { name: '岗位与技能分析', exact: true }).click()
  await page.getByRole('table', { name: '岗位明细' }).getByRole('link', { name: '测试员', exact: true }).click()
  await page.getByLabel('审核岗位族').fill('质量保障')
  await page.getByLabel('确认技能（用顿号分隔）').fill('软件测试、软件测试')
  const saved = gatewayResponse(page, origin, new URL(url).pathname, 'PUT')
  await page.getByRole('button', { name: '保存审核标签' }).click()
  await gatewayStatus(await saved, 200)
  await expect(page.getByText('软件测试 · 1 条发布', { exact: true })).toBeVisible()
  expect((await page.request.put(url,{headers,data})).status()).toBe(409)
  const result = await (await page.request.get(path + '/industry-analysis?page=1&size=1&jobFamily=' + encodeURIComponent('质量保障'),{headers})).json()
  expect(result).toMatchObject({publicationCount:1,skills:{软件测试:1}})
})
