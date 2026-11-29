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
    assert.equal(home.status, 200);
    assert.match(await home.text(), /Lasttro Systems/);
    assert.equal(app.status, 200);
    assert.match(await app.text(), /id="loginScreen"/);
    assert.equal(theme.status, 200);
  } finally {
    await new Promise(resolve => server.close(resolve));
  }
});
