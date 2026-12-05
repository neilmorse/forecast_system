'use strict';
const M = TalentData;
const app = document.querySelector('#app');
const dialog = document.querySelector('#dialog');
const routes = {
  dashboard: ['产业数据看板', 'layout-dashboard', '工作台'],
  analysis: ['岗位与技能分析', 'chart-column-increasing', '分析与建议'],
  advice: ['专业调整建议', 'chart-no-axes-combined', '分析与建议'],
  courses: ['课程与技能点', 'book-open', '专业建设'],
  imports: ['数据导入与分析', 'upload-cloud', '数据与成果'],
  reports: ['报告与成果', 'files', '数据与成果'],
  admin: ['系统管理', 'settings', '系统'],
};
const permitted = {
  专业负责人: ['dashboard', 'analysis', 'advice', 'courses', 'reports'],
  教师: ['dashboard', 'analysis', 'advice', 'courses', 'reports'],
  数据分析员: ['dashboard', 'analysis', 'imports', 'reports'],
  系统管理员: ['admin'],
  审计员: ['admin'],
};
const defaultRole = '专业负责人';
const dataKey = 'talent-demo.v1';
const pageViews = {},
  commands = {},
  changes = {};
const initialFilter = () => ({ period: '2026Q3', region: '', family: '' });
let db = M.createState();
let aiState = TalentAI.initial();
let sess = { signed: false, role: defaultRole, filter: initialFilter() };
let ui = newUI(),
  chartQueue = [],
  charts = [],
  toastTimer,
  focusAfterDialog = null;
