import M from './data.js';
import {
  announce, changes, closeDialog, commands, db, download, locationState, navTo,
  onSurface, pageViews, render, save, sess, show, surface, ui,
} from './workspace.js';
import {
  btn, empty, esc, grid, head, icon, kpis, link, listrow, mini, nfmt, notice, opt,
  panel, sel, stack, tabbar, table, tag,
} from './markup.js';

const scenarioLabels = {
  normal: '标准招聘样例',
  update: '新增与待核验更新',
  skip: '已有发布内容一致',
  missing: '缺少出处',
  unknown: '招聘人数未知',
};
function freshTask(source = 'E', scenario = 'normal', step = 2) {
  ui.task = M.sample(source, scenario);
  ui.step = step;
  ui.preview = [];
  ui.bases = {};
}
function stepper(step) {
  return (
    '<ol class="steps">' +
    ['选择样例', '字段与出处', '校验预览', '核验与提交', '批次结果']
      .map(
        (v, i) =>
          '<li class="' +
          (step === i + 1 ? 'current' : step > i + 1 ? 'done' : '') +
          '" ' +
          (step === i + 1 ? 'aria-current="step"' : '') +
          '><b>' +
          (step > i + 1 ? icon('check') : i + 1) +
          '</b><span>' +
          v +
          '<small>' +
          (step > i + 1 ? '已完成' : step === i + 1 ? '当前阶段' : '待开始') +
          '</small></span></li>',
      )
      .join('') +
    '</ol>'
  );
}
function taskSummary(t) {
  return (
    '<div class="contextbar"><strong>' +
    icon('file-spreadsheet') +
    esc(t.source) +
    ' 来源线上招聘网站信息表</strong><span>' +
    t.rows.length +
    ' 行 · ' +
    M.fields[t.source].length +
    ' 个源字段 · 合成样例</span></div>'
  );
}
function mappingTable(t) {
  const raw = t.rows[0].raw;
  return (
    '<div class="mapping-table">' +
    table(
      ['源文件字段', '样例值', '系统字段', '状态'],
      M.fields[t.source].map((field) => {
        const choices = M.targets(field),
          key = t.mapping[field];
        const picker =
          choices.length > 1
            ? '<select aria-label="' +
              esc(field) +
              '的系统字段" data-change="map" data-field="' +
              esc(field) +
              '">' +
              choices.map((v) => opt(v, M.labels[v] || '忽略此列', key)).join('') +
              '</select>'
            : '<span class="muted">忽略此列</span>';
        return [
          esc(field),
          esc(raw[field] || '—'),
          picker,
          key ? tag('已映射', 'green') : tag('未纳入'),
        ];
      }),
    ) +
    '</div>'
  );
}
function evidenceFields(t) {
  return (
    '<fieldset class="choice-card" style="margin:14px 0"><legend>批次溯源信息</legend><div class="formgrid">' +
    [
      ['channel', '来源渠道', 'text'],
      ['acquired', '取得时间', 'datetime-local'],
      ['citation', '原始链接或出处', 'text'],
    ]
      .map(
        ([k, label, type]) =>
          '<label>' +
          label +
          '<input data-meta="' +
          k +
          '" type="' +
          type +
          '" value="' +
          esc(t[k]) +
          '"></label>',
      )
      .join('') +
    '</div></fieldset>'
  );
}
function countDecisions(rows) {
  return (
    '<div class="mini-grid">' +
    ['新增', '更新', '跳过', '错误']
      .map((k) => mini(k, rows.filter((r) => r.action === k).length + ' 行'))
      .join('') +
    '</div>'
  );
}
function decisionRows(rows) {
  return table(
    ['源文件行', '岗位 / 发布标识', '人数', '决定', '细节'],
    rows.map((r) => [
      String(r.line),
      esc(r.record.title || '缺少岗位') + '<small>' + esc(r.record.id) + '</small>',
      esc(r.record.count ?? '未知'),
      tag(r.action, r.action === '错误' ? 'red' : r.action === '更新' ? 'amber' : 'green'),
      esc(r.errors.join('；') || r.changes.map((c) => M.labels[c.key]).join('、') || '已核对'),
    ]),
  );
}
function draftImport(t) {
  const next = (label, act) =>
    '<div class="actions submission">' +
    (ui.step > 1 ? btn('上一步', 'step-back', '', '', 'arrow-left') : '') +
    btn(label, act, '', 'primary', 'arrow-right') +
    '</div>';
  if (ui.step === 1)
    return stack(
      '<div class="formgrid">' +
        sel(
          '招聘数据来源',
          'source',
          M.sources.map((s) => [s, s + ' 来源 · ' + M.fields[s].length + ' 列']),
          t.source,
        ) +
        sel('样例场景', 'scenario', Object.entries(scenarioLabels), t.scenario) +
        '</div>',
      taskSummary(t),
      listrow('样本文件说明', '源表按 CnOpenData 公开字段定义生成。使用内置样本演示映射、核验及提交。'),
      next('确认样例并映射', 'step-map'),
    );
  if (ui.step === 2)
    return (
      taskSummary(t) +
      '<div class="two-fields">' +
      sel('选择来源', 'source', M.sources, t.source) +
      sel('样例场景', 'scenario', Object.entries(scenarioLabels), t.scenario) +
      '</div>' +
      notice(
        '已匹配 ' +
          Object.values(t.mapping).filter(Boolean).length +
          ' 个字段。请核对映射与出处后开始数据校验。',
        'amber',
      ) +
      mappingTable(t) +
      evidenceFields(t) +
      next('开始数据校验', 'validate')
    );
  const rows = ui.preview;
  if (ui.step === 3)
    return (
      taskSummary(t) +
      countDecisions(rows) +
      decisionRows(rows) +
      (rows.some((r) => r.errors.length)
        ? notice('存在行错误，整批无法生效。返回映射更正，或查看整批退回结果。', 'red')
        : notice('逐行决定已就绪。含有更新时，请在下一步核对具体字段和出处。', 'green')) +
      next('进入核验', 'step-review')
    );
  const updates = rows.flatMap((r) => r.changes.map((d) => ({ r, d })));
  return (
    countDecisions(rows) +
    decisionRows(rows) +
    updates
      .map(
        ({ r, d }) =>
          '<section class="choice-card" style="margin-top:12px"><h3>第 ' +
          r.line +
          ' 行 · ' +
          esc(M.labels[d.key]) +
          '</h3><p>' +
          esc(d.before ?? '未知') +
          ' → <b>' +
          esc(d.after) +
          '</b></p><p class="small muted">出处：' +
          esc(r.record.citation) +
          '</p><label>核验依据<textarea data-basis="' +
          r.line +
          ':' +
          esc(d.key) +
          '" placeholder="核对出处后填写依据">' +
          esc(ui.bases[r.line + ':' + d.key] || '') +
          '</textarea></label></section>',
      )
      .join('') +
    notice(
      rows.some((r) => r.errors.length)
        ? '存在错误，提交后整批退回。'
        : updates.length
          ? '全部更新均须填写依据。任一项未核验将整批退回。'
          : '没有待核验更新，可以整批提交。',
      updates.length ? 'amber' : '',
    ) +
    next('整批提交', 'commit')
  );
}
function batchResult(b) {
  const rows = b.seed
    ? db.records
        .filter((r) => r.batch === b.id)
        .slice(0, 8)
        .map((record) => ({ record, action: '新增', changes: [] }))
    : b.rows;
  const ok = b.status === '已完成';
  return (
    notice(
      b.id + ' · ' + b.status + (ok ? '，可从记录回查批次与出处。' : '。本批零生效。'),
      ok ? 'green' : 'red',
    ) +
    (b.problems?.map((s) => '<p class="form-error">' + esc(s) + '</p>').join('') || '') +
    (b.seed
      ? '<p class="muted small">基线批次共 ' + nfmt(b.size) + ' 行，展示前八条。</p>'
      : countDecisions(rows)) +
    table(
      ['发布标识', '岗位', '决定', '核验 / 追溯'],
      rows.map((r) => [
        esc(r.record.id),
        esc(r.record.title || '未知'),
        tag(r.action),
        ok
          ? link('招聘发布与出处', 'record', r.record.id)
          : esc((r.errors || []).join('；') || '未生效'),
      ]),
    ) +
    rows
      .flatMap((r) =>
        r.changes
          .filter((d) => d.basis)
          .map((d) =>
            listrow(
              '第 ' + r.line + ' 行 · ' + M.labels[d.key],
              String(d.before ?? '未知') + ' → ' + d.after + ' · ' + d.basis,
            ),
          ),
      )
      .join('') +
    '<div class="actions submission">' +
    btn('新建导入', 'new-import') +
    (ok
      ? btn('返回产业看板', 'route', 'dashboard', 'primary', 'layout-dashboard')
      : btn('更正并重新预览', 'fix-batch', b.id, 'primary')) +
    '</div>'
  );
}
function importPage(q) {
  if (!ui.task) freshTask();
  const t = ui.task,
    bid = q.get('batch'),
    b = bid ? db.batches.find((x) => x.id === bid) : null,
    step = b ? 5 : ui.step;
  if (bid && !b)
    return panel(
      '批次不可用',
      '',
      empty('该批次已重置或不存在。') + btn('查看当前任务', 'route', 'imports'),
    );
  const guide = panel(
    '导入规范',
    '来源表与统一字段',
    [
      ['文件与编码', '参照 Excel 与 UTF-8 CSV 的字段语义，本页提供 A–G 内置样例。'],
      ['必填与溯源', '企业、岗位、来源渠道和取得时间必填。每行保留原始链接或出处。'],
      ['人数与日期', '招聘人数为正整数或未知；原始发布日期与取得时间分别记录。'],
      ['整批核验', '有错误或存在未核验更新时整批退回，原有发布保持原值。'],
    ]
      .map(([a, b]) => listrow(a, b))
      .join(''),
  );
  const recent = panel(
    '最近导入任务',
    '点击回查批次摘要、依据与出处',
    db.batches
      .slice(0, 5)
      .map((x) =>
        listrow(x.name, x.id + ' · ' + nfmt(x.size) + ' 行', link(x.status, 'open-batch', x.id)),
      )
      .join(''),
    link('全部批次', 'all-batches'),
  );
  const quality = panel(
    '字段识别说明',
    '按样例结构确定映射',
    listrow(
      '确定性匹配',
      Object.values(t.mapping).filter(Boolean).length +
        ' / ' +
        M.fields[t.source].length +
        ' 个源字段已匹配',
    ) +
      listrow(
        '公开字段目录',
        'CnOpenData 线上招聘网站信息表 A–G',
        '<a href="https://www.cnopendata.com/data/m/labour%26recruit/recruitment.html" target="_blank" rel="noopener">查看来源 ↗</a>',
      ),
  );
  const top = head(
    '数据运营',
    '数据导入与分析',
    '选择招聘来源样例，确认字段、核验发布差异，并将本批结果追溯至岗位明细。',
    btn('正式文件导入', 'official') +
    btn('下载示例 CSV', 'sample-csv', '', '', 'download') +
      btn('新建导入', 'new-import', '', 'primary', 'upload-cloud'),
    '文件接入 → 字段映射 → 整批核验',
  );
  const work =
    '<section class="panel"><header class="panel-h"><div><h2>招聘数据导入任务</h2><p>' +
    esc(
      b
        ? b.id + ' · ' + b.name
        : '当前阶段 · ' + ['', '选择样例', '字段映射', '数据校验', '核验与提交'][step],
    ) +
    '</p></div>' +
    tag(b ? b.status : t.source + ' 来源', b?.status === '整批退回' ? 'red' : '') +
    '</header>' +
    stepper(step) +
    '<div class="pad">' +
    (b ? batchResult(b) : draftImport(t)) +
    '</div></section>';
  return (
    top +
    kpis([
      ['导入任务', db.batches.length, '个', '含七个教学基线批次', 'inbox'],
      ['已入库招聘发布', nfmt(db.records.length), '条', '按可确认的发布标识去重', 'database', 'purple'],
      [
        '演示新增批次',
        db.batches.filter((x) => !x.seed).length,
        '个',
        '包含已完成与整批退回',
        'clock-3',
        'amber',
      ],
    ]) +
    grid('major', work, stack(guide, recent, quality))
  );
}
Object.assign(commands, {
  'new-import': () => {
    freshTask('E', 'normal', 1);
    navTo('imports');
  },
  'step-back': () => {
    ui.step = Math.max(1, ui.step - 1);
    render();
  },
  'step-map': () => {
    ui.step = 2;
    render();
  },
  validate: () => {
    ui.preview = M.preview(db, ui.task);
    ui.bases = {};
    ui.step = 3;
    render();
  },
  'step-review': () => {
    ui.step = 4;
    render();
  },
  commit: () => {
    if (sess.role !== '数据分析员') return announce('请使用数据分析员角色');
    const b = M.submit(db, ui.task, ui.bases);
    save();
    navTo('imports', { batch: b.id });
  },
  'fix-batch': (id) => {
    const b = db.batches.find((x) => x.id === id);
    if (!b || !b.fingerprint) return;
    const [source, rows, mapping, channel, acquired, citation] = JSON.parse(b.fingerprint);
    freshTask(source, b.scenario || 'normal');
    Object.assign(ui.task, { rows, mapping, channel, acquired, citation });
    navTo('imports');
  },
  'all-batches': () =>
    show(
      '导入批次',
      db.batches
        .map((b) => listrow(b.name, b.id + ' · ' + b.status, link('查看批次', 'open-batch', b.id)))
        .join(''),
    ),
  'sample-csv': () => {
    const t = ui.task || M.sample();
    const fields = M.fields[t.source],
      csv = (v) => '"' + String(v ?? '').replaceAll('"', '""') + '"';
    download(
      '招聘样例-' + t.source + '.csv',
      '\ufeff' +
        [fields, ...t.rows.map((r) => fields.map((k) => r.raw[k]))]
          .map((row) => row.map(csv).join(','))
          .join('\r\n'),
      'text/csv;charset=utf-8',
    );
  },
});
Object.assign(changes, {
  source: (v) => {
    freshTask(v, ui.task.scenario, ui.step);
    render();
  },
  scenario: (v) => {
    freshTask(ui.task.source, v, ui.step);
    render();
  },
  map: (v, el) => {
    ui.task.mapping[el.dataset.field] = v;
    render();
    const target = [...surface.querySelectorAll('[data-change=map]')].find(
      (x) => x.dataset.field === el.dataset.field,
    );
    target?.focus();
  },
});
onSurface('input', (e) => {
  if (e.target.dataset.meta) ui.task[e.target.dataset.meta] = e.target.value;
  if (e.target.dataset.basis) ui.bases[e.target.dataset.basis] = e.target.value;
});
pageViews.imports = importPage;
function recommendationEvidence(id, pub) {
  const rec = M.recommendations.find((x) => x.id === id),
    chosen = pub && db.records.find((r) => r.id === pub && r.skills.includes(rec.skill));
  const rows = db.records.filter((r) => r.skills.includes(rec.skill));
  const sample = chosen || rows.at(-1),
    course = db.courses.find((c) => c.id === rec.course);
  show(
    '建议依据 · ' + rec.skill,
    stack(
      listrow('岗位侧证据', nfmt(rows.length) + ' 条合成招聘发布涉及' + rec.skill + '。'),
      sample ? listrow(sample.title, sample.description, link('查看发布证据', 'record', sample.id)) : '',
      listrow('课程侧证据', course.name + ' · 当前登记技能：' + course.skills.join('、')),
      notice('对照范围为已登记的课程技能与获准展示的样本片段。'),
      btn('打开对应课程', 'course', course.id, 'primary', 'book-open'),
    ),
  );
}
function advicePage(q) {
  const selected = q.get('rec'),
    pub = q.get('pub'),
    p = pub && db.records.find((r) => r.id === pub);
  const ordered = [...M.recommendations].sort(
    (a, b) => Number(b.id === selected) - Number(a.id === selected),
  );
  const counts = (type) => M.recommendations.filter((r) => r.type === type).length;
  const cards = ordered
    .filter((r) => ui.advice === '全部' || r.type === ui.advice)
    .map((r) => {
      const course = db.courses.find((c) => c.id === r.course),
        draft = db.drafts.find((d) => d.course === r.course && d.skill === r.skill);
      return (
        '<article class="suggest"><div class="spread"><div class="tags">' +
        tag(r.type) +
        tag(r.skill, 'purple') +
        '</div>' +
        tag(draft?.status || '待研判', draft?.status === '已通过' ? 'green' : 'amber') +
        '</div><h3>' +
        esc(r.title) +
        '</h3><p>' +
        esc(r.text) +
        '</p><div class="spread"><span class="small muted">' +
        esc(course.name) +
        ' · ' +
        esc(course.code) +
        '</span><div class="actions">' +
        btn('查看依据', 'rec-evidence', r.id, '', 'file-text') +
        (r.type === '专业方向'
          ? ''
          : btn(draft ? '查看草稿' : '生成课程草稿', 'make-draft', r.id, 'primary', 'pencil')) +
        '</div></div></article>'
      );
    })
    .join('');
  const status = panel(
    '评审进度',
    '按课程草稿的当前状态统计',
    ['草稿', '待审', '已退回', '已通过']
      .map((s) =>
        listrow(
          s,
          '课程变更草稿',
          tag(db.drafts.filter((d) => d.status === s).length + ' 项', s === '已通过' ? 'green' : ''),
        ),
      )
      .join(''),
  );
  return (
    head(
      '专业建设决策',
      '2027 级专业动态调整建议',
      '结合长三角岗位技能变化与课程覆盖情况，逐项核对调整建议及其依据。',
      btn('查看课程体系', 'route', 'courses', '', 'book-open'),
      '2027 级培养方案',
    ) +
    '<div class="contextbar"><strong>' +
    icon('clipboard-check') +
    '2027 级专业动态调整方案</strong><span>软件工程专业 · AI 协同开发方向</span></div>' +
    kpis([
      ['建议总数', M.recommendations.length, '条', '全部调整建议', 'lightbulb'],
      ['专业方向', counts('专业方向'), '项', '面向专业方向研判', 'compass', 'purple'],
      ['课程内容', counts('课程内容'), '项', '进入课程变更草稿', 'book-open', 'green'],
      ['知识技能点', counts('知识技能点'), '项', '关联岗位能力证据', 'tags', 'amber'],
    ]) +
    grid(
      'major',
      panel(
        '调整建议清单',
        '按建议类型查阅证据与课程动作',
        tabbar(
          ['全部', '专业方向', '课程内容', '知识技能点'].map((s) => [
            s,
            s + ' ' + (s === '全部' ? M.recommendations.length : counts(s)),
          ]),
          ui.advice,
          'advice-tab',
        ) + cards,
      ),
      stack(
        panel(
          '本轮建议依据',
          '长三角软件和信息技术服务业',
          listrow('招聘发布库', nfmt(db.records.length) + ' 条合成发布') +
            listrow(
              '课程知识技能',
              db.courses.length +
                ' 门课程 · ' +
                new Set(db.courses.flatMap((c) => c.skills)).size +
                ' 项技能',
            ) +
            (p ? listrow('当前追溯岗位', p.title, link('查看证据', 'record', p.id)) : ''),
        ),
        status,
        panel(
          '调整影响评估',
          '课程侧可核对范围',
          '<div class="mini-grid">' +
            mini('涉及课程', new Set(M.recommendations.map((r) => r.course)).size + ' 门') +
            mini('已建草稿', db.drafts.length + ' 份') +
            '</div>',
        ),
      ),
    )
  );
}
function draftEditor(c, d) {
  const edit = sess.role === '教师' && ['草稿', '已退回'].includes(d.status),
    review = sess.role === '专业负责人' && d.status === '待审';
  const lastReturn = d.history.filter((e) => e.status === '已退回').at(-1);
  return (
    '<article class="choice-card" style="margin-top:10px"><div class="spread"><h3>' +
    esc(d.skill) +
    ' · 课程变更</h3>' +
    tag(d.status, d.status === '已通过' ? 'green' : 'amber') +
    '</div>' +
    (lastReturn ? notice('上次退回理由：' + lastReturn.note, 'amber') : '') +
    (edit
      ? '<label>拟新增或修改的课程技能点<textarea data-draft-text="' +
        d.id +
        '">' +
        esc(d.text) +
        '</textarea></label>'
      : listrow('拟变更内容', d.text)) +
    (review
      ? '<label>评审意见（退回时必填）<textarea data-review-note="' +
        d.id +
        '" placeholder="说明需要补充的证据或实训内容"></textarea></label>'
      : '') +
    '<div class="actions">' +
    (edit
      ? btn('提交审批', 'submit-draft', d.id, 'primary')
      : review
        ? btn('退回修改', 'return-draft', d.id) + btn('审批通过', 'approve-draft', d.id, 'primary')
        : d.status === '已通过'
          ? ''
          : btn(
              '切换为' + (d.status === '待审' ? '专业负责人' : '教师'),
              'role',
              d.status === '待审' ? '专业负责人' : '教师',
            )) +
    '</div>' +
    '<details><summary>流转记录 · ' +
    d.history.length +
    ' 条</summary>' +
    d.history.map((h) => listrow(h.status, h.note)).join('') +
    '</details></article>'
  );
}
function coursesPage(q) {
  const c = db.courses.find((x) => x.id === q.get('course')) || db.courses[0],
    drafts = db.drafts.filter((x) => x.course === c.id);
  const catalog = panel(
    '课程目录',
    '软件工程专业 · 选择课程',
    '<div class="course-list">' +
      db.courses
        .map(
          (x) =>
            '<button class="' +
            (c.id === x.id ? 'active' : '') +
            '" data-act="course" data-val="' +
            x.id +
            '"><b>' +
            esc(x.name) +
            '</b><small>' +
            x.code +
            ' · ' +
            x.credits +
            ' 学分</small></button>',
        )
        .join('') +
      '</div>',
  );
  const detail = panel(
    c.name,
    '课程编码 ' + c.code + ' · 核心专业课程',
    stack(
      '<div class="notice">' +
        icon('book-open') +
        '　围绕' +
        esc(c.name) +
        '的核心概念、工具与工程实践，按岗位证据迭代课程技能点。</div>',
      '<div class="mini-grid">' +
        mini('学分 / 学时', c.credits + ' / ' + c.hours) +
        mini('课程模块', c.units.length + ' 个') +
        mini('知识技能点', c.skills.length + ' 项') +
        '</div>',
      '<div><h3>知识技能点</h3>' +
        table(
          ['技能点编码', '技能名称', '归属课程', '状态'],
          c.skills.map((s, i) => [
            esc(c.code + '-K' + String(i + 1).padStart(2, '0')),
            esc(s),
            esc(c.name),
            tag('已生效', 'green'),
          ]),
        ) +
        '</div>',
    ),
    btn('查看课程建议', 'route', 'advice', '', 'lightbulb'),
  );
  const review = panel(
    '课程变更草稿',
    '教师提交，专业负责人审批；通过后更新已生效技能点',
    drafts.length
      ? drafts.map((d) => draftEditor(c, d)).join('')
      : empty('当前课程尚无变更草稿。可从专业调整建议中查看证据并生成草稿。') +
          link('查阅调整建议', 'route', 'advice', 'arrow-right'),
  );
  return (
    head(
      '专业建设',
      '课程体系与知识技能点',
      '按课程核对知识技能、单元与课时结构，追踪产业技能变化带来的更新任务。',
      btn('预览大纲', 'syllabus', c.id, '', 'file-text'),
      '2027 级培养方案',
    ) +
    '<div class="contextbar"><strong>' +
    icon('school') +
    '培养方案 · 软件工程</strong><span>本科 · 计算机与软件学院</span></div>' +
    kpis([
      ['课程总数', db.courses.length, '门', '已登记核心课程', 'book-open'],
      [
        '知识技能点',
        new Set(db.courses.flatMap((x) => x.skills)).size,
        '项',
        '已生效技能去重',
        'tags',
        'purple',
      ],
      [
        '课程变更草稿',
        db.drafts.length,
        '份',
        '待审 ' + db.drafts.filter((x) => x.status === '待审').length + ' 份',
        'clipboard-check',
        'amber',
      ],
    ]) +
    grid(
      'course-grid',
      catalog,
      stack(
        detail,
        review,
        panel(
          '课程单元与课时结构',
          '按当前示例大纲分配',
          table(
            ['课程单元', '课时'],
            c.units.map((v, i) => [
              esc(v),
              Math.floor(c.hours / c.units.length) + (i < c.hours % c.units.length ? 1 : 0) + ' 学时',
            ]),
          ),
        ),
      ),
    )
  );
}
function processDraft(id, action) {
  const term =
    action === 'submit'
      ? surface.querySelector('[data-draft-text="' + id + '"]')?.value
      : surface.querySelector('[data-review-note="' + id + '"]')?.value;
  M.reviewDraft(db, id, action, sess.role, term || '');
  save();
  render();
  announce('课程草稿已' + { submit: '提交审批', return: '退回修改', approve: '通过审批' }[action]);
}
Object.assign(commands, {
  'advice-tab': (v) => {
    ui.advice = v;
    render();
  },
  'rec-evidence': (id) => recommendationEvidence(id, locationState().q.get('pub')),
  'make-draft': (id) => {
    const r = M.recommendations.find((x) => x.id === id);
    if (!r || r.type === '专业方向') return;
    if (!['教师', '专业负责人'].includes(sess.role)) return announce('当前角色没有课程访问权');
    const d = M.createDraft(db, r.course, r.skill);
    save();
    navTo('courses', { course: r.course, draft: d.id });
  },
  course: (id) => {
    closeDialog();
    navTo('courses', { course: id });
  },
  'submit-draft': (id) => processDraft(id, 'submit'),
  'return-draft': (id) => processDraft(id, 'return'),
  'approve-draft': (id) => processDraft(id, 'approve'),
  syllabus: (id) => {
    const c = db.courses.find((x) => x.id === id);
    show(
      c.name + ' · 课程大纲',
      stack(
        listrow('课程基本信息', c.code + ' · ' + c.credits + ' 学分 · ' + c.hours + ' 学时'),
        listrow('教学单元', c.units.join('、')),
        listrow('已生效技能点', c.skills.join('、')),
      ),
    );
  },
});
pageViews.advice = advicePage;
pageViews.courses = coursesPage;
