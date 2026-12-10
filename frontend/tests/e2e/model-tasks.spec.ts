import { expect, test } from '@playwright/test'
import { gatewayResponse, gatewayStatus, importDatabase, importFile, login, loopbackOrigin, scope, teacher, verifyModelMode } from './import-support'

test.use({ ignoreHTTPSErrors: true })

test('AC-11/AC-35 仅获准岗位输入可发起模型任务，重新登录后回查当时的配置版本及成功结果或失败原因', async ({ page, browser, baseURL }) => {
  test.setTimeout(120000)
  const db = importDatabase('M1')
  const real = process.env.ACCEPT_REAL_MODEL === '1'
  verifyModelMode(db, real)
  db.resetBaseline()
  db.mysql('user_db', `UPDATE user_role SET role_code='SYSTEM_ADMIN' WHERE user_id=${teacher.id}`)
  const origin = loopbackOrigin(baseURL, 'https:')
  const api = '/api' + scope
  const adminContext = await browser.newContext({ ignoreHTTPSErrors: true })
  try {
    const admin = await adminContext.newPage()
    await login(admin, origin, teacher)
    await admin.getByRole('link', { name: '系统管理' }).click()
    await admin.getByRole('button', { name: 'AI 大模型配置' }).click()
    await admin.getByText('部署凭据接入',{exact:true}).click()
    const model = 'deepseek-v4.1-flash'
    await expect(admin.getByLabel('获准端点')).toHaveValue('https://tokeasy.ai/v1')
    await admin.getByLabel('模型 ID').fill(model)
    const saveConfig = async () => {
      const saved = gatewayResponse(admin, origin, api + '/model-config', 'PUT')
      await admin.getByRole('button', { name: '保存模型配置' }).click()
      const response = await saved
      await gatewayStatus(response, 200)
      return (await response.json()).version as string
    }
    const version = await saveConfig()
    await login(page, origin)
    await importFile(page, origin, 'standard.csv')
    const openJob = async () => {
      await page.getByRole('link', { name: '岗位与技能分析', exact: true }).click()
      await page.getByRole('table', { name: '岗位明细' }).getByRole('link', { name: '测试员', exact: true }).click()
    }
    await openJob()
    const analyze = page.getByRole('button', { name: '分析获准岗位证据' })
    const denied = gatewayResponse(page, origin, api + '/analysis-tasks', 'POST')
    await analyze.click()
    await gatewayStatus(await denied, 403)
    await expect(page.getByRole('region', { name: '岗位证据' }).getByRole('alert')).toBeVisible()

    await admin.getByRole('button', { name: '数据源配置' }).click()
    await admin.getByText('管理来源用途',{exact:true}).click()
    const policy = admin.locator('details').filter({has:admin.locator(':scope > summary',{hasText:'合成招聘公告甲'})})
    await policy.locator('summary').click()
    await policy.getByRole('group', { name: '获准模型输入' }).getByLabel('技能要求', { exact: true }).check()
    const applied = gatewayResponse(admin, origin, api + '/source-policies/201', 'PUT')
    await policy.getByRole('button', { name: '保存来源用途' }).click()
    await gatewayStatus(await applied, 204)
    const pending = gatewayResponse(page, origin, api + '/analysis-tasks', 'POST')
    await analyze.click()
    const response = await pending
    await gatewayStatus(response, 200)
    const task = await response.json()
    expect(task.fields).toEqual({ skillRequirements: '软件测试' })
    expect(task.configVersion).toBe(version)
    expect(task.model).toBe(model)
    expect(task.status).toBe(real ? 'SUCCEEDED' : 'FAILED')
    if (real) expect(task.providerModel).toBeTruthy()
    const message = real ? task.result : task.failure
    expect(message).toEqual(expect.any(String))
    expect(message.trim().length).toBeGreaterThan(0)

    await admin.getByRole('button', { name: 'AI 大模型配置' }).click()
    await admin.getByText('部署凭据接入',{exact:true}).click()
    await expect(admin.getByLabel('模型 ID')).toHaveValue(model)
    expect(await saveConfig()).not.toBe(version)
    await login(page, origin)
    await page.getByRole('link', { name: '岗位与技能分析', exact: true }).click()
    const history = gatewayResponse(page, origin, api + '/analysis-tasks', 'GET')
    await page.getByRole('table', { name: '岗位明细' }).getByRole('link', { name: '测试员', exact: true }).click()
    const loaded = await history
    await gatewayStatus(loaded, 200)
    expect((await loaded.json()).find((row: { id: string }) => row.id === task.id)).toMatchObject({
      status: task.status, configVersion: version, publicationId: task.publicationId,
    })
    const record = page.getByRole('region', { name: '岗位证据' }).getByRole('article')
      .filter({ hasText: model + ' · 配置版本 ' + version })
    await expect(record.getByText(message, { exact: true })).toBeVisible()
    for (const width of [1440, 768, 390]) {
      await page.setViewportSize({ width, height: 900 })
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    }
  } finally {
    await adminContext.close()
  }
})
