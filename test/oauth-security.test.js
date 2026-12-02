const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const tempRoot = fs.realpathSync(os.tmpdir());
const dataDir = fs.mkdtempSync(path.join(tempRoot, 'lasttro-oauth-'));
process.env.DATA_DIR = dataDir;
process.env.GOOGLE_CLIENT_ID = 'test-client';
process.env.GOOGLE_CLIENT_SECRET = 'test-secret';
delete process.env.DATABASE_URL;
delete process.env.MYSQL_URL;
const { server } = require('../server');
const originalFetch = global.fetch;
let base;

before(async () => {
  global.fetch = (input, options) => {
    const url = String(input);
    if (url === 'https://oauth2.googleapis.com/token') {
      return Promise.resolve(new Response(JSON.stringify({ access_token: 'test-access-token' }), { status: 200 }));
    }
    if (url === 'https://www.googleapis.com/oauth2/v3/userinfo') {
      return Promise.resolve(new Response(JSON.stringify({ email: 'user@example.test', email_verified: true, sub: 'google-user' }), { status: 200 }));
    }
    return originalFetch(input, options);
  };
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
});

after(async () => {
  global.fetch = originalFetch;
  await new Promise(resolve => server.close(resolve));
  if (path.dirname(fs.realpathSync(dataDir)) === tempRoot) fs.rmSync(dataDir, { recursive: true, force: true });
});

test('OAuth web exige cookie de estado e redireciona com sessao HttpOnly', async () => {
  const start = await fetch(`${base}/api/auth/google`, { redirect: 'manual' });
  assert.equal(start.status, 302);
  const oauthCookie = start.headers.get('set-cookie').split(';')[0];
  assert.match(oauthCookie, /^lasttroOauth=/);
  const state = new URL(start.headers.get('location')).searchParams.get('state');
  const callback = `${base}/api/auth/google/callback?code=valid-code&state=${encodeURIComponent(state)}`;
  assert.equal((await fetch(callback)).status, 400);

  const result = await fetch(callback, { headers: { Cookie: oauthCookie }, redirect: 'manual' });
  assert.equal(result.status, 302);
  assert.equal(result.headers.get('location'), '/app');
  assert.equal(await result.text(), '');
  const sessionCookie = result.headers.get('set-cookie').split(';')[0];
  assert.match(result.headers.get('set-cookie'), /HttpOnly; SameSite=Lax/);
  assert.equal((await fetch(`${base}/api/dashboard`, { headers: { Cookie: sessionCookie } })).status, 200);
});

test('OAuth Android conserva o retorno por codigo sem cookie de navegador', async () => {
  const challenge = 'a'.repeat(43);
  const start = await fetch(`${base}/api/auth/google?mobile=1&challenge=${challenge}`, { redirect: 'manual' });
  assert.equal(start.status, 302);
  assert.equal(start.headers.get('set-cookie'), null);
  const state = new URL(start.headers.get('location')).searchParams.get('state');
  const result = await fetch(`${base}/api/auth/google/callback?code=mobile-code&state=${encodeURIComponent(state)}`, { redirect: 'manual' });
  assert.equal(result.status, 302);
  assert.match(result.headers.get('location'), /^lasttro:\/\/auth\?code=/);
});
