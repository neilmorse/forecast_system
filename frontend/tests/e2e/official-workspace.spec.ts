import { expect, test } from '@playwright/test'
import { analyst, gatewayResponse, gatewayStatus, importDatabase, importFile, login,
  loopbackOrigin, otherScopeAnalyst, scope, submitLogin, teacher } from './import-support'

test.use({ ignoreHTTPSErrors: true })

const actors = [
  { role: 'TEACHER', name: '教师', widths: [1440, 768, 390] },
  { role: 'PROGRAM_LEAD', name: '专业负责人', widths: [1440] },
  { role: 'SYSTEM_ADMIN', name: '系统管理员', widths: [1440] },
  { role: 'AUDITOR', name: '审计员', widths: [1440] },
]

for (const actor of actors) {
  for (const width of actor.widths) {
    test(`AC-33 ${actor.name}从导入深链接登录，只进入授权看板 · ${width}px`, async ({ page, baseURL }) => {
      const db = importDatabase('M1')
      db.resetBaseline()
      db.mysql('user_db', `UPDATE user_role SET role_code='${actor.role}' WHERE user_id=${teacher.id}`)
      const origin = loopbackOrigin(baseURL, 'https:')
      await page.setViewportSize({ width, height: 900 })
      const requests: string[] = []
      page.on('request', request => {
        const path = new URL(request.url()).pathname
        if (/\/api\/scopes\/\d+\/(import-batches|recruitment-publications)(\/|$)/.test(path)) requests.push(path)
      })
      await page.goto(origin + scope + '/imports/1')
      const session = await submitLogin(page, origin, teacher)
      expect(session.session.roles).toEqual([actor.role])
      await expect(page).toHaveURL(origin + scope + '/dashboard')
      await expect(page.getByRole('heading', { name: '产业数据看板' })).toBeVisible()
      if (['TEACHER', 'PROGRAM_LEAD'].includes(actor.role)) {
        await expect(page.getByRole('region', { name: '需求指标' })).toBeVisible()
      } else {
        await expect(page.getByRole('status')).toContainText('当前角色没有已开放的看板指标')
      }
      const toggle = page.getByRole('button', { name: '打开导航' })
      if (await toggle.isVisible()) await toggle.click()
      const nav = page.getByRole('navigation', { name: '主导航' })
      await expect(nav).toBeVisible()
      await expect(nav.getByRole('link', { name: '数据导入与分析' })).toHaveCount(0)
      await expect(page.getByRole('button', { name: '新建导入' })).toHaveCount(0)
      expect(requests).toEqual([])
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    })
  }
}

