const http = require('http');
const fs = require('fs/promises');
const path = require('path');
const crypto = require('crypto');
const querystring = require('querystring');
const { execSync } = require('child_process');
const packageInfo = require('./package.json');
const mobileAuth = require('./mobile-auth');
const { selectScheduledAlert, trimPushHistory } = require('./push-schedule');
const { createMessaging, sendToDevices } = require('./mobile-push');
const { parseMoneyCents, centsToMoney, accountDeltaCents, recalculateAccountBalances, validateTransactionAccounts, applyTransactionAccountEffect, invoiceMonthForPurchase, cardInvoices, cardCommitmentCents } = require('./finance-core');

const PORT = Number(process.env.PORT || 3000);
const HOST = process.env.HOST || '0.0.0.0';
const ROOT = __dirname;
const PUBLIC_DIR = path.join(ROOT, 'public');
const DATA_DIR = process.env.DATA_DIR || path.join(ROOT, 'data');
const DB_FILE = path.join(DATA_DIR, 'db.json');
const DATABASE_URL = process.env.DATABASE_URL || process.env.MYSQL_URL || '';
const GOOGLE_CLIENT_ID = process.env.GOOGLE_CLIENT_ID || '';
const GOOGLE_CLIENT_SECRET = process.env.GOOGLE_CLIENT_SECRET || '';
const messaging = createMessaging();
const APP_COMMIT = (process.env.RAILWAY_GIT_COMMIT_SHA || process.env.RENDER_GIT_COMMIT || getGitCommit()).slice(0, 7) || 'local';
const APP_VERSION = { version: packageInfo.version || '1.0.0', commit: APP_COMMIT };

const initialData = {
  transacoes: [
    { id: 't1', nome: 'Freela site', cat: 'Freela', tipo: 'entrada', val: 169, data: '2026-05-11', icon: 'fa-laptop-code' },
    { id: 't2', nome: 'Salario', cat: 'Salario', tipo: 'entrada', val: 700, data: '2026-05-01', icon: 'fa-building' },
    { id: 't3', nome: 'Renda extra', cat: 'Renda extra', tipo: 'entrada', val: 200, data: '2026-05-01', icon: 'fa-coins' },
    { id: 't4', nome: 'Investimento mensal', cat: 'Investimentos', tipo: 'investimento', val: 1000, data: '2026-05-01', icon: 'fa-chart-line' },
    { id: 't5', nome: 'Uber', cat: 'Transporte', tipo: 'saida', val: -150, data: '2026-05-08', icon: 'fa-car' },
    { id: 't6', nome: 'iFood', cat: 'Alimentacao', tipo: 'saida', val: -53, data: '2026-05-07', icon: 'fa-utensils' },
    { id: 't7', nome: 'Farmacia', cat: 'Saude', tipo: 'saida', val: -245, data: '2026-05-05', icon: 'fa-kit-medical' },
    { id: 't8', nome: 'Gasolina', cat: 'Transporte', tipo: 'saida', val: -150, data: '2026-05-03', icon: 'fa-gas-pump' },
    { id: 't9', nome: 'Outros', cat: 'Diversos', tipo: 'saida', val: -50, data: '2026-05-02', icon: 'fa-box' }
  ],
  metas: [
    { id: 'm1', nome: 'Praia', target: 3000, atual: 150, cor: '#f0a500', deadline: 'Dez 2026' },
    { id: 'm2', nome: 'Reserva de emergencia', target: 10000, atual: 3200, cor: '#4a9eff', deadline: 'Jun 2027' },
    { id: 'm3', nome: 'Notebook novo', target: 4500, atual: 3060, cor: '#2ecc8a', deadline: 'Ago 2026' }
  ],
  trabalhos: [
    { id: 'j1', nome: 'Empresa Principal', tipo: 'CLT', status: 'ativo', salario: 700, horas: 44, inicio: '2025-01-01' },
    { id: 'j2', nome: 'Freela Dev', tipo: 'Freelancer', status: 'andamento', salario: 169, horas: 8, inicio: '2026-05-10' }
  ],
  saude: [],
  casa: [],
  contasCartoes: [
    { id: 'c1', nome: 'Inter principal', tipo: 'conta', bandeira: 'Conta corrente', saldo: 1421, limite: 0, usado: 0, vencimento: 1 },
    { id: 'c2', nome: 'Nubank', tipo: 'cartao', bandeira: 'Mastercard', saldo: 0, limite: 1800, usado: 390, vencimento: 15 }
  ],
  investimentosCarteira: [
    { id: 'i1', nome: 'Reserva CDI', tipo: 'Renda fixa', valor: 1000, rendimento: 0.8, data: '2026-05-01' }
  ],
  banco: {
    saldo: 0,
    retiradas: []
  },
  auth: {
    username: 'admin@lasttro.local',
    passwordHash: '57b6e0d1e093daa2dcdd00866ea301bf78b73473b939a0284cc081ec7d35cad3'
  }
};

const sessions = new Map();
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;
let mysqlPool = null;
let mysqlReady = false;
let mutationQueue = Promise.resolve();

function getGitCommit() {
  try {
    return execSync('git rev-parse --short HEAD', { cwd: ROOT, stdio: ['ignore', 'pipe', 'ignore'] }).toString().trim();
  } catch {
    return '';
  }
}

const mimeTypes = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.ico': 'image/x-icon'
};

async function ensureDb() {
  if (DATABASE_URL) return ensureMysqlDb();
  await fs.mkdir(DATA_DIR, { recursive: true });
  try {
    await fs.access(DB_FILE);
  } catch {
    await writeDb(initialData);
  }
}

async function readDb() {
  await ensureDb();
  if (DATABASE_URL) {
    const [rows] = await mysqlPool.execute('SELECT data FROM lasttro_state WHERE id = ?', ['main']);
    if (!rows.length) {
      await writeDb(initialData);
      return withDefaults(initialData);
    }
    return withDefaults(JSON.parse(rows[0].data));
  }
  const db = JSON.parse(await fs.readFile(DB_FILE, 'utf8'));
  return withDefaults(db);
}

async function writeDb(data) {
  if (data.accountsData) {
    for (const [email, userData] of Object.entries(data.accountsData)) {
      data.accountsData[email] = normalizeUserData(userData);
    }
  }
  if (DATABASE_URL) {
    await ensureMysqlDb();
    await mysqlPool.execute(
      'INSERT INTO lasttro_state (id, data) VALUES (?, ?) ON DUPLICATE KEY UPDATE data = VALUES(data), updated_at = CURRENT_TIMESTAMP',
      ['main', JSON.stringify(data)]
    );
    return;
  }
  await fs.mkdir(DATA_DIR, { recursive: true });
  await fs.writeFile(DB_FILE, JSON.stringify(data, null, 2));
}

async function ensureMysqlDb() {
  if (!mysqlPool) {
    const mysql = require('mysql2/promise');
    mysqlPool = mysql.createPool({
      uri: DATABASE_URL,
      waitForConnections: true,
      connectionLimit: 5,
      namedPlaceholders: false
    });
  }
  if (mysqlReady) return;
  await mysqlPool.execute(`
    CREATE TABLE IF NOT EXISTS lasttro_state (
      id VARCHAR(64) PRIMARY KEY,
      data LONGTEXT NOT NULL,
      updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
    )
  `);
  mysqlReady = true;
}

function send(res, status, data, type = 'application/json; charset=utf-8') {
  res.writeHead(status, { 'Content-Type': type, 'Cache-Control': 'no-store' });
  if (Buffer.isBuffer(data)) return res.end(data);
  res.end(typeof data === 'string' ? data : JSON.stringify(data));
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    let body = '';
    req.on('data', chunk => {
      body += chunk;
      if (body.length > 1_000_000) {
        req.destroy();
        reject(new Error('Payload muito grande'));
      }
    });
    req.on('end', () => {
      if (!body) return resolve({});
      try {
        resolve(JSON.parse(body));
      } catch {
        reject(new Error('JSON invalido'));
      }
    });
  });
}

function hashPassword(password) {
  return crypto.createHash('sha256').update(String(password || '')).digest('hex');
}

function getBearerToken(req) {
  const header = req.headers.authorization || '';
  return header.startsWith('Bearer ') ? header.slice(7) : '';
}

function getCookieToken(req) {
  return String(req.headers.cookie || '').split(';').map(part => part.trim())
    .find(part => part.startsWith('lasttroSession='))?.slice('lasttroSession='.length) || '';
}

function getSessionToken(req) {
  return getBearerToken(req) || getCookieToken(req);
}

function cookieSecure(req) {
  const host = String(req.headers.host || '').split(':')[0];
  return !['localhost', '127.0.0.1', '[::1]'].includes(host) || getBaseUrl(req).startsWith('https://');
}

function sessionCookie(req, token) {
  const secure = cookieSecure(req) ? '; Secure' : '';
  return `lasttroSession=${token}; HttpOnly; SameSite=Lax; Path=/; Max-Age=${token ? SESSION_TTL_MS / 1000 : 0}${secure}`;
}

function oauthCookie(req, nonce) {
  const secure = cookieSecure(req) ? '; Secure' : '';
  return `lasttroOauth=${nonce}; HttpOnly; SameSite=Lax; Path=/api/auth/google/callback; Max-Age=${nonce ? 600 : 0}${secure}`;
}

