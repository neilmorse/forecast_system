import { expect, test, type Browser, type BrowserContext, type Page } from '@playwright/test'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, writeFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { addRoleAccount, analyst, environment, importDatabase, importFile, login, loopbackOrigin, otherScopeAnalyst, root, scope, teacher, verifyModelMode } from './import-support'

test.use({ignoreHTTPSErrors:true})
type Db = ReturnType<typeof importDatabase>
type Account = Pick<typeof analyst,'username'|'passwordEnv'>
const path = '/api' + scope
async function apiUser(browser:Browser, contexts:BrowserContext[], origin:string, account:Account) {
  const context=await browser.newContext({baseURL:origin,ignoreHTTPSErrors:true})
  contexts.push(context)
  const signed=await context.request.post('/api/session',{data:{username:account.username,password:environment(account.passwordEnv)}})
  expect(signed.status()).toBe(200)
  const headers={Authorization:'Bearer '+(await signed.json()).accessToken}
  return async(method:string,resource:string,expected:number,data?:unknown)=>{
    const timeout=method==='POST' && resource==='/analysis-tasks' ? 220000 : resource.endsWith('/generate') ? 125000 : 30000
    const response=await context.request.fetch(path+resource,{method,headers,data,timeout})
      .catch(()=>{throw new Error(method+' '+resource+' 未收到网关响应')})
    expect(response.status(),method+' '+resource).toBe(expected)
    return response
  }
}
function curriculum(db:Db, sql:string) {
  return db.compose('exec','-T','mysql','sh','-ec',
    'MYSQL_PWD="$CURRICULUM_DB_PASSWORD" exec mysql -h127.0.0.1 -ucurriculum_service curriculum_db --default-character-set=utf8mb4 -NBe "$1"','mysql',sql).trim()
}

test('AC-03/AC-04/AC-13/AC-17 合成定期来源与人工导入对账，限流暂停后经核验恢复',async({browser,page,baseURL})=>{
  const db=importDatabase('M3'), origin=loopbackOrigin(baseURL,'https:')
  db.resetBaseline()
  const admin=addRoleAccount(db,'SYSTEM_ADMIN'), contexts:BrowserContext[]=[]
  const dir=mkdtempSync(join(tmpdir(),'scheduled-feed-'))
  const workerName=analyst.username+'-scheduled'
  db.mysql('user_db',`INSERT INTO user_account(id,username,password_hash,status) SELECT 29101,'${workerName}',password_hash,'ACTIVE' FROM user_account WHERE id=${otherScopeAnalyst.id};
    INSERT INTO user_role VALUES(29101,'DATA_ANALYST');INSERT INTO scope_grant VALUES(29101,101)`)
  const header='企业名称,岗位名称,来源渠道,取得时间,发布编号,出处,招聘人数\n'
  const first='合成企业,测试岗位,合成招聘公告甲,2026-12-01T08:00:00+08:00,AC04-A,合成公告,3\n'
  const second='合成企业,测试岗位,合成招聘公告甲,2026-12-02T08:00:00+08:00,AC04-B,独立公告,\n'
  const feed=join(dir,'feed.json')
  function run(status:number) {
    writeFileSync(feed,JSON.stringify({status,file:'source.csv'}))
    return execFileSync('python3',[join(root,'deploy/jobs/synthetic-source.py'),'--once','--origin',origin,
      '--ca',environment('NGINX_CERT_FILE'),'--scope','101','--source','201','--feed',feed],
      {env:{...process.env,SCHEDULE_ACCOUNT:workerName,SCHEDULE_PASSWORD:environment(otherScopeAnalyst.passwordEnv)},encoding:'utf8'}).trim()
  }
  try {
    await login(page,origin)
    await importFile(page,origin,{name:'manual.csv',mimeType:'text/csv',buffer:Buffer.from(header+first)})
    writeFileSync(join(dir,'source.csv'),header+first+second)
    const manage=await apiUser(browser,contexts,origin,admin)
    await manage('PUT','/scheduled-sources/201',204,{version:'0',workerId:'29101',periodSeconds:3600})
    expect(run(200)).toBe('SUCCESS')
    const author=await apiUser(browser,contexts,origin,analyst)
    const result=await (await author('GET','/industry-analysis?page=1&size=1',200)).json()
    expect(result).toMatchObject({publicationCount:2,knownHeadcount:'3',missingHeadcountCount:1})
    expect(result.items[0].possibleDuplicate).toBe(true)
    for(const [code,reason] of [[401,'AUTH_EXPIRED'],[403,'DENIED'],[429,'RATE_LIMIT']] as const) {
      db.mysql('data_db','UPDATE scheduled_source SET due_at=UTC_TIMESTAMP(6) WHERE scope_id=101 AND source_id=201')
      expect(run(code)).toBe('PAUSE')
      expect(run(200)).toBe('PAUSED')
      const rows=await (await manage('GET','/scheduled-sources',200)).json()
      const paused=rows.find((r:{id:string})=>r.id==='201')
      expect(paused.pauseReason).toBe(reason); expect(paused.lastSuccess).toBeTruthy();expect(paused.gapSince).toBeTruthy()
      await manage('PUT','/scheduled-sources/201',204,{action:'RESUME',version:paused.version,authorizationVerified:true})
      expect(run(200)).toBe('SUCCESS')
    }
    const events=await (await manage('GET','/scheduled-sources/201/history',200)).json()
    expect(events.filter((e:{action:string})=>e.action==='PAUSE')).toHaveLength(3)
  }finally{
    db.mysql('data_db','DELETE FROM scheduled_source_event WHERE scope_id=101 AND source_id=201; DELETE FROM scheduled_source WHERE scope_id=101 AND source_id=201')
    db.mysql('user_db',`START TRANSACTION; DELETE FROM revoked_token WHERE user_id=29101;
      DELETE FROM scope_grant WHERE user_id=29101; DELETE FROM user_role WHERE user_id=29101;
      DELETE FROM user_account WHERE id=29101; COMMIT;`)
    await Promise.all(contexts.map(c=>c.close()));rmSync(dir,{recursive:true,force:true})
  }
})

