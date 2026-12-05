const test = require('node:test');
const assert = require('node:assert/strict');
const M = require('../talent-data.js');

function setup(source = 'E', scenario = 'normal') {
  const state = M.createState();
  const task = M.sample(source, scenario);
  return { state, task, preview: M.preview(state, task) };
}

test('AC-02、AC-19：E 来源新增一条三人发布，重提回到原批次', () => {
  const { state, task, preview } = setup();
  const scope = { period: '2026Q3', region: '南京', family: '' };
  const totals = () => M.metrics(M.filtered(state, scope));
  const before = totals();
  assert.deepEqual(
    preview.map((r) => r.action),
    ['新增'],
  );
  const batch = M.submit(state, task, {});
  assert.equal(batch.status, '已完成');
  assert.equal(totals().total, before.total + 1);
  assert.equal(totals().known, before.known + 3);
  assert.equal(M.submit(state, task, {}).id, batch.id);
  assert.equal(totals().total, before.total + 1);
});

test('AC-02、AC-18：七种源表可预览，A 的人数与日期为未知，C 下属人数不能映为招聘人数', () => {
  for (const k of Object.keys(M.fields)) assert.equal(setup(k).preview[0].action, '新增');
  const a = setup('A').preview[0].record;
  assert.equal(a.count, null);
  assert.equal(a.date, '');
  assert.ok(!M.fields.A.includes('招聘人数'));
  assert.ok(!M.targets('下属人数').includes('count'));
  for (const key of ['channel', 'acquired', 'citation']) {
    const { state, task } = setup();
    task[key] = '';
    const n = state.records.length;
    const batch = M.submit(state, task, {});
    assert.equal(batch.status, '整批退回');
    assert.equal(batch.rows[0].line, 2);
    assert.equal(batch.rows[0].action, '错误');
    assert.equal(state.records.length, n);
  }
});

test('AC-21、AC-22：未核验时整批零生效，填写依据后只生效已核验字段', () => {
  const { state, task, preview } = setup('E', 'update');
  assert.deepEqual(
    preview.map((r) => r.action),
    ['新增', '更新'],
  );
  const n = state.records.length;
  assert.equal(M.submit(state, task, {}).status, '整批退回');
  assert.equal(state.records.length, n);
  const row = preview[1];
  const bases = Object.fromEntries(
    row.changes.map((d) => [row.line + ':' + d.key, '已核对合成来源记录']),
  );
  assert.equal(M.submit(state, task, bases).status, '已完成');
  assert.equal(state.records.length, n + 1);
  assert.equal(state.records.find((r) => r.id === row.record.id).education, '本科');
  assert.equal(setup('E', 'skip').preview[0].action, '跳过');
});

test('AC-08、AC-09：教师提交、负责人退回、重提后批准才改变课程', () => {
  const s = M.createState();
  const c = s.courses[0];
  const original = c.skills.slice();
  const draft = M.createDraft(s, c.id, 'RAG 工程');
  assert.throws(() => M.reviewDraft(s, draft.id, 'submit', '专业负责人', '草稿'));
  M.reviewDraft(s, draft.id, 'submit', '教师', 'RAG 证据检索实训');
  assert.throws(() => M.reviewDraft(s, draft.id, 'return', '专业负责人', ''));
  M.reviewDraft(s, draft.id, 'return', '专业负责人', '请补充实训任务');
  assert.deepEqual(c.skills, original);
  M.reviewDraft(s, draft.id, 'submit', '教师', 'RAG 证据检索与引用实训');
  M.reviewDraft(s, draft.id, 'approve', '专业负责人', '');
  assert.ok(c.skills.includes('RAG 证据检索与引用实训'));
  assert.deepEqual(
    draft.history.map((e) => e.status),
    ['草稿', '待审', '已退回', '待审', '已通过'],
  );
});