function getOauthCookie(req) {
  return String(req.headers.cookie || '').split(';').map(part => part.trim())
    .find(part => part.startsWith('lasttroOauth='))?.slice('lasttroOauth='.length) || '';
}

function isAuthenticated(req) {
  return Boolean(getSessionUser(req));
}

function getSessionUser(req) {
  const token = getSessionToken(req);
  const session = sessions.get(token);
  if (!session) return null;
  if (session.expiresAt <= Date.now()) {
    sessions.delete(token);
    return null;
  }
  return session.email;
}

function blankUserData() {
  return {
    transacoes: [],
    metas: [],
    trabalhos: [],
    saude: [],
    casa: [],
    orcamentos: {},
    contasCartoes: [],
    investimentosCarteira: [],
    banco: { saldo: 0, retiradas: [] }
  };
}

function normalizeEmail(value) {
  return String(value || '').trim().toLowerCase();
}

function parseDecimal(value, fallback = 0) {
  if (typeof value === 'number') return Number.isFinite(value) ? value : fallback;
  const raw = String(value ?? '').trim();
  const normalized = raw.includes(',') ? raw.replace(/\./g, '').replace(',', '.') : raw;
  const parsed = Number(normalized);
  return Number.isFinite(parsed) ? parsed : fallback;
}

function moneyValue(value, fallback = 0) {
  return Number(parseDecimal(value, fallback).toFixed(2));
}

function isValidEmail(value) {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
}

function normalizeUser(user = {}) {
  const fallback = String(user.email || user.username || '').trim();
  const email = normalizeEmail(fallback.includes('@') ? fallback : `${fallback || 'admin'}@lasttro.local`);
  return {
    email,
    username: email,
    passwordHash: user.passwordHash || '',
    avatar: typeof user.avatar === 'string' ? user.avatar : '',
    gmail: user.gmail && typeof user.gmail === 'object' ? user.gmail : null,
    calendar: user.calendar && typeof user.calendar === 'object' ? user.calendar : null,
    fcmDevices: Array.isArray(user.fcmDevices) ? user.fcmDevices.filter(item => typeof item?.fid === 'string') : [],
    lastPushSentAt: Number(user.lastPushSentAt || 0),
    lastPushTitle: String(user.lastPushTitle || ''),
    pushAlertHistory: user.pushAlertHistory && typeof user.pushAlertHistory === 'object' && !Array.isArray(user.pushAlertHistory)
      ? user.pushAlertHistory : {}
  };
}

function normalizeAuth(auth = {}) {
  const users = Array.isArray(auth.users) && auth.users.length
    ? auth.users
    : [{ email: auth.email || auth.username || initialData.auth.username, passwordHash: auth.passwordHash || initialData.auth.passwordHash }];
  const normalizedUsers = users.map(normalizeUser).filter(user => user.email && user.passwordHash);
  return {
    email: normalizedUsers[0]?.email || initialData.auth.username,
    username: normalizedUsers[0]?.email || initialData.auth.username,
    passwordHash: normalizedUsers[0]?.passwordHash || initialData.auth.passwordHash,
    users: normalizedUsers
  };
}

function publicUser(user) {
  return { email: user.email, username: user.email, avatar: user.avatar || '', gmailConnected: Boolean(user.gmail?.refreshToken || user.gmail?.accessToken) };
}

function formatServerMoney(value) {
  return Number(value || 0).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
}

function buildPushAlerts(data) {
  const resumo = buildResumo(data);
  const alerts = [];
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'America/Sao_Paulo', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date());
  const nextWeek = new Date(Date.parse(`${today}T00:00:00Z`) + 7 * 86400000).toISOString().slice(0, 10);

  for (const task of data.trabalhos || []) {
    if (task.tipo === 'Estudo' || task.status === 'concluido' || !task.inicio || task.inicio < today || task.inicio > nextWeek) continue;
    alerts.push({ id: `task-${task.id}-${task.inicio}`, title: 'Prazo da faculdade',
      body: `${task.nome} vence em ${task.inicio}.` });
  }
  for (const bill of data.casa || []) {
    if (bill.tipo !== 'conta' || bill.status === 'feito' || !bill.vencimento || bill.vencimento > nextWeek) continue;
    alerts.push({ id: `bill-${bill.id}-${bill.vencimento}`, title: bill.vencimento < today ? 'Boleto em atraso' : 'Boleto perto do vencimento',
      body: `${bill.nome}: ${formatServerMoney(bill.valor)}${bill.vencimento < today ? ' venceu' : ' vence'} em ${bill.vencimento}.` });
  }
  for (const card of (data.contasCartoes || []).filter(item => item.tipo === 'cartao')) {
    for (const invoice of cardInvoices(data, card.id)) {
      if (invoice.openCents <= 0 || invoice.dueDate < today || invoice.dueDate > nextWeek) continue;
      alerts.push({ id: `invoice-${card.id}-${invoice.month}`, title: 'Fatura perto do vencimento',
        body: `${card.nome}: ${formatServerMoney(invoice.openCents / 100)} ate ${invoice.dueDate}.` });
    }
  }

  if (Number(resumo.gastos || 0) > Number(resumo.entradas || 0)) {
    alerts.push({
      id: `finance-spend-${today.slice(0, 7)}`,
      title: 'Gastos acima das entradas',
      body: `Saidas do mes em ${formatServerMoney(resumo.gastos)}. Vale revisar antes de comprar mais.`
    });
  } else if (Number(resumo.saldo || 0) > 0) {
    alerts.push({
      id: `finance-save-${today.slice(0, 7)}`,
      title: 'Que tal investir hoje?',
      body: `Voce tem ${formatServerMoney(resumo.saldo)} de saldo. Uma parte pequena ja ajuda seu patrimonio.`
    });
  }

  return alerts.length ? alerts.slice(0, 8) : [{ id: `general-${today.slice(0, 7)}`,
    title: 'LASTTRO em dia', body: 'Tudo tranquilo por aqui. Continue alimentando seus dados.' }];
}

async function runScheduledPush() {
  if (!messaging) return;
  const operation = mutationQueue.then(async () => {
    const db = await readDb();
    const now = new Date();
    let changed = false;
    for (const user of db.auth.users) {
      if (!user.fcmDevices.length) continue;
      const selection = selectScheduledAlert(user, buildPushAlerts(getUserData(db, user.email)), now);
      if (!selection) continue;
      const result = await sendToDevices(user.fcmDevices, selection.alert, messaging);
      user.fcmDevices = result.devices;
      if (result.sent > 0) {
        user.lastPushSentAt = now.getTime();
        user.lastPushTitle = selection.alert.title;
        user.pushAlertHistory = trimPushHistory({ ...user.pushAlertHistory, [selection.key]: now.getTime() }, now);
        changed = true;
      }
      if (result.removed > 0) changed = true;
    }
    if (changed) await writeDb(db);
  });
  mutationQueue = operation.catch(error => console.error('Falha ao enviar push agendado:', error));
  await operation;
}

function createSession(email) {
  const token = crypto.randomBytes(32).toString('base64url');
  sessions.set(token, { email, expiresAt: Date.now() + SESSION_TTL_MS });
  return token;
}

function getBaseUrl(req) {
  const proto = req.headers['x-forwarded-proto'] || (req.socket.encrypted ? 'https' : 'http');
  return `${proto}://${req.headers.host}`;
}

function signValue(value) {
  const secret = GOOGLE_CLIENT_SECRET || 'lasttro-dev-secret';
  return crypto.createHmac('sha256', secret).update(value).digest('base64url');
}

function createOauthState(extra = {}) {
  const nonce = crypto.randomUUID();
  const payload = Buffer.from(JSON.stringify({
    nonce,
    createdAt: Date.now(),
    ...extra
  })).toString('base64url');
  return { value: `${payload}.${signValue(payload)}`, nonce };
}

function verifyOauthState(state) {
  const [payload, signature] = String(state || '').split('.');
  if (!payload || !signature) return null;
  const actual = Buffer.from(signature);
  const expected = Buffer.from(signValue(payload));
  if (actual.length !== expected.length || !crypto.timingSafeEqual(actual, expected)) return null;
  try {
    const data = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
    const age = Date.now() - Number(data.createdAt || 0);
    return age >= 0 && age < 10 * 60 * 1000 ? data : null;
  } catch {
    return null;
  }
}

function sendHtml(res, status, html) {
  return send(res, status, html, 'text/html; charset=utf-8');
}

async function postForm(url, data) {
  const response = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: querystring.stringify(data),
    signal: AbortSignal.timeout(15_000)
  });
  const payload = await response.json();
  if (!response.ok) throw new Error(payload.error_description || payload.error || 'Falha no Google OAuth');
  return payload;
}

async function getGoogleProfile(accessToken) {
  const response = await fetch('https://www.googleapis.com/oauth2/v3/userinfo', {
    headers: { Authorization: `Bearer ${accessToken}` },
    signal: AbortSignal.timeout(15_000)
  });
  const payload = await response.json();
  if (!response.ok) throw new Error(payload.error_description || payload.error || 'Falha ao buscar perfil Google');
  return payload;
}