test('AC-06/AC-07/AC-10/AC-16/AC-34 教学依据、课程覆盖、协同岗位占比及登录审计',async({browser,page,baseURL})=>{
  const db=importDatabase('M3'), origin=loopbackOrigin(baseURL,'https:'), contexts:BrowserContext[]=[]
  db.resetBaseline()
  const manager=addRoleAccount(db,'SYSTEM_ADMIN'), leader=addRoleAccount(db,'PROGRAM_LEAD'),auditor=addRoleAccount(db,'AUDITOR')
  const courseName='合成覆盖核实专用课程'
  try {
    await login(page,origin)
    const evidenceCsv='企业名称,岗位名称,来源渠道,取得时间,原始链接,出处,发布编号,技能要求\n合成企业,测试员,合成招聘公告甲,2026-12-01T08:00:00+08:00,https://example.test/jobs/coverage,合成岗位,TEST-COVERAGE,软件测试\n合成企业,算法员,合成招聘公告甲,2026-12-01T08:00:00+08:00,,合成公告,AI-UNVERIFIED,模型测试\n'
    await importFile(page,origin,{name:'coverage.csv',mimeType:'text/csv',buffer:Buffer.from(evidenceCsv)})
    const author=await apiUser(browser,contexts,origin,analyst), instructor=await apiUser(browser,contexts,origin,teacher)
    const manage=await apiUser(browser,contexts,origin,manager),lead=await apiUser(browser,contexts,origin,leader)
    const audit=await apiUser(browser,contexts,origin,auditor)
    const log=await (await audit('GET','/access/login-audit',200)).json()
    expect(log.some((r:{userId:string;outcome:string})=>r.userId===String(teacher.id) && r.outcome==='SUCCESS')).toBe(true)
    await instructor('GET','/access/login-audit',403)
    const analysis=async()=>await (await author('GET','/industry-analysis?page=1&size=20',200)).json()
    const item=(await analysis()).items.find((r:{fields:{jobTitle:string}})=>r.fields.jobTitle==='测试员')
    const id=item.id, classification='/recruitment-publications/'+id+'/classification'
    const old=await (await author('GET',classification,200)).json()
    await author('PUT',classification,200,{...old,collaboration:'AI_ABSENT',collaborationField:'skillRequirements'})
    expect(await analysis()).toMatchObject({collaborationReviewed:1,collaborationRequired:0})
    const current=await (await author('GET',classification,200)).json()
    await author('PUT',classification,200,{...current,collaboration:'AI_REQUIRED',collaborationField:'skillRequirements'})
    await page.getByRole('link',{name:'产业数据看板',exact:true}).click()
    const metric=page.getByRole('article').filter({hasText:'AI 协同岗位占比'})
    await expect(metric.locator('strong')).toHaveText('100')
    await expect(metric).toContainText('有协作要求 1 / 已核实 1 · 待核实 1')
    const policy=async(fields:string[],modelFields:string[]=[])=>{
      const all=await (await manage('GET','/source-policies',200)).json()
      const p=all.find((r:{id:string})=>r.id==='201')
      await manage('PUT','/source-policies/201',204,{version:p.version,teachingFields:fields,modelFields,leadVerifyOriginal:true})
    }
    await policy(['jobTitle'])
    const evidence='/course-evidence/'+id
    expect(await (await instructor('GET',evidence,200)).json()).toMatchObject({hasContext:false})
    expect((await (await lead('GET',evidence,200)).json()).originalUrls.length).toBeGreaterThan(0)
    await policy(['jobTitle','skillRequirements'])
    const teaching=await (await instructor('GET',evidence,200)).json()
    expect(teaching.hasContext).toBe(true);expect(teaching.originalUrls).toBeUndefined()
    curriculum(db,`INSERT INTO effective_course(scope_id,name,body,skills,version,approved_by,effective_at) VALUES(101,'${courseName}','课堂讲解测试原则','测试基础',1,20103,UTC_TIMESTAMP(6))`)
    const course=curriculum(db,`SELECT id FROM effective_course WHERE scope_id=101 AND name='${courseName}'`)
    const coverage='/course-coverage?courseId='+course+'&publicationId='+id
    expect((await (await instructor('GET',coverage,200)).json()).assessments).toHaveLength(0)
    const row={courseId:course,courseVersion:'1',publicationId:id,publicationVersion:teaching.publicationVersion,field:'skillRequirements',ability:'软件测试'}
    await instructor('PUT','/course-coverage',204,{...row,version:'0',conclusion:'GAP',basis:'现行大纲尚无测试实训'})
    const teacherContext=await browser.newContext({ignoreHTTPSErrors:true})
    contexts.push(teacherContext)
    const teacherPage=await teacherContext.newPage()
    await login(teacherPage,origin,teacher)
    await teacherPage.getByRole('link',{name:'岗位与技能分析',exact:true}).click()
    await teacherPage.getByRole('table',{name:'岗位明细'}).getByRole('link',{name:'测试员',exact:true}).click()
    await teacherPage.getByRole('button',{name:'查看教学依据与课程覆盖'}).click()
    await teacherPage.getByLabel('用于覆盖核实的生效课程').selectOption(course)
    await expect(teacherPage.getByText('软件测试 · 未覆盖 · 现行大纲尚无测试实训')).toBeVisible()
    await teacherPage.getByLabel('岗位能力原词').fill('软件测试')
    await teacherPage.getByLabel('覆盖结论').selectOption('COVERED')
    await teacherPage.getByLabel('课程或实训依据').fill('教师核实本学期测试实训记录')
    await teacherPage.getByRole('button',{name:'保存覆盖核实'}).click()
    await expect(teacherPage.getByText('软件测试 · 已覆盖 · 教师核实本学期测试实训记录')).toBeVisible()
    expect((await (await lead('GET',coverage,200)).json()).assessments[0]).toMatchObject({conclusion:'COVERED',version:'2'})
    await policy(['jobTitle'])
    expect((await (await lead('GET',coverage,200)).json()).assessments).toHaveLength(0)
  }finally{
    curriculum(db,`DELETE w FROM course_coverage w JOIN effective_course c ON c.id=w.course_id WHERE c.scope_id=101 AND c.name='${courseName}';DELETE FROM effective_course WHERE scope_id=101 AND name='${courseName}'`)
    await Promise.all(contexts.map(c=>c.close()))
  }
})

