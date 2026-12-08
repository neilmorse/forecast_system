import { expect,test, type Page, type BrowserContext } from '@playwright/test'
import { batchApi, gatewayResponse, gatewayStatus, login, preview, saveMapping, startBatch, environment,importDatabase,loopbackOrigin,scope,teacher } from './import-support'

test.use({ignoreHTTPSErrors:true})
async function checkWidths(page:Page) {
  for(const width of [390,768,1440]) {
    await page.setViewportSize({width,height:900})
    expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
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
  db.mysql('user_db', "INSERT INTO user_account(id,username,password_hash,status) SELECT 20103,'accept-lead',password_hash,'ACTIVE' FROM user_account WHERE id=10102; INSERT INTO user_role VALUES(20103,'PROGRAM_LEAD'); INSERT INTO scope_grant VALUES(20103,101)")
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
    const lead=await actor('accept-lead',teacher.passwordEnv)
    const instructor=await actor(teacher.username,teacher.passwordEnv)
    const analyst=await actor('synthetic-analyst-a','SYNTHETIC_ANALYST_A_PASSWORD')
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

    const report=await analyst.post('/reports',{title:'年度人才需求分析',body:'本期新增软件测试岗位，已建立课程改进记录。',publicationId})
    expect(report.status()).toBe(200)
    const created=await report.json()
    const reportPath='/reports/'+created.id
    expect((await instructor.get(reportPath+'/pdf')).status()).toBe(404)
    const review=await analyst.put(reportPath,{version:created.version,action:'SUBMIT'})
    expect(review.status()).toBe(200)
    const declined=await lead.put(reportPath,{version:(await review.json()).version,action:'RETURN',reason:'请明确岗位证据'})
    expect(declined.status()).toBe(200)
    const amended=await analyst.put(reportPath,{version:(await declined.json()).version,action:'SUBMIT',body:'依据测试员岗位证据，已完成课程调整。'})
    expect(amended.status()).toBe(200)
    const publish={version:(await amended.json()).version,action:'PUBLISH',reason:'已核对岗位依据与课程记录'}
    expect((await analyst.put(reportPath,publish)).status()).toBe(403)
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

test('AC-36/AC-37 三个登录会话在正式页面办理课程与报告，并下载已发布文件', async ({browser,baseURL},testInfo)=>{
  test.setTimeout(120000)
  const origin=loopbackOrigin(baseURL,'https:')
  const db=resetWorkflowScope()
  db.mysql('data_db',"UPDATE scope_source_policy SET teaching_fields=JSON_ARRAY('jobTitle','skillRequirements') WHERE scope_id=101 AND source_id=201")
  db.mysql('user_db', "INSERT INTO user_account(id,username,password_hash,status) SELECT 20103,'accept-lead',password_hash,'ACTIVE' FROM user_account WHERE id=10102; INSERT INTO user_role VALUES(20103,'PROGRAM_LEAD'); INSERT INTO scope_grant VALUES(20103,101)")
  const contexts:BrowserContext[]=[]
  async function user(username:string,passwordEnv:string) {
    const ctx=await browser.newContext({ignoreHTTPSErrors:true})
    contexts.push(ctx)
    const p=await ctx.newPage()
    p.setDefaultTimeout(12000)
    await p.goto(origin+'/login')
    await p.getByLabel('用户名').fill(username)
    await p.getByLabel('密码').fill(environment(passwordEnv))
    await p.getByRole('button',{name:'登录',exact:true}).click()
    await expect(p.getByRole('heading',{name:'产业数据看板'})).toBeVisible()
    return p
  }
  try {
    const analyst=await user('synthetic-analyst-a','SYNTHETIC_ANALYST_A_PASSWORD')
    await analyst.getByRole('link',{name:'数据导入与分析',exact:true}).click()
    const batch=await startBatch(analyst,origin,'standard.csv')
    await saveMapping(analyst,origin,batch.id)
    await gatewayStatus(await preview(analyst,origin,batch.id),200)
    const submit=gatewayResponse(analyst,origin,batchApi+'/'+batch.id+'/submit','POST')
    await analyst.getByRole('button',{name:'提交整批'}).click()
    await gatewayStatus(await submit,200)
    const lead=await user('accept-lead',teacher.passwordEnv)
    const instructor=await user(teacher.username,teacher.passwordEnv)
    await lead.getByRole('link',{name:'岗位与技能分析',exact:true}).click()
    await lead.getByRole('link',{name:'测试员',exact:true}).click()
    await lead.getByRole('link',{name:'依据此岗位提出建议'}).click()
    await expect(lead.getByText('当前范围暂无可见建议。')).toBeVisible()
    const title='软件测试实训 · '+batch.id
    const course='软件测试课程 · '+batch.id
    const evidence=await lead.getByLabel('依据发布编号').inputValue()
    await lead.getByLabel('建议标题').fill(title)
    await lead.getByLabel('建议内容').fill('根据岗位证据增设软件测试基础实训。')
    await lead.getByRole('button',{name:'创建建议'}).click()
    await lead.getByRole('link',{name:title,exact:true}).click()
    await checkWidths(lead)
    await lead.getByLabel('裁决理由').fill('岗位技能与专业培养方向一致')
    await lead.getByLabel('涉及课程').fill(course)
    await lead.getByRole('button',{name:'采纳建议'}).click()
    await expect(lead.getByText('已采纳 · 版本 2')).toBeVisible()
    await instructor.getByRole('link',{name:'课程与技能点',exact:true}).click()
    await instructor.getByRole('link',{name:course,exact:true}).click()
    await checkWidths(instructor)
    await instructor.getByLabel('课程调整内容').fill('学生设计软件边界测试用例并复核结果。')
    await instructor.getByLabel('技能点').fill('软件测试')
    await instructor.getByRole('button',{name:'提交审批'}).click()
    await expect(instructor.locator('article').filter({has:instructor.getByRole('link',{name:course,exact:true})})).toContainText('待审核 · 草稿版本 2')
    await lead.getByRole('link',{name:'课程与技能点',exact:true}).click()
    await lead.getByRole('link',{name:course,exact:true}).click()
    await lead.getByLabel('审批理由').fill('课程实训符合要求')
    await lead.getByRole('button',{name:'批准生效'}).click()
    await expect(lead.getByRole('heading',{name:course,exact:true})).toBeVisible()
    await instructor.reload()
    await instructor.getByLabel('用户名').fill(teacher.username)
    await instructor.getByLabel('密码').fill(environment(teacher.passwordEnv))
    await instructor.getByRole('button',{name:'登录',exact:true}).click()
    await expect(instructor.getByRole('heading',{name:course,exact:true})).toBeVisible()

    await analyst.getByRole('link',{name:'报告与成果',exact:true}).click()
    const reportTitle='校内人才需求报告 · '+batch.id
    await analyst.getByLabel('报告标题').fill(reportTitle)
    await analyst.getByLabel('依据发布编号').fill(evidence)
    await analyst.getByLabel('报告正文').fill('已按岗位证据完成课程调整与跨角色审批。')
    await analyst.getByRole('button',{name:'保存草稿'}).click()
    await analyst.getByRole('link',{name:reportTitle,exact:true}).click()
    await analyst.getByRole('button',{name:'提交审核'}).click()
    await expect(analyst.locator('article').filter({has:analyst.getByRole('link',{name:reportTitle,exact:true})})).toContainText('待审核 · 版本 2')
    await lead.getByRole('link',{name:'报告与成果',exact:true}).click()
    await lead.getByRole('link',{name:reportTitle,exact:true}).click()
    await lead.getByLabel('审核理由').fill('岗位和课程依据已核对')
    await lead.getByRole('button',{name:'审核发布'}).click()
    await expect(lead.getByRole('button',{name:'下载 PDF'})).toBeVisible()
    await instructor.getByRole('link',{name:'报告与成果',exact:true}).click()
    await instructor.getByRole('link',{name:reportTitle,exact:true}).click()
    const file=instructor.waitForEvent('download')
    await instructor.getByRole('button',{name:'下载 PDF'}).click()
    await (await file).saveAs(testInfo.outputPath('published-report.pdf'))
    const csv=instructor.waitForEvent('download')
    await instructor.getByRole('button',{name:'导出成果台账'}).click()
    await (await csv).saveAs(testInfo.outputPath('results.csv'))
    await checkWidths(instructor)
    const receipt=db.mysql('data_db',`SELECT CONCAT(status,':',version,':',author_id,':',reviewer_id) FROM campus_report WHERE title='校内人才需求报告 · ${batch.id}'`)
    expect(receipt).toBe('PUBLISHED:3:10101:20103')
    db.mysql('user_db', "INSERT INTO user_account(id,username,password_hash,status) SELECT 20102,'accept-auditor',password_hash,'ACTIVE' FROM user_account WHERE id=10102; INSERT INTO user_role VALUES(20102,'AUDITOR'); INSERT INTO scope_grant VALUES(20102,101)")
    const auditor=await user('accept-auditor',teacher.passwordEnv)
    await auditor.getByRole('link',{name:'系统管理'}).click()
    const audit=auditor.getByRole('region',{name:'课程审批审计'})
    await expect(audit.getByRole('row').filter({hasText:'课程实训符合要求'}).first()).toContainText('20103')
    await checkWidths(auditor)
  } finally {for(const ctx of contexts) await ctx.close()}
})