function normalizeTransaction(item) {
  const tipo = ['entrada', 'saida', 'transferencia'].includes(item.tipo) ? item.tipo : 'saida';
  const amountCents = tipo === 'transferencia'
    ? Number(item.amountCents ?? parseMoneyCents(item.val))
    : Math.abs(parseMoneyCents(item.val) ?? NaN);
  if (!Number.isSafeInteger(amountCents) || amountCents <= 0) throw new Error('Informe um valor valido maior que zero.');
  const val = tipo === 'transferencia' ? 0 : centsToMoney(amountCents) * (tipo === 'saida' ? -1 : 1);
  const formaPagamento = tipo === 'transferencia' ? 'transferencia' : item.formaPagamento === 'credito' && tipo === 'saida' ? 'credito' : 'debito';
  const parcelas = formaPagamento === 'credito'
    ? Math.min(120, Math.max(1, Math.trunc(parseDecimal(item.parcelas, 1)))) : 1;
  const parcelasPagas = parcelas > 1
    ? Math.min(parcelas, Math.max(0, Math.trunc(parseDecimal(item.parcelasPagas, 0)))) : 0;
  return {
    id: item.id || crypto.randomUUID(),
    nome: String(item.nome || 'Sem nome').trim(),
    cat: tipo === 'transferencia' ? '' : String(item.cat || 'Diversos').trim(),
    tipo,
    val,
    amountCents,
    data: item.data || new Date().toISOString().slice(0, 10),
    recorrente: item.recorrente === true || item.recorrente === 'true',
    formaPagamento,
    parcelas,
    parcelasPagas,
    invoiceStartMonth: formaPagamento === 'credito' && /^\d{4}-(0[1-9]|1[0-2])$/.test(item.invoiceStartMonth || '') ? item.invoiceStartMonth : '',
    contaGrupoId: String(item.contaGrupoId || '').trim(),
    contaId: String(item.contaId || '').trim(),
    toAccountId: tipo === 'transferencia' ? String(item.toAccountId || '').trim() : '',
    cartaoId: String(item.cartaoId || '').trim(),
    bancoNome: String(item.bancoNome || '').trim(),
    icon: tipo === 'transferencia' ? 'fa-right-left' : item.icon || (tipo === 'entrada' ? 'fa-coins' : 'fa-receipt')
  };
}

async function refreshGoogleAccessToken(credentials) {
  if (credentials.accessToken && Number(credentials.expiresAt || 0) > Date.now() + 60_000) {
    return credentials.accessToken;
  }
  if (!credentials.refreshToken) throw new Error('Reconecte a conta Google');
  const payload = await postForm('https://oauth2.googleapis.com/token', {
    client_id: GOOGLE_CLIENT_ID,
    client_secret: GOOGLE_CLIENT_SECRET,
    refresh_token: credentials.refreshToken,
    grant_type: 'refresh_token'
  });
  credentials.accessToken = payload.access_token;
  credentials.expiresAt = Date.now() + Number(payload.expires_in || 3600) * 1000;
  return credentials.accessToken;
}

async function refreshGmailAccessToken(user) {
  if (!user?.gmail) throw new Error('Gmail nao conectado');
  return refreshGoogleAccessToken(user.gmail);
}

async function gmailRequest(user, endpoint, options = {}) {
  const token = await refreshGmailAccessToken(user);
  const response = await fetch(`https://gmail.googleapis.com/gmail/v1/users/me/${endpoint}`, {
    ...options,
    signal: AbortSignal.timeout(15_000),
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
      ...(options.headers || {})
    }
  });
  const payload = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(payload.error?.message || payload.error || 'Falha no Gmail');
  return payload;
}

function gmailHeader(message, name) {
  return message.payload?.headers?.find(header => header.name.toLowerCase() === name.toLowerCase())?.value || '';
}

function encodeBase64Url(value) {
  return Buffer.from(value, 'utf8').toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}

function withDefaults(db) {
  const baseData = normalizeUserData({
    transacoes: db.transacoes || [],
    metas: db.metas || [],
    trabalhos: db.trabalhos || [],
    saude: db.saude || [],
    casa: db.casa || [],
    orcamentos: db.orcamentos || {},
    contasCartoes: db.contasCartoes || initialData.contasCartoes,
    investimentosCarteira: db.investimentosCarteira || initialData.investimentosCarteira,
    banco: db.banco
  });
  const auth = normalizeAuth(db.auth || initialData.auth);
  const accountsData = db.accountsData || {};
  const firstEmail = auth.users[0]?.email || initialData.auth.username;

  if (!accountsData[firstEmail]) accountsData[firstEmail] = baseData;

  return {
    ...db,
    auth,
    accountsData
  };
}

function normalizeUserData(data = {}) {
  const transacoes = data.transacoes || [];
  return {
    transacoes,
    metas: data.metas || [],
    trabalhos: data.trabalhos || [],
    saude: (data.saude || []).map(normalizeHealthItem),
    casa: (data.casa || []).map(normalizeHomeItem),
    orcamentos: normalizeBudgets(data.orcamentos),
    contasCartoes: recalculateAccountBalances((data.contasCartoes || []).map(normalizeAccountCard), transacoes),
    investimentosCarteira: (data.investimentosCarteira || []).map(normalizeInvestment),
    banco: {
      saldo: moneyValue(data.banco?.saldo),
      retiradas: (data.banco?.retiradas || []).map(normalizeWithdrawal)
    }
  };
}

function normalizeBudgetMonth(source = {}) {
  if (!source || typeof source !== 'object' || Array.isArray(source)) source = {};
  const groups = new Set(['fixas', 'variaveis', 'economias', 'dividas']);
  const seen = new Set();
  const categories = [];
  const entries = Array.isArray(source.categorias) ? source.categorias : [];
  for (const entry of entries.slice(0, 200)) {
    const nome = String(entry?.nome || '').trim().slice(0, 80);
    const key = nome.toLocaleLowerCase('pt-BR');
    if (!nome || seen.has(key)) continue;
    seen.add(key);
    categories.push({
      nome,
      grupo: groups.has(entry?.grupo) ? entry.grupo : 'variaveis',
      previsto: Math.min(1e12, Math.max(0, moneyValue(entry?.previsto)))
    });
  }
  return {
    receitaPrevista: Math.min(1e12, Math.max(0, moneyValue(source.receitaPrevista))),
    categorias: categories
  };
}

function normalizeBudgets(source) {
  if (!source || typeof source !== 'object' || Array.isArray(source)) return {};
  return Object.fromEntries(Object.entries(source)
    .filter(([month]) => /^\d{4}-(0[1-9]|1[0-2])$/.test(month))
    .slice(-240)
    .map(([month, plan]) => [month, normalizeBudgetMonth(plan)]));
}

function getUserData(db, email) {
  const key = normalizeEmail(email);
  if (!db.accountsData[key]) db.accountsData[key] = blankUserData();
  db.accountsData[key] = normalizeUserData(db.accountsData[key]);
  return db.accountsData[key];
}

function normalizeAccountCard(item) {
  const groupId = String(item.groupId || '').trim();
  const parceladoTotal = Math.max(0, moneyValue(item.parceladoTotal));
  const parcelas = parceladoTotal > 0 ? Math.min(120, Math.max(1, Math.trunc(parseDecimal(item.parcelas, 1)))) : 0;
  const parcelasPagas = Math.min(parcelas, Math.max(0, Math.trunc(parseDecimal(item.parcelasPagas, 0))));
  return {
    id: item.id || crypto.randomUUID(),
    groupId: groupId || item.id || crypto.randomUUID(),
    nome: String(item.nome || 'Nova conta').trim(),
    tipo: ['conta', 'cartao'].includes(item.tipo) ? item.tipo : 'cartao',
    bandeira: String(item.bandeira || 'Nao informado').trim(),
    saldo: moneyValue(item.saldo),
    initialBalanceCents: item.tipo === 'conta' && Number.isSafeInteger(item.initialBalanceCents)
      ? item.initialBalanceCents
      : undefined,
    limite: moneyValue(item.limite),
    usado: moneyValue(item.usado),
    parceladoTotal,
    parcelas,
    parcelasPagas,
    vencimento: Math.min(31, Math.max(1, Math.trunc(parseDecimal(item.vencimento, 1)))),
    fechamento: Math.min(28, Math.max(1, Math.trunc(item.fechamento == null
      ? Math.max(1, Number(item.vencimento || 1) - 7)
      : parseDecimal(item.fechamento, 1))))
  };
}

function purchaseHasPaidInvoice(data, transaction) {
  if (!transaction?.invoiceStartMonth) return false;
  return cardInvoices(data, transaction.cartaoId)
    .some(invoice => invoice.paidCents > 0 && invoice.items.some(item => item.transactionId === transaction.id));
}

function normalizeGoal(item) {
  const tipo = ['dinheiro', 'habito', 'tarefa', 'estudo', 'outro'].includes(item.tipo) ? item.tipo : 'dinheiro';
  const unidade = String(item.unidade || (tipo === 'dinheiro' ? 'R$' : tipo === 'habito' ? 'dias' : tipo === 'estudo' ? 'horas' : 'itens')).trim();
  return {
    id: item.id || crypto.randomUUID(),
    nome: String(item.nome || 'Nova meta').trim(),
    tipo,
    unidade,
    target: moneyValue(item.target),
    atual: moneyValue(item.atual),
    cor: item.cor || '#4a9eff',
    deadline: item.deadline || 'Sem prazo',
    descricao: String(item.descricao || '').trim()
  };
}

