const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { parseMoneyCents, validDate, recalculateAccountBalances } = require('../finance-core');

const tempRoot = fs.realpathSync(os.tmpdir());
const testDataDir = fs.mkdtempSync(path.join(tempRoot, 'lasttro-finance-test-'));
process.env.DATA_DIR = testDataDir;
delete process.env.DATABASE_URL;
delete process.env.MYSQL_URL;

const { server, createSession } = require('../server');
const tokenA = createSession('finance-a@example.test');
const tokenB = createSession('finance-b@example.test');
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

async function request(token, route, method = 'GET', body) {
  const response = await fetch(`${baseUrl}${route}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  const raw = await response.text();
  return { status: response.status, data: raw ? JSON.parse(raw) : null };
}

test('valores em centavos e datas sao validados sem arredondamento', () => {
  assert.equal(parseMoneyCents('23,49'), 2349);
  assert.equal(parseMoneyCents('1.500,00'), 150000);
  assert.equal(parseMoneyCents('87,5'), 8750);
  assert.equal(parseMoneyCents('0,01'), 1);
  assert.equal(parseMoneyCents('1,005'), null);
  assert.equal(validDate('2026-02-28'), true);
  assert.equal(validDate('2026-02-30'), false);
});

test('saldos antigos viram saldo inicial sem alterar o valor exibido', () => {
  const transactions = [
    { tipo: 'entrada', val: 20, contaId: 'legacy', formaPagamento: 'debito' },
    { tipo: 'saida', val: -12.33, contaId: 'legacy', formaPagamento: 'debito' }
  ];
  const [account] = recalculateAccountBalances([{ id: 'legacy', tipo: 'conta', saldo: 129.23 }], transactions);
  assert.equal(account.initialBalanceCents, 12156);
  assert.equal(account.saldo, 129.23);
  const [reloaded] = recalculateAccountBalances([account], transactions);
  assert.equal(reloaded.saldo, 129.23);
});

test('transferencia ajusta duas contas e nao vira receita ou despesa', async () => {
  const source = await request(tokenA, '/api/contas-cartoes', 'POST', { tipo: 'conta', nome: 'Origem', saldo: '100,00' });
  const target = await request(tokenA, '/api/contas-cartoes', 'POST', { tipo: 'conta', nome: 'Destino', saldo: '5,00' });
  const foreign = await request(tokenB, '/api/contas-cartoes', 'POST', { tipo: 'conta', nome: 'Outra pessoa', saldo: '0,00' });
  assert.equal(source.status, 201);
  assert.equal(target.status, 201);
  assert.equal(foreign.status, 201);

  const invalid = await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'transferencia', val: '23,49', data: '2026-11-28', contaId: source.data.id, toAccountId: foreign.data.id
  });
  assert.equal(invalid.status, 400);

  const transfer = await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'transferencia', val: '23,49', data: '2026-11-28', contaId: source.data.id, toAccountId: target.data.id
  });
  assert.equal(transfer.status, 201);
  assert.equal(transfer.data.amountCents, 2349);
  assert.equal(transfer.data.val, 0);
  let dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.contasCartoes.find(item => item.id === source.data.id).saldo, 76.51);
  assert.equal(dashboard.contasCartoes.find(item => item.id === target.data.id).saldo, 28.49);
  assert.equal(dashboard.resumo.entradas, 0);
  assert.equal(dashboard.resumo.gastos, 0);
  assert.equal((await request(tokenB, '/api/dashboard')).data.transacoes.length, 0);

  assert.equal((await request(tokenA, `/api/transacoes/${transfer.data.id}`, 'DELETE')).status, 204);
  dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.contasCartoes.find(item => item.id === source.data.id).saldo, 100);
  assert.equal(dashboard.contasCartoes.find(item => item.id === target.data.id).saldo, 5);
});

test('debito altera saldo; credito altera fatura sem reduzir saldo', async () => {
  const dashboard = (await request(tokenA, '/api/dashboard')).data;
  const account = dashboard.contasCartoes.find(item => item.nome === 'Origem');
  const card = await request(tokenA, '/api/contas-cartoes', 'POST', {
    tipo: 'cartao', nome: 'Cartao', limite: '1000,00', usado: '0,00'
  });
  const debit = await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'saida', nome: 'Mercado', cat: 'Alimentacao', val: '12,33', data: '2026-11-28', formaPagamento: 'debito', contaId: account.id
  });
  assert.equal(debit.status, 201);
  assert.equal(debit.data.amountCents, 1233);
  const credit = await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'saida', nome: 'Farmacia', cat: 'Saude', val: '7,45', data: '2026-11-28', formaPagamento: 'credito', cartaoId: card.data.id
  });
  assert.equal(credit.status, 201);
  const current = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(current.contasCartoes.find(item => item.id === account.id).saldo, 87.67);
  assert.equal(current.contasCartoes.find(item => item.id === card.data.id).usado, 7.45);
  assert.equal((await request(tokenA, `/api/contas-cartoes/${account.id}`, 'DELETE')).status, 409);
  assert.equal((await request(tokenA, `/api/contas-cartoes/${card.data.id}`, 'DELETE')).status, 409);
});

test('edicao de saldo preserva o historico e outro usuario nao altera lancamentos', async () => {
  const current = (await request(tokenA, '/api/dashboard')).data;
  const account = current.contasCartoes.find(item => item.nome === 'Origem');
  const transaction = current.transacoes.find(item => item.nome === 'Mercado');
  assert.equal((await request(tokenB, `/api/transacoes/${transaction.id}`, 'PUT', { val: '1,00' })).status, 404);
  assert.equal((await request(tokenB, `/api/transacoes/${transaction.id}`, 'DELETE')).status, 204);
  assert.equal((await request(tokenB, `/api/contas-cartoes/${account.id}`, 'PUT', { saldo: '9999,00' })).status, 404);

  const adjustment = await request(tokenA, `/api/contas-cartoes/${account.id}`, 'PUT', { saldo: '50,01' });
  assert.equal(adjustment.status, 200);
  let reloaded = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(reloaded.contasCartoes.find(item => item.id === account.id).saldo, 50.01);
  assert.ok(reloaded.transacoes.some(item => item.id === transaction.id));

  const income = await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'entrada', nome: 'Ajuste de teste', cat: 'Outros', val: '0,01', data: '2026-11-28', formaPagamento: 'debito', contaId: account.id
  });
  assert.equal(income.status, 201);
  reloaded = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(reloaded.contasCartoes.find(item => item.id === account.id).saldo, 50.02);
  assert.equal((await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'transferencia', val: '100,00', data: '2026-11-28', contaId: account.id,
    toAccountId: reloaded.contasCartoes.find(item => item.nome === 'Destino').id
  })).status, 400);
});

test('editar transferencia atualiza os dois saldos sem duplicar efeito', async () => {
  const beforeTransfer = (await request(tokenA, '/api/dashboard')).data;
  const source = beforeTransfer.contasCartoes.find(item => item.nome === 'Origem');
  const target = beforeTransfer.contasCartoes.find(item => item.nome === 'Destino');
  const created = await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'transferencia', val: '10,00', data: '2026-11-28', contaId: source.id, toAccountId: target.id
  });
  assert.equal(created.status, 201);
  const updated = await request(tokenA, `/api/transacoes/${created.data.id}`, 'PUT', { val: '11,11' });
  assert.equal(updated.status, 200);
  assert.equal(updated.data.amountCents, 1111);
  const afterTransfer = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(afterTransfer.contasCartoes.find(item => item.id === source.id).saldo, 38.91);
  assert.equal(afterTransfer.contasCartoes.find(item => item.id === target.id).saldo, 16.11);
});

test('lancamentos simultaneos nao sobrescrevem um ao outro', async () => {
  const before = (await request(tokenA, '/api/dashboard')).data;
  const account = before.contasCartoes.find(item => item.nome === 'Origem');
  const values = ['1,01', '1,02'];
  const responses = await Promise.all(values.map((val, index) => request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'saida', nome: `Simultaneo ${index}`, cat: 'Outros', val,
    data: '2026-11-28', formaPagamento: 'debito', contaId: account.id
  })));
  assert.ok(responses.every(response => response.status === 201));
  const after = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(after.contasCartoes.find(item => item.id === account.id).saldo, 36.88);
  assert.equal(after.transacoes.filter(item => item.nome.startsWith('Simultaneo')).length, 2);
});
