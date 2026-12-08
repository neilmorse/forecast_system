import { expect, test } from '@playwright/test'
import { environment, gatewayResponse, gatewayStatus, importDatabase, loopbackOrigin, scope, teacher } from './import-support'

test.use({ ignoreHTTPSErrors: true })

for (const width of [1440, 768, 390]) {
  test(`AC-33 教师从导入深链接登录，只进入授权看板 · ${width}px`, async ({ page, baseURL }) => {
    importDatabase('M1').resetBaseline()
    const origin = loopbackOrigin(baseURL, 'https:')
    await page.setViewportSize({ width, height: 900 })
    const importRequests: string[] = []
    page.on('request', request => {
      if (request.url().includes('/import-batches')) importRequests.push(request.url())
    })
    await page.goto(origin + scope + '/imports/1')
    await page.getByLabel('用户名').fill(teacher.username)
    await page.getByLabel('密码').fill(environment(teacher.passwordEnv))
    const pending = gatewayResponse(page, origin, '/api/session', 'POST')
    await page.getByRole('button', { name: '登录', exact: true }).click()
    const response = await pending
    await gatewayStatus(response, 200)
    expect((await response.json()).session.roles).toEqual(['TEACHER'])
    await expect(page).toHaveURL(origin + scope + '/dashboard')
    await expect(page.getByRole('heading', { name: '产业数据看板' })).toBeVisible()
    const toggle = page.getByRole('button', { name: '打开导航' })
    if (await toggle.isVisible()) await toggle.click()
    await expect(page.getByRole('navigation', { name: '主导航' })).toBeVisible()
    await expect(page.getByRole('link', { name: '数据导入与分析' })).toHaveCount(0)
    expect(importRequests).toEqual([])
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  })
}
