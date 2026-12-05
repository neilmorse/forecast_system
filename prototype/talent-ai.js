'use strict';
const TalentAI = (() => {
  const data = typeof module === 'undefined' ? TalentData : require('./talent-data.js');
  // Only these synthetic source books are granted AI use in this demonstration.
  const sources = ['A', 'E'];
  const topics = {
    专业负责人: ['区域人才需求', '分析区域', '2026 年第三季度 · 长三角六城 · 获准 A、E 来源汇总'],
    教师: ['课程教学分析', '选择课程', '本校已生效的课程、技能点与教学单元'],
    数据分析员: ['招聘数据质量', '选择来源', '本次演示获准 AI 处理的 A、E 来源 · 全部已入库记录'],
    系统管理员: ['模型配置分析', '选择配置', '本系统的演示模型配置与启用状态'],
    审计员: ['操作日志分析', '日志角色', '本次会话的登录与操作日志 · 只读'],
  };
  function initial() {
    return {
      active: 'qwen',
      models: [
        { id: 'qwen', name: '通义千问', modelId: 'qwen-demo', detail: 'detailed' },
        { id: 'deepseek', name: 'DeepSeek', modelId: 'deepseek-demo', detail: 'brief' },
      ],
      results: [],
    };
  }
  function adminModel(state, role, id) {
    if (role !== '系统管理员') throw Error('仅系统管理员可修改模型配置');
    const model = state.models.find(m => m.id === id);
    if (!model) throw Error('请选择已配置的模型');
    return model;
  }
  function configure(state, role, id, fields) {
    const model = adminModel(state, role, id);
    const name = String(fields.name || '').trim(), modelId = String(fields.modelId || '').trim();
    if (!name || name.length > 40) throw Error('模型名称须为 1 至 40 个字符');
    if (!/^[\w./:-]{1,80}$/.test(modelId)) throw Error('模型标识须为 1 至 80 个字母、数字或 . / : _ -');
    if (!['brief', 'detailed'].includes(fields.detail)) throw Error('请选择输出详略');
    if (state.models.some(m => m.id !== id && (m.modelId === modelId || m.name === name)))
      throw Error('模型名称和标识需与其他配置区分');
    Object.assign(model, { name, modelId, detail: fields.detail });
  }
  function activate(state, role, id) {
    state.active = adminModel(state, role, id).id;
  }
  function options(state, db, role) {
    switch (role) {
      case '专业负责人': return [['all', '全部六城'], ...data.cities.map(v => [v, v])];
      case '教师': return db.courses.map(c => [c.id, c.name]);
      case '数据分析员': return [['all', '全部获准来源'], ...sources.map(s => [s, s + ' 来源'])];
      case '系统管理员': return [['all', '全部模型'], ...state.models.map(m => [m.id, m.name])];
      case '审计员': return [['all', '全部角色'], ...data.roles.map(v => [v, v])];
      default: throw Error('当前身份没有分析权限');
    }
  }
  function authorizedRows(db, selectedSources) {
    const batches = new Map(db.batches.filter(b => b.status === '已完成').map(b => [b.id, b.source]));
    return db.records.filter(r => selectedSources.includes(r.channel) && batches.get(r.batch) === r.channel);
  }
  function findings(state, db, role, key) {
    if (role === '教师') {
      const c = db.courses.find(c => c.id === key);
      return {
        metrics: [['课程课时', c.hours, '学时'], ['已生效技能点', c.skills.length, '项'], ['教学单元', c.units.length, '个']],
        summary: c.name + '共安排 ' + c.hours + ' 学时，培养 ' + c.skills.length + ' 项已生效技能。可对照教学单元核查各项技能的练习安排。',
        evidence: ['生效技能点：' + (c.skills.join('、') || '暂无'), '教学单元：' + (c.units.join('、') || '暂无')],
      };
    }
    if (role === '系统管理员') {
      const models = state.models.filter(m => key === 'all' || m.id === key);
      const active = models.find(m => m.id === state.active);
      return {
        metrics: [['配置总数', models.length, '个'], ['当前启用', active ? 1 : 0, '个']],
        summary: active ? '新分析使用' + active.name + '（' + active.modelId + '）。切换配置仅影响之后发起的分析。' : '所选模型为备用配置，可以在系统管理中切换启用。',
        evidence: models.map(m => m.name + ' · ' + m.modelId + ' · ' + (m.detail === 'brief' ? '简要输出' : '详细输出')),
      };
    }
    if (role === '审计员') {
      const logs = db.logs.filter(l => key === 'all' || l.role === key);
      const logins = logs.filter(l => l.action === '登录演示工作台').length;
      const roles = data.rank(logs.map(l => l.role));
      return {
        metrics: [['事件总数', logs.length, '条'], ['登录事件', logins, '条'], ['其他操作', logs.length - logins, '条']],
        summary: logs.length ? '所选范围有 ' + logs.length + ' 条事件，涉及 ' + roles.length + ' 种角色。最近记录为' + logs[0].role + '的“' + logs[0].action + '”。' : '所选范围目前没有日志事件。',
        evidence: roles.length ? roles.map(([name, n]) => name + ' · ' + n + ' 条事件') : ['本次会话在所选角色下共匹配 0 条记录。'],
      };
    }
    if (role === '专业负责人') {
      const rows = authorizedRows(db, sources).filter(r => data.cities.includes(r.city) &&
        (key === 'all' || r.city === key) && /^2026-0[789]-/.test(r.date));
      const m = data.metrics(rows), top = m.skills[0];
      return {
        metrics: [['招聘发布', m.total, '条'], ['已知需求', m.known, '人'], ['人数未知', m.unknown, '条']],
        summary: top ? '出现最频繁的技能是' + top[0] + '，涉及 ' + top[1] + ' 条招聘发布。可优先核对相关课程的培养安排。' : '所选区域和期间暂无可排序的岗位技能。',
        evidence: ['纳入已获准用于分析的 A、E 来源，按原始发布日期统计。', '已知人数来自 ' + (m.total - m.unknown) + ' 条发布，人数未知的发布单独计数。'],
      };
    }
    const rows = authorizedRows(db, key === 'all' ? sources : [key]);
    const unknown = rows.filter(r => r.count == null).length, undated = rows.filter(r => !r.date).length;
    const missing = rows.filter(r => !r.citation).length;
    return {
      metrics: [['入库记录', rows.length, '条'], ['人数未知', unknown, '条'], ['日期未知', undated, '条']],
      summary: rows.length ? '共核对 ' + rows.length + ' 条发布，其中 ' + unknown + ' 条缺少人数，' + undated + ' 条缺少原始发布日期。' : '该来源当前没有可分析的入库记录。',
      evidence: ['批次来源与记录渠道一致的记录共 ' + rows.length + ' 条。', '可回查出处 ' + (rows.length - missing) + ' 条，缺少出处 ' + missing + ' 条。'],
    };
  }
  function run(state, db, role, key) {
    const scope = options(state, db, role).find(([value]) => value === key);
    if (!scope) throw Error('该对象不在当前角色的分析范围内');
    const model = state.models.find(m => m.id === state.active);
    if (!model) throw Error('当前没有启用的模型');
    const output = findings(state, db, role, key);
    const item = {
      id: String(state.results.length + 1), role, topic: topics[role][0], scope: scope[1],
      range: topics[role][2], model: { ...model }, time: new Date().toISOString(),
      ...output, evidence: model.detail === 'brief' ? output.evidence.slice(0, 1) : output.evidence,
    };
    state.results.unshift(item);
    return item;
  }
  function result(state, role, id) {
    const item = state.results.find(x => x.role === role && x.id === id);
    if (!item) throw Error('当前身份无法查看此结果');
    return item;
  }
  return { initial, topics, options, configure, activate, run, result };
})();
if (typeof module !== 'undefined' && module.exports) module.exports = TalentAI;
