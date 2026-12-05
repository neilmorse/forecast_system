const test = require('node:test');
const assert = require('node:assert/strict');
const M = require('../talent-data.js');
const AI = require('../talent-ai.js');

test('P-AI-01 模型配置与切换：仅管理员可配置并启用，结果保留运行时配置', () => {
  const state = AI.initial(), db = M.createState();
  const first = AI.run(state, db, '教师', 'software');
  const alternate = state.models.find(m => m.id !== state.active);
  const edits = { name: '课程专用', modelId: 'demo-course', detail: 'brief' };
  for (const role of M.roles.filter(role => role !== '系统管理员')) {
    assert.throws(() => AI.configure(state, role, alternate.id, edits));
    assert.throws(() => AI.activate(state, role, alternate.id));
  }
  assert.throws(() => AI.configure(state, '系统管理员', alternate.id, { ...edits, name: ' ' }));
  AI.configure(state, '系统管理员', alternate.id, edits);
  AI.activate(state, '系统管理员', alternate.id);
  const next = AI.run(state, db, '教师', 'software');
  assert.equal(next.model.name, edits.name);
  assert.equal(next.model.modelId, edits.modelId);
  assert.equal(next.evidence.length, 1);
  assert.ok(first.evidence.length > 1);
  AI.configure(state, '系统管理员', alternate.id, { ...edits, name: '修订名称' });
  assert.equal(AI.result(state, '教师', next.id).model.name, '课程专用');
  assert.notEqual(first.model.id, next.model.id);
});

test('P-AI-02 五角色分析：拒绝越权对象，结果回查隔离，只统计获准输入', () => {
  const state = AI.initial(), db = M.createState();
  db.logs.push({ time: '08:01', role: '教师', action: '登录演示工作台' });
  const scopes = { 教师: 'software', 专业负责人: '南京', 数据分析员: 'E', 系统管理员: 'all', 审计员: '教师' };
  for (const role of M.roles) {
    const item = AI.run(state, db, role, scopes[role]);
    assert.ok(item.summary && item.evidence.length && item.scope);
    assert.throws(() => AI.run(state, db, role, '无权限对象'));
    assert.throws(() => AI.result(state, M.roles.find(r => r !== role), item.id));
  }
  assert.throws(() => AI.run(state, db, '访客', 'all'));
  assert.throws(() => AI.run(state, db, '数据分析员', 'B'));
  const input = M.sample('E');
  const baseline = AI.run(state, db, '数据分析员', 'E');
  M.submit(db, input, {});
  const updated = AI.run(state, db, '数据分析员', 'E');
  assert.equal(updated.metrics[0][1], baseline.metrics[0][1] + 1);
  db.records.push({ ...db.records.at(-1), channel: 'B', count: 99999 });
  db.records.push({ ...db.records.at(-1), channel: 'E', batch: 'BASE-B' });
  assert.deepEqual(AI.run(state, db, '数据分析员', 'E').metrics, updated.metrics);
  const teacher = AI.run(state, db, '教师', 'software');
  db.courses.find(c => c.id === 'software').skills.push('获批技能点');
  assert.ok(JSON.stringify(AI.run(state, db, '教师', 'software')).includes('获批技能点'));
  assert.ok(!JSON.stringify(teacher).includes('获批技能点'));
});
