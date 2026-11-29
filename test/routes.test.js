const test = require('node:test');
const assert = require('node:assert/strict');
const { server } = require('../server');

test('pagina publica fica na raiz e login fica em /app', async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  try {
    const base = `http://127.0.0.1:${server.address().port}`;
    const home = await fetch(base);
    const app = await fetch(`${base}/app`);
    const theme = await fetch(`${base}/theme.js`);
    const retirement = await fetch(`${base}/retire-pwa.js`);
    assert.equal(home.status, 200);
    const homeHtml = await home.text();
    assert.match(homeHtml, /Sua vida em ordem, do seu jeito/);
    assert.doesNotMatch(homeHtml, /Lasttro Systems|manifest\.webmanifest/);
    assert.equal(app.status, 200);
    const appHtml = await app.text();
    assert.match(appHtml, /id="loginScreen"/);
    assert.doesNotMatch(appHtml, /manifest\.webmanifest/);
    assert.equal(theme.status, 200);
    assert.equal(retirement.status, 200);
    for (const legacyPath of ['/sw.js', '/manifest.webmanifest', '/offline.html']) {
      assert.equal((await fetch(`${base}${legacyPath}`)).status, 410);
    }
  } finally {
    await new Promise(resolve => server.close(resolve));
  }
});
