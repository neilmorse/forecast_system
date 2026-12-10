import { expect, test, type Page } from '@playwright/test'
import sessionFixture from '../../../tests/fixtures/contracts/session.json' with { type: 'json' }

test.use({ ignoreHTTPSErrors: true })

// UI regressions with independent contract responses. No requests reach a business database.
async function openWorkspace(page: Page, path: string, roles: string[], responses: Record<string, unknown>) {
  responses = { 'course-systems': [], ...responses }
  const session = { ...sessionFixture.loginResponse.session, roles }
  const scope = '/scopes/' + session.scopes[0].id
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const request = route.request()
    const url = new URL(request.url())
    if (url.pathname === '/api/session' && request.method() === 'POST') {
      return route.fulfill({ json: { ...sessionFixture.loginResponse, session, expiresAt: new Date(Date.now() + 60000).toISOString() } })
    }
    const resource = url.pathname.slice(('/api' + scope + '/').length)
    if (request.method() === 'GET' && url.pathname.startsWith('/api' + scope + '/') && Object.hasOwn(responses, resource)) {
      return route.fulfill({ json: responses[resource] })
    }
    throw new Error('未声明的界面测试请求 ' + request.method() + ' ' + url.pathname)
  })
  await page.goto('/login?redirect=' + encodeURIComponent(scope + path))
  await page.getByLabel('用户名', { exact: true }).fill(sessionFixture.loginRequest.username)
  await page.getByLabel('密码', { exact: true }).fill(sessionFixture.loginRequest.password)
  await page.getByRole('button', { name: '登录', exact: true }).click()
}

test('AC-09/AC-36 首次建课草稿没有生效版本，已有课程草稿对照同名生效课程', async ({ page }) => {
  const existing = { id: '11', name: '软件测试基础', body: '已有课程的正式内容', version: '2', skills: '边界分析' }
  const draft = { id: '21', courseId: '12', name: '新设实训课', status: 'DRAFT', version: '1', suggestionId: '41', body: '新设课程草稿' }
  await openWorkspace(page, '/courses?id=21', ['TEACHER'], {
    courses: [existing], 'course-drafts': [draft, { ...draft, id: '22', courseId: existing.id, name: existing.name }],
  })
  await expect(page.getByLabel('课程调整内容')).toHaveValue(draft.body)
  await expect(page.getByText('当前选择暂无生效版本。')).toBeVisible()
  await expect(page.getByText(existing.body)).toHaveCount(0)
  await page.getByRole('link', { name: existing.name, exact: true }).click()
  await expect(page.getByText(existing.body)).toBeVisible()
  await page.getByRole('link', { name: draft.name, exact: true }).click()
  await page.getByRole('link', { name: '查看生效课程 ' + existing.name }).click()
  await expect(page.getByText(existing.body)).toBeVisible()
})

test('AC-35/AC-36 兼任负责人从教学授权岗位提出建议，产业分析仍可用于编制报告', async ({ page }) => {
  const row = (id: string, jobTitle: string) => ({ id, jobFamily: '未经审核', skills: [], fields: { jobTitle }, sources: [] })
  const rawOnly = row('12', '仅产业分析可见岗位')
  const shared = row('13', '教学授权岗位')
  const totals = { knownHeadcount: '0', missingHeadcountCount: 1, trend: {}, skills: {} }
  await openWorkspace(page, '/analysis?publication=12', ['DATA_ANALYST', 'PROGRAM_LEAD'], {
    'industry-analysis': { ...totals, publicationCount: 2, missingHeadcountCount: 2, items: [rawOnly, shared] },
    'teaching-analysis': { ...totals, publicationCount: 1, items: [shared] },
    'recruitment-publications/12/classification': { version: '1', publicationVersion: '1', jobFamily: null, skills: [] },
    'analysis-tasks': [], suggestions: [],
  })
  const suggest = page.getByRole('link', { name: '依据此岗位提出建议' })
  await expect(page.getByRole('link', { name: '依据此岗位编制报告' })).toBeVisible()
  await expect(suggest).toHaveCount(0)
  await page.getByRole('link', { name: '查看教学授权岗位' }).click()
  await expect(page.getByRole('link', { name: shared.fields.jobTitle, exact: true })).toBeVisible()
  await expect(page.getByText(rawOnly.fields.jobTitle)).toHaveCount(0)
  await page.getByRole('link', { name: shared.fields.jobTitle, exact: true }).click()
  await expect(page.getByRole('link', { name: '依据此岗位编制报告' })).toHaveCount(0)
  await suggest.click()
  await expect(page.getByLabel('依据发布编号')).toHaveValue(shared.id)
  await page.getByRole('link', { name: /查阅岗位与技能证据/ }).click()
  await expect(page.getByRole('link', { name: shared.fields.jobTitle, exact: true })).toBeVisible()
  await expect(page.getByText(rawOnly.fields.jobTitle)).toHaveCount(0)
  await page.getByLabel('区域', { exact: true }).fill('南京')
  const filtered = page.waitForResponse(response => {
    const url = new URL(response.url())
    return url.pathname.endsWith('/teaching-analysis') && url.searchParams.get('region') === '南京'
  })
  await page.getByRole('button', { name: '筛选', exact: true }).click()
  await filtered
  await page.getByRole('link', { name: '返回产业分析岗位' }).click()
  await expect(page.getByRole('link', { name: rawOnly.fields.jobTitle, exact: true })).toBeVisible()
})

test('AC-08 生成的课程草稿可由教师修改，提交前仍显示原生效课程', async ({page}) => {
  const course = { id:'11', name:'合成实训课程', body:'原课程讲授内容', skills:'原技能点', version:'1' }
  const draft = { id:'21', courseId:course.id, publicationId:'31', name:course.name, status:'DRAFT', version:'1', suggestionId:'41', body:'合成初稿' }
  await openWorkspace(page, '/courses?id=21', ['TEACHER'], {courses:[course], 'course-drafts':[draft]})
  let requests = 0
  await page.route('**/course-drafts/21/generate', async route => {
    expect(route.request().method()).toBe('POST')
    expect(route.request().postDataJSON()).toEqual({version:'1'})
    requests++
    await route.fulfill({json:{body:'增加合成实训课时', skills:'合成实训技能点'}})
  })
  await page.getByRole('button',{name:'用获准课程和岗位依据生成草稿'}).click()
  const body = page.getByLabel('课程调整内容')
  await expect(body).toHaveValue('增加合成实训课时')
  await expect(page.getByLabel('技能点',{exact:true})).toHaveValue('合成实训技能点')
  await body.fill('教师核实后调整实训学时')
  await expect(page.getByText(course.body,{exact:true})).toBeVisible()
  await expect(page.getByRole('button',{name:'提交审批'})).toBeEnabled()
  expect(requests).toBe(1)
})