test('AC-10 审计员跨页查阅已知账号的拒绝登录，只显示本范围事件',async({page,baseURL})=>{
  const db=importDatabase('M3'), origin=loopbackOrigin(baseURL,'https:')
  db.resetBaseline()
  const auditor=addRoleAccount(db,'AUDITOR')
  const denied=await page.request.post(origin+'/api/session',{data:{username:teacher.username,password:crypto.randomUUID()}})
  expect(denied.status()).toBe(401)
  const deniedAt=db.mysql('user_db',`SELECT DATE_FORMAT(occurred_at,'%Y-%m-%dT%H:%i:%s.%fZ')
    FROM login_audit WHERE scope_id=101 AND user_id=${teacher.id} AND outcome='DENIED' ORDER BY id DESC LIMIT 1`)
  expect(deniedAt).toBeTruthy()
  const fixtureTime='2000-01-01 01:02:03'
  const events=Array.from({length:100},()=>`(101,${analyst.id},'SUCCESS','${fixtureTime}')`)
  events.push(`(102,${otherScopeAnalyst.id},'SUCCESS','${fixtureTime}')`)
  try {
    db.mysql('user_db','INSERT INTO login_audit(scope_id,user_id,outcome,occurred_at) VALUES '+events.join(','))
    await login(page,origin,auditor)
    await page.getByRole('link',{name:'系统管理'}).click()
    const log=page.getByRole('region',{name:'登录审计'})
    const deniedEvent=log.getByRole('row').filter({has:page.getByRole('cell',{name:deniedAt,exact:true})})
    await expect(log.getByRole('row')).toHaveCount(101)
    await expect(deniedEvent).toHaveCount(0)
    await log.getByRole('button',{name:'加载更早记录'}).click()
    await expect(deniedEvent).toContainText('登录被拒绝')
    await expect(deniedEvent).toContainText(String(teacher.id))
    await expect(log.getByRole('cell',{name:String(otherScopeAnalyst.id),exact:true})).toHaveCount(0)
  }finally{
    db.mysql('user_db',`DELETE FROM login_audit WHERE occurred_at='${fixtureTime}' AND scope_id IN (101,102)`)
  }
})

