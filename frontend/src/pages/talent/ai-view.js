import M from './data.js';
import TalentAI from './ai.js';
import {
  aiState, announce, closeDialog, commands, db, onSurface, render, save, sess, show,
  surface,
} from './workspace.js';
import {
  btn, empty, esc, icon, link, listrow, mini, nfmt, opt, panel, tag,
} from './markup.js';


export function aiModelPanel() {
  const cards = aiState.models.map(model => {
    const active = model.id === aiState.active;
    return '<article aria-label="' + esc(model.name) + '" class="ai-model' + (active ? ' current' : '') + '">' +
      '<div class="spread"><span class="iconbox">' + icon('workflow') + '</span>' +
      tag(active ? '当前启用' : '备用', active ? 'green' : '') + '</div><div><h3>' + esc(model.name) +
      '</h3><code>' + esc(model.modelId) + '</code></div><p>输出详略 · ' +
      (model.detail === 'brief' ? '简要' : '详细') + '</p><div class="actions">' +
      btn('编辑配置', 'ai-edit', model.id) +
      (active ? '' : btn('设为当前模型', 'ai-activate', model.id, 'primary')) + '</div></article>';
  });
  return panel('AI 大模型配置', '为五种角色的下一次分析选择模型。已生成的结果保留当时的配置。',
    '<div class="ai-models">' + cards.join('') + '</div>', tag('离线模拟'));
}

function aiDialog(title, html) {
  show(title, html);
  const heading = surface.getElementById('dialog-title');
  heading.tabIndex = -1;
  heading.focus({ preventScroll: true });
}

function aiWorkbench() {
  if (!sess.signed) return;
  const [topic, label, range] = TalentAI.topics[sess.role];
  const model = aiState.models.find(m => m.id === aiState.active);
  const choices = TalentAI.options(aiState, db, sess.role);
  const history = aiState.results.filter(r => r.role === sess.role);
  const historyRows = history.map(r => listrow(r.topic + ' · ' + r.scope,
    new Date(r.time).toLocaleString('zh-CN') + ' · ' + r.model.name,
    link('查看结果', 'ai-result', r.id))).join('');
  aiDialog('AI 分析', '<div class="ai-sheet"><div class="ai-intro"><div class="tags">' +
    tag(sess.role, 'deep') + tag('离线模拟') + '</div><h3>' + esc(topic) +
    '</h3><p>' + esc(range) + '</p></div><form id="ai-run-form"><label for="ai-object">' + esc(label) +
    '</label><select id="ai-object" name="object" required>' +
    choices.map(([value, text]) => opt(value, text, choices[0][0])).join('') +
    '</select><div class="ai-submit"><span>当前模型 · <b>' + esc(model.name) +
    '</b></span><button class="btn primary" type="submit">' + icon('sparkles') +
    '发起分析</button></div><p class="form-error" role="alert"></p></form>' +
    '<section class="ai-history"><h3>我的分析记录</h3>' +
    (historyRows || empty('当前角色尚未发起分析。')) + '</section></div>');
}

function aiResult(id) {
  if (!sess.signed) return;
  const r = TalentAI.result(aiState, sess.role, id);
  aiDialog('分析结果', '<div class="ai-sheet"><div class="ai-intro"><div class="tags">' +
    tag(r.role, 'deep') + tag('离线模拟') + '</div><h3>' + esc(r.topic) + ' · ' + esc(r.scope) +
    '</h3><p>' + esc(r.range) + '</p></div><div class="mini-grid">' +
    r.metrics.map(([name, value, unit]) => mini(name, nfmt(value) + ' ' + unit)).join('') +
    '</div><section><h3>分析结论</h3><p>' + esc(r.summary) +
    '</p></section><section><h3>计算依据</h3><ul class="ai-evidence">' +
    r.evidence.map(text => '<li>' + esc(text) + '</li>').join('') +
    '</ul></section><div class="ai-result-meta">运行模型 · <b>' + esc(r.model.name) +
    '</b> <code>' + esc(r.model.modelId) + '</code><br>' +
    esc(new Date(r.time).toLocaleString('zh-CN')) + '</div><div class="actions">' +
    btn('返回 AI 分析', 'ai-open') + '</div></div>');
}

function aiEdit(id) {
  if (!sess.signed || sess.role !== '系统管理员') throw Error('仅系统管理员可修改模型配置');
  const model = aiState.models.find(m => m.id === id);
  if (!model) throw Error('请选择已配置的模型');
  aiDialog('编辑模型配置', '<form id="ai-model-form" class="ai-sheet" data-id="' + esc(id) + '">' +
    '<div class="formgrid"><label>模型名称<input name="name" required maxlength="40" value="' + esc(model.name) +
    '"></label><label>模型标识<input name="modelId" required maxlength="80" value="' + esc(model.modelId) +
    '"></label></div><label>输出详略<select name="detail">' +
    opt('brief', '简要 · 结论与一条依据', model.detail) +
    opt('detailed', '详细 · 结论与全部依据', model.detail) + '</select></label>' +
    '<p class="muted small">模型标识用于本地模拟。配置保存在本次演示会话中。</p>' +
    '<p class="form-error" role="alert"></p><div class="actions">' + btn('取消', 'close-dialog') +
    '<button type="submit" class="btn primary">保存配置</button></div></form>');
}

Object.assign(commands, {
  'ai-open': aiWorkbench,
  'ai-result': aiResult,
  'ai-edit': aiEdit,
  'ai-activate': id => {
    if (!sess.signed) return;
    TalentAI.activate(aiState, sess.role, id);
    M.log(db, sess.role, '切换 AI 模型');
    save();
    render();
    announce('已切换模型，下一次分析将使用新配置。');
  },
});

onSurface('submit', e => {
  const form = e.target;
  if (form.id !== 'ai-model-form' && form.id !== 'ai-run-form') return;
  e.preventDefault();
  if (!sess.signed) return;
  const fields = new FormData(form);
  try {
    if (form.id === 'ai-model-form') {
      TalentAI.configure(aiState, sess.role, form.dataset.id, Object.fromEntries(fields));
      M.log(db, sess.role, '保存 AI 模型配置');
      save();
      closeDialog();
      render();
      announce('模型配置已保存');
    } else {
      const item = TalentAI.run(aiState, db, sess.role, fields.get('object'));
      M.log(db, sess.role, '发起 AI 分析 · ' + item.topic);
      save();
      aiResult(item.id);
    }
  } catch (error) {
    form.querySelector('[role="alert"]').textContent = error.message;
  }
});
