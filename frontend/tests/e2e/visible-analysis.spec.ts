import { expect, test } from '@playwright/test'
import { batchRow, importDatabase, importFile, login, loopbackOrigin, scope, teacher } from './import-support'

test.use({ ignoreHTTPSErrors: true })

// All values below are synthetic and contain no CSV delimiters.
function publication(number: number, title: string, count: string, month = '2026-11', region = '华东') {
  return ['合成验收企业', title, '合成招聘公告甲', '2026-12-01T09:00:00+08:00', '合成验收出处',
    'AC-' + number, month + '-01', region, count].join(',')
}

function csv(records: string[]) {
  const header = '企业名称,岗位名称,来源渠道,取得时间,出处,发布编号,原始发布日期,地区,招聘人数'
  return { name: 'standard.csv', mimeType: 'text/csv', buffer: Buffer.from([header, ...records].join('\r\n')) }
}

test('AC-34 原始月份、区域与岗位族联合筛选后，看板三项指标与跨页岗位明细一致', async ({ page, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  const origin = loopbackOrigin(baseURL, 'https:')
  await login(page, origin)
  const huge = '900719925474099312345'
  const titles = Array.from({ length: 21 }, (_, i) => '对账岗位' + (i + 1))
  const records = titles.map((title, i) => publication(i + 1, title, i === 0 ? huge : i === 1 ? '' : '2'))
  records.push(publication(22, '月份排除', '101', '2026-10'), publication(23, '区域排除', '102', '2026-11', '华南'),
    publication(24, '岗位族排除', '103'))
  await importFile(page, origin, csv(records))
  db.mysql('data_db', `INSERT INTO publication_classification(scope_id,publication_id,record_version,kind,label,reviewed_by,reviewed_at)
    SELECT scope_id,id,record_version,'JOB_FAMILY','测试岗位族',10101,UTC_TIMESTAMP(6)
    FROM recruitment_publication WHERE scope_id=101 AND job_title <> '岗位族排除'`)
  await page.getByRole('link', { name: '产业数据看板', exact: true }).click()
  await page.getByLabel('发布月份').selectOption('2026-11')
  await page.getByLabel('区域', { exact: true }).selectOption({label:'华东'})
  await page.getByLabel('岗位族', { exact: true }).selectOption('测试岗位族')
  await page.getByRole('button', { name: '筛选', exact: true }).click()
  const volume = page.getByRole('region', { name: '需求指标' }).getByRole('article').filter({ hasText: '岗位需求总量' })
  await expect(volume.locator('strong')).toHaveText('21')
  await page.getByRole('button', { name: '查看简报' }).click()
  const dialog = page.getByRole('dialog')
  const summary = await dialog.innerText()
  await dialog.getByRole('link', { name: /查看岗位与证据/ }).click()
  const table = page.getByRole('table', { name: '岗位明细' })
  const rows = table.getByRole('row').filter({ has: page.getByRole('link') })
  const observedTitles: string[] = []
  let known = 0n
  let unknown = 0
  for (const size of [20, 1]) {
    await expect(rows).toHaveCount(size)
    for (const row of await rows.all()) {
      observedTitles.push(await row.getByRole('link').innerText())
      const value = await row.getByRole('cell').nth(2).innerText()
      if (value === '人数未知') unknown++
      else known += BigInt(value)
    }
    if (size === 20) await page.getByRole('navigation', { name: '岗位分页' }).getByRole('link', { name: '下一页' }).click()
  }
  expect(observedTitles.sort()).toEqual(titles.sort())
  expect([known, unknown]).toEqual([BigInt(huge) + 38n, 1])
  expect(summary).toContain(`共 ${observedTitles.length} 条去重发布，已知需求 ${known} 人，${unknown} 条未提供人数。`)
  await page.getByLabel('区域', { exact: true }).fill('无匹配地区')
  await page.getByRole('button', { name: '筛选', exact: true }).click()
  await expect(table).toBeVisible()
  await expect(rows).toHaveCount(0)
  for (const title of ['去重招聘发布', '已知需求人数', '人数缺失发布']) {
    await expect(page.getByRole('article').filter({ has: page.getByText(title, { exact: true }) }).locator('strong')).toHaveText('0')
  }
})

test('AC-04/AC-12 同名异标的发布分别计数，重复取得后仍为两条、已知三人、一条人数未知', async ({ page, baseURL }) => {
  importDatabase('M1').resetBaseline()
  const origin = loopbackOrigin(baseURL, 'https:')
  await login(page, origin)
  const first = publication(1, '合成同名岗位', '3')
  await importFile(page, origin, csv([first]))
  await page.getByRole('link', { name: '返回批次列表' }).click()
  await importFile(page, origin, csv([first, publication(2, '合成同名岗位', '')]))
  const batch = page.getByRole('table', { name: '批次行' })
  await expect(batch.getByRole('cell', { name: '跳过', exact: true })).toHaveCount(1)
  await expect(batchRow(page, 3)).toContainText('存在企业和岗位同名的招聘发布，请核对出处')
  await page.getByRole('link', { name: '岗位与技能分析', exact: true }).click()
  const table = page.getByRole('table', { name: '岗位明细' })
  await expect(table.getByRole('link', { name: '合成同名岗位', exact: true })).toHaveCount(2)
  for (const [label, value] of [['去重招聘发布', '2'], ['已知需求人数', '3'], ['人数缺失发布', '1']]) {
    await expect(page.getByRole('article').filter({ has: page.getByText(label, { exact: true }) }).locator('strong')).toHaveText(value)
  }
})

test('AC-01/AC-07/AC-14 教师从授权统计查看脱敏岗位片段，收紧用途后只显示仍获准字段', async ({ page, browser, baseURL }) => {
  const db = importDatabase('M1')
  db.resetBaseline()
  const origin = loopbackOrigin(baseURL, 'https:')
  await login(page, origin)
  await importFile(page, origin, 'privacy.csv')
  db.mysql('data_db', "UPDATE scope_source_policy SET teaching_fields=JSON_ARRAY('jobTitle','descriptionExcerpt') WHERE scope_id=101 AND source_id=201")
  const context = await browser.newContext({ ignoreHTTPSErrors: true })
  try {
    const reader = await context.newPage()
    const session = await login(reader, origin, teacher)
    const visit = async () => {
      await reader.getByRole('link', { name: '岗位与技能分析', exact: true }).click()
      await reader.getByRole('table', { name: '岗位明细' }).getByRole('link', { name: '证据核验助理' }).click()
    }
    await visit()
    const evidence = reader.getByRole('region', { name: '岗位证据' })
    await expect(evidence).toContainText('合成隐私核验技能')
    for (const restricted of ['privacy-contact-ac24@example.test', '合成隐私岗位出处', 'PRIVACY-AC24']) {
      await expect(evidence).not.toContainText(restricted)
    }
    db.mysql('data_db', "UPDATE scope_source_policy SET teaching_fields=JSON_ARRAY('jobTitle') WHERE scope_id=101 AND source_id=201")
    await reader.getByRole('link', { name: '产业数据看板', exact: true }).click()
    await visit()
    await expect(evidence).toContainText('证据核验助理')
    await expect(evidence).not.toContainText('合成隐私核验技能')
    for (const path of [scope + '/recruitment-publications', '/scopes/102/teaching-analysis']) {
      const denial = await context.request.get(origin + '/api' + path + '?page=1&size=20', {
        headers: { Authorization: 'Bearer ' + session.accessToken },
      })
      expect(denial.status()).toBe(403)
      expect(await denial.text()).not.toContain('证据核验助理')
    }
  } finally {
    await context.close()
  }
})
