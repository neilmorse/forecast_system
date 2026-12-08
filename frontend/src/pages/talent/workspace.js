import M from './data.js';
import TalentAI from './ai.js';
import Chart from './assets/chart.js';
import brandImage from './assets/brand.webp';
import {
  btn, empty, esc, head, icon, link, listrow, nfmt, opt, panel, stack, tag,
} from './markup.js';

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
// Mock data belongs only to the prototype route and this browser tab.
const dataKey = 'forcast.prototype.talent.v1';
const pageViews = {},
  commands = {},
  changes = {};
const initialFilter = () => ({ period: '2026Q3', region: '', family: '' });
let db, aiState, sess, ui;
let surface, app, dialog, navigate, openOfficial;
const handlers = [];
function onSurface(event, handler) {
  handlers.push([event, handler]);
}
let chartQueue = [];
let charts = [];
let toastTimer;
let focusAfterDialog = null;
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
function locationState() {
  const hash = location.hash.slice(1);
  const [page, raw] = hash.split('?');
  return { page: page || 'login', q: new URLSearchParams(raw || '') };
}
function navTo(page, params = {}) {
  const q = new URLSearchParams(Object.entries(params).filter(([, v]) => v !== '' && v != null));
  const hash = page + (q.size ? '?' + q : '');
  if (location.hash.slice(1) === hash) {
    render(true);
    return Promise.resolve();
  }
  return navigate(hash);
}
function announce(msg) {
  const a = surface.querySelector('#announcer');
  a.textContent = msg;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (a.textContent = ''), 3400);
}
function show(title, body) {
  if (!dialog.open) focusAfterDialog = surface.activeElement;
  surface.querySelector('#dialog-content').innerHTML =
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
function restoreDialogFocus() {
  if (focusAfterDialog?.isConnected) focusAfterDialog.focus();
  focusAfterDialog = null;
}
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
  return '<div class="brand"><img src="' + brandImage + '" alt=""><div><strong>产业人才智库</strong><small>DATA · TALENT · FORECAST</small></div></div>';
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
    link('演示账号说明', 'login-help') + link('正式账号登录', 'official') +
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
  const route = Object.hasOwn(routes, page) ? page : 'dashboard';
  if (route === 'analysis' && M.cities.includes(q.get('city'))) sess.filter.region = q.get('city');
  const active = sess.signed && page !== 'login';
  document.title = (active ? routes[route][0] : '登录') + '｜产业人才智库';
  app.innerHTML = active
    ? shell(route, permitted[sess.role].includes(route) ? pageViews[route](q) : locked(route))
    : loginView();
  for (const [id, config] of chartQueue) {
    const canvas = surface.getElementById(id);
    if (canvas) charts.push(new Chart(canvas, config));
  }
  if (newPage) {
    window.scrollTo(0, 0);
    surface.querySelector('main')?.focus({ preventScroll: true });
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
  official: () => openOfficial(),
  'close-dialog': closeDialog,
  role: goRole,
  eye: () => {
    const p = surface.querySelector('#pass');
    p.type = p.type === 'password' ? 'text' : 'password';
    const b = surface.querySelector('[data-act="eye"]');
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
    surface.querySelector('.shell').classList.add('menu-open');
    surface.querySelector('.mobile-menu').setAttribute('aria-expanded', 'true');
    surface.querySelector('.sidebar-close').focus();
  },
  'menu-close': () => {
    surface.querySelector('.shell').classList.remove('menu-open');
    surface.querySelector('.mobile-menu').setAttribute('aria-expanded', 'false');
    surface.querySelector('.mobile-menu').focus();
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
onSurface('submit', (e) => {
  if (e.target.id !== 'login-form') return;
  e.preventDefault();
  if (
    surface.querySelector('#account').value !== 'demo' ||
    surface.querySelector('#pass').value !== 'demo'
  ) {
    surface.querySelector('#login-error').textContent = '演示账号与密码均为 demo。';
    return;
  }
  sess.signed = true;
  sess.role = defaultRole;
  M.log(db, sess.role, '登录演示工作台');
  save();
  navTo('dashboard');
});
onSurface('click', (e) => {
  const nav = e.target.closest('.navlink');
  if (nav && !e.ctrlKey && !e.metaKey && !e.shiftKey && !e.altKey && e.button === 0) {
    e.preventDefault();
    if (surface.querySelector('.menu-open')) commands['menu-close']();
    navTo(nav.hash.slice(1));
    return;
  }
  const el = e.target.closest('[data-act]');
  if (!el) return;
  try {
    commands[el.dataset.act]?.(el.dataset.val || '', el);
  } catch (err) {
    announce(err.message);
  }
});
changes.role = goRole;
onSurface('change', (e) => {
  const el = e.target;
  if (el.dataset.change) changes[el.dataset.change]?.(el.value, el);
});
onSurface('input', (e) => {
  if (e.target.id === 'global-search')
    surface.querySelector('#global-results').innerHTML = searchResults(e.target.value.trim());
});
onSurface('keydown', (e) => {
  if (e.key === 'Escape' && surface.querySelector('.menu-open')) commands['menu-close']();
});
export function mountWorkspace(root, go, official) {
  surface = root;
  app = root.querySelector('#talent-page');
  dialog = root.querySelector('dialog');
  navigate = go;
  openOfficial = official;
  db = M.createState();
  aiState = TalentAI.initial();
  sess = { signed: false, role: defaultRole, filter: initialFilter() };
  ui = newUI();
  const previousTitle = document.title;
  const controller = new AbortController();
  const options = { signal: controller.signal };
  for (const [event, handler] of handlers) root.addEventListener(event, handler, options);
  dialog.addEventListener('close', restoreDialogFocus, options);
  window.addEventListener('pagehide', save, options);
  restore();
  if (sess.signed && !location.hash) navTo(permitted[sess.role][0]);
  else render();

  return () => {
    save();
    controller.abort();
    clearTimeout(toastTimer);
    for (const chart of charts) chart.destroy();
    charts = [];
    focusAfterDialog = null;
    document.title = previousTitle;
    surface = app = dialog = navigate = openOfficial = null;
    db = aiState = sess = ui = null;
  };
}

export { aiState, announce, changes, closeDialog, commands, db, download, locationState, makeChart, navTo, onSurface, pageViews, permitted, render, routes, save, sess, show, surface, ui };
