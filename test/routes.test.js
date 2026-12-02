const test = require('node:test');
const assert = require('node:assert/strict');
const { server, createSession } = require('../server');

test('pagina publica fica na raiz e login fica em /app', async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  try {
    const base = `http://127.0.0.1:${server.address().port}`;
    const home = await fetch(base);
    const app = await fetch(`${base}/app`);
    const theme = await fetch(`${base}/theme.js`);
    const retirement = await fetch(`${base}/retire-pwa.js`);
    assert.equal(home.status, 200);
    assert.equal(home.headers.get('x-content-type-options'), 'nosniff');
    assert.equal(home.headers.get('x-frame-options'), 'DENY');
    assert.equal(home.headers.get('referrer-policy'), 'no-referrer');
    assert.match(home.headers.get('content-security-policy'), /script-src 'self' https:\/\/cdnjs\.cloudflare\.com/);
    const homeHtml = await home.text();
    assert.match(homeHtml, /Sua vida em ordem, do seu jeito/);
    assert.doesNotMatch(homeHtml, /Lasttro Systems|manifest\.webmanifest/);
    assert.equal(app.status, 200);
    const appHtml = await app.text();
    assert.match(appHtml, /id="loginScreen"/);
    assert.doesNotMatch(appHtml, /manifest\.webmanifest/);
    assert.doesNotMatch(appHtml, /data-finance-tab="sheet"|data-mobile-nav="sheet"/);
    assert.match(appHtml, /data-mobile-nav="calendar"/);
    assert.equal(theme.status, 200);
    assert.equal(retirement.status, 200);
    const token = createSession('admin@lasttro.local');
    assert.equal((await fetch(`${base}/api/dashboard?token=${token}`)).status, 401);
    assert.equal((await fetch(`${base}/api/dashboard`, { headers: { Cookie: `lasttroSession=${token}` } })).status, 200);
    assert.equal((await fetch(`${base}/api/dashboard`, { headers: { Authorization: `Bearer ${token}` } })).status, 200);
    const crossSite = await fetch(`${base}/api/logout`, {
      method: 'POST', headers: { Cookie: `lasttroSession=${token}`, Origin: 'https://example.com' }
    });
    assert.equal(crossSite.status, 403);
    const logout = await fetch(`${base}/api/logout`, {
      method: 'POST', headers: { Cookie: `lasttroSession=${token}`, Origin: base }
    });
    assert.equal(logout.status, 204);
    assert.match(logout.headers.get('set-cookie'), /HttpOnly; SameSite=Lax/);
    assert.equal((await fetch(`${base}/api/dashboard`, { headers: { Cookie: `lasttroSession=${token}` } })).status, 401);
    for (const legacyPath of ['/sw.js', '/manifest.webmanifest', '/offline.html']) {
      assert.equal((await fetch(`${base}${legacyPath}`)).status, 410);
    }
  } finally {
    await new Promise(resolve => server.close(resolve));
  }
});
