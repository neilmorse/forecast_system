import { execFileSync } from 'node:child_process'
import { expect,test, type Page, type BrowserContext } from '@playwright/test'
import { addRoleAccount, analyst, otherScopeAnalyst, importFile, submitLogin, batchApi, gatewayResponse, gatewayStatus, login, preview, saveMapping, startBatch, environment,importDatabase,loopbackOrigin,scope,teacher } from './import-support'

test.use({ignoreHTTPSErrors:true})
async function checkWidths(page:Page) {
  for(const width of [390,768,1440]) {
    await page.setViewportSize({width,height:900})
    await expect.poll(()=>page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  }
}
// These two workflows share a disposable scope. Clear their dependent rows before resetting publications.
function resetWorkflowScope() {
  const db=importDatabase('M1')
  const sql=[
    'START TRANSACTION',
    'DELETE FROM curriculum_db.course_audit WHERE scope_id=101',
    'DELETE FROM curriculum_db.course_draft WHERE scope_id=101',
    'DELETE FROM curriculum_db.effective_course WHERE scope_id=101',
    'DELETE FROM curriculum_db.course_system WHERE scope_id=101',
    'DELETE FROM curriculum_db.suggestion WHERE scope_id=101',
    'DELETE FROM data_db.campus_report WHERE scope_id=101',
    "DELETE FROM data_db.business_audit WHERE scope_id=101 AND LEFT(action,7)='REPORT_'",
    'COMMIT',
  ].join(';')
  db.compose('exec','-T','mysql','sh','-ec','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -e "$1"','mysql',sql)
  db.resetBaseline()
  return db
}
test('AC-36 教师与负责人独立会话完成建议裁决、退回重提、批准及生效版本回查', async ({ browser,baseURL }) => {
  const db=resetWorkflowScope()
  const leadAccount = addRoleAccount(db, 'PROGRAM_LEAD')
  db.mysql('data_db',"UPDATE scope_source_policy SET teaching_fields=JSON_ARRAY('jobTitle','skillRequirements') WHERE scope_id=101 AND source_id=201")
  const origin=loopbackOrigin(baseURL,'https:')
  const path=origin+'/api'+scope
  const scopes:BrowserContext[]=[]
  async function actor(username:string,password:string) {
    const context=await browser.newContext({ignoreHTTPSErrors:true})
    scopes.push(context)
    const login=await context.request.post(origin+'/api/session',{data:{username,password:environment(password)}})
    expect(login.status()).toBe(200)
    const headers={Authorization:'Bearer '+(await login.json()).accessToken}
    return {
      get:(suffix:string)=>context.request.get(path+suffix,{headers}),
      post:(suffix:string,data:object)=>context.request.post(path+suffix,{headers,data}),
      put:(suffix:string,data:object)=>context.request.put(path+suffix,{headers,data}),
    }
  }
  try {
    const lead=await actor(leadAccount.username,leadAccount.passwordEnv)
    const instructor=await actor(teacher.username,teacher.passwordEnv)
    const author=await actor(analyst.username,analyst.passwordEnv)
    const importer=await browser.newContext({ignoreHTTPSErrors:true})
    scopes.push(importer)
    const page=await importer.newPage()
    await login(page,origin)
    const batch=await startBatch(page,origin,'standard.csv')
    await saveMapping(page,origin,batch.id)
    await gatewayStatus(await preview(page,origin,batch.id),200)
    const submitted=gatewayResponse(page,origin,batchApi+'/'+batch.id+'/submit','POST')
    await page.getByRole('button',{name:'提交整批'}).click()
    await gatewayStatus(await submitted,200)
    const roles=await (await lead.get('/teaching-analysis?page=1&size=20')).json()
    const publicationId=roles.items.find((item:{fields:{jobTitle:string}})=>item.fields.jobTitle==='测试员').id
    const response=await lead.post('/suggestions',{publicationId,title:'增加软件测试实训',body:'基于软件测试岗位证据，新增自动化测试练习。'})
    expect(response.status()).toBe(200)
    const advice=await response.json()
    const course='软件质量实训'+advice.id
    const decision={version:advice.version,action:'ACCEPT',reason:'与授权岗位技能一致',course}
    expect((await instructor.put('/suggestions/'+advice.id,decision)).status()).toBe(403)
    expect((await lead.put('/suggestions/'+advice.id,decision)).status()).toBe(200)
    expect((await lead.put('/suggestions/'+advice.id,decision)).status()).toBe(409)
    const drafts=await (await instructor.get('/course-drafts')).json()
    let draft=drafts.find((d:{suggestionId:string})=>d.suggestionId===advice.id)
    const draftPath='/course-drafts/'+draft.id
    const edit={action:'SUBMIT',version:draft.version,body:'编写测试用例并运行回归测试',skills:'软件测试'}
    const pending=await instructor.put(draftPath,edit)
    expect(pending.status()).toBe(200)
    const leadQueue=await (await lead.get('/course-drafts')).json()
    draft=leadQueue.find((d:{id:string})=>d.id===draft.id)
    expect(draft.status).toBe('PENDING')
    expect((await instructor.put(draftPath,{version:draft.version,action:'APPROVE',reason:'合格'})).status()).toBe(403)
    const returned=await lead.put(draftPath,{version:draft.version,action:'RETURN',reason:'请补充验收标准'})
    expect(returned.status()).toBe(200)
    const resubmitted=await instructor.put(draftPath,{...edit,version:(await returned.json()).version,body:'测试用例通过后提交覆盖率记录'})
    expect(resubmitted.status()).toBe(200)
    const approved=await lead.put(draftPath,{version:(await resubmitted.json()).version,action:'APPROVE',reason:'覆盖率记录可验收'})
    expect(approved.status()).toBe(200)
    expect(await (await instructor.get('/courses')).json()).toEqual(expect.arrayContaining([expect.objectContaining({name:course,body:'测试用例通过后提交覆盖率记录',version:'1'})]))

    const report=await author.post('/reports',{title:'年度人才需求分析',body:'本期新增软件测试岗位，已建立课程改进记录。',publicationId})
    expect(report.status()).toBe(200)
    const created=await report.json()
    const reportPath='/reports/'+created.id
    expect((await instructor.get(reportPath+'/pdf')).status()).toBe(404)
    const review=await author.put(reportPath,{version:created.version,action:'SUBMIT'})
    expect(review.status()).toBe(200)
    const declined=await lead.put(reportPath,{version:(await review.json()).version,action:'RETURN',reason:'请明确岗位证据'})
    expect(declined.status()).toBe(200)
    const amended=await author.put(reportPath,{version:(await declined.json()).version,action:'SUBMIT',body:'依据测试员岗位证据，已完成课程调整。'})
    expect(amended.status()).toBe(200)
    const publish={version:(await amended.json()).version,action:'PUBLISH',reason:'已核对岗位依据与课程记录'}
    expect((await author.put(reportPath,publish)).status()).toBe(403)
    const competing=await Promise.all([lead.put(reportPath,publish),lead.put(reportPath,publish)])
    expect(competing.map(r=>r.status()).sort()).toEqual([200,409])
    const published=await (await instructor.get('/reports')).json()
    expect(published.find((r:{id:string})=>r.id===created.id).status).toBe('PUBLISHED')
    const pdf=await instructor.get(reportPath+'/pdf')
    expect(pdf.status()).toBe(200)
    expect((await pdf.body()).subarray(0,5).toString()).toBe('%PDF-')
    const ledger=await instructor.get('/reports/export')
    expect(ledger.status()).toBe(200)
    expect(await ledger.text()).toContain('年度人才需求分析')

  } finally { for (const context of scopes) await context.close() }
})

interface WorkflowSession {
  db: ReturnType<typeof resetWorkflowScope>
  origin: string
  batchId: string
  evidence: string
  user: (role: 'TEACHER' | 'PROGRAM_LEAD' | 'AUDITOR') => Promise<Page>
}

const workflow = test.extend<{ workspace: WorkflowSession }>({
  workspace: async ({ page, browser, baseURL }, use) => {
    const db = resetWorkflowScope()
    db.mysql('data_db', "UPDATE scope_source_policy SET teaching_fields=JSON_ARRAY('jobTitle','skillRequirements') WHERE scope_id=101 AND source_id=201")
    const origin = loopbackOrigin(baseURL, 'https:')
    await login(page, origin)
    const batchId = await importFile(page, origin, 'standard.csv')
    await page.getByRole('link', { name: '岗位与技能分析', exact: true }).click()
    await page.getByRole('table', { name: '岗位明细' }).getByRole('link', { name: '测试员', exact: true }).click()
    const evidence = new URL(page.url()).searchParams.get('publication')
    if (!evidence || !/^\d+$/.test(evidence)) throw new Error('缺少已导入岗位的依据发布编号')
    const contexts: BrowserContext[] = []
    async function user(role: 'TEACHER' | 'PROGRAM_LEAD' | 'AUDITOR') {
      const account = role === 'TEACHER' ? teacher : addRoleAccount(db, role)
      const context = await browser.newContext({ ignoreHTTPSErrors: true })
      contexts.push(context)
      const actor = await context.newPage()
      await login(actor, origin, account)
      return actor
    }
    try {
      await use({ db, origin, batchId, evidence, user })
    } finally {
      for (const context of contexts) await context.close()
    }
  },
})

workflow('AC-08/AC-09/AC-16/AC-36 退回重提保留正式课程内容与技能点，批准后生效版本递增', async ({ workspace }) => {
  const { db, batchId, evidence, origin, user } = workspace
  const course = '软件测试课程' + batchId
  const title = '软件测试建议' + batchId
  const oldBody = '课堂讲解测试原则'
  const newBody = '学生提交边界用例与覆盖率记录'
  const oldSkill = '测试基础'
  const newSkill = '边界测试'
  db.compose('exec', '-T', 'mysql', 'sh', '-ec', 'MYSQL_PWD="$CURRICULUM_DB_PASSWORD" exec mysql -h127.0.0.1 -ucurriculum_service curriculum_db --default-character-set=utf8mb4 -e "$1"',
    'mysql', `INSERT INTO effective_course(scope_id,name,body,skills,version,approved_by,effective_at)
    VALUES (101,'${course}','${oldBody}','${oldSkill}',1,20103,UTC_TIMESTAMP(6))`)
  const lead = await user('PROGRAM_LEAD')
  const instructor = await user('TEACHER')
  await lead.getByRole('link', { name: '岗位与技能分析', exact: true }).click()
  await lead.getByRole('table', { name: '岗位明细' }).getByRole('link', { name: '测试员', exact: true }).click()
  await lead.getByRole('link', { name: '依据此岗位提出建议' }).click()
  await expect(lead.getByLabel('依据发布编号')).toHaveValue(evidence)
  await expect(lead.getByText('当前范围暂无可见建议。')).toBeVisible()
  await lead.getByLabel('建议标题').fill(title)
  await lead.getByLabel('建议内容').fill('根据岗位证据增加测试实训')
  await lead.getByRole('button', { name: '创建建议' }).click()
  await lead.getByRole('link', { name: title, exact: true }).click()
  await checkWidths(lead)
  await lead.getByLabel('裁决理由').fill('岗位技能与培养方向一致')
  await lead.getByLabel('涉及课程').fill(course)
  await lead.getByRole('button', { name: '采纳建议' }).click()
  await expect(lead.getByText('已采纳 · 版本 2')).toBeVisible()
  await expect(lead.getByText('裁决理由 · 岗位技能与培养方向一致')).toBeVisible()

  async function openDraft(actor: Page) {
    // Re-enter through navigation to read the other session's latest decision.
    await actor.getByRole('navigation', { name: '主导航' }).getByRole('link', { name: '课程与技能点' }).click()
    await actor.getByRole('link', { name: course, exact: true }).click()
  }
  async function effective(actor: Page, version: number, body: string, skill: string) {
    const section = actor.locator('section').filter({ has: actor.getByRole('heading', { name: '生效课程', exact: true }) }).last()
    await expect(section.getByRole('heading', { name: course, exact: true })).toBeVisible()
    await expect(section.getByText(body, { exact: true })).toBeVisible()
    await expect(section.getByText(skill, { exact: true })).toBeVisible()
    await expect(section).toContainText('生效版本 ' + version)
  }
  await openDraft(instructor)
  await checkWidths(instructor)
  await instructor.getByLabel('课程调整内容').fill('编写边界用例')
  await instructor.getByRole('textbox', { name: '技能点', exact: true }).fill(newSkill)
  await instructor.getByRole('button', { name: '提交审批' }).click()
  await expect(instructor.getByText('待审核 · 草稿版本 2')).toBeVisible()
  await openDraft(lead)
  await effective(lead, 1, oldBody, oldSkill)
  await lead.getByLabel('审批理由').fill('请补充覆盖率记录')
  await lead.getByRole('button', { name: '退回修改' }).click()
  await expect(lead.getByText('已退回 · 草稿版本 3')).toBeVisible()
  await instructor.reload()
  await submitLogin(instructor, origin, teacher)
  await expect(instructor.getByText('审批理由 · 请补充覆盖率记录')).toBeVisible()
  await effective(instructor, 1, oldBody, oldSkill)
  await instructor.getByLabel('课程调整内容').fill(newBody)
  await instructor.getByRole('button', { name: '提交审批' }).click()
  await expect(instructor.getByText('待审核 · 草稿版本 4')).toBeVisible()
  await lead.getByRole('link', { name: '产业数据看板', exact: true }).click()
  await openDraft(lead)
  await effective(lead, 1, oldBody, oldSkill)
  await lead.getByLabel('审批理由').fill('课程实训符合要求')
  await lead.getByRole('button', { name: '批准生效' }).click()
  await expect(lead.getByText('已批准 · 草稿版本 5')).toBeVisible()
  await instructor.reload()
  await submitLogin(instructor, origin, teacher)
  await effective(instructor, 2, newBody, newSkill)
  const auditor = await user('AUDITOR')
  await auditor.getByRole('link', { name: '系统管理' }).click()
  const audit = auditor.getByRole('region', { name: '课程审批审计' })
  const draftId = new URL(instructor.url()).searchParams.get('id')
  const events = audit.getByRole('row').filter({ has: auditor.getByRole('cell', { name: '课程草稿 ' + draftId, exact: true }) })
  for (const [version, action, actor] of [['2', '提交审批', String(teacher.id)], ['3', '退回', '20103'],
    ['4', '提交审批', String(teacher.id)], ['5', '批准生效', '20103']]) {
    const event = events.filter({ has: auditor.getByRole('cell', { name: version, exact: true }) })
    await expect(event.getByRole('cell', { name: action, exact: true })).toBeVisible()
    await expect(event.getByRole('cell', { name: actor, exact: true })).toBeVisible()
  }
  await expect(events.filter({ hasText: '课程实训符合要求' })).toContainText('20103')
  await checkWidths(auditor)
})

workflow('AC-10/AC-37 发布稿正文、PDF、成果台账与只读报告审计按对象和版本对应', async ({ page, browser, workspace }, testInfo) => {
  const { db, origin, batchId, evidence, user } = workspace
  const lead = await user('PROGRAM_LEAD')
  const instructor = await user('TEACHER')
  const title = '校内人才需求报告 · ' + batchId
  const body = '已按岗位证据完成课程调整与跨角色审批。'
  await page.getByRole('link', { name: '报告与成果', exact: true }).click()
  await page.getByLabel('报告标题').fill(title)
  await page.getByLabel('依据发布编号').fill(evidence)
  await page.getByLabel('报告正文').fill(body)
  await page.getByRole('button', { name: '保存草稿' }).click()
  await page.getByRole('link', { name: title, exact: true }).click()
  const reportId = new URL(page.url()).searchParams.get('id')
  if (!reportId || !/^\d+$/.test(reportId)) throw new Error('缺少报告编号')
  await page.getByRole('button', { name: '提交审核' }).click()
  await expect(page.getByText('待审核 · 版本 2')).toBeVisible()
  await lead.getByRole('link', { name: '报告与成果', exact: true }).click()
  await lead.getByRole('link', { name: title, exact: true }).click()
  await lead.getByLabel('审核理由').fill('岗位和课程依据已核对')
  const published = gatewayResponse(lead, origin, '/api' + scope + '/reports/' + reportId, 'PUT')
  await lead.getByRole('button', { name: '审核发布' }).click()
  const receipt = await published
  await gatewayStatus(receipt, 200)
  const { publishedAt } = await receipt.json()
  await expect(lead.getByRole('button', { name: '下载 PDF' })).toBeVisible()
  await instructor.getByRole('link', { name: '报告与成果', exact: true }).click()
  await instructor.getByRole('link', { name: title, exact: true }).click()
  await expect(instructor.locator('#report-reader')).toContainText(body)
  const pdf = instructor.waitForEvent('download')
  await instructor.getByRole('button', { name: '下载 PDF' }).click()
  const pdfPath = testInfo.outputPath('published-report.pdf')
  await (await pdf).saveAs(pdfPath)
  const content = execFileSync('pdftotext', ['-layout', pdfPath, '-'], { encoding: 'utf8' }).replace(/\s+/g, '')
  for (const value of [title, body, '版本 3', '岗位依据 ' + evidence]) expect(content).toContain(value.replace(/\s+/g, ''))
  await page.getByRole('navigation', { name: '主导航' }).getByRole('link', { name: '报告与成果' }).click()
  await page.getByLabel('报告标题').fill(title + '（草稿）')
  await page.getByLabel('依据发布编号').fill(evidence)
  await page.getByLabel('报告正文').fill('仍在编制的合成报告')
  await page.getByRole('button', { name: '保存草稿' }).click()
  await expect(page.getByRole('link', { name: title + '（草稿）', exact: true })).toBeVisible()
  async function exportLedger(reader: Page, filename: string) {
    const csv = reader.waitForEvent('download')
    await reader.getByRole('button', { name: '导出成果台账' }).click()
    const csvPath = testInfo.outputPath(filename)
    await (await csv).saveAs(csvPath)
    return JSON.parse(execFileSync('python3', ['-c',
      "import csv,json,sys; print(json.dumps(list(csv.DictReader(open(sys.argv[1], encoding='utf-8-sig', newline='')))))", csvPath], { encoding: 'utf8' }))
  }
  expect(await exportLedger(instructor, 'results.csv')).toEqual([{ 报告编号: reportId, 标题: title, 版本: '3', 编制人: String(analyst.id),
    审核人: '20103', 发布时间: publishedAt, 依据发布编号: evidence }])
  const foreign = await browser.newContext({ ignoreHTTPSErrors: true })
  try {
    const reader = await foreign.newPage()
    await login(reader, origin, otherScopeAnalyst)
    await reader.getByRole('link', { name: '报告与成果', exact: true }).click()
    await expect(reader.getByText('当前范围暂无可见报告。')).toBeVisible()
    expect(await exportLedger(reader, 'scope-102.csv')).toEqual([])
  } finally {
    await foreign.close()
  }
  await checkWidths(instructor)
  expect(db.mysql('data_db', `SELECT CONCAT(status,':',version,':',author_id,':',reviewer_id) FROM campus_report WHERE id=${reportId}`))
    .toBe('PUBLISHED:3:10101:20103')
  const auditor = await user('AUDITOR')
  await auditor.getByRole('link', { name: '系统管理' }).click()
  const log = auditor.locator('section').filter({ has: auditor.getByRole('heading', { name: '业务审计', exact: true }) }).last()
  for (const [action, actor, version] of [['编制报告', String(analyst.id), '1'], ['提交报告', String(analyst.id), '2'], ['发布报告', '20103', '3']]) {
    const event = log.getByRole('row').filter({ has: auditor.getByRole('cell', { name: action, exact: true }) })
      .filter({ has: auditor.locator('td:nth-child(4)').and(auditor.getByRole('cell', { name: reportId, exact: true })) })
    await expect(event).toHaveCount(1)
    const cells = await event.getByRole('cell').allTextContents()
    expect(cells.slice(1)).toEqual([actor, action, reportId, version])
    expect(cells[0]).toMatch(/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d+Z$/)
  }
})

workflow('AC-41 新建体系和课程草稿、导出完整大纲、重复同步产业技能标签', async ({ workspace }) => {
  const { user, batchId } = workspace
  const instructor = await user('TEACHER')
  await instructor.getByRole('link', { name: '课程与技能点', exact: true }).click()
  await instructor.getByRole('button', { name: '新建课程体系', exact: true }).click()
  const form = instructor.getByRole('dialog')
  const major = '软件工程验收' + batchId
  await form.getByLabel('专业名称').fill(major)
  await form.getByLabel('学年').fill('2027-2028')
  await form.getByLabel('版本号').fill('V4.0')
  await form.getByRole('button', { name: '创建课程体系', exact: true }).click()
  await expect(instructor.locator('.system-bar b')).toContainText(major)
  await instructor.getByRole('button', { name: '新增课程', exact: true }).click()
  await form.getByLabel('课程名称').fill('控制工程')
  await form.getByLabel('课程编码').fill('CE-101')
  await form.getByLabel('课程定位与能力目标').fill('能建立控制系统模型')
  await form.getByLabel('课程大纲', { exact: true }).fill('实验一：系统建模')
  await form.getByRole('button', { name: '保存并创建课程' }).click()
  await expect(instructor.locator('#course-review')).toContainText('草稿版本 1')
  await instructor.getByRole('button', { name: '新增技能点', exact: true }).click()
  await instructor.locator('.editor').getByLabel('知识技能点', { exact: true }).fill('系统建模')
  await instructor.getByRole('button', { name: '添加教学单元' }).click()
  await instructor.getByLabel('单元名称').fill('建模实训')
  await instructor.getByLabel('单元学时').fill('8')
  await instructor.getByRole('button', { name: '提交审批' }).click()
  await expect(instructor.locator('#course-review')).toContainText('待审核 · 草稿版本 2')
  const lead = await user('PROGRAM_LEAD')
  await lead.getByRole('link', { name: '课程与技能点', exact: true }).click()
  await lead.locator('#course-review').getByRole('link', { name: '控制工程' }).click()
  await lead.getByLabel('审批理由').fill('已核对单元与目标')
  await lead.getByRole('button', { name: '批准生效' }).click()
  await expect(lead.locator('.detail .green')).toHaveText('已发布')
  const downloaded = lead.waitForEvent('download')
  await lead.getByRole('button', { name: '导出课程大纲' }).click()
  const stream = await (await downloaded).createReadStream()
  const parts: Buffer[] = []
  for await (const chunk of stream!) parts.push(Buffer.from(chunk))
  const outline = Buffer.concat(parts).toString('utf8')
  for (const text of [major, 'CE-101', '实验一：系统建模', '系统建模', '建模实训　8 学时', '已发布']) expect(outline).toContain(text)
  const sync = lead.getByRole('button', { name: '同步产业技能标签' })
  await sync.click()
  await expect(lead.getByRole('status')).toContainText('已同步')
  const first = await lead.getByRole('status').innerText()
  await sync.click()
  await expect(lead.getByRole('status')).toHaveText(first)
  await checkWidths(lead)
})
