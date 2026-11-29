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
let file;

before(async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  baseUrl = `http://127.0.0.1:${server.address().port}`;
  await fetch(`${baseUrl}/api/health`);
  file = path.join(testDataDir, 'db.json');
  const db = JSON.parse(fs.readFileSync(file, 'utf8'));
  db.auth.users = [
    { email: 'admin@lasttro.local', passwordHash: 'test' },
    { email: 'outra@lasttro.local', passwordHash: 'test' }
  ];
  fs.writeFileSync(file, JSON.stringify(db));
});

after(async () => {
  await new Promise(resolve => server.close(resolve));
  if (path.dirname(fs.realpathSync(testDataDir)) === tempRoot) {
    fs.rmSync(testDataDir, { recursive: true, force: true });
  }
});

const post = (route, token, body) => fetch(`${baseUrl}${route}`, {
  method: 'POST',
  headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
  body: JSON.stringify(body)
});

test('aparelho FCM pertence somente a conta ativa', async () => {
  const fid = 'lasttro-device-123456789';
  const firstToken = createSession('admin@lasttro.local');
  const secondToken = createSession('outra@lasttro.local');
  assert.equal((await post('/api/mobile/push/register', firstToken, { fid })).status, 201);
  assert.equal((await post('/api/mobile/push/register', secondToken, { fid })).status, 201);
  const saved = JSON.parse(fs.readFileSync(file, 'utf8'));
  assert.equal(saved.auth.users[0].fcmDevices.length, 0);
  assert.deepEqual(saved.auth.users[1].fcmDevices.map(device => device.fid), [fid]);
  assert.equal((await post('/api/mobile/push/register', secondToken, { fid: 'bad' })).status, 400);
  assert.equal((await post('/api/mobile/push/register', '', { fid })).status, 401);
  assert.equal((await fetch(`${baseUrl}/api/push/public-key`, { headers: { Authorization: `Bearer ${secondToken}` } })).status, 404);
});

test('logout remove o aparelho e a sessao', async () => {
  const fid = 'lasttro-device-123456789';
  const token = createSession('outra@lasttro.local');
  assert.equal((await post('/api/logout', token, { fid })).status, 204);
  const saved = JSON.parse(fs.readFileSync(file, 'utf8'));
  assert.equal(saved.auth.users[1].fcmDevices.length, 0);
  assert.equal((await post('/api/mobile/push/register', token, { fid })).status, 401);
});
