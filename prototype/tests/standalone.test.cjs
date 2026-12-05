const { test } = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const { fileURLToPath } = require('node:url');
const { createRequire } = require('node:module');
const { JSDOM, VirtualConsole } = createRequire(path.resolve(__dirname, '../../frontend/package.json'))(
  'jsdom',
);

test('独立交付：直接读取本地 HTML、样式、图标及脚本即可显示登录和七个模块', async () => {
  const file = path.resolve(__dirname, '../index.html');
  const errors = [];
  const console = new VirtualConsole();
  console.on('jsdomError', (err) => errors.push(err.message));
  const dom = await JSDOM.fromFile(file, {
    resources: 'usable',
    runScripts: 'dangerously',
    virtualConsole: console,
  });
  try {
    const { window } = dom;
    await new Promise((resolve) => window.addEventListener('load', resolve, { once: true }));
    const doc = window.document;
    assert.equal(doc.querySelector('.login-form h2')?.textContent, '欢迎登录');
    for (const element of doc.querySelectorAll('script[src],link[href],img[src]')) {
      const asset = new URL(element.src || element.href);
      assert.equal(asset.protocol, 'file:');
      assert.ok(fs.existsSync(fileURLToPath(asset)), asset.href);
    }
    assert.deepEqual(Array.from(window.eval('Object.keys(pageViews).sort()')), [
      'admin',
      'advice',
      'analysis',
      'courses',
      'dashboard',
      'imports',
      'reports',
    ]);
    assert.equal(typeof window.Chart, 'function');
    assert.deepEqual(errors, []);
  } finally {
    dom.window.close();
  }
});