function normalizeInvestment(item) {
  return {
    id: item.id || crypto.randomUUID(),
    nome: String(item.nome || 'Novo investimento').trim(),
    tipo: String(item.tipo || 'Renda fixa').trim(),
    valor: moneyValue(item.valor),
    rendimento: parseDecimal(item.rendimento),
    data: item.data || new Date().toISOString().slice(0, 10)
  };
}

function normalizeWithdrawal(item) {
  const valor = moneyValue(item.valor);
  return {
    ...item,
    id: item.id || crypto.randomUUID(),
    valor,
    juros: moneyValue(item.juros ?? valor * 0.04),
    totalDevolver: moneyValue(item.totalDevolver ?? valor * 1.04),
    data: item.data || new Date().toISOString().slice(0, 10),
    status: item.status === 'devolvido' ? 'devolvido' : 'aberto'
  };
}

function normalizeWork(item) {
  return {
    id: item.id || crypto.randomUUID(),
    nome: String(item.nome || 'Novo item').trim(),
    tipo: String(item.tipo || 'Trabalho').trim(),
    disciplina: String(item.disciplina || '').trim(),
    anotacao: String(item.anotacao || '').trim(),
    status: ['ativo', 'andamento', 'concluido'].includes(item.status) ? item.status : 'ativo',
    salario: moneyValue(item.salario),
    horas: parseDecimal(item.horas, 0),
    inicio: item.inicio || new Date().toISOString().slice(0, 10)
  };
}

function normalizeHealthItem(item) {
  const tipo = ['alimentacao', 'medicamentos', 'hidratacao', 'treino', 'dieta'].includes(item.tipo) ? item.tipo : 'alimentacao';
  return {
    id: item.id || crypto.randomUUID(),
    tipo,
    nome: String(item.nome || 'Novo registro').trim(),
    data: item.data || new Date().toISOString().slice(0, 10),
    horario: String(item.horario || '').trim(),
    calorias: parseDecimal(item.calorias, 0),
    quantidade: parseDecimal(item.quantidade, 0),
    unidade: String(item.unidade || (tipo === 'hidratacao' ? 'ml' : '')).trim(),
    duracao: parseDecimal(item.duracao, 0),
    dose: String(item.dose || '').trim(),
    status: item.status === 'feito' ? 'feito' : 'pendente',
    observacao: String(item.observacao || '').trim()
  };
}

function normalizeHomeItem(item) {
  const tipo = ['despensa', 'conta', 'compra'].includes(item.tipo) ? item.tipo : 'despensa';
  return {
    id: item.id || crypto.randomUUID(),
    tipo,
    nome: String(item.nome || 'Novo item').trim(),
    quantidade: parseDecimal(item.quantidade, tipo === 'despensa' ? 1 : 0),
    minimo: parseDecimal(item.minimo, 1),
    unidade: String(item.unidade || 'un').trim(),
    valor: moneyValue(item.valor),
    vencimento: item.vencimento || '',
    status: item.status === 'feito' ? 'feito' : 'pendente',
    observacao: String(item.observacao || '').trim(),
    codigoBarras: String(item.codigoBarras || item.linhaDigitavel || '').trim(),
    recorrencia: String(item.recorrencia || '').trim(),
    itensCompra: (Array.isArray(item.itensCompra) ? item.itensCompra : [])
      .map(entry => ({
        nome: String(entry.nome || '').trim(),
        feito: entry.feito === true || entry.feito === 'true'
      }))
      .filter(entry => entry.nome)
  };
}

function buildResumo(db) {
  const monthParts = new Intl.DateTimeFormat('en-US', { timeZone: 'America/Sao_Paulo', year: 'numeric', month: '2-digit' }).formatToParts(new Date());
  const currentMonth = `${monthParts.find(part => part.type === 'year').value}-${monthParts.find(part => part.type === 'month').value}`;
  const monthTransactions = db.transacoes.filter(t => String(t.data || '').startsWith(currentMonth));
  const entradas = moneyValue(monthTransactions.filter(t => t.tipo === 'entrada').reduce((s, t) => s + t.val, 0));
  const investimentos = db.transacoes.filter(t => t.tipo === 'investimento').reduce((s, t) => s + t.val, 0);
  const gastos = moneyValue(Math.abs(monthTransactions.filter(t => t.tipo === 'saida').reduce((s, t) => s + t.val, 0)));
  const resultadoMes = moneyValue(entradas - gastos);
  const carteiraInvestimentos = db.investimentosCarteira.reduce((s, i) => s + Number(i.valor || 0), 0);
  const bancoSaldo = Number(db.banco?.saldo || 0);
  const bancoAberto = (db.banco?.retiradas || [])
    .filter(r => r.status === 'aberto')
    .reduce((s, r) => s + Number(r.totalDevolver || 0), 0);
  const cartoesTotal = db.contasCartoes
    .filter(c => c.tipo === 'cartao')
    .reduce((s, c) => s + centsToMoney(cardCommitmentCents(db, c)), 0);
  const contasSaldo = db.contasCartoes
    .filter(c => c.tipo === 'conta')
    .reduce((s, c) => s + Number(c.saldo || 0), 0);
  const saldo = moneyValue(contasSaldo + bancoSaldo);
  const trabalhosRenda = db.trabalhos
    .filter(j => j.status !== 'concluido')
    .reduce((s, j) => s + Number(j.salario || 0), 0);
  const trabalhosHoras = db.trabalhos
    .filter(j => j.status !== 'concluido')
    .reduce((s, j) => s + Number(j.horas || 0), 0);
  const patrimonio = moneyValue(saldo + carteiraInvestimentos);
  const disponivelTotal = contasSaldo + bancoSaldo;
  const porCategoria = monthTransactions
    .filter(t => t.tipo === 'saida')
    .reduce((acc, t) => {
      acc[t.cat] = (acc[t.cat] || 0) + Math.abs(t.val);
      return acc;
    }, {});

  return {
    entradas,
    investimentos,
    gastos,
    resultadoMes,
    saldo,
    patrimonio,
    metasAtivas: db.metas.length,
    metasConcluidas: db.metas.filter(m => Number(m.atual) >= Number(m.target)).length,
    trabalhosAtivos: db.trabalhos.filter(j => j.status !== 'concluido').length,
    trabalhosAndamento: db.trabalhos.filter(j => j.status !== 'concluido').length,
    trabalhosRenda,
    trabalhosHoras,
    carteiraInvestimentos,
    bancoSaldo,
    bancoAberto,
    cartoesTotal,
    contasSaldo,
    disponivelTotal,
    porCategoria: Object.entries(porCategoria).map(([nome, valor]) => ({ nome, valor }))
  };
}

