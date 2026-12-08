import M from './data.js';
import TalentAI from './ai.js';
import { aiModelPanel } from './ai-view.js';
import reportCover from './assets/report-cover.webp';
import {
  commands, db, download, locationState, navTo, onSurface, pageViews, permitted, render,
  routes, sess, show, ui,
} from './workspace.js';
import {
  btn, empty, esc, grid, head, icon, kpis, link, listrow, mini, nfmt, notice, panel,
  percent, ranks, stack, tabbar, table, tag,
} from './markup.js';

const reportCatalog = [
  {
    id: 'annual',
    name: '2026 年度长三角软件产业人才需求与专业建设分析报告',
    period: '2025 Q4 — 2026 Q3',
    start: '2025-10-01',
    end: '2026-09-30',
    type: '年度报告',
  },
  {
    id: 'skills',
    name: '2026 Q3 岗位与技能热度分析报告',
    period: '2026 Q3',
    start: '2026-07-01',
    end: '2026-09-30',
    type: '季度分析',
  },
  {
    id: 'course',
    name: '2026 上半年课程技能覆盖专题报告',
    period: '2026 Q1 — Q2',
    start: '2026-01-01',
    end: '2026-06-30',
    type: '教学专题',
  },
];
function reportNumbers(r) {
  const rows = db.records.filter((x) => x.date >= r.start && x.date <= r.end),
    s = M.metrics(rows);
  const top = s.skills[0] || ['暂无', 0],
    gaps = s.skills.filter(([v]) => !db.courses.some((c) => c.skills.includes(v)));
  return {
    s,
    lines: [
      [
        '区域岗位需求与覆盖范围',
        '统计期内共 ' +
          nfmt(s.total) +
          ' 条招聘发布，覆盖 ' +
          s.companies +
          ' 家企业和 ' +
          new Set(rows.map((x) => x.city)).size +
          ' 个城市。',
        nfmt(s.total) + ' 条发布',
      ],
      [
        'AI 协同岗位与工程能力',
        'AI 协同类岗位共 ' + nfmt(s.ai) + ' 条，占同期全部发布的 ' + percent(s.ai, s.total) + '。',
        percent(s.ai, s.total),
      ],
      [
        '岗位技能与课程供给差距',
        top[0] +
          ' 出现在 ' +
          nfmt(top[1]) +
          ' 条发布中。' +
          (gaps.length
            ? '当前课程尚未登记 ' +
              gaps
                .slice(0, 3)
                .map((x) => x[0])
                .join('、') +
              ' 等技能。'
            : '当前课程已经登记所涉及的全部技能。'),
        s.skills.length + ' 项技能',
      ],
      [
        '专业建设与课程变更',
        '当前已有 ' +
          db.drafts.length +
          ' 份课程变更草稿，其中 ' +
          db.drafts.filter((d) => d.status === '已通过').length +
          ' 份获批。',
        db.courses.length + ' 门课程',
      ],
    ],
  };
}
function activeReport() {
  return reportCatalog.find((r) => r.id === locationState().q.get('id')) || reportCatalog[0];
}
function readReport() {
  const r = activeReport(),
    { lines } = reportNumbers(r);
  show(
    r.type + ' · 在线阅读',
    stack(
      '<h2>' + esc(r.name) + '</h2>',
      notice(
        '统计期间 ' +
          r.period +
          '。数据来自 CnOpenData A–G 字段结构的合成招聘发布；课程变更状态取自当前演示会话。',
      ),
      ...lines.map(([a, b]) => listrow(a, b)),
      listrow(
        '统计方法',
        '每条招聘发布按唯一发布标识去重。人数未知保留为空，技能按每条发布中确认的标签统计。',
      ),
    ),
  );
}
function reportsPage() {
  const r = activeReport(),
    { s, lines } = reportNumbers(r);
  const cover =
    r.id === 'annual'
      ? '<img class="report-cover" src="' + reportCover + '" alt="产业人才需求与专业建设分析报告封面">'
      : '<div class="other-cover"><small>RESEARCH REPORT · 2026</small><h2>' +
        esc(r.type) +
        '</h2><p>' +
        esc(r.period) +
        '</p></div>';
  const hero =
    '<section class="panel report-hero">' +
    cover +
    '<div class="report-info"><div class="spread"><div class="tags">' +
    tag('已编制', 'green') +
    tag(r.type) +
    '</div><div class="actions">' +
    btn('在线阅读', 'read-report') +
    btn('导出文本', 'export-report', '', 'primary', 'download') +
    '</div></div><div><h2>' +
    esc(r.name) +
    '</h2><p class="muted small">汇总招聘需求、岗位技能与课程建设依据，供校内专业建设与教学研讨使用。</p></div><div class="mini-grid">' +
    mini('报告章节', '4 章') +
    mini('统计期间', r.period) +
    mini('样本来源', 'A–G 合成数据') +
    '</div></div></section>';
  const conclusions = lines
    .map(
      ([a, b, c], i) =>
        '<div class="listrow booklink"><span class="iconbox">' +
        String(i + 1).padStart(2, '0') +
        '</span><div style="flex:1"><div class="spread"><h3>' +
        esc(a) +
        '</h3>' +
        tag(c, i === 1 ? 'green' : '') +
        '</div><p>' +
        esc(b) +
        '</p></div></div>',
    )
    .join('');
  const library = reportCatalog
    .map((x) =>
      listrow(
        x.name,
        x.period + ' · ' + x.type,
        x === r ? tag('当前阅读', 'green') : link('切换报告', 'report', x.id),
      ),
    )
    .join('');
  return (
    head(
      '成果输出',
      '报告与成果',
      '面向校内指导与专业评审，查阅人才需求分析、课程调整依据及年度建设成果。',
      btn('导出汇总报告', 'export-report', '', 'primary', 'download'),
      '汇总报告 · 年度建设 · 评审留档',
    ) +
    hero +
    kpis([
      ['收录报告', reportCatalog.length, '份', '年度、季度与教学专题', 'files'],
      ['引用招聘发布', nfmt(s.total), '条', '当前报告统计期间', 'database', 'green'],
      ['覆盖技能', s.skills.length, '项', '已确认的岗位技能标签', 'tags', 'purple'],
      [
        '课程变更成果',
        db.drafts.filter((d) => d.status === '已通过').length,
        '项',
        '当前会话已通过的课程变更',
        'clipboard-check',
        'amber',
      ],
    ]) +
    stack(
      grid(
        'major',
        panel('年度关键结论', '当前所选报告 · ' + r.period, conclusions),
        panel('报告库', '切换报告后同步更新摘要和正文', library),
      ),
      panel(
        '建设成果台账',
        '年度教学演示材料',
        table(
          ['成果', '类型', '统计期间', '查看'],
          reportCatalog.map((x) => [
            esc(x.name),
            esc(x.type),
            esc(x.period),
            link('在线阅读', 'open-report', x.id),
          ]),
        ),
      ),
    )
  );
}
const accounts = [
  ['林知远', '专业负责人', '计算机与软件学院'],
  ['陈思齐', '教师', '软件工程教研室'],
  ['叶清', '教师', '人工智能教研室'],
  ['周宁', '数据分析员', '产业数据组'],
  ['沈阅', '审计员', '审计办公室'],
  ['程安', '系统管理员', '信息中心'],
];
const permissionColumns = ['岗位分析', 'AI 分析', '模型配置', '导入', '提审', '审批', '账号', '日志'];
const permissionGrants = {
  专业负责人: ['岗位分析', 'AI 分析', '审批'],
  教师: ['岗位分析', 'AI 分析', '提审'],
  数据分析员: ['岗位分析', 'AI 分析', '导入'],
  系统管理员: ['AI 分析', '模型配置', '账号'],
  审计员: ['AI 分析', '日志'],
};
const duties = {
  专业负责人: '查看区域趋势、核验岗位依据和审批课程变更',
  教师: '查阅汇总与获准证据，编辑并提交草稿',
  数据分析员: '人工导入、字段核验、批次与招聘发布追溯',
  系统管理员: '维护账号角色及授权配置',
  审计员: '只读查看演示操作日志',
};
function adminPage() {
  const audit = sess.role === '审计员';
  const tabs = audit
    ? [['logs', '操作日志']]
    : [
        ['accounts', '账号与角色'],
        ['tags', '技能标签体系'],
        ['sources', '数据源配置'],
        ['models', 'AI 大模型配置'],
      ];
  const selected = audit ? 'logs' : tabs.some(([k]) => k === ui.adminTab) ? ui.adminTab : 'accounts';
  let body;
  if (selected === 'logs') {
    body = panel(
      '操作日志',
      '只读 · 最新操作在前',
      db.logs.length
        ? table(
            ['操作时间', '角色', '操作内容'],
            db.logs.map((r) => [esc(r.time), esc(r.role), esc(r.action)]),
          )
        : empty('当前会话暂无操作记录。'),
    );
  } else if (selected === 'accounts') {
    const roleCounts = M.rank(accounts.map((a) => a[1]));
    const search = ui.accountQuery || '';
    const accountRows = accounts.filter((row) => row.some((value) => value.includes(search)));
    body = grid(
      'major',
      panel(
        '账号列表',
        '校内演示账号与工作范围',
        '<form class="account-search inline" id="account-search"><label>搜索账号 <input name="query" value="' +
          esc(search) +
          '" placeholder="姓名、角色或组织"></label><button class="btn" type="submit">查询</button></form>' +
          table(
            ['姓名', '组织', '角色', '状态', '授权'],
            accountRows.map(([name, role, org]) => [
              '<b>' + esc(name) + '</b>',
              esc(org),
              tag(role),
              tag('正常', 'green'),
              link('查看权限', 'permissions', role),
            ]),
          ),
      ),
      stack(
        panel('角色分布', '当前演示账号数量', ranks(roleCounts, 'permissions')),
        panel(
          '权限矩阵',
          '按实际角色职责展示',
          '<div class="matrix">' +
            table(
              ['角色', ...permissionColumns],
              M.roles.map((r) => [
                esc(r),
                ...permissionColumns.map((k) =>
                  permissionGrants[r].includes(k)
                    ? '<span aria-label="允许" class="matrix-yes">' + icon('check') + '</span>'
                    : '<span aria-label="无权限">—</span>',
                ),
              ]),
            ) +
            '</div>',
        ),
      ),
    );
  } else if (selected === 'tags') {
    body = panel(
      '技能标签体系',
      '合成招聘发布中的已确认标签',
      table(
        ['技能标签', '引用发布', '状态'],
        M.metrics(db.records).skills.map(([v, n]) => [esc(v), nfmt(n), tag('已确认', 'green')]),
      ),
    );
  } else if (selected === 'sources') {
    body = panel(
      '数据源配置',
      '本地演示来源目录',
      table(
        ['来源', '公开字段数', '样例模式', '字段目录'],
        M.sources.map((s) => [
          s + ' 来源',
          String(M.fields[s].length),
          '本地合成样例',
          link('查看字段', 'source-fields', s),
        ]),
      ),
    );
  } else body = aiModelPanel();
  return (
    head(
      '系统设置',
      '系统管理',
      '查看校内账号、角色职责与数据源范围，按演示角色核对权限与操作记录。',
      audit ? '' : btn('查看审计视角', 'role', '审计员', '', 'history'),
      '校内系统 · 角色与权限',
    ) +
    (audit
      ? ''
      : kpis([
          ['账号总数', accounts.length, '人', '校内演示账号', 'users'],
          ['角色类型', M.roles.length, '类', '依据项目职责划分', 'shield-check', 'purple'],
          ['技能标签', M.metrics(db.records).skills.length, '项', '已确认技能', 'tags', 'green'],
          ['数据来源', M.sources.length, '类', '合成招聘来源 A–G', 'database', 'amber'],
        ])) +
    tabbar(tabs, selected, 'admin-tab') +
    body
  );
}
Object.assign(commands, {
  'read-report': readReport,
  report: (id) => navTo('reports', { id }),
  'open-report': (id) => {
    if (activeReport().id === id) {
      readReport();
      return;
    }
    navTo('reports', { id }).then(readReport);
  },
  'export-report': () => {
    const r = activeReport();
    download(
      r.name + '.txt',
      [
        r.name,
        '统计期间 ' + r.period,
        '来源：A–G 合成招聘发布及当前课程演示数据。',
        ...reportNumbers(r).lines.map(([a, b]) => a + '\n' + b),
      ].join('\n\n'),
    );
  },
  'admin-tab': (v) => {
    ui.adminTab = v;
    render();
  },
  permissions: (role) =>
    show(
      role + ' · 授权范围',
      stack(
        listrow('主要职责', duties[role]),
        listrow('AI 分析范围', TalentAI.topics[role][2]),
        listrow('可进入模块', permitted[role].map((k) => routes[k][0]).join('、')),
      ),
    ),
  'source-fields': (s) =>
    show(
      s + ' 来源 · 公开字段目录',
      '<div class="tags">' + M.fields[s].map((f) => tag(f)).join('') + '</div>',
    ),
});
pageViews.reports = reportsPage;
pageViews.admin = adminPage;

onSurface('submit', (e) => {
  if (e.target.id === 'account-search') {
    e.preventDefault();
    ui.accountQuery = new FormData(e.target).get('query').trim();
    render();
  }
});
