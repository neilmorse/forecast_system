import M from './data.js';
import {
  announce, closeDialog, commands, db, download, locationState, makeChart, navTo,
  onSurface, pageViews, permitted, render, save, sess, show, ui,
} from './workspace.js';
import {
  btn, empty, esc, grid, head, icon, kpis, link, listrow, mini, nfmt, notice, panel,
  percent, ranks, sel, stack, tabbar, table, tag,
} from './markup.js';

const palette = ['#176ba8', '#14947c', '#8299b5', '#776bbc', '#d39847'];
const periods = [
  ['2026Q3', '2026 Q3'],
  ['2026Q2', '2026 Q2'],
  ['2026Q1', '2026 Q1'],
  ['2025Q4', '2025 Q4'],
  ['2025Q3', '2025 Q3'],
  ['2025', '2025 年度'],
  ['all', '全部期间'],
];
function filters() {
  const f = sess.filter;
  const region = [['', '长三角全域'], ...new Set(Object.values(M.provinces)), ...M.cities];
  return (
    '<form id="scope-form" class="filterbar"><strong>' +
    icon('filter') +
    '筛选条件</strong>' +
    sel('周期', 'period', periods, f.period) +
    sel('区域', 'region', region, f.region) +
    sel('岗位族', 'family', [['', '全部岗位'], ...M.families], f.family) +
    '<button class="btn" type="submit">应用筛选</button><span class="scope-caption">当前范围 · ' +
    esc(scopeName()) +
    '</span></form>'
  );
}
function scopeName() {
  return [
    periods.find((x) => x[0] === sess.filter.period)?.[1],
    sess.filter.region || '长三角全域',
    sess.filter.family || '全部岗位',
  ].join(' · ');
}
onSurface('submit', (e) => {
  if (e.target.id !== 'scope-form') return;
  e.preventDefault();
  const form = e.target;
  sess.filter = Object.fromEntries(
    ['period', 'region', 'family'].map((k) => [
      k,
      form.querySelector('[data-change="' + k + '"]').value,
    ]),
  );
  save();
  const { page, q } = locationState();
  if (q.has('city')) {
    q.delete('city');
    navTo(page, Object.fromEntries(q));
  } else render();
  announce('已应用筛选条件');
});
function periodGroups(rows, period) {
  let labels = [];
  const quarter = /^(\d{4})Q([1-4])$/.exec(period || '');
  const daily = !!quarter;
  if (daily) {
    const start = Date.UTC(+quarter[1], (+quarter[2] - 1) * 3, 1),
      end = Date.UTC(+quarter[1], +quarter[2] * 3, 1);
    for (let day = start; day < end; day += 86400000)
      labels.push(new Date(day).toISOString().slice(0, 10));
  } else if (period === '2025')
    labels = Array.from({ length: 12 }, (_, i) => '2025-' + String(i + 1).padStart(2, '0'));
  else labels = [...new Set(rows.map((r) => r.date?.slice(0, 7)).filter(Boolean))].sort();
  const keyed = new Map(labels.map((l) => [l, []]));
  for (const r of rows) keyed.get(daily ? r.date : r.date?.slice(0, 7))?.push(r);
  return { labels: labels.map((v) => (daily ? v.slice(5) : v)), groups: [...keyed.values()] };
}
function chartOptions(small = false) {
  return {
    responsive: true,
    maintainAspectRatio: false,
    animation: false,
    normalized: true,
    interaction: { mode: 'index', intersect: false },
    plugins: { legend: { display: false }, tooltip: { enabled: !small, backgroundColor: '#0b355f' } },
    scales: {
      x: {
        display: !small,
        grid: { display: false },
        border: { display: false },
        ticks: { maxTicksLimit: 9, maxRotation: 0, color: '#687e93', font: { size: 10 } },
      },
      y: {
        display: !small,
        beginAtZero: true,
        border: { display: false },
        grid: { color: '#e3ebf2' },
        ticks: { maxTicksLimit: 5, color: '#687e93', font: { size: 10 } },
      },
    },
  };
}
function graph(type, labels, datasets, title, small = false) {
  return makeChart(
    {
      type,
      data: {
        labels,
        datasets: datasets.map((d, i) => ({
          label: d.label,
          data: d.data,
          borderColor: d.color || palette[i],
          backgroundColor: d.fillColor || palette[i],
          borderWidth: type === 'bar' ? 0 : small ? 1.6 : 2.2,
          pointRadius: 0,
          pointHoverRadius: 4,
          tension: 0.22,
          fill: d.fill || false,
          borderRadius: 3,
          ...d,
        })),
      },
      options: chartOptions(small),
    },
    title,
  );
}
function previousPeriod(p) {
  const match = /^(\d{4})Q([1-4])$/.exec(p);
  return match ? Number(match[1]) - 1 + 'Q' + match[2] : p === '2025' ? '2024' : '';
}
function summaryCards(rows, stats, groups) {
  const old = M.filtered(db, { ...sess.filter, period: previousPeriod(sess.filter.period) });
  const change =
    old.length && previousPeriod(sess.filter.period)
      ? ((100 * (rows.length - old.length)) / old.length).toFixed(1)
      : null;
  const trend = groups.map((g) => g.length),
    base = trend.reduce((acc, v) => {
      acc.push((acc.at(-1) || 0) + v);
      return acc;
    }, []);
  const buckets = Array.from({ length: 8 }, (_, i) =>
    groups
      .slice(Math.floor((i * groups.length) / 8), Math.floor(((i + 1) * groups.length) / 8))
      .flat()
      .reduce((n, r) => n + r.skills.length, 0),
  );
  return kpis([
    [
      '岗位需求总量',
      nfmt(stats.total),
      '条',
      tag(change === null ? '无可比基期' : (Number(change) > 0 ? '+' : '') + change + '%', 'green') +
        '　同比 · 去重招聘发布',
      'briefcase-business',
      '',
      graph(
        'line',
        base.map((_, i) => i),
        [{ label: '累计发布', data: base }],
        '本期发布累计走势',
        true,
      ),
    ],
    [
      '技能标签热度',
      stats.skills.length,
      '项',
      tag('已确认', 'purple') + '　所选范围内的技能标签',
      'tags',
      'purple',
      graph(
        'bar',
        buckets.map((_, i) => i),
        [{ label: '技能提及次数', data: buckets, fillColor: '#9d9fe4' }],
        '八个时段的技能提及次数',
        true,
      ),
    ],
    [
      'AI 协同岗位占比',
      percent(stats.ai, stats.total).replace('%', ''),
      '%',
      tag(nfmt(stats.ai) + ' 条', 'green') + '　占全部招聘发布',
      'sparkles',
      'green',
      '<div class="inline" style="height:100%"><div class="track" style="flex:1"><i style="width:' +
        (stats.total ? (stats.ai * 100) / stats.total : 0) +
        '%;--bar:#16957c"></i></div></div>',
    ],
    [
      '数据覆盖企业',
      nfmt(stats.companies),
      '家',
      tag('企业主体去重', 'amber') +
        '　覆盖 ' +
        new Set(rows.map((r) => r.city).filter(Boolean)).size +
        ' 城',
      'building-2',
      'amber',
      '<div class="kpi-avatars"><b>软</b><b>数</b><b>智</b><b>云</b> 软件与信息服务</div>',
    ],
  ]);
}
function jobTable(rows) {
  const counts = M.rank(rows.map((r) => r.title));
  return counts.length
    ? table(
        ['岗位名称', '发布条数', '已知需求人数', '核心技能', '操作'],
        counts.map(([name, num]) => {
          const sample = rows.find((r) => r.title === name),
            known = rows.filter((r) => r.title === name).reduce((a, r) => a + (r.count || 0), 0);
          return [
            '<b>' + esc(name) + '</b><small>' + esc(sample.family) + '</small>',
            nfmt(num),
            nfmt(known),
            '<div class="tags">' +
              sample.skills
                .slice(0, 3)
                .map((s) => tag(s))
                .join('') +
              '</div>',
            link('查看岗位', 'job', name, 'chevron-right'),
          ];
        }),
      )
    : empty('当前筛选范围没有岗位发布。');
}
function legend(names) {
  return (
    '<div class="legend">' +
    names.map((n, i) => '<span style="--bar:' + palette[i] + '">' + esc(n) + '</span>').join('') +
    '</div>'
  );
}
function currentRows() {
  return M.filtered(db, sess.filter);
}
function overview() {
  const rows = currentRows(),
    stats = M.metrics(rows),
    { groups, labels } = periodGroups(rows, sess.filter.period);
  const series = M.families.map((family, i) => {
    let sum = 0;
    return {
      label: family,
      data: groups.map((g) => {
        const n = g.filter((r) => r.family === family).length;
        sum += n;
        return ui.trend === 'cumulative' ? sum : n;
      }),
      fill: i === 0,
      fillColor: i === 0 ? '#22699a12' : palette[i],
    };
  });
  const trend = panel(
    '岗位需求趋势',
    scopeName() + ' · 单位：条',
    '<div class="chartbox">' +
      graph('line', labels, series, '三类岗位招聘发布趋势') +
      '</div><div class="chartstats">' +
      M.families
        .map(
          (f) =>
            '<div><span>' +
            f +
            '</span><b>' +
            nfmt(rows.filter((r) => r.family === f).length) +
            '</b></div>',
        )
        .join('') +
      '</div>',
    legend(M.families) +
      tabbar(
        [
          ['cumulative', '本期累计'],
          ['daily', '分期数量'],
        ],
        ui.trend,
        'trend',
      ),
  );
  const skills = panel(
    '技能热度排行',
    '按包含该技能的招聘发布条数排序',
    ranks(stats.skills, 'skill'),
    link('查看全部', 'all-skills', '', 'chevron-right'),
  );
  const city = panel(
    '区域岗位需求对比',
    '点击城市，下钻至对应岗位',
    ranks(M.rank(rows.map((r) => r.city)), 'city'),
  );
  const gaps = stats.skills
    .filter(([skill]) => !db.courses.some((c) => c.skills.includes(skill)))
    .slice(0, 3);
  const alert = panel(
    '技能覆盖观察',
    '岗位中出现且课程尚未登记的技能',
    gaps
      .map(([s, v]) => listrow(s, nfmt(v) + ' 条发布涉及此技能', link('查看证据', 'skill', s)))
      .join('') || empty('当前范围没有可见差距'),
  );
  const donut = makeChart(
    {
      type: 'doughnut',
      data: {
        labels: ['AI 协同', '其他岗位'],
        datasets: [
          {
            data: [stats.ai, stats.total - stats.ai],
            backgroundColor: [palette[0], '#eaf0f5'],
            borderWidth: 0,
          },
        ],
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        animation: false,
        cutout: '76%',
        plugins: { legend: { display: false } },
      },
    },
    'AI 协同招聘发布占比',
  );
  const ring = panel(
    'AI 协同岗位结构',
    '分母为当前全部招聘发布',
    '<div class="ring">' +
      donut +
      '<strong>' +
      percent(stats.ai, stats.total) +
      '</strong></div><p class="ring-caption">' +
      nfmt(stats.ai) +
      ' / ' +
      nfmt(stats.total) +
      ' 条</p>',
  );
  return (
    head(
      '重点看板',
      '长三角软件产业人才需求总览',
      '聚焦软件与信息技术服务业，按招聘发布、企业主体和已确认技能核对区域人才需求。',
      btn('导出看板', 'export-scope', '', '', 'download') +
        btn('查看简报', 'brief', '', 'primary', 'file-text'),
      esc(scopeName()) + ' ' + tag('合成样本', 'green'),
    ) +
    filters() +
    summaryCards(rows, stats, groups) +
    stack(
      grid('major dash-major', trend, skills),
      grid('thirds', city, alert, ring),
      grid(
        'major',
        panel('重点岗位需求明细', '点击岗位追溯招聘发布与课程依据', jobTable(rows)),
        panel(
          '数据覆盖与最近导入',
          '当前筛选范围的需求人数与来源批次',
          '<div class="mini-grid">' +
            mini('已知需求人数', nfmt(stats.known) + ' 人') +
            mini('人数未知发布', nfmt(stats.unknown) + ' 条') +
            '</div>' +
            db.batches
              .slice(0, 3)
              .map((b) => listrow(b.name, b.id, link('查看批次', 'open-batch', b.id)))
              .join(''),
        ),
      ),
    )
  );
}
function analysis(q) {
  const rows = currentRows(),
    selection = q.get('skill') || '',
    job = q.get('job') || '';
  const detail = rows.filter(
    (r) => (!selection || r.skills.includes(selection)) && (!job || r.title === job),
  );
  const { groups, labels } = periodGroups(detail, sess.filter.period);
  const byCity = M.rank(detail.map((r) => r.city)),
    skills = M.metrics(detail).skills;
  let plot;
  if (ui.analysisTab === 'demand') {
    const bucketCount = Math.min(8, groups.length);
    const slices = Array.from({ length: bucketCount }, (_, i) =>
      groups
        .slice(
          Math.floor((i * groups.length) / bucketCount),
          Math.floor(((i + 1) * groups.length) / bucketCount),
        )
        .flat(),
    );
    const salary = slices.map((bucket) => {
      const values = bucket
        .map((r) => M.salaryMidpoint(r.salary))
        .filter((v) => v != null)
        .sort((a, b) => a - b);
      const middle = Math.floor(values.length / 2);
      return !values.length
        ? null
        : values.length % 2
          ? values[middle]
          : (values[middle - 1] + values[middle]) / 2;
    });
    const opts = chartOptions();
    opts.scales.y.title = { display: true, text: '发布条数', color: '#587089' };
    opts.scales.pay = {
      type: 'linear',
      position: 'right',
      beginAtZero: true,
      grid: { drawOnChartArea: false },
      title: { display: true, text: '月薪中位数（K 元）', color: '#147c6b' },
      ticks: { maxTicksLimit: 5 },
    };
    const chart = makeChart(
      {
        type: 'bar',
        data: {
          labels: slices.map((_, i) => labels[Math.floor((i * labels.length) / bucketCount)]),
          datasets: [
            {
              type: 'line',
              label: '月薪中位数（K 元）',
              data: salary,
              yAxisID: 'pay',
              borderColor: palette[1],
              backgroundColor: palette[1],
              pointRadius: 2,
              borderWidth: 2,
              order: 0,
            },
            {
              label: '发布条数',
              data: slices.map((a) => a.length),
              yAxisID: 'y',
              backgroundColor: slices.map((_, i) => (i === slices.length - 1 ? palette[0] : '#b0ccdf')),
              borderRadius: 3,
              order: 1,
            },
          ],
        },
        options: opts,
      },
      '各时段招聘发布条数与已知薪资区间中点的中位数',
    );
    plot = panel(
      '岗位需求规模与薪酬走势',
      '左轴为招聘发布条数，右轴为已知薪资区间中点的中位数',
      '<div class="chartbox">' + chart + '</div>' + legend(['招聘发布条数', '月薪中位数（K 元）']),
    );
  } else if (ui.analysisTab === 'skill') {
    plot = panel(
      '技能热度趋势',
      '按发布日统计包含技能的发布数',
      '<div class="chartbox">' +
        graph(
          'line',
          labels,
          skills
            .slice(0, 3)
            .map(([s]) => ({
              label: s,
              data: groups.map((g) => g.filter((r) => r.skills.includes(s)).length),
            })),
          '主要技能发布频次',
        ) +
        '</div>' +
        legend(skills.slice(0, 3).map((r) => r[0])),
    );
  } else {
    plot = panel(
      '技能与岗位关联',
      '同一发布内的技能与岗位共现',
      skills.length
        ? table(
            ['技能', '关联岗位', '涉及发布'],
            skills.slice(0, 7).map(([s, num]) => [
              link(s, 'skill', s),
              esc(
                M.rank(detail.filter((r) => r.skills.includes(s)).map((r) => r.title))
                  .slice(0, 2)
                  .map((r) => r[0])
                  .join('、'),
              ),
              nfmt(num),
            ]),
          )
        : empty('无匹配技能'),
    );
  }
  const ds = M.metrics(detail);
  return (
    head(
      '分析与建议',
      '岗位需求与技能热度分析',
      '比较区域岗位需求、技能热度与岗位关联，从统计结果回到可核对的招聘证据。',
      btn('导出明细', 'export-scope', '', '', 'download'),
      esc(scopeName()),
    ) +
    filters() +
    (selection || job
      ? '<div class="contextbar"><strong>' +
        icon('list-filter') +
        '当前下钻：' +
        esc(selection || job) +
        '</strong>' +
        link('清除下钻', 'route', 'analysis') +
        '</div>'
      : '') +
    kpis([
      ['岗位需求总量', nfmt(ds.total), '条', '筛选范围内的去重发布', 'briefcase-business'],
      [
        '重点岗位族',
        new Set(detail.map((r) => r.title)).size,
        '种',
        '按岗位名称统计',
        'layers',
        'purple',
      ],
      ['已知需求人数', nfmt(ds.known), '人', '人数未知 ' + nfmt(ds.unknown) + ' 条', 'users', 'green'],
      ['覆盖城市', byCity.length, '城', '区域按每条发布的工作城市归属', 'map-pin', 'amber'],
    ]) +
    tabbar(
      [
        ['demand', '岗位需求结构'],
        ['skill', '技能热度趋势'],
        ['link', '技能—岗位关联'],
      ],
      ui.analysisTab,
      'analysis-tab',
    ) +
    stack(
      grid(
        'major',
        plot,
        panel(
          '城市需求分布',
          '条数与占比共用当前发布分母',
          ranks(byCity, 'city') +
            '<p class="kpi-note" style="margin-top:12px">共 ' +
            nfmt(detail.length) +
            ' 条发布；每条归入一个城市。</p>',
        ),
      ),
      panel(
        '岗位需求明细',
        '技能标签与岗位证据 · ' + nfmt(detail.length) + ' 条招聘发布',
        jobTable(detail),
      ),
    )
  );
}
function currentDetail() {
  const q = locationState().q;
  return currentRows().filter(
    (r) =>
      (!q.get('skill') || r.skills.includes(q.get('skill'))) &&
      (!q.get('job') || r.title === q.get('job')),
  );
}
function displayRecord(id) {
  const r = db.records.find((x) => x.id === id);
  if (!r) return announce('未找到这条发布');
  const restricted = sess.role === '教师';
  const pairs = [
    ['招聘发布', r.id],
    ['企业', r.company],
    ['城市', r.city],
    ['人数', r.count ?? '未知'],
    ['原始发布日期', r.date || '未知'],
    ['岗位片段', r.description || '暂无描述'],
    ['技能', r.skills.join('、') || '待确认'],
  ];
  if (!restricted)
    pairs.push(
      ['来源渠道', r.channel + ' 来源'],
      ['取得时间', r.acquired],
      ['出处', r.citation],
      ['来源批次', r.batch],
    );
  show(
    r.title,
    '<dl>' +
      pairs.map(([k, v]) => '<dt>' + esc(k) + '</dt><dd>' + esc(v) + '</dd>').join('') +
      '</dl>' +
      (restricted ? notice('当前展示已获准的教学证据片段。') : '') +
      '<div class="actions">' +
      (sess.role === '数据分析员' ? btn('查看来源批次', 'open-batch', r.batch) : '') +
      (permitted[sess.role].includes('advice') ? btn('查看课程建议', 'related', id, 'primary') : '') +
      '</div>',
  );
}
Object.assign(commands, {
  trend: (v) => {
    ui.trend = v;
    render();
  },
  'analysis-tab': (v) => {
    ui.analysisTab = v;
    render();
  },
  skill: (v) => {
    ui.analysisTab = 'skill';
    closeDialog();
    navTo('analysis', { skill: v });
  },
  'all-skills': () => {
    ui.analysisTab = 'skill';
    navTo('analysis');
  },
  city: (v) => {
    sess.filter.region = v;
    save();
    navTo('analysis', { city: v });
  },
  job: (title) => {
    const rows = currentDetail()
      .filter((r) => r.title === title)
      .sort((a, b) => String(b.date).localeCompare(String(a.date)));
    show(
      title,
      stack(
        listrow('招聘发布与岗位证据', '当前范围共 ' + nfmt(rows.length) + ' 条，列出最近五条。'),
        rows
          .slice(0, 5)
          .map((r) =>
            listrow(
              r.company,
              (r.city || '未知') + ' · ' + (r.date || '日期未知') + ' · ' + (r.count ?? '未知') + ' 人',
              link('查看证据', 'record', r.id),
            ),
          )
          .join('') || empty('没有匹配记录'),
      ),
    );
  },
  record: displayRecord,
  related: (id) => {
    const r = db.records.find((x) => x.id === id);
    const rec =
      M.recommendations.find((x) => x.type === '课程内容' && r.skills.includes(x.skill)) ||
      M.recommendations.find((x) => r.skills.includes(x.skill));
    closeDialog();
    ui.advice = '全部';
    navTo('advice', { rec: rec?.id || '', pub: id });
  },
  'open-batch': (id) => {
    closeDialog();
    navTo('imports', { batch: id });
  },
  brief: () => {
    closeDialog();
    navTo('reports');
  },
  'export-scope': () => {
    const rows = currentDetail();
    const summary = M.rank(rows.map((r) => r.title));
    download(
      '岗位需求-' + sess.filter.period + '.csv',
      '\ufeff岗位名称,发布条数,已知需求人数\n' +
        summary
          .map(([title, n]) =>
            [
              title,
              n,
              rows.filter((r) => r.title === title).reduce((v, r) => v + (r.count || 0), 0),
            ].join(','),
          )
          .join('\n'),
      'text/csv;charset=utf-8',
    );
  },
});
pageViews.dashboard = overview;
pageViews.analysis = analysis;
