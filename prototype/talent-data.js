/* Shared, offline data model for the interactive demonstration. */
const TalentData = (() => {
  'use strict';
  const fields = {
    A: '公司名称 公司简介 公司规模 行业 公司地址 工作地点 岗位 职位状态 职位描述 待遇 经验 学历',
    B: '公司名称 关联公司名称 公司地址 工作地点 工作地点所在区域 岗位 职位描述 职位标签 所属部门 相关福利 招聘人数 待遇 语言要求 发布时间',
    C: '公司名称 关联公司名称 工作地点 工作地点所在区域 岗位 职位描述 所属部门 待遇 福利 下属人数 工作年限 年龄要求 语言要求 职位类型 学历要求 专业要求 性别要求 发布日期',
    D: '公司名称 关联公司名称 公司地址 工作地点 岗位 公司福利 岗位职责 联系人 联系电话 招聘人数 年龄 发布时间',
    E: '公司名称 关联公司名称 工作地点 工作地点所在区域 岗位 职位描述 待遇 学历要求 招聘人数 发布日期',
    F: '公司名称 关联公司名称 工作地点 工作地点所在区域 工作地址 岗位 职位描述 职位简述 待遇 福利待遇 招聘人数 发布时间 人力资源机构信息 人力资源机构认证信息 代招关系认证',
    G: '公司名称 所在省份 所在城市 所在区域 工作地址 岗位 岗位描述 待遇 学历要求 工作年限 福利 发布日期',
  };
  for (const k of Object.keys(fields)) fields[k] = fields[k].split(' ');
  const labels = {
    company: '企业名称',
    title: '岗位名称',
    city: '工作城市',
    area: '工作区域',
    province: '省份',
    description: '岗位描述',
    salary: '薪资待遇',
    education: '学历',
    count: '招聘人数',
    date: '原始发布日期',
    experience: '工作经验',
    tags: '技能要求',
  };
  const aliases = {
    公司名称: 'company',
    岗位: 'title',
    工作地点: 'city',
    所在城市: 'city',
    工作地点所在区域: 'area',
    所在区域: 'area',
    所在省份: 'province',
    岗位职责: 'description',
    职位描述: 'description',
    岗位描述: 'description',
    职位简述: 'description',
    待遇: 'salary',
    经验: 'experience',
    工作年限: 'experience',
    学历: 'education',
    学历要求: 'education',
    招聘人数: 'count',
    发布时间: 'date',
    发布日期: 'date',
    职位标签: 'tags',
  };
  const cities = ['上海', '杭州', '苏州', '南京', '宁波', '合肥'];
  const provinces = {
    上海: '上海市',
    杭州: '浙江省',
    苏州: '江苏省',
    南京: '江苏省',
    宁波: '浙江省',
    合肥: '安徽省',
  };
  const roles = ['专业负责人', '教师', '数据分析员', '系统管理员', '审计员'];
  const families = ['软件研发', '数据与 AI', '测试运维'];
  const jobs = [
    ['AI 应用开发工程师', 1, 'Python,RAG 工程,大模型应用', 26, true],
    ['云原生开发工程师', 0, 'Kubernetes,Go,微服务', 23, false],
    ['数据治理工程师', 1, 'SQL,数据治理,Python', 21, false],
    ['软件测试开发工程师', 2, '自动化测试,Python,持续集成', 18, true],
    ['前端开发工程师', 0, 'TypeScript,Vue,自动化测试', 20, false],
    ['智能体开发工程师', 1, '大模型应用,RAG 工程,智能体', 28, true],
    ['后端开发工程师', 0, 'Java,微服务,SQL', 22, false],
    ['平台运维工程师', 2, 'Kubernetes,持续集成,Go', 19, false],
  ];
  const sources = Object.keys(fields);
  const startingIds = Object.fromEntries(sources.map((k) => [k, 'BASE-' + k]));
  function jobInfo(title) {
    const j = jobs.find((x) => x[0] === title);
    return j
      ? { family: families[j[1]], skills: j[2].split(','), ai: j[4] }
      : { family: '其他', skills: [], ai: false };
  }
  function seedRecords() {
    const rows = [];
    let random = 9437;
    function draw(n) {
      random = (Math.imul(1664525, random) + 1013904223) >>> 0;
      return Math.floor((random / 4294967296) * n);
    }
    const weights = [0, 0, 0, 0, 1, 1, 1, 2, 2, 2, 3, 3, 4, 5];
    for (let month = 0; month < 21; month++) {
      const total = 330 + month * 26 + Math.round(39 * Math.sin(month * 1.2));
      for (let n = 0; n < total; n++) {
        const j = jobs[draw(jobs.length)],
          city = cities[weights[draw(weights.length)]],
          source = sources[draw(7)];
        const company =
          city +
          ['远川', '澄明', '知行', '青禾', '思源', '云帆'][draw(6)] +
          ['信息', '软件', '智研', '科技'][draw(4)] +
          '（示例）';
        const id = 'PUB-' + (10000 + rows.length),
          date =
            2025 +
            Math.floor(month / 12) +
            '-' +
            String((month % 12) + 1).padStart(2, '0') +
            '-' +
            String(1 + draw(28)).padStart(2, '0');
        rows.push({
          id,
          company,
          title: j[0],
          city,
          ...jobInfo(j[0]),
          count: draw(6) ? 1 + draw(8) : null,
          date,
          acquired: '2026-10-01T09:00',
          channel: source,
          citation: '教学样本册 ' + source + ' / ' + id,
          batch: startingIds[source],
          education: '本科',
          salary: j[3] + '–' + (j[3] + 6) + 'K/月',
          description: '在项目中使用' + j[2].replaceAll(',', '、') + '完成交付与验证。',
        });
      }
    }
    return rows;
  }
  function createState() {
    const records = seedRecords();
    return {
      records,
      batches: sources.map((k) => ({
        id: startingIds[k],
        source: k,
        name: k + ' 来源 · 招聘发布基线',
        status: '已完成',
        size: records.filter((r) => r.channel === k).length,
        rows: [],
        date: '2026-10-01',
        seed: true,
      })),
      courses: [
        {
          id: 'software',
          name: '软件工程',
          code: 'SE-301',
          credits: 4,
          hours: 64,
          skills: ['需求建模', '版本控制', '软件测试', '系统架构', '代码评审', '工程文档'],
          units: ['需求与分析', '协同设计与开发', '工程实践与评测'],
        },
        {
          id: 'cloud',
          name: '云原生应用开发',
          code: 'SE-312',
          credits: 3,
          hours: 48,
          skills: ['微服务', 'Go', '持续集成'],
          units: ['容器基础', '服务编排', '发布与监控'],
        },
        {
          id: 'data',
          name: '数据工程实践',
          code: 'AI-204',
          credits: 3,
          hours: 48,
          skills: ['SQL', '数据治理', 'Python'],
          units: ['数据采集', '处理与建模', '质量评估'],
        },
        {
          id: 'test',
          name: '软件质量与测试',
          code: 'SE-208',
          credits: 3,
          hours: 48,
          skills: ['自动化测试', '测试设计'],
          units: ['测试基础', '测试开发', '持续验证'],
        },
      ],
      drafts: [],
      logs: [],
      seq: 0,
    };
  }
  function filtered(s, f) {
    return s.records.filter((r) => {
      const period =
        !f.period ||
        f.period === 'all' ||
        (r.date &&
          (r.date.slice(0, 4) === f.period ||
            r.date.slice(0, 4) + 'Q' + Math.ceil(Number(r.date.slice(5, 7)) / 3) === f.period));
      return (
        period &&
        (!f.region || r.city === f.region || provinces[r.city] === f.region) &&
        (!f.family || r.family === f.family)
      );
    });
  }
  function rank(values) {
    const freq = new Map();
    for (const value of values) if (value) freq.set(value, (freq.get(value) || 0) + 1);
    return [...freq].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0], 'zh'));
  }
  function metrics(rows) {
    return {
      total: rows.length,
      known: rows.reduce((v, r) => v + (r.count || 0), 0),
      unknown: rows.filter((r) => r.count == null).length,
      companies: new Set(rows.map((r) => r.company)).size,
      skills: rank(rows.flatMap((r) => r.skills)),
      ai: rows.filter((r) => r.ai).length,
    };
  }
  function targets(field) {
    return aliases[field] ? [aliases[field], ''] : [''];
  }
  function sample(source = 'E', scenario = 'normal') {
    const mapping = Object.fromEntries(fields[source].map((f) => [f, aliases[f] || '']));
    if (source === 'F') mapping['职位简述'] = '';
    const task = {
      source,
      scenario,
      mapping,
      channel: source,
      acquired: '2026-09-26T09:30',
      citation: '长三角招聘教学样本册 / ' + source + ' 卷',
      rows: [],
    };
    const examples = {
      公司名称: '南京澄途科技（示例）',
      岗位: 'AI 应用开发工程师',
      工作地点: '南京',
      所在城市: '南京',
      所在省份: '江苏省',
      所在区域: '江宁区',
      工作地点所在区域: '江宁区',
      待遇: '20–28K/月',
      招聘人数: '3',
      发布时间: '2026-09-23',
      发布日期: '2026-09-23',
      学历: '本科',
      学历要求: '本科',
      职位描述: '在交付项目中使用 Python 与 RAG 工程实现检索与评测。',
      岗位职责: '实施检索增强与模型评测。',
      岗位描述: '开发可追溯的检索增强应用。',
      职位简述: '检索增强应用开发',
      公司规模: '100–499 人',
      行业: '软件和信息技术服务业',
      经验: '1–3 年',
      工作年限: '1–3 年',
      下属人数: '8',
      职位标签: 'Python、RAG 工程',
      相关福利: '培训计划',
      福利: '培训计划',
    };
    const raw = Object.fromEntries(fields[source].map((f) => [f, examples[f] || '']));
    const variant = scenario === 'unknown' ? 'UNKNOWN' : scenario === 'update' ? 'REVIEW' : '01';
    task.rows.push({ id: 'SAMPLE-' + source + '-' + variant, raw });
    if (scenario === 'missing') task.citation = '';
    if (scenario === 'unknown' && '招聘人数' in raw) raw['招聘人数'] = '';
    if (scenario === 'update' || scenario === 'skip') {
      const seed = referenceRecord(source);
      const existing = Object.fromEntries(fields[source].map((f) => [f, seed[mapping[f]] ?? '']));
      if (scenario === 'update') existing['待遇'] = '32–38K/月';
      if (scenario === 'skip') task.rows = [];
      task.rows.push({ id: seed.id, raw: existing });
    }
    return task;
  }
  const referenceCache = {};
  function referenceRecord(source) {
    if (!referenceCache[source])
      for (const r of seedRecords()) if (!referenceCache[r.channel]) referenceCache[r.channel] = r;
    return referenceCache[source];
  }
  function preview(s, t) {
    const existing = new Map(s.records.map((r) => [r.id, r]));
    return t.rows.map((row, i) => {
      const val = {},
        errors = [];
      for (const [field, key] of Object.entries(t.mapping))
        if (key && row.raw[field] !== '' && row.raw[field] != null) {
          if (!targets(field).includes(key)) errors.push(labels[key] + '：请核对源字段含义');
          if (key in val) errors.push(labels[key] + '：仅保留一个映射字段');
          val[key] = row.raw[field];
        }
      for (const [v, why] of [
        [val.company, '企业名称：请选择公司名称映射'],
        [val.title, '岗位名称：请选择岗位映射'],
        [t.channel, '来源渠道：填写样例渠道'],
        [t.acquired, '取得时间：补充取得时间'],
        [t.citation.trim(), '出处：填写可追溯的样本册或原始链接'],
      ])
        if (!v) errors.push(why);
      if (val.count != null && !/^[1-9]\d*$/.test(String(val.count)))
        errors.push('招聘人数：填写正整数或留空');
      if (val.count != null) val.count = Number(val.count);
      const old = existing.get(row.id);
      const changes = old
        ? Object.entries(val)
            .filter(([k, v]) => String(v) !== String(old[k] ?? ''))
            .map(([key, after]) => ({ key, before: old[key], after }))
        : [];
      const record = {
        count: null,
        date: '',
        ...old,
        ...val,
        ...jobInfo(val.title),
        id: row.id,
        channel: t.channel,
        acquired: t.acquired,
        citation: t.citation.trim(),
      };
      if (val.tags)
        record.skills = String(val.tags)
          .split(/[、,，]/)
          .map((v) => v.trim())
          .filter(Boolean);
      return {
        line: i + 2,
        record,
        errors,
        changes,
        action: errors.length ? '错误' : old ? (changes.length ? '更新' : '跳过') : '新增',
      };
    });
  }
  function log(s, role, action) {
    s.logs.unshift({ time: new Date().toLocaleTimeString('zh-CN', { hour12: false }), role, action });
  }
  function submit(s, t, bases) {
    const fingerprint = JSON.stringify([t.source, t.rows, t.mapping, t.channel, t.acquired, t.citation]);
    const prior = s.batches.find((b) => b.fingerprint === fingerprint && b.status === '已完成');
    if (prior) return prior;
    const rows = preview(s, t);
    const problems = [];
    for (const row of rows) {
      problems.push(...row.errors.map((e) => '第 ' + row.line + ' 行 · ' + e));
      for (const d of row.changes) {
        d.basis = (bases[row.line + ':' + d.key] || '').trim();
        if (!d.basis)
          problems.push('第 ' + row.line + ' 行 · ' + labels[d.key] + '：请核对出处并填写核验依据');
      }
    }
    const b = {
      id: 'IMP-' + String(++s.seq).padStart(4, '0'),
      source: t.source,
      name: t.source + ' 来源 · 招聘样例',
      status: problems.length ? '整批退回' : '已完成',
      size: rows.length,
      scenario: t.scenario,
      date: t.acquired.slice(0, 10),
      rows,
      problems,
      fingerprint,
    };
    if (!problems.length)
      for (const row of rows) {
        if (row.action === '跳过') continue;
        const r = { ...row.record, batch: b.id };
        if (row.action === '新增') s.records.push(r);
        else s.records[s.records.findIndex((x) => x.id === r.id)] = r;
      }
    s.batches.unshift(b);
    log(s, '数据分析员', b.id + ' ' + b.status);
    return b;
  }
  const recommendations = [
    {
      id: 'rec-ai',
      type: '专业方向',
      title: '增设智能应用开发方向',
      skill: '大模型应用',
      course: 'software',
      text: '围绕模型调用、检索评测与工程交付，让专业方向对接长三角企业的实际岗位要求。',
    },
    {
      id: 'rec-rag',
      type: '课程内容',
      title: '在《软件工程》中加入 RAG 工程实践',
      skill: 'RAG 工程',
      course: 'software',
      text: '将检索增强、引用核验与小组交付纳入工程实训，用招聘发布中的能力证据补齐课程内容。',
    },
    {
      id: 'rec-cloud',
      type: '知识技能点',
      title: '补充 Kubernetes 服务编排技能点',
      skill: 'Kubernetes',
      course: 'cloud',
      text: '从部署单个应用扩展到服务编排与故障诊断，为课程增加可验证的实践环节。',
    },
    {
      id: 'rec-test',
      type: '课程内容',
      title: '以持续集成更新软件测试实训',
      skill: '持续集成',
      course: 'test',
      text: '结合岗位中可见的流水线任务，补充自动化测试、质量门禁与发布验证。',
    },
  ];
  function createDraft(s, courseId, skill) {
    let d = s.drafts.find((x) => x.course === courseId && x.skill === skill);
    if (d) return d;
    d = {
      id: 'D-' + ++s.seq,
      course: courseId,
      skill,
      text: skill + '实践',
      status: '草稿',
      history: [{ status: '草稿', note: '依据岗位证据生成草稿' }],
    };
    s.drafts.push(d);
    return d;
  }
  function reviewDraft(s, id, action, role, input) {
    const d = s.drafts.find((x) => x.id === id);
    if (!d) throw Error('请选择课程变更草稿');
    const note = input.trim();
    if (action === 'submit') {
      if (role !== '教师' || !['草稿', '已退回'].includes(d.status))
        throw Error('仅教师可以提交可编辑的草稿');
      if (!note) throw Error('请填写拟新增或修改的技能点');
      d.text = note;
      d.status = '待审';
    } else {
      if (role !== '专业负责人' || d.status !== '待审') throw Error('仅专业负责人可以评审待审草稿');
      if (action === 'return' && !note) throw Error('请填写退回理由');
      if (action === 'approve') {
        const course = s.courses.find((c) => c.id === d.course);
        if (!course.skills.includes(d.text)) course.skills.push(d.text);
        d.status = '已通过';
      } else if (action === 'return') d.status = '已退回';
      else throw Error('未知评审操作');
    }
    d.history.push({ status: d.status, note: note || d.text });
    log(s, role, d.id + ' ' + d.status);
  }
  function salaryMidpoint(input) {
    const m = /^(\d+(?:\.\d+)?)[–—~-](\d+(?:\.\d+)?)K\/月$/i.exec(input || '');
    return m ? (Number(m[1]) + Number(m[2])) / 2 : null;
  }
  return {
    salaryMidpoint,
    fields,
    labels,
    cities,
    provinces,
    roles,
    families,
    jobs,
    sources,
    createState,
    filtered,
    metrics,
    rank,
    targets,
    sample,
    preview,
    submit,
    recommendations,
    createDraft,
    reviewDraft,
    log,
  };
})();
if (typeof module !== 'undefined' && module.exports) module.exports = TalentData;
