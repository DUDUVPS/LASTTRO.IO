const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const tempRoot = fs.realpathSync(os.tmpdir());
const testDataDir = fs.mkdtempSync(path.join(tempRoot, 'lasttro-push-api-'));
process.env.DATA_DIR = testDataDir;
delete process.env.DATABASE_URL;
delete process.env.MYSQL_URL;
const { server, createSession } = require('../server');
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

test('assinatura push pertence apenas a conta ativa e sai no logout', async () => {
  await fetch(`${baseUrl}/api/health`);
  const file = path.join(testDataDir, 'db.json');
  const db = JSON.parse(fs.readFileSync(file, 'utf8'));
  db.auth.users = [
    { email: 'admin@lasttro.local', passwordHash: 'test' },
    { email: 'outra@lasttro.local', passwordHash: 'test' }
  ];
  fs.writeFileSync(file, JSON.stringify(db));
  const subscription = { endpoint: 'https://push.example/test', keys: { p256dh: 'key', auth: 'key' } };
  const subscribe = token => fetch(`${baseUrl}/api/push/subscribe`, {
    method: 'POST', headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify(subscription)
  });
  const firstToken = createSession('admin@lasttro.local');
  const secondToken = createSession('outra@lasttro.local');
  assert.equal((await subscribe(firstToken)).status, 201);
  assert.equal((await subscribe(secondToken)).status, 201);
  let saved = JSON.parse(fs.readFileSync(file, 'utf8'));
  assert.equal(saved.auth.users[0].pushSubscriptions.length, 0);
  assert.equal(saved.auth.users[1].pushSubscriptions.length, 1);
  assert.equal((await fetch(`${baseUrl}/api/logout`, {
    method: 'POST', headers: { Authorization: `Bearer ${secondToken}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ pushEndpoint: subscription.endpoint })
  })).status, 204);
  saved = JSON.parse(fs.readFileSync(file, 'utf8'));
  assert.equal(saved.auth.users[1].pushSubscriptions.length, 0);
});

test('assinatura web antiga pode ser removida sem sair da conta', async () => {
  const file = path.join(testDataDir, 'db.json');
  const token = createSession('admin@lasttro.local');
  const endpoint = 'https://push.example/legacy';
  const subscribe = await fetch(`${baseUrl}/api/push/subscribe`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ endpoint, keys: { p256dh: 'key', auth: 'key' } })
  });
  assert.equal(subscribe.status, 201);
  const unsubscribe = await fetch(`${baseUrl}/api/push/unsubscribe`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ endpoint })
  });
  assert.equal(unsubscribe.status, 200);
  const saved = JSON.parse(fs.readFileSync(file, 'utf8'));
  assert.equal(saved.auth.users[0].pushSubscriptions.length, 0);
});
