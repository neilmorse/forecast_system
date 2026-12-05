const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const { createRequire } = require('node:module');
const { chromium } = createRequire(path.resolve(__dirname, '../../frontend/package.json'))('@playwright/test');

test('P-AI-01、P-AI-02：从磁盘打开，配置、切换模型并逐角色分析与回查', async () => {
  const file = pathToFileURL(path.resolve(__dirname, '../index.html')).href;
  const browser = await chromium.launch({
    channel: process.env.PW_BROWSER_CHANNEL || 'chromium',
    headless: process.env.PW_HEADED !== '1',
    chromiumSandbox: true,
  });
  try {
    const page = await browser.newPage({ offline: true, viewport: { width: 1440, height: 900 } });
    page.setDefaultTimeout(3500);
    const errors = [], remote = [];
    page.on('pageerror', e => errors.push(e.message));
    page.on('console', e => { if (e.type() === 'error') errors.push(e.text()); });
    page.on('request', r => { if (/^https?:/.test(r.url())) remote.push(r.url()); });
    const button = name => page.getByRole('button', { name, exact: true });
    const role = page.getByLabel('切换演示角色');
    const close = () => button('关闭').click();
    const open = () => button('AI 分析').click();
    const analyze = async key => {
      await open();
      await page.locator('#ai-object').selectOption(key);
      await button('发起分析').click();
      await page.getByRole('heading', { name: '分析结果', exact: true }).waitFor();
      return page.getByRole('dialog').innerText();
    };
    await page.goto(file);
    await page.locator('#login-form button[type=submit]').click();
    let initial = await analyze('南京');
    assert.match(initial, /通义千问/);
    await close();
    await role.selectOption('系统管理员');
    await button('AI 大模型配置').click();
    const card = name => page.getByRole('article', { name, exact: true });
    await card('DeepSeek').getByRole('button', { name: '编辑配置' }).click();
    await page.getByLabel('模型名称').fill('教研演示模型');
    await page.getByLabel('模型标识').fill('campus-review');
    await page.getByLabel('输出详略').selectOption('detailed');
    await button('保存配置').click();
    await card('教研演示模型').getByRole('button', { name: '设为当前模型' }).click();
    await card('教研演示模型').getByText('当前启用', { exact: true }).waitFor();
    await page.reload();
    const flows = [
      ['教师', 'software', '课程教学分析', '软件工程', '南京'],
      ['数据分析员', 'E', '招聘数据质量', 'E 来源', 'software'],
      ['系统管理员', 'all', '模型配置分析', '全部模型', 'E'],
      ['审计员', '教师', '操作日志分析', '教师', 'software'],
      ['专业负责人', '南京', '区域人才需求', '南京', 'software'],
    ];
    for (const [person, object, topic, selected, forbidden] of flows) {
      await role.selectOption(person);
      await open();
      assert.equal(await page.locator('#ai-object option').evaluateAll(
        (opts, key) => opts.filter(o => o.value === key).length, forbidden), 0);
      assert.equal(await button('查看结果').count(), person === '专业负责人' ? 1 : 0);
      await close();
      const result = await analyze(object);
      for (const value of [person, topic, selected, '教研演示模型', 'campus-review', '离线模拟'])
        assert.ok(result.includes(value), person + ' 缺少 ' + value);
      assert.ok(await page.locator('.ai-evidence li').count() > 0);
      await close();
      await open();
      await button('查看结果').first().click();
      assert.equal(await page.getByRole('dialog').innerText(), result);
      await close();
      console.log(person, topic, selected, '发起与回查通过');
    }
    await page.reload();
    await open();
    assert.equal(await button('查看结果').count(), 2);
    await button('查看结果').last().click();
    assert.equal(await page.getByRole('dialog').innerText(), initial);
    await close();
    await page.setViewportSize({ width: 320, height: 700 });
    await open();
    assert.ok(await page.getByRole('dialog').evaluate(el => el.scrollWidth <= el.clientWidth + 1));
    await page.keyboard.press('Escape');
    assert.equal(await button('AI 分析').evaluate(el => el === document.activeElement), true);
    await button('会话与重新开始').click();
    await button('重新开始演示').click();
    await page.locator('#login-form button[type=submit]').click();
    await open();
    assert.equal(await button('查看结果').count(), 0);
    assert.match(await page.getByRole('dialog').innerText(), /通义千问/);
    assert.deepEqual(remote, []);
    assert.deepEqual(errors, []);
    console.log('浏览器', browser.version(), file, '页面 HTTP(S) 请求 0');
  } finally { await browser.close(); }
});
