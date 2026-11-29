const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const mobileAuth = require('../mobile-auth');

const verifier = crypto.randomBytes(32).toString('base64url');
const challenge = crypto.createHash('sha256').update(verifier).digest('base64url');

test('codigo de login exige desafio valido e so pode ser usado uma vez', () => {
  assert.equal(mobileAuth.validChallenge(challenge), true);
  assert.equal(mobileAuth.validChallenge('invalido'), false);
  assert.throws(() => mobileAuth.issueCode('user@example.com', 'invalido'));
  const code = mobileAuth.issueCode('user@example.com', challenge, 1000);
  assert.equal(mobileAuth.exchangeCode(code, 'outro-verificador', 1001), null);
  assert.equal(mobileAuth.exchangeCode(code, verifier, 1002), 'user@example.com');
  assert.equal(mobileAuth.exchangeCode(code, verifier, 1003), null);
});

test('codigo de login expira', () => {
  const code = mobileAuth.issueCode('user@example.com', challenge, 1000);
  assert.equal(mobileAuth.exchangeCode(code, verifier, 61_001), null);
});

const tempRoot = fs.realpathSync(os.tmpdir());
const testDataDir = fs.mkdtempSync(path.join(tempRoot, 'lasttro-mobile-auth-'));
process.env.DATA_DIR = testDataDir;
delete process.env.DATABASE_URL;
delete process.env.MYSQL_URL;
const { server } = require('../server');
let baseUrl;

before(async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  baseUrl = `http://127.0.0.1:${server.address().port}`;
});

after(async () => {
  await new Promise(resolve => server.close(resolve));
  if (path.dirname(fs.realpathSync(testDataDir)) === tempRoot) {
    fs.rmSync(testDataDir, { recursive: true, force: true });
  }
});

test('API troca codigo valido por sessao sem permitir repeticao', async () => {
  const code = mobileAuth.issueCode('admin@lasttro.local', challenge);
  const exchange = () => fetch(`${baseUrl}/api/auth/mobile/exchange`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ code, verifier })
  });
  const first = await exchange();
  assert.equal(first.status, 200);
  const { token, user } = await first.json();
  assert.equal(user.email, 'admin@lasttro.local');
  assert.equal(typeof token, 'string');
  assert.equal((await fetch(`${baseUrl}/api/dashboard`, { headers: { Authorization: `Bearer ${token}` } })).status, 200);
  const alertsResponse = await fetch(`${baseUrl}/api/mobile/alerts`, { headers: { Authorization: `Bearer ${token}` } });
  assert.equal(alertsResponse.status, 200);
  const { alerts } = await alertsResponse.json();
  assert.ok(alerts.length > 0);
  assert.ok(alerts.every(item => item.id && item.title && item.body));
  assert.equal((await fetch(`${baseUrl}/api/mobile/alerts`)).status, 401);
  assert.equal((await exchange()).status, 401);
});