async function handleApi(req, res, pathname) {
  const db = await readDb();
  const collection = pathname.split('/')[2];

  if (req.method === 'GET' && pathname === '/api/health') {
    return send(res, 200, { ok: true, service: 'lasttro' });
  }

  if (req.method === 'GET' && pathname === '/api/auth/google') {
    if (!GOOGLE_CLIENT_ID || !GOOGLE_CLIENT_SECRET) {
      return send(res, 500, { error: 'Google OAuth nao configurado no servidor' });
    }
    const requestUrl = new URL(req.url, getBaseUrl(req));
    const mobile = requestUrl.searchParams.get('mobile') === '1';
    const challenge = requestUrl.searchParams.get('challenge');
    if (mobile && !mobileAuth.validChallenge(challenge)) return send(res, 400, { error: 'Desafio de login invalido.' });
    const state = createOauthState(mobile ? { mode: 'mobile', challenge } : {});
    if (!mobile) res.setHeader('Set-Cookie', oauthCookie(req, state.nonce));
    const redirectUri = `${getBaseUrl(req)}/api/auth/google/callback`;
    const url = new URL('https://accounts.google.com/o/oauth2/v2/auth');
    url.searchParams.set('client_id', GOOGLE_CLIENT_ID);
    url.searchParams.set('redirect_uri', redirectUri);
    url.searchParams.set('response_type', 'code');
    url.searchParams.set('scope', 'openid email profile');
    url.searchParams.set('state', state.value);
    url.searchParams.set('prompt', 'select_account');
    res.writeHead(302, { Location: url.toString() });
    return res.end();
  }

  if (req.method === 'GET' && pathname === '/api/auth/google/callback') {
    const callbackUrl = new URL(req.url, getBaseUrl(req));
    const code = callbackUrl.searchParams.get('code');
    const state = callbackUrl.searchParams.get('state');
    const stateData = verifyOauthState(state);
    if (!code || !stateData) {
      return sendHtml(res, 400, 'Login Google invalido.');
    }
    if (stateData.mode !== 'mobile' && !stateData.native) {
      if (getOauthCookie(req) !== stateData.nonce) return sendHtml(res, 400, 'Login Google invalido.');
      res.setHeader('Set-Cookie', oauthCookie(req, ''));
    }

    const redirectUri = `${getBaseUrl(req)}/api/auth/google/callback`;
    const tokenPayload = await postForm('https://oauth2.googleapis.com/token', {
      code,
      client_id: GOOGLE_CLIENT_ID,
      client_secret: GOOGLE_CLIENT_SECRET,
      redirect_uri: redirectUri,
      grant_type: 'authorization_code'
    });
    const profile = await getGoogleProfile(tokenPayload.access_token);
    const email = normalizeEmail(profile.email);
    if (!email || profile.email_verified !== true) return sendHtml(res, 401, 'Email Google nao verificado.');

    if (stateData.mode === 'gmail' || stateData.mode === 'calendar') {
      const sessionEmail = normalizeEmail(stateData.email);
      const user = db.auth.users.find(item => item.email === sessionEmail);
      if (!user) return sendHtml(res, 404, 'Usuario nao encontrado.');
      const service = stateData.mode;
      user[service] = {
        email,
        accessToken: tokenPayload.access_token,
        refreshToken: tokenPayload.refresh_token || user[service]?.refreshToken || '',
        expiresAt: Date.now() + Number(tokenPayload.expires_in || 3600) * 1000,
        scope: tokenPayload.scope || ''
      };
      await writeDb(db);
      if (stateData.native && service === 'calendar') {
        res.writeHead(302, { Location: 'lasttro://auth?calendar=connected', 'Cache-Control': 'no-store' });
        return res.end();
      }
      res.writeHead(302, { Location: `/app?${service}=connected`, 'Cache-Control': 'no-store' });
      return res.end();
    }

    let user = db.auth.users.find(item => item.email === email);
    if (!user) {
      user = { email, username: email, passwordHash: `google:${profile.sub || crypto.randomUUID()}`, avatar: profile.picture || '' };
      db.auth.users.push(user);
      db.accountsData[email] = blankUserData();
      await writeDb(db);
    } else if (!user.avatar && profile.picture) {
      user.avatar = profile.picture;
      await writeDb(db);
    }

    if (stateData.mode === 'mobile') {
      const oneTimeCode = mobileAuth.issueCode(user.email, stateData.challenge);
      res.writeHead(302, { Location: `lasttro://auth?code=${oneTimeCode}`, 'Cache-Control': 'no-store' });
      return res.end();
    }

    const token = createSession(user.email);
    res.setHeader('Set-Cookie', sessionCookie(req, token));
    res.writeHead(302, { Location: '/app', 'Cache-Control': 'no-store' });
    return res.end();
  }

  if (req.method === 'POST' && pathname === '/api/auth/mobile/exchange') {
    const body = await readBody(req);
    const email = mobileAuth.exchangeCode(body.code, body.verifier);
    if (!email) return send(res, 401, { error: 'Login expirado ou invalido.' });
    const user = db.auth.users.find(item => item.email === email);
    if (!user) return send(res, 404, { error: 'Usuario nao encontrado.' });
    return send(res, 200, { token: createSession(email), user: publicUser(user) });
  }

  if (req.method === 'POST' && pathname === '/api/google-login') {
    return send(res, 200, { url: '/api/auth/google' });
  }

  if (req.method === 'POST' && pathname === '/api/logout') {
    const email = getSessionUser(req);
    const user = db.auth.users.find(item => item.email === email);
    if (user) {
      const body = await readBody(req);
      const fid = String(body.fid || '');
      if (fid) {
        const before = user.fcmDevices.length;
        user.fcmDevices = user.fcmDevices.filter(item => item.fid !== fid);
        if (user.fcmDevices.length !== before) await writeDb(db);
      }
    }
    sessions.delete(getSessionToken(req));
    res.setHeader('Set-Cookie', sessionCookie(req, ''));
    return send(res, 204, '');
  }

  if (req.method === 'GET' && (pathname === '/api/auth/gmail' || pathname === '/api/auth/gmail-url')) {
    if (!isAuthenticated(req)) return send(res, 401, { error: 'Login necessario' });
    if (!GOOGLE_CLIENT_ID || !GOOGLE_CLIENT_SECRET) {
      return send(res, 500, { error: 'Google OAuth nao configurado no servidor' });
    }
    const state = createOauthState({ mode: 'gmail', email: getSessionUser(req) });
    res.setHeader('Set-Cookie', oauthCookie(req, state.nonce));
    const redirectUri = `${getBaseUrl(req)}/api/auth/google/callback`;
    const url = new URL('https://accounts.google.com/o/oauth2/v2/auth');
    url.searchParams.set('client_id', GOOGLE_CLIENT_ID);
    url.searchParams.set('redirect_uri', redirectUri);
    url.searchParams.set('response_type', 'code');
    url.searchParams.set('scope', 'openid email profile https://www.googleapis.com/auth/gmail.readonly https://www.googleapis.com/auth/gmail.send');
    url.searchParams.set('state', state.value);
    url.searchParams.set('access_type', 'offline');
    url.searchParams.set('prompt', 'consent');
    if (pathname === '/api/auth/gmail-url') return send(res, 200, { url: url.toString() });
    res.writeHead(302, { Location: url.toString() });
    return res.end();
  }

  if (req.method === 'GET' && pathname === '/api/auth/calendar-url') {
    if (!isAuthenticated(req)) return send(res, 401, { error: 'Login necessario' });
    if (!GOOGLE_CLIENT_ID || !GOOGLE_CLIENT_SECRET) return send(res, 500, { error: 'Google OAuth nao configurado no servidor' });
    const requestUrl = new URL(req.url, getBaseUrl(req));
    const state = createOauthState({ mode: 'calendar', email: getSessionUser(req), native: requestUrl.searchParams.get('mobile') === '1' });
    if (requestUrl.searchParams.get('mobile') !== '1') {
      res.setHeader('Set-Cookie', oauthCookie(req, state.nonce));
    }
    const url = new URL('https://accounts.google.com/o/oauth2/v2/auth');
    url.searchParams.set('client_id', GOOGLE_CLIENT_ID);
    url.searchParams.set('redirect_uri', `${getBaseUrl(req)}/api/auth/google/callback`);
    url.searchParams.set('response_type', 'code');
    url.searchParams.set('scope', 'openid email profile https://www.googleapis.com/auth/calendar.events.readonly');
    url.searchParams.set('state', state.value);
    url.searchParams.set('access_type', 'offline');
    url.searchParams.set('prompt', 'consent');
    return send(res, 200, { url: url.toString() });
  }

  if (!isAuthenticated(req)) {
    return send(res, 401, { error: 'Login necessario' });
  }

  const userEmail = getSessionUser(req);
  const currentUser = db.auth.users.find(item => item.email === userEmail);
  const data = getUserData(db, userEmail);

  if (req.method === 'GET' && pathname === '/api/calendar/status') {
    return send(res, 200, { connected: Boolean(currentUser?.calendar?.refreshToken || currentUser?.calendar?.accessToken), email: currentUser?.calendar?.email || '' });
  }

  if (req.method === 'GET' && pathname === '/api/calendar/events') {
    if (!currentUser?.calendar) return send(res, 400, { error: 'Google Agenda nao conectada' });
    const month = new URL(req.url, getBaseUrl(req)).searchParams.get('month');
    if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(month || '')) return send(res, 400, { error: 'Mes invalido' });
    const [year, number] = month.split('-').map(Number);
    const start = new Date(Date.UTC(year, number - 1, 1) - 86400000).toISOString();
    const end = new Date(Date.UTC(year, number, 1) + 86400000).toISOString();
    const token = await refreshGoogleAccessToken(currentUser.calendar);
    const url = new URL('https://www.googleapis.com/calendar/v3/calendars/primary/events');
    url.searchParams.set('timeMin', start);
    url.searchParams.set('timeMax', end);
    url.searchParams.set('singleEvents', 'true');
    url.searchParams.set('orderBy', 'startTime');
    url.searchParams.set('maxResults', '250');
    const events = [];
    let pageToken = '';
    do {
      if (pageToken) url.searchParams.set('pageToken', pageToken);
      const response = await fetch(url, { headers: { Authorization: `Bearer ${token}` }, signal: AbortSignal.timeout(15_000) });
      const payload = await response.json().catch(() => ({}));
      if (!response.ok) return send(res, response.status, { error: payload.error?.message || 'Nao foi possivel carregar o Google Agenda' });
      events.push(...(payload.items || []));
      pageToken = payload.nextPageToken || '';
    } while (pageToken && events.length < 2500);
    await writeDb(db);
    return send(res, 200, { events: events.map(item => ({ id: item.id, nome: item.summary || 'Sem titulo', inicio: item.start?.dateTime || item.start?.date || '', link: item.htmlLink || '' })) });
  }

  if (req.method === 'GET' && pathname === '/api/gmail/status') {
    return send(res, 200, {
      connected: Boolean(currentUser?.gmail?.refreshToken || currentUser?.gmail?.accessToken),
      email: currentUser?.gmail?.email || '',
      accountEmail: currentUser?.email || userEmail
    });
  }

  if (req.method === 'GET' && pathname === '/api/gmail/messages') {
    if (!currentUser?.gmail) return send(res, 400, { error: 'Gmail nao conectado' });
    const list = await gmailRequest(currentUser, 'messages?maxResults=10&q=in%3Ainbox');
    const messages = await Promise.all((list.messages || []).slice(0, 10).map(async item => {
      const message = await gmailRequest(currentUser, `messages/${item.id}?format=metadata&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date`);
      return {
        id: item.id,
        from: gmailHeader(message, 'From'),
        subject: gmailHeader(message, 'Subject') || '(sem assunto)',
        date: gmailHeader(message, 'Date'),
        snippet: message.snippet || ''
      };
    }));
    await writeDb(db);
    return send(res, 200, { messages });
  }

  if (req.method === 'POST' && pathname === '/api/gmail/send') {
    if (!currentUser?.gmail) return send(res, 400, { error: 'Gmail nao conectado' });
    const body = await readBody(req);
    const to = String(body.to || '').trim();
    const subject = String(body.subject || '').trim();
    const text = String(body.body || '').trim();
    if (!to || !subject || !text) return send(res, 400, { error: 'Preencha destinatario, assunto e mensagem' });
    const raw = encodeBase64Url([
      `To: ${to}`,
      `Subject: ${subject}`,
      'Content-Type: text/plain; charset=utf-8',
      '',
      text
    ].join('\r\n'));
    const sent = await gmailRequest(currentUser, 'messages/send', {
      method: 'POST',
      body: JSON.stringify({ raw })
    });
    await writeDb(db);
    return send(res, 201, { ok: true, id: sent.id });
  }

  if (req.method === 'POST' && pathname === '/api/profile') {
    const body = await readBody(req);
    const avatar = String(body.avatar || '');
    if (!currentUser) return send(res, 404, { error: 'Usuario nao encontrado' });
    const isEmpty = avatar === '';
    const isValidImage = /^data:image\/(png|jpeg|webp);base64,[a-z0-9+/=]+$/i.test(avatar) || /^https:\/\/.+/i.test(avatar);
    if (!isEmpty && (!isValidImage || avatar.length > 700_000)) {
      return send(res, 400, { error: 'Imagem invalida ou muito grande' });
    }
    currentUser.avatar = avatar;
    await writeDb(db);
    return send(res, 200, { user: publicUser(currentUser) });
  }

  if (req.method === 'GET' && pathname === '/api/backup') {
    return send(res, 200, {
      exportedAt: new Date().toISOString(),
      app: 'LASTTRO',
      version: APP_VERSION,
      user: publicUser(currentUser || { email: userEmail }),
      data
    });
  }

  if (req.method === 'POST' && pathname === '/api/backup') {
    const body = await readBody(req);
    const imported = body.data && typeof body.data === 'object' ? body.data : body;
    if (!imported || typeof imported !== 'object') return send(res, 400, { error: 'Backup invalido' });
    db.accountsData[normalizeEmail(userEmail)] = normalizeUserData(imported);
    await writeDb(db);
    return send(res, 200, { ok: true, data: db.accountsData[normalizeEmail(userEmail)], resumo: buildResumo(db.accountsData[normalizeEmail(userEmail)]) });
  }

  if (req.method === 'POST' && pathname === '/api/mobile/push/register') {
    if (!currentUser) return send(res, 404, { error: 'Usuario nao encontrado' });
    const { fid } = await readBody(req);
    if (typeof fid !== 'string' || !/^[A-Za-z0-9:_-]{10,256}$/.test(fid)) return send(res, 400, { error: 'Identificador do aparelho invalido' });
    currentUser.fcmDevices = [{ fid, registeredAt: Date.now() }, ...currentUser.fcmDevices.filter(item => item.fid !== fid)].slice(0, 8);
    for (const other of db.auth.users) {
      if (other.email === currentUser.email) continue;
      other.fcmDevices = other.fcmDevices.filter(item => item.fid !== fid);
    }
    await writeDb(db);
    return send(res, 201, { ok: true, configured: Boolean(messaging), count: currentUser.fcmDevices.length });
  }

  if (req.method === 'POST' && pathname === '/api/mobile/push/unregister') {
    if (!currentUser) return send(res, 404, { error: 'Usuario nao encontrado' });
    const { fid } = await readBody(req);
    if (typeof fid !== 'string' || !fid) return send(res, 400, { error: 'Identificador invalido' });
    currentUser.fcmDevices = currentUser.fcmDevices.filter(item => item.fid !== fid);
    await writeDb(db);
    return send(res, 200, { ok: true });
  }

  if (req.method === 'GET' && pathname === '/api/mobile/push/status') {
    return send(res, 200, { configured: Boolean(messaging), registered: currentUser?.fcmDevices?.length || 0 });
  }

  if (req.method === 'GET' && pathname === '/api/dashboard') {
    return send(res, 200, { ...data, faturas: data.contasCartoes.filter(item => item.tipo === 'cartao').flatMap(item => cardInvoices(data, item.id)), user: publicUser(currentUser || { email: userEmail }), resumo: buildResumo(data), version: APP_VERSION });
  }

  if (req.method === 'GET' && pathname === '/api/mobile/alerts') {
    return send(res, 200, { alerts: buildPushAlerts(data) });
  }

  const budgetMonth = pathname.match(/^\/api\/orcamentos\/(\d{4}-(?:0[1-9]|1[0-2]))$/);
  if (budgetMonth && req.method === 'PUT') {
    const body = await readBody(req);
    if (!body || typeof body !== 'object' || Array.isArray(body)) return send(res, 400, { error: 'Orcamento invalido' });
    const plan = normalizeBudgetMonth(body);
    data.orcamentos[budgetMonth[1]] = plan;
    await writeDb(db);
    return send(res, 200, plan);
  }

  if (req.method === 'GET' && ['transacoes', 'metas', 'trabalhos', 'saude', 'casa'].includes(collection)) {
    return send(res, 200, data[collection]);
  }

  if (req.method === 'GET' && collection === 'contas-cartoes') {
    return send(res, 200, data.contasCartoes);
  }

  if (req.method === 'GET' && collection === 'investimentos') {
    return send(res, 200, data.investimentosCarteira);
  }

  if (req.method === 'POST' && pathname === '/api/bancos') {
    const body = await readBody(req);
    const nome = String(body.nome || '').trim();
    const saldo = parseMoneyCents(body.saldo);
    const limite = parseMoneyCents(body.limite ?? 0);
    const usado = parseMoneyCents(body.usado ?? 0);
    const parcelado = parseMoneyCents(body.parceladoTotal ?? 0);
    const parcelas = Number(body.parcelas ?? 0);
    const parcelasPagas = Number(body.parcelasPagas ?? 0);
    const creditoAtivo = body.creditoAtivo === true;
    if (!nome || nome.length > 80) return send(res, 400, { error: 'Informe o nome do banco.' });
    if (saldo === null || saldo < 0) return send(res, 400, { error: 'Saldo invalido.' });
    if (creditoAtivo && (limite === null || limite <= 0 || usado === null || usado < 0 || parcelado === null || parcelado < 0 ||
      !Number.isSafeInteger(parcelas) || !Number.isSafeInteger(parcelasPagas) ||
      (parcelado > 0 && (parcelas < 1 || parcelas > 120 || parcelasPagas < 0 || parcelasPagas > parcelas)))) {
      return send(res, 400, { error: 'Limite ou fatura invalida.' });
    }
    const groupId = crypto.randomUUID();
    const bandeira = String(body.identificacao || 'Conta corrente').trim();
    const account = normalizeAccountCard({ id: crypto.randomUUID(), groupId, nome, tipo: 'conta', bandeira, saldo: centsToMoney(saldo) });
    const result = [account];
    if (creditoAtivo) {
      result.push(normalizeAccountCard({ id: crypto.randomUUID(), groupId, nome, tipo: 'cartao', bandeira,
        limite: centsToMoney(limite), usado: centsToMoney(usado), parceladoTotal: centsToMoney(parcelado),
        parcelas, parcelasPagas, vencimento: body.vencimento, fechamento: body.fechamento }));
      if (cardCommitmentCents(data, result[1]) > limite) return send(res, 400, { error: 'Limite menor que o credito comprometido.' });
    }
    data.contasCartoes.unshift(...result);
    await writeDb(db);
    return send(res, 201, { groupId, contas: result });
  }

  const bankGroup = pathname.match(/^\/api\/bancos\/([^/]+)$/);
  if (bankGroup && req.method === 'PUT') {
    const group = data.contasCartoes.filter(item => item.groupId === bankGroup[1]);
    const account = group.find(item => item.tipo === 'conta');
    const card = group.find(item => item.tipo === 'cartao');
    if (!account) return send(res, 404, { error: 'Banco nao encontrado.' });
    const body = await readBody(req);
    const nome = String(body.nome || '').trim();
    const saldo = parseMoneyCents(body.saldo);
    const creditoAtivo = body.creditoAtivo === true;
    const limite = parseMoneyCents(body.limite ?? 0);
    const usado = parseMoneyCents(body.usado ?? 0);
    const parcelado = parseMoneyCents(body.parceladoTotal ?? 0);
    const parcelas = Number(body.parcelas ?? 0);
    const parcelasPagas = Number(body.parcelasPagas ?? 0);
    if (!nome || nome.length > 80 || saldo === null || saldo < 0) {
      return send(res, 400, { error: 'Nome ou saldo invalido.' });
    }
    if (creditoAtivo && (limite === null || limite <= 0 || usado === null || usado < 0 || parcelado === null || parcelado < 0 ||
      !Number.isSafeInteger(parcelas) || !Number.isSafeInteger(parcelasPagas) ||
      (parcelado > 0 && (parcelas < 1 || parcelas > 120 || parcelasPagas < 0 || parcelasPagas > parcelas)))) {
      return send(res, 400, { error: 'Limite ou fatura invalida.' });
    }
    if (card && !creditoAtivo && (data.transacoes.some(item => item.cartaoId === card.id) ||
      (parseMoneyCents(card.usado) ?? 0) > 0 || cardCommitmentCents(data, card) > 0)) {
      return send(res, 409, { error: 'Quite a fatura e preserve as compras antes de desativar o credito.' });
    }
    const bandeira = String(body.identificacao || 'Conta corrente').trim();
    const updatedAccount = normalizeAccountCard({ ...account, nome, bandeira,
      saldo: centsToMoney(saldo), initialBalanceCents: saldo - accountDeltaCents(data.transacoes, account.id) });
    let updatedCard;
    if (creditoAtivo) {
      updatedCard = normalizeAccountCard({ ...(card || {}), id: card?.id || crypto.randomUUID(), groupId: bankGroup[1],
        nome, tipo: 'cartao', bandeira, limite: centsToMoney(limite), usado: centsToMoney(usado),
        parceladoTotal: centsToMoney(parcelado), parcelas, parcelasPagas,
        vencimento: body.vencimento, fechamento: body.fechamento });
      if (cardCommitmentCents(data, updatedCard) > limite) {
        return send(res, 400, { error: 'Limite menor que o credito ja comprometido.' });
      }
    }
    data.contasCartoes = data.contasCartoes.filter(item => item.id !== account.id && item.id !== card?.id);
    data.contasCartoes.unshift(updatedAccount, ...(updatedCard ? [updatedCard] : []));
    await writeDb(db);
    return send(res, 200, { groupId: bankGroup[1], contas: [updatedAccount, ...(updatedCard ? [updatedCard] : [])] });
  }

  if (req.method === 'POST' && collection === 'transacoes') {
    let created;
    try {
      created = normalizeTransaction(await readBody(req));
    } catch (error) {
      return send(res, 400, { error: error.message });
    }
    const validationError = validateTransactionAccounts(data, created);
    if (validationError) return send(res, 400, { error: validationError });
    if (created.formaPagamento === 'credito') {
      if (!created.cartaoId) return send(res, 400, { error: 'Escolha um cartao para a compra.' });
      const card = data.contasCartoes.find(item => item.id === created.cartaoId);
      created.invoiceStartMonth = invoiceMonthForPurchase(created.data, card.fechamento);
      data.transacoes.unshift(created);
      const limitCents = parseMoneyCents(card.limite) ?? 0;
      if (limitCents <= 0 || cardCommitmentCents(data, card) > limitCents) {
        data.transacoes.shift();
        return send(res, 400, { error: 'Limite insuficiente neste cartao.' });
      }
    } else {
      data.transacoes.unshift(created);
    }
    applyTransactionAccountEffect(data, created, 1);
    await writeDb(db);
    return send(res, 201, created);
  }

  if (req.method === 'POST' && pathname === '/api/faturas/pagar') {
    const body = await readBody(req);
    const card = data.contasCartoes.find(item => item.id === body.cardId && item.tipo === 'cartao');
    const account = data.contasCartoes.find(item => item.id === body.contaId && item.tipo === 'conta');
    const month = String(body.month || '');
    const amountCents = parseMoneyCents(body.valor);
    if (!card) return send(res, 400, { error: 'Cartao nao encontrado.' });
    if (!account) return send(res, 400, { error: 'Conta para pagamento nao encontrada.' });
    if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) return send(res, 400, { error: 'Mes da fatura invalido.' });
    if (!Number.isSafeInteger(amountCents) || amountCents <= 0) return send(res, 400, { error: 'Valor do pagamento invalido.' });
    const invoice = cardInvoices(data, card.id).find(item => item.month === month);
    if (!invoice || invoice.openCents <= 0 || amountCents > invoice.openCents) return send(res, 400, { error: 'Valor maior que o saldo aberto da fatura.' });
    if ((parseMoneyCents(account.saldo) ?? 0) < amountCents) return send(res, 400, { error: 'Saldo insuficiente na conta escolhida.' });
    const payment = {
      id: crypto.randomUUID(), tipo: 'pagamento_fatura', nome: `Fatura ${card.nome} ${month}`,
      val: 0, amountCents, data: new Date().toISOString().slice(0, 10),
      formaPagamento: 'transferencia', contaId: account.id, cartaoId: card.id,
      invoiceMonth: month, icon: 'fa-file-invoice-dollar'
    };
    data.transacoes.unshift(payment);
    applyTransactionAccountEffect(data, payment, 1);
    await writeDb(db);
    return send(res, 201, payment);
  }

  if (req.method === 'POST' && collection === 'metas') {
    const created = normalizeGoal(await readBody(req));
    data.metas.unshift(created);
    await writeDb(db);
    return send(res, 201, created);
  }

  if (req.method === 'POST' && collection === 'trabalhos') {
    const created = normalizeWork(await readBody(req));
    data.trabalhos.unshift(created);
    await writeDb(db);
    return send(res, 201, created);
  }

  if (req.method === 'POST' && collection === 'saude') {
    const created = normalizeHealthItem(await readBody(req));
    data.saude.unshift(created);
    await writeDb(db);
    return send(res, 201, created);
  }

  if (req.method === 'POST' && collection === 'casa') {
    const created = normalizeHomeItem(await readBody(req));
    data.casa.unshift(created);
    await writeDb(db);
    return send(res, 201, created);
  }

  if (req.method === 'POST' && collection === 'contas-cartoes') {
    const created = normalizeAccountCard(await readBody(req));
    data.contasCartoes.unshift(created);
    await writeDb(db);
    return send(res, 201, created);
  }

  if (req.method === 'POST' && collection === 'investimentos') {
    const created = normalizeInvestment(await readBody(req));
    data.investimentosCarteira.unshift(created);
    await writeDb(db);
    return send(res, 201, created);
  }

  if (req.method === 'POST' && pathname === '/api/banco/depositar') {
    const body = await readBody(req);
    const amountCents = parseMoneyCents(body.valor);
    if (!Number.isSafeInteger(amountCents) || amountCents <= 0) return send(res, 400, { error: 'Valor invalido' });
    data.banco.saldo = centsToMoney((parseMoneyCents(data.banco.saldo) ?? 0) + amountCents);
    await writeDb(db);
    return send(res, 201, data.banco);
  }

  if (req.method === 'POST' && pathname === '/api/banco/retirar') {
    const body = await readBody(req);
    const amountCents = parseMoneyCents(body.valor);
    if (!Number.isSafeInteger(amountCents) || amountCents <= 0) return send(res, 400, { error: 'Valor invalido' });
    const balanceCents = parseMoneyCents(data.banco.saldo) ?? 0;
    if (amountCents > balanceCents) return send(res, 400, { error: 'Saldo insuficiente no Lastro Bank' });
    const interestCents = Math.round(amountCents * 0.04);
    const retirada = {
      id: crypto.randomUUID(),
      valor: centsToMoney(amountCents),
      juros: centsToMoney(interestCents),
      totalDevolver: centsToMoney(amountCents + interestCents),
      data: new Date().toISOString().slice(0, 10),
      status: 'aberto'
    };
    data.banco.saldo = centsToMoney(balanceCents - amountCents);
    data.banco.retiradas.unshift(retirada);
    await writeDb(db);
    return send(res, 201, retirada);
  }

  const bankReturn = pathname.match(/^\/api\/banco\/devolver\/([^/]+)$/);
  if (bankReturn && req.method === 'POST') {
    const retirada = data.banco.retiradas.find(r => r.id === bankReturn[1]);
    if (!retirada) return send(res, 404, { error: 'Retirada nao encontrada' });
    if (retirada.status !== 'aberto') return send(res, 400, { error: 'Retirada ja devolvida' });
    retirada.status = 'devolvido';
    retirada.dataDevolucao = new Date().toISOString().slice(0, 10);
    data.banco.saldo = centsToMoney((parseMoneyCents(data.banco.saldo) ?? 0) + (parseMoneyCents(retirada.totalDevolver) ?? 0));
    await writeDb(db);
    return send(res, 200, retirada);
  }

  const match = pathname.match(/^\/api\/(transacoes|metas|trabalhos|saude|casa|contas-cartoes|investimentos)\/([^/]+)$/);
  if (match && req.method === 'PUT') {
    const [, name, id] = match;
    const body = await readBody(req);
    if (name === 'transacoes') {
      const index = data.transacoes.findIndex(item => item.id === id);
      if (index === -1) return send(res, 404, { error: 'Transacao nao encontrada' });
      const previous = data.transacoes[index];
      if (previous.tipo === 'pagamento_fatura') return send(res, 409, { error: 'Pagamento nao pode ser editado. Exclua e registre novamente.' });
      if (purchaseHasPaidInvoice(data, previous)) return send(res, 409, { error: 'Esta compra ja tem fatura paga. Exclua o pagamento antes de editar.' });
      let updated;
      try {
        const input = { ...previous, ...body, id };
        if (input.tipo === 'transferencia' && Object.hasOwn(body, 'val') && !Object.hasOwn(body, 'amountCents')) {
          delete input.amountCents;
        }
        updated = normalizeTransaction(input);
      } catch (error) {
        return send(res, 400, { error: error.message });
      }
      if (previous.invoiceStartMonth && updated.formaPagamento === 'credito') {
        const card = data.contasCartoes.find(item => item.id === updated.cartaoId && item.tipo === 'cartao');
        if (!card) return send(res, 400, { error: 'Cartao nao encontrado.' });
        updated.invoiceStartMonth = invoiceMonthForPurchase(updated.data, card.fechamento);
      } else if (!previous.invoiceStartMonth) {
        updated.invoiceStartMonth = '';
      }
      applyTransactionAccountEffect(data, previous, -1);
      data.transacoes[index] = updated;
      const validationError = validateTransactionAccounts(data, updated);
      const card = updated.formaPagamento === 'credito'
        ? data.contasCartoes.find(item => item.id === updated.cartaoId && item.tipo === 'cartao') : null;
      const limitCents = card ? parseMoneyCents(card.limite) ?? 0 : 0;
      const limitError = card && updated.invoiceStartMonth && (limitCents <= 0 || cardCommitmentCents(data, card) > limitCents);
      if (validationError || limitError) {
        data.transacoes[index] = previous;
        applyTransactionAccountEffect(data, previous, 1);
        return send(res, 400, { error: validationError || 'Limite insuficiente neste cartao.' });
      }
      applyTransactionAccountEffect(data, data.transacoes[index], 1);
      await writeDb(db);
      return send(res, 200, data.transacoes[index]);
    }
    if (name === 'contas-cartoes') {
      const index = data.contasCartoes.findIndex(item => item.id === id);
      if (index === -1) return send(res, 404, { error: 'Conta ou cartao nao encontrado' });
      const updated = { ...data.contasCartoes[index], ...body, id };
      if (updated.tipo === 'conta' && Object.hasOwn(body, 'saldo')) {
        const requestedBalance = parseMoneyCents(body.saldo);
        if (requestedBalance === null) return send(res, 400, { error: 'Saldo invalido' });
        updated.initialBalanceCents = requestedBalance - accountDeltaCents(data.transacoes, id);
      }
      data.contasCartoes[index] = normalizeAccountCard(updated);
      await writeDb(db);
      return send(res, 200, data.contasCartoes[index]);
    }
    if (name === 'investimentos') {
      const index = data.investimentosCarteira.findIndex(item => item.id === id);
      if (index === -1) return send(res, 404, { error: 'Investimento nao encontrado' });
      data.investimentosCarteira[index] = normalizeInvestment({ ...data.investimentosCarteira[index], ...body, id });
      await writeDb(db);
      return send(res, 200, data.investimentosCarteira[index]);
    }
    if (name === 'metas') {
      const index = data.metas.findIndex(item => item.id === id);
      if (index === -1) return send(res, 404, { error: 'Meta nao encontrada' });
      data.metas[index] = normalizeGoal({ ...data.metas[index], ...body, id });
      await writeDb(db);
      return send(res, 200, data.metas[index]);
    }
    if (name === 'trabalhos') {
      const index = data.trabalhos.findIndex(item => item.id === id);
      if (index === -1) return send(res, 404, { error: 'Trabalho nao encontrado' });
      data.trabalhos[index] = normalizeWork({ ...data.trabalhos[index], ...body, id });
      await writeDb(db);
      return send(res, 200, data.trabalhos[index]);
    }
    if (name === 'saude') {
      const index = data.saude.findIndex(item => item.id === id);
      if (index === -1) return send(res, 404, { error: 'Registro de saude nao encontrado' });
      data.saude[index] = normalizeHealthItem({ ...data.saude[index], ...body, id });
      await writeDb(db);
      return send(res, 200, data.saude[index]);
    }
    if (name === 'casa') {
      const index = data.casa.findIndex(item => item.id === id);
      if (index === -1) return send(res, 404, { error: 'Item da casa nao encontrado' });
      data.casa[index] = normalizeHomeItem({ ...data.casa[index], ...body, id });
      await writeDb(db);
      return send(res, 200, data.casa[index]);
    }
  }

  if (match && req.method === 'DELETE') {
    const [, name, id] = match;
    if (name === 'contas-cartoes') {
      const account = data.contasCartoes.find(item => item.id === id);
      if (!account) return send(res, 404, { error: 'Conta ou cartao nao encontrado' });
      const linked = data.transacoes.some(item => item.contaId === id || item.toAccountId === id || item.cartaoId === id);
      if (linked) return send(res, 409, { error: 'Esta conta ou cartao tem movimentacoes. Preserve o historico antes de excluir.' });
      if (account.tipo === 'conta' && parseMoneyCents(account.saldo) !== 0) {
        return send(res, 409, { error: 'Transfira o saldo antes de excluir esta conta.' });
      }
      if (account.tipo === 'cartao' && (parseMoneyCents(account.usado) !== 0 || parseMoneyCents(account.parceladoTotal) !== 0)) {
        return send(res, 409, { error: 'Quite a fatura antes de excluir este cartao.' });
      }
    }
    if (name === 'transacoes') {
      const transaction = data.transacoes.find(item => item.id === id);
      if (purchaseHasPaidInvoice(data, transaction)) return send(res, 409, { error: 'Esta compra ja tem fatura paga. Exclua o pagamento antes de apagar.' });
      applyTransactionAccountEffect(data, transaction, -1);
      data.transacoes = data.transacoes.filter(item => item.id !== id);
    }
    else if (name === 'contas-cartoes') data.contasCartoes = data.contasCartoes.filter(item => item.id !== id);
    else if (name === 'investimentos') data.investimentosCarteira = data.investimentosCarteira.filter(item => item.id !== id);
    else data[name] = data[name].filter(item => item.id !== id);
    await writeDb(db);
    return send(res, 204, '');
  }

  send(res, 404, { error: 'Rota nao encontrada' });
}