test('AC-05 分析员批量确认同义候选，其他语义保留待复核',async({page,baseURL})=>{
  const db=importDatabase('M3'), origin=loopbackOrigin(baseURL,'https:')
  db.resetBaseline()
  await login(page,origin)
  const header='企业名称,岗位名称,来源渠道,取得时间,出处,发布编号,技能要求'
  const terms=['单元测试','单测','压力测试']
  const rows=terms.map((term,i)=>['合成企业','岗位'+i,'合成招聘公告甲','2026-12-01T08:00:00+08:00','合成岗位','CAND-'+i,term].join(','))
  await importFile(page,origin,{name:'standard.csv',mimeType:'text/csv',buffer:Buffer.from([header,...rows].join('\n'))})
  // This scenario starts with pending candidates. The provider contract has separate acceptance evidence.
  db.mysql('data_db',`INSERT INTO skill_candidate(scope_id,publication_id,record_version,field_code,term,evidence,evidence_digest)
    SELECT scope_id,id,record_version,'skillRequirements',skill_requirements,skill_requirements,UNHEX(SHA2(skill_requirements,256))
    FROM recruitment_publication WHERE scope_id=101`)
  await page.getByRole('link',{name:'岗位与技能分析',exact:true}).click()
  await page.getByRole('button',{name:'复核候选技能'}).click()
  for(const term of terms.slice(0,2)) await page.getByRole('checkbox',{name:new RegExp('^'+term+' ·')}).check()
  await page.getByLabel('确认后的标准技能').fill('单元测试')
  await page.getByRole('button',{name:'批量确认同义候选'}).click()
  await expect(page.getByRole('checkbox',{name:/^压力测试 ·/})).toBeVisible()
  await expect(page.getByRole('checkbox',{name:/^单元测试 ·/})).toHaveCount(0)
  await expect(page.getByRole('table',{name:'岗位明细'}).getByText('单元测试',{exact:true})).toHaveCount(2)
  expect(db.mysql('data_db',"SELECT COUNT(*) FROM skill_candidate WHERE scope_id=101 AND canonical_label IS NULL")).toBe('1')
})

async function approvedModelJob(browser:Browser, page:Page, contexts:BrowserContext[], origin:string, manager:Account) {
  await login(page,origin);await importFile(page,origin,'standard.csv')
  const manage=await apiUser(browser,contexts,origin,manager)
  const author=await apiUser(browser,contexts,origin,analyst)
  const config=await (await manage('GET','/model-config',200)).json()
  await manage('PUT','/model-config',200,{version:config.version,model:'deepseek-v4.1-flash',endpoint:'https://tokeasy.ai/v1'})
  const source=(await (await manage('GET','/source-policies',200)).json()).find((r:{id:string})=>r.id==='201')
  await manage('PUT','/source-policies/201',204,{version:source.version,teachingFields:['skillRequirements'],modelFields:['skillRequirements']})
  const analysis=async()=>await (await author('GET','/industry-analysis?page=1&size=20',200)).json()
  const item=(await analysis()).items.find((r:{fields:{jobTitle:string}})=>r.fields.jobTitle==='测试员')
  expect(item.fields.skillRequirements).toBe('软件测试')
  return {manage,author,analysis,item}
}

