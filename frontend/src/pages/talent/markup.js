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

export { esc, nfmt, percent, icon, tag, btn, link, opt, sel, empty, notice, tabbar, panel, table, mini, listrow, stack, grid, head, kpis, ranks };