async function serveStatic(req, res, pathname) {
  if (['/sw.js', '/manifest.webmanifest', '/offline.html'].includes(pathname)) {
    return send(res, 410, 'Recurso PWA desativado', 'text/plain; charset=utf-8');
  }
  const pageRoutes = {
    '/servicos': '/servicos.html',
    '/funcionalidades': '/funcionalidades.html',
    '/planos': '/planos.html',
    '/sobre': '/sobre.html',
    '/suporte': '/suporte.html'
  };
  const requested = pathname === '/' || pathname === '/apresentacao'
    ? '/apresentacao.html'
    : pathname === '/app'
      ? '/index.html'
      : pageRoutes[pathname] || pathname;
  const filePath = path.normalize(path.join(PUBLIC_DIR, requested));
  const relativePath = path.relative(PUBLIC_DIR, filePath);
  if (relativePath.startsWith('..') || path.isAbsolute(relativePath)) return send(res, 403, 'Acesso negado', 'text/plain; charset=utf-8');

  try {
    const content = await fs.readFile(filePath);
    const type = mimeTypes[path.extname(filePath)] || 'application/octet-stream';
    send(res, 200, content, type);
  } catch {
    send(res, 404, 'Arquivo nao encontrado', 'text/plain; charset=utf-8');
  }
}