test('AC-05/AC-35 获准合成字段真实抽取并确认候选',async({browser,page,baseURL})=>{
  test.skip(process.env.ACCEPT_REAL_COURSE !== '1','需要针对合成技能字段的真实调用授权')
  test.setTimeout(240000)
  const db=importDatabase('M3'), origin=loopbackOrigin(baseURL,'https:'),contexts:BrowserContext[]=[]
  verifyModelMode(db, true)
  db.resetBaseline()
  try {
    const {author,analysis,item}=await approvedModelJob(browser,page,contexts,origin,addRoleAccount(db,'SYSTEM_ADMIN'))
    const task=await (await author('POST','/analysis-tasks',200,{requestId:crypto.randomUUID(),publicationId:item.id})).json()
    expect(task.fields).toEqual({skillRequirements:'软件测试'})
    expect(task.status).toBe('SUCCEEDED');expect(task.providerModel).toBeTruthy()
    const candidates=(await (await author('GET','/skill-candidates',200)).json()).filter((r:{publicationId:string})=>r.publicationId===item.id)
    expect(candidates.length).toBeGreaterThan(0)
    await author('PUT','/skill-candidates',204,{ids:candidates.map((r:{id:string})=>r.id),label:'软件测试'})
    expect((await analysis()).skills['软件测试']).toBe(1)
    expect((await (await author('GET','/analysis-tasks?publicationId='+item.id,200)).json())[0].id).toBe(task.id)
  }finally{
    await Promise.all(contexts.map(c=>c.close()))
  }
})

test('AC-08/AC-35 按课程版本授权生成真实草稿并审批',async({browser,page,baseURL})=>{
  test.skip(process.env.ACCEPT_REAL_COURSE !== '1','需要针对合成课程正文、技能点和岗位字段的真实调用授权')
  test.setTimeout(180000)
  const db=importDatabase('M3'), origin=loopbackOrigin(baseURL,'https:'),contexts:BrowserContext[]=[]
  verifyModelMode(db, true)
  db.resetBaseline()
  const manager=addRoleAccount(db,'SYSTEM_ADMIN'),leader=addRoleAccount(db,'PROGRAM_LEAD')
  const courseName='合成模型用途验收课程'
  try {
    const {manage,item}=await approvedModelJob(browser,page,contexts,origin,manager)
    const lead=await apiUser(browser,contexts,origin,leader),instructor=await apiUser(browser,contexts,origin,teacher)
    curriculum(db,`INSERT INTO effective_course(scope_id,name,body,skills,version,approved_by,effective_at) VALUES(101,'${courseName}','课堂讲解测试原则','测试基础',1,20103,UTC_TIMESTAMP(6))`)
    const course=curriculum(db,`SELECT id FROM effective_course WHERE scope_id=101 AND name='${courseName}'`)
    const suggestion=await (await lead('POST','/suggestions',200,{title:'软件测试实训',body:'调整测试实训',publicationId:item.id})).json()
    await lead('PUT','/suggestions/'+suggestion.id,200,{version:suggestion.version,action:'ACCEPT',reason:'核对获准岗位',course:courseName})
    const drafts=await (await instructor('GET','/course-drafts',200)).json()
    const d=drafts.find((r:{suggestionId:string})=>r.suggestionId===suggestion.id),draftPath='/course-drafts/'+d.id
    await instructor('POST',draftPath+'/generate',403,{version:d.version})
    await manage('PUT','/course-model-grants/'+course,204,{version:'0',courseVersion:'1',allowed:true})
    const generated=await (await instructor('POST',draftPath+'/generate',200,{version:d.version})).json()
    expect(generated.body.length).toBeGreaterThan(0);expect(generated.skills.length).toBeGreaterThan(0)
    const pending=await (await instructor('PUT',draftPath,200,{action:'SUBMIT',version:d.version,body:generated.body,skills:generated.skills})).json()
    await lead('PUT',draftPath,200,{action:'APPROVE',version:pending.version,reason:'已核对课程草稿'})
    const effective=(await (await instructor('GET','/courses',200)).json()).find((r:{id:string})=>r.id===course)
    expect(effective).toMatchObject({version:'2',body:generated.body,skills:generated.skills})
    const grants=(await (await manage('GET','/course-model-grants',200)).json()).find((r:{id:string})=>r.id===course)
    expect(Number(grants.allowed)).toBe(0)
  }finally{
    curriculum(db,`DELETE g FROM course_model_grant g JOIN effective_course c ON c.id=g.course_id WHERE c.scope_id=101 AND c.name='${courseName}';
      DELETE d FROM course_draft d JOIN effective_course c ON c.id=d.course_id WHERE c.scope_id=101 AND c.name='${courseName}';DELETE FROM effective_course WHERE scope_id=101 AND name='${courseName}'`)
    await Promise.all(contexts.map(c=>c.close()))
  }
})