function newUI() {
  return {
    advice: '全部',
    analysisTab: 'demand',
    trend: 'cumulative',
    adminTab: 'accounts',
    task: null,
    step: 2,
    preview: [],
    bases: {},
  };
}
function save() {
  try {
    sessionStorage.setItem(
      dataKey,
      JSON.stringify({
        sess,
        working: {
          task: ui.task,
          step: ui.step,
          bases: ui.bases,
          analysisTab: ui.analysisTab,
          trend: ui.trend,
        },
        batches: db.batches.filter((b) => !b.seed),
        courses: db.courses,
        drafts: db.drafts,
        logs: db.logs,
        seq: db.seq,
        ai: aiState,
      }),
    );
  } catch {
    announce('本次进度仅在当前页面有效，浏览器无法保存会话。');
  }
}
function restore() {
  try {
    const raw = sessionStorage.getItem(dataKey);
    if (!raw) return;
    const saved = JSON.parse(raw);
    if (!M.roles.includes(saved.sess?.role) || !Array.isArray(saved.batches))
      throw Error('无法还原会话');
    const byId = new Map(db.records.map((r) => [r.id, r]));
    for (const b of [...saved.batches].reverse())
      if (b.status === '已完成')
        for (const row of b.rows)
          if (['更新', '新增'].includes(row.action))
            byId.set(row.record.id, { ...row.record, batch: b.id });
    db.records = [...byId.values()];
    db.batches.unshift(...saved.batches);
    Object.assign(db, {
      courses: saved.courses,
      drafts: saved.drafts,
      logs: saved.logs,
      seq: saved.seq,
    });
    sess = saved.sess;
    if (saved.ai) aiState = saved.ai;
    if (saved.working) {
      Object.assign(ui, saved.working);
      if (ui.task && ui.step >= 3) ui.preview = M.preview(db, ui.task);
    }
  } catch {
    announce('无法还原旧演示进度，已重新载入合成样本。');
  }
}
const esc = (v) =>
  String(v ?? '').replace(
    /[&<>"']/g,
    (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c],
  );
const nfmt = (v) => Number(v).toLocaleString('zh-CN');
const percent = (n, d) => (d ? ((100 * n) / d).toFixed(1) + '%' : '—');
const icon = (n) => '<i class="ico" data-i="' + esc(n) + '" aria-hidden="true"></i>';
const tag = (text, tone = '') => '<span class="tag ' + tone + '">' + esc(text) + '</span>';
const btn = (label, act, value = '', style = '', name = '') =>
  '<button type="button" class="btn ' +
  style +
  '" data-act="' +
  esc(act) +
  '" data-val="' +
  esc(value) +
  '">' +
  (name ? icon(name) : '') +
  esc(label) +
  '</button>';
const link = (label, act, val = '', ico = '') =>
  '<button type="button" class="linkbtn" data-act="' +
  esc(act) +
  '" data-val="' +
  esc(val) +
  '">' +
  esc(label) +
  (ico ? icon(ico) : '') +
  '</button>';
const opt = (v, text, chosen) =>
  '<option value="' + esc(v) + '"' + (v === chosen ? ' selected' : '') + '>' + esc(text) + '</option>';
const sel = (label, key, options, value) =>
  '<label>' +
  esc(label) +
  ' <select data-change="' +
  key +
  '">' +
  options.map((x) => (Array.isArray(x) ? opt(x[0], x[1], value) : opt(x, x, value))).join('') +
  '</select></label>';
const empty = (text) => '<p class="empty">' + esc(text) + '</p>';
const notice = (text, tone = '') => '<p class="notice ' + tone + '" role="status">' + esc(text) + '</p>';
const tabbar = (items, current, act) =>
  '<div class="tabs">' +
  items
    .map(
      ([id, label]) =>
        '<button type="button" class="tab ' +
        (current === id ? 'active' : '') +
        '" aria-pressed="' +
        (current === id) +
        '" data-act="' +
        act +
        '" data-val="' +
        esc(id) +
        '">' +
        esc(label) +
        '</button>',
    )
    .join('') +
  '</div>';
const panel = (title, sub, body, actions = '') =>
  '<section class="panel"><header class="panel-h"><div><h2>' +
  esc(title) +
  '</h2>' +
  (sub ? '<p>' + esc(sub) + '</p>' : '') +
  '</div>' +
  (actions ? '<div class="actions">' + actions + '</div>' : '') +
  '</header><div class="pad">' +
  body +
  '</div></section>';
const table = (headers, rows) =>
  '<div class="tablewrap" tabindex="0" role="region" aria-label="' +
  esc(headers.join('、')) +
  '"><table><thead><tr>' +
  headers.map((h) => '<th scope="col">' + esc(h) + '</th>').join('') +
  '</tr></thead><tbody>' +
  rows.map((r) => '<tr>' + r.map((cell) => '<td>' + cell + '</td>').join('') + '</tr>').join('') +
  '</tbody></table></div>';
const mini = (label, val) =>
  '<div class="mini"><span>' + esc(label) + '</span><b>' + esc(val) + '</b></div>';
const listrow = (title, desc, action = '') =>
  '<div class="listrow"><div class="spread"><h3>' +
  esc(title) +
  '</h3>' +
  action +
  '</div><p>' +
  esc(desc) +
  '</p></div>';
const stack = (...parts) => '<div class="stack">' + parts.join('') + '</div>';
const grid = (kind, ...parts) => '<div class="grid ' + kind + '">' + parts.join('') + '</div>';
function head(kicker, title, description, actions = '', badge = '') {
  return (
    '<header class="page-head"><div><div class="kicker">' +
    tag(kicker, 'deep') +
    (badge || '') +
    '</div><h1>' +
    esc(title) +
    '</h1><p>' +
    esc(description) +
    '</p></div><div class="actions">' +
    actions +
    '</div></header>'
  );
}
function kpis(items) {
  return (
    '<section class="grid kpis" style="--n:' +
    items.length +
    '">' +
    items
      .map(
        ([label, value, unit, note, ico, tone, art]) =>
          '<article class="kpi"><div class="spread"><span class="kpi-label">' +
          esc(label) +
          '</span><span class="iconbox ' +
          (tone || '') +
          '">' +
          icon(ico) +
          '</span></div><div class="kpi-value"><strong>' +
          esc(value) +
          '</strong><small>' +
          esc(unit) +
          '</small></div><div class="kpi-note">' +
          note +
          '</div>' +
          (art ? '<div class="kpi-art">' + art + '</div>' : '') +
          '</article>',
      )
      .join('') +
    '</section>'
  );
}
function ranks(items, action, color = '#247aad', limit = 8) {
  if (!items.length) return empty('所选范围暂无记录');
  const max = Math.max(...items.map((x) => x[1]), 1);
  return (
    '<div class="ranklist">' +
    items
      .slice(0, limit)
      .map(
        ([name, val], i) =>
          '<div class="rankline"><div class="spread">' +
          (action
            ? '<button class="rank-title" data-act="' + action + '" data-val="' + esc(name) + '">'
            : '<span class="rank-title">') +
          '<small>' +
          String(i + 1).padStart(2, '0') +
          '</small>' +
          esc(name) +
          (action ? '</button>' : '</span>') +
          '<b class="number">' +
          nfmt(val) +
          '</b></div><div class="track"><i style="width:' +
          (100 * val) / max +
          '%;--bar:' +
          color +
          '"></i></div></div>',
      )
      .join('') +
    '</div>'
  );
}
function locationState() {
  const hash = location.hash.slice(1);
  const [page, raw] = hash.split('?');
  return { page: page || 'login', q: new URLSearchParams(raw || '') };
}
function navTo(page, params = {}) {
  const q = new URLSearchParams(Object.entries(params).filter(([, v]) => v !== '' && v != null));
  const hash = page + (q.size ? '?' + q : '');
  if (location.hash.slice(1) === hash) render(true);
  else location.hash = hash;
}
function announce(msg) {
  const a = document.querySelector('#announcer');
  a.textContent = msg;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (a.textContent = ''), 3400);
}
function show(title, body) {
  if (!dialog.open) focusAfterDialog = document.activeElement;
  document.querySelector('#dialog-content').innerHTML =
    '<div class="dialog-h"><h2 id="dialog-title">' +
    esc(title) +
    '</h2><button class="iconbtn" data-act="close-dialog" aria-label="关闭">' +
    icon('x') +
    '</button></div><div class="dialog-body">' +
    body +
    '</div>';
  dialog.setAttribute('aria-labelledby', 'dialog-title');
  if (!dialog.open) dialog.showModal();
  dialog.scrollTop = 0;
}
function closeDialog() {
  if (dialog.open) dialog.close();
}
dialog.addEventListener('close', () => {
  if (focusAfterDialog?.isConnected) focusAfterDialog.focus();
  focusAfterDialog = null;
});
function goRole(role) {
  if (!M.roles.includes(role)) return;
  sess.role = role;
  ui.adminTab = role === '审计员' ? 'logs' : 'accounts';
  closeDialog();
  M.log(db, role, '切换演示角色');
  save();
  const { page } = locationState();
  if (!permitted[role].includes(page)) navTo(permitted[role][0]);
  else render();
}
function locked(page) {
  const role = page === 'imports' ? '数据分析员' : page === 'admin' ? '系统管理员' : defaultRole;
  return (
    head('角色权限', routes[page][0], '当前演示身份为' + sess.role + '。') +
    panel(
      '切换角色查看此模块',
      '五种身份使用各自的操作范围。',
      btn('切换为' + role, 'role', role, 'primary', 'users'),
    )
  );
}
function brand() {
  return '<div class="brand"><img src="assets/brand.webp" alt=""><div><strong>产业人才智库</strong><small>DATA · TALENT · FORECAST</small></div></div>';
}
function loginView() {
  const stats = M.metrics(M.filtered(db, { period: '2026Q3' }));
  return (
    '<main id="main" tabindex="-1" class="login"><section class="login-art">' +
    brand() +
    '<div class="login-intro"><span class="login-school"><i class="dot"></i> 南京工业职业技术大学 · 计算机与软件学院</span><h1>产业数据库与<br>人才需求预测系统</h1><p>聚焦长三角软件与信息技术产业，通过岗位需求、技能趋势与课程证据，为专业建设和人才培养提供决策依据。</p><div class="login-stats">' +
    [
      ['岗位需求', nfmt(stats.total), '招聘发布'],
      ['技能标签', stats.skills.length, '已确认标签'],
      ['覆盖企业', stats.companies, '长三角六城'],
    ]
      .map(
        ([l, v, u]) =>
          '<div><span>' + l + '</span><strong>' + v + '</strong><small>' + u + '</small></div>',
      )
      .join('') +
    '</div></div><footer>© 2026 产业人才智库</footer></section><section class="login-right"><form id="login-form" class="login-form"><h2>欢迎登录</h2><p>产业数据库与人才需求预测系统 · 校内演示工作台</p><label for="account">账号</label><div class="inputwrap">' +
    icon('user-round') +
    '<input id="account" value="demo" autocomplete="off" required></div><label for="pass">密码</label><div class="inputwrap">' +
    icon('lock-keyhole') +
    '<input id="pass" type="password" value="demo" autocomplete="off" required><button type="button" data-act="eye" aria-label="显示密码">' +
    icon('eye') +
    '</button></div><div class="spread login-help"><span>' +
    tag('合成数据演示') +
    '</span>' +
    link('演示账号说明', 'login-help') +
    '</div><p id="login-error" class="form-error" role="alert"></p><button class="btn primary" type="submit">登 录 ' +
    icon('arrow-right') +
    '</button><div class="login-note">南京工业职业技术大学 · 计算机与软件学院<br>人工智能学院 · 产业人才智库项目组</div></form></section></main>'
  );
}
function shell(page, content) {
  const groups = [...new Set(Object.values(routes).map((v) => v[2]))];
  return (
    '<div class="shell"><button class="backdrop" data-act="menu-close" aria-label="关闭导航"></button><aside class="sidebar" aria-label="主导航"><div class="side-brand">' +
    brand() +
    '<button class="sidebar-close" data-act="menu-close" aria-label="关闭导航">' +
    icon('x') +
    '</button></div><div class="school-card">' +
    icon('school') +
    '<div>南京工业职业技术大学<small>计算机与软件学院 · 人工智能学院</small></div></div><nav>' +
    groups
      .map(
        (g) =>
          '<section class="navgroup"><h2>' +
          g +
          '</h2>' +
          Object.entries(routes)
            .filter(([, r]) => r[2] === g)
            .map(
              ([id, r]) =>
                '<a class="navlink" href="#' +
                id +
                '" ' +
                (id === page ? 'aria-current="page"' : '') +
                '>' +
                icon(r[1]) +
                r[0] +
                '</a>',
            )
            .join('') +
          '</section>',
      )
      .join('') +
    '</nav><div class="service"><div class="spread"><span>数据服务状态</span><b><i class="dot"></i> 正常</b></div><small>合成数据 · 当前会话演示</small></div></aside><div class="workspace"><header class="topbar"><div class="inline"><button class="iconbtn mobile-menu" data-act="menu" aria-label="打开导航" aria-expanded="false">' +
    icon('menu') +
    '</button><div><div class="crumb">长三角产业数据库　›　<b>' +
    routes[page][0] +
    '</b></div><div class="topstatus"><i class="dot"></i> 演示数据已就绪 <span>｜</span> 2026 年第三季度 ' +
    tag('教学样本') +
    '</div></div></div><div class="actions">' +
    btn('AI 分析', 'ai-open', '', 'ai-entry', 'sparkles') +
    '<button class="btn utility-search" data-act="search">' +
    icon('search') +
    ' 搜索页面 / 岗位</button><select class="role" aria-label="切换演示角色" data-change="role">' +
    M.roles.map((r) => opt(r, r, sess.role)).join('') +
    '</select><button class="iconbtn" data-act="session" aria-label="会话与重新开始">' +
    icon('settings') +
    '</button><span class="avatar">' +
    sess.role[0] +
    '</span></div></header><main id="main" tabindex="-1" class="content">' +
    content +
    '<footer class="foot"><span>产业数据库与人才需求预测系统 · 南京工业职业技术大学</span><span>合成数据，仅供教学演示</span></footer></main></div></div>'
  );
}
function render(newPage = false) {
  for (const ch of charts) ch.destroy();
  charts = [];
  chartQueue = [];
  const { page, q } = locationState();
  const route = routes[page] ? page : 'dashboard';
  if (route === 'analysis' && M.cities.includes(q.get('city'))) sess.filter.region = q.get('city');
  const active = sess.signed && page !== 'login';
  document.title = (active ? routes[route][0] : '登录') + '｜产业人才智库';
  app.innerHTML = active
    ? shell(route, permitted[sess.role].includes(route) ? pageViews[route](q) : locked(route))
    : loginView();
  for (const [id, config] of chartQueue) {
    const canvas = document.getElementById(id);
    if (canvas) charts.push(new Chart(canvas, config));
  }
  if (newPage) {
    window.scrollTo(0, 0);
    document.querySelector('main')?.focus({ preventScroll: true });
  }
}
function makeChart(config, label) {
  const id = 'plot-' + chartQueue.length;
  chartQueue.push([id, config]);
  return '<canvas id="' + id + '" role="img" aria-label="' + esc(label) + '"></canvas>';
}
function download(name, text, type = 'text/plain;charset=utf-8') {
  const url = URL.createObjectURL(new Blob([text], { type }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
  announce('已生成 ' + name);
}
Object.assign(commands, {
  'close-dialog': closeDialog,
  role: goRole,
  eye: () => {
    const p = document.querySelector('#pass');
    p.type = p.type === 'password' ? 'text' : 'password';
    const b = document.querySelector('[data-act="eye"]');
    b.innerHTML = icon(p.type === 'password' ? 'eye' : 'eye-off');
    b.setAttribute('aria-label', p.type === 'password' ? '显示密码' : '隐藏密码');
  },
  'login-help': () =>
    show(
      '演示账号',
      listrow(
        '账号与密码均为 demo',
        '表单已预填。登录后可在顶栏切换身份，所有操作仅作用于本次教学会话。',
      ),
    ),
  menu: () => {
    document.querySelector('.shell').classList.add('menu-open');
    document.querySelector('.mobile-menu').setAttribute('aria-expanded', 'true');
    document.querySelector('.sidebar-close').focus();
  },
  'menu-close': () => {
    document.querySelector('.shell').classList.remove('menu-open');
    document.querySelector('.mobile-menu').setAttribute('aria-expanded', 'false');
    document.querySelector('.mobile-menu').focus();
  },
  session: () =>
    show(
      '演示会话',
      stack(
        listrow(
          '当前身份 · ' + sess.role,
          '刷新可继续本次演示。重新开始会恢复样例、批次和课程的初始状态。',
        ),
        '<div class="actions">' +
          btn('退出登录', 'logout') +
          btn('重新开始演示', 'reset-session', '', 'primary', 'rotate-ccw') +
          '</div>',
      ),
    ),
  logout: () => {
    closeDialog();
    sess.signed = false;
    save();
    navTo('login');
  },
  'reset-session': () => {
    closeDialog();
    db = M.createState();
    aiState = TalentAI.initial();
    sess = { signed: false, role: defaultRole, filter: initialFilter() };
    ui = newUI();
    save();
    navTo('login');
  },
  search: () =>
    show(
      '搜索页面与岗位',
      '<label for="global-search">关键词</label><input id="global-search" style="display:block;width:100%" placeholder="输入页面或岗位名称"><div id="global-results">' +
        searchResults('') +
        '</div>',
    ),
  route: (id) => {
    closeDialog();
    navTo(id);
  },
  finding: (title) => {
    closeDialog();
    navTo('analysis', { job: title });
  },
});
function searchResults(term) {
  const pages = permitted[sess.role].filter((k) => routes[k][0].includes(term));
  const jobs = permitted[sess.role].includes('analysis')
    ? M.jobs.filter((j) => term && j[0].includes(term))
    : [];
  return (
    pages
      .map((k) => listrow(routes[k][0], routes[k][2], link('进入', 'route', k)))
      .concat(jobs.map((j) => listrow(j[0], '岗位明细', link('查看', 'finding', j[0]))))
      .join('') || empty('没有匹配的页面或岗位')
  );
}
document.addEventListener('submit', (e) => {
  if (e.target.id !== 'login-form') return;
  e.preventDefault();
  if (
    document.querySelector('#account').value !== 'demo' ||
    document.querySelector('#pass').value !== 'demo'
  ) {
    document.querySelector('#login-error').textContent = '演示账号与密码均为 demo。';
    return;
  }
  sess.signed = true;
  sess.role = defaultRole;
  M.log(db, sess.role, '登录演示工作台');
  save();
  navTo('dashboard');
});
document.addEventListener('click', (e) => {
  const nav = e.target.closest('.navlink');
  if (nav && document.querySelector('.menu-open')) commands['menu-close']();
  const el = e.target.closest('[data-act]');
  if (!el) return;
  try {
    commands[el.dataset.act]?.(el.dataset.val || '', el);
  } catch (err) {
    announce(err.message);
  }
});
changes.role = goRole;
document.addEventListener('change', (e) => {
  const el = e.target;
  if (el.dataset.change) changes[el.dataset.change]?.(el.value, el);
});
document.addEventListener('input', (e) => {
  if (e.target.id === 'global-search')
    document.querySelector('#global-results').innerHTML = searchResults(e.target.value.trim());
});
window.addEventListener('pagehide', save);
window.addEventListener('hashchange', () => {
  closeDialog();
  render(true);
});
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape' && document.querySelector('.menu-open')) commands['menu-close']();
});
document.addEventListener('DOMContentLoaded', () => {
  restore();
  if (sess.signed && !location.hash) navTo(permitted[sess.role][0]);
  else render();
});