const server = http.createServer(async (req, res) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('Permissions-Policy', 'camera=(), microphone=(), geolocation=()');
  if (cookieSecure(req)) res.setHeader('Strict-Transport-Security', 'max-age=31536000');
  res.setHeader('Content-Security-Policy', [
    "default-src 'self'", "script-src 'self' https://cdnjs.cloudflare.com", "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com https://cdnjs.cloudflare.com",
    "font-src 'self' data: https://fonts.gstatic.com https://cdnjs.cloudflare.com", "img-src 'self' data: https:",
    "connect-src 'self'", "object-src 'none'", "frame-ancestors 'none'", "base-uri 'self'", "form-action 'self'"
  ].join('; '));
  try {
    const url = new URL(req.url, `http://${req.headers.host}`);
    if (url.pathname.startsWith('/api/')) {
      if (['POST', 'PUT', 'PATCH', 'DELETE'].includes(req.method) && getCookieToken(req) && !getBearerToken(req) &&
          req.headers.origin !== new URL(getBaseUrl(req)).origin) {
        return send(res, 403, { error: 'Origem nao autorizada' });
      }
      if (req.method === 'GET' && url.pathname !== '/api/auth/google/callback') {
        return await handleApi(req, res, url.pathname);
      }
      const operation = mutationQueue.then(() => handleApi(req, res, url.pathname));
      mutationQueue = operation.catch(() => {});
      return await operation;
    }
    await serveStatic(req, res, url.pathname);
  } catch (error) {
    console.error('Falha na requisicao:', error);
    send(res, 500, { error: 'Erro interno' });
  }
});

if (require.main === module) {
  server.listen(PORT, HOST, () => {
    console.log(`LASTTRO rodando em http://localhost:${PORT}`);
    const timer = setInterval(() => runScheduledPush().catch(() => {}), 15 * 60 * 1000);
    timer.unref();
    setTimeout(() => runScheduledPush().catch(() => {}), 30 * 1000).unref();
  });
}

module.exports = { server, createSession };