test('AC-32 正式业务使用统一的工作区布局与七模块导航 · 看板响应窗口变化', async ({ page, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  db.mysql('user_db', `INSERT INTO user_role VALUES (${analyst.id},'TEACHER')`)
  await page.setViewportSize({ width: 1440, height: 800 })
  const origin = loopbackOrigin(baseURL, 'https:')
  await page.goto(origin + scope + '/dashboard')
  await submitLogin(page, origin)
  const nav = page.getByRole('navigation', { name: '主导航' })
  await expect(nav).toBeInViewport()
  const open = page.getByRole('button', { name: '打开导航' })
  await expect(open).toBeHidden()
  const hostSize = await page.addStyleTag({ content: '#app { max-inline-size: 390px }' })
  await expect(page.getByRole('region', { name: '需求指标' })).toBeVisible()
  await expect.poll(() => page.locator('#app').evaluate(el => el.scrollWidth)).toBe(390)
  await expect.poll(() => page.locator('.dash-major').evaluate(el => getComputedStyle(el).gridTemplateColumns.split(' ').length)).toBe(1)
  await hostSize.evaluate(el => { el.parentNode?.removeChild(el) })
  for (const width of [900, 390, 320]) {
    await page.setViewportSize({ width, height: 800 })
    await expect(nav).toBeHidden()
    await open.click()
    await expect(nav.getByRole('link', { name: '产业数据看板' })).toBeInViewport()
    await page.keyboard.press('Escape')
    await expect(open).toBeFocused()
    await page.getByText('2 个角色', { exact: true }).click()
    await expect(page.locator('.topbar details li')).toHaveText(['数据分析员', '教师'])
    await page.keyboard.press('Escape')
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(width)
  }
  await page.setViewportSize({ width: 1440, height: 800 })
  await expect(nav).toBeVisible()
})

test('AC-32 正式业务使用统一的工作区布局与七模块导航 · 切页保持组件尺寸', async ({ page, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  db.mysql('user_db', `INSERT INTO user_role(user_id,role_code) VALUES
    (${analyst.id},'TEACHER'),(${analyst.id},'PROGRAM_LEAD'),(${analyst.id},'SYSTEM_ADMIN')`)
  const origin = loopbackOrigin(baseURL, 'https:')
  await login(page, origin)
  const destinations = [
    ['产业数据看板','产业人才需求总览'], ['岗位与技能分析','岗位与技能分析'], ['专业调整建议','专业动态调整建议'],
    ['课程与技能点','课程体系与知识技能点'], ['数据导入与分析','数据导入与分析'], ['报告与成果','报告与成果'], ['系统管理','系统管理'],
  ]
  for (const width of [1440, 390]) {
    await page.setViewportSize({width,height:900})
    let baseline: number[] | undefined
    for (const [name,title] of destinations) {
      if (width < 950) await page.getByRole('button',{name:'打开导航'}).click()
      await page.getByRole('navigation',{name:'主导航'}).getByRole('link',{name,exact:true}).click()
      await expect(page.locator('main h1').first()).toHaveText(title)
      const sizes = await page.locator('main').evaluate(main => {
        const box = (selector: string) => document.querySelector(selector)!.getBoundingClientRect()
        const heading = box('main h1')
        return [box('.sidebar').width, box('.topbar').height, heading.left, heading.top + window.scrollY,
          heading.height, parseFloat(getComputedStyle(main).paddingLeft)]
      })
      baseline ??= sizes
      expect(sizes, name + ' @' + width).toEqual(baseline)
      expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    }
  }
})

test('AC-32 多范围切换后仅展示本范围概况，退出后单范围账号可重新登录', async ({ page, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  const origin = loopbackOrigin(baseURL, 'https:')
  await login(page, origin)
  const batchId = await importFile(page, origin, 'standard.csv')
  db.mysql('user_db', `INSERT INTO scope_grant VALUES (${analyst.id},102)`)
  await page.goto(origin + '/login')
  await submitLogin(page, origin, { ...analyst, scopeIds: [101, 102] })
  const choose = page.getByLabel('授权范围', { exact: true })
  await expect(choose).toBeVisible()
  await choose.selectOption('101')
  await page.getByRole('button', { name: '进入范围' }).click()
  const overview = (title: string) => page.locator('section.card').filter({ has: page.getByRole('heading', { name: title, exact: true }) })
  await expect(overview('导入批次').locator('strong')).toHaveText('1')
  await expect(overview('招聘发布').locator('strong')).toHaveText('4')
  await overview('导入批次').getByRole('link', { name: 'standard.csv' }).click()
  await expect(page).toHaveURL(origin + scope + '/imports/' + batchId)
  await page.reload()
  await submitLogin(page, origin, { ...analyst, scopeIds: [101, 102] })
  await expect(page.getByRole('heading', { name: '导入成功' })).toBeVisible()
  await expect(page).toHaveURL(origin + scope + '/imports/' + batchId)
  await page.getByRole('link', { name: '切换授权范围' }).click()
  await choose.selectOption('102')
  await page.getByRole('button', { name: '进入范围' }).click()
  await expect(page).toHaveURL(origin + '/scopes/102/dashboard')
  for (const title of ['导入批次', '招聘发布']) await expect(overview(title).locator('strong')).toHaveText('0')
  const loggedOut = gatewayResponse(page, origin, '/api/session', 'DELETE')
  await page.getByRole('button', { name: '退出登录' }).click()
  await gatewayStatus(await loggedOut, 204)
  await expect(page.getByRole('heading', { name: '欢迎登录' })).toBeVisible()
  await submitLogin(page, origin, otherScopeAnalyst)
  await expect(page).toHaveURL(origin + '/scopes/102/dashboard')
  await expect(page.getByRole('link', { name: '切换授权范围' })).toHaveCount(0)
})
